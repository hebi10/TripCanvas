package com.hebi.tripcanvas.designsystem.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal val LocalTripPalette = staticCompositionLocalOf { LightTripPalette }

object TripDesign {
    val palette: TripPalette
        @Composable
        @ReadOnlyComposable
        get() = LocalTripPalette.current
}

@Composable
fun isTripDarkMode(mode: TripThemeMode): Boolean = when (mode) {
    TripThemeMode.System -> isSystemInDarkTheme()
    TripThemeMode.Light -> false
    TripThemeMode.Dark -> true
}

@Composable
fun TripCanvasTheme(
    mode: TripThemeMode = TripThemeMode.System,
    content: @Composable () -> Unit
) {
    val dark = isTripDarkMode(mode)
    val palette = if (dark) DarkTripPalette else LightTripPalette
    val base = if (dark) darkColorScheme() else lightColorScheme()
    val scheme = base.copy(
        primary = palette.primaryAction,
        onPrimary = palette.onPrimaryAction,
        primaryContainer = palette.primaryTint,
        onPrimaryContainer = palette.primaryAction,
        secondary = palette.primaryAction,
        onSecondary = palette.onPrimaryAction,
        secondaryContainer = palette.primaryTint,
        onSecondaryContainer = palette.primaryAction,
        tertiary = palette.primaryAction,
        onTertiary = palette.onPrimaryAction,
        tertiaryContainer = palette.primaryTint,
        onTertiaryContainer = palette.textPrimary,
        background = palette.background,
        onBackground = palette.textPrimary,
        surface = palette.surface,
        onSurface = palette.textPrimary,
        surfaceContainerLowest = palette.surface,
        surfaceContainerLow = palette.surface,
        surfaceContainer = palette.surface,
        surfaceContainerHigh = palette.surfaceSubtle,
        surfaceContainerHighest = palette.surfaceSubtle,
        surfaceVariant = palette.surfaceSubtle,
        onSurfaceVariant = palette.textSecondary,
        outline = palette.fieldOutline,
        outlineVariant = palette.outline,
        surfaceTint = palette.surface,
        inverseSurface = palette.textPrimary,
        inverseOnSurface = palette.surface,
        inversePrimary = if (dark) LightTripPalette.primaryAction else DarkTripPalette.primaryAction,
        error = palette.error,
        onError = if (dark) palette.background else Color.White,
        errorContainer = if (dark) Color(0xFF422625) else Color(0xFFFBE8E7),
        onErrorContainer = palette.error
    )
    CompositionLocalProvider(LocalTripPalette provides palette) {
        MaterialTheme(
            colorScheme = scheme,
            typography = TripTypography,
            shapes = TripShapes,
            content = content
        )
    }
}
