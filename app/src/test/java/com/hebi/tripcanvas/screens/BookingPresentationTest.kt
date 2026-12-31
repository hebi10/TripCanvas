package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingEntity
import org.junit.Assert.assertEquals
import org.junit.Test

class BookingPresentationTest {
    @Test fun dayAndTypeFiltersUseTheSameLocalDateAsTheSummary() {
        val stay = BookingEntity(
            "stay", "trip", "LODGING", "숙소", "2027-05-15T00:00", "", "", 1L, 1L
        )
        val flight = stay.copy(id = "plane", type = "FLIGHT", startAtLocal = "2027-05-15T23:59:00")
        val previous = stay.copy(id = "old", startAtLocal = "2027-05-14T23:59")
        val flexible = stay.copy(id = "none", startAtLocal = null)
        val all = listOf(previous, stay, flight, flexible)
        assertEquals(listOf(stay, flight), bookingRows(all, "2027-05-15", "all"))
        assertEquals(listOf(stay), bookingRows(all, "2027-05-15", "LODGING"))
        assertEquals(emptyList<BookingEntity>(), bookingRows(all, "2027-05-16", "all"))
        assertEquals(all, bookingRows(all, null, "all"))
    }

    @Test fun bookingOnlyPromptRequiresBothListsAndNoSchedule() {
        assertEquals("예약 2건이 있어요. 일정은 아직 없어요.", bookingsOnlyTitle(0, 2))
        assertEquals(null, bookingsOnlyTitle(0, 0))
        assertEquals(null, bookingsOnlyTitle(1, 2))
        assertEquals(null, bookingsOnlyTitle(1, 0))
        assertEquals(null, bookingsOnlyTitle(null, 2))
        assertEquals(null, bookingsOnlyTitle(0, null))
    }

    @Test fun bookingScopeDistinguishesOneLocalDayFromEveryReservation() {
        val selected = bookingListScope("2027-05-15")
        assertEquals("5월 15일 예약", selected.title)
        assertEquals("2027.05.15 (토)", selected.period)
        assertEquals("2월 29일 예약", bookingListScope("2028-02-29").title)
        assertEquals("예약 자료", bookingListScope(null).title)
        assertEquals("여행 전체", bookingListScope(null).period)
        assertEquals("날짜 확인 필요", bookingListScope("invalid").period)
    }

    @Test fun formatsLocalDateWithoutTimezoneConversion() {
        assertEquals("2026.11.11 (수) 14:00", bookingDateLabel("2026-11-11T14:00"))
        assertEquals("2026.11.11 (수) 14:00", bookingDateLabel("2026-11-11T14:00:00"))
    }

    @Test fun distinguishesMissingAndInvalidDatesSafely() {
        assertEquals("일시 미설정", bookingDateLabel(null))
        assertEquals("일시 미설정", bookingDateLabel(""))
        assertEquals("일시 확인 필요", bookingDateLabel("invalid-private-value"))
    }

    @Test fun reportsFileCountWithoutExposingDocumentNames() {
        assertEquals("첨부 없음", bookingAttachmentLabel(0))
        assertEquals("첨부 1개", bookingAttachmentLabel(1))
        assertEquals("첨부 3개", bookingAttachmentLabel(3))
    }

    @Test fun widthsFollowActualChipMeasurementsAndFormBalancedRows() {
        val chips = listOf(84, 60, 60, 60, 75, 60)
        assertEquals(chips, bookingFilterColumnWidths(chips, 439, 8))
        assertEquals(listOf(104, 104, 104), bookingFilterColumnWidths(chips, 328, 8))
        val largeText = listOf(105, 80, 80, 80, 103, 80)
        assertEquals(listOf(140, 140), bookingFilterColumnWidths(largeText, 288, 8))
        assertEquals(listOf(160, 160), bookingFilterColumnWidths(largeText, 328, 8))
        assertEquals(6, bookingFilterColumnWidths(largeText, 760, 8).size)
    }

    @Test fun latestFilesControlOpeningAndAStaleSelectionNeverOpensAnotherFile() {
        val first = BookingAttachmentEntity("a", "booking", "content://test/a", "a.pdf", "application/pdf", 1)
        val second = first.copy(id = "b", uriString = "content://test/b", displayName = "b.pdf")
        assertEquals(BookingFileChoice.Missing, bookingFileChoice(emptyList()))
        assertEquals(BookingFileChoice.Open(first), bookingFileChoice(listOf(first)))
        assertEquals(BookingFileChoice.Choose, bookingFileChoice(listOf(first, second)))
        assertEquals(BookingFileChoice.Open(second), bookingFileChoice(listOf(second, first), second.id))
        assertEquals(BookingFileChoice.Missing, bookingFileChoice(listOf(first), second.id))
    }

    @Test fun privateReferencesAreRedactedEvenWhenRepeatedInTitlesOrFileNames() {
        assertEquals("숙소 •••", bookingListLabel("숙소 ABC123", "ABC123"))
        assertEquals("숙소_•••.pdf", bookingListLabel("숙소_abc123.pdf", "ABC123"))
        assertEquals("숙소 예약", bookingListLabel("숙소 예약", ""))
    }

    @Test fun bookingPickerKeepsLocalCalendarDateAndValidMinuteRange() {
        assertEquals("2028-02-29T00:00", bookingLocalMinute("2028-02-29", 0, 0))
        assertEquals("2026-12-31T23:59", bookingLocalMinute("2026-12-31", 23, 59))
        assertEquals(true, runCatching { bookingLocalMinute("2026-02-29", 0, 0) }.isFailure)
        assertEquals(true, runCatching { bookingLocalMinute("2026-11-22", 24, 0) }.isFailure)
    }
}
