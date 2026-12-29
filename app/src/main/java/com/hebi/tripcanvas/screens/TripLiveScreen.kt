package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.PlaceRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.VisitRecordEntity
import com.hebi.tripcanvas.designsystem.components.TripConfirmDialog
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripPrimaryButton
import com.hebi.tripcanvas.designsystem.components.TripSecondaryButton
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.components.TripTextField
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.findNextItineraryItem
import com.hebi.tripcanvas.domain.isInProgressAt
import com.hebi.tripcanvas.domain.itineraryOrder
import com.hebi.tripcanvas.domain.summaryTiming
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

internal val LocalTripClock = staticCompositionLocalOf { java.time.Clock.systemUTC() }

@Composable
internal fun tripClock(zone: ZoneId?): ZonedDateTime? {
    val lifecycleOwner = LocalLifecycleOwner.current
    val source = LocalTripClock.current
    val clock by produceState<ZonedDateTime?>(null, zone, lifecycleOwner, source) {
        if (zone != null) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val now = source.instant().atZone(zone)
                    value = now
                    val nextMinute = now.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
                    delay(Duration.between(now, nextMinute).toMillis().coerceAtLeast(1))
                }
            }
        }
    }
    return clock?.takeIf { it.zone == zone }
}

private val visitClockFormat = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)
    .withResolverStyle(ResolverStyle.STRICT)

