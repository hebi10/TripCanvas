package com.hebi.tripcanvas.designsystem.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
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
    modifier: Modifier = Modifier,
    thirdLabel: String? = null,
    onThird: (() -> Unit)? = null,
    thirdEnabled: Boolean = true
) {
    val palette = TripDesign.palette
    val actions = listOf(firstLabel to onFirst, secondLabel to onSecond) +
        (if (thirdLabel != null && onThird != null) listOf(thirdLabel to onThird) else emptyList())
    BoxWithConstraints(modifier.fillMaxWidth().selectableGroup()) {
        val wrap = actions.size == 3 && maxWidth < 440.dp && LocalDensity.current.fontScale >= 1.3f
        FlowRow(
            modifier = Modifier.fillMaxWidth()
                .background(palette.surfaceSubtle, MaterialTheme.shapes.large)
                .padding(TripSpacing.xxs),
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xxs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs),
            maxItemsInEachRow = if (wrap) 2 else actions.size
        ) {
            actions.forEachIndexed { index, (label, action) ->
                val selected = index == (if (secondSelected) 1 else 0)
                Box(
                    modifier = Modifier.weight(1f)
                        .clip(CircleShape)
                        .background(if (selected) palette.primaryAction else palette.surfaceSubtle)
                        .heightIn(min = TripSizes.minimumTouchTarget)
                        .selectable(
                            selected = selected,
                            enabled = index != 2 || thirdEnabled,
                            role = Role.Tab,
                            onClick = action
                        )
                        .semantics { contentDescription = if (index == 2) "$label 관리" else "$label 보기" }
                        .padding(horizontal = TripSpacing.xs, vertical = TripSpacing.xxs),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        label,
                        color = if (selected) palette.onPrimaryAction else palette.textSecondary,
                        style = MaterialTheme.typography.labelLarge,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}
