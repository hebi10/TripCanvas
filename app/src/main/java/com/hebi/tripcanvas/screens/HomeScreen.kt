package com.hebi.tripcanvas.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.HomeTrip
import com.hebi.tripcanvas.domain.TripPhase
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.featuredTripLine
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.domain.prioritizeTrips
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.monetization.TripHomeBanner
import com.hebi.tripcanvas.ui.TripPageFrame
import com.hebi.tripcanvas.update.PlayUpdateDialog
import java.time.Instant
import java.time.ZoneOffset
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

private enum class TripListFilter(val label: String, val emptyLabel: String) {
    All("전체", "등록된 여행이 없습니다"),
    Upcoming("예정", "예정된 여행이 없습니다"),
    Active("여행 중", "진행 중인 여행이 없습니다"),
    Completed("완료", "완료된 여행이 없습니다");

    fun includes(phase: TripPhase): Boolean =
        this == All || name == phase.name
}

private sealed interface TripListState {
    data object Loading : TripListState
    data object Failed : TripListState
    data class Ready(val trips: List<TripEntity>) : TripListState
}

@Composable
fun HomeScreen(
    repository: TripRepository,
    onOpenSettings: () -> Unit,
    onCreateTrip: () -> Unit,
    onToday: (String) -> Unit,
    onOpenTrip: (String) -> Unit,
    onEditTrip: (String) -> Unit,
    canRequestAds: Boolean = false,
    billingResolved: Boolean = false,
    adFree: Boolean = true,
    itineraryRepository: ItineraryRepository? = null,
    checklistRepository: ChecklistRepository? = null,
    expenseRepository: ExpenseRepository? = null,
    isHomeCurrent: () -> Boolean = { false },
) {
    var selectedFilter by rememberSaveable { mutableStateOf(TripListFilter.All) }
    val now = tripClock(ZoneOffset.UTC)?.toInstant() ?: Instant.now()
    var searchVisible by rememberSaveable { mutableStateOf(false) }
    var search by rememberSaveable { mutableStateOf("") }
    var menuTripId by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<TripEntity?>(null) }
    var refresh by remember { mutableIntStateOf(0) }
    val flow = remember(repository, refresh) {
        repository.trips.map<List<TripEntity>, TripListState> { TripListState.Ready(it) }
            .catch { emit(TripListState.Failed) }
    }
    val state by flow.collectAsState(initial = TripListState.Loading)
    val p = TripDesign.palette

    fun closeSearch() {
        search = ""
        searchVisible = false
    }
    BackHandler(enabled = searchVisible && menuTripId == null && deleteTarget == null) { closeSearch() }
    TripPageFrame(
        title = "TripCanvas",
        contentSpacing = TripSpacing.sm,
        compactHeader = true,
        trailingActions = {
            IconButton(
                onClick = { if (searchVisible) closeSearch() else searchVisible = true },
                modifier = Modifier.size(TripSizes.minimumTouchTarget)
            ) {
                Icon(
                    if (searchVisible) TripIcons.Close else TripIcons.Search,
                    contentDescription = if (searchVisible) "검색 닫기" else "여행 검색",
                    tint = p.textPrimary
                )
            }
            IconButton(onClick = onOpenSettings, modifier = Modifier.size(TripSizes.minimumTouchTarget)) {
                Icon(TripIcons.Settings, contentDescription = "설정", tint = p.textPrimary)
            }
        }
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            Text(
                "내 여행",
                modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                color = p.textPrimary
            )
            if ((state as? TripListState.Ready)?.trips?.isNotEmpty() == true) {
                TextButton(onClick = onCreateTrip, modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                    Icon(TripIcons.Add, contentDescription = null, tint = p.primaryAction)
                    Text("새 여행 만들기", style = MaterialTheme.typography.labelLarge, color = p.primaryAction)
                }
            }
        }
        if (searchVisible) {
            TripTextField(
                value = search,
                onValueChange = { search = it },
                label = "여행 검색",
                placeholder = "여행명 또는 목적지"
            )
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            TripListFilter.entries.forEach { filter ->
                TripChoiceChip(
                    label = filter.label,
                    selected = filter == selectedFilter,
                    onClick = { selectedFilter = filter }
                )
            }
        }
        when (val result = state) {
            TripListState.Loading -> TripLoadingState("여행 목록을 불러오는 중")
            TripListState.Failed -> TripErrorState(
                title = "여행 목록을 불러오지 못했습니다",
                description = "기기 저장소를 확인한 뒤 다시 시도해 주세요.",
                onRetry = { refresh++ }
            )
            is TripListState.Ready -> {
                val term = search.trim()
                val visible = remember(result.trips, term, selectedFilter, now) {
                    val matches = result.trips.filter { trip ->
                        selectedFilter.includes(trip.phase(now)) &&
                            listOf(trip.title, trip.country, trip.city).any { it.contains(term, ignoreCase = true) }
                    }
                    prioritizeTrips(matches, now)
                }
                when {
                    result.trips.isEmpty() -> TripEmptyState(
                        title = "등록된 여행이 없습니다",
                        description = "여행을 만들고 일정과 경비를 한곳에서 관리하세요.",
                        actionLabel = "첫 여행 만들기",
                        onAction = onCreateTrip
                    )
                    visible.isEmpty() && term.isNotEmpty() -> TripEmptyState(
                        title = "검색 결과가 없습니다",
                        description = "다른 여행명이나 목적지를 입력해 보세요.",
                        actionLabel = "검색 지우기",
                        onAction = { search = "" }
                    )
                    visible.isEmpty() -> TripEmptyState(
                        title = selectedFilter.emptyLabel,
                        description = "다른 여행 상태를 선택해 보세요.",
                        actionLabel = "전체 보기",
                        onAction = { selectedFilter = TripListFilter.All }
                    )
                    else -> {
                        Text("여행 ${visible.size}개", style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        HomeTripList(visible) { entry ->
                            val trip = entry.trip
                            TripListCard(
                                entry = entry,
                                now = now,
                                onToday = { onToday(trip.id) },
                                onOpen = { onOpenTrip(trip.id) },
                                onEdit = { onEditTrip(trip.id) },
                                onDelete = { deleteTarget = trip },
                                showMenu = menuTripId == trip.id,
                                onMenuChange = { menuTripId = if (it) trip.id else null },
                                itineraryRepository = itineraryRepository,
                                checklistRepository = checklistRepository,
                                expenseRepository = expenseRepository
                            )
                        }
                    }
                }
            }
        }
        TripHomeBanner(canRequestAds = canRequestAds, billingResolved = billingResolved, adFree = adFree)
    }
    PlayUpdateDialog {
        val trips = (state as? TripListState.Ready)?.trips
        trips != null && !searchVisible && deleteTarget == null &&
            trips.none { it.id == menuTripId } && isHomeCurrent()
    }
    deleteTarget?.let { trip ->
        TripDeleteDialog(
            trip = trip,
            onDelete = repository::delete,
            onDeleted = { deleteTarget = null },
            onDismiss = { deleteTarget = null }
        )
    }
}

