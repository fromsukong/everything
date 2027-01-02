package com.fromsukong.everything.ui.screens

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.issueBadgeLabel
import com.fromsukong.everything.domain.buildTaskSecondLine
import com.fromsukong.everything.domain.ensureContrast
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.domain.orderTasks
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.periods.computeProjectPeriodSummary
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.components.SpaceInitialBadge
import java.util.Locale

@Composable
fun ParaDetailScreen(
    item: ParaItemDto?,
    state: MainUiState,
    onBack: () -> Unit,
    onEdit: (ParaItemDto) -> Unit,
    onAddTask: (paraItemId: String) -> Unit,
    onCompleteTask: (TaskDto) -> Unit,
    onSelectTask: (TaskDto) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    if (item == null) {
        FixedHeaderScaffold(
            modifier = modifier,
            contentTestTag = "scroll_para_detail",
            header = { HeaderBar(leadingText = "Project", onBack = onBack) },
        ) {
            Text(
                text = "This item is no longer available.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 28.dp),
            )
        }
        return
    }

    val today = state.todayBkk
    val rawAccent = paraAccentArgbFor(item)
    val accentColor = Color(
        if (colors.isDark) ensureContrast(rawAccent, colors.bg.toArgb(), minRatio = 4.5) else rawAccent,
    )
    val thumbnailBytes = if (item.hasImage) state.paraThumbnails[item.id] else null
    val thumbnailBitmap = remember(thumbnailBytes) {
        thumbnailBytes?.let { bytes ->
            runCatching {
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    val period = computeProjectPeriodSummary(item.startDate, item.targetDate, today)

    val allForItem = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
        .filter { it.paraItemId == item.id && it.id !in state.optimisticallyCompletedIds }
    val ownTasks = orderTasks(allForItem.filterNot(::isTaskGitHubSynced), today, BangkokZone)
    val githubIssues = orderTasks(allForItem.filter(::isTaskGitHubSynced), today, BangkokZone)

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_para_detail",
        header = {
            HeaderBar(
                leadingText = item.title,
                onBack = onBack,
                onAdd = { onAddTask(item.id) },
                addContentDescription = "New task",
                trailing = {
                    Text(
                        text = "Edit",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(role = Role.Button) { onEdit(item) }
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                    )
                },
            )
        },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 6.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.sheet)
                    .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (thumbnailBitmap != null) {
                        Image(
                            bitmap = thumbnailBitmap,
                            contentDescription = item.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(9.dp)),
                        )
                    } else {
                        SpaceInitialBadge(
                            label = item.title,
                            color = accentColor,
                            size = 38.dp,
                        )
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.ink,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val typeLabel = item.type.replaceFirstChar { it.titlecase(Locale.US) }
                        val statusLabel = item.status.replaceFirstChar { it.titlecase(Locale.US) }
                        Text(
                            text = "$typeLabel · $statusLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                        )
                    }
                }

                HairlineDivider()

                if (period != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = period.rangeLabel,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            period.daysLeftLabel?.let { days ->
                                Text(
                                    text = days,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (period.overdue) colors.warn else colors.muted,
                                    maxLines = 1,
                                )
                            }
                        }
                        period.elapsedFraction?.let { frac ->
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(5.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(colors.line),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth(frac)
                                        .fillMaxHeight()
                                        .clip(RoundedCornerShape(999.dp))
                                        .background(if (period.overdue) colors.warn else accentColor),
                                )
                            }
                        }
                    }
                } else {
                    Text(
                        text = "No dates set · Tap Edit to add start and target dates",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.clickable(role = Role.Button) { onEdit(item) },
                    )
                }
            }
        }

        SectionHeader(
            title = "TASKS",
            trailing = if (ownTasks.isNotEmpty()) {
                {
                    Text(
                        text = "${ownTasks.size}",
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.muted,
                    )
                }
            } else {
                null
            },
        )
        if (ownTasks.isEmpty()) {
            Text(
                text = "No open tasks.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
            )
            HairlineDivider()
        } else {
            ownTasks.forEach { task ->
                TaskListRow(
                    task = task,
                    paraLabel = null,
                    trailingBadge = null,
                    secondLine = buildTaskSecondLine(task, today, BangkokZone),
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
                TaskListRow(
                    task = issue,
                    paraLabel = null,
                    trailingBadge = issue.issueBadgeLabel(),
                    secondLine = buildTaskSecondLine(issue, today, BangkokZone),
                    onComplete = { onCompleteTask(issue) },
                    onSelect = { onSelectTask(issue) },
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}
