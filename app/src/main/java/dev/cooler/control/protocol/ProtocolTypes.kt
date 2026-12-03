package dev.cooler.control.protocol

/**
 * Things a cooler may be able to do. The UI renders controls from this set, so a brand whose
 * implementation lacks a feature simply never shows the corresponding row — no per-brand UI code.
 */
enum class Capability {
    /** Discrete fan/TEC speed steps (1..3, 温控, 功率 …). */
    GEAR,

    /**
     * Continuous intensity level driven by a slider, where the device defines its own anchor
     * points (e.g. 40 / 52 / 64 / 80 for four steps). Distinct from [GEAR], which is a fixed
     * three-way selector.
     */
    LEVEL,

    /** Closed-loop target temperature. */
    TEMP_CONTROL,

    /** Software power governor driving a voltage setpoint. */
    POWER_LOOP,

    /** Voltage setpoint beyond the nominal range. */
    OVERCLOCK,

    /** Explicit fan PWM percentage. */
    FAN_PWM,

    /** Explicit TEC (cooling) PWM percentage. */
    TEC_PWM,

    /** LED / lighting toggle. */
    LIGHT,

    /**
     * Lighting has effects and a user-pickable colour (rainbow / breathing / steady + RGB), not just
     * a single on-off switch.
     */
    LIGHT_COLOR,

    /**
     * A "full blast" mode that overrides the manual level (RedMagic calls it 破坏神). While it is
     * on, the level control is locked.
     */
    BOOST,

    /** Writable overheat cutoff. */
    OVERHEAT_LIMIT,

    /** Device name can be written back to the cooler. */
    RENAME,
}

/** Where the connection currently is. Brand-agnostic; the UI switches on this. */
enum class ConnectionPhase { IDLE, CONNECTING, HANDSHAKING, READY, FAILED }

/** Direction of a diagnostic frame. */
enum class FrameDirection { TX, RX, INFO }

/**
 * Semantic snapshot of a cooler. Every field is nullable: a brand that cannot report a value
 * leaves it `null`, and the UI hides that stat instead of drawing a fake zero.
 *
 * This is the *only* state type the UI reads. No register addresses, no byte offsets, no vendor
 * enums leak past the protocol boundary.
 */
data class CoolerTelemetry(
    val model: String? = null,
    val firmware: String? = null,

    // Thermal
    val coldTempC: Float? = null,
    val hotTempC: Float? = null,

    // Electrical
    val inputVoltage: Float? = null,
    val outputVoltage: Float? = null,
    val currentA: Float? = null,
    val powerW: Float? = null,

    // Actuators
    val fanRpm: Int? = null,
    val fanPwm: Int? = null,
    val tecPwm: Int? = null,

    // Control state
    val gear: Int? = null,
    /** Raw level value for [Capability.LEVEL]; the UI maps it onto its own anchor table. */
    val level: Int? = null,
    val powerOn: Boolean? = null,
    val tempControl: Boolean? = null,
    val targetC: Float? = null,
    val voltageSetpoint: Float? = null,
    /** True while the device runs in its over-voltage mode. */
    val overclock: Boolean? = null,
    val overheatC: Float? = null,
    val lightOn: Boolean? = null,
    /** Current lighting effect, when the device can report it. */
    val lightMode: LightMode? = null,
    /** Current colour as `0xRRGGBB`; `null` means "no single colour" (e.g. rainbow / full-colour breathing). */
    val lightColor: Int? = null,
    /** True while the full-blast mode is engaged. */
    val boost: Boolean? = null,
)

/** A user intention, expressed semantically so it can be mapped to any brand's wire format. */
sealed interface CoolerControl {
    data class SetPower(val on: Boolean) : CoolerControl
    data class SetGear(val gear: Int) : CoolerControl
    data class SetLevel(val level: Int) : CoolerControl
    data class SetTempControl(val enabled: Boolean) : CoolerControl
    data class SetTargetTemp(val celsius: Float) : CoolerControl
    data class SetPowerTarget(val watts: Float) : CoolerControl
    data class SetVoltageSetpoint(val volts: Float) : CoolerControl
    data class SetOverclock(val enabled: Boolean) : CoolerControl
    data class SetFanPwm(val percent: Int) : CoolerControl
    data class SetTecPwm(val percent: Int) : CoolerControl
    data class SetLight(val on: Boolean) : CoolerControl
    data class SetLightMode(val mode: LightMode, val color: Int? = null) : CoolerControl
    data class SetBoost(val enabled: Boolean) : CoolerControl
    data class SetOverheatLimit(val celsius: Float) : CoolerControl
}

/** Events a protocol implementation emits while parsing notifications. */
sealed interface ProtocolEvent {
    data class Telemetry(
        val snapshot: CoolerTelemetry,
        /** Names of the fields that actually changed, so the UI can skip redundant recomposition. */
        val changed: Set<String> = emptySet(),
    ) : ProtocolEvent

    data object Ready : ProtocolEvent

    data class Failed(val reason: String) : ProtocolEvent

    data class Log(
        val direction: FrameDirection,
        val text: String,
        val note: String = "",
    ) : ProtocolEvent
}
