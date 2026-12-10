package com.aipos.chargewatt.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Semantic Status Colors (harmonized for standard & dynamic Material You themes)
val LightSuccess = Color(0xFF146C2E)
val LightOnSuccess = Color(0xFFFFFFFF)
val LightWarning = Color(0xFF8A5000)
val LightOnWarning = Color(0xFFFFFFFF)

val DarkSuccess = Color(0xFF6DD58C)
val DarkOnSuccess = Color(0xFF003915)
val DarkWarning = Color(0xFFFFB77C)
val DarkOnWarning = Color(0xFF4A2800)

// Material 3 Expressive Brand Palette — Cobalt Volt & Solar Amber (Light)
val LightPrimary = Color(0xFF2456C6)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFFDCE2FF)
val LightOnPrimaryContainer = Color(0xFF001945)
val LightSecondary = Color(0xFF535E78)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFD8E2FF)
val LightOnSecondaryContainer = Color(0xFF101B32)
val LightTertiary = Color(0xFF7A5900)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFFFDEA0)
val LightOnTertiaryContainer = Color(0xFF261900)
val LightError = Color(0xFFBA1A1A)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)
val LightBackground = Color(0xFFF8F9FF)
val LightOnBackground = Color(0xFF191C24)
val LightSurface = Color(0xFFF8F9FF)
val LightSurfaceDim = Color(0xFFD8DAE4)
val LightSurfaceBright = Color(0xFFF8F9FF)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF1F3FC)
val LightSurfaceContainer = Color(0xFFEBEEF7)
val LightSurfaceContainerHigh = Color(0xFFE5E8F1)
val LightSurfaceContainerHighest = Color(0xFFDFE2EC)
val LightOnSurface = Color(0xFF191C24)
val LightSurfaceVariant = Color(0xFFE1E2EC)
val LightOnSurfaceVariant = Color(0xFF44474F)
val LightOutline = Color(0xFF747780)
val LightOutlineVariant = Color(0xFFC4C6D0)
val LightInverseSurface = Color(0xFF2E3039)
val LightInverseOnSurface = Color(0xFFF0F0FA)
val LightInversePrimary = Color(0xFFB3C5FF)
val LightScrim = Color(0xFF000000)

// Material 3 Expressive Brand Palette — Cobalt Volt & Solar Amber (Dark)
val DarkPrimary = Color(0xFFB3C5FF)
val DarkOnPrimary = Color(0xFF002D6F)
val DarkPrimaryContainer = Color(0xFF00419E)
val DarkOnPrimaryContainer = Color(0xFFDCE2FF)
val DarkSecondary = Color(0xFFBBC6E4)
val DarkOnSecondary = Color(0xFF253048)
val DarkSecondaryContainer = Color(0xFF3B465F)
val DarkOnSecondaryContainer = Color(0xFFD8E2FF)
val DarkTertiary = Color(0xFFF6BE3B)
val DarkOnTertiary = Color(0xFF402D00)
val DarkTertiaryContainer = Color(0xFF5C4200)
val DarkOnTertiaryContainer = Color(0xFFFFDEA0)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
val DarkBackground = Color(0xFF0F131C)
val DarkOnBackground = Color(0xFFE2E2EC)
val DarkSurface = Color(0xFF0F131C)
val DarkSurfaceDim = Color(0xFF0F131C)
val DarkSurfaceBright = Color(0xFF353944)
val DarkSurfaceContainerLowest = Color(0xFF0A0E16)
val DarkSurfaceContainerLow = Color(0xFF171C26)
val DarkSurfaceContainer = Color(0xFF1B202B)
val DarkSurfaceContainerHigh = Color(0xFF252A36)
val DarkSurfaceContainerHighest = Color(0xFF303541)
val DarkOnSurface = Color(0xFFE2E2EC)
val DarkSurfaceVariant = Color(0xFF44474F)
val DarkOnSurfaceVariant = Color(0xFFC4C6D0)
val DarkOutline = Color(0xFF8E909A)
val DarkOutlineVariant = Color(0xFF44474F)
val DarkInverseSurface = Color(0xFFE2E2EC)
val DarkInverseOnSurface = Color(0xFF2E3039)
val DarkInversePrimary = Color(0xFF2456C6)
val DarkScrim = Color(0xFF000000)

@Immutable
data class ExtendedColors(
    val success: Color,
    val onSuccess: Color,
    val warning: Color,
    val onWarning: Color,
    val turboZone: Color,
)

val LightExtendedColors = ExtendedColors(
    success = LightSuccess,
    onSuccess = LightOnSuccess,
    warning = LightWarning,
    onWarning = LightOnWarning,
    turboZone = LightTertiaryContainer.copy(alpha = 0.75f),
)

val DarkExtendedColors = ExtendedColors(
    success = DarkSuccess,
    onSuccess = DarkOnSuccess,
    warning = DarkWarning,
    onWarning = DarkOnWarning,
    turboZone = DarkTertiary.copy(alpha = 0.35f),
)

/**
 * Derives semantic extended colors harmonized with the active Material 3 ColorScheme
 * (including Material You Dynamic Color wallpaper schemes on Android 12+).
 */
fun resolveExtendedColors(
    darkTheme: Boolean,
    colorScheme: ColorScheme,
): ExtendedColors = ExtendedColors(
    success = if (darkTheme) DarkSuccess else LightSuccess,
    onSuccess = if (darkTheme) DarkOnSuccess else LightOnSuccess,
    warning = if (darkTheme) DarkWarning else LightWarning,
    onWarning = if (darkTheme) DarkOnWarning else LightOnWarning,
    turboZone = if (darkTheme) {
        colorScheme.tertiary.copy(alpha = 0.36f)
    } else {
        colorScheme.tertiaryContainer.copy(alpha = 0.78f)
    },
)
