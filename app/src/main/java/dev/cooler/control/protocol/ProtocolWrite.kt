package dev.cooler.control.protocol

import java.util.UUID

/**
 * A write aimed at one specific characteristic.
 *
 * A device family is not always "one write point": some expose one characteristic per control
 * (power, level, lighting, protection…). Encoding therefore has to name its target, not just hand
 * back bytes.
 */
data class ProtocolWrite(
    val characteristic: UUID,
    val payload: ByteArray,
)
