package com.hebi.tripcanvas.designsystem.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

@Composable
fun TripPrimaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFeaturedSurface: Boolean = false,
    leadingIcon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    shape: Shape = MaterialTheme.shapes.small
) {
    val p = TripDesign.palette
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = TripSizes.minimumTouchTarget),
        enabled = enabled,
        shape = shape,
        contentPadding = PaddingValues(horizontal = TripSpacing.md, vertical = TripSpacing.sm),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (onFeaturedSurface) p.onFeaturedSurface else p.primaryAction,
            contentColor = if (onFeaturedSurface) p.featuredSurface else p.onPrimaryAction,
            disabledContainerColor = if (onFeaturedSurface) p.onFeaturedSurface.copy(alpha = 0.18f) else p.surfaceSubtle,
            disabledContentColor = if (onFeaturedSurface) p.onFeaturedSurfaceMuted else p.textSecondary
        )
    ) {
        if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null)
            Spacer(Modifier.width(TripSpacing.xs))
        }
        Text(label, style = MaterialTheme.typography.labelLarge)
        if (trailingIcon != null) {
            Spacer(Modifier.width(TripSpacing.xs))
            Icon(trailingIcon, contentDescription = null)
        }
    }
}

@Composable
fun TripSecondaryButton(
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onFeaturedSurface: Boolean = false
) {
    val p = TripDesign.palette
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.heightIn(min = TripSizes.minimumTouchTarget),
        enabled = enabled,
        shape = MaterialTheme.shapes.small,
        border = BorderStroke(1.dp, if (onFeaturedSurface) p.onFeaturedSurface.copy(alpha = 0.55f) else p.outline),
        contentPadding = PaddingValues(horizontal = TripSpacing.md, vertical = TripSpacing.sm),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = if (onFeaturedSurface) Color.Transparent else p.surface,
            contentColor = if (onFeaturedSurface) p.onFeaturedSurface else p.primaryAction,
            disabledContentColor = if (onFeaturedSurface) p.onFeaturedSurfaceMuted else p.textSecondary
        )
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun TripChoiceChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    val p = TripDesign.palette
    FilterChip(
        selected = selected,
        onClick = onClick,
        enabled = enabled,
        label = { Text(label, style = MaterialTheme.typography.labelLarge) },
        modifier = modifier.heightIn(min = TripSizes.minimumTouchTarget),
        shape = CircleShape,
        border = null,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = p.surfaceSubtle,
            labelColor = p.textPrimary,
            selectedContainerColor = p.primaryAction,
            selectedLabelColor = p.onPrimaryAction
        )
    )
}
