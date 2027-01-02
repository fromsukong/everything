package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.TaskSecondLine
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.computeTasksStats
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.domain.groupTasksForTab
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.domain.taskParaLabel
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceDot
import com.fromsukong.everything.ui.components.TasksSummaryCard

const val TASKS_CHIP_ROW_TAG = "tasks_filter_chip_row"
const val TASKS_CHIP_TAG_PREFIX = "tasks_filter_chip_"

@Composable
fun TasksScreen(
    state: MainUiState,
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onAddTask: ((paraItemId: String?) -> Unit)? = null,
    summaryExpanded: Boolean = false,
    onSummaryToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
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
    // GitHub issues appear ONLY on the project page, never in Tasks or Home.
    val ownOpenTasks = rawTasksSource
        .filterNot { it.id in state.optimisticallyCompletedIds || isTaskGitHubSynced(it) }

    val openParaIds = ownOpenTasks
        .mapNotNull { it.paraItemId?.trim()?.takeIf(String::isNotEmpty) }
        .toSet()
    val chipItems = state.paraItems
        .filter { it.id in openParaIds }
        .sortedBy { it.title.lowercase() }

    var selectedParaId by rememberSaveable { mutableStateOf<String?>(null) }
    val effectiveFilterId = selectedParaId?.takeIf { id -> chipItems.any { it.id == id } }

    val visibleTasks = if (effectiveFilterId == null) {
        ownOpenTasks
    } else {
        ownOpenTasks.filter { it.paraItemId == effectiveFilterId }
    }
    val groups = groupTasksForTab(
        tasks = visibleTasks,
        today = today,
        zone = BangkokZone,
    )

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_tasks",
        header = {
            HeaderBar(
                leadingText = "Tasks",
                onBack = onBack,
                onAdd = onAddTask?.let { callback -> { callback(effectiveFilterId) } },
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

        if (chipItems.isNotEmpty()) {
            TasksFilterChipRow(
                items = chipItems,
                selectedParaId = effectiveFilterId,
                onSelect = { selectedParaId = it },
                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp),
            )
        }

        if (groups.isEmpty()) {
            Text(
                text = "No open tasks.",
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
                        paraLabel = taskParaLabel(task, state.paraItems, hideParaId = effectiveFilterId),
                        trailingBadge = null,
                        secondLine = secondLine,
                        onComplete = { onCompleteTask(task) },
                        onSelect = { onSelectTask(task) },
                    )
                }
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun TasksFilterChipRow(
    items: List<ParaItemDto>,
    selectedParaId: String?,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val bgArgb = colors.bg.toArgb()
    Row(
        modifier = modifier
            .fillMaxWidth()
            .testTag(TASKS_CHIP_ROW_TAG)
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        TasksFilterChip(
            label = "All",
            accentColor = colors.accent,
            dotColor = null,
            isSelected = selectedParaId == null,
            tag = "${TASKS_CHIP_TAG_PREFIX}all",
            onClick = { onSelect(null) },
        )
        items.forEach { item ->
            val rawAccent = paraAccentArgbFor(item)
            val accentColor = Color(
                if (colors.isDark) ensureContrast(rawAccent, bgArgb, minRatio = 4.5) else rawAccent,
            )
            TasksFilterChip(
                label = item.title,
                accentColor = accentColor,
                dotColor = accentColor,
                isSelected = selectedParaId == item.id,
                tag = "$TASKS_CHIP_TAG_PREFIX${item.id}",
                onClick = { onSelect(item.id) },
            )
        }
    }
}

@Composable
private fun TasksFilterChip(
    label: String,
    accentColor: Color,
    dotColor: Color?,
    isSelected: Boolean,
    tag: String,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    val bg = if (isSelected) accentColor.copy(alpha = 0.14f) else colors.sheet
    val borderColor = if (isSelected) accentColor else colors.line
    val textColor = if (isSelected) accentColor else colors.ink

    Row(
        modifier = Modifier
            .testTag(tag)
            .clip(shape)
            .background(bg)
            .border(1.dp, borderColor, shape)
            .semantics { selected = isSelected }
            .clickable(role = Role.Tab, onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (dotColor != null) {
            SpaceDot(color = dotColor, size = 7.dp)
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = textColor,
            maxLines = 1,
            softWrap = false,
        )
    }
}

@Composable
internal fun TaskListRow(
    task: TaskDto,
    paraLabel: String?,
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
        if (!paraLabel.isNullOrBlank() || !trailingBadge.isNullOrBlank()) {
            Spacer(modifier = Modifier.width(10.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (!paraLabel.isNullOrBlank()) {
                    Text(
                        text = paraLabel,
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
