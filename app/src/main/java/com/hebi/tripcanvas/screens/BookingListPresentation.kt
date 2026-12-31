package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.BookingAttachmentEntity
import com.hebi.tripcanvas.data.local.BookingEntity
import java.time.LocalDate
import java.time.format.DateTimeParseException

internal data class BookingListScope(val title: String, val period: String)

internal fun bookingsOnlyTitle(itemCount: Int?, bookingCount: Int?): String? =
    if (itemCount == 0 && bookingCount != null && bookingCount > 0)
        "예약 ${bookingCount}건이 있어요. 일정은 아직 없어요."
    else null

internal fun bookingListScope(day: String?): BookingListScope {
    if (day == null) return BookingListScope("예약 자료", "여행 전체")
    val date = try {
        LocalDate.parse(day)
    } catch (_: DateTimeParseException) {
        return BookingListScope("예약 자료", "날짜 확인 필요")
    }
    return BookingListScope("${date.monthValue}월 ${date.dayOfMonth}일 예약", tripDateLabel(day))
}

internal fun bookingRows(bookings: List<BookingEntity>, day: String?, type: String): List<BookingEntity> {
    if (day == null && type == "all") return bookings
    return bookings.filter { booking ->
        (day == null || booking.startAtLocal?.substringBefore('T') == day) &&
            (type == "all" || booking.type == type)
    }
}

// Keep the natural widths when all six chips fit. Otherwise use equal-width columns.
internal fun bookingFilterColumnWidths(chips: List<Int>, width: Int, gap: Int): List<Int> {
    if (chips.sum() + gap * (chips.size - 1) <= width) return chips
    val columns = if (chips.max() * 3 + gap * 2 <= width) 3 else 2
    val usable = (width - gap * (columns - 1)).coerceAtLeast(0)
    return List(columns) { usable / columns + if (it < usable % columns) 1 else 0 }
}

internal fun bookingListLabel(text: String, reference: String): String =
    if (reference.isBlank()) text else text.replace(reference, "•••", ignoreCase = true)

internal sealed interface BookingFileChoice {
    data object Missing : BookingFileChoice
    data object Choose : BookingFileChoice
    data class Open(val document: BookingAttachmentEntity) : BookingFileChoice
}

internal fun bookingFileChoice(
    files: List<BookingAttachmentEntity>,
    selectedId: String? = null
): BookingFileChoice {
    if (selectedId == null && files.size > 1) return BookingFileChoice.Choose
    // Recheck the exact selection even if only one (different) file remains.
    val document = if (selectedId == null) files.singleOrNull() else files.find { it.id == selectedId }
    return if (document == null) BookingFileChoice.Missing else BookingFileChoice.Open(document)
}
