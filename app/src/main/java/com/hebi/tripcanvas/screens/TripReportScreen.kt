package com.hebi.tripcanvas.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DateRange
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import com.hebi.tripcanvas.data.ExpenseRepository
import com.hebi.tripcanvas.data.ItineraryRepository
import com.hebi.tripcanvas.data.TravelJournalRepository
import com.hebi.tripcanvas.data.TripRepository
import com.hebi.tripcanvas.designsystem.components.TripDivider
import com.hebi.tripcanvas.designsystem.components.TripEmptyState
import com.hebi.tripcanvas.designsystem.components.TripSectionHeading
import com.hebi.tripcanvas.designsystem.components.TripStatusTag
import com.hebi.tripcanvas.designsystem.components.TripStatusTone
import com.hebi.tripcanvas.designsystem.components.TripSurfacePanel
import com.hebi.tripcanvas.designsystem.theme.TripDesign
import com.hebi.tripcanvas.designsystem.tokens.TripSpacing
import com.hebi.tripcanvas.domain.ExpenseTotals
import com.hebi.tripcanvas.domain.calculateExpenseTotals
import com.hebi.tripcanvas.domain.displayMoney
import com.hebi.tripcanvas.ui.TripPageFrame
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import kotlinx.coroutines.flow.combine

private data class TripReportSummary(
    val title: String,
    val destination: String,
    val start: LocalDate,
    val end: LocalDate,
    val zone: ZoneId,
    val schedules: Int,
    val visits: Int,
    val moments: Int,
    val coverCandidates: List<String>,
    val totals: ExpenseTotals
)

@Composable
fun TripReportScreen(
    tripId: String,
    trips: TripRepository,
    itineraries: ItineraryRepository,
    expenses: ExpenseRepository,
    journal: TravelJournalRepository,
    onBack: () -> Unit
) {
    val report = remember(tripId, trips, itineraries, expenses, journal) {
        combine(
            trips.observeTrip(tripId),
            itineraries.observeTrip(tripId),
            expenses.observe(tripId),
            journal.visits(tripId),
            journal.moments(tripId)
        ) { trip, schedules, costs, visits, moments ->
            trip?.let {
                TripReportSummary(
                    title = it.title,
                    destination = listOf(it.country, it.city).filter(String::isNotBlank).distinct().joinToString(" · "),
                    start = LocalDate.parse(it.startDate),
                    end = LocalDate.parse(it.endDate),
                    zone = ZoneId.of(it.timeZoneId),
                    schedules = schedules.size,
                    visits = visits.size,
                    moments = moments.size,
                    coverCandidates = moments.mapNotNull { moment -> moment.photoUri },
                    totals = calculateExpenseTotals(costs, it.currencyCode)
                )
            }
        }
    }
    val palette = TripDesign.palette
    TripPageFrame(title = "여행 리포트", onBack = onBack, contentSpacing = TripSpacing.sm) {
        ArchiveContent(report, "여행 리포트") { data ->
            if (data == null) {
                TripEmptyState("여행을 찾을 수 없습니다.", "내 여행에서 다른 여행을 선택해 주세요.")
                return@ArchiveContent
            }
            val days = ChronoUnit.DAYS.between(data.start, data.end) + 1
            val today = tripClock(data.zone)?.toLocalDate() ?: LocalDate.now(data.zone)
            val status = when {
                today.isBefore(data.start) -> "여행 전 계획 및 현재 기록"
                today.isAfter(data.end) -> "여행 결과 요약"
                else -> "현재까지의 여행 기록"
            }
            TripStatusTag(status, TripStatusTone.Accent)
            Column(verticalArrangement = Arrangement.spacedBy(TripSpacing.xxs)) {
                Text(data.title, style = MaterialTheme.typography.headlineSmall, color = palette.textPrimary)
                Text(
                    listOf(data.destination, tripDateRange(data.start.toString(), data.end.toString()))
                        .filter(String::isNotBlank).joinToString("\n"),
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.textSecondary
                )
            }
            TripSectionHeading("여행 요약", modifier = Modifier.padding(top = TripSpacing.sm))
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(TripSpacing.md), verticalArrangement = Arrangement.spacedBy(TripSpacing.sm)) {
                    ArchivePair(
                        first = { ReportMetric(it, Icons.Outlined.DateRange, "여행 기간", "${days}일") },
                        second = { ReportMetric(it, Icons.Outlined.CheckCircle, "계획 일정", "${data.schedules}개") }
                    )
                    TripDivider()
                    ArchivePair(
                        first = { ReportMetric(it, Icons.Outlined.Place, "실제 방문", "${data.visits}건") },
                        second = { ReportMetric(it, Icons.Outlined.FavoriteBorder, "사진·메모 기록", "${data.moments}건") }
                    )
                }
            }
            TripSectionHeading("대표 기록 사진", modifier = Modifier.padding(top = TripSpacing.sm))
            if (data.coverCandidates.isEmpty()) {
                Text("등록된 기록 사진이 없습니다.", color = palette.textSecondary)
            } else {
                TravelPhotoThumbnail(data.coverCandidates)
            }
            TripSectionHeading("경비 요약", modifier = Modifier.padding(top = TripSpacing.sm))
            TripSurfacePanel(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(TripSpacing.md),
                    verticalArrangement = Arrangement.spacedBy(TripSpacing.xs)
                ) {
                    val totals = data.totals
                    Text(
                        "기록된 경비: " + displayMoney(totals.baseSpent.toPlainString(), totals.baseCurrency),
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.textPrimary
                    )
                    if (totals.unconvertedByCurrency.isNotEmpty()) {
                        TripDivider()
                        Text(
                            "미환산 외화 지출은 합계에서 제외했습니다.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = palette.warning
                        )
                        totals.unconvertedByCurrency.forEach { (currency, amount) ->
                            Text(
                                displayMoney(amount.toPlainString(), currency) + " 별도",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.textPrimary
                            )
                        }
                    }
                }
            }
            Text(
                "기기에 저장한 기록만 요약합니다. 비공개 메모, 예약 확인번호와 동행자 정보는 표시하지 않습니다.",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.textSecondary
            )
        }
    }
}

@Composable
private fun ReportMetric(modifier: Modifier, icon: ImageVector, label: String, value: String) {
    val palette = TripDesign.palette
    val valueStyle = MaterialTheme.typography.titleLarge.toSpanStyle().copy(color = palette.textPrimary)
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(TripSpacing.sm)
    ) {
        ArchiveSymbol(icon, palette.primaryAction)
        Text(
            buildAnnotatedString {
                append("$label: ")
                withStyle(valueStyle) { append(value) }
            },
            style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.titleLarge.lineHeight),
            color = palette.textSecondary
        )
    }
}
