package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.BookingInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ArchivePresentationTest {
    @Test fun checklistWaitsForRemovalThenFocusesTheNextVisibleItem() {
        assertNull(checklistFocusIndex("b", 1, listOf("a", "b", "c")))
        assertEquals(1, checklistFocusIndex("b", 1, listOf("a", "c")))
        assertEquals(0, checklistFocusIndex("b", 1, listOf("a")))
        assertEquals(-1, checklistFocusIndex("b", 0, emptyList()))
    }

    @Test fun checklistWaitsForMoveThenFollowsTheSameItemsMenuInEitherDirection() {
        assertNull(checklistFocusIndex("b", 1, listOf("a", "b", "c"), moved = true))
        assertEquals(0, checklistFocusIndex("b", 1, listOf("b", "a", "c"), moved = true))
        assertEquals(2, checklistFocusIndex("b", 1, listOf("a", "c", "b"), moved = true))
        assertEquals(-1, checklistFocusIndex("b", 1, emptyList(), moved = true))
    }

    @Test fun bookingValidationUsesTheSameTrimmedLimitsAsSaving() {
        val atLimit = BookingInput(
            title = " " + "가".repeat(100),
            referenceNumber = "1".repeat(180) + " ",
            note = "나".repeat(2000)
        )
        assertEquals(BookingFieldErrors(false, false, false), bookingFieldErrors(atLimit))
        assertEquals(BookingFieldErrors(true, false, false), bookingFieldErrors(atLimit.copy(title = " ")))
        assertEquals(
            BookingFieldErrors(true, true, true),
            bookingFieldErrors(BookingInput(title = "가".repeat(101), referenceNumber = "1".repeat(181), note = "나".repeat(2001)))
        )
    }
}
