package com.hebi.tripcanvas.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripChoiceChip
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.HomeTrip
import com.hebi.tripcanvas.domain.homeAction
import com.hebi.tripcanvas.domain.TripSummaryAction
import com.hebi.tripcanvas.domain.TripPhase
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.daysUntil
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.domain.prioritizeTrips
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.monetization.TripHomeBanner
import com.hebi.tripcanvas.ui.TripPageFrame
import com.hebi.tripcanvas.update.PlayUpdateDialog
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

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
    onTimeline: (String) -> Unit,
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
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val term = search.trim()
    val allTrips = (state as? TripListState.Ready)?.trips
    val visible = remember(allTrips, term, selectedFilter, now) {
        val matches = allTrips.orEmpty().filter { trip ->
            selectedFilter.includes(trip.phase(now)) &&
                (term.isEmpty() || trip.title.contains(term, true) ||
                    trip.country.contains(term, true) || trip.city.contains(term, true))
        }
        prioritizeTrips(matches, now)
    }

    fun closeSearch() {
        search = ""
        searchVisible = false
    }
    BackHandler(enabled = searchVisible && menuTripId == null && deleteTarget == null) { closeSearch() }
    TripPageFrame(
        title = "TripCanvas",
        contentSpacing = TripSpacing.md,
        compactHeader = true,
        contentOwnsScroll = true,
        trailingActions = {
            IconButton(
                onClick = {
                    if (searchVisible) closeSearch() else {
                        searchVisible = true
                        scope.launch { listState.scrollToItem(0) }
                    }
                },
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
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val columns = if (maxWidth >= 776.dp && LocalDensity.current.fontScale < 1.3f) 2 else 1
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(vertical = TripSpacing.md),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                item(key = "home-title") {
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        Text(
                            "내 여행",
                            modifier = Modifier.align(Alignment.CenterVertically).semantics { heading() },
                            style = MaterialTheme.typography.headlineLarge,
                            color = p.textPrimary
                        )
                        if (!allTrips.isNullOrEmpty()) {
                            TripPrimaryButton("새 여행 만들기", onCreateTrip, leadingIcon = TripIcons.Add, shape = CircleShape)
                        }
                    }
                }
                if (searchVisible) {
                    item(key = "home-search") {
                        TripTextField(
                            value = search,
                            onValueChange = { search = it },
                            label = "여행 검색",
                            placeholder = "여행명 또는 목적지"
                        )
                    }
                }
                item(key = "home-filters") {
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
                }
                item(key = "home-status") {
                    when (val result = state) {
                        TripListState.Loading -> TripLoadingState("여행 목록을 불러오는 중")
                        TripListState.Failed -> TripErrorState(
                            title = "여행 목록을 불러오지 못했습니다",
                            description = "기기 저장소를 확인한 뒤 다시 시도해 주세요.",
                            onRetry = { refresh++ }
                        )
                        is TripListState.Ready -> when {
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
                            else -> Text("여행 ${visible.size}개", style = MaterialTheme.typography.labelMedium, color = p.textSecondary)
                        }
                    }
                }
                homeTripList(visible, columns) { entry ->
                    val trip = entry.trip
                    TripListCard(
                        entry = entry,
                        now = now,
                        onTimeline = { onTimeline(trip.id) },
                        onOpen = { onOpenTrip(trip.id) },
                        onEdit = { onEditTrip(trip.id) },
                        onDelete = { deleteTarget = trip },
                        showMenu = menuTripId == trip.id,
                        onMenuChange = { show ->
                            if (show) menuTripId = trip.id
                            else if (menuTripId == trip.id) menuTripId = null
                        },
                        itineraryRepository = itineraryRepository,
                        checklistRepository = checklistRepository,
                        expenseRepository = expenseRepository
                    )
                }
                item(key = "home-banner") {
                    TripHomeBanner(canRequestAds = canRequestAds, billingResolved = billingResolved, adFree = adFree)
                }
            }
        }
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

