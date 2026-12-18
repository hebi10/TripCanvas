package com.hebi.tripcanvas.designsystem.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import org.junit.Assert.assertEquals
import org.junit.Test

class TripDesignTokensTest {
    @Test
    fun travelPalettesKeepActionsDistinctAndReadable() {
        assertEquals(Color(0xFFD9E2E8), LightTripPalette.outline)
        assertEquals(Color(0xFF3B4652), DarkTripPalette.outline)
        assertEquals(Color(0xFFF7F8FA), LightTripPalette.background)
        assertEquals(Color(0xFF0F1115), DarkTripPalette.background)
        assertEquals(Color(0xFF0F766E), LightTripPalette.primaryAction)
        assertEquals(Color(0xFF2DD4BF), DarkTripPalette.primaryAction)
        assertEquals(Color.White, LightTripPalette.onPrimaryAction)
        assertEquals(Color(0xFF0F1115), DarkTripPalette.onPrimaryAction)
        for (palette in listOf(LightTripPalette, DarkTripPalette)) {
            for (surface in listOf(palette.surface, palette.background, palette.surfaceSubtle)) {
                assertReadable(palette.textPrimary, surface)
                assertReadable(palette.textSecondary, surface)
            }
            assertReadable(palette.primaryAction, palette.primaryTint)
            assertReadable(palette.onPrimaryAction, palette.primaryAction)
        }
    }

    private fun assertReadable(foreground: Color, background: Color) {
        val bright = maxOf(foreground.luminance(), background.luminance())
        val dark = minOf(foreground.luminance(), background.luminance())
        assertTrue((bright + .05f) / (dark + .05f) >= 4.5f)
    }

    @Test
    fun spacingAndTouchTargetsRemainStable() {
        assertEquals(2.dp, TripSpacing.xxxs)
        assertEquals(8.dp, TripSpacing.xs)
        assertEquals(16.dp, TripSpacing.md)
        assertEquals(24.dp, TripSpacing.lg)
        assertEquals(48.dp, TripSizes.minimumTouchTarget)
        assertEquals(16.dp, TripSizes.compactGutter)
        assertEquals(32.dp, TripSizes.expandedGutter)
    }
}
