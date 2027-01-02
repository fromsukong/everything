package com.fromsukong.everything.domain

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.dedupeCalendarEvents
import com.fromsukong.everything.calendar.eventOverlapsDay
import com.fromsukong.everything.calendar.resolveCalendarSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val StripTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

data class ProjectTimeStrip(
    val projectId: String,
    val projectName: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
) {
    fun gridLabel(zone: ZoneId = BangkokZone): String {
        val start = Instant.ofEpochMilli(startEpochMs).atZone(zone).format(StripTimeFormatter)
        val end = Instant.ofEpochMilli(endEpochMs).atZone(zone).format(StripTimeFormatter)
        return "$projectName \u00B7 $start\u2013$end"
    }

    fun rowLabel(): String = "$projectName time"
}

sealed interface DayTimelineItem {
    val id: String
    val startEpochMs: Long
    val endEpochMs: Long

    data class EventItem(
        val event: DeviceCalendarEvent,
    ) : DayTimelineItem {
        override val id: String = "ev:${event.id}:${event.startEpochMs}"
        override val startEpochMs: Long = event.startEpochMs
        override val endEpochMs: Long = event.endEpochMs
    }

    data class BlockItem(
        val block: PlanBlockDto,
        val startMs: Long,
        val endMs: Long,
        val projectLabel: String?,
    ) : DayTimelineItem {
        override val id: String = "blk:${block.id}:${block.date}:${block.startIso}"
        override val startEpochMs: Long = startMs
        override val endEpochMs: Long = endMs
    }
}

data class DaySchedule(
    val date: LocalDate,
    val allDayEvents: List<DeviceCalendarEvent>,
    val timedItems: List<DayTimelineItem>,
    val projectStrips: List<ProjectTimeStrip>,
)

data class RawProjectInterval(
    val projectId: String,
    val projectName: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
)

fun resolveBlockSpace(
    block: PlanBlockDto,
    activeProjectIds: Set<String>,
): SpaceSelection {
    val pid = block.paraItemId?.trim()?.takeIf { it.isNotEmpty() } ?: return SpaceSelection.Personal
    return if (pid in activeProjectIds) SpaceSelection.Project(pid) else SpaceSelection.Personal
}

fun blockBoundsEpochMs(block: PlanBlockDto): Pair<Long, Long>? {
    val start = parseBkkDateTime(block.startIso)?.toInstant()?.toEpochMilli() ?: return null
    val end = parseBkkDateTime(block.endIso)?.toInstant()?.toEpochMilli() ?: return null
    if (end <= start) return null
    return start to end
}

/**
 * Merges overlapping or touching timed intervals per active project, clamped to `[dayStartMs, dayEndMs)`.
 * Source event/block titles are never carried into the returned strips.
 */
fun mergeProjectStripsForDay(
    rawIntervals: List<RawProjectInterval>,
    day: LocalDate,
    zone: ZoneId = BangkokZone,
): List<ProjectTimeStrip> {
    if (rawIntervals.isEmpty()) return emptyList()
    val dayStartMs = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val clampedByProject = LinkedHashMap<String, MutableList<RawProjectInterval>>()
    for (interval in rawIntervals) {
        val start = maxOf(interval.startEpochMs, dayStartMs)
        val end = minOf(interval.endEpochMs, dayEndMs)
        if (end <= start) continue
        clampedByProject.getOrPut(interval.projectId) { mutableListOf() }
            .add(interval.copy(startEpochMs = start, endEpochMs = end))
    }

    val merged = mutableListOf<ProjectTimeStrip>()
    for ((projectId, list) in clampedByProject) {
        val sorted = list.sortedWith(compareBy<RawProjectInterval> { it.startEpochMs }.thenBy { it.endEpochMs })
        var curStart = sorted[0].startEpochMs
        var curEnd = sorted[0].endEpochMs
        val name = sorted[0].projectName
        for (i in 1 until sorted.size) {
            val next = sorted[i]
            if (next.startEpochMs <= curEnd) {
                curEnd = maxOf(curEnd, next.endEpochMs)
            } else {
                merged.add(ProjectTimeStrip(projectId, name, curStart, curEnd))
                curStart = next.startEpochMs
                curEnd = next.endEpochMs
            }
        }
        merged.add(ProjectTimeStrip(projectId, name, curStart, curEnd))
    }
    return merged.sortedWith(
        compareBy<ProjectTimeStrip> { it.startEpochMs }
            .thenBy { it.projectName.lowercase(Locale.US) }
            .thenBy { it.endEpochMs },
    )
}