@Composable
private fun HomeTripList(entries: List<HomeTrip>, card: @Composable (HomeTrip) -> Unit) {
    val p = TripDesign.palette
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = if (maxWidth >= 776.dp && LocalDensity.current.fontScale < 1.4f) 2 else 1
        Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
            entries.groupBy { it.phase }.forEach { (phase, trips) ->
                if (phase == TripPhase.Completed && entries.first().phase != phase) {
                    Text(
                        "지난 여행",
                        modifier = Modifier.padding(top = TripSpacing.sm).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge,
                        color = p.textPrimary
                    )
                }
                if (columns == 1) {
                    trips.forEach { entry -> key(entry.trip.id) { card(entry) } }
                } else {
                    trips.chunked(columns).forEach { pair ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.md)) {
                            pair.forEach { entry ->
                                key(entry.trip.id) { Box(Modifier.weight(1f)) { card(entry) } }
                            }
                            if (pair.size == 1 && !pair.first().featured) Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripListCard(
    entry: HomeTrip,
    now: Instant,
    onToday: () -> Unit,
    onOpen: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
    showMenu: Boolean,
    onMenuChange: (Boolean) -> Unit,
    itineraryRepository: ItineraryRepository?,
    checklistRepository: ChecklistRepository?,
    expenseRepository: ExpenseRepository?
) {
    val p = TripDesign.palette
    val trip = entry.trip
    val destination = if (entry.featured) {
        trip.city.ifBlank { trip.country }
    } else {
        listOf(trip.country, trip.city).filter { it.isNotBlank() }.joinToString(" · ")
    }
    val dates = tripDateRange(trip.startDate, trip.endDate)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = onOpen,
        color = p.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, if (entry.featured) p.primaryAction else p.outline)
    ) {
        Column(
            modifier = Modifier.padding(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                    if (entry.featured) {
                        TripStatusTag(
                            label = if (entry.phase == TripPhase.Active) "여행 중 · ${trip.summaryTiming(now)}" else trip.summaryTiming(now),
                            tone = TripStatusTone.Accent
                        )
                    }
                    Text(
                        trip.title,
                        style = if (entry.featured) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleMedium,
                        color = p.textPrimary
                    )
                    if (destination.isNotEmpty() || !entry.featured) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                        ) {
                            if (destination.isNotEmpty()) {
                                Text(destination, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                            }
                            if (!entry.featured) {
                                Text(
                                    trip.summaryTiming(now),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (entry.phase == TripPhase.Completed) p.textSecondary else p.primaryAction
                                )
                            }
                        }
                    }
                    Text(dates, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                }
                Box {
                    IconButton(
                        onClick = { onMenuChange(true) },
                        modifier = Modifier
                            .size(TripSizes.minimumTouchTarget)
                            .semantics { contentDescription = "${trip.title} 메뉴" }
                    ) {
                        Icon(
                            imageVector = TripIcons.MoreVert,
                            contentDescription = null,
                            tint = p.textPrimary
                        )
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { onMenuChange(false) },
                        containerColor = p.surface,
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp,
                        border = BorderStroke(1.dp, p.outline)
                    ) {
                        DropdownMenuItem(
                            text = { Text("여행 편집") },
                            onClick = {
                                onMenuChange(false)
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("여행 삭제", color = p.error) },
                            onClick = {
                                onMenuChange(false)
                                onDelete()
                            }
                        )
                    }
                }
            }
            if (checklistRepository != null && expenseRepository != null) {
                if (entry.featured && itineraryRepository != null) {
                    HomeTripMetrics(trip, itineraryRepository, checklistRepository, expenseRepository)
                } else {
                    CompactTripMetrics(trip, checklistRepository, expenseRepository)
                }
            }
            if (entry.phase == TripPhase.Active) {
                TripPrimaryButton("오늘 일정 바로가기", onToday, Modifier.fillMaxWidth())
            }
        }
    }
}

