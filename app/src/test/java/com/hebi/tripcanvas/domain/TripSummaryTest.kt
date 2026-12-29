package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import com.hebi.tripcanvas.data.local.TripEntity
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripSummaryTest {
    private val trip = TripEntity(
        id = "trip", title = "여행", startDate = "2027-05-14", endDate = "2027-05-17",
        country = "", city = "", timeZoneId = "Asia/Seoul", currencyCode = "KRW",
        purpose = "", note = "", createdAtMillis = 0L, updatedAtMillis = 0L
    )
    private val now = Instant.parse("2027-05-15T04:00:00Z")
    private val item = ItineraryItemEntity(
        id = "next", tripId = trip.id, date = "2027-05-15", title = "시장",
        startTime = "14:00", endTime = null, placeId = null, note = "비공개",
        important = false, confirmed = true, sortOrder = 0, createdAtMillis = 0L, updatedAtMillis = 0L
    )
    private val settlement = SettlementSummary(
        baseCurrencyCode = "KRW",
        balances = listOf(SettlementBalance("a", "이름1", 100, 50), SettlementBalance("b", "이름2", 0, 50)),
        transfers = listOf(SettlementTransfer("b", "a", 50)),
        unconverted = 0, unallocated = 0, includedExpenses = 1, fingerprint = "current"
    )

    @Test fun prioritizeOnlyVisibleTripsAndKeepOverlappingTripsDistinct() {
        val other = trip.copy(id = "other")
        val future = trip.copy(id = "future", startDate = "2027-05-16")
        val later = trip.copy(id = "later", startDate = "2027-05-17")
        val tied = future.copy(id = "tied")
        val past = trip.copy(id = "past", endDate = "2027-05-14")
        val results = prioritizeTrips(listOf(past, trip, later, other, future), now)
        assertEquals(listOf(trip, other, future, later, past), results.map { it.trip })
        assertEquals(listOf(trip, other), results.filter { it.featured }.map { it.trip })
        val filtered = prioritizeTrips(listOf(later, future), now)
        assertEquals(listOf(future), filtered.filter { it.featured }.map { it.trip })
        val equallyNear = prioritizeTrips(listOf(future, later, tied), now)
        assertEquals(listOf(future, tied), equallyNear.filter { it.featured }.map { it.trip })
        assertFalse(prioritizeTrips(listOf(past), now).single().featured)
    }

    @Test fun homeLineKeepsOnlyCountsAndConvertedSpending() {
        val totals = ExpenseTotals("KRW", "12500".toBigDecimal(), mapOf("USD" to "12.50".toBigDecimal()), 2)
        val spent = displayMoney("12500", "KRW")
        assertEquals("일정 1 · 준비물 1/3 · 지출 $spent", featuredTripLine(1, 1, 3, totals))
        assertEquals("일정 0 · 준비물 없음 · 지출 $spent", featuredTripLine(0, 0, 0, totals))
    }

    @Test fun localMidnightReplacesTheActionOnEachSideOfADayTrip() {
        val day = trip.copy(startDate = "2027-05-15", endDate = "2027-05-15")
        val before = Instant.parse("2027-05-14T14:59:59Z")
        val first = before.plusSeconds(1)
        val last = Instant.parse("2027-05-15T14:59:59Z")
        assertEquals("출발 1일 전", day.summaryTiming(before))
        assertEquals("1일 차 · 토요일", day.summaryTiming(first))
        assertEquals("1일 차 · 토요일", day.summaryTiming(last))
        assertEquals("여행 완료 · 1일", day.summaryTiming(last.plusSeconds(1)))
        assertEquals("2일 차 · 토요일", trip.summaryTiming(first))
        assertEquals(TripPhase.Upcoming, day.copy(timeZoneId = "America/Los_Angeles").phase(first))
    }

    @Test fun planningAlwaysPrioritizesTheItineraryIndependentOfPacking() {
        assertEquals(TripSummaryAction.FirstSchedule, preparationFocus(0, 0, 0).action)
        assertEquals(TripSummaryAction.FirstSchedule, preparationFocus(0, 8, 12).action)
        for ((checked, count) in listOf(0 to 0, 8 to 12, 12 to 12)) {
            val focus = preparationFocus(5, checked, count)
            assertEquals(TripSummaryAction.CheckSchedule, focus.action)
            assertEquals("일정 편집", focus.action.label)
            assertTrue(focus.heading.contains("5개"))
        }
    }

    @Test fun homeEntryUsesOnlyTheSelectedTripsLocalDay() {
        val instant = Instant.parse("2027-05-13T15:00:00Z")
        val la = trip.copy(timeZoneId = "America/Los_Angeles")
        assertEquals(TripSummaryAction.Visit, homeAction(trip.phase(instant), 3, 1))
        assertEquals(TripSummaryAction.CheckSchedule, homeAction(la.phase(instant), 3, 1))
        assertEquals(TripSummaryAction.FirstSchedule, homeAction(TripPhase.Upcoming, 0, 0))
        assertEquals(TripSummaryAction.AddToday, homeAction(TripPhase.Active, 3, 0))
        assertEquals(TripSummaryAction.AddToday, homeAction(TripPhase.Active, 0, 0))
        assertEquals(TripSummaryAction.CheckSchedule, homeAction(TripPhase.Completed, 3, 1))
    }

    @Test fun anEmptyDayOffersEditingWithoutAnnouncingALiveTrip() {
        val tomorrow = item.copy(date = "2027-05-16")
        val empty = todayFocus(listOf(tomorrow), emptySet(), trip.timeZoneId, now)
        assertEquals("일정 추가", empty.action.label)
        assertFalse(empty.heading.contains("오늘"))
        assertEquals(null, empty.nextScheduleId)
    }

    @Test fun todaysFocusNeverBorrowsTomorrowOrShowsNotes() {
        val past = item.copy(id = "past", startTime = "12:00")
        val tomorrow = item.copy(id = "tomorrow", date = "2027-05-16")
        fun focus(vararg rows: ItineraryItemEntity, visited: Set<String> = emptySet()) =
            todayFocus(rows.toList(), visited, trip.timeZoneId, now)
        assertEquals(TripSummaryAction.AddToday, focus(tomorrow).action)
        assertEquals(TripSummaryAction.Today, focus(past, tomorrow).action)
        assertEquals(TripSummaryAction.Memories, focus(item, tomorrow, visited = setOf(item.id)).action)
        val next = focus(tomorrow, past, item)
        assertEquals(TripSummaryAction.Visit, next.action)
        assertEquals(item.title, next.heading)
        assertEquals("다음 일정 · 14:00", next.detail)
        assertFalse(next.toString().contains(item.note))
        assertEquals("다음 일정 · 시간 미정", focus(item.copy(startTime = null)).detail)
        assertEquals(
            listOf(TripSummaryAction.Visit, TripSummaryAction.Today),
            TripSummaryAction.entries.filter { it.opensLive }
        )
        assertEquals("오늘 일정 보기", next.action.label)
        assertEquals("방문 기록 확인", focus(past).action.label)
    }

    @Test fun focusKeepsTheCurrentVisitUntilItsEndInTripLocalTime() {
        val market = item.copy(id = "market", startTime = "09:30", endTime = "11:00")
        fun focus(utc: String, visited: Set<String> = emptySet()) = todayFocus(
            listOf(item, market), visited, trip.timeZoneId, Instant.parse(utc)
        )
        assertEquals("다음 일정 · 09:30", focus("2027-05-14T23:45:00Z").detail)
        for (utc in listOf("00:30:00", "00:31:00", "01:30:00", "01:59:59")) {
            val current = focus("2027-05-15T${utc}Z")
            assertEquals(market.id, current.nextScheduleId)
            assertEquals("진행 중 · 09:30–11:00", current.detail)
        }
        assertEquals(item.id, focus("2027-05-15T01:30:00Z", setOf(market.id)).nextScheduleId)
        assertEquals(item.id, focus("2027-05-15T02:00:00Z").nextScheduleId)
        assertEquals(TripSummaryAction.Today, focus("2027-05-15T02:00:00Z", setOf(item.id)).action)
    }

    @Test fun overflowInParticipantsTotalsStillOffersSettlementReview() {
        val review = completedTripFocus("previous") { throw ArithmeticException("long overflow") }
        assertEquals(TripSummaryAction.Settlement, review.action)
        assertEquals("정산 금액 확인 필요", review.heading)
        assertEquals(TripSummaryAction.Report, completedTripFocus(settlement.fingerprint) { settlement }.action)
    }

    @Test fun completedTripRequiresUnresolvedSharedCostsBeforeLeadingWithSettlement() {
        assertEquals(TripSummaryAction.Report, completedFocus(null, null).action)
        val solo = settlement.copy(balances = settlement.balances.take(1), transfers = emptyList(), unallocated = 1)
        assertEquals(TripSummaryAction.Report, completedFocus(solo, null).action)
        val soloForeign = solo.copy(unconverted = 1, firstMissingRateId = "usd")
        assertEquals("usd", completedFocus(soloForeign, null).expenseToReview)
        assertEquals(TripSummaryAction.Report, completedFocus(settlement.copy(transfers = emptyList()), null).action)
        assertEquals(TripSummaryAction.Report, completedFocus(settlement, settlement.fingerprint).action)
        assertEquals("검토 완료", completedFocus(settlement, settlement.fingerprint).detail)
        assertEquals(TripSummaryAction.Settlement, completedFocus(settlement, "outdated").action)
        assertEquals("정산 내역 검토", completedFocus(settlement, "outdated").action.label)
        val pending = settlement.copy(transfers = emptyList(), unconverted = 1, unallocated = 2)
        val focus = completedFocus(pending, null)
        assertEquals(TripSummaryAction.Settlement, focus.action)
        assertTrue(focus.detail.orEmpty().contains("환산 필요 1건"))
        assertTrue(focus.detail.orEmpty().contains("분담 미완료 2건"))
        assertFalse(focus.toString().contains("이름"))
    }
}
