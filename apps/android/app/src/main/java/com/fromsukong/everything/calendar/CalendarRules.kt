package com.fromsukong.everything.calendar

import com.fromsukong.everything.data.BangkokZone
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TimeLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)
private val MonthLabelFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMMM", Locale.US)

fun formatMonthHeading(date: LocalDate): String = date.format(MonthLabelFormatter)

fun formatEventTimeLabel(event: DeviceCalendarEvent, zone: ZoneId = BangkokZone): String =
    if (event.allDay) {
        "all"
    } else {
        Instant.ofEpochMilli(event.startEpochMs).atZone(zone).format(TimeLabelFormatter)
    }

fun eventOverlapsDay(
    event: DeviceCalendarEvent,
    day: LocalDate,
    zone: ZoneId = BangkokZone,
): Boolean {
    if (event.endEpochMs <= event.startEpochMs) return false
    return if (event.allDay) {
        val startDate = Instant.ofEpochMilli(event.startEpochMs).atZone(ZoneOffset.UTC).toLocalDate()
        val endDateInclusive = Instant.ofEpochMilli(event.endEpochMs - 1L).atZone(ZoneOffset.UTC).toLocalDate()
        !day.isBefore(startDate) && !day.isAfter(endDateInclusive)
    } else {
        val dayStartMs = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val dayEndMs = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        event.startEpochMs < dayEndMs && event.endEpochMs > dayStartMs
    }
}