private data class HomeTripSummary(
    val schedules: Int,
    val completed: Int,
    val total: Int,
    val totals: ExpenseTotals
)

@Composable
private fun HomeTripMetrics(
    trip: TripEntity,
    itinerary: ItineraryRepository,
    checklist: ChecklistRepository,
    expenses: ExpenseRepository
) {
    val flow = remember(trip.id, trip.currencyCode, itinerary, checklist, expenses) {
        combine(
            itinerary.observeTripCount(trip.id),
            checklist.observe(trip.id),
            expenses.observe(trip.id)
        ) { schedules, items, entries ->
            HomeTripSummary(
                schedules, items.count { it.checked }, items.size,
                calculateExpenseTotals(entries, trip.currencyCode)
            )
        }.map<HomeTripSummary, HomeTripSummary?> { it }.catch { emit(null) }
    }
    val summary by flow.collectAsState(initial = null)
    summary?.let { data ->
        val p = TripDesign.palette
        TripDivider()
        Text(
            featuredTripLine(data.schedules, data.completed, data.total, data.totals),
            style = MaterialTheme.typography.bodyMedium,
            color = p.textPrimary
        )
        data.totals.unconvertedByCurrency.forEach { (code, amount) ->
            Text(
                "${displayMoney(amount.toPlainString(), code)} 별도 · 미환산 외화 제외",
                style = MaterialTheme.typography.bodyMedium,
                color = p.warning
            )
        }
    }
}

@Composable
private fun CompactTripMetrics(trip: TripEntity, checklist: ChecklistRepository, expenses: ExpenseRepository) {
    val flow = remember(trip.id, trip.currencyCode, checklist, expenses) {
        combine(checklist.observe(trip.id), expenses.observe(trip.id)) { items, entries ->
            val completed = items.count { it.checked }
            val packing = if (items.isEmpty()) "미등록" else "$completed / ${items.size}"
            val totals = calculateExpenseTotals(entries, trip.currencyCode)
            val spent = displayMoney(totals.baseSpent.toPlainString(), trip.currencyCode)
            Triple(spent, packing, totals.unconvertedByCurrency.isNotEmpty())
        }.catch { /* The trip itself remains available if a secondary metric cannot be read. */ }
    }
    val summary by flow.collectAsState(initial = null)
    summary?.let { (spent, packing, excluded) ->
        val p = TripDesign.palette
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs),
            maxItemsInEachRow = if (LocalDensity.current.fontScale >= 1.4f) 1 else 2
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                Text("경비", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text(spent, style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                Text("준비물", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text(packing, style = MaterialTheme.typography.titleSmall, color = p.textPrimary)
            }
            if (excluded) {
                Text("미환산 외화 제외", style = MaterialTheme.typography.labelMedium, color = p.warning)
            }
        }
    }
}
