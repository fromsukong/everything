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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.computeHabitsStats
import com.fromsukong.everything.habits.HabitDayDto
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.habits.buildHabitWeeks
import com.fromsukong.everything.habits.formatHabitDetailLine
import com.fromsukong.everything.habits.formatHabitStreak
import com.fromsukong.everything.habits.formatHabitTodayLabel
import com.fromsukong.everything.habits.formatHabitWeekSummary
import com.fromsukong.everything.habits.habitKindLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HabitsSummaryCard
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar

@Composable
fun HabitsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onNewHabit: () -> Unit,
    onEditHabit: (HabitProgressDto) -> Unit,
    onLinkTag: (HabitProgressDto) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
    summaryExpanded: Boolean = false,
    onSummaryToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val habitsStats = computeHabitsStats(
        habits = state.habits,
        loaded = state.accountStats.habitsLoaded,
        error = state.habitsError,
        isConfigured = state.config.isConfigured,
    )
    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_habits",
        header = {
            HeaderBar(
                leadingText = "Habits",
                onBack = onBack,
                onAdd = onNewHabit,
                addContentDescription = "New habit",
            )
        },
    ) {
        HabitsSummaryCard(
            stats = habitsStats,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 4.dp),
            expanded = summaryExpanded,
            onToggle = onSummaryToggle,
        )

        Text(
            text = "Habits are tracked from NFC tags, workouts, sleep, and steps. Nothing is ticked by hand.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )

        if (!state.habitsError.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = state.habitsError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(onClick = onRefresh),
                )
            }
        }

        if (state.habits.isEmpty() && !state.habitsLoading && state.habitsError.isNullOrBlank()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "No habits yet",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                )
                Text(
                    text = "Add a habit measured by an NFC tag, workout time, sleep, or daily steps.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Text(
                    text = "Create your first habit",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(onClick = onNewHabit).padding(vertical = 4.dp),
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                state.habits.forEach { habit ->
                    HabitCard(
                        habit = habit,
                        onEdit = { onEditHabit(habit) },
                        onLinkTag = { onLinkTag(habit) },
                    )
                }
            }
        }

        if (state.habits.isNotEmpty()) {
            HabitLegendRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
            )
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun HabitCard(
    habit: HabitProgressDto,
    onEdit: () -> Unit,
    onLinkTag: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    val weeks = buildHabitWeeks(habit.days, weekCount = 5)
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
                    text = habit.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = "${habitKindLabel(habit.kind)} · ${formatHabitDetailLine(habit)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = formatHabitWeekSummary(habit.weekDone, habit.perWeek),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
            )
            Text(
                text = formatHabitStreak(habit.streak, habit.streakUnit),
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }

        if (weeks.isNotEmpty()) {
            HabitFiveWeekGrid(weeks = weeks)
        }

        HairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (habit.kind == HabitKind.NFC) {
                Text(
                    text = "Link a tag",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier.clickable(role = Role.Button, onClick = onLinkTag).padding(vertical = 2.dp),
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

@Composable
private fun HabitFiveWeekGrid(
    weeks: List<List<HabitDayDto?>>,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        weeks.forEach { row ->
            Row(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                row.forEach { day ->
                    HabitDayCell(day = day)
                }
            }
        }
    }
}

@Composable
private fun HabitDayCell(day: HabitDayDto?) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(4.dp)
    if (day == null) {
        Box(modifier = Modifier.size(16.dp))
        return
    }
    when (day.state) {
        HabitDayState.DONE -> Box(
            modifier = Modifier
                .size(16.dp)
                .clip(shape)
                .background(colors.success),
        )
        HabitDayState.MISSED -> Box(
            modifier = Modifier
                .size(16.dp)
                .clip(shape)
                .background(colors.warn.copy(alpha = 0.28f))
                .border(1.dp, colors.warn.copy(alpha = 0.65f), shape),
        )
        HabitDayState.PENDING -> Box(
            modifier = Modifier
                .size(16.dp)
                .clip(shape)
                .background(colors.accentSoft)
                .border(1.dp, colors.accent.copy(alpha = 0.7f), shape),
        )
        HabitDayState.UNKNOWN -> Box(
            modifier = Modifier
                .size(16.dp)
                .clip(shape)
                .background(colors.line.copy(alpha = 0.7f)),
        )
        else -> Box(
            modifier = Modifier
                .size(16.dp)
                .alpha(0.3f)
                .clip(shape)
                .border(1.dp, colors.line, shape),
        )
    }
}

@Composable
private fun HabitLegendRow(modifier: Modifier = Modifier) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LegendSwatch(color = colors.success, label = "Done")
        LegendSwatch(color = colors.warn.copy(alpha = 0.5f), label = "Missed")
        LegendSwatch(color = colors.accentSoft, border = colors.accent.copy(alpha = 0.7f), label = "Pending")
        LegendSwatch(color = colors.line.copy(alpha = 0.7f), label = "No data")
    }
}

@Composable
private fun LegendSwatch(
    color: Color,
    label: String,
    border: Color? = null,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(3.dp)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(shape)
                .background(color)
                .then(if (border != null) Modifier.border(1.dp, border, shape) else Modifier),
        )
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = colors.muted)
    }
}
