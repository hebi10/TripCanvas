package com.hebi.tripcanvas.screens

import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TripDayNavigationTest {
    @Test fun onlyUpcomingTripsResumeTheLastEditedDate() {
        val first = LocalDate.parse("2027-05-14")
        val end = first.plusDays(2)
        val second = first.plusDays(1)
        assertEquals(second, initialScheduleDate(first, end, first.minusDays(5), second.toString()))
        assertEquals(first, initialScheduleDate(first, end, first.minusDays(2), "2027-05-01"))
        assertEquals(first, initialScheduleDate(first, end, first, end.toString()))
        assertEquals(second, initialScheduleDate(first, end, second, first.toString()))
        assertEquals(end, initialScheduleDate(first, end, end.plusDays(2), first.toString()))
    }

    @Test fun dateStripClipsToStartAndEndOfTrip() {
        val start = LocalDate.parse("2026-11-20")
        val end = LocalDate.parse("2026-11-22")
        assertEquals(
            listOf(start, start.plusDays(1), end),
            visibleScheduleDates(start, end, start)
        )
        assertEquals(
            listOf(start, start.plusDays(1), end),
            visibleScheduleDates(start, end, end)
        )
    }

    @Test fun fiveDayTripShowsAllDatesWithoutDatePicker() {
        val start = LocalDate.parse("2026-11-20")
        val end = start.plusDays(4)
        val expected = (0L..4L).map(start::plusDays)
        assertEquals(expected, visibleScheduleDates(start, end, start))
        assertEquals(expected, visibleScheduleDates(start, end, end))
        assertFalse(scheduleUsesDatePicker(start, end))
    }

    @Test fun dateStripKeepsFiveDaysAroundSelectionForLongTrip() {
        val start = LocalDate.parse("2026-11-01")
        val end = LocalDate.parse("2026-11-30")
        val selected = LocalDate.parse("2026-11-15")
        assertEquals(
            listOf(-2L, -1L, 0L, 1L, 2L).map(selected::plusDays),
            visibleScheduleDates(start, end, selected)
        )
    }

    @Test fun sixDayTripKeepsBoundaryDatesVisibleWhenTheTripCrossesYears() {
        val start = LocalDate.parse("2026-12-30")
        val end = start.plusDays(5)
        assertTrue(scheduleUsesDatePicker(start, end))
        assertEquals(listOf(start, start.plusDays(1), start.plusDays(2)), visibleScheduleDates(start, end, start))
        assertEquals(listOf(end.minusDays(2), end.minusDays(1), end), visibleScheduleDates(start, end, end))
    }

    @Test fun shortTripsUseOnlyDateChipsWhileLongTripsKeepDatePicker() {
        val start = LocalDate.parse("2026-11-20")
        assertFalse(scheduleUsesDatePicker(start, start))
        assertFalse(scheduleUsesDatePicker(start, start.plusDays(2)))
        assertFalse(scheduleUsesDatePicker(start, start.plusDays(4)))
        assertTrue(scheduleUsesDatePicker(start, start.plusDays(5)))
        assertTrue(scheduleUsesDatePicker(start, start.plusDays(30)))
        assertFalse(scheduleUsesDatePicker(start.plusDays(1), start))
    }

    @Test fun invalidDateRangeOrSelectionDoesNotEscapeTrip() {
        val start = LocalDate.parse("2026-11-20")
        val end = LocalDate.parse("2026-11-22")
        assertTrue(visibleScheduleDates(end, start, start).isEmpty())
        assertTrue(visibleScheduleDates(start, end, start.minusDays(1)).isEmpty())
        assertTrue(visibleScheduleDates(start, end, end.plusDays(1)).isEmpty())
    }
}
