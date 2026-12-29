package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WorkspaceSummaryRulesTest {
    private fun schedule(
        id: String,
        date: String,
        startTime: String?,
        sortOrder: Int = 0
    ) = ItineraryItemEntity(
        id = id, tripId = "qa-trip", date = date, title = id,
        startTime = startTime, endTime = null, placeId = null, note = "",
        important = false, confirmed = true, sortOrder = sortOrder,
        createdAtMillis = 0L, updatedAtMillis = 0L
    )

    @Test fun upcomingScheduleUsesTripTimezone() {
        val instant = Instant.parse("2026-11-09T16:00:00Z")
        val items = listOf(
            schedule("previous-day", "2026-11-09", "23:30"),
            schedule("today", "2026-11-10", "10:00")
        )
        assertEquals("today", findNextItineraryItem(items, "Asia/Seoul", instant)?.id)
        assertEquals("previous-day", findNextItineraryItem(items, "America/Los_Angeles", instant)?.id)
    }

    @Test fun pastTimeIsSkippedButTodayUntimedScheduleIsRetained() {
        val now = Instant.parse("2026-11-10T03:00:00Z")
        val items = listOf(
            schedule("past", "2026-11-10", "11:59"),
            schedule("tomorrow", "2026-11-11", "09:00"),
            schedule("untimed-today", "2026-11-10", null)
        )
        assertEquals("untimed-today", findNextItineraryItem(items, "Asia/Seoul", now)?.id)
        assertEquals(
            "tomorrow",
            findNextItineraryItem(items.filterNot { it.id == "untimed-today" }, "Asia/Seoul", now)?.id
        )
    }

    @Test fun sortsByDateTimeAndSavedOrder() {
        val now = Instant.parse("2026-11-09T15:00:00Z")
        val items = listOf(
            schedule("late", "2026-11-11", "09:00"),
            schedule("second", "2026-11-10", "09:00", 2),
            schedule("first", "2026-11-10", "09:00", 1)
        )
        assertEquals("first", findNextItineraryItem(items, "Asia/Seoul", now)?.id)
    }

    @Test fun inProgressComesBeforeFutureAndUntimedButNeverReopensAVisit() {
        val now = Instant.parse("2027-05-15T01:30:00Z")
        val current = schedule("market", "2027-05-15", "09:30").copy(endTime = "11:00")
        val next = schedule("beach", current.date, "14:00").copy(endTime = "16:00")
        val rows = listOf(
            schedule("free", current.date, null), next, current,
            current.copy(id = "yesterday", date = "2027-05-14"),
            current.copy(id = "finished", startTime = "08:00", endTime = "10:30")
        )
        assertEquals(current, findNextItineraryItem(rows, "Asia/Seoul", now))
        assertEquals(next, findNextItineraryItem(rows, "Asia/Seoul", now, setOf(current.id)))
        assertEquals(next, findNextItineraryItem(rows, "Asia/Seoul", now.plusSeconds(1800)))
        assertNull(findNextItineraryItem(listOf(current), "Asia/Seoul", now.plusSeconds(1800)))
    }

    @Test fun returnsNullWhenNoFutureSchedule() {
        assertNull(findNextItineraryItem(
            listOf(schedule("past", "2026-11-09", "12:00")),
            "Asia/Seoul",
            Instant.parse("2026-11-10T01:00:00Z")
        ))
        assertNull(findNextItineraryItem(emptyList(), "Asia/Seoul"))
    }

    @Test fun excludesVisitedAndKeepsTheCurrentMinuteAheadOfUntimedItems() {
        val now = Instant.parse("2026-11-10T03:00:59.500Z")
        val items = listOf(
            schedule("free", "2026-11-10", null),
            schedule("lunch", "2026-11-10", "12:00"),
            schedule("done", "2026-11-10", "12:30"),
            schedule("next day", "2026-11-11", "09:00")
        )
        assertEquals("lunch", findNextItineraryItem(items, "Asia/Seoul", now, setOf("done"))?.id)
        assertEquals("free", findNextItineraryItem(items, "Asia/Seoul", now.plusSeconds(1), setOf("done"))?.id)
        assertEquals("next day", findNextItineraryItem(items, "Asia/Seoul", now, setOf("free", "lunch", "done"))?.id)
    }
}
