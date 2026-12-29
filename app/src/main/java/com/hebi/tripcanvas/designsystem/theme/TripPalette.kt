package com.hebi.tripcanvas.designsystem.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class TripPalette(
    val background: Color,
    val surface: Color,
    val surfaceSubtle: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val outline: Color,
    val fieldOutline: Color,
    val primaryTint: Color,
    val primaryAction: Color,
    val onPrimaryAction: Color,
    val success: Color,
    val warning: Color,
    val error: Color,
    val featuredSurface: Color,
    val onFeaturedSurface: Color,
    val onFeaturedSurfaceMuted: Color
)

internal val LightTripPalette = TripPalette(
    background = Color(0xFFFFFFFF),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFF5F5F7),
    textPrimary = Color(0xFF111111),
    textSecondary = Color(0xFF55555B),
    outline = Color(0xFFE0E0E4),
    fieldOutline = Color(0xFF797980),
    primaryTint = Color(0xFFEDEDEF),
    primaryAction = Color(0xFF111111),
    onPrimaryAction = Color(0xFFFFFFFF),
    success = Color(0xFF17693F),
    warning = Color(0xFF875200),
    error = Color(0xFFA62B2B),
    featuredSurface = Color(0xFF111111),
    onFeaturedSurface = Color(0xFFFFFFFF),
    onFeaturedSurfaceMuted = Color(0xFFCACACD)
)

internal val DarkTripPalette = TripPalette(
    background = Color(0xFF121214),
    surface = Color(0xFF19191C),
    surfaceSubtle = Color(0xFF242428),
    textPrimary = Color(0xFFF5F5F7),
    textSecondary = Color(0xFFC2C2C7),
    outline = Color(0xFF38383E),
    fieldOutline = Color(0xFF898990),
    primaryTint = Color(0xFF2F2F34),
    primaryAction = Color(0xFFF5F5F7),
    onPrimaryAction = Color(0xFF111111),
    success = Color(0xFF9BD8B0),
    warning = Color(0xFFFFD088),
    error = Color(0xFFFFB4AB),
    featuredSurface = Color(0xFF2C2C30),
    onFeaturedSurface = Color(0xFFFFFFFF),
    onFeaturedSurfaceMuted = Color(0xFFD3D3D8)
)