@Composable
fun TripLiveScreen(
    tripId: String,
    trips: TripRepository,
    schedules: ItineraryRepository,
    journal: TravelJournalRepository,
    bookings: BookingRepository,
    onBack: () -> Unit,
    onBooking: (String) -> Unit,
    onExpenses: () -> Unit,
    onMemories: () -> Unit,
    onSchedule: (String) -> Unit,
    places: PlaceRepository,
    onPlaceDetail: (String) -> Unit,
    onScheduleMap: (String, String) -> Unit,
    onViewSchedule: (() -> Unit)? = null
) {
    val palette = TripDesign.palette
    val trip by remember(tripId) { trips.observeTrip(tripId) }.collectAsState(initial = null)
    val items by remember(tripId) { schedules.observeTrip(tripId) }.collectAsState(initial = emptyList())
    val visits by remember(tripId) { journal.visits(tripId) }.collectAsState(initial = emptyList())
    val reservations by remember(tripId) { bookings.observe(tripId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var error by remember(tripId) { mutableStateOf<String?>(null) }
    var savingId by remember(tripId) { mutableStateOf<String?>(null) }
    var editingVisitId by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    var removingVisitId by rememberSaveable(tripId) { mutableStateOf<String?>(null) }
    val zone = trip?.let { ZoneId.of(it.timeZoneId) }
    val now = tripClock(zone)
    val today = now?.toLocalDate()?.toString()
    val todays = items.filter { it.date == today }.sortedWith(itineraryOrder)
    val visitsByItem = visits.mapNotNull { visit -> visit.itineraryItemId?.let { it to visit } }.toMap()
    val visitedIds = visitsByItem.keys
    val visitedToday = todays.count { it.id in visitedIds }
    val next = now?.let { findNextItineraryItem(todays, it.zone.id, it.toInstant(), visitedIds) }
    val todayReservations = if (today == null) emptyList() else bookingRows(reservations, today, "all")

    fun saveVisit(itemId: String, failureMessage: String, action: suspend () -> String?) {
        if (savingId != null) return
        savingId = itemId
        error = null
        scope.launch {
            try {
                error = action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                error = failureMessage
            } finally {
                savingId = null
            }
        }
    }

    TripPageFrame(
        title = "오늘의 여행",
        onBack = onBack,
        contentSpacing = TripSpacing.md,
        bottomAction = {
            if (trip != null) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    TripSecondaryButton(label = "빠른 지출 등록", onClick = onExpenses, enabled = savingId == null)
                    TripSecondaryButton(label = "방문·사진 기록", onClick = onMemories, enabled = savingId == null)
                }
            }
        }
    ) {
        val data = trip
        if (data == null || now == null || today == null) {
            TripLoadingState("여행 정보를 불러오는 중")
        } else {
            val day = now.toLocalDate()
            val start = LocalDate.parse(data.startDate)
            val end = LocalDate.parse(data.endDate)
            val outsideTrip = day.isBefore(start) || day.isAfter(end)
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                TripSectionHeading(title = data.title, supportingText = tripZoneLabel(now))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                ) {
                    Text(tripDateLabel(today), style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                    if (!outsideTrip) {
                        val totalDays = ChronoUnit.DAYS.between(start, end) + 1
                        val dayNumber = ChronoUnit.DAYS.between(start, day) + 1
                        TripStatusTag("Day $dayNumber / $totalDays", tone = TripStatusTone.Accent)
                    }
                }
            }

            error?.let { TripErrorState(title = "방문 기록 오류", description = it) }
            if (outsideTrip) {
                TripEmptyState(
                    title = "오늘은 여행 기간 밖입니다.",
                    description = data.summaryTiming(now.toInstant()) + "\n" + tripDateRange(data.startDate, data.endDate),
                    actionLabel = "일정 보기",
                    onAction = onViewSchedule
                )
            } else {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
                ) {
                    TripSectionHeading(title = "오늘의 일정")
                    if (todays.isNotEmpty()) {
                        Text(
                            "방문 완료 $visitedToday / ${todays.size}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.textSecondary
                        )
                    }
                }
                if (todays.isEmpty()) {
                    TripEmptyState(
                        title = "오늘 등록된 일정이 없습니다.",
                        description = "다른 날짜의 일정을 확인하거나 새 일정을 추가해 보세요.",
                        actionLabel = "일정 보기",
                        onAction = onViewSchedule
                    )
                } else {
                    // Keep overdue items actionable without presenting them as upcoming.
                    val first = next ?: todays.firstOrNull { it.id !in visitedIds }
                val upcoming = if (next?.isInProgressAt(now) == true) {
                    todays.firstOrNull { row ->
                        row.id !in visitedIds && row.startTime?.let { LocalTime.parse(it).isAfter(now.toLocalTime()) } == true
                    }
                } else next
                    val ordered = if (first == null) todays else todays.sortedByDescending { it.id == first.id }
                    if (first == null) {
                        Text("예정된 다음 일정이 없습니다.", color = palette.textSecondary)
                    }
                    ordered.forEach { item ->
                        // The same item keeps its draft if a clock tick moves it down the list.
                        key(tripId, item.id) {
                            LiveScheduleCard(
                                item = item,
                                visit = visitsByItem[item.id],
                                zone = now.zone,
                                featured = first?.id == item.id,
                                nextLabel = when {
                                    item.id !in visitedIds && item.isInProgressAt(now) -> "진행 중"
                                    upcoming?.id == item.id -> "다음 일정"
                                    else -> null
                                },
                                savingId = savingId,
                                onCheckIn = { note ->
                                    saveVisit(item.id, "방문 기록을 저장하지 못했습니다.") {
                                        if (journal.checkIn(tripId, item.id, note)) null
                                        else "이미 방문한 일정이거나 일정을 찾을 수 없습니다."
                                    }
                                },
                                onEditVisit = { editingVisitId = it },
                                onRemoveVisit = { removingVisitId = it },
                                onSchedule = { onSchedule(item.id) },
                                placeLink = {
                                    schedulePlace(places, tripId, item.placeId)?.scheduleLink(
                                        onMap = { onScheduleMap(item.date, it) },
                                        onDetail = onPlaceDetail
                                    )
                                }
                            )
                        }
                    }
                    Text(
                        "방문 기록은 버튼을 눌렀을 때만 저장합니다. 위치를 자동 수집하지 않습니다.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.textSecondary
                    )
                }
            }

            TripSectionHeading(title = "오늘의 예약")
            if (todayReservations.isEmpty()) {
                Text("오늘 예정된 예약이 없습니다.", color = palette.textSecondary)
            } else {
                val context = androidx.compose.ui.platform.LocalContext.current
                val lifecycle = LocalLifecycleOwner.current.lifecycle
                todayReservations.forEach { booking ->
                    key(booking.id) {
                        val documents by remember(booking.id, bookings) {
                            bookings.attachments(booking.id)
                        }.collectAsState(initial = emptyList())
                        var openError by remember { mutableStateOf<String?>(null) }
                        var opening by remember { mutableStateOf(false) }
                        val openScope = rememberCoroutineScope()
                        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(TripSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                Text(bookingListLabel(booking.title, booking.referenceNumber),
                                    style = MaterialTheme.typography.titleMedium)
                                Text(booking.startAtLocal?.substringAfter("T")?.take(5) ?: "시간 미정",
                                    color = palette.textSecondary)
                                TripSecondaryButton(
                                    label = "예약 상세·편집",
                                    onClick = { onBooking(booking.id) },
                                    enabled = savingId == null
                                )
                                documents.forEach { document ->
                                    TripSecondaryButton(
                                        label = "파일 열기 · " + bookingListLabel(document.displayName, booking.referenceNumber),
                                        onClick = {
                                            if (!opening) {
                                                opening = true
                                                openError = null
                                                openScope.launch {
                                                    try {
                                                        openError = openBookingFile(context, document, lifecycle)
                                                    } finally {
                                                        opening = false
                                                    }
                                                }
                                            }
                                        },
                                        enabled = savingId == null && !opening
                                    )
                                }
                                openError?.let { Text(it, color = palette.error) }
                            }
                        }
                    }
                }
            }
        }
    }

    val editing = visits.firstOrNull { it.id == editingVisitId }
    if (editing != null && zone != null) {
        EditVisitTimeDialog(
            visit = editing,
            zone = zone,
            onDismiss = { editingVisitId = null },
            onSave = { timestamp ->
                editingVisitId = null
                val failed = "방문 시각을 수정하지 못했습니다."
                saveVisit(editing.itineraryItemId ?: editing.id, failed) {
                    if (journal.updateVisitTime(tripId, editing.id, timestamp)) null else failed
                }
            }
        )
    }
    val removing = visits.firstOrNull { it.id == removingVisitId }
    if (removing != null) {
        TripConfirmDialog(
            title = "방문 완료 취소",
            message = "'${removing.titleSnapshot}'의 방문 완료를 취소합니다. 연결된 사진과 메모는 여행 기록에 남습니다.",
            confirmLabel = "방문 취소",
            onDismiss = { removingVisitId = null },
            onConfirm = {
                removingVisitId = null
                val failed = "방문 완료를 취소하지 못했습니다."
                saveVisit(removing.itineraryItemId ?: removing.id, failed) {
                    if (journal.deleteVisit(tripId, removing.id)) null else failed
                }
            }
        )
    }
}

