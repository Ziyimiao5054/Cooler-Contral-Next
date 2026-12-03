package dev.cooler.control.vendor.redmagic

import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.CoolerControl
import dev.cooler.control.protocol.CoolerProtocol
import dev.cooler.control.protocol.CoolerTelemetry
import dev.cooler.control.protocol.LightMode
import dev.cooler.control.protocol.ProtocolEvent
import dev.cooler.control.protocol.ProtocolWrite
import java.util.UUID

/**
 * RedMagic (RM Magcooler) cooler, derived from the captured session in `redmagic-reverse`.
 *
 * Shape of the protocol:
 * - no pairing, no handshake, no auth — connecting is enough;
 * - **one characteristic per function** (power / level / lighting …), so every write names its
 *   target instead of sharing one pipe;
 * - state arrives on a single notify characteristic as 4-byte `[reg][v0][v1][v2]` records, roughly
 *   every 0.7 s in the order 05 → 07 → 08 → 09 → 04.
 */
internal class RedmagicProtocol(
    private val firmwareHint: String? = null,
) : CoolerProtocol {

    override val protocolId: String = PROTOCOL_ID

    /**
     * What the capture actually exercised, plus the level slider.
     *
     * Boost / smart-temp exist on the wire but have no control in this UI yet, so they are not
     * advertised — better a missing row than a button whose effect nobody verified.
     */
    override val capabilities: Set<Capability> =
        setOf(Capability.LIGHT, Capability.LIGHT_COLOR, Capability.LEVEL, Capability.BOOST)

    private var coldTemp: Float? = null
    private var fanRpm: Int? = null
    private var powerW: Float? = null
    private var powerOn: Boolean? = null
    private var lightOn: Boolean? = null
    private var statusBits: Int? = null
    private var boost: Boolean? = null
    private var lightMode: LightMode? = null
    private var lightColor: Int? = null

    /** Last level we asked for. Notifications never carry it back, so this is the only source. */
    private var level: Int? = null

    override fun onConnected(): List<ProtocolWrite> = listOf(
        // The captured app powers the cooler on right after subscribing; nothing else is required.
        write(CHAR_POWER, byteArrayOf(0x02)),
    )

    /** The device pushes state by itself; no polling needed. */
    override fun pollFrame(): ProtocolWrite? = null

    /**
     * Read-then-write, exactly as the captured app does: learn the real power / level / lighting
     * state before sending anything, so the UI does not show this build's defaults over the
     * device's actual settings.
     */
    override fun initialReads(): List<UUID> = listOf(
        CHAR_POWER,
        CHAR_LEVEL,
        CHAR_LIGHT,
        CHAR_FAN_RPM,
        CHAR_POWER_W,
        CHAR_BOOST,
        CHAR_SMART_TEMP,
        CHAR_PROTECT,
    )

    override fun onRead(characteristic: UUID, value: ByteArray): List<ProtocolEvent> {
        val changed = linkedSetOf<String>()
        when (characteristic) {
            CHAR_POWER -> if (value.isNotEmpty()) {
                powerOn = (value[0].toInt() and 0xFF) != 0
                changed += "powerOn"
            }

            CHAR_LEVEL -> if (value.isNotEmpty()) {
                level = value[0].toInt() and 0xFF
                changed += "level"
            }

            // Byte 0 is the effect; 6 = off. Bytes 1..3 are the RGB the effect uses.
            CHAR_LIGHT -> if (value.isNotEmpty()) {
                val code = value[0].toInt() and 0xFF
                lightMode = when (code) {
                    LIGHT_RAINBOW -> LightMode.RAINBOW
                    LIGHT_BREATH_FULL, LIGHT_BREATH_SINGLE -> LightMode.BREATHING
                    LIGHT_STEADY -> LightMode.STEADY
                    LIGHT_OFF -> LightMode.OFF
                    else -> lightMode
                }
                lightOn = lightMode != LightMode.OFF
                lightColor = if (value.size >= 4) {
                    val r = value[1].toInt() and 0xFF
                    val g = value[2].toInt() and 0xFF
                    val b = value[3].toInt() and 0xFF
                    // All-zero RGB means "no single colour": rainbow, or full-colour breathing.
                    if (r == 0 && g == 0 && b == 0) null else (r shl 16) or (g shl 8) or b
                } else {
                    lightColor
                }
                changed += "lightOn"
                changed += "lightMode"
                changed += "lightColor"
            }

            CHAR_FAN_RPM -> if (value.size >= 2) {
                fanRpm = (value[0].toInt() and 0xFF) or ((value[1].toInt() and 0xFF) shl 8)
                changed += "fanRpm"
            }

            CHAR_POWER_W -> if (value.isNotEmpty()) {
                powerW = (value[0].toInt() and 0xFF).toFloat()
                changed += "power"
            }

            CHAR_BOOST -> if (value.isNotEmpty()) {
                boost = (value[0].toInt() and 0xFF) != 0
                changed += "boost"
            }
        }
        if (changed.isEmpty()) return emptyList()
        return listOf(ProtocolEvent.Telemetry(toTelemetry(), changed))
    }

    override fun reset() {
        coldTemp = null
        fanRpm = null
        powerW = null
        powerOn = null
        lightOn = null
        statusBits = null
        level = null
        boost = null
        lightMode = null
        lightColor = null
    }

    override fun onBytes(chunk: ByteArray): List<ProtocolEvent> {
        if (chunk.size < 4) return emptyList()

        val changed = linkedSetOf<String>()
        var offset = 0
        // Tolerate several records glued into one notification, and a trailing partial record.
        while (offset + 4 <= chunk.size) {
            val reg = chunk[offset].toInt() and 0xFF
            val v0 = chunk[offset + 1].toInt() and 0xFF
            val v1 = chunk[offset + 2].toInt() and 0xFF
            when (reg) {
                REG_COLD_TEMP -> {
                    // int8: negative values are genuinely sub-zero, not an error.
                    coldTemp = chunk[offset + 1].toFloat()
                    changed += "coldTemp"
                }

                REG_FAN_RPM -> {
                    fanRpm = v0 or (v1 shl 8)
                    changed += "fanRpm"
                }

                REG_POWER -> {
                    powerW = v0.toFloat()
                    changed += "power"
                }

                REG_STATUS -> {
                    statusBits = v0
                    changed += "status"
                }
            }
            offset += 4
        }
        return listOf(ProtocolEvent.Telemetry(toTelemetry(), changed))
    }

    override fun encode(control: CoolerControl): ProtocolWrite? = when (control) {
        is CoolerControl.SetPower ->
            if (control.on) write(CHAR_POWER, byteArrayOf(0x02)) else null

        // Level is a raw 0..100-ish value on the wire; the UI snaps to the four anchors.
        is CoolerControl.SetLevel -> {
            val clamped = control.level.coerceIn(LEVEL_MIN, LEVEL_MAX)
            level = clamped
            write(CHAR_LEVEL, byteArrayOf(clamped.toByte()))
        }

        // Mode 1 = rainbow (the state the device boots in), mode 6 = lighting off.
        is CoolerControl.SetLight -> write(
            CHAR_LIGHT,
            byteArrayOf((if (control.on) LIGHT_RAINBOW else LIGHT_OFF).toByte(), 0, 0, 0),
        )

        is CoolerControl.SetLightMode -> {
            val (code, rgb) = when (control.mode) {
                LightMode.RAINBOW -> LIGHT_RAINBOW to null
                // No colour picked means "full colour", which the device encodes as 02 + 000000.
                LightMode.BREATHING ->
                    (if (control.color == null) LIGHT_BREATH_FULL else LIGHT_BREATH_SINGLE) to control.color

                LightMode.STEADY -> LIGHT_STEADY to (control.color ?: DEFAULT_STEADY_COLOR)
                LightMode.OFF -> LIGHT_OFF to null
            }
            lightMode = control.mode
            lightColor = rgb
            lightOn = control.mode != LightMode.OFF
            write(
                CHAR_LIGHT,
                byteArrayOf(
                    code.toByte(),
                    ((rgb ?: 0) shr 16).toByte(),
                    ((rgb ?: 0) shr 8).toByte(),
                    (rgb ?: 0).toByte(),
                ),
            )
        }

        // 破坏神: full blast, the firmware ignores the level byte while it is on.
        is CoolerControl.SetBoost -> {
            boost = control.enabled
            write(CHAR_BOOST, byteArrayOf(if (control.enabled) 0x01 else 0x00))
        }

        else -> null
    }

    private fun write(characteristic: UUID, payload: ByteArray) = ProtocolWrite(characteristic, payload)

    private fun toTelemetry(): CoolerTelemetry = CoolerTelemetry(
        model = "Magcooler 8 Pro",
        firmware = firmwareHint,
        coldTempC = coldTemp,
        // No hot-end sensor on this device: leave it null so the UI shows a dash, not a fake 0.
        hotTempC = null,
        powerW = powerW,
        fanRpm = fanRpm,
        powerOn = powerOn,
        lightOn = lightOn,
        level = level,
        boost = boost,
        lightMode = lightMode,
        lightColor = lightColor,
    )

    companion object {
        const val PROTOCOL_ID = "redmagic-magcooler"

        val SERVICE: UUID = UUID.fromString("d52082ad-e805-9f97-9d4e-1c682d9c9ce6")

        /** Short UUIDs expanded onto the Bluetooth base UUID. */
        private fun short(id: Int): UUID =
            UUID.fromString("%08X-0000-1000-8000-00805F9B34FB".format(id))

        val CHAR_POWER: UUID = short(0x1011)
        val CHAR_LEVEL: UUID = short(0x1012)
        val CHAR_LIGHT: UUID = short(0x1013)
        val CHAR_NOTIFY: UUID = short(0x1015)
        val CHAR_BOOST: UUID = short(0x1017)
        val CHAR_SMART_TEMP: UUID = short(0x1018)
        val CHAR_FAN_RPM: UUID = short(0x101C)
        val CHAR_POWER_W: UUID = short(0x101D)
        val CHAR_PROTECT: UUID = short(0x101F)

        /**
         * The 9 values the captured session actually produced while dragging the level slider.
         *
         * The vendor UI exposes four labelled stops (40 / 52 / 64 / 80 = 2–5 档) but the byte is
         * continuous, and these nine positions cover every value the app ever wrote.
         */
        val LEVEL_STEPS = listOf(40, 46, 52, 58, 64, 68, 72, 76, 80)

        private const val REG_COLD_TEMP = 0x04
        private const val REG_STATUS = 0x05
        private const val REG_FAN_RPM = 0x08
        private const val REG_POWER = 0x09

        private const val LIGHT_RAINBOW = 0x01
        private const val LIGHT_BREATH_FULL = 0x02
        private const val LIGHT_BREATH_SINGLE = 0x03
        private const val LIGHT_STEADY = 0x04
        private const val LIGHT_OFF = 0x06

        /** Red, used when the user switches to steady without having picked a colour yet. */
        private const val DEFAULT_STEADY_COLOR = 0xFF0000

        /** Observed write range for `0x1012`; the four UI anchors are 40 / 52 / 64 / 80. */
        const val LEVEL_MIN = 40
        const val LEVEL_MAX = 80
    }
}
