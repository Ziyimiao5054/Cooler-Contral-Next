package dev.cooler.control.protocol

import java.util.UUID

/**
 * Which GATT service carries the control channel, and where writes and notifications go.
 *
 * Kept next to the protocol layer rather than the transport layer: it is a property of the
 * device, not of the radio. The transport only knows "write here, listen there".
 *
 * [defaultWrite] is the characteristic used when a protocol does not name a target. Families with
 * one write point never need to override it; families that expose a characteristic per control
 * (e.g. power / level / lighting on separate handles) put their primary one here and name the
 * others through [ProtocolWrite].
 */
data class GattProfile(
    val service: UUID,
    val notify: UUID,
    val defaultWrite: UUID,
    /**
     * Force write-no-response even when the characteristic advertises `PROPERTY_WRITE`.
     * Some firmware ACKs incorrectly and stalls the queue if it is used.
     */
    val preferNoResponse: Boolean = false,
)
