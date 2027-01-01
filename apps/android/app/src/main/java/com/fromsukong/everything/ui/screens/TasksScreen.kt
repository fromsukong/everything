package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.fromsukong.everything.domain.filterTasksBySpace
import com.fromsukong.everything.domain.groupTasksForTab
import com.fromsukong.everything.domain.parseTaskDueDate
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.format.DateTimeFormatter
import java.util.Locale

private val DueShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)

@Composable
fun TasksScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit,
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val visibleTasks = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
        .filterNot { it.id in state.optimisticallyCompletedIds }
    val groups = groupTasksForTab(
        tasks = filterTasksBySpace(visibleTasks, state.selectedSpaceId),
        today = today,
        zone = BangkokZone,
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(colors.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        HeaderBar(
            leadingText = "Tasks",
            selectedSpace = state.selectedSpace,
            onOpenSpaces = onOpenSpaces,
        )

        if (groups.isEmpty()) {
            Text(
                text = if (state.selectedSpace != null) {
                    "No open tasks in ${state.selectedSpace?.title}."
                } else {
                    "No open tasks."
                },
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
                    val due = parseTaskDueDate(task.dueDate, BangkokZone)
                    val metaLabel = when {
                        due != null && due.isBefore(today) -> due.format(DueShortFormatter)
                        due != null && due == today -> "today"
                        due != null -> due.format(DueShortFormatter)
                        else -> task.issueBadgeLabel()
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelectTask(task) }
                            .padding(start = 10.dp, end = 20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clickable { onCompleteTask(task) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .border(1.4.dp, colors.muted, CircleShape),
                            )
                        }
                        Text(
                            text = task.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .weight(1f)
                                .padding(vertical = 12.dp),
                        )
                        if (!metaLabel.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(10.dp))
                            Text(
                                text = metaLabel,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (group.isOverdue) colors.warn else colors.muted,
                                maxLines = 1,
                            )
                        }
                    }
                    HairlineDivider()
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
