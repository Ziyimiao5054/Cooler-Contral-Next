package dev.cooler.control.data

import android.content.Context
import android.os.SystemClock
import dev.cooler.control.brand.DeviceBrand
import dev.cooler.control.brand.BrandRegistry
import dev.cooler.control.brand.DeviceFilter
import dev.cooler.control.brand.DeviceMatch
import dev.cooler.control.brand.DeviceMatcher
import dev.cooler.control.brand.DiscoveredDevice
import dev.cooler.control.brand.ScannedAdvertisement
import dev.cooler.control.brand.matchAll
import dev.cooler.control.protocol.CoolerControl
import dev.cooler.control.protocol.CoolerProtocol
import dev.cooler.control.protocol.CoolerTelemetry
import dev.cooler.control.protocol.ConnectionPhase
import dev.cooler.control.protocol.ProtocolEvent
import dev.cooler.control.protocol.ProtocolFactory
import dev.cooler.control.protocol.ProtocolWrite
import dev.cooler.control.protocol.field
import dev.cooler.control.protocol.touchedFields
import dev.cooler.control.protocol.withField
import dev.cooler.control.transport.BleClient
import dev.cooler.control.transport.BleState
import dev.cooler.control.transport.ChannelTrace
import dev.cooler.control.util.AppLog
import dev.cooler.control.util.shortUuid16
import dev.cooler.control.util.toHexSpaced
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Owns the control session for whichever cooler the user picked.
 *
 * Layering rule: this class knows the *brand framework* (matcher, registry, protocol factory) and
 * the *transport*, but no brand's wire format. Everything device-specific goes through
 * [CoolerProtocol].
 */
