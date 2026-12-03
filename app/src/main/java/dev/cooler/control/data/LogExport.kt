package dev.cooler.control.data

import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.FileProvider
import dev.cooler.control.util.AppLog
import dev.cooler.control.util.CrashGuard
import dev.cooler.control.transport.ChannelTrace
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Bundles everything needed to diagnose a field problem into one text file and hands it to the
 * share sheet.
 *
 * The file is written to the app's own cache and exposed through [FileProvider]; nothing leaves the
 * device until the user picks a target in the chooser.
 */
object LogExport {

    fun share(context: Context, state: CoolerUiState, appVersion: String) {
        val payload = buildPayload(state, appVersion)
        val dir = File(context.cacheDir, "logs").apply { runCatching { mkdirs() } }
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        val file = File(dir, "cooler-log-$stamp.txt")
        runCatching { file.writeText(payload) }

        val uri = runCatching {
            FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        }.getOrNull() ?: run {
            AppLog.w(TAG, "FileProvider unavailable; cannot share")
            return
        }

        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "散热器控制日志 $stamp")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching {
            context.startActivity(
                Intent.createChooser(send, "导出日志").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { AppLog.w(TAG, "share failed: ${it.message}") }
    }

    /** Also used by the crash handler, so a crash report carries the same context. */
    fun buildPayload(state: CoolerUiState, appVersion: String): String = buildString {
        appendLine("散热器控制 · 诊断包")
        appendLine("生成时间: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())}")
        appendLine("应用版本: $appVersion")
        appendLine("系统: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("机型: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine()

        appendLine("== 会话 ==")
        appendLine("阶段: ${state.phase}")
        appendLine("品牌: ${state.brand.id}  型号: ${state.model ?: "-"}")
        appendLine("设备: ${state.deviceName ?: "-"} [${state.address ?: "-"}]")
        appendLine("能力: ${state.capabilities.joinToString { it.name }}")
        appendLine("协议实现: ${if (state.protocolIncluded) "有" else "无"}")
        appendLine("最后错误: ${state.lastError ?: "-"}")
        appendLine("状态: ${state.telemetry}")
        appendLine()

        appendLine("== 应用日志（${AppLog.size()} 行） ==")
        appendLine(AppLog.dump())
        appendLine()

        appendLine("== 控制通道收发（${ChannelTrace.size()} 行） ==")
        appendLine(ChannelTrace.dump())
        appendLine()

        val crashes = CrashGuard.reports()
        appendLine("== 崩溃报告（${crashes.size} 份） ==")
        if (crashes.isEmpty()) {
            appendLine("（无）")
        } else {
            crashes.forEach { report ->
                appendLine("--- ${report.name} ---")
                appendLine(runCatching { report.readText() }.getOrDefault("（读取失败）"))
            }
        }
    }

    private const val TAG = "LogExport"
}
