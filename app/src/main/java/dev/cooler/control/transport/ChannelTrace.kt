package dev.cooler.control.transport

import dev.cooler.control.util.toHexSpaced

/**
 * Process-wide ring of raw control-channel traffic.
 *
 * The repository keeps a UI-facing log, but it is trimmed and drops INFO lines under load. This
 * ring keeps the last few hundred frames verbatim so a bug report can replay the exchange even
 * when the screen was never open.
 */
object ChannelTrace {

    private const val MAX_LINES = 400

    private val lines = ArrayDeque<String>()

    fun tx(bytes: ByteArray) = push("TX", bytes.toHexSpaced())

    fun rx(bytes: ByteArray) = push("RX", bytes.toHexSpaced())

    fun info(text: String) = push("II", text)

    @Synchronized
    private fun push(direction: String, text: String) {
        if (lines.size >= MAX_LINES) lines.removeFirst()
        lines.addLast("$direction $text")
    }

    @Synchronized
    fun dump(): String = lines.joinToString("\n")

    @Synchronized
    fun size(): Int = lines.size

    @Synchronized
    fun clear() = lines.clear()
}
