package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.formatMonthHeading
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.buildDaySchedule
import com.fromsukong.everything.domain.computeScheduledStats
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.HeaderScrollDivider
import com.fromsukong.everything.ui.components.TimeSummaryCard
import com.fromsukong.everything.widget.defaultNewBlockStart
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun TimeScreen(
    state: MainUiState,
    onTimeDateChange: (LocalDate) -> Unit = {},
    onRequestCalendarPermission: () -> Unit,
    onEventClick: (DeviceCalendarEvent) -> Unit = {},
    onBlockClick: (PlanBlockDto) -> Unit = {},
    onBlockMoveOrResize: (PlanBlockDto, LocalDate, DragTimeRange) -> Unit = { _, _, _ -> },
    onEmptySlotClick: (LocalDate, LocalTime) -> Unit = { _, _ -> },
    summaryExpanded: Boolean = false,
    onSummaryToggle: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val selectedDate = state.effectiveTimeDate

    val scheduledStats = computeScheduledStats(
        today = today,
        blocks = state.blocks,
        events = state.calendarEvents,
        calendars = state.deviceCalendars,
        paraItems = state.paraItems,
        calendarPermissionGranted = state.calendarPermissionGranted,
        zone = BangkokZone,
    )

    var dayScrolled by remember { mutableStateOf(false) }
    val daySchedule = buildDaySchedule(
        date = selectedDate,
        events = state.calendarEvents,
        blocks = state.blocks,
        paraItems = state.paraItems,
        calendarPermissionGranted = state.calendarPermissionGranted,
        zone = BangkokZone,
        calendars = state.deviceCalendars,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding(),
    ) {
        HeaderBar(
            leadingText = formatMonthHeading(selectedDate),
            onAdd = {
                val defaultStart = if (selectedDate == today) {
                    defaultNewBlockStart(state.nowInstant).second
                } else {
                    LocalTime.of(9, 0)
                }
                onEmptySlotClick(selectedDate, defaultStart)
            },
            addContentDescription = "New block",
        )
        HeaderScrollDivider(isScrolled = dayScrolled)

        TimeSummaryCard(
            stats = scheduledStats,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            expanded = summaryExpanded,
            onToggle = onSummaryToggle,
        )

        if (!state.calendarPermissionGranted) {
            QuietActionRow("Calendar access is off", "Allow", onRequestCalendarPermission)
        }

        TimeDayView(
            schedule = daySchedule,
            today = today,
            nowInstant = state.nowInstant,
            onPrevDay = { onTimeDateChange(selectedDate.minusDays(1)) },
            onNextDay = { onTimeDateChange(selectedDate.plusDays(1)) },
            onJumpToday = { onTimeDateChange(today) },
            onEventClick = onEventClick,
            onBlockClick = onBlockClick,
            onBlockMoveOrResize = { block, range -> onBlockMoveOrResize(block, selectedDate, range) },
            onEmptySlotClick = { time -> onEmptySlotClick(selectedDate, time) },
            onScrolledChange = { dayScrolled = it },
            modifier = Modifier.weight(1f),
        )
    }
}