class DeviceRepository private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val ble = BleClient(appContext)
    private val factory = ProtocolFactory()
    private val registry: BrandRegistry = BrandRegistry.builtin(factory)
    private val matcher: DeviceMatcher = registry.matcher()
    private val history: DeviceHistory = DeviceHistory.get(appContext)

    /** Address to re-attach to automatically, taken from the last successful connection. */
    private var autoConnectAddress: String? = history.lastAddress

    /** One shot per process: a failed auto-connect must not loop. */
    private var autoConnectDone = false

    private val _state = MutableStateFlow(CoolerUiState())
    val state: StateFlow<CoolerUiState> = _state.asStateFlow()

    private val loggedAddresses = mutableSetOf<String>()
    private var sawScanning = false

    /** field name → `elapsedRealtime` until which the locally applied value wins. */
    private val optimisticUntil = mutableMapOf<String, Long>()

    private var protocol: CoolerProtocol? = null
    private var match: DeviceMatch? = null
    private var attachedAddress: String? = null
    private var attachedName: String = ""
    private var manualDisconnect = false
    private var reconnectAttempts = 0
    private var pollJob: Job? = null
    private var reconnectJob: Job? = null

    init {
        scope.launch {
            ble.advertisements.collect { advertisements -> publishDevices(advertisements) }
        }
        scope.launch {
            ble.scanning.collect { scanning ->
                if (!scanning && sawScanning) {
                    // One line per scan round: enough to tell "radio quiet" from "nothing matched"
                    // in a field report, without logging every advertisement.
                    val total = ble.advertisements.value.size
                    val rows = matcher.matchAll(ble.advertisements.value)
                    val matched = rows.count { it.match != null }
                    AppLog.i("DeviceRepository", "扫描结束：收到 $total 台广播，识别 $matched 台")
                    if (matched == 0 && rows.isNotEmpty()) {
                        // Field-debug aid: "my cooler is missing" is indistinguishable from "the
                        // radio heard nothing" unless the raw names are visible somewhere.
                        val names = rows.map { it.name.ifBlank { "<无名>" } }.take(12)
                        AppLog.i("DeviceRepository", "未识别设备：${names.joinToString(", ")}")
                    }
                }
                if (scanning) sawScanning = true
                _state.update { it.copy(scanning = scanning) }
            }
        }
        scope.launch {
            ble.state.collect { bleState -> onTransportState(bleState) }
        }
        scope.launch {
            ble.notifications.collect { chunk -> onChunk(chunk) }
        }
        scope.launch {
            ble.log.collect { line -> logNote(line) }
        }
    }

    // ------------------------------------------------------------------ discovery

    fun startScan() {
        if (!ble.hasPermissions()) {
            _state.update { it.copy(lastError = "缺少蓝牙权限") }
            return
        }
        loggedAddresses.clear()
        ble.startScan()
    }

    fun stopScan() = ble.stopScan()

    /** Replaces the active filter; the scanner list re-sorts immediately. */
    fun setFilter(filter: DeviceFilter) {
        _state.update { current ->
            val rows = matcher.matchAll(ble.advertisements.value)
            current.copy(filter = filter, devices = matcher.applyFilter(rows, filter))
        }
    }

    private fun publishDevices(advertisements: List<ScannedAdvertisement>) {
        val rows = matcher.matchAll(advertisements)

        // Log only newly seen addresses: the scanner re-reports every ~200 ms and logcat would
        // otherwise be unusable exactly when a field report is being captured.
        for (row in rows) {
            val identification = row.match ?: continue
            if (loggedAddresses.add(row.address)) {
                AppLog.d(
                    "DeviceRepository",
                    "discovered ${row.name} [${row.address}] brand=${identification.brand.id}" +
                        " model=${identification.model} by=${identification.matchedBy}" +
                        " protocol=${identification.protocolId}",
                )
            }
        }

        _state.update { current ->
            current.copy(devices = matcher.applyFilter(rows, current.filter))
        }

        maybeAutoConnect(rows)
    }

    /**
     * Re-attaches to the cooler used last time as soon as its advertisement shows up.
     *
     * Runs at most once per process and only for a device the registry can actually drive; the
     * user can always disconnect, which forgets the address (see [DeviceHistory.clear]).
     */
    private fun maybeAutoConnect(rows: List<DiscoveredDevice>) {
        if (autoConnectDone) return
        val address = autoConnectAddress ?: return
        val candidate = rows.firstOrNull { it.address == address } ?: return
        autoConnectDone = true
        if (!candidate.supported) {
            AppLog.w("DeviceRepository", "auto-connect skipped: $address has no protocol")
            return
        }
        AppLog.i("DeviceRepository", "auto-connect to ${candidate.name} [$address]")
        connect(candidate)
    }

    // ------------------------------------------------------------------ connection

    fun connect(device: DiscoveredDevice) {
        val deviceMatch = device.match
        val gatt = deviceMatch?.gattProfile
        if (deviceMatch == null || gatt == null) {
            _state.update { it.copy(lastError = "该设备没有可用的控制通道") }
            return
        }
        val included = factory.supports(deviceMatch.protocolId)
        val impl = factory.create(deviceMatch.protocolId)
        manualDisconnect = false
        autoConnectDone = true
        reconnectAttempts = 0
        match = deviceMatch
        attachedAddress = device.address
        attachedName = device.name
        protocol = impl
        impl.reset()
        history.remember(device.address, device.name, deviceMatch.protocolId)

        // The implementation is the source of truth for capabilities: a brand profile can only
        // guess before connecting, and a stale guess is exactly how controls go missing.
        val capabilities = impl.capabilities.ifEmpty { deviceMatch.capabilities }

        _state.update {
            it.copy(
                phase = ConnectionPhase.CONNECTING,
                deviceName = device.name,
                address = device.address,
                brand = deviceMatch.brand,
                model = deviceMatch.model,
                capabilities = capabilities,
                protocolIncluded = included,
                telemetry = dev.cooler.control.protocol.CoolerTelemetry(
                    model = deviceMatch.model,
                    firmware = deviceMatch.firmware,
                ),
                lastError = null,
            )
        }
        ble.connect(device.address, device.name, gatt)
    }

    fun disconnect() {
        manualDisconnect = true
        autoConnectDone = true
        autoConnectAddress = null
        // An explicit disconnect is a decision: forget the device so the next launch stays quiet.
        history.clear()
        reconnectJob?.cancel()
        stopPolling()
        protocol?.reset()
        ble.disconnect()
        resetDevice(ConnectionPhase.IDLE)
    }

    /**
     * Drops every trace of the previous device.
     *
     * Without this the hero keeps rendering the last telemetry and the last brand/model while the
     * status already says 未连接 — stale readings look live.
     */
    private fun resetDevice(phase: ConnectionPhase, error: String? = null) {
        _state.update {
            it.copy(
                phase = phase,
                deviceName = null,
                address = null,
                brand = DeviceBrand.UNKNOWN,
                model = null,
                capabilities = emptySet(),
                protocolIncluded = false,
                telemetry = CoolerTelemetry(),
                lastError = error,
            )
        }
    }

    fun clearError() = _state.update { it.copy(lastError = null) }


    private fun onTransportState(bleState: BleState) {
        when (bleState) {
            is BleState.Connecting -> _state.update { it.copy(phase = ConnectionPhase.CONNECTING) }

            is BleState.Connected -> {
                reconnectAttempts = 0
                // READY is reached as soon as the GATT channel is usable. This device family has no
                // auth handshake — `onConnected()` only emits read frames — so waiting for those
                // writes to land would strand the UI in "handshaking" whenever one times out.
                _state.update { it.copy(phase = ConnectionPhase.READY, lastError = null) }
                startPolling()
                scope.launch { readInitialState() }
                scope.launch { sendHandshake() }
            }

            is BleState.Disconnected -> {
                stopPolling()
                protocol?.reset()
                resetDevice(
                    phase = if (bleState.reason == null) ConnectionPhase.IDLE else ConnectionPhase.FAILED,
                    error = bleState.reason,
                )
                scheduleReconnect()
            }

            is BleState.Failed -> {
                stopPolling()
                protocol?.reset()
                resetDevice(ConnectionPhase.FAILED, bleState.message)
                if (!bleState.terminal) scheduleReconnect()
            }

            BleState.Idle -> _state.update { it.copy(phase = ConnectionPhase.IDLE) }
        }
    }

    private suspend fun sendHandshake() {
        val impl = protocol ?: return
        for (frame in impl.onConnected()) {
            // Best effort: the poll loop re-reads everything anyway.
            if (!send(frame, "握手")) break
        }
    }

    /**
     * Reads the protocol's state characteristics, newest-first, before any control is written.
     *
     * The GATT stack serialises these against pending writes, so a read never interleaves with a
     * command mid-flight.
     */
    private suspend fun readInitialState() {
        val impl = protocol ?: return
        val targets = runCatching { impl.initialReads() }.getOrElse { emptyList() }
        if (targets.isEmpty()) return
        for (target in targets) {
            val value = ble.read(target) ?: continue
            ChannelTrace.rx(value)
            val events = runCatching { impl.onRead(target, value) }.getOrElse { emptyList() }
            events.forEach(::applyEvent)
        }
        AppLog.d("DeviceRepository", "回读完成：${targets.size} 个特征")
    }
    /**
     * Reconnect with a growing backoff. A cooler that is unplugged must not be hammered: each
     * attempt waits longer, and the budget is finite so the radio goes quiet again.
     */
    private fun scheduleReconnect() {
        val address = attachedAddress ?: return
        val name = attachedName
        val deviceMatch = match ?: return
        if (manualDisconnect || reconnectAttempts >= BACKOFF_MS.size) return
        val gatt = deviceMatch.gattProfile ?: return

        reconnectJob?.cancel()
        val wait = BACKOFF_MS[reconnectAttempts]
        reconnectAttempts++
        logNote("自动重连 $reconnectAttempts/${BACKOFF_MS.size}，${wait / 1000}s 后")
        reconnectJob = scope.launch {
            delay(wait)
            if (manualDisconnect || attachedAddress != address) return@launch
            _state.update { it.copy(phase = ConnectionPhase.CONNECTING) }
            ble.connect(address, name, gatt)
        }
    }

    // -------------------------------------------------------------------- traffic

    private fun onChunk(chunk: ByteArray) {
        ChannelTrace.rx(chunk)
        val impl = protocol ?: return
        val events = runCatching { impl.onBytes(chunk) }.getOrElse { error ->
            logNote("解析失败：${error.message}")
            emptyList()
        }
        events.forEach(::applyEvent)
    }

    private fun applyEvent(event: ProtocolEvent) {
        when (event) {
            is ProtocolEvent.Telemetry -> _state.update {
                it.copy(telemetry = mergeTelemetry(event.snapshot, it.telemetry))
            }

            ProtocolEvent.Ready -> _state.update { it.copy(phase = ConnectionPhase.READY) }

            is ProtocolEvent.Failed -> _state.update { it.copy(lastError = event.reason) }

            is ProtocolEvent.Log -> logNote(
                buildString {
                    append(event.direction.name)
                    if (event.text.isNotBlank()) append(' ').append(event.text)
                    if (event.note.isNotBlank()) append(' ').append(event.note)
                },
            )
        }
    }

    private suspend fun send(write: ProtocolWrite, note: String = ""): Boolean {
        ChannelTrace.tx(write.payload)
        ChannelTrace.info(
            (if (note.isEmpty()) "" else "$note ") + shortTag(write) +
                " " + write.payload.toHexSpaced(),
        )
        val accepted = runCatching {
            ble.write(write.payload, write.characteristic)
        }.getOrElse { error ->
            logNote("发送失败：${error.message}")
            false
        }
        if (!accepted) logNote("写入未确认：$note")
        return accepted
    }

    /** `1011` for standard base UUIDs, so a log line still fits on screen. */
    private fun shortTag(write: ProtocolWrite): String =
        write.characteristic.shortUuid16()?.let { "%04X".format(it) } ?: write.characteristic.toString()

    /** Sends one semantic control to the connected device. */
    fun apply(control: CoolerControl) {
        val impl = protocol ?: return
        val write = runCatching { impl.encode(control) }.getOrNull()
        if (write == null) {
            logNote("该设备不支持：$control")
            return
        }
        // Optimistic: the screen reflects the tap at once; the device's next event corrects it.
        // Anything the device reports for these fields is ignored until it confirms or the hold
        // window expires, otherwise a poll landing between tap and firmware would flash the old
        // value back (the "3 -> 2 -> 3" flicker).
        val now = SystemClock.elapsedRealtime()
        control.touchedFields().forEach { optimisticUntil[it] = now + OPTIMISTIC_HOLD_MS }
        _state.update { it.copy(telemetry = it.telemetry.applied(control)) }
        scope.launch { send(write, control.javaClass.simpleName) }
    }

    /**
     * Blends a device snapshot with locally held values.
     *
     * A field leaves the hold as soon as the device reports the same value (confirmation), or when
     * the window expires (the write was refused — accept reality).
     */
    private fun mergeTelemetry(incoming: CoolerTelemetry, current: CoolerTelemetry): CoolerTelemetry {
        if (optimisticUntil.isEmpty()) return incoming
        val now = SystemClock.elapsedRealtime()
        var merged = incoming
        for ((field, until) in optimisticUntil.toList()) {
            if (now > until) {
                optimisticUntil.remove(field)
                continue
            }
            val local = current.field(field)
            if (incoming.field(field) == local) {
                optimisticUntil.remove(field)
                continue
            }
            merged = merged.withField(field, local)
        }
        return merged
    }

    // -------------------------------------------------------------------- polling

    private fun startPolling() {
        stopPolling()
        pollJob = scope.launch {
            while (isActive) {
                protocol?.pollFrame()?.let { send(it, "轮询") }
                delay(POLL_INTERVAL_MS)
            }
        }
    }
    private fun stopPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    /** One place for diagnostics: the process-wide ring that also feeds the exported report. */
    private fun logNote(note: String) = ChannelTrace.info(note)

    /** Waits until the channel is usable, for actions fired from a cold start. */
    suspend fun awaitReady(timeoutMs: Long = 8_000): Boolean =
        withTimeoutOrNull(timeoutMs) {
            while (!_state.value.connected) delay(120)
            true
        } ?: false

    companion object {
        private const val POLL_INTERVAL_MS = 1_000L

        /**
         * How long a locally applied value survives a contradicting device report.
         *
         * Must cover: queue wait + write + the device's own poll/notify cycle. Firmware here
         * applies a write on its next 0.7–1 s cycle, and the write may sit behind the initial
         * read-back, so 5 s is the safe floor.
         */
        private const val OPTIMISTIC_HOLD_MS = 5_000L

        /** 2s / 6s / 20s, then give up until the user acts. */
        private val BACKOFF_MS = longArrayOf(2_000L, 6_000L, 20_000L)

        @Volatile
        private var instance: DeviceRepository? = null

        fun get(context: Context): DeviceRepository =
            instance ?: synchronized(this) {
                instance ?: DeviceRepository(context).also {
                    instance = it
                    AppLog.d("DeviceRepository", "created; protocols=${it.factory.registeredIds}")
                }
            }
    }
}
