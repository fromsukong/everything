package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.formatAsOfTimeBkk
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.isTaskDueToday
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.domain.isTaskOverdue
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.taskParaLabel
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.habits.formatHabitTodayLabel
import com.fromsukong.everything.habits.formatHabitWeekSummary
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.HomeQuickActionsGrid
import com.fromsukong.everything.ui.components.HomeTarget
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SeeMoreLink
import java.time.format.DateTimeFormatter
import java.util.Locale

private val TodayDateFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

@Composable
fun TodayScreen(
    state: MainUiState,
    onOpenTasks: () -> Unit,
    onOpenHabits: () -> Unit = { },
    onNavigate: (NavRoute) -> Unit = {},
    onOpenTrackingSettings: () -> Unit = {},
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    onRetryFailedSync: () -> Unit = {},
    onDiscardFailedSync: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val dateLabel = today.format(TodayDateFormatter)

    val sourceTasks = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
        .filterNot { it.id in state.optimisticallyCompletedIds || isTaskGitHubSynced(it) }
    val filteredTasks = orderTasks(
        tasks = sourceTasks,
        today = today,
        zone = BangkokZone,
    )

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_home",
        header = {
            HeaderBar(leadingText = dateLabel)
        },
    ) {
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

        Spacer(modifier = Modifier.height(14.dp))
        HomeQuickActionsGrid(
            onAction = { target ->
                when (target) {
                    is HomeTarget.Route -> onNavigate(target.route)
                }
            },
        )

        val taskMoreCount = (filteredTasks.size - 3).coerceAtLeast(0)
        SectionHeader(
            title = "TASKS",
            trailing = {
                SeeMoreLink(
                    onClick = onOpenTasks,
                    contentDescriptionText = "See more tasks",
                )
            },
        )
        if (filteredTasks.isEmpty()) {
            QuietActionRow("No open tasks", null, onOpenTasks)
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
                    spaceLabel = taskParaLabel(task, state.paraItems),
                    secondLine = buildTaskSecondLine(task, today, BangkokZone),
                    onComplete = { onCompleteTask(task) },
                    onOpen = { onSelectTask(task) },
                )
            }
            if (taskMoreCount > 0) {
                QuietActionRow("+$taskMoreCount more", null, onOpenTasks)
            }
        }

        SectionHeader(
            title = "HABITS",
            trailing = {
                SeeMoreLink(
                    onClick = onOpenHabits,
                    contentDescriptionText = "See more habits",
                )
            },
        )
        when {
            !state.habitsError.isNullOrBlank() && state.habits.isEmpty() ->
                QuietActionRow(state.habitsError, null, onOpenHabits)
            state.habits.isEmpty() ->
                QuietActionRow("No habits yet", null, onOpenHabits)
            else -> {
                state.habits.forEach { habit ->
                    TodayHabitRow(
                        habit = habit,
                        onClick = onOpenHabits,
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TodayHabitRow(
    habit: HabitProgressDto,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val todayColor = when (habit.today) {
        HabitDayState.DONE -> colors.success
        HabitDayState.MISSED -> colors.warn
        else -> colors.muted
    }
    val todayBg = when (habit.today) {
        HabitDayState.DONE -> colors.success.copy(alpha = 0.14f)
        HabitDayState.MISSED -> colors.warn.copy(alpha = 0.14f)
        else -> colors.softFill
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = habit.name,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = formatHabitWeekSummary(habit.weekDone, habit.perWeek),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
            )
        }
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(todayBg)
                .padding(horizontal = 10.dp, vertical = 4.dp),
        ) {
            Text(
                text = formatHabitTodayLabel(habit.today),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = todayColor,
                maxLines = 1,
            )
        }
    }
    HairlineDivider()
}
