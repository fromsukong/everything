package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.formatAsOfTimeBkk
import com.fromsukong.everything.domain.buildSevenNightPills
import com.fromsukong.everything.domain.computeTodayHeadline
import com.fromsukong.everything.domain.filterTasksBySpace
import com.fromsukong.everything.domain.isTaskDueToday
import com.fromsukong.everything.domain.isTaskOverdue
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.remainingTodayEvents
import com.fromsukong.everything.domain.weightSevenDayDelta
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.TimeMode
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.KeyAllToggle
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TodayDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

@Composable
fun TodayScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onTimeModeChange: (TimeMode) -> Unit,
    onOpenTime: () -> Unit,
    onOpenTasks: () -> Unit,
    onOpenBody: () -> Unit,
    onOpenMoney: () -> Unit,
    onRequestCalendarPermission: () -> Unit,
    onOpenKeyCalendars: () -> Unit,
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    onRequestHealthPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    onRetryFailedSync: () -> Unit = {},
    onDiscardFailedSync: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val dateLabel = today.format(TodayDateFormatter)

    val scopedEvents = when {
        !state.calendarPermissionGranted -> emptyList()
        state.timeMode == TimeMode.KEY && state.keyCalendarIds.isNotEmpty() ->
            state.calendarEvents.filter { it.calendarId in state.keyCalendarIds }
        state.timeMode == TimeMode.KEY -> emptyList()
        else -> state.calendarEvents
    }
    val headline = computeTodayHeadline(scopedEvents, state.nowInstant, BangkokZone)
    val remainingEvents = remainingTodayEvents(scopedEvents, state.nowInstant, BangkokZone)

    val sourceTasks = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
        .filterNot { it.id in state.optimisticallyCompletedIds }
    val filteredTasks = orderTasks(
        tasks = filterTasksBySpace(sourceTasks, state.selectedSpaceId),
        today = today,
        zone = BangkokZone,
    )

    val health = state.today?.health
    val targetSleep = health?.targetSleepMinutes?.takeIf { it > 0 } ?: 480
    val latestSleep = health?.latestSleep
    val pills = buildSevenNightPills(health?.sleepNights.orEmpty(), today, targetSleep)
    val weightDelta = weightSevenDayDelta(health?.latestWeight, health?.weightHistory.orEmpty(), BangkokZone)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        HeaderBar(
            leadingText = dateLabel,
            selectedSpace = state.selectedSpace,
            onOpenSpaces = onOpenSpaces,
        )

        if (!state.lastSyncError.isNullOrBlank()) {
            val statusLabel = if (state.authError) {
                state.lastSyncError
            } else {
                state.snapshotFetchedAtMs?.let {
                    "Offline · as of ${formatAsOfTimeBkk(it)}"
                } ?: "Offline"
            }
            Text(
                text = statusLabel,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        } else if (!state.lastHealthError.isNullOrBlank()) {
            Text(
                text = state.lastHealthError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
            )
        }

        if (state.deadOutboxCount > 0) {
            FailedSyncNoticeRow(
                deadCount = state.deadOutboxCount,
                onRetry = onRetryFailedSync,
                onDiscard = onDiscardFailedSync,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = headline.title,
            style = MaterialTheme.typography.headlineLarge,
            color = colors.ink,
            modifier = Modifier.padding(horizontal = 20.dp),
        )
        if (!headline.subtitle.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = headline.subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp),
            )
        }

        SectionHeader(
            title = "TIME",
            trailing = { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) },
        )
        when {
            !state.calendarPermissionGranted -> QuietActionRow("Calendar access is off", "Allow", onRequestCalendarPermission)
            state.timeMode == TimeMode.KEY && state.keyCalendarIds.isEmpty() ->
                QuietActionRow("Choose key calendars", "Choose", onOpenKeyCalendars)
            remainingEvents.isEmpty() -> QuietActionRow("Clear for the rest of today", null, onOpenTime)
            else -> {
                remainingEvents.take(3).forEach { event ->
                    TodayEventRow(event = event, onClick = onOpenTime)
                }
                if (remainingEvents.size > 3) {
                    QuietActionRow("+${remainingEvents.size - 3} more", null, onOpenTime)
                }
            }
        }

        val taskMoreCount = (filteredTasks.size - 3).coerceAtLeast(0)
        SectionHeader(
            title = "TASKS",
            trailing = if (taskMoreCount > 0) {
                {
                    Text(
                        text = "+$taskMoreCount more",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                        modifier = Modifier.clickable(onClick = onOpenTasks),
                    )
                }
            } else {
                null
            },
        )
        if (filteredTasks.isEmpty()) {
            val emptyLabel = state.selectedSpace?.let { "No open tasks in ${it.title}" } ?: "No open tasks"
            QuietActionRow(emptyLabel, null, onOpenTasks)
        } else {
            filteredTasks.take(3).forEach { task ->
                val badge = when {
                    isTaskOverdue(task, today, BangkokZone) -> "overdue" to true
                    isTaskDueToday(task, today, BangkokZone) -> "today" to false
                    else -> null
                }
                TodayTaskRow(
                    task = task,
                    rightLabel = badge?.first,
                    isWarn = badge?.second == true,
                    onComplete = { onCompleteTask(task) },
                    onOpen = { onSelectTask(task) },
                )
            }
        }

        SectionHeader(
            title = "BODY",
            trailing = {
                Text("SLEEP THIS WEEK", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            },
        )
        if (state.healthAvailability != HealthAvailability.UNAVAILABLE && !state.healthPermissionsGranted) {
            val isUpdate = state.healthAvailability == HealthAvailability.UPDATE_REQUIRED
            QuietActionRow(
                label = if (isUpdate) "Update Health Connect" else "Health Connect access off",
                action = if (isUpdate) "Open" else "Allow",
                onClick = if (isUpdate) onOpenHealthSettings else onRequestHealthPermissions,
            )
        }
        BodySummaryRow(
            sleepDurationMinutes = latestSleep?.durationMinutes,
            napMinutes = latestSleep?.napMinutes ?: 0,
            weightKg = health?.latestWeight?.valueNum,
            weightDeltaKg = weightDelta,
            pills = pills,
            onClick = onOpenBody,
        )

        SectionHeader(title = "MONEY")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenMoney)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("No statement yet", style = MaterialTheme.typography.bodyMedium, color = colors.muted)
        }
        HairlineDivider()
        Spacer(modifier = Modifier.height(24.dp))
    }
}
