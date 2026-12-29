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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripFinanceRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.PlaceEntity
import com.hebi.tripcanvas.data.local.TripBudgetEntity
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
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
import com.hebi.tripcanvas.domain.checklistCompletionFraction
import com.hebi.tripcanvas.domain.checklistCompletionPercent
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.calculateSettlement
import com.hebi.tripcanvas.domain.completedFocus
import com.hebi.tripcanvas.domain.completedTripFocus
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.domain.preparationFocus
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.domain.todayFocus
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.ZoneId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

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
    onBookings: (String?) -> Unit = {},
    onPlaceDetail: ((String) -> Unit)? = null,
    onLive: () -> Unit = {},
    onMemories: () -> Unit = {},
    onReport: () -> Unit = {},
    onWallpaper: (() -> Unit)? = null,
    finance: TripFinanceRepository? = null,
    bookings: BookingRepository? = null,
    onAddSchedule: (String) -> Unit = {},
    onQuickExpense: () -> Unit = {},
    places: PlaceRepository? = null,
    onScheduleMap: ((String, String) -> Unit)? = null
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
    val scope = rememberCoroutineScope()
    var savingVisit by remember(tripId) { mutableStateOf(false) }
    var savedVisitTitle by remember(tripId) { mutableStateOf<String?>(null) }
    var visitError by remember(tripId) { mutableStateOf<String?>(null) }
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
                    val timing = loaded.summaryTiming(instant)
                    WorkspaceHeader(loaded, timing.takeUnless { phase == TripPhase.Upcoming }, zone)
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
                                if (phase == TripPhase.Active) {
                                    TripSecondaryButton("오늘의 여행", onLive, Modifier.fillMaxWidth())
                                }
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
                                val next = focus.nextScheduleId?.let { id ->
                                    data.schedules.firstOrNull { it.id == id }
                                }
                                if (phase == TripPhase.Completed) {
                                    CompletedSummary(data, focus, onReport, onSettlement, onMemories)
                                } else {
                                    SummaryLayout(
                                        action = {
                                            if (next != null && journal != null) {
                                                val placeId = next.placeId
                                                val place = key(loaded.id, placeId) {
                                                    val placeFlow = remember(places, loaded.id, placeId) {
                                                        if (placeId == null || places == null) flowOf(null)
                                                        else summaryPlace { places.observePlace(loaded.id, placeId) }
                                                    }
                                                    placeFlow.collectAsState(initial = null).value
                                                }
                                                LiveSummaryCard(
                                                    schedule = next,
                                                    detail = focus.detail.orEmpty(),
                                                    placeName = place?.name,
                                                    saving = savingVisit,
                                                    placeActionLabel = if (place?.hasMapCoordinates() == true) "지도 보기" else "장소 상세",
                                                    onPlace = when {
                                                        place == null -> null
                                                        place.hasMapCoordinates() && onScheduleMap != null ->
                                                            { { onScheduleMap(next.date, place.id) } }
                                                        onPlaceDetail != null -> { { onPlaceDetail(place.id) } }
                                                        else -> null
                                                    },
                                                    onVisit = {
                                                        if (!savingVisit) {
                                                            savingVisit = true
                                                            visitError = null
                                                            savedVisitTitle = null
                                                            scope.launch {
                                                                try {
                                                                    if (journal.checkIn(loaded.id, next.id)) {
                                                                        savedVisitTitle = next.title
                                                                    } else {
                                                                        visitError = "이미 방문한 일정이거나 일정을 찾을 수 없습니다."
                                                                    }
                                                                } catch (cancelled: CancellationException) {
                                                                    throw cancelled
                                                                } catch (_: Exception) {
                                                                    visitError = "방문 기록을 저장하지 못했습니다."
                                                                } finally {
                                                                    savingVisit = false
                                                                }
                                                            }
                                                        }
                                                    }
                                                )
                                            } else {
                                                SummaryActionPanel(
                                                    focus = focus,
                                                    timing = timing.takeIf { phase == TripPhase.Upcoming },
                                                    packing = (data.checked to data.checklistSize).takeIf { phase == TripPhase.Upcoming },
                                                    onClick = primary
                                                )
                                            }
                                            if (phase == TripPhase.Active && savedVisitTitle != null) {
                                                Text(
                                                    "$savedVisitTitle 방문을 기록했어요.",
                                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                                    style = MaterialTheme.typography.bodyMedium,
                                                    color = p.success
                                                )
                                            }
                                            if (phase == TripPhase.Active) {
                                                visitError?.let {
                                                    TripErrorState(title = "방문 기록 오류", description = it)
                                                }
                                            }
                                            SummaryShortcuts(
                                                phase, focus.action, data.bookingsToday, onLive,
                                                onChecklist, {
                                                    onBookings(today.takeIf { phase == TripPhase.Active && data.bookingsToday > 0 })
                                                }, onQuickExpense
                                            )
                                        },
                                        metrics = {
                                            WorkspaceMetrics(data, phase, onSchedule, onChecklist, onExpenses)
                                        }
                                    )
                                }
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