fun buildDaySchedule(
    date: LocalDate,
    events: List<DeviceCalendarEvent>,
    blocks: List<PlanBlockDto>,
    space: SpaceSelection,
    useKeyMode: Boolean,
    keyCalendarIds: Set<Long>,
    calendarSpaceMap: Map<Long, String>,
    paraItems: List<ParaItemDto>,
    calendarPermissionGranted: Boolean,
    zone: ZoneId = BangkokZone,
    calendars: List<DeviceCalendarInfo> = emptyList(),
): DaySchedule {
    val activeProjects = activeProjectsOf(paraItems)
    val activeProjectIds = activeProjects.mapTo(LinkedHashSet()) { it.id }
    val projectNames = activeProjects.associate { it.id to it.title }
    val paraNames = paraItems.associate { it.id to it.title }
    val dayStartMs = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val activeEvents = if (calendarPermissionGranted) {
        events.filter { !it.isDeclined && eventOverlapsDay(it, date, zone) }
    } else {
        emptyList()
    }

    val rawAllDayEvents = mutableListOf<DeviceCalendarEvent>()
    val rawTimedEvents = mutableListOf<DeviceCalendarEvent>()
    val projectEventsById = LinkedHashMap<String, MutableList<DeviceCalendarEvent>>()
    val rawProjectIntervals = mutableListOf<RawProjectInterval>()

    for (ev in activeEvents) {
        val evSpace = resolveCalendarSpace(ev.calendarId, calendarSpaceMap, activeProjectIds)
        when (space) {
            SpaceSelection.Personal -> {
                if (evSpace is SpaceSelection.Project) {
                    if (!ev.allDay && evSpace.projectId in projectNames) {
                        projectEventsById.getOrPut(evSpace.projectId) { mutableListOf() }.add(ev)
                    }
                } else if (!useKeyMode || ev.calendarId in keyCalendarIds) {
                    if (ev.allDay) rawAllDayEvents.add(ev) else rawTimedEvents.add(ev)
                }
            }
            is SpaceSelection.Project -> {
                if (evSpace == space) {
                    if (ev.allDay) rawAllDayEvents.add(ev) else rawTimedEvents.add(ev)
                }
            }
            SpaceSelection.All -> {
                if (!useKeyMode || ev.calendarId in keyCalendarIds) {
                    if (ev.allDay) rawAllDayEvents.add(ev) else rawTimedEvents.add(ev)
                }
            }
        }
    }

    val allDayEvents = dedupeCalendarEvents(rawAllDayEvents, calendars).toMutableList()
    val timedItems = dedupeCalendarEvents(rawTimedEvents, calendars)
        .mapTo(mutableListOf<DayTimelineItem>()) { DayTimelineItem.EventItem(it) }
    for ((projectId, projectEvents) in projectEventsById) {
        val name = projectNames[projectId] ?: continue
        dedupeCalendarEvents(projectEvents, calendars).forEach { ev ->
            rawProjectIntervals.add(RawProjectInterval(projectId, name, ev.startEpochMs, ev.endEpochMs))
        }
    }

    for (block in blocks) {
        val (bStart, bEnd) = blockBoundsEpochMs(block) ?: continue
        if (bStart >= dayEndMs || bEnd <= dayStartMs) continue
        val bSpace = resolveBlockSpace(block, activeProjectIds)
        when (space) {
            SpaceSelection.Personal -> {
                if (bSpace is SpaceSelection.Project) {
                    val name = projectNames[bSpace.projectId] ?: continue
                    rawProjectIntervals.add(RawProjectInterval(bSpace.projectId, name, bStart, bEnd))
                } else {
                    val label = block.paraItemId?.let { paraNames[it] }
                    timedItems.add(DayTimelineItem.BlockItem(block, bStart, bEnd, label))
                }
            }
            is SpaceSelection.Project -> {
                if (bSpace == space) {
                    timedItems.add(DayTimelineItem.BlockItem(block, bStart, bEnd, null))
                }
            }
            SpaceSelection.All -> {
                val label = block.paraItemId?.let { paraNames[it] }
                timedItems.add(DayTimelineItem.BlockItem(block, bStart, bEnd, label))
            }
        }
    }

    val strips = if (space == SpaceSelection.Personal) {
        mergeProjectStripsForDay(rawProjectIntervals, date, zone)
    } else {
        emptyList()
    }

    allDayEvents.sortBy { it.title.lowercase(Locale.US) }
    timedItems.sortWith(compareBy<DayTimelineItem> { it.startEpochMs }.thenBy { it.endEpochMs }.thenBy { it.id })
    return DaySchedule(date, allDayEvents, timedItems, strips)
}
