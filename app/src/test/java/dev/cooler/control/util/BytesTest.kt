package dev.cooler.control.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.UUID

class BytesTest {

    @Test
    fun `standard base uuid exposes its 16 bit form`() {
        assertEquals(0xFFE0, UUID.fromString("0000FFE0-0000-1000-8000-00805F9B34FB").shortUuid16())
        assertEquals(0x4252, UUID.fromString("00004252-0000-1000-8000-00805F9B34FB").shortUuid16())
    }

    @Test
    fun `custom uuid has no short form`() {
        assertNull(UUID.fromString("6E400001-B5A3-F393-E0A9-E50E24DCCA9E").shortUuid16())
    }

    @Test
    fun `hex helpers are stable`() {
        val bytes = byteArrayOf(0xAA.toByte(), 0x02, 0xFF.toByte())
        assertEquals("AA 02 FF", bytes.toHexSpaced())
        assertEquals("aa02ff", bytes.toHexCompact())
    }

    @Test
    fun `signed bytes are rendered unsigned`() {
        assertEquals("FF", byteArrayOf(0xFF.toByte()).toHexSpaced())
        assertEquals("80", byteArrayOf(0x80.toByte()).toHexSpaced())
    }
}
