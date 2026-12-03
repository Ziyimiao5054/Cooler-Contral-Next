package dev.cooler.control.brand

import dev.cooler.control.protocol.Capability
import dev.cooler.control.protocol.GattProfile
import dev.cooler.control.util.shortUuid16
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.UUID

/**
 * The multi-brand contract: identification must work without any protocol implementation, and
 * filtering must never depend on a hard-coded device name.
 */
class DeviceMatcherTest {

    private val genericUuid: UUID = UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB")
    private val specificUuid: UUID = UUID.fromString("0000FFF0-0000-1000-8000-00805F9B34FB")
    private val vendorDataUuid: UUID = UUID.fromString("00004252-0000-1000-8000-00805F9B34FB")
    private val gatt = GattProfile(specificUuid, specificUuid, specificUuid)

    private val generic = BrandProfile(
        brand = DeviceBrand.GENERIC_BLE,
        protocolId = null,
        serviceUuids = setOf(genericUuid),
    )

    private val specific = BrandProfile(
        brand = DeviceBrand.RANBING,
        protocolId = "ranbing-x8",
        gattProfile = gatt,
        namePrefixes = setOf("X8"),
        nameContains = setOf("燃冰"),
        serviceUuids = setOf(specificUuid),
        serviceDataRules = listOf(ServiceDataRule(0x4252, minLength = 2)),
        capabilities = setOf(Capability.GEAR, Capability.TEMP_CONTROL),
        decode = { adv ->
            val payload = adv.serviceData.entries
                .firstOrNull { it.key.shortUuid16() == 0x4252 }?.value
            AdvertisementDetails(
                model = payload?.let { String(it, 2, it.size - 2, Charsets.US_ASCII) },
                firmware = payload?.let { "V${(it[1].toInt() and 0xFF) / 10}.${(it[1].toInt() and 0xFF) % 10}" },
                protocolId = "ranbing-x8",
            )
        },
    )

    private val matcher = DeviceMatcher(listOf(specific, generic))

    private fun adv(
        name: String = "",
        address: String = "AA:BB:CC:DD:EE:01",
        rssi: Int = -60,
        uuids: Set<UUID> = emptySet(),
        data: Map<UUID, ByteArray> = emptyMap(),
    ) = ScannedAdvertisement(address, name, rssi, uuids, data)

    @Test
    fun `service data wins over service uuid`() {
        val payload = byteArrayOf(0x01, 0x0D) + "X8".toByteArray()
        val match = matcher.match(adv(uuids = setOf(specificUuid), data = mapOf(vendorDataUuid to payload)))
        assertNotNull(match)
        assertEquals(DeviceBrand.RANBING, match!!.brand)
        assertEquals(MatchSignal.SERVICE_DATA, match.matchedBy)
    }

    @Test
    fun `decoded advertisement carries model firmware and protocol id`() {
        val payload = byteArrayOf(0x01, 0x0D) + "X8".toByteArray()
        val match = matcher.match(adv(data = mapOf(vendorDataUuid to payload)))!!
        assertEquals("X8", match.model)
        assertEquals("V1.3", match.firmware)
        assertEquals("ranbing-x8", match.protocolId)
        assertNotNull(match.gattProfile)
    }

    @Test
    fun `name prefix identifies the device when the advertisement is empty`() {
        val match = matcher.match(adv(name = "X8-1234"))
        assertNotNull(match)
        assertEquals(DeviceBrand.RANBING, match!!.brand)
        assertEquals(MatchSignal.NAME, match.matchedBy)
    }

    @Test
    fun `cjk brand word is matched by containment`() {
        val match = matcher.match(adv(name = "燃冰散热器 X8U"))
        assertEquals(DeviceBrand.RANBING, match?.brand)
    }

    @Test
    fun `unknown service uuid falls back to the generic profile`() {
        val match = matcher.match(adv(name = "Mystery", uuids = setOf(genericUuid)))
        assertNotNull(match)
        assertEquals(DeviceBrand.GENERIC_BLE, match!!.brand)
        assertNull(match.protocolId)
        assertEquals(MatchSignal.SERVICE_UUID, match.matchedBy)
    }

    @Test
    fun `unmatched advertisement returns null`() {
        assertNull(matcher.match(adv(name = "Keyboard", uuids = emptySet())))
    }

