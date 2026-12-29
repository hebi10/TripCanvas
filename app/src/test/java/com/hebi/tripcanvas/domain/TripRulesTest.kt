package com.hebi.tripcanvas.domain

import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TripRulesTest {
    private val valid = TripInput(
        title = " 서울 여행 ",
        startDate = "2026-11-10",
        endDate = "2026-11-15",
        timeZoneId = "Asia/Seoul",
        currencyCode = "krw"
    )

    @Test fun newTripsRequireAnExplicitStartAndEnd() {
        val input = defaultTripInput().copy(title = "도쿄")
        assertEquals("", input.startDate)
        assertEquals("", input.endDate)
        val errors = validateTrip(input).errors
        assertTrue(TripField.StartDate in errors)
        assertTrue(TripField.EndDate in errors)
        assertTrue(TripField.EndDate in validateTrip(input.copy(startDate = "2027-05-14")).errors)
    }

    @Test fun dayTripShortcutUsesTheDestinationAtTheMomentOfSelection() {
        val instant = Instant.parse("2026-12-31T15:00:00Z")
        val tokyo = valid.copy(timeZoneId = "Asia/Tokyo")
        assertEquals("2026-12-31", tokyo.localDay(instant.minusSeconds(1)))
        assertEquals("2027-01-01", tokyo.localDay(instant))
        assertEquals("2026-12-31", valid.copy(timeZoneId = "America/Los_Angeles").localDay(instant))
        assertNull(valid.copy(timeZoneId = "Invalid/Zone").localDay(instant))
        assertEquals("2026-11-10", tokyo.startDate)
        assertEquals("2026-11-15", tokyo.endDate)
    }

    @Test fun trimsTitleAndNormalizesCurrency() {
        val result = validateTrip(valid)
        assertTrue(result.isValid)
        assertEquals("서울 여행", result.normalized?.title)
        assertEquals("KRW", result.normalized?.currencyCode)
    }

    @Test fun blocksTitleAndDateErrors() {
        val result = validateTrip(valid.copy(title = " ", endDate = "2026-11-01"))
        assertFalse(result.isValid)
        assertTrue(result.errors.containsKey(TripField.Title))
        assertTrue(result.errors.containsKey(TripField.EndDate))
    }

    @Test fun rejectsInvalidIanaZoneAndIsoCurrency() {
        val result = validateTrip(valid.copy(timeZoneId = "Moon/Sea", currencyCode = "AAAA"))
        assertTrue(result.errors.containsKey(TripField.TimeZone))
        assertTrue(result.errors.containsKey(TripField.Currency))
    }

    @Test fun rejectsCurrencyWithNoMinorUnitsInTravelForm() {
        assertTrue(validateTrip(valid.copy(currencyCode = "XXX")).errors.containsKey(TripField.Currency))
        assertTrue(validateStoredTrip(valid.copy(currencyCode = "XXX")).isValid)
    }

    @Test fun validatesOptionalFieldsWithoutRequiringThem() {
        assertTrue(validateTrip(valid.copy(country = "", city = "", purpose = "", note = "")).isValid)
        assertTrue(validateTrip(valid.copy(note = "x".repeat(2001))).errors.containsKey(TripField.Note))
    }

    @Test fun datesAreClassifiedInLocalTripTimezone() {
        val instant = Instant.parse("2026-11-09T16:00:00Z")
        assertEquals(TripPhase.Active, tripPhase("2026-11-10", "2026-11-11", "Asia/Seoul", instant))
        assertEquals(TripPhase.Upcoming, tripPhase("2026-11-10", "2026-11-11", "America/Los_Angeles", instant))
        assertEquals(TripPhase.Completed, tripPhase("2026-11-01", "2026-11-02", "Asia/Seoul", instant))
    }
}
