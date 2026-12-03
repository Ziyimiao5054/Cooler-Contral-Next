package dev.cooler.control.protocol

/**
 * Which telemetry field a control is expected to change.
 *
 * Used to hold a locally applied value until the device confirms it: without this the UI shows
 * "3 → 2 → 3" whenever a poll or read-back lands between the tap and the firmware actually
 * applying the write.
 */
fun CoolerControl.touchedFields(): Set<String> = when (this) {
    is CoolerControl.SetPower -> setOf(FIELD_POWER_ON)
    is CoolerControl.SetGear -> setOf(FIELD_GEAR)
    is CoolerControl.SetLevel -> setOf(FIELD_LEVEL)
    is CoolerControl.SetTempControl -> setOf(FIELD_TEMP_CONTROL)
    is CoolerControl.SetTargetTemp -> setOf(FIELD_TARGET_C)
    is CoolerControl.SetVoltageSetpoint -> setOf(FIELD_VOLTAGE_SETPOINT)
    is CoolerControl.SetOverclock -> setOf(FIELD_OVERCLOCK)
    is CoolerControl.SetFanPwm -> setOf(FIELD_FAN_PWM)
    is CoolerControl.SetTecPwm -> setOf(FIELD_TEC_PWM)
    is CoolerControl.SetLight -> setOf(FIELD_LIGHT_ON)
    is CoolerControl.SetLightMode -> setOf(FIELD_LIGHT_ON, FIELD_LIGHT_MODE, FIELD_LIGHT_COLOR)
    is CoolerControl.SetBoost -> setOf(FIELD_BOOST)
    is CoolerControl.SetOverheatLimit -> setOf(FIELD_OVERHEAT_C)
    is CoolerControl.SetPowerTarget -> emptySet()
}

const val FIELD_POWER_ON = "powerOn"
const val FIELD_GEAR = "gear"
const val FIELD_LEVEL = "level"
const val FIELD_TEMP_CONTROL = "tempControl"
const val FIELD_TARGET_C = "targetC"
const val FIELD_VOLTAGE_SETPOINT = "voltageSetpoint"
const val FIELD_OVERCLOCK = "overclock"
const val FIELD_FAN_PWM = "fanPwm"
const val FIELD_TEC_PWM = "tecPwm"
const val FIELD_LIGHT_ON = "lightOn"
const val FIELD_LIGHT_MODE = "lightMode"
const val FIELD_LIGHT_COLOR = "lightColor"
const val FIELD_BOOST = "boost"
const val FIELD_OVERHEAT_C = "overheatC"

/** Reads one telemetry field by name; `null` for an unknown key. */
fun CoolerTelemetry.field(key: String): Any? = when (key) {
    FIELD_POWER_ON -> powerOn
    FIELD_GEAR -> gear
    FIELD_LEVEL -> level
    FIELD_TEMP_CONTROL -> tempControl
    FIELD_TARGET_C -> targetC
    FIELD_VOLTAGE_SETPOINT -> voltageSetpoint
    FIELD_OVERCLOCK -> overclock
    FIELD_FAN_PWM -> fanPwm
    FIELD_TEC_PWM -> tecPwm
    FIELD_LIGHT_ON -> lightOn
    FIELD_LIGHT_MODE -> lightMode
    FIELD_LIGHT_COLOR -> lightColor
    FIELD_BOOST -> boost
    FIELD_OVERHEAT_C -> overheatC
    else -> null
}

/** Returns a copy with one field replaced, typed to match the getter above. */
fun CoolerTelemetry.withField(key: String, value: Any?): CoolerTelemetry = when (key) {
    FIELD_POWER_ON -> copy(powerOn = value as? Boolean)
    FIELD_GEAR -> copy(gear = value as? Int)
    FIELD_LEVEL -> copy(level = value as? Int)
    FIELD_TEMP_CONTROL -> copy(tempControl = value as? Boolean)
    FIELD_TARGET_C -> copy(targetC = value as? Float)
    FIELD_VOLTAGE_SETPOINT -> copy(voltageSetpoint = value as? Float)
    FIELD_OVERCLOCK -> copy(overclock = value as? Boolean)
    FIELD_FAN_PWM -> copy(fanPwm = value as? Int)
    FIELD_TEC_PWM -> copy(tecPwm = value as? Int)
    FIELD_LIGHT_ON -> copy(lightOn = value as? Boolean)
    FIELD_LIGHT_MODE -> copy(lightMode = value as? LightMode)
    FIELD_LIGHT_COLOR -> copy(lightColor = value as? Int)
    FIELD_BOOST -> copy(boost = value as? Boolean)
    FIELD_OVERHEAT_C -> copy(overheatC = value as? Float)
    else -> this
}
