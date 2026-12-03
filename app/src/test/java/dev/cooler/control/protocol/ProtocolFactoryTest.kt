package dev.cooler.control.protocol

import dev.cooler.control.brand.BrandRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The open build must stay usable with **zero** registered protocols: every call falls back to
 * [UnsupportedProtocol] instead of throwing, so the UI can still list and connect devices.
 */
class ProtocolFactoryTest {

    @Test
    fun `no registered protocol yields the unsupported stand-in`() {
        val factory = ProtocolFactory()
        assertTrue(factory.isEmpty)

        val implementation = factory.create("some-brand")
        assertTrue(implementation is UnsupportedProtocol)
        assertEquals("some-brand", implementation.protocolId)
        assertTrue(implementation.capabilities.isEmpty())
        assertTrue(implementation.onConnected().isEmpty())
        assertEquals(null, implementation.pollFrame())
        assertEquals(null, implementation.encode(CoolerControl.SetPower(true)))
    }

    @Test
    fun `null protocol id never resolves`() {
        val factory = ProtocolFactory()
        assertFalse(factory.supports(null))
        assertEquals("unknown", factory.create(null).protocolId)
    }

    @Test
    fun `registered builder is used and can be replaced`() {
        val factory = ProtocolFactory()
        factory.register("demo") { UnsupportedProtocol("demo-v1") }
        assertEquals("demo-v1", factory.create("demo").protocolId)
        assertEquals(setOf("demo"), factory.registeredIds)

        factory.register("demo") { UnsupportedProtocol("demo-v2") }
        assertEquals("demo-v2", factory.create("demo").protocolId)
    }

    @Test
    fun `a throwing builder degrades instead of crashing`() {
        val factory = ProtocolFactory()
        factory.register("broken") { error("boom") }
        val implementation = factory.create("broken")
        assertTrue(implementation is UnsupportedProtocol)
        assertEquals("broken", implementation.protocolId)
    }

    @Test
    fun `supports reflects registration only`() {
        val factory = ProtocolFactory()
        factory.register("known") { UnsupportedProtocol("known") }
        assertTrue(factory.supports("known"))
        assertFalse(factory.supports("other"))
        assertFalse(factory.supports(null))
    }

    @Test
    fun `registry always carries the generic profile so scanning is never empty`() {
        val factory = ProtocolFactory()
        val registry = BrandRegistry.builtin(factory)
        assertTrue(registry.brands().isNotEmpty())
        assertTrue(registry.matcher().brands().isNotEmpty())
    }
}
