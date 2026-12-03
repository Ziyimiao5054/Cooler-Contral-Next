package dev.cooler.control.data

import dev.cooler.control.brand.DeviceBrand
import dev.cooler.control.brand.DeviceFilter
import dev.cooler.control.brand.DiscoveredDevice
import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.ConnectionPhase
import dev.cooler.control.protocol.CoolerControl
import dev.cooler.control.protocol.CoolerTelemetry
import dev.cooler.control.protocol.LightMode

/**
 * Everything the UI reads.
 *
 * Deliberately brand-agnostic: the screen never sees a register address, a vendor enum or a byte
 * offset. All device differences arrive as [capabilities] plus nullable [telemetry] fields, so a
 * brand without (say) a TEC PWM simply never renders that row.
 */
data class CoolerUiState(
    val phase: ConnectionPhase = ConnectionPhase.IDLE,
    val deviceName: String? = null,
    val address: String? = null,
    val brand: DeviceBrand = DeviceBrand.UNKNOWN,
    val model: String? = null,

    val capabilities: Set<Capability> = emptySet(),

    /** False when the build carries no implementation for this device's protocol. */
    val protocolIncluded: Boolean = false,

    val telemetry: CoolerTelemetry = CoolerTelemetry(),

    val scanning: Boolean = false,
    val devices: List<DiscoveredDevice> = emptyList(),
    val filter: DeviceFilter = DeviceFilter(),

    val lastError: String? = null,
) {
    val connected: Boolean get() = phase == ConnectionPhase.READY

    /** Controls are only offered once the channel is up *and* an implementation exists. */
    val canControl: Boolean get() = connected && protocolIncluded

    fun supports(capability: Capability): Boolean = canControl && capability in capabilities

    val hasAnyReading: Boolean
        get() = telemetry.coldTempC != null || telemetry.hotTempC != null ||
            telemetry.powerW != null || telemetry.fanRpm != null

    /**
     * The hero card's headline. Deliberately free of diagnostics: a failed connection reads as
     * "未连接", never as "连接超时（15 秒）" or "status=8" — the raw reason stays in [lastError] for
     * the exported report.
     */
    val headline: String
        get() = when (phase) {
            ConnectionPhase.CONNECTING, ConnectionPhase.HANDSHAKING -> "连接中"
            ConnectionPhase.READY -> "已连接"
            else -> "未连接"
        }
}

/** Hard limits shared by the UI and the repository. Concrete devices may narrow these. */
object CoolerRanges {
    val GEARS = listOf(1, 2, 3)
    const val TARGET_C_MIN = -32f
    const val TARGET_C_MAX = 32f

    /** Power ceiling in normal operation. */
    const val POWER_MAX = 40f

    /**
     * Power ceiling while overclocking. Deliberately **not** the voltage-limited maximum: the
     * cooler can be driven hotter, but the headroom above this point is what cooks the TEC and the
     * connector, so the app stops here.
     */
    const val POWER_MAX_OVERCLOCK = 50f
    const val POWER_MIN = 0f
    const val VOLTAGE_MIN = 0f
    const val VOLTAGE_MAX = 15f

    /**
     * Voltage the cooler is driven at while overclocking.
     *
     * The TEC draws roughly `V²`, and this family reaches ~60 W at a 15 V setpoint. Capping the
     * overclock at 50 W therefore means `15 · √(50/60) ≈ 13.7 V`, which is the value used here —
     * driving it to 15 V just because the hardware allows it is what the headroom warning was
     * about.
     */
    const val OVERCLOCK_VOLTS = 13.7f

    /** Gear the cooler falls back to when overclock is switched off. */
    const val DEFAULT_GEAR = 3
    const val PWM_MIN = 0
    const val PWM_MAX = 100
    const val OVERHEAT_C_MIN = 40f
    const val OVERHEAT_C_MAX = 85f

    /**
     * NTC channels that are not populated read back near absolute zero. Anything under this is
     * "no sensor", not a temperature, and is rendered as a dash.
     */
    const val IMPLAUSIBLE_C = -100f
}

/** Formats a temperature, hiding unconnected NTC channels. */
fun formatTemp(value: Float?): String = when {
    value == null -> "—"
    value < CoolerRanges.IMPLAUSIBLE_C -> "—"
    else -> String.format(java.util.Locale.US, "%.1f °C", value)
}

/** Formats a decimal reading, or a dash when the device does not report it. */
fun formatUnit(value: Float?, unit: String, decimals: Int = 2): String =
    if (value == null) "—" else String.format(java.util.Locale.US, "%.${decimals}f $unit", value)

/**
 * Applies the *intent* of [control] locally.
 *
 * The UI must answer the tap immediately — waiting for a BLE round trip makes every switch feel
 * broken. The device's next notification (or poll) overwrites this with the real value, so a
 * rejected write self-corrects within one cycle.
 */
fun CoolerTelemetry.applied(control: CoolerControl): CoolerTelemetry = when (control) {
    is CoolerControl.SetPower -> copy(powerOn = control.on)
    is CoolerControl.SetGear -> copy(gear = control.gear)
    is CoolerControl.SetLevel -> copy(level = control.level)
    is CoolerControl.SetTempControl -> copy(tempControl = control.enabled)
    is CoolerControl.SetTargetTemp -> copy(targetC = control.celsius)
    is CoolerControl.SetVoltageSetpoint -> copy(voltageSetpoint = control.volts)
    is CoolerControl.SetOverclock -> copy(
        overclock = control.enabled,
        // Overclock pins the voltage setpoint, so reflect that immediately as well.
        voltageSetpoint = if (control.enabled) CoolerRanges.OVERCLOCK_VOLTS else voltageSetpoint,
    )
    is CoolerControl.SetFanPwm -> copy(fanPwm = control.percent)
    is CoolerControl.SetTecPwm -> copy(tecPwm = control.percent)
    is CoolerControl.SetLight -> copy(lightOn = control.on)
    is CoolerControl.SetLightMode -> copy(
        lightOn = control.mode != LightMode.OFF,
        lightMode = control.mode,
        lightColor = control.color,
    )
    is CoolerControl.SetBoost -> copy(boost = control.enabled)
    is CoolerControl.SetOverheatLimit -> copy(overheatC = control.celsius)
    is CoolerControl.SetPowerTarget -> this
}
