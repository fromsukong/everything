package com.fromsukong.everything.domain

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.formatDayGroupLabel
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.formatDurationMinutes
import java.time.Duration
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

data class AgendaDay(
    val date: LocalDate,
    val label: String,
    val rows: List<AgendaRow>,
)

data class ScheduleInterval(
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val colorArgb: Int? = null,
    val target: HeadlineTarget = HeadlineTarget.None,
)

fun buildAgendaDays(
    events: List<DeviceCalendarEvent>,
    blocks: List<PlanBlockDto>,
    today: LocalDate,
    days: Int = 28,
    space: SpaceSelection,
    useKeyMode: Boolean,
    keyCalendarIds: Set<Long>,
    calendarSpaceMap: Map<Long, String>,
    paraItems: List<ParaItemDto>,
    calendarPermissionGranted: Boolean,
    zone: ZoneId = BangkokZone,
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<AgendaDay> {
    val result = mutableListOf<AgendaDay>()
    for (offset in 0 until days.coerceAtLeast(1)) {
        val day = today.plusDays(offset.toLong())
        val dayBlocks = if (offset == 0) {
            blocks
        } else {
            blocks.filter { parseBlockRepeatRule(it.repeat) == null }
        }
        val schedule = buildDaySchedule(
            date = day,
            events = events,
            blocks = dayBlocks,
            space = space,
            useKeyMode = useKeyMode,
            keyCalendarIds = keyCalendarIds,
            calendarSpaceMap = calendarSpaceMap,
            paraItems = paraItems,
            calendarPermissionGranted = calendarPermissionGranted,
            zone = zone,
            calendars = calendars,
        )
        val rows = buildAgendaRowsFromSchedule(schedule, zone)
        if (rows.isNotEmpty()) {
            result.add(AgendaDay(date = day, label = formatDayGroupLabel(day, today), rows = rows))
        }
    }
    return result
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

fun computeTodayHeadlineFromIntervals(
    intervals: List<ScheduleInterval>,
    now: Instant,
    zone: ZoneId = BangkokZone,
): TodayHeadline {
    val today = now.atZone(zone).toLocalDate()
    val nowMs = now.toEpochMilli()
    val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val valid = intervals.filter { it.endEpochMs > it.startEpochMs }
    val active = valid
        .filter { it.startEpochMs <= nowMs && nowMs < it.endEpochMs }
        .minWithOrNull(compareBy<ScheduleInterval> { it.endEpochMs }.thenBy { it.startEpochMs }.thenBy { it.title })

    if (active != null) {
        val until = Instant.ofEpochMilli(active.endEpochMs).atZone(zone).format(AgendaTimeFormatter)
        return TodayHeadline(
            title = "In ${active.title} until $until",
            titlePrefix = "In ",
            titleLink = active.title,
            titleSuffix = " until $until",
            linkColorArgb = active.colorArgb,
            target = active.target,
        )
    }

    val next = valid
        .filter { it.startEpochMs > nowMs && it.startEpochMs < dayEndMs }
        .minWithOrNull(compareBy<ScheduleInterval> { it.startEpochMs }.thenBy { it.endEpochMs }.thenBy { it.title })

    if (next != null) {
        val until = Instant.ofEpochMilli(next.startEpochMs).atZone(zone).format(AgendaTimeFormatter)
        val remainingMinutes = Duration.between(now, Instant.ofEpochMilli(next.startEpochMs))
            .toMinutes()
            .coerceAtLeast(0L)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()
        val gapLabel = if (remainingMinutes == 0) "<1m" else formatDurationMinutes(remainingMinutes)
        return TodayHeadline(
            title = "Free until $until",
            subtitle = "$gapLabel \u00B7 then ${next.title}",
            subtitlePrefix = "$gapLabel \u00B7 then ",
            subtitleLink = next.title,
            linkColorArgb = next.colorArgb,
            target = next.target,
        )
    }

    return TodayHeadline(title = "Free for the rest of today")
}

/**
 * Resolves the headline color for a block: its linked project's or area's color,
 * or null if unlinked or linked to a non-project/area item.
 */
fun resolveBlockColorArgb(
    block: PlanBlockDto,
    paraItems: List<ParaItemDto>,
): Int? {
    val paraId = block.paraItemId?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val item = paraItems.firstOrNull { it.id == paraId } ?: return null
    val isProjectOrArea = item.type.equals("project", ignoreCase = true) ||
        item.type.equals("area", ignoreCase = true)
    return if (isProjectOrArea) spaceColorArgbFor(item.id) else null
}

/**
 * Resolves the headline color for an event: prefers its calendar's color when present,
 * otherwise falls back to the event's display color, or null if transparent.
 */
fun resolveEventColorArgb(
    event: DeviceCalendarEvent,
    calendars: List<DeviceCalendarInfo> = emptyList(),
): Int? {
    return calendars.firstOrNull { it.id == event.calendarId }?.color
        ?.takeIf(::hasVisibleColor)
        ?: event.color.takeIf(::hasVisibleColor)
}

fun todayIntervalsFromSchedule(
    schedule: DaySchedule,
    paraItems: List<ParaItemDto> = emptyList(),
    calendars: List<DeviceCalendarInfo> = emptyList(),
): List<ScheduleInterval> {
    val out = mutableListOf<ScheduleInterval>()
    for (item in schedule.timedItems) {
        when (item) {
            is DayTimelineItem.EventItem -> out.add(
                ScheduleInterval(
                    title = item.event.title,
                    startEpochMs = item.startEpochMs,
                    endEpochMs = item.endEpochMs,
                    colorArgb = resolveEventColorArgb(item.event, calendars),
                    target = HeadlineTarget.Event(item.event),
                ),
            )
            is DayTimelineItem.BlockItem -> out.add(
                ScheduleInterval(
                    title = item.block.title,
                    startEpochMs = item.startEpochMs,
                    endEpochMs = item.endEpochMs,
                    colorArgb = resolveBlockColorArgb(item.block, paraItems),
                    target = HeadlineTarget.Block(item.block),
                ),
            )
        }
    }
    for (strip in schedule.projectStrips) {
        out.add(
            ScheduleInterval(
                title = strip.rowLabel(),
                startEpochMs = strip.startEpochMs,
                endEpochMs = strip.endEpochMs,
                colorArgb = spaceColorArgbFor(strip.projectId),
                target = HeadlineTarget.None,
            ),
        )
    }
    return out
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