private fun LazyListScope.homeTripList(
    entries: List<HomeTrip>,
    columns: Int,
    card: @Composable (HomeTrip) -> Unit
) {
    entries.groupBy(HomeTrip::phase).forEach { (phase, trips) ->
        if (phase == TripPhase.Completed && entries.first().phase != phase) {
            item(key = "home-past-trips") {
                Text(
                    "지난 여행",
                    modifier = Modifier.padding(top = TripSpacing.sm).semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = TripDesign.palette.textPrimary
                )
            }
        }
        if (columns == 1) {
            items(trips, key = { "trip:${it.trip.id}" }) { card(it) }
        } else {
            items(trips.chunked(columns), key = { "trip-row:${it.first().trip.id}" }) { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.md)) {
                    row.forEach { entry ->
                        key(entry.trip.id) { Box(Modifier.weight(1f)) { card(entry) } }
                    }
                    if (row.size == 1 && !row.single().featured) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun TripListCard(
    entry: HomeTrip,
    now: Instant,
    onTimeline: () -> Unit,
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
    val active = entry.phase == TripPhase.Active
    val date = if (active) now.atZone(ZoneId.of(trip.timeZoneId)).toLocalDate().toString() else null
    val metrics = if (checklistRepository != null && expenseRepository != null) {
        homeTripSummary(entry, itineraryRepository, checklistRepository, expenseRepository, date)
    } else null
    val action = metrics?.let { homeAction(entry.phase, it.schedules ?: 0, it.onDate) }
    val open = if (active && (action == null || action == TripSummaryAction.Visit)) onOpen else onTimeline
    val ink = if (active) p.onFeaturedSurface else p.textPrimary
    val secondary = if (active) p.onFeaturedSurfaceMuted else p.textSecondary
    val status = when (entry.phase) {
        TripPhase.Active -> "여행 중 · ${trip.summaryTiming(now)}"
        TripPhase.Upcoming -> "D-${trip.daysUntil(now)}"
        TripPhase.Completed -> "완료"
    }
    val details = listOf(
        tripDateRange(trip.startDate, trip.endDate),
        trip.city.ifBlank { trip.country }
    ).filter(String::isNotBlank).joinToString(" · ")
    if (showMenu) {
        DisposableEffect(trip.id) {
            onDispose { onMenuChange(false) }
        }
    }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        onClick = open,
        color = if (active) p.featuredSurface else p.surfaceSubtle,
        contentColor = ink,
        shape = MaterialTheme.shapes.medium
    ) {
        Column(
            modifier = Modifier.padding(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.md)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                    Surface(
                        shape = CircleShape,
                        color = if (active) p.onFeaturedSurface else p.primaryTint,
                        contentColor = if (active) p.featuredSurface else p.textPrimary
                    ) {
                        Text(
                            status,
                            modifier = Modifier.padding(horizontal = TripSpacing.sm, vertical = TripSpacing.xxs),
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                    Text(
                        trip.title,
                        style = if (active) MaterialTheme.typography.headlineSmall else MaterialTheme.typography.titleLarge,
                        color = ink
                    )
                    Text(details, style = MaterialTheme.typography.bodyMedium, color = secondary)
                }
                Box {
                    IconButton(
                        onClick = { onMenuChange(true) },
                        modifier = Modifier
                            .size(TripSizes.minimumTouchTarget)
                            .semantics { contentDescription = "${trip.title} 메뉴" }
                    ) {
                        Icon(TripIcons.MoreVert, contentDescription = null, tint = ink)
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
                            text = { Text("여행 정보 수정", color = p.textPrimary) },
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
            if (metrics != null && action != null) {
                HomeTripMetrics(metrics, ink, secondary)
                if (active) {
                    TripPrimaryButton(
                        action.label, open, Modifier.fillMaxWidth(), onFeaturedSurface = true,
                        trailingIcon = TripIcons.ChevronRight
                    )
                } else if (entry.phase == TripPhase.Upcoming) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(action.label, color = ink, style = MaterialTheme.typography.labelLarge)
                        Icon(TripIcons.ChevronRight, contentDescription = null, tint = ink)
                    }
                }
            }
        }
    }
}

private data class HomeTripSummary(
    val schedules: Int?,
    val onDate: Int,
    val completed: Int,
    val total: Int,
    val totals: ExpenseTotals,
    val budget: TripBudgetEntity?
)

@Composable
private fun homeTripSummary(
    entry: HomeTrip,
    itinerary: ItineraryRepository?,
    checklist: ChecklistRepository,
    expenses: ExpenseRepository,
    date: String?
): HomeTripSummary? {
    val trip = entry.trip
    val showBudget = entry.phase == TripPhase.Upcoming
    val flow = remember(trip.id, trip.currencyCode, showBudget, date, itinerary, checklist, expenses) {
        val counts = itinerary?.observeTripCount(trip.id) ?: flowOf(null)
        val budget = if (showBudget) expenses.observeBudget(trip.id) else flowOf(null)
        val onDate = if (date != null && itinerary != null) {
            itinerary.observeDay(trip.id, date).map { it.size }
        } else flowOf(0)
        combine(counts, checklist.observe(trip.id), expenses.observe(trip.id), budget, onDate) {
                schedules, items, entries, planned, onDateCount ->
            HomeTripSummary(
                schedules, onDateCount, items.count { it.checked }, items.size,
                calculateExpenseTotals(entries, trip.currencyCode), planned
            )
        }.catch { /* The trip remains available if a secondary metric cannot be read. */ }
    }
    return key(flow) { flow.collectAsState(initial = null).value }
}

@Composable
private fun HomeTripMetrics(data: HomeTripSummary, ink: Color, secondary: Color) {
    val totals = data.totals
    val metrics = buildList {
        data.schedules?.let { add("전체 일정" to it.toString()) }
        add("준비물" to if (data.total == 0) "미등록" else "${data.completed} / ${data.total}")
        val budget = data.budget
        if (budget != null) {
            add("예산" to displayMoney(budget.amountDecimal, budget.currencyCode))
        } else {
            add("지출" to displayMoney(totals.baseSpent.toPlainString(), totals.baseCurrency))
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 250.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                metrics.forEach { (label, value) ->
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                    ) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = secondary)
                        Text(value, style = MaterialTheme.typography.titleSmall, color = ink)
                    }
                }
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                metrics.forEach { (label, value) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                        Text(label, style = MaterialTheme.typography.bodyMedium, color = secondary)
                        Text(value, style = MaterialTheme.typography.titleSmall, color = ink)
                    }
                }
            }
        }
    }
    if (data.budget == null && totals.unconvertedByCurrency.isNotEmpty()) {
        val excluded = totals.unconvertedByCurrency.entries.joinToString(" · ") { (code, amount) ->
            displayMoney(amount.toPlainString(), code)
        }
        Text("미환산 $excluded 제외", style = MaterialTheme.typography.bodySmall, color = secondary)
    }
}
