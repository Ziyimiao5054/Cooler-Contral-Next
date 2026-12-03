package dev.cooler.control.vendor

import dev.cooler.control.brand.AdvertisementDetails
import dev.cooler.control.brand.BrandProfile
import dev.cooler.control.brand.BrandRegistry
import dev.cooler.control.brand.DeviceBrand
import dev.cooler.control.brand.ScannedAdvertisement
import dev.cooler.control.brand.TransportKind
import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.GattProfile
import dev.cooler.control.protocol.ProtocolFactory
import dev.cooler.control.vendor.redmagic.RedmagicProtocol
import java.util.UUID

/**
 * Vendors that ship **with this repository**.
 *
 * Adding one here means its protocol, characteristic table and advertisement decoder become public
 * — that is the trade the project made for RedMagic, whose reverse-engineering notes live in
 * `report/redmagic-connection.md`. Brands that stay private are registered by the `proprietary`
 * flavour's [VendorEntry] instead.
 */
object PublicVendors {

    /** `0x4A41`, the 16-bit service UUID RedMagic coolers advertise. */
    private val REDMAGIC_ADV_UUID: UUID = UUID.fromString("00004A41-0000-1000-8000-00805F9B34FB")

    /** Registers the RedMagic cooler: fully controllable in every build. */
    fun registerRedmagic(registry: BrandRegistry, factory: ProtocolFactory) {
        registry.register(
            BrandProfile(
                brand = DeviceBrand.REDMAGIC,
                transport = TransportKind.BLE_GATT,
                protocolId = RedmagicProtocol.PROTOCOL_ID,
                gattProfile = GattProfile(
                    service = RedmagicProtocol.SERVICE,
                    notify = RedmagicProtocol.CHAR_NOTIFY,
                    defaultWrite = RedmagicProtocol.CHAR_POWER,
                ),
                // The advertisement name is "RM Magcooler 8pro"; matching is case-insensitive.
                nameContains = setOf("magcooler"),
                serviceUuids = setOf(REDMAGIC_ADV_UUID),
                capabilities = setOf(Capability.LIGHT, Capability.LIGHT_COLOR, Capability.LEVEL, Capability.BOOST),
                decode = ::decodeRedmagic,
            ),
        )
        factory.register(RedmagicProtocol.PROTOCOL_ID) { RedmagicProtocol() }
    }

    /**
     * Identifies 燃冰 coolers **without** being able to drive them.
     *
     * The protocol implementation for this family is not part of the public source, so a build made
     * from this repository lists the device and reports "no implementation in this build" instead of
     * exposing a half-working control surface.
     */
    fun registerRanbingStub(registry: BrandRegistry) {
        registry.register(
            BrandProfile(
                brand = DeviceBrand.RANBING,
                transport = TransportKind.BLE_GATT,
                protocolId = null,
                namePrefixes = setOf("X8"),
                nameContains = setOf("燃冰"),
            ),
        )
    }

    /**
     * Model name for the row and the hero card.
     *
     * The advertisement only carries `RM Magcooler 8pro`, so the vendor prefix is dropped and the
     * "8pro" suffix normalised; the firmware revision needs a GATT read (0x2A26) and is not
     * available before connecting.
     */
    private fun decodeRedmagic(adv: ScannedAdvertisement): AdvertisementDetails {
        val model = adv.name.trim()
            .removePrefix("RM ")
            .removePrefix("rm ")
            .replace(Regex("(?i)(\\d)\\s*pro\\b"), "$1 Pro")
            .trim()
            .ifBlank { null }
        return AdvertisementDetails(
            model = model,
            protocolId = RedmagicProtocol.PROTOCOL_ID,
        )
    }
}
