package com.hebi.tripcanvas.screens

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import com.hebi.tripcanvas.data.local.VisitRecordEntity
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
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
import com.hebi.tripcanvas.domain.checklistCompletionFraction
import com.hebi.tripcanvas.domain.checklistCompletionPercent
import com.hebi.tripcanvas.domain.completedFocus
import com.hebi.tripcanvas.domain.completedTripFocus
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.domain.preparationFocus
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.domain.todayFocus
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.ZoneId
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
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
    onPlaceDetail: (String) -> Unit = {},
    onVisitBooking: (String) -> Unit = {},
    onEditSchedule: (String) -> Unit = {},
    onSplit: (String) -> Unit = {},
    onTodaySchedule: (String) -> Unit = {},
    onMemories: () -> Unit = {},
    onReport: () -> Unit = {},
    onWallpaper: (() -> Unit)? = null,
    finance: TripFinanceRepository? = null,
    bookings: BookingRepository? = null,
    onAddSchedule: (String) -> Unit = {},
    onQuickExpense: () -> Unit = {},
    places: PlaceRepository? = null,
    onScheduleMap: (String, String) -> Unit = { _, _ -> }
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
    val p = TripDesign.palette
    val clock = LocalTripClock.current
    var expandedDate by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var notes by rememberSaveable(tripId) { mutableStateOf(emptyMap<String, String>()) }
    val updateNote: (String, String) -> Unit = { id, text ->
        notes = if (text.isEmpty()) notes - id else notes + (id to text)
    }
    val closeDetails = { expandedDate = null }
    val summaryScroll = rememberScrollState()
    val visitsScroll = rememberScrollState()
    BackHandler(enabled = expandedDate != null) { closeDetails() }
    TripPageFrame(
        title = "여행 요약",
        contentSpacing = TripSpacing.md,
        compactHeader = true,
        onBack = if (expandedDate != null) closeDetails else onBack,
        contentScrollState = if (expandedDate != null) visitsScroll else summaryScroll,
        trailingActions = {
            if (loaded != null) {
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
                            text = { Text("여행 정보 수정") },
                            onClick = { showMenu = false; onEdit() }
                        )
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
                    WorkspaceHeader(loaded, timing.takeUnless { phase == TripPhase.Upcoming }, zone, phase == TripPhase.Active)
                    key(loaded.id, loaded.currencyCode, phase, today, refresh) {
                        var savedVisitTitle by remember { mutableStateOf<String?>(null) }
                        var visitError by remember { mutableStateOf<String?>(null) }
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
                                TripSecondaryButton("일정 편집", onSchedule, Modifier.fillMaxWidth())
                            }
                            is SummaryState.Ready -> {
                                val hasToday = phase == TripPhase.Active && data.schedules.any { it.date == today }
                                val showVisits = hasToday && expandedDate == today
                                LaunchedEffect(today, hasToday) {
                                    if (!showVisits) expandedDate = null
                                }
                                if (showVisits && journal != null && bookings != null) {
                                    TripVisitDetails(
                                        data = loaded, now = now, items = data.schedules, visits = data.visits,
                                        drafts = notes, onDraft = updateNote,
                                        journal = journal, bookings = bookings, onClose = closeDetails,
                                        onBooking = onVisitBooking, onSchedule = onEditSchedule,
                                        onExpenses = onQuickExpense, onMemories = onMemories,
                                        places = places, onPlaceDetail = onPlaceDetail, onScheduleMap = onScheduleMap
                                    )
                                } else {
                                    // Keep unsaved notes accessible even after the local day or trip has ended.
                                    notes.forEach { (id, note) ->
                                        val item = data.schedules.firstOrNull { it.id == id }
                                        if (!hasToday || item?.date != today || id in data.visitedIds) {
                                            Text("작성 중인 방문 메모 · ${item?.title.orEmpty()}", color = p.textSecondary)
                                            SelectionContainer { Text(note, color = p.textPrimary) }
                                        }
                                    }
                                    val showDetails: () -> Unit = { expandedDate = today }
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
                                        TripSummaryAction.CheckSchedule -> onSchedule
                                        TripSummaryAction.AddToday -> { { onAddSchedule(today) } }
                                        TripSummaryAction.Visit, TripSummaryAction.Today -> showDetails
                                        TripSummaryAction.Memories -> onMemories
                                        TripSummaryAction.Settlement -> onSettlement
                                        TripSummaryAction.Report -> onReport
                                    }
                                    val next = focus.nextScheduleId?.let { id ->
                                        data.schedules.firstOrNull { it.id == id }
                                    }
                                    if (phase == TripPhase.Completed) {
                                        CompletedSummary(data, focus, onReport, onSettlement, onMemories, onSchedule, onSplit)
                                    } else {
                                        SummaryLayout(
                                            action = {
                                                if (next != null && journal != null) {
                                                    val place = schedulePlace(places, loaded.id, next.placeId)
                                                    LiveSummaryCard(
                                                        schedule = next,
                                                        detail = focus.detail.orEmpty(),
                                                        place = place?.scheduleLink(
                                                            onMap = { onScheduleMap(next.date, it) },
                                                            onDetail = onPlaceDetail,
                                                            mapLabel = "지도 보기"
                                                        ),
                                                        saving = savingVisit,
                                                        onVisit = {
                                                            if (!savingVisit) {
                                                                savingVisit = true
                                                                visitError = null
                                                                savedVisitTitle = null
                                                                scope.launch {
                                                                    try {
                                                                        val date = clock.instant().atZone(now.zone).toLocalDate()
                                                                        if (date != now.toLocalDate()) {
                                                                            visitError = "날짜가 바뀌었습니다. 일정을 다시 확인해 주세요."
                                                                        } else if (journal.checkIn(loaded.id, next.id, notes[next.id].orEmpty())) {
                                                                            updateNote(next.id, "")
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
                                                if (hasToday && savedVisitTitle != null) {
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
                                                    phase, focus.action, data.bookingsToday,
                                                    showDetails, { onTodaySchedule(today) },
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

@Composable
internal fun schedulePlace(places: PlaceRepository?, tripId: String, placeId: String?): PlaceEntity? {
    if (places == null || placeId == null) return null
    return key(places, tripId, placeId) {
        remember(places, tripId, placeId) {
            summaryPlace { places.observePlace(tripId, placeId) }
        }.collectAsState(initial = null).value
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
        val visits: List<VisitRecordEntity>,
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
    val schedules = itinerary?.observeTrip(id) ?: flowOf(emptyList())
    val packing = checklist?.takeUnless { phase == TripPhase.Completed }?.observe(id) ?: flowOf(emptyList())
    val budget = expenses?.observeBudget(id) ?: flowOf(null)
    val summary: Flow<SummaryState> = combine(schedules, packing, budget, money, records) {
            items, list, planned, amounts, (rows, moments, booked) ->
        SummaryState.Ready(
            schedules = items, checked = list.count { it.checked }, checklistSize = list.size,
            budget = planned, money = amounts, visits = rows, visitedIds = rows.mapNotNull { it.itineraryItemId }.toSet(),
            visitCount = rows.size, momentCount = moments.size,
            coverCandidates = moments.mapNotNull { it.photoUri }, bookingsToday = booked
        )
    }
    return summary.catch { emit(SummaryState.Failed) }.flowOn(Dispatchers.Default)
}

@Composable
private fun WorkspaceHeader(trip: TripEntity, timing: String?, zone: String, active: Boolean) {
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
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
        ) {
            if (timing != null) {
                Text(timing, Modifier.align(Alignment.CenterVertically),
                    style = MaterialTheme.typography.titleSmall, color = p.textSecondary)
            }
            TextButton(
                onClick = { showTravelDetails = !showTravelDetails },
                modifier = Modifier.heightIn(min = TripSizes.minimumTouchTarget)
            ) {
                Text(if (showTravelDetails) "여행 설명 접기" else "여행 설명 보기", color = p.primaryAction)
            }
        }
        if (!active || showTravelDetails) {
            Text(listOf(destination, dates).filter { it.isNotBlank() }.joinToString(" · "),
                style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
        }
        if (showTravelDetails) {
            Text("$zone · 기준 통화 ${trip.currencyCode}", style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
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
    place: SchedulePlaceLink?,
    saving: Boolean,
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
            if (place != null && place.name.isNotBlank()) {
                Text(place.name, style = MaterialTheme.typography.bodyMedium, color = p.onFeaturedSurfaceMuted)
            }
            val visit: @Composable (Modifier) -> Unit = {
                TripPrimaryButton(
                    if (saving) "저장 중" else "방문 완료", onVisit, it,
                    enabled = !saving, onFeaturedSurface = true, leadingIcon = TripIcons.Check
                )
            }
            if (place == null) {
                visit(Modifier.fillMaxWidth())
            } else {
                SummaryActions(visit, {
                    TripSecondaryButton(place.label, place.open, it, enabled = !saving, onFeaturedSurface = true)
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
    onDetails: () -> Unit,
    onTimeline: () -> Unit,
    onChecklist: () -> Unit,
    onBookings: () -> Unit,
    onQuickExpense: () -> Unit
) {
    if (phase == TripPhase.Upcoming) {
        SummaryActions(
            { TripSecondaryButton("준비물 확인", onChecklist, it) },
            { TripSecondaryButton("예약 자료", onBookings, it) }
        )
    } else if (phase == TripPhase.Active) {
        if (primary == TripSummaryAction.AddToday) {
            TripSecondaryButton("다른 날짜 보기", onTimeline, Modifier.fillMaxWidth())
            if (reservations > 0) TripSecondaryButton("예약 ${reservations}건", onBookings, Modifier.fillMaxWidth())
            return
        }
        SummaryActions(
            { TripSecondaryButton("빠른 지출 등록", onQuickExpense, it) },
            { TripSecondaryButton(if (reservations > 0) "오늘 예약 ${reservations}건" else "전체 예약 보기", onBookings, it) }
        )
        if (primary == TripSummaryAction.Today) {
            TripSecondaryButton("전체 일정", onTimeline, Modifier.fillMaxWidth())
        } else {
            SummaryActions(
                { TripSecondaryButton("방문 기록 확인", onDetails, it) },
                { TripSecondaryButton(if (primary == TripSummaryAction.Memories) "일정 편집" else "전체 일정", onTimeline, it) }
            )
        }
    }
}

@Composable
private fun CompletedSummary(
    data: SummaryState.Ready,
    review: TripSummaryFocus,
    onReport: () -> Unit,
    onSettlement: () -> Unit,
    onMemories: () -> Unit,
    onSchedule: () -> Unit,
    onSplit: (String) -> Unit
) {
    val p = TripDesign.palette
    TripSurfacePanel(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
            Text(review.heading, Modifier.semantics { heading() },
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
            if (review.action == TripSummaryAction.Settlement) {
                review.detail?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary) }
                val expense = review.expenseToReview
                if (expense != null) {
                    val needsRate = totals.unconvertedByCurrency.isNotEmpty()
                    if (needsRate) {
                        Text("환율을 먼저 입력한 뒤 결제자와 분담을 확인하세요.", color = p.textSecondary)
                    }
                    TripPrimaryButton(
                        if (needsRate) "환율 입력" else "결제자·분담 입력",
                        { onSplit(expense) }, Modifier.fillMaxWidth()
                    )
                    TripSecondaryButton(review.action.label, onSettlement, Modifier.fillMaxWidth())
                } else {
                    TripPrimaryButton(review.action.label, onSettlement, Modifier.fillMaxWidth())
                }
            } else {
                TripPrimaryButton("여행 리포트 보기", onReport, Modifier.fillMaxWidth())
            }
        }
    }
    TripSecondaryButton("일정 편집", onSchedule, Modifier.fillMaxWidth())
    if (review.action == TripSummaryAction.Settlement) {
        TripSecondaryButton("여행 리포트 보기", onReport, Modifier.fillMaxWidth())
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
