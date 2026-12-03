package dev.cooler.control.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/** Project home. Kept as a constant so the sheet and the licence screen cannot drift apart. */
private const val PROJECT_URL = "https://github.com/Ziyimiao5054/Cooler-Contral-Next"

/**
 * About sheet: version, what the build can do, licence, project home.
 *
 * The build note is computed, not hard-coded — the same APK may or may not carry vendor protocol
 * implementations, and saying which one you are looking at is more useful than a slogan.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AboutSheet(
    appVersion: String,
    protocolIncluded: Boolean,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var licencesOpen by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("散热器控制", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "版本 " + appVersion.ifBlank { "未知" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    if (protocolIncluded) "本构建含厂商协议实现" else "本构建不含厂商协议实现",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            Text(
                "一款 MIT 开源的半导体散热器控制软件。",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "非红魔或燃冰官方产品，名称仅用于说明所适用的产品对象，与其无隶属或背书关系。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedButton(
                onClick = { licencesOpen = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("开源许可")
            }

            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(PROJECT_URL)).apply {
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            },
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("打开项目主页")
            }

            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
        }
    }

    if (licencesOpen) {
        LicencesSheet(onDismiss = { licencesOpen = false })
    }
}

private data class LicenceEntry(val name: String, val licence: String, val note: String)

/**
 * Every third-party component this build actually ships.
 *
 * Read off `gradle/libs.versions.toml` rather than copied from a template — a licence screen that
 * lists something the APK does not contain is worse than no screen at all. The project's own MIT
 * grant and the reference app it took its layout cues from are deliberately not listed here.
 */
private val LICENCED_COMPONENTS = listOf(
    LicenceEntry(
        "AndroidX / Jetpack Compose",
        "Apache License 2.0",
        "material3、ui、foundation、activity、lifecycle、core、navigation",
    ),
    LicenceEntry("Kotlin / kotlinx.coroutines", "Apache License 2.0", "JetBrains s.r.o."),
    LicenceEntry(
        "colorpicker-compose",
        "Apache License 2.0",
        "skydoves · HSV 色盘与亮度滑条",
    ),
    LicenceEntry(
        "Material Symbols",
        "Apache License 2.0",
        "界面图标（power_settings_new、mode_heat、ac_unit、tune 等）",
    ),
)

/** Licence list: third-party components only. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LicencesSheet(onDismiss: () -> Unit) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("开源许可", style = MaterialTheme.typography.headlineSmall)
            Text(
                "本应用包含以下第三方组件，按各自许可证使用。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LICENCED_COMPONENTS.forEach { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(entry.name, style = MaterialTheme.typography.titleSmall)
                    Text(
                        entry.licence,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        entry.note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                "协议实现来自蓝牙 HCI 抓包与逆向分析，为独立实现；未包含任何第三方实现的源码。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("关闭") }
        }
    }
}
