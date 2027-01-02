package com.fromsukong.everything.ui.screens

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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.goals.GOALS_SERVER_MISSING_MESSAGE
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalPace
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.formatGoalAsOf
import com.fromsukong.everything.goals.formatGoalPaceLabel
import com.fromsukong.everything.goals.formatGoalPrimaryLine
import com.fromsukong.everything.goals.formatGoalTargetDate
import com.fromsukong.everything.goals.formatStepDueDate
import com.fromsukong.everything.goals.isStepOverdue
import com.fromsukong.everything.goals.onTrackSummary
import com.fromsukong.everything.goals.splitGoalsThisYearAndLongTerm
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.CheckGlyph
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.LocalDate

@Composable
fun GoalsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onEditPurpose: () -> Unit = {},
    onNewGoal: () -> Unit,
    onEditGoal: (GoalDto) -> Unit,
    onToggleStep: (GoalDto, String) -> Unit,
    onDropGoal: (GoalDto) -> Unit,
    onReopenGoal: (GoalDto) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val periods = state.profile?.periods
    val split = splitGoalsThisYearAndLongTerm(state.goals, periods, today)
    val (onTrackCount, activeCount) = onTrackSummary(state.goals)
    val finishedGoals = state.goals.filter { it.status != GoalStatus.ACTIVE }
    val serverMissing = state.goalsError == GOALS_SERVER_MISSING_MESSAGE

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_goals",
        header = {
            HeaderBar(
                leadingText = "Purpose",
                onBack = onBack,
                onAdd = if (!serverMissing) onNewGoal else null,
                addContentDescription = "New goal",
            )
        },
    ) {
        if (state.profileSupported) {
            LifePurposeCard(
                purpose = state.profile?.purpose,
                onClick = onEditPurpose,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .padding(top = 8.dp, bottom = 6.dp),
            )
        }

        if (!state.goalsError.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = if (serverMissing) 32.dp else 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = state.goalsError,
                    style = if (serverMissing) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                )
                if (serverMissing) {
                    Text(
                        text = "This version of the app uses the new goals API. Once the server is updated, your goals will appear here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                    )
                }
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(onClick = onRefresh).padding(vertical = 4.dp),
                )
            }
        }

        if (!serverMissing && state.goals.isEmpty() && !state.goalsLoading && state.goalsError.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("No goals yet", style = MaterialTheme.typography.titleMedium, color = colors.ink)
                Text(
                    text = "Track a target weight, savings, spending limit, habit, or something you want to achieve.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Text(
                    text = "Create your first goal",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(onClick = onNewGoal).padding(vertical = 4.dp),
                )
            }
        }

        if (!serverMissing && (activeCount > 0 || state.goals.isNotEmpty())) {
            SectionHeader(
                title = "This year",
                trailing = if (activeCount > 0) {
                    {
                        Text(
                            text = "$onTrackCount of $activeCount on track",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                        )
                    }
                } else {
                    null
                },
            )
            if (split.thisYearGroups.isEmpty()) {
                Text(
                    text = "No goals this year yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            } else {
                split.thisYearGroups.forEach { group ->
                    GoalGroupHeader(title = group.title, trailing = group.trailing)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        group.goals.forEach { goal ->
                            GoalCard(
                                goal = goal,
                                today = today,
                                onEdit = { onEditGoal(goal) },
                                onToggleStep = { stepId -> onToggleStep(goal, stepId) },
                                onDrop = { onDropGoal(goal) },
                                onReopen = { onReopenGoal(goal) },
                            )
                        }
                    }
                }
            }

            SectionHeader(title = "Long term")
            if (split.longTermGoals.isEmpty()) {
                Text(
                    text = "No long-term goals yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    split.longTermGoals.forEach { goal ->
                        GoalCard(
                            goal = goal,
                            today = today,
                            onEdit = { onEditGoal(goal) },
                            onToggleStep = { stepId -> onToggleStep(goal, stepId) },
                            onDrop = { onDropGoal(goal) },
                            onReopen = { onReopenGoal(goal) },
                        )
                    }
                }
            }
        }

        if (finishedGoals.isNotEmpty()) {
            SectionHeader(title = "DONE & DROPPED")
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                finishedGoals.forEach { goal ->
                    GoalCard(
                        goal = goal,
                        today = today,
                        onEdit = { onEditGoal(goal) },
                        onToggleStep = { stepId -> onToggleStep(goal, stepId) },
                        onDrop = { onDropGoal(goal) },
                        onReopen = { onReopenGoal(goal) },
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun LifePurposeCard(
    purpose: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val clean = purpose?.trim()?.takeIf { it.isNotEmpty() }
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("life_purpose_card")
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "LIFE PURPOSE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )
            Text(
                text = if (clean != null) "Edit" else "Add",
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
            )
        }
        Text(
            text = clean ?: "Write a few lines on what matters most to you.",
            style = MaterialTheme.typography.bodyLarge,
            color = if (clean != null) colors.ink else colors.muted,
            maxLines = 10,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun GoalGroupHeader(
    title: String,
    trailing: String?,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 14.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(end = 8.dp),
        )
        if (!trailing.isNullOrBlank()) {
            Text(
                text = trailing,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GoalCard(
    goal: GoalDto,
    today: LocalDate,
    onEdit: () -> Unit,
    onToggleStep: (String) -> Unit,
    onDrop: () -> Unit,
    onReopen: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val isActive = goal.status == GoalStatus.ACTIVE
    val paceLabel = if (isActive) {
        formatGoalPaceLabel(goal.progress.pace)
    } else if (goal.status == GoalStatus.DONE) {
        "Done"
    } else {
        "Dropped"
    }
    val paceColor = when {
        !isActive && goal.status == GoalStatus.DONE -> colors.success
        !isActive -> colors.muted
        goal.progress.pace == GoalPace.ON_TRACK -> colors.success
        goal.progress.pace == GoalPace.BEHIND -> colors.warn
        goal.progress.pace == GoalPace.OVER -> colors.danger
        else -> colors.muted
    }
    val paceBg = when {
        !isActive && goal.status == GoalStatus.DONE -> colors.successSoft
        !isActive -> colors.softFill
        goal.progress.pace == GoalPace.ON_TRACK -> colors.successSoft
        goal.progress.pace == GoalPace.BEHIND -> colors.warnSoft
        goal.progress.pace == GoalPace.OVER -> colors.dangerSoft
        else -> colors.softFill
    }
    val metaParts = listOfNotNull(
        formatGoalTargetDate(goal.targetDate),
        formatGoalAsOf(goal.progress.asOf),
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    text = goal.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (isActive) colors.ink else colors.muted,
                    textDecoration = if (goal.status == GoalStatus.DROPPED) TextDecoration.LineThrough else TextDecoration.None,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = formatGoalPrimaryLine(goal),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (isActive) colors.ink else colors.muted,
                )
            }
            if (paceLabel.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .background(paceBg)
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = paceLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = paceColor,
                    )
                }
            }
        }

        goal.progress.percent?.let { pct ->
            val clamped = pct.coerceIn(0, 100) / 100f
            val barColor = when (goal.progress.pace) {
                GoalPace.OVER -> colors.danger
                GoalPace.BEHIND -> colors.warn
                else -> colors.success
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(999.dp))
                    .background(colors.line),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(clamped)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(999.dp))
                        .background(barColor),
                )
            }
        }

        if (metaParts.isNotEmpty()) {
            Text(
                text = metaParts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }

        if (!goal.note.isNullOrBlank()) {
            Text(
                text = goal.note,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }

        if (goal.steps.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                goal.steps.forEach { step ->
                    val stepDateLabel = formatStepDueDate(step.dueDate, today)
                    val stepOverdue = isActive && isStepOverdue(step, today)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(enabled = isActive, role = Role.Checkbox) {
                                onToggleStep(step.id)
                            }
                            .padding(vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(18.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (step.done) colors.accent else colors.bg)
                                .border(1.4.dp, if (step.done) colors.accent else colors.muted, RoundedCornerShape(6.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (step.done) {
                                CheckGlyph(color = colors.onAccent, modifier = Modifier.size(11.dp))
                            }
                        }
                        Text(
                            text = step.title,
                            style = MaterialTheme.typography.bodyMedium,
                            color = if (step.done) colors.muted else colors.ink,
                            textDecoration = if (step.done) TextDecoration.LineThrough else TextDecoration.None,
                            modifier = Modifier.weight(1f),
                        )
                        if (stepDateLabel != null) {
                            Text(
                                text = stepDateLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (stepOverdue) colors.warn else colors.muted,
                                maxLines = 1,
                            )
                        }
                    }
                }
            }
        }

        HairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isActive) {
                Text(
                    text = "Drop",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.muted,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onDrop).padding(vertical = 2.dp),
                )
            } else if (goal.status == GoalStatus.DROPPED) {
                Text(
                    text = "Reopen",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onReopen).padding(vertical = 2.dp),
                )
            }
            Spacer(modifier = Modifier.weight(1f))
            Text(
                text = "Edit",
                style = MaterialTheme.typography.labelLarge,
                color = colors.muted,
                modifier = Modifier.clickable(role = Role.Button, onClick = onEdit).padding(vertical = 2.dp),
            )
        }
    }
}
