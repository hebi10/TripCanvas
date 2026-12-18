package com.hebi.tripcanvas.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

@Composable
fun TripViewSwitch(
    firstLabel: String,
    secondLabel: String,
    secondSelected: Boolean,
    onFirst: () -> Unit,
    onSecond: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = TripDesign.palette
    Row(
        modifier.fillMaxWidth().selectableGroup()
            .background(palette.surfaceSubtle, MaterialTheme.shapes.medium)
            .padding(TripSpacing.xxs),
        horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
    ) {
        listOf(firstLabel, secondLabel).forEachIndexed { index, label ->
            val selected = (index == 1) == secondSelected
            Box(
                modifier = Modifier.weight(1f)
                    .clip(MaterialTheme.shapes.small)
                    .background(if (selected) palette.surface else palette.surfaceSubtle)
                    .heightIn(min = TripSizes.minimumTouchTarget)
                    .selectable(selected, role = Role.Tab, onClick = if (index == 0) onFirst else onSecond)
                    .semantics { contentDescription = "$label 보기" }
                    .padding(horizontal = TripSpacing.xs, vertical = TripSpacing.xxs),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    label,
                    color = if (selected) palette.primaryAction else palette.textSecondary,
                    style = if (selected) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center
                )
            }
        }
    }
}
