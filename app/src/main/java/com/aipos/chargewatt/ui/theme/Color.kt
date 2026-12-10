package com.aipos.chargewatt.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

// Semantic Status Colors
val LightSuccess = Color(0xFF1B7A43)
val LightOnSuccess = Color(0xFFFFFFFF)
val LightWarning = Color(0xFF914D00)
val LightOnWarning = Color(0xFFFFF7F4)

val DarkSuccess = Color(0xFF6DD58C)
val DarkOnSuccess = Color(0xFF00391B)
val DarkWarning = Color(0xFFFFA85D)
val DarkOnWarning = Color(0xFF592D00)

// Light Palette (Exact tokens from live_charging_dashboard.html)
val LightPrimary = Color(0xFF216A5E)
val LightOnPrimary = Color(0xFFE3FFF7)
val LightPrimaryContainer = Color(0xFFAAF0E1)
val LightOnPrimaryContainer = Color(0xFF0B5C51)
val LightSecondary = Color(0xFF4B645E)
val LightOnSecondary = Color(0xFFE3FFF7)
val LightSecondaryContainer = Color(0xFFCDE8E1)
val LightOnSecondaryContainer = Color(0xFF3E5751)
val LightTertiary = Color(0xFF914D00)
val LightOnTertiary = Color(0xFFFFF7F4)
val LightTertiaryContainer = Color(0xFFFE932C)
val LightOnTertiaryContainer = Color(0xFF4A2500)
val LightError = Color(0xFFA83836)
val LightOnError = Color(0xFFFFF7F6)
val LightErrorContainer = Color(0xFFFA746F)
val LightOnErrorContainer = Color(0xFF6E0A12)
val LightBackground = Color(0xFFF6FAF8)
val LightOnBackground = Color(0xFF2A3532)
val LightSurface = Color(0xFFF6FAF8)
val LightSurfaceDim = Color(0xFFD1DDD8)
val LightSurfaceBright = Color(0xFFF6FAF8)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFEEF5F2)
val LightSurfaceContainer = Color(0xFFE7F0EC)
val LightSurfaceContainerHigh = Color(0xFFE1EAE6)
val LightSurfaceContainerHighest = Color(0xFFDAE5E1)
val LightOnSurface = Color(0xFF2A3532)
val LightSurfaceVariant = Color(0xFFDAE5E1)
val LightOnSurfaceVariant = Color(0xFF57615E)
val LightOutline = Color(0xFF727D7A)
val LightOutlineVariant = Color(0xFFA9B4B1)
val LightInverseSurface = Color(0xFF0A0F0E)
val LightInverseOnSurface = Color(0xFF999E9C)
val LightInversePrimary = Color(0xFFB8FFEF)
val LightScrim = Color(0xFF000000)

// Dark Palette (Exact tokens from live_charging_dashboard.html)
val DarkPrimary = Color(0xFF9DD1C5)
val DarkOnPrimary = Color(0xFF114840)
val DarkPrimaryContainer = Color(0xFF285B52)
val DarkOnPrimaryContainer = Color(0xFFB9EEE2)
val DarkSecondary = Color(0xFFB1CCC5)
val DarkOnSecondary = Color(0xFF2C4540)
val DarkSecondaryContainer = Color(0xFF27403B)
val DarkOnSecondaryContainer = Color(0xFFAAC5BE)
val DarkTertiary = Color(0xFFFFA85D)
val DarkOnTertiary = Color(0xFF592D00)
val DarkTertiaryContainer = Color(0xFFFE932C)
val DarkOnTertiaryContainer = Color(0xFF4A2500)
val DarkError = Color(0xFFFA746F)
val DarkOnError = Color(0xFF490006)
val DarkErrorContainer = Color(0xFF871F21)
val DarkOnErrorContainer = Color(0xFFFF9993)
val DarkBackground = Color(0xFF0A0F0E)
val DarkOnBackground = Color(0xFFDDE8E4)
val DarkSurface = Color(0xFF0A0F0E)
val DarkSurfaceDim = Color(0xFF0A0F0E)
val DarkSurfaceBright = Color(0xFF242E2C)
val DarkSurfaceContainerLowest = Color(0xFF000000)
val DarkSurfaceContainerLow = Color(0xFF0E1513)
val DarkSurfaceContainer = Color(0xFF131B19)
val DarkSurfaceContainerHigh = Color(0xFF19211F)
val DarkSurfaceContainerHighest = Color(0xFF1E2825)
val DarkOnSurface = Color(0xFFDDE8E4)
val DarkSurfaceVariant = Color(0xFF1E2825)
val DarkOnSurfaceVariant = Color(0xFFA2ADAA)
val DarkOutline = Color(0xFF6D7874)
val DarkOutlineVariant = Color(0xFF404A47)
val DarkInverseSurface = Color(0xFFF6FAF8)
val DarkInverseOnSurface = Color(0xFF515654)
val DarkInversePrimary = Color(0xFF35685E)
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
    turboZone = LightTertiaryContainer.copy(alpha = 0.35f),
)

val DarkExtendedColors = ExtendedColors(
    success = DarkSuccess,
    onSuccess = DarkOnSuccess,
    warning = DarkWarning,
    onWarning = DarkOnWarning,
    turboZone = DarkTertiaryContainer.copy(alpha = 0.38f),
)
