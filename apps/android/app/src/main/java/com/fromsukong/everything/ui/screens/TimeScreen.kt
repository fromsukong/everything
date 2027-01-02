package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.filterCalendarsForSpace
import com.fromsukong.everything.calendar.formatMonthHeading
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.buildAgendaDays
import com.fromsukong.everything.domain.buildDaySchedule
import com.fromsukong.everything.domain.computeScheduledStats
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.TimeTab
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.HeaderScrollDivider
import com.fromsukong.everything.ui.components.TimeSummaryCard
import com.fromsukong.everything.widget.defaultNewBlockStart
import java.time.LocalDate
import java.time.LocalTime

@Composable
fun TimeScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onTimeTabChange: (TimeTab) -> Unit = {},
    onTimeDateChange: (LocalDate) -> Unit = {},
    onRequestCalendarPermission: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onEventClick: (DeviceCalendarEvent) -> Unit = {},
    onBlockClick: (PlanBlockDto) -> Unit = {},
    onBlockMoveOrResize: (PlanBlockDto, LocalDate, DragTimeRange) -> Unit = { _, _, _ -> },
    onEmptySlotClick: (LocalDate, LocalTime) -> Unit = { _, _ -> },
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val selectedDate = state.effectiveTimeDate
    val effectiveSpace = state.effectiveSpace
    val activeProjectIds = state.activeProjectIds
    val isProjectSpace = effectiveSpace is SpaceSelection.Project

    val calendarsInSpace = filterCalendarsForSpace(
        calendars = state.deviceCalendars,
        space = effectiveSpace,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )
    val scheduledStats = computeScheduledStats(
        today = today,
        blocks = state.blocks,
        events = state.calendarEvents,
        calendars = state.deviceCalendars,
        calendarSpaceMap = state.calendarSpaceIds,
        paraItems = state.paraItems,
        calendarPermissionGranted = state.calendarPermissionGranted,
        zone = BangkokZone,
    )

    val headingDate = if (state.timeTab == TimeTab.DAY) selectedDate else today
    val tabStateHolder = rememberSaveableStateHolder()
    var dayScrolled by remember { mutableStateOf(false) }
    var agendaScrolled by remember { mutableStateOf(false) }
    val isHeaderScrolled = if (state.timeTab == TimeTab.DAY) dayScrolled else agendaScrolled

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding(),
    ) {
        HeaderBar(
            leadingText = formatMonthHeading(headingDate),
            selectedSpace = effectiveSpace,
            selectedProject = state.selectedProject,
            onOpenSpaces = onOpenSpaces,
            onBack = onBack,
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
        HeaderScrollDivider(isScrolled = isHeaderScrolled)

        TimeSummaryCard(
            stats = scheduledStats,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Start,
        ) {
            TimeTabToggle(tab = state.timeTab, onSelect = onTimeTabChange)
        }

        when {
            !state.calendarPermissionGranted ->
                QuietActionRow("Calendar access is off", "Allow", onRequestCalendarPermission)
            isProjectSpace && calendarsInSpace.isEmpty() ->
                QuietActionRow("No calendar in this space yet", "Settings", onOpenSettings)
        }

        tabStateHolder.SaveableStateProvider(state.timeTab.name) {
            if (state.timeTab == TimeTab.DAY) {
                val daySchedule = buildDaySchedule(
                    date = selectedDate,
                    events = state.calendarEvents,
                    blocks = state.blocks,
                    space = effectiveSpace,
                    calendarSpaceMap = state.calendarSpaceIds,
                    paraItems = state.paraItems,
                    calendarPermissionGranted = state.calendarPermissionGranted,
                    zone = BangkokZone,
                    calendars = state.deviceCalendars,
                )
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
            } else {
                val agendaDays = buildAgendaDays(
                    events = state.calendarEvents,
                    blocks = state.blocks,
                    today = today,
                    days = 28,
                    space = effectiveSpace,
                    calendarSpaceMap = state.calendarSpaceIds,
                    paraItems = state.paraItems,
                    calendarPermissionGranted = state.calendarPermissionGranted,
                    zone = BangkokZone,
                    calendars = state.deviceCalendars,
                )
                TimeAgendaView(
                    agendaDays = agendaDays,
                    emptyMessage = "No events or blocks in the next 28 days.",
                    onEventClick = onEventClick,
                    onBlockClick = onBlockClick,
                    onScrolledChange = { agendaScrolled = it },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun TimeTabToggle(
    tab: TimeTab,
    onSelect: (TimeTab) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Row(
        modifier = Modifier
            .clip(shape)
            .border(1.dp, colors.line, shape),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TimeTab.entries.forEach { entry ->
            val selected = tab == entry
            Box(
                modifier = Modifier
                    .background(if (selected) colors.accentSoft else Color.Transparent)
                    .clickable(role = Role.Tab) { onSelect(entry) }
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.labelMedium.copy(
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    ),
                    color = if (selected) colors.accent else colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
}
