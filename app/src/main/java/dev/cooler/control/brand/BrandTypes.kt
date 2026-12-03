package dev.cooler.control.brand

import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.GattProfile
import java.util.UUID

/**
 * Brands this application knows how to *identify*.
 *
 * Identification is deliberately separate from implementation: the scanner must be able to list
 * and filter a device even when its protocol implementation is absent (which is the case for every
 * brand in the `open` flavour — see [BrandRegistry]).
 */
enum class DeviceBrand(val id: String, val displayName: String) {
    /** 燃冰 semiconductor coolers. Protocol implementation lives outside this repository. */
    RANBING("ranbing", "燃冰"),

    /**
     * 红魔 / RedMagic coolers advertise as `RM Magcooler …`.
     *
     * Identified but **not** driven: no protocol implementation ships for it, and claiming it as
     * another brand would be worse than listing it as unsupported. This entry is what keeps the
     * 燃冰 profile from swallowing a RedMagic unit just because both are "coolers".
     */
    REDMAGIC("redmagic", "红魔"),

    /** Reserved slot: any Bluetooth LE cooler that speaks the generic FFE0 profile. */
    GENERIC_BLE("generic_ble", "通用 BLE"),

    /** Fallback for devices that matched nothing. Never offered by the registry. */
    UNKNOWN("unknown", "未知品牌"),
}

/**
 * How a device reaches us. Reserved so a brand that uses Bluetooth Classic (RFCOMM) can be added
 * by data alone instead of restructuring the transport layer.
 */
enum class TransportKind { BLE_GATT, RFCOMM }

/** Which rule matched; surfaced in the UI so a wrong match is diagnosable. */
enum class MatchSignal { SERVICE_DATA, MANUFACTURER_DATA, SERVICE_UUID, NAME }

/**
 * A vendor-specific blob in the advertisement's *service data* section.
 *
 * Real coolers put their model string and firmware version there, and some firmware revisions
 * omit the service UUID entirely — hence this is checked before [BrandProfile.serviceUuids].
 */
data class ServiceDataRule(
    /** 16-bit short UUID, e.g. `0x4252`. */
    val uuid16: Int,
    /** Optional literal prefix the payload must start with. */
    val magic: ByteArray? = null,
    /** Payloads shorter than this are ignored (guards against truncated advertisements). */
    val minLength: Int = 2,
) {
    fun accepts(payload: ByteArray): Boolean {
        if (payload.size < minLength) return false
        val m = magic ?: return true
        if (payload.size < m.size) return false
        return m.indices.all { payload[it] == m[it] }
    }
}

/** One advertisement as seen by the scanner, normalised so matching needs no Android types. */
data class ScannedAdvertisement(
    val address: String,
    val name: String,
    val rssi: Int,
    val serviceUuids: Set<UUID> = emptySet(),
    val serviceData: Map<UUID, ByteArray> = emptyMap(),
    val manufacturerData: Map<Int, ByteArray> = emptyMap(),
    val lastSeenAt: Long = 0L,
)

/** Outcome of a successful match. */
data class DeviceMatch(
    val brand: DeviceBrand,
    val transport: TransportKind = TransportKind.BLE_GATT,
    /** Characteristics to open; `null` when the brand has no GATT control channel. */
    val gattProfile: GattProfile? = null,
    /** Human-readable model decoded from the advertisement, when the profile can. */
    val model: String? = null,
    /** Firmware string decoded from the advertisement, when the profile can. */
    val firmware: String? = null,
    /** Key handed to `ProtocolFactory`; `null` means "identified but not controllable". */
    val protocolId: String? = null,
    /** Capabilities known before connecting; the protocol may report more later. */
    val capabilities: Set<Capability> = emptySet(),
    val matchedBy: MatchSignal,
)

/**
 * Filter applied to the scanner list. This is the extension point for "multiple brands":
 * every UI surface filters through here instead of hard-coding a device name.
 *
 * An empty [brands] set means "no brand restriction" rather than "match nothing".
 */
data class DeviceFilter(
    val brands: Set<DeviceBrand> = emptySet(),
    val transports: Set<TransportKind> = emptySet(),
    /**
     * Hide devices that were identified but have no protocol implementation.
     *
     * Off by default: a multi-brand scanner that silently drops everything it cannot drive looks
     * broken. Rows carry a "no implementation" note instead.
     */
    val supportedOnly: Boolean = false,
    /**
     * Show advertisements that matched no profile at all.
     *
     * Off by default — the list is a device picker, not a radio survey, so unnamed BLE noise stays
     * out of it.
     */
    val includeUnknown: Boolean = false,
    /** Free-text match against device name, model and address. */
    val query: String = "",
    /** Drop weaker advertisements; `null` keeps everything. */
    val minRssi: Int? = null,
)

/** A scanner row: the advertisement plus whatever we could identify. */
data class DiscoveredDevice(
    val advertisement: ScannedAdvertisement,
    val match: DeviceMatch?,
) {
    val address: String get() = advertisement.address
    val name: String get() = advertisement.name
    val rssi: Int get() = advertisement.rssi
    val brand: DeviceBrand get() = match?.brand ?: DeviceBrand.UNKNOWN
    val transport: TransportKind get() = match?.transport ?: TransportKind.BLE_GATT
    val supported: Boolean get() = match?.protocolId != null
}
