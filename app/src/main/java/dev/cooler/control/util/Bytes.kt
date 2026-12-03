package dev.cooler.control.util

import java.util.UUID

/** Base UUID every Bluetooth SIG 16-bit UUID expands into. */
private const val BASE_SUFFIX = "-0000-1000-8000-00805F9B34FB"

/**
 * Returns the 16-bit short form of a standard Bluetooth base UUID, or `null` for custom UUIDs.
 *
 * `0000FFE0-0000-1000-8000-00805F9B34FB` → `0xFFE0`
 */
fun UUID.shortUuid16(): Int? {
    val text = toString().uppercase()
    if (text.length != 36 || !text.endsWith(BASE_SUFFIX)) return null
    if (!text.startsWith("0000")) return null
    return text.substring(4, 8).toIntOrNull(16)
}

/** Formats a byte array as uppercase space-separated hex, e.g. `AA 02 FF`. */
fun ByteArray.toHexSpaced(): String = joinToString(" ") { "%02X".format(it.toInt() and 0xFF) }

/** Formats a byte array as contiguous lowercase hex. */
fun ByteArray.toHexCompact(): String = joinToString("") { "%02x".format(it.toInt() and 0xFF) }
