package dev.cooler.control.util

import android.util.Log

/**
 * In-process log ring that the app can export itself.
 *
 * `logcat` is not reliably readable from an app process (and never for other processes), so the
 * messages that matter for bug reports are mirrored here. Everything still goes to `Log` as before.
 */
object AppLog {

    private const val MAX_LINES = 3000

    private val lines = ArrayDeque<String>()

    fun d(tag: String, message: String) {
        Log.d(tag, message)
        push("D", tag, message)
    }

    fun i(tag: String, message: String) {
        Log.i(tag, message)
        push("I", tag, message)
    }

    fun w(tag: String, message: String) {
        Log.w(tag, message)
        push("W", tag, message)
    }

    fun e(tag: String, message: String, error: Throwable? = null) {
        Log.e(tag, message, error)
        push("E", tag, error?.let { "$message: ${it.javaClass.simpleName} ${it.message}" } ?: message)
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")

    @Synchronized
    fun size(): Int = lines.size

    @Synchronized
    fun clear() = lines.clear()

    @Synchronized
    private fun push(level: String, tag: String, message: String) {
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast("${clock()} $level/$tag $message")
    }

    private fun clock(): String {
        val millis = android.os.SystemClock.elapsedRealtime()
        val seconds = millis / 1000
        return "%02d:%02d.%03d".format(seconds / 60, seconds % 60, millis % 1000)
    }
}
