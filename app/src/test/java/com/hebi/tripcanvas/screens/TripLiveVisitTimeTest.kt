package com.hebi.tripcanvas.screens

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TripLiveVisitTimeTest {
    @Test
    fun unchangedTimePreservesTheExactStoredInstant() {
        val instant = Instant.parse("2026-12-02T01:45:14.258Z")
        val original = instant.atZone(ZoneId.of("Asia/Seoul"))

        assertEquals(instant.toEpochMilli(), editedVisitTimestamp("2026-12-02", "10:45", original))
    }

    @Test
    fun editedTimeUsesTheTravelZoneAndRejectsInvalidValues() {
        val original = Instant.parse("2026-12-02T01:45:00Z").atZone(ZoneId.of("Asia/Seoul"))
        val expected = Instant.parse("2026-12-02T15:15:00Z").toEpochMilli()

        assertEquals(expected, editedVisitTimestamp("2026-12-03", "00:15", original))
        assertNull(editedVisitTimestamp("2026-12-02", "24:00", original))
        assertNull(editedVisitTimestamp("2026-02-30", "10:45", original))
    }

    @Test
    fun rejectsClockTimeThatDoesNotExistDuringDaylightSavingTransition() {
        val original = Instant.parse("2026-03-08T06:00:00Z").atZone(ZoneId.of("America/New_York"))

        assertNull(editedVisitTimestamp("2026-03-08", "02:30", original))
    }

    @Test fun memoryShowsTripLocalDateAndTimeWithoutChangingInstant() {
        val instant = Instant.parse("2026-12-02T02:23:00Z").toEpochMilli()
        assertEquals("2026.12.02 (수) 11:23", formatMomentTime(instant, ZoneId.of("Asia/Seoul")))
        assertEquals("2026.12.01 (화) 18:23", formatMomentTime(instant, ZoneId.of("America/Los_Angeles")))
    }
}
