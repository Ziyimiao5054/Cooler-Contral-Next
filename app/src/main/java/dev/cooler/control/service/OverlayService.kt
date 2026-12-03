package dev.cooler.control.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.IBinder
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import dev.cooler.control.data.DeviceRepository
import dev.cooler.control.data.CoolerUiState
import dev.cooler.control.data.formatTemp
import dev.cooler.control.data.formatUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlin.math.abs

/**
 * Small always-on-top readout: cold side, hot side and current power.
 *
 * Ported from the source project's overlay. Deliberately built with plain Views instead of Compose:
 * an overlay window has no Activity and no lifecycle owner, so a Compose tree there would need its
 * own `ViewTreeLifecycleOwner`/`SavedStateRegistry` plumbing for a four-line readout.
 *
 * Drag to move (position is remembered), double-tap to close.
 */
class OverlayService : Service() {

    companion object {
        @Volatile
        var isRunning = false
            private set

        private const val PREFS = "overlay_position"
        private const val KEY_X = "x"
        private const val KEY_Y = "y"

        fun start(context: Context) {
            runCatching { context.startService(Intent(context, OverlayService::class.java)) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, OverlayService::class.java)) }
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private lateinit var windowManager: WindowManager
    private var root: View? = null
    private var params: WindowManager.LayoutParams? = null

    private lateinit var coldView: TextView
    private lateinit var hotView: TextView
    private lateinit var powerView: TextView

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        show()
        scope.launch {
            DeviceRepository.get(applicationContext).state.collect { render(it) }
        }
    }

    override fun onDestroy() {
        isRunning = false
        params?.let {
            getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt(KEY_X, it.x)
                .putInt(KEY_Y, it.y)
                .apply()
        }
        scope.cancel()
        root?.let { view -> runCatching { windowManager.removeView(view) } }
        root = null
        super.onDestroy()
    }

    private fun show() {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(8), dp(6), dp(8), dp(6))
            background = GradientDrawable().apply {
                cornerRadius = dp(10).toFloat()
                setColor(0xB3000000.toInt())
            }
        }
        coldView = addRow(card, "冷端")
        hotView = addRow(card, "热端")
        powerView = addRow(card, "功率")

        val prefs = getSharedPreferences(PREFS, MODE_PRIVATE)
        val layout = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = prefs.getInt(KEY_X, dp(12))
            y = prefs.getInt(KEY_Y, dp(120))
        }
        params = layout

        card.setOnTouchListener(object : View.OnTouchListener {
            private var downX = 0f
            private var downY = 0f
            private var startX = 0
            private var startY = 0
            private var moved = false
            private var lastTapAt = 0L

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        downX = event.rawX
                        downY = event.rawY
                        startX = layout.x
                        startY = layout.y
                        moved = false
                        return true
                    }

                    MotionEvent.ACTION_MOVE -> {
                        if (abs(event.rawX - downX) > dp(6) ||
                            abs(event.rawY - downY) > dp(6)
                        ) {
                            moved = true
                        }
                        val metrics = resources.displayMetrics
                        val maxX = (metrics.widthPixels - card.width).coerceAtLeast(0)
                        val maxY = (metrics.heightPixels - card.height).coerceAtLeast(0)
                        layout.x = (startX + (event.rawX - downX).toInt()).coerceIn(0, maxX)
                        layout.y = (startY + (event.rawY - downY).toInt()).coerceIn(0, maxY)
                        runCatching { windowManager.updateViewLayout(card, layout) }
                        return true
                    }

                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            val now = SystemClock.uptimeMillis()
                            if (now - lastTapAt < 300L) {
                                stopSelf()
                            } else {
                                lastTapAt = now
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        val added = runCatching { windowManager.addView(card, layout) }.isSuccess
        if (!added) {
            stopSelf()
            return
        }
        root = card
    }

    private fun addRow(parent: LinearLayout, label: String): TextView {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(2), 0, 0)
        }
        row.addView(
            TextView(this).apply {
                text = label
                setTextColor(0xFFB4B4B4.toInt())
                textSize = 9f
            },
            LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f),
        )
        val value = TextView(this).apply {
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 11f
            typeface = Typeface.MONOSPACE
        }
        row.addView(
            value,
            LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { leftMargin = dp(8) },
        )
        parent.addView(row)
        return value
    }

    private fun render(state: CoolerUiState) {
        val telemetry = state.telemetry
        val connected = state.connected
        coldView.text = if (connected) formatTemp(telemetry.coldTempC) else "--"
        hotView.text = if (connected) formatTemp(telemetry.hotTempC) else "--"
        powerView.text = if (connected) formatUnit(telemetry.powerW, "W", 1) else "--"
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
