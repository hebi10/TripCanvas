package com.hebi.tripcanvas.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Create
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.hebi.tripcanvas.data.BookingRepository
import com.hebi.tripcanvas.data.BookingType
import com.hebi.tripcanvas.data.ChecklistRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.data.local.TripEntity
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripErrorState
import com.hebi.tripcanvas.designsystem.components.TripLoadingState
import com.hebi.tripcanvas.designsystem.components.TripProgressIndicator
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.icons.TripIcons
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.TripPhase
import com.hebi.tripcanvas.domain.checklistCompletionFraction
import com.hebi.tripcanvas.domain.checklistCompletionPercent
import com.hebi.tripcanvas.domain.phase
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private data class ArchiveSummary(
    val trip: TripEntity,
    val days: Long,
    val checked: Int,
    val total: Int,
    val bookings: String,
    val visits: Int,
    val moments: Int
)

@Composable
fun TripArchiveScreen(
    tripId: String,
    trips: TripRepository,
    checklist: ChecklistRepository,
    bookings: BookingRepository,
    journal: TravelJournalRepository,
    onBack: () -> Unit,
    onChecklist: () -> Unit,
    onBookings: () -> Unit,
    onMemories: () -> Unit,
    onReport: () -> Unit,
    onWallpaper: () -> Unit
) {
    val summary = remember(tripId, trips, checklist, bookings, journal) {
        combine(
            trips.observeTrip(tripId),
            checklist.observe(tripId),
            bookings.observe(tripId),
            journal.visits(tripId),
            journal.moments(tripId)
        ) { trip, items, reservations, visits, moments ->
            trip?.let {
                val types = reservations.map { booking -> BookingType.valueOf(booking.type).label }.distinct()
                ArchiveSummary(
                    trip = it,
                    days = ChronoUnit.DAYS.between(LocalDate.parse(it.startDate), LocalDate.parse(it.endDate)) + 1,
                    checked = items.count { item -> item.checked },
                    total = items.size,
                    bookings = when {
                        types.isEmpty() -> "등록된 예약 없음"
                        types.size <= 2 -> "전체 ${reservations.size}건 · " + types.joinToString("·")
                        else -> "전체 ${reservations.size}건 · ${types.size}개 유형"
                    },
                    visits = visits.size,
                    moments = moments.size
                )
            }
        }.distinctUntilChanged()
    }
    val p = TripDesign.palette
    TripPageFrame(title = "보관함", onBack = onBack, contentSpacing = TripSpacing.sm) {
        ArchiveContent(summary, "보관함") { info ->
            if (info == null) {
                TripEmptyState("여행을 찾을 수 없습니다.", "내 여행에서 다른 여행을 선택해 주세요.")
                return@ArchiveContent
            }
            val now = tripClock(ZoneId.of(info.trip.timeZoneId))
            if (now == null) {
                TripLoadingState("보관함 불러오는 중")
                return@ArchiveContent
            }
            Text(info.trip.title, style = MaterialTheme.typography.headlineSmall, color = p.textPrimary)
            if (info.trip.phase(now.toInstant()) == TripPhase.Completed) {
                ArchiveJournal(info, onMemories, onReport)
                ArchivePreparation(info, onChecklist, onBookings)
            } else {
                ArchivePreparation(info, onChecklist, onBookings)
                ArchiveJournal(info, onMemories, onReport)
            }
            TripSectionHeading("여행 도구", modifier = Modifier.padding(top = TripSpacing.sm))
            ArchiveLink("배경화면 만들기", "하루 일정이나 여행지 문장을 이미지로 저장해요.",
                Icons.Outlined.Create, p.primaryAction, "배경화면 만들기", onWallpaper,
                modifier = Modifier.fillMaxWidth(), featured = true)
        }
    }
}