@Composable
private fun LiveScheduleCard(
    item: ItineraryItemEntity,
    visit: VisitRecordEntity?,
    zone: ZoneId,
    featured: Boolean,
    nextLabel: String?,
    savingId: String?,
    onCheckIn: (String) -> Unit,
    onEditVisit: (String) -> Unit,
    onRemoveVisit: (String) -> Unit,
    onSchedule: () -> Unit,
    placeLink: @Composable () -> SchedulePlaceLink?
) {
    val p = TripDesign.palette
    TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(TripSpacing.md),
            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)
            ) {
                when {
                    visit != null -> TripStatusTag("방문 완료", tone = TripStatusTone.Success)
                nextLabel != null -> TripStatusTag(nextLabel, tone = TripStatusTone.Accent)
                    featured -> TripStatusTag("미방문 일정")
                }
                Text(
                    item.startTime ?: "시간 미정",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.textSecondary
                )
            }
            Text(
                item.title,
                style = if (featured) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleMedium,
                color = p.textPrimary
            )
            if (visit != null) {
                val visitTime = Instant.ofEpochMilli(visit.visitAtUtcMillis).atZone(zone)
                Text(
                    "${tripDateLabel(visitTime.toLocalDate().toString())} · ${visitTime.format(visitClockFormat)}",
                    color = p.textSecondary
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    TripSecondaryButton(
                        label = "방문 시각 수정",
                        enabled = savingId == null,
                        onClick = { onEditVisit(visit.id) }
                    )
                    TripSecondaryButton(
                        label = "방문 완료 취소",
                        enabled = savingId == null,
                        onClick = { onRemoveVisit(visit.id) }
                    )
                }
            } else {
                var visitNote by rememberSaveable(item.id) { mutableStateOf("") }
                var expanded by rememberSaveable(item.id) { mutableStateOf(false) }
                if (featured || expanded || visitNote.isNotEmpty()) {
                    TripTextField(
                        value = visitNote,
                        onValueChange = { if (savingId == null && it.length <= 2000) visitNote = it },
                        label = "방문 메모 (선택)",
                        supportingText = "최대 2,000자",
                        singleLine = false
                    )
                    TripPrimaryButton(
                        label = if (savingId == item.id) "저장 중" else "방문 완료",
                        modifier = Modifier.fillMaxWidth(),
                        enabled = savingId == null,
                        onClick = { onCheckIn(visitNote) }
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        TripSecondaryButton("일정 상세", onSchedule, enabled = savingId == null)
                        placeLink()?.let { place ->
                            TripSecondaryButton(
                                label = place.label,
                                enabled = savingId == null,
                                onClick = place.open
                            )
                        }
                    }
                } else {
                    TripSecondaryButton(
                        label = "방문 기록하기",
                        onClick = { expanded = true },
                        enabled = savingId == null
                    )
                }
            }
        }
    }
}

