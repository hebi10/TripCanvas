package com.hebi.tripcanvas.screens

import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripDisplayTest {
    @Test fun sameDayAndCrossYearPeriodsKeepTheirCalendarMeaning() {
        assertEquals("2026.11.20 (금)", tripDateLabel("2026-11-20"))
        assertEquals("11/20 금", tripDateChip("2026-11-20"))
        assertEquals("2/29 화", tripDateChip("2028-02-29"))
        assertEquals("2026.11.20–11.22", tripDateRange("2026-11-20", "2026-11-22"))
        assertEquals("2026.12.31–2027.01.02", tripDateRange("2026-12-31", "2027-01-02"))
        assertEquals("2026.11.20 (금)", tripDateRange("2026-11-20", "2026-11-20"))
    }

    @Test fun zoneOffsetFollowsTripAndEvenTheHourOfTheClockChange() {
        assertEquals("한국 시간 (KST)", tripZoneLabel("Asia/Seoul", "2026-11-20"))
        assertTrue(tripZoneLabel("America/New_York", "2026-07-20").contains("UTC-04:00"))
        val before = ZonedDateTime.parse("2026-03-08T01:45:00-05:00[America/New_York]")
        assertTrue(tripZoneLabel(before).contains("UTC-05:00"))
        assertTrue(tripZoneLabel(before.plusMinutes(30)).contains("UTC-04:00"))
        assertTrue(tripZoneLabel("Asia/Kathmandu", "2026-11-20").contains("UTC+05:45"))
    }
}
