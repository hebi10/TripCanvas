package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import java.time.LocalDate

@Composable
internal fun ScheduleDateChips(
    dates: List<LocalDate>,
    selectedDate: String,
    includeAll: Boolean = false,
    enabled: Boolean = true,
    onSelect: (String) -> Unit
) {
    val options = dates.map { it.toString() }
    @Composable
    fun DateChip(date: String) {
        val all = date == "all"
        TripChoiceChip(
            label = if (all) "전체" else tripDateChip(date),
            selected = selectedDate == date,
            onClick = { onSelect(date) },
            enabled = enabled,
            modifier = if (all) Modifier else Modifier.semantics { contentDescription = tripDateLabel(date) }
        )
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (LocalDensity.current.fontScale >= 1.4f) {
            val count = options.size + if (includeAll) 1 else 0
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs),
                maxItemsInEachRow = when {
                    maxWidth < 440.dp -> 2
                    maxWidth < 720.dp && count > 4 -> 3
                    else -> Int.MAX_VALUE
                }
            ) {
                if (includeAll) DateChip("all")
                options.forEach { DateChip(it) }
            }
        } else {
            // Scroll only dates. Changing the selection must not reset the outer list position.
            val row = rememberLazyListState()
            LaunchedEffect(options, selectedDate, maxWidth) {
                if (options.isNotEmpty()) row.scrollToItem(options.indexOf(selectedDate).coerceAtLeast(0))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                if (includeAll) DateChip("all")
                LazyRow(
                    modifier = Modifier.weight(1f),
                    state = row,
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    items(options, key = { it }) { DateChip(it) }
                }
            }
        }
    }
}
