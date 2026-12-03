package dev.cooler.control.brand

import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.GattProfile
import java.util.UUID

/** Extra facts a profile may decode from the advertisement once it has matched. */
data class AdvertisementDetails(
    val model: String? = null,
    val firmware: String? = null,
    /** Overrides [BrandProfile.protocolId] when the model selects a different implementation. */
    val protocolId: String? = null,
    val capabilities: Set<Capability> = emptySet(),
)

/**
 * Declarative description of one brand. Adding a brand means adding a profile to
 * [BrandRegistry] — no change to the scanner, the transport or the UI.
 *
 * Everything here is *identification* data. Anything that speaks the brand's wire protocol belongs
 * in a `ProtocolFactory` implementation, which lives outside this repository.
 */
data class BrandProfile(
    val brand: DeviceBrand,
    val transport: TransportKind = TransportKind.BLE_GATT,

    /** Protocol key handed to `ProtocolFactory`; `null` = identified but not controllable. */
    val protocolId: String? = null,

    /** Characteristics carrying the control channel; `null` for non-GATT transports. */
    val gattProfile: GattProfile? = null,

    // --- name rules -------------------------------------------------------
    val nameExact: Set<String> = emptySet(),
    /** Case-insensitive prefix, e.g. a model family ("X8", "X8U"). */
    val namePrefixes: Set<String> = emptySet(),
    /** Case-insensitive substring, used for CJK brand words that are never a prefix. */
    val nameContains: Set<String> = emptySet(),

    // --- advertisement rules ---------------------------------------------
    val serviceUuids: Set<UUID> = emptySet(),
    val serviceDataRules: List<ServiceDataRule> = emptyList(),
    val manufacturerIds: Set<Int> = emptySet(),

    /** Capabilities the brand guarantees; the protocol may still report a subset. */
    val capabilities: Set<Capability> = emptySet(),

    /** Optional hook invoked only after a rule matched; may refine model/firmware/protocol id. */
    val decode: ((ScannedAdvertisement) -> AdvertisementDetails)? = null,
)
