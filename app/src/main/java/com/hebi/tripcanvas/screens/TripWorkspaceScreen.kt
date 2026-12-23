package com.hebi.tripcanvas.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSizes
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.TripPhase
import com.hebi.tripcanvas.domain.TripSummaryAction
import com.hebi.tripcanvas.domain.TripSummaryFocus
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.calculateSettlement
import com.hebi.tripcanvas.domain.completedFocus
import com.hebi.tripcanvas.domain.completedTripFocus
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.domain.preparationFocus
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.domain.todayFocus
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Instant
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.Dispatchers

private sealed interface WorkspaceState {
    data object Loading : WorkspaceState
    data object Failed : WorkspaceState
    data class Ready(val trip: TripEntity?) : WorkspaceState
}

@Suppress("UNUSED_PARAMETER") // The tab host owns the former tool routes.
@Composable
fun TripWorkspaceScreen(
    onBack: () -> Unit,
    isPreview: Boolean,
    repository: TripRepository? = null,
    tripId: String? = null,
    onEdit: () -> Unit = {},
    journal: TravelJournalRepository? = null,
    itineraryRepository: ItineraryRepository? = null,
    onSchedule: () -> Unit = {},
    onPlaces: () -> Unit = {},
    onMap: () -> Unit = {},
    checklistRepository: ChecklistRepository? = null,
    expenseRepository: ExpenseRepository? = null,
    onChecklist: () -> Unit = {},
    onExpenses: () -> Unit = {},
    onSettlement: () -> Unit = {},
    onParticipants: () -> Unit = {},
    onBookings: () -> Unit = {},
    onLive: () -> Unit = {},
    onMemories: () -> Unit = {},
    onReport: () -> Unit = {},
    onWallpaper: (() -> Unit)? = null,
    finance: TripFinanceRepository? = null,
    bookings: BookingRepository? = null,
    onAddSchedule: (String) -> Unit = {},
    onQuickExpense: () -> Unit = {}
) {
    var refresh by remember(tripId) { mutableIntStateOf(0) }
    val flow = remember(repository, tripId, refresh) {
        repository?.takeIf { tripId != null }?.observeTrip(requireNotNull(tripId))
            ?.map<TripEntity?, WorkspaceState> { WorkspaceState.Ready(it) }
            ?.catch { emit(WorkspaceState.Failed) }
    }
    val state: WorkspaceState = if (isPreview) {
        WorkspaceState.Ready(null)
    } else if (flow != null) {
        key(tripId, refresh) { flow.collectAsState(initial = WorkspaceState.Loading).value }
    } else {
        WorkspaceState.Failed
    }
    val loaded = (state as? WorkspaceState.Ready)?.trip
    var showDelete by remember(tripId) { mutableStateOf(false) }
    val p = TripDesign.palette
    TripPageFrame(
        title = "여행 요약",
        contentSpacing = TripSpacing.md,
        compactHeader = true,
        onBack = onBack,
        trailingActions = {
            if (loaded != null) {
                TextButton(onClick = onEdit, modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)) {
                    Text("편집", color = p.primaryAction)
                }
                Box {
                    var showMenu by remember(loaded.id) { mutableStateOf(false) }
                    IconButton(onClick = { showMenu = true }, modifier = Modifier.size(TripSizes.minimumTouchTarget)) {
                        Icon(TripIcons.MoreVert, contentDescription = "여행 더보기", tint = p.textPrimary)
                    }
                    DropdownMenu(
                        expanded = showMenu,
                        onDismissRequest = { showMenu = false },
                        containerColor = p.surface,
                        border = BorderStroke(1.dp, p.outline),
                        tonalElevation = 0.dp,
                        shadowElevation = 0.dp
                    ) {
                        DropdownMenuItem(
                            text = { Text("여행 삭제", color = p.error) },
                            onClick = {
                                showMenu = false
                                showDelete = true
                            }
                        )
                    }
                }
            }
        }
    ) {
        when {
            isPreview -> TripEmptyState(
                title = "여행의 모든 정보를 한곳에",
                description = "여행을 선택하면 출발 전 준비, 오늘 일정, 여행 후 기록을 기간에 맞춰 보여 드려요."
            )
            state == WorkspaceState.Loading -> TripLoadingState("여행 정보를 불러오는 중")
            state == WorkspaceState.Failed -> TripErrorState(
                title = "여행 정보를 불러오지 못했습니다",
                description = "저장소를 확인한 뒤 다시 시도해 주세요.",
                onRetry = { refresh++ }
            )
            loaded == null -> TripEmptyState(
                title = "여행을 찾을 수 없습니다",
                description = "삭제되었거나 존재하지 않는 여행입니다."
            )
            else -> {
                val now = tripClock(ZoneId.of(loaded.timeZoneId))
                if (now == null) {
                    TripLoadingState("여행 정보를 불러오는 중")
                } else {
                    val instant = now.toInstant()
                    val phase = loaded.phase(instant)
                    val today = now.toLocalDate().toString()
                    val zone = if (phase == TripPhase.Active) tripZoneLabel(now)
                        else tripZoneLabel(loaded.timeZoneId, loaded.startDate)
                    WorkspaceHeader(loaded, instant, zone)
                    key(loaded.id, loaded.currencyCode, phase, today, refresh) {
                        val summaryFlow = remember(loaded, itineraryRepository, checklistRepository, expenseRepository,
                            journal, finance, bookings) {
                            observeSummary(
                                loaded, phase, today, itineraryRepository, checklistRepository,
                                expenseRepository, journal, finance, bookings
                            )
                        }
                        val summary by summaryFlow.collectAsState(initial = SummaryState.Loading)
                        when (val data = summary) {
                            SummaryState.Loading -> TripLoadingState("여행 요약을 불러오는 중")
                            SummaryState.Failed -> {
                                TripErrorState(
                                    title = "여행 요약을 불러오지 못했습니다",
                                    description = "기기 저장소를 확인한 뒤 다시 시도해 주세요.",
                                    onRetry = { refresh++ }
                                )
                                TripSecondaryButton("오늘의 여행", onLive, Modifier.fillMaxWidth())
                            }
                            is SummaryState.Ready -> {
                                val focus = when (phase) {
                                    TripPhase.Upcoming -> preparationFocus(
                                        data.schedules.size, data.checked, data.checklistSize
                                    )
                                    TripPhase.Active -> todayFocus(
                                        data.schedules, data.visitedIds, loaded.timeZoneId, instant
                                    )
                                    TripPhase.Completed -> requireNotNull(data.money.review)
                                }
                                val primary: () -> Unit = when (focus.action) {
                                    TripSummaryAction.FirstSchedule -> { { onAddSchedule(loaded.startDate) } }
                                    TripSummaryAction.AddPacking, TripSummaryAction.CheckPacking -> onChecklist
                                    TripSummaryAction.CheckSchedule -> onSchedule
                                    TripSummaryAction.AddToday -> { { onAddSchedule(today) } }
                                    TripSummaryAction.Visit, TripSummaryAction.Today -> onLive
                                    TripSummaryAction.Memories -> onMemories
                                    TripSummaryAction.Settlement -> onSettlement
                                    TripSummaryAction.Report -> onReport
                                }
                                SummaryLayout(
                                    action = {
                                        SummaryActionPanel(focus, primary)
                                        SummaryShortcuts(
                                            phase, focus.action, data,
                                            onLive, onChecklist, onBookings, onQuickExpense, onReport, onMemories
                                        )
                                    },
                                    metrics = {
                                        WorkspaceMetrics(
                                            data, phase, onSchedule, onChecklist, onExpenses, onBookings, onMemories
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (loaded != null && showDelete && repository != null) {
        TripDeleteDialog(
            trip = loaded,
            onDelete = repository::delete,
            onDeleted = {
                showDelete = false
                onBack()
            },
            onDismiss = { showDelete = false }
        )
    }
}

private data class SummaryMoney(
    val totals: ExpenseTotals,
    val review: TripSummaryFocus? = null
)

private sealed interface SummaryState {
    data object Loading : SummaryState
    data object Failed : SummaryState
    data class Ready(
        val schedules: List<ItineraryItemEntity>,
        val checked: Int,
        val checklistSize: Int,
        val budget: TripBudgetEntity?,
        val money: SummaryMoney,
        val visitedIds: Set<String>,
        val visitCount: Int,
        val momentCount: Int,
        val bookingsToday: Int
    ) : SummaryState
}

private fun observeSummary(
    trip: TripEntity,
    phase: TripPhase,
    today: String,
    itinerary: ItineraryRepository?,
    checklist: ChecklistRepository?,
    expenses: ExpenseRepository?,
    journal: TravelJournalRepository?,
    finance: TripFinanceRepository?,
    bookings: BookingRepository?
): Flow<SummaryState> {
    val id = trip.id
    val currency = trip.currencyCode
    val entries = expenses?.observe(id) ?: flowOf(emptyList())
    val money = if (phase == TripPhase.Completed && finance != null) {
        combine(entries, finance.participants(id), finance.shares(id), finance.confirmation(id)) {
                costs, people, shares, confirmation ->
            val review = completedTripFocus(confirmation?.fingerprint) {
                calculateSettlement(currency, people, costs, shares)
            }
            SummaryMoney(calculateExpenseTotals(costs, currency), review)
        }
    } else {
        entries.map { SummaryMoney(calculateExpenseTotals(it, currency), completedFocus(null, null)) }
    }
    val visits = journal?.takeUnless { phase == TripPhase.Upcoming }?.visits(id) ?: flowOf(emptyList())
    val moments = journal?.takeIf { phase == TripPhase.Completed }?.moments(id)?.map { it.size } ?: flowOf(0)
    val reservations = bookings?.takeIf { phase == TripPhase.Active }?.observe(id)?.map { items ->
        items.count { it.startAtLocal?.startsWith(today) == true }
    } ?: flowOf(0)
    val records = combine(visits, moments, reservations) { rows, count, booked ->
        Triple(rows, count, booked)
    }
    val schedules = itinerary?.takeUnless { phase == TripPhase.Completed }?.observeTrip(id) ?: flowOf(emptyList())
    val packing = checklist?.takeUnless { phase == TripPhase.Completed }?.observe(id) ?: flowOf(emptyList())
    val budget = expenses?.observeBudget(id) ?: flowOf(null)
    val summary: Flow<SummaryState> = combine(schedules, packing, budget, money, records) {
            items, list, planned, amounts, (rows, count, booked) ->
        SummaryState.Ready(
            schedules = items, checked = list.count { it.checked }, checklistSize = list.size,
            budget = planned, money = amounts, visitedIds = rows.mapNotNull { it.itineraryItemId }.toSet(),
            visitCount = rows.size, momentCount = count, bookingsToday = booked
        )
    }
    return summary.catch { emit(SummaryState.Failed) }.flowOn(Dispatchers.Default)
}

@Composable
private fun WorkspaceHeader(trip: TripEntity, now: Instant, zone: String) {
    val p = TripDesign.palette
    val destination = listOf(trip.country, trip.city).filter { it.isNotBlank() }.joinToString(" · ")
    val dates = tripDateRange(trip.startDate, trip.endDate)
    var showTravelDetails by rememberSaveable(trip.id) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
        Text(
            trip.title,
            modifier = Modifier.semantics { heading() },
            style = MaterialTheme.typography.headlineSmall,
            color = p.textPrimary
        )
        Text(trip.summaryTiming(now), style = MaterialTheme.typography.titleSmall, color = p.primaryAction)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            if (destination.isNotEmpty()) {
                Text(destination, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            }
            Text(dates, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
        val hasDetails = trip.purpose.isNotBlank() || trip.note.isNotBlank()
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            FlowRow(
                modifier = Modifier.align(Alignment.CenterVertically),
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
            ) {
                Text(zone, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                Text("기준 통화 ${trip.currencyCode}", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            }
            if (hasDetails) {
                TextButton(
                    onClick = { showTravelDetails = !showTravelDetails },
                    modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
                ) {
                    Text(if (showTravelDetails) "여행 설명 접기" else "여행 설명 보기", color = p.primaryAction)
                }
            }
        }
        if (hasDetails && showTravelDetails) {
            if (trip.purpose.isNotBlank()) {
                Text(trip.purpose, style = MaterialTheme.typography.bodyLarge, color = p.textPrimary)
            }
            if (trip.note.isNotBlank()) {
                Text(trip.note, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            }
        }
    }
}

@Composable
private fun SummaryLayout(action: @Composable () -> Unit, metrics: @Composable () -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 776.dp && LocalDensity.current.fontScale < 1.4f) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.lg)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                    action()
                }
                Column(Modifier.weight(1f)) { metrics() }
            }
        } else {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                action()
                metrics()
            }
        }
    }
}

@Composable
private fun SummaryActionPanel(focus: TripSummaryFocus, onClick: () -> Unit) {
    val p = TripDesign.palette
    Surface(modifier = Modifier.fillMaxWidth(), color = p.primaryTint, shape = MaterialTheme.shapes.medium) {
        Column(
            Modifier.padding(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                if (focus.action == TripSummaryAction.Visit && focus.detail != null) {
                    Text(focus.detail, style = MaterialTheme.typography.labelLarge, color = p.primaryAction)
                }
                Text(
                    focus.heading,
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.titleLarge,
                    color = p.textPrimary
                )
                if (focus.action != TripSummaryAction.Visit && focus.detail != null) {
                    Text(focus.detail, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                }
            }
            TripPrimaryButton(focus.action.label, onClick, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun SummaryShortcuts(
    phase: TripPhase,
    primary: TripSummaryAction,
    data: SummaryState.Ready,
    onLive: () -> Unit,
    onChecklist: () -> Unit,
    onBookings: () -> Unit,
    onQuickExpense: () -> Unit,
    onReport: () -> Unit,
    onMemories: () -> Unit
) {
    val liveLabel = TripSummaryAction.Today.label
    val links = buildList {
        when (phase) {
            TripPhase.Upcoming -> {
                add("예약 자료" to onBookings)
                if (!primary.opensPacking) add("준비물" to onChecklist)
            }
            TripPhase.Active -> {
                if (!primary.opensLive) add(liveLabel to onLive)
                add("빠른 지출" to onQuickExpense)
            }
            TripPhase.Completed -> {
                if (primary != TripSummaryAction.Report) add("여행 리포트" to onReport)
                val first = data.visitCount == 0 && data.momentCount == 0 && data.money.totals.count == 0
                add((if (first) "첫 기록 남기기" else "기록 보기") to onMemories)
            }
        }
        if (phase != TripPhase.Active && size < 2) add(liveLabel to onLive)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.4f) {
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                links.forEach { (label, open) -> TripSecondaryButton(label, open, Modifier.fillMaxWidth()) }
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                links.forEach { (label, open) -> TripSecondaryButton(label, open, Modifier.weight(1f)) }
            }
        }
    }
    if (!primary.opensLive && links.none { it.first == liveLabel }) {
        TextButton(
            onClick = onLive,
            modifier = Modifier.fillMaxWidth().heightIn(min = TripSizes.minimumTouchTarget)
        ) {
            Text(liveLabel, color = TripDesign.palette.primaryAction)
            Icon(TripIcons.ChevronRight, contentDescription = null, tint = TripDesign.palette.primaryAction)
        }
    }
}

@Composable
private fun WorkspaceMetrics(
    data: SummaryState.Ready,
    phase: TripPhase,
    onSchedule: () -> Unit,
    onChecklist: () -> Unit,
    onExpenses: () -> Unit,
    onBookings: () -> Unit,
    onMemories: () -> Unit
) {
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = TripSpacing.md, vertical = TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            when (phase) {
                TripPhase.Upcoming -> {
                    SummaryLine("일정", "${data.schedules.size}개", onSchedule)
                    TripDivider()
                    SummaryPacking(data.checked, data.checklistSize, onClick = onChecklist)
                    TripDivider()
                    SummaryExpenses(data.money.totals, data.budget, showBudgetFirst = true, onClick = onExpenses)
                }
                TripPhase.Active -> {
                    SummaryLine("오늘 예약", "${data.bookingsToday}건", onBookings)
                    TripDivider()
                    SummaryExpenses(data.money.totals, data.budget, onClick = onExpenses)
                    TripDivider()
                    SummaryPacking(data.checked, data.checklistSize, "전체 준비물", onChecklist)
                }
                TripPhase.Completed -> {
                    SummaryLine("방문", "${data.visitCount}건", onMemories)
                    TripDivider()
                    SummaryLine("사진·메모", "${data.momentCount}건", onMemories)
                    TripDivider()
                    SummaryExpenses(data.money.totals, data.budget, onClick = onExpenses)
                }
            }
        }
    }
}
