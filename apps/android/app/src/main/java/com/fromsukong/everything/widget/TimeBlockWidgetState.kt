package com.fromsukong.everything.widget

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.dedupeCalendarEvents
import com.fromsukong.everything.calendar.eventOverlapsDay
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.blockBoundsEpochMs
import com.fromsukong.everything.domain.snapToHalfHourFloor
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

const val WIDGET_MAX_NEXT_ITEMS = 4

private val WidgetTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

data class TimeBlockWidgetItem(
    val id: String,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val colorArgb: Int? = null,
)

sealed interface WidgetHeadline {
    val text: String
    val colorArgb: Int?

    data class Active(
        val item: TimeBlockWidgetItem,
        val untilLabel: String,
    ) : WidgetHeadline {
        override val text: String = "${item.title} \u00B7 until $untilLabel"
        override val colorArgb: Int? = item.colorArgb
    }

    data class FreeUntil(
        val untilLabel: String,
    ) : WidgetHeadline {
        override val text: String = "Free until $untilLabel"
        override val colorArgb: Int? = null
    }

    data object NothingLeftToday : WidgetHeadline {
        override val text: String = "Nothing left today"
        override val colorArgb: Int? = null
    }

    data object EmptyDay : WidgetHeadline {
        override val text: String = "Nothing planned"
        override val colorArgb: Int? = null
    }
}

data class TimeBlockWidgetRow(
    val id: String,
    val timeLabel: String,
    val title: String,
    val colorArgb: Int? = null,
)

data class TimeBlockWidgetState(
    val headline: WidgetHeadline,
    val nextItems: List<TimeBlockWidgetRow>,
    val nextBoundaryEpochMs: Long?,
)

internal fun opaqueColorArgb(color: Int): Int =
    if ((color ushr 24) == 0) color or 0xFF000000.toInt() else color

fun formatWidgetTime(epochMs: Long, zone: ZoneId = BangkokZone): String =
    Instant.ofEpochMilli(epochMs).atZone(zone).format(WidgetTimeFormatter)

/**
 * Combines cached time blocks and phone calendar events for [day] (all-day and declined events
 * excluded). If [keyCalendarIds] is non-empty, only events from those calendars are kept.
 * Duplicate calendar copies are collapsed after key-calendar filtering.
 */
fun buildWidgetItems(
    blocks: List<PlanBlockDto>,
    events: List<DeviceCalendarEvent>,
    calendars: List<DeviceCalendarInfo>,
    keyCalendarIds: Set<Long>,
    day: LocalDate,
    zone: ZoneId = BangkokZone,
    colorForParaId: (String) -> Int = { 0xFF2554C7.toInt() },
): List<TimeBlockWidgetItem> {
    val dayStartMs = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val filteredEvents = events.filter { ev ->
        !ev.allDay &&
            !ev.isDeclined &&
            (keyCalendarIds.isEmpty() || ev.calendarId in keyCalendarIds) &&
            eventOverlapsDay(ev, day, zone)
    }
    val dedupedEvents = dedupeCalendarEvents(filteredEvents, calendars)

    val out = ArrayList<TimeBlockWidgetItem>(dedupedEvents.size + blocks.size)
    for (ev in dedupedEvents) {
        out.add(
            TimeBlockWidgetItem(
                id = "ev:${ev.id}:${ev.startEpochMs}",
                title = ev.title,
                startEpochMs = ev.startEpochMs,
                endEpochMs = ev.endEpochMs,
                colorArgb = opaqueColorArgb(ev.color),
            ),
        )
    }

    for (block in blocks) {
        val (bStart, bEnd) = blockBoundsEpochMs(block) ?: continue
        if (bStart >= dayEndMs || bEnd <= dayStartMs) continue
        val color = block.paraItemId?.trim()?.takeIf { it.isNotEmpty() }?.let(colorForParaId)
        out.add(
            TimeBlockWidgetItem(
                id = "blk:${block.id}:${block.date}:${block.startIso}",
                title = block.title,
                startEpochMs = bStart,
                endEpochMs = bEnd,
                colorArgb = color,
            ),
        )
    }
    return out
}

/**
 * Computes the widget's "now", "next", and next refresh boundary for [nowMs] in [zone].
 *
 * - Overlaps: the active item that started last is "now" (ties break by earlier end, title, id).
 * - Blocks crossing midnight remain active / included on every day they overlap.
 * - [TimeBlockWidgetState.nextBoundaryEpochMs] is the earliest future instant among the active
 *   item's end, the next upcoming item's start, and the start of the next day in [zone].
 */
