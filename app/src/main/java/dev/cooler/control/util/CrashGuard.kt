package dev.cooler.control.util

import android.content.Context
import dev.cooler.control.transport.ChannelTrace
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Saves a crash report before the process dies, so a user on another device can still send it.
 *
 * The in-app log ring only lives in memory: without this handler a crash throws away exactly the
 * evidence needed to explain it. Reports land in the app's external files directory, which needs no
 * permission and is included in the debug-log export.
 */
object CrashGuard {

    private const val MAX_REPORTS = 5

    @Volatile
    private var directory: File? = null

    @Volatile
    private var installed = false

    fun install(context: Context) {
        if (installed) return
        val dir = File(context.getExternalFilesDir(null) ?: context.filesDir, "crashes")
        runCatching { dir.mkdirs() }
        directory = dir
        installed = true

        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            runCatching { writeReport(thread, error) }
            previous?.uncaughtException(thread, error)
        }
        AppLog.i("CrashGuard", "installed")
    }

    /** Crash reports that are still on disk, newest first. */
    fun reports(): List<File> =
        directory?.listFiles { file -> file.isFile && file.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?.take(MAX_REPORTS)
            .orEmpty()

    fun latestText(): String? = reports().firstOrNull()?.let { file ->
        runCatching { file.readText() }.getOrNull()
    }

    fun clear() {
        reports().forEach { runCatching { it.delete() } }
    }

    private fun writeReport(thread: Thread, error: Throwable) {
        val dir = directory ?: return
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "crash-$stamp.txt")
        file.writeText(
            buildString {
                appendLine("Cooler Control 崩溃报告")
                appendLine("时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
                appendLine("线程: ${thread.name}")
                appendLine()
                appendLine("== 异常 ==")
                appendLine(error.stackTraceToString())
                appendLine()
                appendLine("== 应用日志（${AppLog.size()} 行）==")
                appendLine(AppLog.dump())
                appendLine()
                appendLine("== 控制通道收发（${ChannelTrace.size()} 行）==")
                appendLine(ChannelTrace.dump())
            },
        )
        trim(dir)
    }

    private fun trim(dir: File) {
        dir.listFiles { file -> file.isFile && file.name.endsWith(".txt") }
            ?.sortedByDescending { it.lastModified() }
            ?.drop(MAX_REPORTS)
            ?.forEach { runCatching { it.delete() } }
    }
}
