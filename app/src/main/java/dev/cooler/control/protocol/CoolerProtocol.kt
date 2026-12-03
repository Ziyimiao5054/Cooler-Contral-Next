package dev.cooler.control.protocol

import dev.cooler.control.util.toHexSpaced
import java.util.UUID

/**
 * One brand's wire protocol, expressed semantically.
 *
 * Implementations are **not part of this repository** — only this interface and the model types
 * are. The shared code never sees a characteristic UUID, a register address or vendor enums, so
 * adding a brand touches nothing outside its own implementation plus a `VendorEntry` registration.
 *
 * Contract:
 * - [onBytes] must tolerate arbitrary fragmentation: a notification may carry a partial frame or
 *   several glued frames.
 * - [encode] returns `null` when the control is not expressible for this device, which the session
 *   treats as "unsupported", not as an error.
 * - Every returned write names its target characteristic; families that expose a single write point
 *   simply always name the same one.
 */
interface CoolerProtocol {

    /** Stable key, e.g. the value a [dev.cooler.control.brand.BrandProfile] puts in `protocolId`. */
    val protocolId: String

    /** Feature set this implementation can honour. */
    val capabilities: Set<Capability>

    /** Writes to send as soon as the channel is usable (power-on, mode, clock sync, …). */
    fun onConnected(): List<ProtocolWrite>

    /**
     * Characteristics to read once the channel is usable, before any write.
     *
     * Read-then-write is the order these firmwares expect: the app must learn the real state first,
     * otherwise its defaults overwrite what the device is actually doing.
     */
    fun initialReads(): List<UUID> = emptyList()

    /** Result of a read requested through [initialReads]. */
    fun onRead(characteristic: UUID, value: ByteArray): List<ProtocolEvent> = emptyList()

    /** Decodes a notification chunk into zero or more events. */
    fun onBytes(chunk: ByteArray): List<ProtocolEvent>

    /** Periodic read/poll write, or `null` when the device pushes state on its own. */
    fun pollFrame(): ProtocolWrite?

    /** Encodes a control write, or `null` if unsupported. */
    fun encode(control: CoolerControl): ProtocolWrite?

    /** Clears any half-parsed frame; called when the channel drops. */
    fun reset()
}

/**
 * Stand-in used when a device was identified but its implementation is absent — the normal case
 * for any brand in the `open` flavour.
 *
 * It keeps the session and the UI fully functional: the device shows up, connects, reports "no
 * implementation in this build", and every control is rejected.
 */
class UnsupportedProtocol(override val protocolId: String) : CoolerProtocol {

    override val capabilities: Set<Capability> = emptySet()

    override fun onConnected(): List<ProtocolWrite> = emptyList()

    override fun onBytes(chunk: ByteArray): List<ProtocolEvent> = listOf(
        ProtocolEvent.Log(
            direction = FrameDirection.RX,
            text = chunk.toHexSpaced(),
            note = "本版本不包含 [$protocolId] 的协议实现",
        ),
    )

    override fun pollFrame(): ProtocolWrite? = null

    override fun encode(control: CoolerControl): ProtocolWrite? = null

    override fun reset() = Unit
}