fun computeTimeBlockWidgetState(
    items: List<TimeBlockWidgetItem>,
    nowMs: Long,
    zone: ZoneId = BangkokZone,
    maxNext: Int = WIDGET_MAX_NEXT_ITEMS,
): TimeBlockWidgetState {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val dayStartMs = today.atStartOfDay(zone).toInstant().toEpochMilli()
    val dayEndMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()

    val todayItems = items.filter { item ->
        item.endEpochMs > item.startEpochMs &&
            item.startEpochMs < dayEndMs &&
            item.endEpochMs > dayStartMs
    }
    if (todayItems.isEmpty()) {
        return TimeBlockWidgetState(
            headline = WidgetHeadline.EmptyDay,
            nextItems = emptyList(),
            nextBoundaryEpochMs = dayEndMs,
        )
    }

    val current = todayItems
        .filter { it.startEpochMs <= nowMs && it.endEpochMs > nowMs }
        .minWithOrNull(
            compareByDescending<TimeBlockWidgetItem> { it.startEpochMs }
                .thenBy { it.endEpochMs }
                .thenBy { it.title.lowercase(Locale.US) }
                .thenBy { it.id },
        )

    val upcoming = todayItems
        .filter { it.startEpochMs > nowMs }
        .sortedWith(
            compareBy<TimeBlockWidgetItem> { it.startEpochMs }
                .thenBy { it.endEpochMs }
                .thenBy { it.title.lowercase(Locale.US) }
                .thenBy { it.id },
        )

    val headline = when {
        current != null -> WidgetHeadline.Active(
            item = current,
            untilLabel = formatWidgetTime(current.endEpochMs, zone),
        )
        upcoming.isNotEmpty() -> WidgetHeadline.FreeUntil(
            untilLabel = formatWidgetTime(upcoming.first().startEpochMs, zone),
        )
        else -> WidgetHeadline.NothingLeftToday
    }

    val cappedMax = maxNext.coerceIn(0, WIDGET_MAX_NEXT_ITEMS)
    val nextRows = upcoming.take(cappedMax).map { item ->
        TimeBlockWidgetRow(
            id = item.id,
            timeLabel = formatWidgetTime(item.startEpochMs, zone),
            title = item.title,
            colorArgb = item.colorArgb,
        )
    }

    val candidates = buildList {
        add(dayEndMs)
        current?.endEpochMs?.takeIf { it > nowMs }?.let(::add)
        upcoming.firstOrNull()?.startEpochMs?.takeIf { it > nowMs }?.let(::add)
    }
    val nextBoundary = candidates.minOrNull()

    return TimeBlockWidgetState(
        headline = headline,
        nextItems = nextRows,
        nextBoundaryEpochMs = nextBoundary,
    )
}

/**
 * Returns how many upcoming rows fit comfortably in a widget of height [heightDp],
 * clamped to `0..WIDGET_MAX_NEXT_ITEMS`.
 */
fun maxVisibleNextRows(heightDp: Float): Int = when {
    heightDp < 92f -> 0
    heightDp < 116f -> 1
    heightDp < 140f -> 2
    heightDp < 164f -> 3
    else -> WIDGET_MAX_NEXT_ITEMS
}

/**
 * Computes the WorkManager delay to wake shortly after [nextBoundaryEpochMs].
 */
fun widgetBoundaryDelayMs(
    nextBoundaryEpochMs: Long?,
    nowMs: Long,
    minDelayMs: Long = 1_000L,
    pastBufferMs: Long = 1_000L,
): Long? {
    val boundary = nextBoundaryEpochMs ?: return null
    return (boundary - nowMs + pastBufferMs).coerceAtLeast(minDelayMs)
}

/**
 * Default start date/time when opening the new time block sheet from the widget's "+" button.
 * Snaps `now + 30 min` down to a half hour, advancing the date if that wraps past midnight.
 */
fun defaultNewBlockStart(
    nowInstant: Instant,
    zone: ZoneId = BangkokZone,
): Pair<LocalDate, LocalTime> {
    val shifted = nowInstant.atZone(zone).plusMinutes(30)
    return shifted.toLocalDate() to snapToHalfHourFloor(shifted.toLocalTime())
}
