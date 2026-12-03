package dev.cooler.control.transport

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanRecord
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.annotation.RequiresApi
import dev.cooler.control.brand.ScannedAdvertisement
import dev.cooler.control.protocol.GattProfile
import dev.cooler.control.util.shortUuid16
import dev.cooler.control.util.toHexSpaced
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/** Brand-agnostic connection state. */
sealed interface BleState {
    data object Idle : BleState
    data object Connecting : BleState
    data class Connected(val address: String, val name: String) : BleState
    data class Disconnected(val reason: String?) : BleState

    /**
     * @param terminal true when retrying cannot help — a connect timeout, for instance. The session
     *   then stops instead of spending another attempt on the same dead link.
     */
    data class Failed(val message: String, val terminal: Boolean = false) : BleState
}

/**
 * Thin BLE central. Knows nothing about any brand: it scans, connects, negotiates MTU, serialises
 * writes and hands raw notification bytes back to the caller.
 *
 * The GATT profile (which service / characteristics to use) is supplied per connection, so one
 * transport can drive a device family that exposes several profiles.
 */
@SuppressLint("MissingPermission")
class BleClient(context: Context) {

    private val appContext = context.applicationContext
    private val manager = appContext.getSystemService(BluetoothManager::class.java)
    private val adapter: BluetoothAdapter? get() = manager?.adapter
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _state = MutableStateFlow<BleState>(BleState.Idle)
    val state: StateFlow<BleState> = _state.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    /** Everything seen since the current scan started, newest advertisement per address. */
    private val _advertisements = MutableStateFlow<List<ScannedAdvertisement>>(emptyList())
    val advertisements: StateFlow<List<ScannedAdvertisement>> = _advertisements.asStateFlow()

    private val _notifications = MutableSharedFlow<ByteArray>(extraBufferCapacity = 128)
    val notifications: SharedFlow<ByteArray> = _notifications.asSharedFlow()

    private val _log = MutableSharedFlow<String>(extraBufferCapacity = 256)
    val log: SharedFlow<String> = _log.asSharedFlow()

    private val found = ConcurrentHashMap<String, ScannedAdvertisement>()

    /** Every characteristic of the connected control service, kept for per-control writes. */
    private val serviceCharacteristics = mutableListOf<BluetoothGattCharacteristic>()

    /** Matches by full UUID first, then by 16-bit short form. */
    private fun resolve(uuid: UUID): BluetoothGattCharacteristic? {
        val short = uuid.shortUuid16()
        return serviceCharacteristics.firstOrNull { it.uuid == uuid }
            ?: serviceCharacteristics.firstOrNull {
                short != null && it.uuid.shortUuid16() == short
            }
    }
    private var scanActive = false
    private var gatt: BluetoothGatt? = null
    private var writeChar: BluetoothGattCharacteristic? = null
    private var notifyChar: BluetoothGattCharacteristic? = null
    private var profile: GattProfile? = null
    private var chunkSize = MIN_CHUNK
    private var connectTimeoutJob: Job? = null
    private var scanTimeoutJob: Job? = null

    private val writeQueue = Channel<GattOp>(Channel.UNLIMITED)

    @Volatile
    private var pendingWrite: CompletableDeferred<Boolean>? = null

    @Volatile
    private var pendingRead: CompletableDeferred<ByteArray?>? = null

    val currentChunkSize: Int get() = chunkSize

