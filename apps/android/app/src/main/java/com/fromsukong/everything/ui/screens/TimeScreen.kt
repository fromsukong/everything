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
import com.fromsukong.everything.calendar.buildAllWeekDays
import com.fromsukong.everything.calendar.buildKeyAgendaDays
import com.fromsukong.everything.calendar.formatMonthHeading
import com.fromsukong.everything.data.BangkokZone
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
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        HeaderBar(
            leadingText = formatMonthHeading(today),
            selectedSpace = state.selectedSpace,
            onOpenSpaces = onOpenSpaces,
        )

        if (!state.calendarPermissionGranted) {
            SectionHeader(
                title = "CALENDAR",
                trailing = { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) },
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
        } else if (state.timeMode == TimeMode.KEY) {
            TimeKeyContent(state = state, onTimeModeChange = onTimeModeChange, onOpenKeyCalendars = onOpenKeyCalendars)
        } else {
            TimeAllContent(state = state, onTimeModeChange = onTimeModeChange)
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TimeKeyContent(
    state: MainUiState,
    onTimeModeChange: (TimeMode) -> Unit,
    onOpenKeyCalendars: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    if (state.keyCalendarIds.isEmpty()) {
        SectionHeader(
            title = "TODAY",
            trailing = { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) },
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
        events = state.calendarEvents,
        keyCalendarIds = state.keyCalendarIds,
        today = state.todayBkk,
        days = 28,
        zone = BangkokZone,
    )

    if (agendaDays.isEmpty()) {
        SectionHeader(
            title = "TODAY",
            trailing = { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) },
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
                { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) }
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
    state: MainUiState,
    onTimeModeChange: (TimeMode) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val weekDays = buildAllWeekDays(
        events = state.calendarEvents,
        today = state.todayBkk,
        days = 7,
        zone = BangkokZone,
    )

    weekDays.forEachIndexed { idx, day ->
        SectionHeader(
            title = day.label,
            trailing = if (idx == 0) {
                { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) }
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
                        isKey = event.calendarId in state.keyCalendarIds,
                    )
                }
            }
        }
    }
}
