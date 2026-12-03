package dev.cooler.control.brand

import dev.cooler.control.protocol.ProtocolFactory
import dev.cooler.control.vendor.VendorEntry
import java.util.UUID

/**
 * Ordered list of [BrandProfile]s plus the [ProtocolFactory] that backs them.
 *
 * **Adding a brand** (the whole multi-brand extension point):
 *
 * ```kotlin
 * registry.register(
 *     BrandProfile(
 *         brand = DeviceBrand.XIAOMI,
 *         protocolId = "xiaomi-cooler",
 *         nameContains = setOf("MI COOLER"),
 *         serviceUuids = setOf(UUID.fromString("0000FE95-0000-1000-8000-00805F9B34FB")),
 *     )
 * )
 * factory.register("xiaomi-cooler") { XiaomiCoolerProtocol() }
 * ```
 *
 * Registration order is match order, so put the most specific profile first.
 */
class BrandRegistry {

    private val profiles = mutableListOf<BrandProfile>()

    fun register(profile: BrandProfile) {
        if (profiles.none { it.brand == profile.brand }) profiles += profile
    }

    fun registerAll(newProfiles: List<BrandProfile>) = newProfiles.forEach(::register)

    val all: List<BrandProfile> get() = profiles.toList()

    fun brands(): List<DeviceBrand> = profiles.map { it.brand }.distinct()

    fun profileOf(brand: DeviceBrand): BrandProfile? = profiles.firstOrNull { it.brand == brand }

    fun matcher(): DeviceMatcher = DeviceMatcher(profiles.toList())

    companion object {
        /**
         * De-facto "serial over BLE" profile: a 16-bit vendor service with a write characteristic
         * and a notify characteristic. Many cheap coolers expose it, so it is the generic
         * fallback — it identifies a device but claims no protocol implementation.
         */
        val GENERIC_BLE_SERVICE: UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")

        /**
         * Builds the registry for the current build flavour.
         *
         * `VendorEntry` is the single seam between this repository and the non-public protocol
         * code: the `open` flavour provides a no-op, the `proprietary` flavour registers its
         * brands here.
         */
        fun builtin(factory: ProtocolFactory): BrandRegistry {
            val registry = BrandRegistry()

            // Vendor profiles are registered first: [DeviceMatcher.match] returns the first hit,
            // so the generic catch-all below must stay last or it would claim every FFE0 device.
            VendorEntry.install(registry, factory)

            // Identification-only brand: shipped openly because it is nothing but a name rule,
            // and it stops the cooler-looking names from being attributed to another brand.
            registry.register(
                BrandProfile(
                    brand = DeviceBrand.REDMAGIC,
                    protocolId = null,
                    nameContains = setOf("magcooler"),
                ),
            )

            registry.register(
                BrandProfile(
                    brand = DeviceBrand.GENERIC_BLE,
                    protocolId = null,
                    serviceUuids = setOf(GENERIC_BLE_SERVICE),
                ),
            )
            return registry
        }
    }
}