    /**
     * Regression guard: "RM Magcooler 8pro" is a RedMagic cooler. It must not be attributed to
     * the 燃冰 profile just because both are coolers, and it must stay uncontrollable.
     */
    @Test
    fun `another brands cooler is not claimed by the cooler profile`() {
        val ranbing = BrandProfile(
            brand = DeviceBrand.RANBING,
            protocolId = "ranbing-x8",
            namePrefixes = setOf("X8"),
            nameContains = setOf("燃冰"),
        )
        val redmagic = BrandProfile(
            brand = DeviceBrand.REDMAGIC,
            protocolId = null,
            nameContains = setOf("magcooler"),
        )
        val combined = DeviceMatcher(listOf(ranbing, redmagic))

        val match = combined.match(adv(name = "RM Magcooler 8pro"))
        assertEquals(DeviceBrand.REDMAGIC, match?.brand)
        assertNull(match?.protocolId)
    }

    @Test
    fun `empty name never matches name rules`() {
        assertNull(matcher.match(adv(name = "   ")))
    }

    // ---------------------------------------------------------------- filtering

    private fun row(
        name: String,
        rssi: Int,
        match: DeviceMatch?,
        address: String = "AA:BB:CC:DD:EE:01",
    ) = DiscoveredDevice(adv(name = name, address = address, rssi = rssi), match)

    private val supported = DeviceMatch(
        brand = DeviceBrand.RANBING,
        protocolId = "ranbing-x8",
        model = "X8",
        matchedBy = MatchSignal.NAME,
    )
    private val unsupported = DeviceMatch(
        brand = DeviceBrand.GENERIC_BLE,
        protocolId = null,
        matchedBy = MatchSignal.SERVICE_UUID,
    )

    @Test
    fun `supportedOnly hides identified-but-uncontrollable devices`() {
        val rows = listOf(row("A", -50, unsupported), row("B", -70, supported))
        val filtered = matcher.applyFilter(rows, DeviceFilter(supportedOnly = true))
        assertEquals(1, filtered.size)
        assertEquals("B", filtered.first().name)
    }

    @Test
    fun `supported devices sort before stronger unsupported signals`() {
        val rows = listOf(row("weak", -90, supported), row("strong", -40, unsupported))
        val filtered = matcher.applyFilter(rows, DeviceFilter(supportedOnly = false))
        assertEquals("weak", filtered.first().name)
    }

    @Test
    fun `brand filter with an empty set means every brand`() {
        val rows = listOf(row("A", -50, unsupported), row("B", -70, supported))
        assertEquals(2, matcher.applyFilter(rows, DeviceFilter(brands = emptySet())).size)
    }

    @Test
    fun `brand filter selects only the requested brand`() {
        val rows = listOf(row("A", -50, unsupported), row("B", -70, supported))
        val filtered = matcher.applyFilter(rows, DeviceFilter(brands = setOf(DeviceBrand.RANBING)))
        assertEquals(listOf("B"), filtered.map { it.name })
    }

    @Test
    fun `query matches name model and address`() {
        val rows = listOf(
            row("Bedroom X8", -50, supported, address = "AA:BB:CC:DD:EE:01"),
            row("Office", -60, unsupported, address = "11:22:33:44:55:66"),
        )
        assertEquals(1, matcher.applyFilter(rows, DeviceFilter(query = "bedroom")).size)
        assertEquals(1, matcher.applyFilter(rows, DeviceFilter(query = "X8")).size)
        assertEquals(1, matcher.applyFilter(rows, DeviceFilter(query = "AA:BB")).size)
        assertEquals(1, matcher.applyFilter(rows, DeviceFilter(query = "通用")).size)
        assertEquals(0, matcher.applyFilter(rows, DeviceFilter(query = "garage")).size)
    }

    @Test
    fun `minRssi drops weak advertisements`() {
        val rows = listOf(row("near", -50, supported), row("far", -95, supported))
        val filtered = matcher.applyFilter(rows, DeviceFilter(minRssi = -70))
        assertEquals(1, filtered.size)
        assertTrue(filtered.first().rssi >= -70)
        assertFalse(filtered.any { it.name == "far" })
    }
}
