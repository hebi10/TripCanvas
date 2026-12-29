package com.hebi.tripcanvas.screens

import com.hebi.tripcanvas.data.local.PlaceEntity
import java.time.DateTimeException
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

internal class SchedulePlaceLink(val name: String, val label: String, val open: () -> Unit)

internal fun PlaceEntity.scheduleLink(
    onMap: (String) -> Unit,
    onDetail: (String) -> Unit,
    mapLabel: String = "지도에서 보기"
): SchedulePlaceLink = if (hasMapCoordinates()) {
    SchedulePlaceLink(name, mapLabel) { onMap(id) }
} else {
    SchedulePlaceLink(name, "장소 상세") { onDetail(id) }
}

// ISO strings remain the source of truth for route arguments, form fields and Room.
private val fullDate = DateTimeFormatter.ofPattern("yyyy.MM.dd (E)", Locale.KOREAN)
private val shortDate = DateTimeFormatter.ofPattern("M/d E", Locale.KOREAN)
private val periodDate = DateTimeFormatter.ofPattern("yyyy.MM.dd", Locale.KOREAN)
private val periodEnd = DateTimeFormatter.ofPattern("MM.dd", Locale.KOREAN)
private val zoneName = DateTimeFormatter.ofPattern("zzzz", Locale.KOREAN)

internal fun tripDateLabel(iso: String) = LocalDate.parse(iso).format(fullDate)

internal fun tripDateChip(iso: String) = LocalDate.parse(iso).format(shortDate)

internal fun tripDateRange(start: String, end: String): String {
    if (start == end) return tripDateLabel(start)
    val first = LocalDate.parse(start)
    val last = LocalDate.parse(end)
    return first.format(periodDate) + "–" +
        last.format(if (first.year == last.year) periodEnd else periodDate)
}

internal fun tripZoneLabel(id: String, iso: String): String = try {
    tripZoneLabel(LocalDate.parse(iso).atTime(12, 0).atZone(ZoneId.of(id)))
} catch (_: DateTimeException) {
    "시간대 확인 필요"
}

internal fun tripZoneLabel(local: ZonedDateTime): String {
    if (local.zone.id == "Asia/Seoul") return "한국 시간 (KST)"
    val offset = if (local.offset.totalSeconds == 0) "UTC" else "UTC" + local.offset.id
    return if (local.zone.rules.isFixedOffset) offset else "${local.format(zoneName)} ($offset)"
}
