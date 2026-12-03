package dev.cooler.control.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance

/** Below this relative luminance a surface counts as "dark" for text-pairing purposes. */
private const val DARK_LUMINANCE = 0.5f

/** WCAG 2.2 AA body-text contrast ratio. */
private const val MIN_CONTRAST = 4.5f

/**
 * Cheap guard against unreadable text: returns [this] colour when it already reaches
 * [MIN_CONTRAST] against [background], otherwise falls back to white on dark backgrounds and
 * near-black on light ones.
 *
 * Needed because some components (e.g. `AssistChip`) hard-wire `onSurface` for their label and
 * ignore the surrounding `LocalContentColor`; placing them on a dark `primary` hero card then
 * produces black-on-dark-grey chips.
 */
fun Color.readableOn(background: Color): Color {
    val bg = background.luminance()
    val fg = luminance()
    val contrast = if (bg > fg) (bg + 0.05f) / (fg + 0.05f) else (fg + 0.05f) / (bg + 0.05f)
    if (contrast >= MIN_CONTRAST) return this
    return if (bg < DARK_LUMINANCE) Color.White else Color(0xFF1C1B1F)
}

/** True when [this] surface is dark enough that dark text would be unreadable. */
fun Color.isDarkSurface(): Boolean = luminance() < DARK_LUMINANCE
