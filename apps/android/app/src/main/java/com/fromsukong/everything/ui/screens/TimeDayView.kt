package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.DaySchedule
import com.fromsukong.everything.domain.DayTimelineItem
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.defaultDayScrollHour
import com.fromsukong.everything.domain.layoutOverlappingItems
import com.fromsukong.everything.domain.snapMinutesToHalfHour
import com.fromsukong.everything.routines.RoutineBand
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

private val HourHeightDp = 60.dp
private val GutterWidthDp = 58.dp
private val DayBarFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

@Composable
internal fun TimeDayView(
    schedule: DaySchedule,
    today: LocalDate,
    nowInstant: Instant,
    onPrevDay: () -> Unit,
    onNextDay: () -> Unit,
    onJumpToday: () -> Unit,
    onEventClick: (DeviceCalendarEvent) -> Unit,
    onBlockClick: (PlanBlockDto) -> Unit,
    onBlockMoveOrResize: (PlanBlockDto, DragTimeRange) -> Unit = { _, _ -> },
    onEmptySlotClick: (LocalTime) -> Unit,
    onScrolledChange: (Boolean) -> Unit = {},
    routineBands: List<RoutineBand> = emptyList(),
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val density = LocalDensity.current
    val hourHeightPx = with(density) { HourHeightDp.toPx() }
    val initialScrollPx = remember(schedule.date, hourHeightPx) {
        (defaultDayScrollHour(schedule.date, today, nowInstant, BangkokZone) * hourHeightPx).toInt()
    }
    val scrollState = rememberScrollState(initial = initialScrollPx)
    val dateKey = schedule.date.toString()
    var lastDateKey by rememberSaveable { mutableStateOf(dateKey) }
    LaunchedEffect(dateKey) {
        // Only jump to default scroll hour when the user changes date, never on back-navigation restore.
        if (lastDateKey != dateKey) {
            lastDateKey = dateKey
            scrollState.scrollTo(initialScrollPx)
        }
    }
    val isScrolled by remember(scrollState) { derivedStateOf { scrollState.value > 0 } }
    LaunchedEffect(isScrolled) {
        onScrolledChange(isScrolled)
    }

    val currentOnPrevDay by rememberUpdatedState(onPrevDay)
    val currentOnNextDay by rememberUpdatedState(onNextDay)

    val dayStartMs = schedule.date.atStartOfDay(BangkokZone).toInstant().toEpochMilli()
    val dayEndMs = schedule.date.plusDays(1).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
    val positioned = remember(schedule.timedItems) {
        layoutOverlappingItems(
            items = schedule.timedItems,
            startOf = { maxOf(it.startEpochMs, dayStartMs) },
            endOf = { minOf(it.endEpochMs, dayEndMs) },
        )
    }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "\u2039",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier
                        .testTag("time_prev_day")
                        .semantics { contentDescription = "Previous day" }
                        .clip(CircleShape)
                        .clickable(onClick = currentOnPrevDay)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
                Text(
                    text = schedule.date.format(DayBarFormatter),
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Text(
                    text = "\u203A",
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.ink,
                    modifier = Modifier
                        .testTag("time_next_day")
                        .semantics { contentDescription = "Next day" }
                        .clip(CircleShape)
                        .clickable(onClick = currentOnNextDay)
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                )
            }
            if (schedule.date != today) {
                Text(
                    text = "Today",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(colors.accentSoft)
                        .clickable(onClick = onJumpToday)
                        .padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }

        if (schedule.allDayEvents.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                schedule.allDayEvents.forEach { ev ->
                    AllDayEventChip(event = ev, onClick = { onEventClick(ev) })
                }
            }
        }
        HairlineDivider()

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("scroll_time_day")
                .pointerInput(Unit) {
                    val thresholdPx = 56.dp.toPx()
                    var totalDx = 0f
                    var triggered = false
                    detectHorizontalDragGestures(
                        onDragStart = {
                            totalDx = 0f
                            triggered = false
                        },
                        onDragEnd = {
                            totalDx = 0f
                            triggered = false
                        },
                        onDragCancel = {
                            totalDx = 0f
                            triggered = false
                        },
                    ) { _, dragAmount ->
                        if (triggered) return@detectHorizontalDragGestures
                        totalDx += dragAmount
                        if (abs(totalDx) >= thresholdPx) {
                            triggered = true
                            if (totalDx < 0f) currentOnNextDay() else currentOnPrevDay()
                        }
                    }
                }
                .verticalScroll(scrollState),
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(HourHeightDp * 24)
                    .pointerInput(schedule.date, hourHeightPx) {
                        detectTapGestures { offset ->
                            val tappedMinutes = ((offset.y / hourHeightPx) * 60f).toInt()
                            onEmptySlotClick(snapMinutesToHalfHour(tappedMinutes))
                        }
                    },
            ) {
                val trackWidth = maxWidth - GutterWidthDp - 12.dp

                routineBands.forEach { band ->
                    RoutineBandBackground(
                        band = band,
                        hourHeightDp = HourHeightDp,
                        gutterWidthDp = GutterWidthDp,
                        trackWidth = trackWidth,
                    )
                }

                for (hour in 0..23) {
                    val topDp = HourHeightDp * hour
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .offset(y = topDp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = String.format(Locale.US, "%02d:00", hour),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier
                                .width(GutterWidthDp)
                                .padding(start = 8.dp, end = 6.dp),
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp)
                                .height(1.dp)
                                .background(colors.line),
                        )
                    }
                }

                schedule.projectStrips.forEach { strip ->
                    ProjectStripBlock(
                        strip = strip,
                        dayStartMs = dayStartMs,
                        hourHeightDp = HourHeightDp,
                        gutterWidthDp = GutterWidthDp,
                        trackWidth = trackWidth,
                    )
                }

                positioned.forEach { pos ->
                    val startMin = ((pos.startEpochMs - dayStartMs) / 60_000f).coerceIn(0f, 1440f)
                    val endMin = ((pos.endEpochMs - dayStartMs) / 60_000f).coerceIn(startMin + 15f, 1440f)
                    val topDp = HourHeightDp * (startMin / 60f)
                    val heightDp = (HourHeightDp * ((endMin - startMin) / 60f)).coerceAtLeast(24.dp)
                    val colGap = 3.dp
                    val colWidth = (trackWidth - colGap * (pos.totalColumns - 1)) / pos.totalColumns
                    val leftDp = GutterWidthDp + (colWidth + colGap) * pos.column

                    when (val item = pos.item) {
                        is DayTimelineItem.EventItem -> TimelineEventCard(
                            event = item.event,
                            modifier = Modifier
                                .offset(x = leftDp, y = topDp)
                                .width(colWidth)
                                .height(heightDp),
                            onClick = { onEventClick(item.event) },
                        )
                        is DayTimelineItem.BlockItem -> DraggableTimelineBlock(
                            block = item.block,
                            projectLabel = item.projectLabel,
                            origStartMin = startMin.roundToInt(),
                            origEndMin = endMin.roundToInt(),
                            leftDp = leftDp,
                            colWidth = colWidth,
                            hourHeightDp = HourHeightDp,
                            hourHeightPx = hourHeightPx,
                            onClick = { onBlockClick(item.block) },
                            onMoveOrResize = { range -> onBlockMoveOrResize(item.block, range) },
                        )
                    }
                }

                if (schedule.date == today) {
                    val nowZ = nowInstant.atZone(BangkokZone)
                    val nowMinutes = nowZ.hour * 60 + nowZ.minute
                    val nowTopDp = HourHeightDp * (nowMinutes / 60f)
                    Row(
                        modifier = Modifier
                            .offset(x = GutterWidthDp - 4.dp, y = nowTopDp - 3.5.dp)
                            .width(trackWidth + 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(colors.accent))
                        Box(modifier = Modifier.weight(1f).height(2.dp).background(colors.accent))
                    }
                }
            }
        }
    }
}
