package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.issueBadgeLabel
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.TaskSecondLine
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.computeTasksStats
import com.fromsukong.everything.domain.groupTasksForTab
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.domain.partitionTasksForSpace
import com.fromsukong.everything.domain.taskSpaceLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.TasksSummaryCard

@Composable
fun TasksScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onAddTask: (() -> Unit)? = null,
    summaryExpanded: Boolean = false,
    onSummaryToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val effectiveSpace = state.effectiveSpace
    val rawTasksSource = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
    val stats = state.accountStats
    val tasksStats = computeTasksStats(
        today = today,
        openTasksSource = rawTasksSource,
        doneTasksSource = stats.doneTasks,
        optimisticallyCompletedIds = state.optimisticallyCompletedIds,
        tasksLoaded = stats.tasksLoaded || state.today != null,
        doneTasksLoaded = stats.doneTasksLoaded,
        doneTasksError = stats.doneTasksError,
        isConfigured = state.config.isConfigured,
        zone = BangkokZone,
    )
    val visibleTasks = rawTasksSource
        .filterNot { it.id in state.optimisticallyCompletedIds }
    val partitioned = partitionTasksForSpace(visibleTasks, effectiveSpace, state.paraItems)
    val groups = groupTasksForTab(
        tasks = partitioned.ownTasks,
        today = today,
        zone = BangkokZone,
    )
    val githubIssues = orderTasks(
        tasks = partitioned.githubIssues,
        today = today,
        zone = BangkokZone,
    )

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_tasks",
        header = {
            HeaderBar(
                leadingText = "Tasks",
                selectedSpace = effectiveSpace,
                selectedProject = state.selectedProject,
                onOpenSpaces = onOpenSpaces,
                onBack = onBack,
                onAdd = onAddTask,
                addContentDescription = "New task",
            )
        },
    ) {
        TasksSummaryCard(
            stats = tasksStats,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 4.dp),
            expanded = summaryExpanded,
            onToggle = onSummaryToggle,
        )

        if (groups.isEmpty() && githubIssues.isEmpty()) {
            val emptyText = when (effectiveSpace) {
                SpaceSelection.Personal -> "No open tasks in Life."
                SpaceSelection.All -> "No open tasks."
                is SpaceSelection.Project -> state.selectedProject?.let { "No open tasks in ${it.title}." }
                    ?: "No open tasks."
            }
            Text(
                text = emptyText,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            )
        } else {
            groups.forEach { group ->
                SectionHeader(
                    title = group.title,
                    trailing = {
                        Text(
                            text = "${group.tasks.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (group.isOverdue) colors.warn else colors.muted,
                        )
                    },
                )
                group.tasks.forEach { task ->
                    val secondLine = buildTaskSecondLine(task, today, BangkokZone)
                    TaskListRow(
                        task = task,
                        spaceLabel = taskSpaceLabel(task, state.paraItems, effectiveSpace),
                        trailingBadge = null,
                        secondLine = secondLine,
                        onComplete = { onCompleteTask(task) },
                        onSelect = { onSelectTask(task) },
                    )
                }
            }

            if (githubIssues.isNotEmpty()) {
                SectionHeader(
                    title = "GITHUB ISSUES",
                    trailing = {
                        Text(
                            text = "${githubIssues.size}",
                            style = MaterialTheme.typography.labelMedium,
                            color = colors.muted,
                        )
                    },
                )
                githubIssues.forEach { issue ->
                    val secondLine = buildTaskSecondLine(issue, today, BangkokZone)
                    TaskListRow(
                        task = issue,
                        spaceLabel = taskSpaceLabel(issue, state.paraItems, effectiveSpace),
                        trailingBadge = issue.issueBadgeLabel(),
                        secondLine = secondLine,
                        onComplete = { onCompleteTask(issue) },
                        onSelect = { onSelectTask(issue) },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TaskListRow(
    task: TaskDto,
    spaceLabel: String?,
    trailingBadge: String?,
    secondLine: TaskSecondLine?,
    onComplete: () -> Unit,
    onSelect: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onSelect)
            .padding(start = 10.dp, end = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clickable(onClick = onComplete),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(18.dp)
                    .border(1.4.dp, colors.muted, CircleShape),
            )
        }
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(vertical = 11.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = task.title,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (secondLine != null) {
                Text(
                    text = secondLine.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (secondLine.isWarn) colors.warn else colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (!spaceLabel.isNullOrBlank() || !trailingBadge.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!spaceLabel.isNullOrBlank()) {
                    Text(
                        text = spaceLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.widthIn(max = 100.dp),
                    )
                }
                if (!trailingBadge.isNullOrBlank()) {
                    Text(
                        text = trailingBadge,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
    HairlineDivider()
}
