package dev.cooler.control.brand

import dev.cooler.control.util.shortUuid16

/**
 * Identifies advertisements against registered [BrandProfile]s and applies list filters.
 *
 * Pure Kotlin on purpose: the whole multi-brand matching policy is unit-testable without an
 * Android device, and the scanner only has to convert a `ScanResult` into a
 * [ScannedAdvertisement].
 *
 * Rule precedence is *per profile*, strongest signal first:
 *
 * ```
 * SERVICE_DATA  >  MANUFACTURER_DATA  >  SERVICE_UUID  >  NAME
 * ```
 *
 * Service data is checked first because real firmware sometimes omits the service UUID from the
 * advertisement while still carrying the vendor blob; name matching is last because device names
 * are user-editable and therefore the weakest evidence.
 */
class DeviceMatcher(private val profiles: List<BrandProfile>) {

    /** Pre-computed short UUIDs so matching never rebuilds a set per advertisement. */
    private val shortUuids: List<Set<Int>> = profiles.map { profile ->
        profile.serviceUuids.mapNotNull { it.shortUuid16() }.toSet()
    }

    val isEmpty: Boolean get() = profiles.isEmpty()

    /** Brand order as registered; used to build the brand filter chips. */
    fun brands(): List<DeviceBrand> = profiles.map { it.brand }.distinct()

    /** Returns the first profile that claims [advertisement], or `null`. */
    fun match(advertisement: ScannedAdvertisement): DeviceMatch? {
        profiles.forEachIndexed { index, profile ->
            val signal = matchedSignal(profile, shortUuids[index], advertisement) ?: return@forEachIndexed
            val details = runCatching { profile.decode?.invoke(advertisement) }.getOrNull()
            val decoded = details?.capabilities.orEmpty()
            return DeviceMatch(
                brand = profile.brand,
                transport = profile.transport,
                gattProfile = profile.gattProfile,
                model = details?.model,
                firmware = details?.firmware,
                protocolId = details?.protocolId ?: profile.protocolId,
                capabilities = if (decoded.isEmpty()) profile.capabilities else decoded,
                matchedBy = signal,
            )
        }
        return null
    }

    private fun matchedSignal(
        profile: BrandProfile,
        shortUuids: Set<Int>,
        adv: ScannedAdvertisement,
    ): MatchSignal? {
        if (profile.serviceDataRules.isNotEmpty()) {
            val hit = adv.serviceData.any { (uuid, payload) ->
                val short = uuid.shortUuid16() ?: return@any false
                profile.serviceDataRules.any { it.uuid16 == short && it.accepts(payload) }
            }
            if (hit) return MatchSignal.SERVICE_DATA
        }
        if (profile.manufacturerIds.isNotEmpty() &&
            adv.manufacturerData.keys.any { it in profile.manufacturerIds }
        ) {
            return MatchSignal.MANUFACTURER_DATA
        }
        if (shortUuids.isNotEmpty()) {
            val hit = adv.serviceUuids.any { it.shortUuid16()?.let(shortUuids::contains) == true }
            if (hit) return MatchSignal.SERVICE_UUID
        }
        if (matchesName(profile, adv.name)) return MatchSignal.NAME
        return null
    }

    private fun matchesName(profile: BrandProfile, rawName: String): Boolean {
        val name = rawName.trim()
        if (name.isEmpty()) return false
        if (profile.nameExact.any { it.equals(name, ignoreCase = true) }) return true
        if (profile.namePrefixes.any { name.startsWith(it, ignoreCase = true) }) return true
        return profile.nameContains.any { name.contains(it, ignoreCase = true) }
    }

    /**
     * Applies [filter] and sorts the result: controllable devices first, then strongest signal.
     * Ordering inside a group is by RSSI descending so the nearest cooler is on top.
     */
    fun applyFilter(devices: List<DiscoveredDevice>, filter: DeviceFilter): List<DiscoveredDevice> =
        devices
            .filter { device ->
                val brandOk = filter.brands.isEmpty() || device.brand in filter.brands
                val transportOk = filter.transports.isEmpty() || device.transport in filter.transports
                val supportedOk = !filter.supportedOnly || device.supported
                val rssiOk = filter.minRssi == null || device.rssi >= filter.minRssi
                val knownOk = filter.includeUnknown || device.match != null
                brandOk && transportOk && supportedOk && rssiOk && knownOk &&
                    matchesQuery(device, filter.query)
            }
            .sortedWith(
                compareByDescending<DiscoveredDevice> { it.supported }
                    .thenByDescending { it.rssi },
            )

    private fun matchesQuery(device: DiscoveredDevice, query: String): Boolean {
        val needle = query.trim()
        if (needle.isEmpty()) return true
        val model = device.match?.model.orEmpty()
        return device.name.contains(needle, ignoreCase = true) ||
            model.contains(needle, ignoreCase = true) ||
            device.address.contains(needle, ignoreCase = true) ||
            device.brand.displayName.contains(needle)
    }
}

/** Convenience for callers that hold raw advertisements rather than matched rows. */
fun DeviceMatcher.matchAll(advertisements: Collection<ScannedAdvertisement>): List<DiscoveredDevice> =
    advertisements.map { DiscoveredDevice(it, match(it)) }

/** Kept for callers that build a filter from a selected brand chip. */
fun DeviceFilter.withBrand(brand: DeviceBrand?): DeviceFilter =
    if (brand == null) copy(brands = emptySet()) else copy(brands = setOf(brand))
