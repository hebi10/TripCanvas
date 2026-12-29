package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.time.temporal.ChronoUnit
import java.util.Locale

internal data class HomeTrip(
    val trip: TripEntity,
    val phase: TripPhase,
    val featured: Boolean
)

internal fun featuredTripLine(schedules: Int, checked: Int, total: Int, totals: ExpenseTotals): String {
    val packing = if (total == 0) "없음" else "$checked/$total"
    val spent = displayMoney(totals.baseSpent.toPlainString(), totals.baseCurrency)
    return "일정 $schedules · 준비물 $packing · 지출 $spent"
}

// Only promote trips inside the current search and phase filter.
internal fun prioritizeTrips(trips: List<TripEntity>, now: Instant): List<HomeTrip> {
    val groups = trips.groupBy { it.phase(now) }
    val active = groups[TripPhase.Active].orEmpty()
    val upcoming = groups[TripPhase.Upcoming].orEmpty().sortedBy { it.daysUntil(now) }
    val nearest = upcoming.firstOrNull()?.daysUntil(now)
    return buildList {
        active.forEach { add(HomeTrip(it, TripPhase.Active, featured = true)) }
        upcoming.forEach {
            add(HomeTrip(it, TripPhase.Upcoming, featured = active.isEmpty() && it.daysUntil(now) == nearest))
        }
        groups[TripPhase.Completed].orEmpty().sortedByDescending { it.endDate }.forEach {
            add(HomeTrip(it, TripPhase.Completed, featured = false))
        }
    }
}

internal fun TripEntity.summaryTiming(now: Instant): String {
    val today = now.atZone(ZoneId.of(timeZoneId)).toLocalDate()
    val start = LocalDate.parse(startDate)
    return when (phase(now)) {
        TripPhase.Upcoming -> "출발 ${daysUntil(now)}일 전"
        TripPhase.Active -> {
            val day = ChronoUnit.DAYS.between(start, today) + 1
            val weekday = today.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.KOREAN)
            "${day}일 차 · $weekday"
        }
        TripPhase.Completed -> "여행 완료 · ${ChronoUnit.DAYS.between(start, LocalDate.parse(endDate)) + 1}일"
    }
}

internal enum class TripSummaryAction(val label: String) {
    FirstSchedule("첫 일정 추가"),
    CheckSchedule("일정 편집"),
    AddToday("일정 추가"),
    Visit("오늘 일정 보기"),
    Today("방문 기록 확인"),
    Memories("기록 보기"),
    Settlement("정산 내역 검토"),
    Report("여행 리포트 보기");

    val opensLive: Boolean get() = this == Visit || this == Today
}

internal data class TripSummaryFocus(
    val action: TripSummaryAction,
    val heading: String,
    val detail: String? = null,
    val nextScheduleId: String? = null,
    val expenseToReview: String? = null
)

internal fun preparationFocus(schedules: Int, checked: Int, items: Int): TripSummaryFocus {
    val packing = when {
        items == 0 -> null
        checked < items -> "준비물 ${items - checked}개 남음"
        else -> "준비물을 모두 챙겼어요"
    }
    return if (schedules == 0) {
        TripSummaryFocus(TripSummaryAction.FirstSchedule, "첫 일정을 정해 보세요", packing)
    } else {
        TripSummaryFocus(TripSummaryAction.CheckSchedule, "등록한 일정 ${schedules}개", packing)
    }
}

internal fun homeAction(phase: TripPhase, count: Int, todayCount: Int): TripSummaryAction = when {
    phase == TripPhase.Active && todayCount > 0 -> TripSummaryAction.Visit
    phase == TripPhase.Active -> TripSummaryAction.AddToday
    phase == TripPhase.Upcoming && count == 0 -> TripSummaryAction.FirstSchedule
    else -> TripSummaryAction.CheckSchedule
}

internal fun todayFocus(
    schedules: List<ItineraryItemEntity>,
    visitedIds: Set<String>,
    timeZoneId: String,
    now: Instant
): TripSummaryFocus {
    val local = now.atZone(ZoneId.of(timeZoneId))
    val date = local.toLocalDate().toString()
    val today = schedules.filter { it.date == date }
    val next = findNextItineraryItem(today, timeZoneId, now, visitedIds)
    return when {
        next != null -> TripSummaryFocus(
            TripSummaryAction.Visit,
            next.title,
            if (next.isInProgressAt(local)) "진행 중 · ${next.startTime}–${next.endTime}"
            else "다음 일정 · ${next.startTime ?: "시간 미정"}",
            nextScheduleId = next.id
        )
        today.isEmpty() -> TripSummaryFocus(TripSummaryAction.AddToday, "이 날짜에는 일정이 없습니다")
        today.all { it.id in visitedIds } -> TripSummaryFocus(TripSummaryAction.Memories, "오늘 일정을 모두 방문했어요")
        else -> TripSummaryFocus(TripSummaryAction.Today, "방문 기록이 없는 일정이 있어요")
    }
}

internal fun completedTripFocus(
    confirmationFingerprint: String?,
    calculate: () -> SettlementSummary
): TripSummaryFocus = try {
    completedFocus(calculate(), confirmationFingerprint)
} catch (_: ArithmeticException) {
    // An individual participant's total can overflow even when each allocation is valid.
    TripSummaryFocus(TripSummaryAction.Settlement, "정산 금액 확인 필요", "지출 금액과 환율을 확인해 주세요.")
}

internal fun completedFocus(
    settlement: SettlementSummary?,
    confirmationFingerprint: String?
): TripSummaryFocus {
    val report = TripSummaryFocus(TripSummaryAction.Report, "여행을 돌아보세요")
    if (settlement == null) return report
    if (settlement.balances.size < 2) {
        return if (settlement.unconverted == 0) report else TripSummaryFocus(
            TripSummaryAction.Settlement, "환율 확인 필요", "환산 필요 ${settlement.unconverted}건",
            expenseToReview = settlement.firstMissingRateId
        )
    }
    return when {
        settlement.unconverted > 0 || settlement.unallocated > 0 -> TripSummaryFocus(
            TripSummaryAction.Settlement,
            "정산 검토 필요",
            listOfNotNull(
                "환산 필요 ${settlement.unconverted}건".takeIf { settlement.unconverted > 0 },
                "결제자·분담 미완료 ${settlement.unallocated}건".takeIf { settlement.unallocated > 0 }
            ).joinToString(" · "),
            expenseToReview = settlement.firstMissingRateId ?: settlement.firstMissingSplitId
        )
        settlement.readyToConfirm && settlement.fingerprint == confirmationFingerprint ->
            report.copy(detail = "검토 완료")
        settlement.transfers.isNotEmpty() -> TripSummaryFocus(
            TripSummaryAction.Settlement,
            "정산 검토 필요",
            "정산 제안 ${settlement.transfers.size}건"
        )
        else -> report
    }
}
