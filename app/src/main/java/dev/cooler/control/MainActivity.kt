package dev.cooler.control

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.cooler.control.data.DeviceRepository
import dev.cooler.control.data.ThemeMode
import dev.cooler.control.data.UiPreferences
import dev.cooler.control.permissions.missingBlePermissions
import dev.cooler.control.data.LogExport
import dev.cooler.control.service.CoolerService
import dev.cooler.control.service.OverlayService
import dev.cooler.control.ui.CoolerActions
import dev.cooler.control.ui.CoolerScreen
import dev.cooler.control.ui.theme.CoolerTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            val context = LocalContext.current
            val uiPreferences = remember { UiPreferences.get(context) }
            val dynamicColor by uiPreferences.dynamicColor.collectAsStateWithLifecycle()
            val themeMode by uiPreferences.themeMode.collectAsStateWithLifecycle()
            val darkTheme = when (themeMode) {
                ThemeMode.SYSTEM -> isSystemInDarkTheme()
                ThemeMode.DARK -> true
                ThemeMode.LIGHT -> false
            }

            CoolerTheme(darkTheme = darkTheme, dynamicColor = dynamicColor) {
                val repository = remember { DeviceRepository.get(context) }
                val state by repository.state.collectAsStateWithLifecycle()

                val appVersion = remember {
                    runCatching {
                        context.packageManager.getPackageInfo(context.packageName, 0).versionName
                    }.getOrNull().orEmpty()
                }

                val permissionLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestMultiplePermissions(),
                ) { grant ->
                    // The foreground service needs BLUETOOTH_CONNECT at promotion time, so it is
                    // started from the callback rather than alongside the request.
                    if (grant.values.all { it }) {
                        CoolerService.start(context)
                        repository.startScan()
                    }
                }

                LaunchedEffect(Unit) {
                    val missing = missingBlePermissions(context)
                    if (missing.isNotEmpty()) {
                        permissionLauncher.launch(missing)
                    } else {
                        CoolerService.start(context)
                        repository.startScan()
                    }
                }

                val overlayEnabled by uiPreferences.overlayEnabled.collectAsStateWithLifecycle()

                // The overlay needs "display over other apps"; the switch only sticks once it is
                // granted, and the service follows the persisted flag on every change.
                LaunchedEffect(overlayEnabled) {
                    if (overlayEnabled && Settings.canDrawOverlays(context)) {
                        OverlayService.start(context)
                    } else {
                        OverlayService.stop(context)
                    }
                }

                val actions = remember(repository) {
                    CoolerActions(
                        startScan = repository::startScan,
                        stopScan = repository::stopScan,
                        connect = repository::connect,
                        disconnect = repository::disconnect,
                        setFilter = repository::setFilter,
                        setPower = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetPower(it)) },
                        setGear = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetGear(it)) },
                        setLevel = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetLevel(it)) },
                        setTempControl = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetTempControl(it)) },
                        setTargetTemp = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetTargetTemp(it)) },
                        setPowerTarget = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetPowerTarget(it)) },
                        setVoltage = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetVoltageSetpoint(it)) },
                        setOverclock = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetOverclock(it)) },
                        setFanPwm = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetFanPwm(it)) },
                        setTecPwm = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetTecPwm(it)) },
                        setLight = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetLight(it)) },
                        setBoost = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetBoost(it)) },
                        setLightMode = { mode, color ->
                            repository.apply(
                                dev.cooler.control.protocol.CoolerControl.SetLightMode(mode, color),
                            )
                        },
                        setOverheatLimit = { repository.apply(dev.cooler.control.protocol.CoolerControl.SetOverheatLimit(it)) },
                        clearError = repository::clearError,
                    )
                }

                CoolerScreen(
                    state = state,
                    actions = actions,
                    appVersion = appVersion,
                    themeMode = themeMode,
                    onThemeModeChange = uiPreferences::setThemeMode,
                    dynamicColorEnabled = dynamicColor,
                    onDynamicColorChange = uiPreferences::setDynamicColor,
                    overlayEnabled = overlayEnabled,
                    onOverlayChange = { enabled ->
                        if (enabled && !Settings.canDrawOverlays(context)) {
                            // Ask the system for the overlay grant instead of silently failing.
                            openOverlaySettings(context)
                        } else {
                            uiPreferences.setOverlayEnabled(enabled)
                        }
                    },
                    onExportLogs = { LogExport.share(context, state, appVersion) },
                    onOpenBluetoothSettings = { openBluetoothSettings(context) },
                )
            }
        }
    }
}

/** The system owns pairing and the ACL link, so this only offers a shortcut to system settings. */
private fun openBluetoothSettings(context: Context) {
    runCatching { context.startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
}

/** Overlay permission is granted per-app in a system screen, not by a runtime dialog. */
private fun openOverlaySettings(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}
