package dev.cooler.control.service

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import dev.cooler.control.MainActivity
import dev.cooler.control.R
import dev.cooler.control.data.CoolerUiState
import dev.cooler.control.data.DeviceRepository
import dev.cooler.control.data.formatTemp
import dev.cooler.control.data.formatUnit
import dev.cooler.control.permissions.hasConnectPermission
import dev.cooler.control.util.AppLog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Foreground service that keeps the control channel alive while the app is backgrounded.
 *
 * The BLE link itself is owned by [DeviceRepository]; this service exists so Android does not
 * freeze the process and drop it. The notification doubles as a live readout: cold side and power,
 * refreshed from the session state so the user can check the cooler without opening the app.
 */
class CoolerService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var manager: NotificationManager? = null
    private var contentIntent: PendingIntent? = null

    override fun onCreate() {
        super.onCreate()
        AppLog.d(TAG, "onCreate")
        manager = getSystemService(NotificationManager::class.java)
        contentIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
    }

    /**
     * `startForeground` is deliberately **not** called from `onCreate`.
     *
     * On Android 14+ a `connectedDevice` foreground service requires one of the Bluetooth runtime
     * permissions to already be granted; promoting before the user answers the dialog throws
     * `SecurityException` and takes the process down. So the promotion happens here, after the
     * permission check, and a refusal degrades to "no background keep-alive" instead of a crash.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val repository = DeviceRepository.get(applicationContext)

        if (!hasConnectPermission(this)) {
            AppLog.w(TAG, "BLUETOOTH_CONNECT not granted; not promoting to foreground")
            stopSelf()
            return START_NOT_STICKY
        }
        return try {
            promoteToForeground(describe(repository.state.value))
            scope.launch {
                // Keep the readout current: one notification per state change, silent.
                repository.state.collect { state -> post(describe(state)) }
            }
            START_STICKY
        } catch (error: Exception) {
            AppLog.w(TAG, "startForeground failed: ${error.javaClass.simpleName} ${error.message}")
            stopSelf()
            START_NOT_STICKY
        }
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** `冷端 -13.2 °C · 功率 38.6 W`, or what is missing, or why nothing is shown. */
    private fun describe(state: CoolerUiState): String {
        if (!state.connected) return "未连接 · 等待散热器"
        val parts = mutableListOf<String>()
        state.telemetry.coldTempC?.let { parts += "冷端 ${formatTemp(it)}" }
        state.telemetry.powerW?.let { parts += "功率 ${formatUnit(it, "W", 1)}" }
        state.telemetry.boost?.takeIf { it }?.let { parts += "破坏神" }
        state.telemetry.overclock?.takeIf { it }?.let { parts += "超频" }
        return if (parts.isEmpty()) "已连接 · 读取中" else parts.joinToString(" · ")
    }

    private fun promoteToForeground(text: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = android.app.NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notification_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                description = getString(R.string.notification_channel_desc)
                setShowBadge(false)
            }
            manager?.createNotificationChannel(channel)
        }

        val notification = build(text)
        // connectedDevice type is what Android 14 requires for a Bluetooth-backed service.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, FOREGROUND_TYPE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun post(text: String) {
        runCatching { manager?.notify(NOTIFICATION_ID, build(text)) }
    }

    private fun build(text: String): Notification =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(text)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setContentIntent(contentIntent)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

    companion object {
        private const val TAG = "CoolerService"
        private const val CHANNEL_ID = "cooler_link"
        private const val NOTIFICATION_ID = 1001
        private const val FOREGROUND_TYPE =
            android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE

        fun start(context: Context) {
            val intent = Intent(context, CoolerService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { AppLog.w(TAG, "start failed: ${it.message}") }
        }
    }
}
