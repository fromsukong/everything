package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.buildKeyAgendaDays
import com.fromsukong.everything.calendar.filterCalendarsForSpace
import com.fromsukong.everything.calendar.filterEventsForSpace
import com.fromsukong.everything.calendar.formatMonthHeading
import com.fromsukong.everything.calendar.keyCalendarIdsInSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.TimeMode
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.KeyAllToggle
import com.fromsukong.everything.ui.components.SectionHeader

@Composable
fun TimeScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onTimeModeChange: (TimeMode) -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onOpenKeyCalendars: () -> Unit,
    onOpenSettings: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val effectiveSpace = state.effectiveSpace
    val activeProjectIds = state.activeProjectIds
    val isProjectSpace = effectiveSpace is SpaceSelection.Project
    val calendarsInSpace = filterCalendarsForSpace(
        calendars = state.deviceCalendars,
        space = effectiveSpace,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )
    val spaceEvents = filterEventsForSpace(
        events = state.calendarEvents,
        space = effectiveSpace,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )
    val spaceKeyIds = keyCalendarIdsInSpace(
        calendars = state.deviceCalendars,
        space = effectiveSpace,
        keyCalendarIds = state.keyCalendarIds,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        HeaderBar(
            leadingText = formatMonthHeading(today),
            selectedSpace = effectiveSpace,
            selectedProject = state.selectedProject,
            onOpenSpaces = onOpenSpaces,
        )

        if (!state.calendarPermissionGranted) {
            SectionHeader(
                title = "CALENDAR",
                trailing = if (!isProjectSpace) {
                    { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) }
                } else {
                    null
                },
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Calendar access is off", style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Text(
                    text = "Read-only access to the calendars already on this phone. Nothing is uploaded.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Text(
                    text = "Allow calendar access",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(onClick = onRequestCalendarPermission)
                        .padding(vertical = 6.dp),
                )
            }
            HairlineDivider()
        } else if (isProjectSpace) {
            if (calendarsInSpace.isEmpty()) {
                SectionHeader(title = "CALENDAR")
                QuietActionRow(
                    label = "No calendar in this space yet",
                    action = "Settings",
                    onClick = onOpenSettings,
                )
            } else {
                TimeAllContent(
                    events = spaceEvents,
                    keyCalendarIds = state.keyCalendarIds,
                    today = today,
                    timeMode = state.timeMode,
                    showToggle = false,
                    onTimeModeChange = onTimeModeChange,
                )
            }
        } else if (state.timeMode == TimeMode.KEY) {
            TimeKeyContent(
                events = spaceEvents,
                keyCalendarIds = spaceKeyIds,
                today = today,
                timeMode = state.timeMode,
                onTimeModeChange = onTimeModeChange,
                onOpenKeyCalendars = onOpenKeyCalendars,
            )
        } else {
            TimeAllContent(
                events = spaceEvents,
                keyCalendarIds = state.keyCalendarIds,
                today = today,
                timeMode = state.timeMode,
                showToggle = true,
                onTimeModeChange = onTimeModeChange,
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TimeKeyContent(
    events: List<DeviceCalendarEvent>,
    keyCalendarIds: Set<Long>,
    today: java.time.LocalDate,
    timeMode: TimeMode,
    onTimeModeChange: (TimeMode) -> Unit,
    onOpenKeyCalendars: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    if (keyCalendarIds.isEmpty()) {
        SectionHeader(
            title = "TODAY",
            trailing = { KeyAllToggle(mode = timeMode, onSelect = onTimeModeChange) },
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("No key calendars chosen", style = MaterialTheme.typography.titleMedium, color = colors.ink)
            Text(
                text = "Pick the calendars you must not miss to build your 28-day agenda.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
            Text(
                text = "Choose key calendars",
                style = MaterialTheme.typography.labelLarge,
                color = colors.accent,
                modifier = Modifier
                    .clickable(onClick = onOpenKeyCalendars)
                    .padding(vertical = 6.dp),
            )
        }
        HairlineDivider()
        return
    }

    val agendaDays = buildKeyAgendaDays(
        events = events,
        keyCalendarIds = keyCalendarIds,
        today = today,
        days = 28,
        zone = BangkokZone,
    )

    if (agendaDays.isEmpty()) {
        SectionHeader(
            title = "TODAY",
            trailing = { KeyAllToggle(mode = timeMode, onSelect = onTimeModeChange) },
        )
        Text(
            text = "No key events in the next 28 days.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
        )
        return
    }

    agendaDays.forEachIndexed { idx, day ->
        SectionHeader(
            title = day.label,
            trailing = if (idx == 0) {
                { KeyAllToggle(mode = timeMode, onSelect = onTimeModeChange) }
            } else {
                null
            },
        )
        day.events.forEach { event ->
            KeyAgendaEventRow(event = event)
        }
    }

    Text(
        text = "Nothing else to miss in the next 4 weeks.",
        style = MaterialTheme.typography.bodyMedium,
        color = colors.muted,
        modifier = Modifier.padding(horizontal = 20.dp, vertical = 24.dp),
    )
}

@Composable
private fun TimeAllContent(
    events: List<DeviceCalendarEvent>,
    keyCalendarIds: Set<Long>,
    today: java.time.LocalDate,
    timeMode: TimeMode,
    showToggle: Boolean,
    onTimeModeChange: (TimeMode) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val weekDays = buildAllWeekDays(
        events = events,
        today = today,
        days = 7,
        zone = BangkokZone,
    )

    weekDays.forEachIndexed { idx, day ->
        SectionHeader(
            title = day.label,
            trailing = if (showToggle && idx == 0) {
                { KeyAllToggle(mode = timeMode, onSelect = onTimeModeChange) }
            } else {
                null
            },
        )
        if (day.events.isEmpty()) {
            Text(
                text = "No events",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
            )
            HairlineDivider()
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                day.events.forEach { event ->
                    AllEventBlock(
                        event = event,
                        isKey = event.calendarId in keyCalendarIds,
                    )
                }
            }
        }
    }
}