@Composable
private fun ArchivePreparation(info: ArchiveSummary, onChecklist: () -> Unit, onBookings: () -> Unit) {
    val p = TripDesign.palette
    TripSectionHeading("여행 준비", modifier = Modifier.padding(top = TripSpacing.sm))
    ArchivePair(
        first = { modifier ->
            val percent = checklistCompletionPercent(info.checked, info.total)
            ArchiveLink(
                title = "전체 준비물",
                detail = if (percent == null) "준비물 추가하기" else "${info.checked}/${info.total}개 완료 · $percent%",
                icon = Icons.Outlined.CheckCircle,
                tint = p.primaryAction,
                action = "준비물 열기",
                onClick = onChecklist,
                modifier = modifier,
                progress = if (info.total == 0) null else checklistCompletionFraction(info.checked, info.total)
            )
        },
        second = { modifier ->
            ArchiveLink("예약 자료", info.bookings, Icons.Outlined.Email, p.primaryAction,
                "예약 열기", onBookings, modifier)
        }
    )
}

@Composable
private fun ArchiveJournal(info: ArchiveSummary, onMemories: () -> Unit, onReport: () -> Unit) {
    val p = TripDesign.palette
    TripSectionHeading("방문과 추억", modifier = Modifier.padding(top = TripSpacing.sm))
    ArchivePair(
        first = { modifier ->
            ArchiveLink("여행 기록", "방문 ${info.visits}건 · 사진·메모 ${info.moments}건",
                Icons.Outlined.FavoriteBorder, p.primaryAction, "여행 기록 열기", onMemories, modifier)
        },
        second = { modifier ->
            ArchiveLink("여행 리포트", "${info.days}일간의 일정과 경비", Icons.Outlined.DateRange,
                p.primaryAction, "리포트 열기", onReport, modifier)
        }
    )
}

@Composable
private fun ArchiveLink(
    title: String,
    detail: String,
    icon: ImageVector,
    tint: Color,
    action: String,
    onClick: () -> Unit,
    modifier: Modifier,
    featured: Boolean = false,
    progress: Float? = null
) {
    val p = TripDesign.palette
    Surface(
        onClick = onClick,
        modifier = modifier.semantics {
            contentDescription = action
            stateDescription = detail
        },
        color = if (featured) p.primaryTint else p.surfaceSubtle,
        shape = MaterialTheme.shapes.medium
    ) {
        Row(
            modifier = Modifier.padding(TripSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)
        ) {
            ArchiveSymbol(icon, tint)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                Text(title, style = MaterialTheme.typography.titleSmall,
                    color = if (featured) p.primaryAction else p.textPrimary)
                Text(detail, style = MaterialTheme.typography.bodyMedium, color = p.textSecondary)
                if (progress != null) {
                    TripProgressIndicator(progress, detail, modifier = Modifier.padding(top = TripSpacing.xxs).clearAndSetSemantics { })
                }
            }
            Icon(TripIcons.ChevronRight, contentDescription = null, tint = p.textSecondary)
        }
    }
}

@Composable
internal fun ArchiveSymbol(icon: ImageVector, tint: Color) {
    Box(
        modifier = Modifier.size(TripSpacing.xxl)
            .background(tint.copy(alpha = 0.10f), MaterialTheme.shapes.small),
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = null, tint = tint)
    }
}

@Composable
internal fun ArchivePair(
    first: @Composable (Modifier) -> Unit,
    second: @Composable (Modifier) -> Unit
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 568.dp && LocalDensity.current.fontScale < 1.3f) {
            Row(horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                first(Modifier.weight(1f))
                second(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                first(Modifier.fillMaxWidth())
                second(Modifier.fillMaxWidth())
            }
        }
    }
}

// Wait for the first snapshot from every query before announcing counts.
@Composable
internal fun <T> ArchiveContent(source: Flow<T>, label: String, content: @Composable (T) -> Unit) {
    var retry by remember(source) { mutableIntStateOf(0) }
    key(source, retry) {
        val state by remember {
            source.map { Result.success(it) }.catch { emit(Result.failure(it)) }
        }.collectAsState(initial = null)
        val result = state
        when {
            result == null -> TripLoadingState("$label 불러오는 중")
            result.isFailure -> TripErrorState("$label 불러오기 실패", "잠시 후 다시 시도해 주세요.", onRetry = { retry++ })
            else -> content(result.getOrThrow())
        }
    }
}