@Composable
private fun EditVisitTimeDialog(
    visit: VisitRecordEntity,
    zone: ZoneId,
    onDismiss: () -> Unit,
    onSave: (Long) -> Unit
) {
    val palette = TripDesign.palette
    val original = Instant.ofEpochMilli(visit.visitAtUtcMillis).atZone(zone)
    var date by rememberSaveable(visit.id) { mutableStateOf(original.toLocalDate().toString()) }
    var time by rememberSaveable(visit.id) { mutableStateOf(original.format(visitClockFormat)) }
    var invalid by rememberSaveable(visit.id) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("방문 시각 수정") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)
            ) {
                Text("여행 시간대 · ${tripZoneLabel(zone.id, date)}", color = palette.textSecondary)
                TripTextField(
                    value = date,
                    onValueChange = {
                        date = it.take(10)
                        invalid = false
                    },
                    label = "방문 날짜",
                    placeholder = "YYYY-MM-DD"
                )
                TripTextField(
                    value = time,
                    onValueChange = {
                        time = it.take(5)
                        invalid = false
                    },
                    label = "방문 시각",
                    placeholder = "HH:mm"
                )
                if (invalid) Text("여행 시간대에서 유효한 날짜와 시각을 입력해 주세요.", color = palette.error)
            }
        },
        confirmButton = {
            TripPrimaryButton(label = "저장", onClick = {
                val timestamp = editedVisitTimestamp(date, time, original)
                if (timestamp == null) invalid = true else onSave(timestamp)
            })
        },
        dismissButton = { TripSecondaryButton(label = "취소", onClick = onDismiss) },
        containerColor = palette.surface
    )
}

internal fun editedVisitTimestamp(date: String, time: String, original: ZonedDateTime): Long? = runCatching {
    val local = LocalDate.parse(date.trim()).atTime(LocalTime.parse(time.trim(), visitClockFormat))
    if (local == original.toLocalDateTime().truncatedTo(ChronoUnit.MINUTES)) {
        original.toInstant().toEpochMilli()
    } else {
        val offsets = original.zone.rules.getValidOffsets(local)
        val offset = original.offset.takeIf { it in offsets } ?: offsets.first()
        local.toInstant(offset).toEpochMilli().takeIf { it > 0L }
    }
}.getOrNull()
