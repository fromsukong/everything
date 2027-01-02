package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.filterCalendarsForSpace
import com.fromsukong.everything.calendar.keyCalendarIdsInSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.formatAsOfTimeBkk
import com.fromsukong.everything.data.issueBadgeLabel
import com.fromsukong.everything.domain.AgendaRow
import com.fromsukong.everything.domain.HeadlineTarget
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.buildDaySchedule
import com.fromsukong.everything.domain.buildSevenNightPills
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.computeTodayHeadlineFromIntervals
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.domain.isTaskDueToday
import com.fromsukong.everything.domain.isTaskOverdue
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.partitionTasksForSpace
import com.fromsukong.everything.domain.remainingTodayRows
import com.fromsukong.everything.domain.taskSpaceLabel
import com.fromsukong.everything.domain.todayIntervalsFromSchedule
import com.fromsukong.everything.domain.weightSevenDayDelta
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.money.formatTodayMoneySummary
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.TimeMode
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.HomeQuickActionsGrid
import com.fromsukong.everything.ui.components.HomeTarget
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
    onSelectEvent: (DeviceCalendarEvent) -> Unit = {},
    onSelectBlock: (PlanBlockDto) -> Unit = {},
    onOpenTasks: () -> Unit,
    onOpenBody: () -> Unit,
    onOpenMoney: () -> Unit,
    onNavigate: (AppDestination) -> Unit = {},
    onRequestCalendarPermission: () -> Unit,
    onOpenKeyCalendars: () -> Unit,
    onOpenSettings: () -> Unit = {},
    onOpenTrackingSettings: () -> Unit = onOpenSettings,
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
    val effectiveSpace = state.effectiveSpace
    val activeProjectIds = state.activeProjectIds
    val isProjectSpace = effectiveSpace is SpaceSelection.Project

    val calendarsInSpace = filterCalendarsForSpace(
        calendars = state.deviceCalendars,
        space = effectiveSpace,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )
    val spaceKeyCalendarIds = keyCalendarIdsInSpace(
        calendars = state.deviceCalendars,
        space = effectiveSpace,
        keyCalendarIds = state.keyCalendarIds,
        calendarSpaceMap = state.calendarSpaceIds,
        activeProjectIds = activeProjectIds,
    )
    val todaySchedule = buildDaySchedule(
        date = today,
        events = state.calendarEvents,
        blocks = state.blocks,
        space = effectiveSpace,
        useKeyMode = state.timeMode == TimeMode.KEY,
        keyCalendarIds = state.keyCalendarIds,
        calendarSpaceMap = state.calendarSpaceIds,
        paraItems = state.paraItems,
        calendarPermissionGranted = state.calendarPermissionGranted,
        zone = BangkokZone,
        calendars = state.deviceCalendars,
    )
    val headline = computeTodayHeadlineFromIntervals(
        intervals = todayIntervalsFromSchedule(
            schedule = todaySchedule,
            paraItems = state.paraItems,
            calendars = state.deviceCalendars,
        ),
        now = state.nowInstant,
        zone = BangkokZone,
    )
    val bgArgb = colors.bg.toArgb()
    val headlineTitle = remember(headline, bgArgb, colors.ink) {
        buildAnnotatedString {
            val prefix = headline.titlePrefix
            val link = headline.titleLink
            val suffix = headline.titleSuffix
            val rawColor = headline.linkColorArgb
            if (prefix != null && link != null && suffix != null && rawColor != null) {
                val linkColor = Color(ensureContrast(rawColor, bgArgb, minRatio = 3.0))
                withStyle(SpanStyle(color = colors.ink)) { append(prefix) }
                withStyle(SpanStyle(color = linkColor)) { append(link) }
                withStyle(SpanStyle(color = colors.ink)) { append(suffix) }
            } else {
                append(headline.title)
            }
        }
    }
    val headlineSubtitle = remember(headline, bgArgb, colors.muted) {
        val rawSubtitle = headline.subtitle ?: return@remember null
        buildAnnotatedString {
            val prefix = headline.subtitlePrefix
            val link = headline.subtitleLink
            val rawColor = headline.linkColorArgb
            if (prefix != null && link != null && rawColor != null) {
                val linkColor = Color(ensureContrast(rawColor, bgArgb, minRatio = 4.5))
                withStyle(SpanStyle(color = colors.muted)) { append(prefix) }
                withStyle(SpanStyle(color = linkColor)) { append(link) }
            } else {
                append(rawSubtitle)
            }
        }
    }
    val onHeadlineClick: (() -> Unit)? = when (val target = headline.target) {
        is HeadlineTarget.Event -> ({ onSelectEvent(target.event) })
        is HeadlineTarget.Block -> ({ onSelectBlock(target.block) })
        HeadlineTarget.None -> null
    }
    val remainingRows = remainingTodayRows(todaySchedule, state.nowInstant, BangkokZone)

    val sourceTasks = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
        .filterNot { it.id in state.optimisticallyCompletedIds }
    val partitionedTasks = partitionTasksForSpace(sourceTasks, effectiveSpace, state.paraItems)
    val filteredTasks = orderTasks(
        tasks = partitionedTasks.ownTasks,
        today = today,
        zone = BangkokZone,
    )
    val githubIssues = orderTasks(
        tasks = partitionedTasks.githubIssues,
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
            selectedSpace = effectiveSpace,
            selectedProject = state.selectedProject,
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

        if (state.config.isConfigured && !state.trackingStatus.enabled) {
            QuietActionRow(
                label = "Activity tracking is off. Habits and sleep need it.",
                action = "Turn on",
                onClick = onOpenTrackingSettings,
                maxLines = 2,
            )
        }

        Spacer(modifier = Modifier.height(10.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onHeadlineClick != null) Modifier.clickable(onClick = onHeadlineClick) else Modifier)
                .padding(horizontal = 20.dp, vertical = 2.dp),
        ) {
            Text(
                text = headlineTitle,
                style = MaterialTheme.typography.headlineLarge,
                color = colors.ink,
            )
            if (headlineSubtitle != null) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = headlineSubtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        HomeQuickActionsGrid(
            onAction = { target ->
                when (target) {
                    is HomeTarget.Destination -> onNavigate(target.destination)
                    HomeTarget.Settings -> onOpenSettings()
                }
            },
        )

        SectionHeader(
            title = "TIME",
            trailing = if (!isProjectSpace) {
                { KeyAllToggle(mode = state.timeMode, onSelect = onTimeModeChange) }
            } else {
                null
            },
        )
        when {
            !state.calendarPermissionGranted && remainingRows.isEmpty() ->
                QuietActionRow("Calendar access is off", "Allow", onRequestCalendarPermission)
            isProjectSpace && calendarsInSpace.isEmpty() && remainingRows.isEmpty() ->
                QuietActionRow("No calendar in this space yet", "Settings", onOpenSettings)
            !isProjectSpace && state.timeMode == TimeMode.KEY && spaceKeyCalendarIds.isEmpty() && remainingRows.isEmpty() ->
                QuietActionRow("Choose key calendars", "Choose", onOpenKeyCalendars)
            remainingRows.isEmpty() -> QuietActionRow("Clear for the rest of today", null, onOpenTime)
            else -> {
                if (!state.calendarPermissionGranted) {
                    QuietActionRow("Calendar access is off", "Allow", onRequestCalendarPermission)
                }
                remainingRows.take(3).forEach { row ->
                    when (row) {
                        is AgendaRow.EventRow -> TodayEventRow(event = row.event, onClick = { onSelectEvent(row.event) })
                        is AgendaRow.BlockRow -> AgendaBlockItemRow(row = row, onClick = { onSelectBlock(row.block) })
                        is AgendaRow.StripRow -> AgendaStripItemRow(row = row, onClick = onOpenTime)
                    }
                }
                if (remainingRows.size > 3) {
                    QuietActionRow("+${remainingRows.size - 3} more", null, onOpenTime)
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
            val emptyLabel = when (effectiveSpace) {
                SpaceSelection.Personal -> "No open tasks in Life"
                SpaceSelection.All -> "No open tasks"
                is SpaceSelection.Project -> state.selectedProject?.let { "No open tasks in ${it.title}" }
                    ?: "No open tasks"
            }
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
                    spaceLabel = taskSpaceLabel(task, state.paraItems, effectiveSpace),
                    secondLine = buildTaskSecondLine(task, today, BangkokZone),
                    onComplete = { onCompleteTask(task) },
                    onOpen = { onSelectTask(task) },
                )
            }
        }

        if (githubIssues.isNotEmpty()) {
            val issueMoreCount = (githubIssues.size - 3).coerceAtLeast(0)
            SectionHeader(
                title = "GITHUB ISSUES",
                trailing = if (issueMoreCount > 0) {
                    {
                        Text(
                            text = "+$issueMoreCount more",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                            modifier = Modifier.clickable(onClick = onOpenTasks),
                        )
                    }
                } else {
                    null
                },
            )
            githubIssues.take(3).forEach { issue ->
                TodayTaskRow(
                    task = issue,
                    rightLabel = issue.issueBadgeLabel(),
                    isWarn = false,
                    spaceLabel = taskSpaceLabel(issue, state.paraItems, effectiveSpace),
                    secondLine = buildTaskSecondLine(issue, today, BangkokZone),
                    onComplete = { onCompleteTask(issue) },
                    onOpen = { onSelectTask(issue) },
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
        val todayMoney = formatTodayMoneySummary(state.moneyMonth)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onOpenMoney)
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            if (todayMoney != null) {
                Text(
                    text = todayMoney.primary,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (todayMoney.isOverBudget) colors.warn else colors.ink,
                )
                todayMoney.subtitle?.let { sub ->
                    Text(
                        text = sub,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                    )
                }
            } else {
                Text(
                    text = "No activity yet",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            }
        }
        HairlineDivider()
        Spacer(modifier = Modifier.height(88.dp))
    }
}
