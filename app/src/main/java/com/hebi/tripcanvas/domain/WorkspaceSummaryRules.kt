package com.hebi.tripcanvas.domain

import com.hebi.tripcanvas.data.local.ItineraryItemEntity
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime

// Schedule times are local to the trip. At the end minute the next stop takes over.
internal fun ItineraryItemEntity.isInProgressAt(now: ZonedDateTime): Boolean {
    val start = startTime ?: return false
    val end = endTime ?: return false
    if (date != now.toLocalDate().toString()) return false
    val time = now.toLocalTime()
    return !time.isBefore(LocalTime.parse(start)) && time.isBefore(LocalTime.parse(end))
}

fun findNextItineraryItem(
    items: List<ItineraryItemEntity>,
    timeZoneId: String,
    instant: Instant = Instant.now(),
    visitedIds: Set<String> = emptySet()
): ItineraryItemEntity? {
    val now = instant.atZone(ZoneId.of(timeZoneId))
    val today = now.toLocalDate()
    val minute = now.toLocalTime().withSecond(0).withNano(0)
    return items.asSequence()
        .filterNot { it.id in visitedIds }
        .filter { item ->
            val day = LocalDate.parse(item.date)
            when {
                day.isAfter(today) -> true
                day.isBefore(today) -> false
                item.startTime == null -> true
                else -> !LocalTime.parse(item.startTime).isBefore(minute) || item.isInProgressAt(now)
            }
        }
        .minWithOrNull(itineraryOrder)
}

internal val itineraryOrder = compareBy<ItineraryItemEntity> { it.date }
    .thenBy { it.startTime == null }
    .thenBy { it.startTime }
    .thenBy { it.sortOrder }
    .thenBy { it.id }
