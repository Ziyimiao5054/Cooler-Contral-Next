package dev.cooler.control.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Material 3 baseline palette, tinted to the brand swatch **Primary95**.
 *
 * Android 12+ always supplies a wallpaper-derived scheme; this palette is only used when the
 * system has no dynamic colour to offer (older releases, or the user turns dynamic colour off).
 * Primary95 is also the launcher background, so the fallback scheme and the icon agree: it lands
 * on the `primaryContainer` role in the light scheme.
 */
val Primary95 = Color(0xFF97F0FF)

/** Source colour the tonal palette is built around (Primary95's tone-40 sibling). */
val Primary40 = Color(0xFF006874)

internal val FallbackLightScheme: ColorScheme = lightColorScheme(
    primary = Primary40,
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Primary95,
    onPrimaryContainer = Color(0xFF001F24),
    secondary = Color(0xFF4A6267),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCDE7EC),
    onSecondaryContainer = Color(0xFF051F23),
    tertiary = Color(0xFF565D7E),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFDDE1FF),
    onTertiaryContainer = Color(0xFF131937),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
    background = Color(0xFFFAFDFD),
    onBackground = Color(0xFF191C1D),
    surface = Color(0xFFFAFDFD),
    onSurface = Color(0xFF191C1D),
    surfaceVariant = Color(0xFFDBE4E6),
    onSurfaceVariant = Color(0xFF3F484A),
    outline = Color(0xFF6F797A),
    outlineVariant = Color(0xFFBFC8CA),
    surfaceDim = Color(0xFFDAE4E5),
    surfaceBright = Color(0xFFFAFDFD),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F7F7),
    surfaceContainer = Color(0xFFEEF1F1),
    surfaceContainerHigh = Color(0xFFE8EBEC),
    surfaceContainerHighest = Color(0xFFE2E5E6),
    inverseSurface = Color(0xFF2D3132),
    inverseOnSurface = Color(0xFFEFF1F1),
    inversePrimary = Color(0xFF4FD8EB),
)

internal val FallbackDarkScheme: ColorScheme = darkColorScheme(
    primary = Color(0xFF4FD8EB),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF004F58),
    onPrimaryContainer = Primary95,
    secondary = Color(0xFFB1CBD0),
    onSecondary = Color(0xFF1C3438),
    secondaryContainer = Color(0xFF334B4F),
    onSecondaryContainer = Color(0xFFCDE7EC),
    tertiary = Color(0xFFBEC5EA),
    onTertiary = Color(0xFF282F4C),
    tertiaryContainer = Color(0xFF3F4664),
    onTertiaryContainer = Color(0xFFDDE1FF),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
    background = Color(0xFF101414),
    onBackground = Color(0xFFE0E3E3),
    surface = Color(0xFF101414),
    onSurface = Color(0xFFE0E3E3),
    surfaceVariant = Color(0xFF3F484A),
    onSurfaceVariant = Color(0xFFBFC8CA),
    outline = Color(0xFF899393),
    outlineVariant = Color(0xFF3F484A),
    surfaceDim = Color(0xFF101414),
    surfaceBright = Color(0xFF363A3A),
    surfaceContainerLowest = Color(0xFF0B0F0F),
    surfaceContainerLow = Color(0xFF191C1D),
    surfaceContainer = Color(0xFF1D2021),
    surfaceContainerHigh = Color(0xFF272B2B),
    surfaceContainerHighest = Color(0xFF323536),
    inverseSurface = Color(0xFFE0E3E3),
    inverseOnSurface = Color(0xFF2D3132),
    inversePrimary = Primary40,
)

/**
 * Picks the scheme the UI renders with.
 *
 * 1. Android 12+ with dynamic colour on → wallpaper-derived scheme (system owns the colours).
 * 2. No dynamic colour available → the [Primary95]-based fallback above.
 */
internal fun resolveColorScheme(
    darkTheme: Boolean,
    dynamicColor: Boolean,
    supportsDynamicColor: Boolean,
    dynamicScheme: () -> ColorScheme,
): ColorScheme {
    val useDynamic = dynamicColor && supportsDynamicColor
    return when {
        useDynamic -> dynamicScheme()
        darkTheme -> FallbackDarkScheme
        else -> FallbackLightScheme
    }
}
