package com.fromsukong.everything.domain

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val AgendaTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

sealed interface AgendaRow {
    val timeLabel: String
    val sortStartMs: Long
    val isAllDay: Boolean

    data class EventRow(
        val event: DeviceCalendarEvent,
        override val timeLabel: String,
        override val sortStartMs: Long,
    ) : AgendaRow {
        override val isAllDay: Boolean = event.allDay
    }

    data class BlockRow(
        val block: PlanBlockDto,
        override val timeLabel: String,
        override val sortStartMs: Long,
        val endMs: Long,
        val projectLabel: String?,
    ) : AgendaRow {
        override val isAllDay: Boolean = false
    }

    data class StripRow(
        val strip: ProjectTimeStrip,
        override val timeLabel: String,
        override val sortStartMs: Long,
    ) : AgendaRow {
        override val isAllDay: Boolean = false
    }
}

fun buildAgendaRowsFromSchedule(
    schedule: DaySchedule,
    zone: ZoneId = BangkokZone,
): List<AgendaRow> {
    val rows = mutableListOf<AgendaRow>()
    for (ev in schedule.allDayEvents) {
        rows.add(AgendaRow.EventRow(ev, "all", ev.startEpochMs))
    }
    for (item in schedule.timedItems) {
        val label = Instant.ofEpochMilli(item.startEpochMs).atZone(zone).format(AgendaTimeFormatter)
        when (item) {
            is DayTimelineItem.EventItem -> rows.add(AgendaRow.EventRow(item.event, label, item.startEpochMs))
            is DayTimelineItem.BlockItem -> rows.add(AgendaRow.BlockRow(item.block, label, item.startEpochMs, item.endMs, item.projectLabel))
        }
    }
    for (strip in schedule.projectStrips) {
        val label = Instant.ofEpochMilli(strip.startEpochMs).atZone(zone).format(AgendaTimeFormatter)
        rows.add(AgendaRow.StripRow(strip, label, strip.startEpochMs))
    }
    return rows.sortedWith(
        compareBy<AgendaRow> { !it.isAllDay }
            .thenBy { it.sortStartMs }
            .thenBy {
                when (it) {
                    is AgendaRow.EventRow -> it.event.title.lowercase(Locale.US)
                    is AgendaRow.BlockRow -> it.block.title.lowercase(Locale.US)
                    is AgendaRow.StripRow -> it.strip.rowLabel().lowercase(Locale.US)
                }
            },
    )
}

fun remainingTodayRows(
    schedule: DaySchedule,
    now: Instant,
    zone: ZoneId = BangkokZone,
): List<AgendaRow> {
    val nowMs = now.toEpochMilli()
    return buildAgendaRowsFromSchedule(schedule, zone).filter { row ->
        when (row) {
            is AgendaRow.EventRow -> row.isAllDay || row.event.endEpochMs > nowMs
            is AgendaRow.BlockRow -> row.endMs > nowMs
            is AgendaRow.StripRow -> row.strip.endEpochMs > nowMs
        }
    }
}
