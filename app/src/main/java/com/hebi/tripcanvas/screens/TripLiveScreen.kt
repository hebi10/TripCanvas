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
import androidx.compose.runtime.produceState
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
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripRepository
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
import com.hebi.tripcanvas.domain.itineraryOrder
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

@Composable
internal fun tripClock(zone: ZoneId?): ZonedDateTime? {
    val lifecycleOwner = LocalLifecycleOwner.current
    val clock by produceState<ZonedDateTime?>(null, zone, lifecycleOwner) {
        if (zone != null) {
            lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val now = ZonedDateTime.now(zone)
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
    onScheduleMap: (String, String) -> Unit
) {
    val palette = TripDesign.palette
    val trip by remember(tripId) { trips.observeTrip(tripId) }.collectAsState(initial = null)
    val items by remember(tripId) { schedules.observeTrip(tripId) }.collectAsState(initial = emptyList())
    val visits by remember(tripId) { journal.visits(tripId) }.collectAsState(initial = emptyList())
    val reservations by remember(tripId) { bookings.observe(tripId) }.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var error by remember(tripId) { mutableStateOf<String?>(null) }
    var visitNote by rememberSaveable(tripId) { mutableStateOf("") }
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
    val todayReservations = if (today == null) emptyList() else reservations.filter {
        it.startAtLocal?.startsWith(today) == true
    }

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
                    TripPrimaryButton(label = "빠른 지출 등록", onClick = onExpenses, enabled = savingId == null)
                    TripSecondaryButton(label = "방문·사진 기록", onClick = onMemories, enabled = savingId == null)
                }
            }
        }
    ) {
        val data = trip
        if (data == null || today == null) {
            TripLoadingState("여행 정보를 불러오는 중")
        } else {
            TripSectionHeading(title = data.title, supportingText = "여행 현지 날짜 · " + data.timeZoneId)
            Text(today, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
            val day = LocalDate.parse(today)
            val start = LocalDate.parse(data.startDate)
            val end = LocalDate.parse(data.endDate)
            if (day.isBefore(start) || day.isAfter(end)) {
                Text("오늘은 여행 기간 밖입니다.", color = palette.textSecondary)
            } else {
                val totalDays = ChronoUnit.DAYS.between(start, end) + 1
                val dayNumber = ChronoUnit.DAYS.between(start, day) + 1
                Text("Day $dayNumber / $totalDays", color = palette.textSecondary)
            }

            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    TripSectionHeading(title = "다음 일정")
                    if (next != null) {
                        Text(next.startTime ?: "시간 미정", color = palette.textSecondary)
                        Text(next.title, style = MaterialTheme.typography.titleLarge, color = palette.textPrimary)
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                            verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                        ) {
                            TripSecondaryButton(
                                label = "일정 상세",
                                enabled = savingId == null,
                                onClick = { onSchedule(next.id) }
                            )
                            next.placeId?.let { placeId ->
                                TripSecondaryButton(
                                    label = "지도에서 보기",
                                    enabled = savingId == null,
                                    onClick = { onScheduleMap(next.date, placeId) }
                                )
                            }
                        }
                    } else {
                        Text("예정된 다음 일정이 없습니다.", color = palette.textSecondary)
                    }
                    Text("방문 완료 $visitedToday / ${todays.size}", style = MaterialTheme.typography.bodyMedium)
                }
            }
            TripSectionHeading(title = "오늘의 예약")
            if (todayReservations.isEmpty()) {
                Text("오늘 예정된 예약이 없습니다.", color = palette.textSecondary)
            } else {
                val context = androidx.compose.ui.platform.LocalContext.current
                todayReservations.forEach { booking ->
                    androidx.compose.runtime.key(booking.id) {
                        val documents by remember(booking.id, bookings) {
                            bookings.attachments(booking.id)
                        }.collectAsState(initial = emptyList())
                        var openError by remember { mutableStateOf<String?>(null) }
                        TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(TripSpacing.sm),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                Text(booking.title, style = MaterialTheme.typography.titleMedium)
                                Text(booking.startAtLocal?.substringAfter("T")?.take(5) ?: "시간 미정",
                                    color = palette.textSecondary)
                                TripSecondaryButton(
                                    label = "예약 상세·편집",
                                    onClick = { onBooking(booking.id) },
                                    enabled = savingId == null
                                )
                                documents.forEach { document ->
                                    TripSecondaryButton(
                                        label = "파일 열기 · " + document.displayName,
                                        onClick = { openError = openBookingFile(context, document) },
                                        enabled = savingId == null
                                    )
                                }
                                openError?.let { Text(it, color = palette.error) }
                            }
                        }
                    }
                }
            }
            TripSectionHeading(title = "오늘의 일정")
            error?.let { TripErrorState(title = "방문 기록 오류", description = it) }
            if (todays.isEmpty()) {
                TripEmptyState("오늘 등록된 일정이 없습니다.", "저장한 여행 일정은 작업 공간에서 확인할 수 있습니다.")
            }
            if (todays.any { it.id !in visitedIds }) {
                TripTextField(
                    value = visitNote,
                    onValueChange = { if (it.length <= 2000) visitNote = it },
                    label = "방문 메모 (선택)",
                    supportingText = "다음 방문 완료 기록에 함께 저장됩니다. 최대 2,000자",
                    singleLine = false
                )
            }
            todays.forEach { item ->
                val visit = visitsByItem[item.id]
                TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier.padding(TripSpacing.md),
                        verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                    ) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, color = palette.textPrimary)
                        Text(item.startTime ?: "시간 미정", color = palette.textSecondary)
                        if (visit != null && zone != null) {
                            TripStatusTag("방문 완료", tone = TripStatusTone.Success)
                            val visitTime = Instant.ofEpochMilli(visit.visitAtUtcMillis).atZone(zone)
                            Text(
                                "${visitTime.toLocalDate()} · ${visitTime.format(visitClockFormat)}",
                                color = palette.textSecondary
                            )
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(TripSpacing.xs),
                                verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                            ) {
                                TripSecondaryButton(
                                    label = "방문 시각 수정",
                                    enabled = savingId == null,
                                    onClick = { editingVisitId = visit.id }
                                )
                                TripSecondaryButton(
                                    label = "방문 완료 취소",
                                    enabled = savingId == null,
                                    onClick = { removingVisitId = visit.id }
                                )
                            }
                        } else {
                            TripPrimaryButton(
                                label = if (savingId == item.id) "저장 중" else "방문 완료",
                                modifier = Modifier.fillMaxWidth(),
                                enabled = savingId == null,
                                onClick = {
                                    val note = visitNote
                                    saveVisit(item.id, "방문 기록을 저장하지 못했습니다.") {
                                        if (journal.checkIn(tripId, item.id, note)) {
                                            if (visitNote == note) visitNote = ""
                                            null
                                        } else "이미 방문한 일정이거나 일정을 찾을 수 없습니다."
                                    }
                                }
                            )
                        }
                    }
                }
            }
            Text(
                "방문 기록은 버튼을 눌렀을 때만 저장합니다. 위치를 자동 수집하지 않습니다.",
                style = MaterialTheme.typography.bodySmall,
                color = palette.textSecondary
            )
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
                Text("여행 시간대 · ${zone.id}", color = palette.textSecondary)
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
