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
    val error: Color
)

internal val LightTripPalette = TripPalette(
    background = Color(0xFFF7F8FA),
    surface = Color(0xFFFFFFFF),
    surfaceSubtle = Color(0xFFEDF2F5),
    textPrimary = Color(0xFF182536),
    textSecondary = Color(0xFF516173),
    outline = Color(0xFFD9E2E8),
    fieldOutline = Color(0xFF778592),
    primaryTint = Color(0xFFE2F4F1),
    primaryAction = Color(0xFF0F766E),
    onPrimaryAction = Color(0xFFFFFFFF),
    success = Color(0xFF17693F),
    warning = Color(0xFF875200),
    error = Color(0xFFAA2B23)
)

internal val DarkTripPalette = TripPalette(
    background = Color(0xFF0F1115),
    surface = Color(0xFF181B20),
    surfaceSubtle = Color(0xFF22262E),
    textPrimary = Color(0xFFF4F6F8),
    textSecondary = Color(0xFFB9C5D1),
    outline = Color(0xFF3B4652),
    fieldOutline = Color(0xFF82909E),
    primaryTint = Color(0xFF123D3B),
    primaryAction = Color(0xFF2DD4BF),
    onPrimaryAction = Color(0xFF0F1115),
    success = Color(0xFF9BD8B0),
    warning = Color(0xFFFFD088),
    error = Color(0xFFFFB4AB)
)
