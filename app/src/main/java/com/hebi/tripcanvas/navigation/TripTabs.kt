package com.hebi.tripcanvas.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Home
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
import com.hebi.tripcanvas.designsystem.icons.ArchiveIcon
import com.hebi.tripcanvas.designsystem.icons.WalletIcon
import com.hebi.tripcanvas.designsystem.responsive.TripWindowWidth
import com.hebi.tripcanvas.designsystem.responsive.classifyWindowWidth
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
    content: @Composable (TripPage, (TripPage) -> Unit, Boolean, Boolean) -> Unit
) {
    var page by rememberSaveable(tripId) { mutableStateOf(initial) }
    var showMap by rememberSaveable(tripId) { mutableStateOf(initial == TripPage.Map) }
    var showSettlement by rememberSaveable(tripId) { mutableStateOf(initial == TripPage.Settlement) }
    val holder = rememberSaveableStateHolder()
    var directEntry by rememberSaveable(tripId) { mutableStateOf(initial == TripPage.Day) }
    val open: (TripPage) -> Unit = { target ->
        directEntry = false
        if (target.tab == TripTab.Schedule) showMap = target == TripPage.Map
        if (target.tab == TripTab.Finance) showSettlement = target == TripPage.Settlement
        page = target
    }
    BackHandler(enabled = page != TripPage.Summary && !directEntry) { open(TripPage.Summary) }
    BoxWithConstraints(
        Modifier.fillMaxSize().background(TripDesign.palette.surface)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom))
    ) {
        val expanded = classifyWindowWidth(maxWidth) == TripWindowWidth.Expanded
        val currentPage: @Composable () -> Unit = {
            holder.SaveableStateProvider("$tripId/${page.name}") { content(page, open, expanded, directEntry) }
        }
        val select: (TripTab) -> Unit = { open(it.page(showMap, showSettlement)) }
        if (expanded) {
            Row(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))) {
                TripTabRail(page.tab, select)
                Box(Modifier.weight(1f).fillMaxHeight()) { currentPage() }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f).fillMaxWidth()) { currentPage() }
                TripDivider()
                TripTabBar(page.tab, select)
            }
        }
    }
}

@Composable
private fun TripTabBar(active: TripTab, select: (TripTab) -> Unit) {
    BoxWithConstraints(
        Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.Center
    ) {
        val short = maxWidth < 340.dp || LocalDensity.current.fontScale >= 1.3f
        Row(Modifier.widthIn(max = 720.dp).fillMaxWidth().selectableGroup()) {
            TripTab.entries.forEach { tab ->
                TripTabItem(tab, tab == active, short, TripDesign.palette.surface, Modifier.weight(1f)) { select(tab) }
            }
        }
    }
}

@Composable
private fun TripTabRail(active: TripTab, select: (TripTab) -> Unit) {
    val background = TripDesign.palette.surfaceSubtle
    Column(
        modifier = Modifier.width(88.dp).fillMaxHeight().background(background)
            .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top))
            .verticalScroll(rememberScrollState()).selectableGroup().padding(vertical = TripSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
    ) {
        TripTab.entries.forEach { tab ->
            TripTabItem(tab, tab == active, true, background, Modifier.fillMaxWidth()) { select(tab) }
        }
    }
}

@Composable
private fun TripTabItem(
    tab: TripTab,
    selected: Boolean,
    short: Boolean,
    background: Color,
    modifier: Modifier,
    onClick: () -> Unit
) {
    val palette = TripDesign.palette
    val tint = if (selected) palette.primaryAction else palette.textSecondary
    Column(
        modifier.heightIn(min = TripSizes.minimumTouchTarget)
            .selectable(selected, role = Role.Tab, onClick = onClick)
            .semantics { contentDescription = tab.label + " 열기" }
            .padding(vertical = TripSpacing.xs),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
    ) {
        when (tab) {
            TripTab.Summary -> Icon(
                if (selected) Icons.Filled.Home else Icons.Outlined.Home,
                contentDescription = null, tint = tint
            )
            TripTab.Schedule -> Icon(
                if (selected) Icons.Filled.DateRange else Icons.Outlined.DateRange,
                contentDescription = null, tint = tint
            )
            TripTab.Finance -> WalletIcon(selected, tint, background)
            TripTab.Archive -> ArchiveIcon(selected, tint, background)
        }
        Text(
            if (short) tab.shortLabel else tab.label, color = tint,
            style = if (selected) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodySmall
        )
    }
}
