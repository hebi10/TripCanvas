package com.hebi.tripcanvas.designsystem.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private fun tripText(size: Int, line: Int, weight: FontWeight = FontWeight.Medium) =
    TextStyle(
        fontFamily = FontFamily.SansSerif,
        fontWeight = weight,
        fontSize = size.sp,
        lineHeight = line.sp,
        fontFeatureSettings = "tnum"
    )

internal val TripTypography = Typography(
    displayLarge = tripText(32, 40, FontWeight.Bold),
    displayMedium = tripText(30, 38, FontWeight.Bold),
    displaySmall = tripText(28, 36, FontWeight.Bold),
    headlineLarge = tripText(28, 36, FontWeight.Bold),
    headlineMedium = tripText(28, 36, FontWeight.Bold),
    headlineSmall = tripText(24, 32, FontWeight.Bold),
    titleLarge = tripText(20, 28, FontWeight.Bold),
    titleMedium = tripText(18, 26, FontWeight.Bold),
    titleSmall = tripText(16, 24, FontWeight.Bold),
    bodyLarge = tripText(16, 24),
    bodyMedium = tripText(14, 20, FontWeight.Normal),
    bodySmall = tripText(13, 20, FontWeight.Normal),
    labelLarge = tripText(15, 22, FontWeight.Bold),
    labelMedium = tripText(13, 18, FontWeight.Bold),
    labelSmall = tripText(12, 18)
)