    val isBluetoothEnabled: Boolean get() = adapter?.isEnabled == true

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) = onResult(result)

        override fun onBatchScanResults(results: MutableList<ScanResult>) = results.forEach(::onResult)

        override fun onScanFailed(errorCode: Int) {
            scanActive = false
            _scanning.value = false
            log("扫描失败 errorCode=$errorCode")
        }
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            // A callback from a GATT instance we already replaced must never touch current state.
            if (g !== gatt) {
                runCatching { g.close() }
                return
            }
            when (newState) {
                BluetoothProfile.STATE_CONNECTED -> {
                    connectTimeoutJob?.cancel()
                    log("已连接，发现服务…")
                    g.discoverServices()
                }

                BluetoothProfile.STATE_DISCONNECTED -> {
                    val wasConnected = _state.value is BleState.Connected
                    closeGatt()
                    _state.value = BleState.Disconnected(
                        when {
                            !wasConnected -> null
                            status == BluetoothGatt.GATT_SUCCESS -> "连接已断开"
                            else -> "连接断开 status=$status"
                        },
                    )
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(g, "服务发现失败 status=$status")
                return
            }
            val wanted = profile ?: run {
                fail(g, "未指定 GATT 配置")
                return
            }
            val service = g.services.firstOrNull { it.uuid == wanted.service }
                ?: g.services.firstOrNull {
                    it.uuid.shortUuid16() == wanted.service.shortUuid16()
                }
            if (service == null) {
                fail(g, "未找到服务 ${wanted.service}")
                return
            }
            // Keep every characteristic of the control service: a family may expose one write
            // point per function (power / level / lighting …) and protocols name their target.
            serviceCharacteristics.clear()
            serviceCharacteristics += service.characteristics
            writeChar = resolve(wanted.defaultWrite)
            notifyChar = resolve(wanted.notify)
            if (writeChar == null || notifyChar == null) {
                fail(g, "缺少写/通知特征值")
                return
            }
            val notifier = notifyChar ?: return
            g.setCharacteristicNotification(notifier, true)
            val cccd = notifier.getDescriptor(CCCD)
            if (cccd == null) {
                // Some firmware never exposes the descriptor; notification still works.
                onReady(g)
                return
            }
            val supportsNotify =
                notifier.properties and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0
            @Suppress("DEPRECATION")
            cccd.value = if (supportsNotify) {
                BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
            } else {
                BluetoothGattDescriptor.ENABLE_INDICATION_VALUE
            }
            log(if (supportsNotify) "订阅 notification" else "订阅 indication")
            @Suppress("DEPRECATION")
            g.writeDescriptor(cccd)
        }

        override fun onDescriptorWrite(
            g: BluetoothGatt,
            descriptor: BluetoothGattDescriptor,
            status: Int,
        ) {
            if (g !== gatt) return
            log("通知订阅${if (status == BluetoothGatt.GATT_SUCCESS) "成功" else "失败($status)"}")
            onReady(g)
        }

        override fun onMtuChanged(g: BluetoothGatt, newMtu: Int, status: Int) {
            if (g !== gatt) return
            if (status == BluetoothGatt.GATT_SUCCESS) {
                chunkSize = (newMtu - 3).coerceIn(MIN_CHUNK, MAX_CHUNK)
            }
            log("MTU=$newMtu 分片=$chunkSize")
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
        ) {
            if (g !== gatt) return
            log("RX ${value.size}B ${value.toHexSpaced()}")
            _notifications.tryEmit(value)
        }

        @Deprecated("Deprecated in API 33, kept for Android 8–12")
        override fun onCharacteristicChanged(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
        ) {
            if (g !== gatt) return
            @Suppress("DEPRECATION")
            val value = characteristic.value ?: return
            log("RX ${value.size}B ${value.toHexSpaced()}")
            _notifications.tryEmit(value)
        }

        override fun onCharacteristicWrite(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) log("写入失败 status=$status")
            pendingWrite?.complete(status == BluetoothGatt.GATT_SUCCESS)
        }

        @RequiresApi(Build.VERSION_CODES.TIRAMISU)
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            value: ByteArray,
            status: Int,
        ) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) log("读取失败 status=$status")
            pendingRead?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value else null)
        }

        @Deprecated("Deprecated in API 33, kept for Android 8–12")
        override fun onCharacteristicRead(
            g: BluetoothGatt,
            characteristic: BluetoothGattCharacteristic,
            status: Int,
        ) {
            if (g !== gatt) return
            if (status != BluetoothGatt.GATT_SUCCESS) log("读取失败 status=$status")
            @Suppress("DEPRECATION")
            val value = characteristic.value
            pendingRead?.complete(if (status == BluetoothGatt.GATT_SUCCESS) value else null)
        }
    }

    init {
        scope.launch {
            for (op in writeQueue) {
                when (op) {
                    is GattOp.Write -> {
                        val ok = sendFrame(op.bytes, op.target)
                        if (!op.deferred.isCompleted) op.deferred.complete(ok)
                    }

                    is GattOp.Read -> {
                        val value = runCatching { performRead(op.target) }.getOrNull()
                        if (!op.deferred.isCompleted) op.deferred.complete(value)
                    }
                }
            }
        }
    }

    // ---------------------------------------------------------------- permissions

    fun hasPermissions(): Boolean {
        val required = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            listOf(
                android.Manifest.permission.BLUETOOTH_SCAN,
                android.Manifest.permission.BLUETOOTH_CONNECT,
            )
        } else {
            listOf(android.Manifest.permission.ACCESS_FINE_LOCATION)
        }
        return required.all { appContext.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
    }

    // -------------------------------------------------------------------- scanning

    /**
     * Starts a scan with no hardware filter: brand identification happens in
     * [dev.cooler.control.brand.DeviceMatcher] because several firmwares omit the service UUID
     * from the advertisement.
     */
    fun startScan(timeoutMs: Long = DEFAULT_SCAN_MS) {
        val adapter = adapter ?: return
        if (!adapter.isEnabled || scanActive) return
        val scanner = adapter.bluetoothLeScanner ?: return
        found.clear()
        _advertisements.value = emptyList()
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()
        scanner.startScan(emptyList(), settings, scanCallback)
        scanActive = true
        _scanning.value = true
        log("开始扫描")
        scanTimeoutJob?.cancel()
        scanTimeoutJob = scope.launch {
            delay(timeoutMs)
            if (scanActive) {
                stopScan()
                log("扫描超时，已停止")
            }
        }
    }

    fun stopScan() {
        if (!scanActive) return
        adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        scanActive = false
        _scanning.value = false
        scanTimeoutJob?.cancel()
        log("停止扫描")
    }

    /** Snapshot of everything seen since [startScan]; the caller filters it. */
    fun snapshot(): List<ScannedAdvertisement> = found.values.toList()

    // ------------------------------------------------------------------- connect

    fun connect(address: String, name: String, gattProfile: GattProfile) {
        val adapter = adapter ?: run {
            _state.value = BleState.Failed("蓝牙不可用")
            return
        }
        val current = _state.value
        if (current is BleState.Connected && current.address == address && gatt != null) return

        _state.value = BleState.Connecting
        stopScan()
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrNull()
        if (device == null) {
            _state.value = BleState.Failed("无效地址 $address")
            return
        }
        closeGatt()
        chunkSize = MIN_CHUNK
        profile = gattProfile
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
        if (gatt == null) {
            _state.value = BleState.Failed("connectGatt 返回 null")
            return
        }
        connectTimeoutJob = scope.launch {
            delay(CONNECT_TIMEOUT_MS)
            if (_state.value is BleState.Connecting) {
                log("连接超时")
                closeGatt()
                // One 15 s window, then stop: the peripheral is not answering and repeating the
                // same wait just keeps the radio busy while the UI says "未连接" anyway.
                _state.value = BleState.Failed("连接超时（15 秒）", terminal = true)
            }
        }
        log("连接 $name ($address)…")
    }

    fun disconnect() {
        stopScan()
        connectTimeoutJob?.cancel()
        runCatching { gatt?.disconnect() }
        closeGatt()
        if (_state.value !is BleState.Idle) _state.value = BleState.Disconnected("已手动断开")
    }

    fun shutdown() {
        stopScan()
        closeGatt()
        scope.cancel()
    }

    // --------------------------------------------------------------------- write

    /**
     * Queues a write for [target] (or the profile's default write point); resolves `true` once
     * every chunk was accepted by the peripheral.
     *
     * Returns `false` on timeout instead of throwing: a stalled write used to cancel the caller's
     * coroutine, which is exactly how the session got stuck in "handshaking" forever.
     */
    suspend fun write(
        bytes: ByteArray,
        target: UUID? = null,
        timeoutMs: Long = 6_000,
    ): Boolean {
        val deferred = CompletableDeferred<Boolean>()
        writeQueue.send(GattOp.Write(bytes, target, deferred))
        return withTimeoutOrNull(timeoutMs) { deferred.await() } ?: false
    }

    /**
     * Reads a characteristic. Queued behind pending writes because the stack allows only one GATT
     * operation at a time; returns `null` on timeout or rejection.
     */
    suspend fun read(target: UUID, timeoutMs: Long = 4_000): ByteArray? {
        val deferred = CompletableDeferred<ByteArray?>()
        writeQueue.send(GattOp.Read(target, deferred))
        return withTimeoutOrNull(timeoutMs) { deferred.await() }
    }

    private suspend fun performRead(target: UUID): ByteArray? {
        val g = gatt ?: return null
        val characteristic = resolve(target) ?: return null
        val deferred = CompletableDeferred<ByteArray?>()
        pendingRead = deferred
        // `readCharacteristic` still returns Boolean on every API level (unlike writeCharacteristic).
        @Suppress("DEPRECATION")
        val started = g.readCharacteristic(characteristic)
        if (!started) return null
        return withTimeoutOrNull(READ_TIMEOUT_MS) { deferred.await() }
    }

    private suspend fun sendFrame(payload: ByteArray, target: UUID?): Boolean = try {
        transmit(payload, chunkSize, target)
    } catch (_: ChunkRejected) {
        if (chunkSize > MIN_CHUNK) {
            log("MTU 分片被拒绝，回退 ${MIN_CHUNK} 字节重发")
            chunkSize = MIN_CHUNK
            try {
                transmit(payload, chunkSize, target)
            } catch (_: ChunkRejected) {
                false
            }
        } else {
            false
        }
    }

    private suspend fun transmit(payload: ByteArray, size: Int, target: UUID?): Boolean {
        val g = gatt ?: return false
        val characteristic = (target?.let(::resolve)) ?: writeChar ?: return false
        val forcedNoResponse = profile?.preferNoResponse == true
        val withResponse = !forcedNoResponse &&
            (characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0

        var offset = 0
        while (offset < payload.size) {
            val end = minOf(offset + size, payload.size)
            val chunk = payload.copyOfRange(offset, end)
            val deferred = CompletableDeferred<Boolean>()
            pendingWrite = deferred
            if (!writeChunk(g, characteristic, chunk, withResponse)) throw ChunkRejected()
            if (withResponse) {
                val ok = withTimeout(2_000) { deferred.await() }
                if (!ok) throw ChunkRejected()
            } else {
                delay(if (end < payload.size) WRITE_INTERVAL_MS else NO_RESPONSE_SETTLE_MS)
            }
            offset = end
        }
        return true
    }

    private fun writeChunk(
        g: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        chunk: ByteArray,
        withResponse: Boolean,
    ): Boolean {
        val writeType = if (withResponse) {
            BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
        } else {
            BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
        }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(characteristic, chunk, writeType) == BluetoothGatt.GATT_SUCCESS
        } else {
            @Suppress("DEPRECATION")
            characteristic.writeType = writeType
            @Suppress("DEPRECATION")
            characteristic.value = chunk
            @Suppress("DEPRECATION")
            g.writeCharacteristic(characteristic)
        }
    }

    // ------------------------------------------------------------------ internals

    private fun onReady(g: BluetoothGatt) {
        val device = g.device
        _state.value = BleState.Connected(device.address, runCatching { device.name }.getOrNull() ?: "散热器")
        log("服务就绪")
        g.requestMtu(REQUESTED_MTU)
    }

    private fun fail(g: BluetoothGatt, message: String) {
        log(message)
        closeGatt()
        _state.value = BleState.Failed(message)
    }

    private fun closeGatt() {
        connectTimeoutJob?.cancel()
        connectTimeoutJob = null
        runCatching { gatt?.close() }
        gatt = null
        writeChar = null
        notifyChar = null
        profile = null
        serviceCharacteristics.clear()
    }

    private fun onResult(result: ScanResult) {
        val record = result.scanRecord
        val device = result.device
        val name = record?.deviceName?.takeIf { it.isNotBlank() }
            ?: runCatching { device.name }.getOrNull().orEmpty()
        val advertisement = ScannedAdvertisement(
            address = device.address,
            name = name,
            rssi = result.rssi,
            serviceUuids = record?.serviceUuids?.map { it.uuid }?.toSet().orEmpty(),
            serviceData = record?.toServiceDataMap().orEmpty(),
            manufacturerData = record?.toManufacturerMap().orEmpty(),
            lastSeenAt = System.currentTimeMillis(),
        )
        found[device.address] = advertisement
        _advertisements.value = found.values.toList()
    }

    private fun ScanRecord.toServiceDataMap(): Map<UUID, ByteArray> {
        val out = mutableMapOf<UUID, ByteArray>()
        serviceData?.forEach { (uuid, data) -> out[uuid.uuid] = data }
        return out
    }

    private fun ScanRecord.toManufacturerMap(): Map<Int, ByteArray> {
        val out = mutableMapOf<Int, ByteArray>()
        manufacturerSpecificData?.let { data ->
            for (i in 0 until data.size()) {
                out[data.keyAt(i)] = data.valueAt(i)
            }
        }
        return out
    }

    private fun log(message: String) {
        _log.tryEmit(message)
    }

    private sealed interface GattOp {
        data class Write(
            val bytes: ByteArray,
            val target: UUID?,
            val deferred: CompletableDeferred<Boolean>,
        ) : GattOp

        data class Read(
            val target: UUID,
            val deferred: CompletableDeferred<ByteArray?>,
        ) : GattOp
    }

    private class ChunkRejected : Exception()

    companion object {
        private val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805F9B34FB")

        private const val REQUESTED_MTU = 247
        private const val MIN_CHUNK = 20
        private const val MAX_CHUNK = 244
        private const val WRITE_INTERVAL_MS = 50L
        private const val NO_RESPONSE_SETTLE_MS = 25L
        private const val CONNECT_TIMEOUT_MS = 15_000L
        private const val READ_TIMEOUT_MS = 2_500L

        /**
         * A scan left running is the classic BLE battery bug; the default stops itself.
         *
         * 30 s rather than 15: cheap coolers advertise intermittently (they stop while charging or
         * while another app holds the link), and a window that closes in between looks like a bug.
         */
        const val DEFAULT_SCAN_MS = 30_000L
    }
}