// Place metadata can be unavailable while the itinerary is still usable.
internal fun summaryPlace(observe: () -> Flow<PlaceEntity?>): Flow<PlaceEntity?> =
    flow { emitAll(observe()) }.catch { error ->
        if (error is CancellationException || error !is Exception) throw error
        emit(null)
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
        val coverCandidates: List<String>,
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
    val moments = journal?.takeIf { phase == TripPhase.Completed }?.moments(id) ?: flowOf(emptyList())
    val reservations = bookings?.takeIf { phase == TripPhase.Active }?.observe(id)?.map { items ->
        bookingRows(items, today, "all").size
    } ?: flowOf(0)
    val records = combine(visits, moments, reservations) { rows, media, booked -> Triple(rows, media, booked) }
    val schedules = itinerary?.takeUnless { phase == TripPhase.Completed }?.observeTrip(id) ?: flowOf(emptyList())
    val packing = checklist?.takeUnless { phase == TripPhase.Completed }?.observe(id) ?: flowOf(emptyList())
    val budget = expenses?.observeBudget(id) ?: flowOf(null)
    val summary: Flow<SummaryState> = combine(schedules, packing, budget, money, records) {
            items, list, planned, amounts, (rows, moments, booked) ->
        SummaryState.Ready(
            schedules = items, checked = list.count { it.checked }, checklistSize = list.size,
            budget = planned, money = amounts, visitedIds = rows.mapNotNull { it.itineraryItemId }.toSet(),
            visitCount = rows.size, momentCount = moments.size,
            coverCandidates = moments.mapNotNull { it.photoUri }, bookingsToday = booked
        )
    }
    return summary.catch { emit(SummaryState.Failed) }.flowOn(Dispatchers.Default)
}

