package com.hebi.tripcanvas.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.ShoppingCart
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.List
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing

internal enum class TripTab(val label: String, val shortLabel: String = label) {
    Summary("요약"), Schedule("일정·지도", "일정"), Finance("경비·정산", "경비"), Archive("보관함");

    fun page(showMap: Boolean, showSettlement: Boolean) = when (this) {
        Summary -> TripPage.Summary
        Schedule -> if (showMap) TripPage.Map else TripPage.Day
        Finance -> if (showSettlement) TripPage.Settlement else TripPage.Expenses
        Archive -> TripPage.Archive
    }
}

internal enum class TripPage(val tab: TripTab) {
    Summary(TripTab.Summary), Day(TripTab.Schedule), Map(TripTab.Schedule),
    Expenses(TripTab.Finance), Settlement(TripTab.Finance), Archive(TripTab.Archive)
}

internal fun timelineDate(previous: String, selection: String): String =
    if (selection == "all") previous else selection

/** One saveable scope per trip. Detail destinations are pushed above it, never inside the tab bar. */
@Composable
internal fun TripTabShell(
    tripId: String,
    initial: TripPage,
    content: @Composable (TripPage, (TripPage) -> Unit) -> Unit
) {
    var page by rememberSaveable(tripId) { mutableStateOf(initial) }
    var showMap by rememberSaveable(tripId) { mutableStateOf(initial == TripPage.Map) }
    var showSettlement by rememberSaveable(tripId) { mutableStateOf(initial == TripPage.Settlement) }
    val holder = rememberSaveableStateHolder()
    val open: (TripPage) -> Unit = { target ->
        if (target.tab == TripTab.Schedule) showMap = target == TripPage.Map
        if (target.tab == TripTab.Finance) showSettlement = target == TripPage.Settlement
        page = target
    }
    BackHandler(enabled = page != TripPage.Summary) { open(TripPage.Summary) }
    Column(
        Modifier.fillMaxSize().background(TripDesign.palette.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
    ) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            holder.SaveableStateProvider("$tripId/${page.name}") { content(page, open) }
        }
        TripDivider()
        TripTabBar(page.tab) { open(it.page(showMap, showSettlement)) }
    }
}

@Composable
private fun TripTabBar(active: TripTab, select: (TripTab) -> Unit) {
    val palette = TripDesign.palette
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.Center
    ) {
        val short = maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.3f
        Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().selectableGroup()) {
            TripTab.entries.forEach { tab ->
                val current = tab == active
                val tint = if (current) palette.primaryAction else palette.textSecondary
                val icon = when (tab) {
                    TripTab.Summary -> if (current) Icons.Filled.Home else Icons.Outlined.Home
                    TripTab.Schedule -> if (current) Icons.Filled.DateRange else Icons.Outlined.DateRange
                    TripTab.Finance -> if (current) Icons.Filled.ShoppingCart else Icons.Outlined.ShoppingCart
                    TripTab.Archive -> if (current) Icons.Filled.List else Icons.Outlined.List
                }
                Column(
                    Modifier.weight(1f).heightIn(min = TripSizes.minimumTouchTarget)
                        .selectable(current, role = Role.Tab, onClick = { select(tab) })
                        .semantics { contentDescription = tab.label + " 열기" }
                        .padding(vertical = TripSpacing.xs),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                ) {
                    Box(
                        modifier = Modifier.background(if (current) palette.primaryTint else Color.Transparent, CircleShape)
                            .padding(horizontal = TripSpacing.md, vertical = TripSpacing.xxs)
                    ) {
                        Icon(icon, contentDescription = null, tint = tint)
                    }
                    Text(if (short) tab.shortLabel else tab.label, color = tint, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
