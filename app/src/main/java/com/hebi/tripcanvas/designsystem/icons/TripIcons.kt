package com.hebi.tripcanvas.designsystem.icons

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.automirrored.filled.ArrowBack

object TripIcons {
    val Add = Icons.Default.Add
    val Check = Icons.Default.Check
    val Close = Icons.Default.Close
    val Info = Icons.Default.Info
    val Search = Icons.Default.Search
    val Settings = Icons.Default.Settings
    val MoreVert = Icons.Default.MoreVert
    val ChevronRight = Icons.AutoMirrored.Filled.KeyboardArrowRight
    val Back = Icons.AutoMirrored.Filled.ArrowBack
}

/** The containing tab supplies the accessible label and selection state. */
@Composable
internal fun WalletIcon(selected: Boolean, tint: Color, background: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.minDimension / 24f
        val edge = Stroke(width = 1.8f * u)
        drawRoundRect(
            tint, Offset(3 * u, 4 * u), Size(15 * u, 6 * u), CornerRadius(2 * u), style = edge
        )
        val top = Offset(3 * u, 7 * u)
        val body = Size(18 * u, 13 * u)
        val radius = CornerRadius(2 * u)
        drawRoundRect(if (selected) tint else background, top, body, radius)
        drawRoundRect(tint, top, body, radius, style = edge)
        val clasp = if (selected) background else tint
        drawRoundRect(clasp, Offset(14 * u, 11 * u), Size(8 * u, 5 * u),
            CornerRadius(2 * u), style = if (selected) Fill else edge)
        drawCircle(tint, u, Offset(17 * u, 13.5f * u))
    }
}

@Composable
internal fun ArchiveIcon(selected: Boolean, tint: Color, background: Color) {
    Canvas(Modifier.size(24.dp)) {
        val u = size.minDimension / 24f
        val stroke = Stroke(width = 1.7f * u)
        val corner = CornerRadius(2 * u)
        val box = Offset(4.5f * u, 6.5f * u)
        val boxSize = Size(15 * u, 14 * u)
        if (selected) drawRoundRect(tint, box, boxSize, corner)
        else drawRoundRect(tint, box, boxSize, corner, style = stroke)
        drawRoundRect(tint, Offset(3 * u, 3.5f * u), Size(18 * u, 5 * u), corner,
            style = if (selected) Fill else stroke)
        drawLine(
            if (selected) background else tint, Offset(9 * u, 12 * u),
            Offset(15 * u, 12 * u), strokeWidth = 1.7f * u
        )
    }
}