@Composable
private fun WorkspaceHeader(trip: TripEntity, timing: String?, zone: String) {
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
        if (timing != null) {
            Text(timing, style = MaterialTheme.typography.titleSmall, color = p.textSecondary)
        }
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
        if (maxWidth >= 776.dp && LocalDensity.current.fontScale < 1.3f) {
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
private fun SummaryActionPanel(
    focus: TripSummaryFocus,
    timing: String?,
    packing: Pair<Int, Int>?,
    onClick: () -> Unit
) {
    val p = TripDesign.palette
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
            if (timing != null) TripStatusTag(timing)
            Text(
                focus.heading,
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge,
                color = p.textPrimary
            )
            focus.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary) }
            if (packing != null) {
                val (checked, total) = packing
                val percent = checklistCompletionPercent(checked, total)
                if (percent != null) {
                    Text("준비물 $checked / $total", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                    TripProgressIndicator(checklistCompletionFraction(checked, total), "준비물 $percent% 완료")
                }
            }
            TripPrimaryButton(focus.action.label, onClick, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun LiveSummaryCard(
    schedule: ItineraryItemEntity,
    detail: String,
    placeName: String?,
    saving: Boolean,
    placeActionLabel: String,
    onPlace: (() -> Unit)?,
    onVisit: () -> Unit
) {
    val p = TripDesign.palette
    Surface(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium, color = p.featuredSurface) {
        Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
            Text(detail, style = MaterialTheme.typography.labelLarge, color = p.onFeaturedSurfaceMuted)
            Text(
                schedule.title, Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineSmall, color = p.onFeaturedSurface
            )
            if (!placeName.isNullOrBlank()) {
                Text(placeName, style = MaterialTheme.typography.bodyMedium, color = p.onFeaturedSurfaceMuted)
            }
            val visit: @Composable (Modifier) -> Unit = {
                TripPrimaryButton(
                    if (saving) "저장 중" else "방문 완료", onVisit, it,
                    enabled = !saving, onFeaturedSurface = true, leadingIcon = TripIcons.Check
                )
            }
            if (onPlace == null) {
                visit(Modifier.fillMaxWidth())
            } else {
                SummaryActions(visit, {
                    TripSecondaryButton(placeActionLabel, onPlace, it, enabled = !saving, onFeaturedSurface = true)
                })
            }
        }
    }
}

@Composable
private fun SummaryActions(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth < 320.dp || LocalDensity.current.fontScale >= 1.3f) {
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SummaryShortcuts(
    phase: TripPhase,
    primary: TripSummaryAction,
    reservations: Int,
    onLive: () -> Unit,
    onChecklist: () -> Unit,
    onBookings: () -> Unit,
    onQuickExpense: () -> Unit
) {
    if (phase == TripPhase.Upcoming) {
        if (primary.opensPacking) {
            TripSecondaryButton("예약 자료", onBookings, Modifier.fillMaxWidth())
        } else {
            SummaryActions(
                { TripSecondaryButton("준비물", onChecklist, it) },
                { TripSecondaryButton("예약 자료", onBookings, it) }
            )
        }
    } else if (phase == TripPhase.Active) {
        SummaryActions(
            { TripSecondaryButton("빠른 지출 등록", onQuickExpense, it) },
            { TripSecondaryButton(if (reservations > 0) "오늘 예약 ${reservations}건" else "전체 예약 보기", onBookings, it) }
        )
        if (primary != TripSummaryAction.Today) {
            TripSecondaryButton("오늘의 여행", onLive, Modifier.fillMaxWidth())
        }
    }
}

@Composable
private fun CompletedSummary(
    data: SummaryState.Ready,
    review: TripSummaryFocus,
    onReport: () -> Unit,
    onSettlement: () -> Unit,
    onMemories: () -> Unit
) {
    val p = TripDesign.palette
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
            Text("여행을 돌아보세요", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge, color = p.textPrimary)
            if (data.coverCandidates.isNotEmpty()) {
                TravelPhotoThumbnail(data.coverCandidates)
            }
            Text("방문 ${data.visitCount}건 · 사진·메모 ${data.momentCount}건",
                style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
            val totals = data.money.totals
            val amount = displayMoney(totals.baseSpent.toPlainString(), totals.baseCurrency)
            Text("기록된 경비 $amount", style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
            if (totals.unconvertedByCurrency.isNotEmpty()) {
                Text("미환산 외화는 경비 합계에서 제외돼요.", style = MaterialTheme.typography.bodySmall, color = p.warning)
            }
            if (review.action == TripSummaryAction.Report && review.detail != null) {
                Text("정산 ${review.detail}", style = MaterialTheme.typography.bodySmall, color = p.textSecondary)
            }
            TripPrimaryButton("여행 리포트 보기", onReport, Modifier.fillMaxWidth())
        }
    }
    if (review.action == TripSummaryAction.Settlement) {
        TripSurfacePanel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)) {
                Text(review.heading, style = MaterialTheme.typography.titleMedium, color = p.textPrimary)
                review.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary) }
                TripSecondaryButton(review.action.label, onSettlement, Modifier.fillMaxWidth())
            }
        }
    }
    val first = data.visitCount == 0 && data.momentCount == 0 && data.money.totals.count == 0
    TripSecondaryButton(if (first) "첫 기록 남기기" else "기록 보기", onMemories, Modifier.fillMaxWidth())
}

@Composable
private fun WorkspaceMetrics(
    data: SummaryState.Ready,
    phase: TripPhase,
    onSchedule: () -> Unit,
    onChecklist: () -> Unit,
    onExpenses: () -> Unit
) {
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = TripSpacing.md, vertical = TripSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            if (phase == TripPhase.Upcoming) {
                SummaryLine("일정", "${data.schedules.size}개", onSchedule)
                TripDivider()
                SummaryExpenses(data.money.totals, data.budget, showBudgetFirst = true, onClick = onExpenses)
            } else {
                SummaryExpenses(data.money.totals, data.budget, onClick = onExpenses, showRemainingFirst = true)
                TripDivider()
                SummaryPacking(data.checked, data.checklistSize, "전체 준비물", onChecklist)
            }
        }
    }
}
