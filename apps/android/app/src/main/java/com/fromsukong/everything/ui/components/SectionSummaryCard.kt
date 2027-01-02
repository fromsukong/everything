package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightDeltaKg
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.domain.ActivityDisplayState
import com.fromsukong.everything.domain.BodyStats
import com.fromsukong.everything.domain.HabitsStats
import com.fromsukong.everything.domain.ScheduledStats
import com.fromsukong.everything.domain.TasksStats
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.figureTextStyle
import com.fromsukong.everything.ui.spaceColorFor
import java.text.NumberFormat
import java.util.Locale

private val SummaryIntFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

@Composable
private fun SummaryCardShell(
    title: String,
    keyFigure: String,
    expanded: Boolean,
    onToggle: (Boolean) -> Unit,
    headerTag: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag(headerTag)
                .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                .clickable(role = Role.Button) { onToggle(!expanded) }
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = keyFigure,
                    style = figureTextStyle(
                        keyFigure,
                        MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    ),
                    color = colors.ink,
                    maxLines = 1,
                )
                ChevronDownGlyph(
                    color = colors.muted,
                    modifier = Modifier.graphicsLayer { rotationZ = if (expanded) 180f else 0f },
                )
            }
        }
        if (expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun SummaryMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    valueColor: Color = EverythingThemeTokens.colors.ink,
) {
    val colors = EverythingThemeTokens.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(1.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = figureTextStyle(value, MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)),
            color = valueColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (!hint.isNullOrBlank()) {
            Text(
                text = hint,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
fun TimeSummaryCard(
    stats: ScheduledStats,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val keyFigure = (stats as? ScheduledStats.Ready)
        ?.let { formatDurationMinutes(it.totalMinutes.toInt()) }
        ?: "—"
    SummaryCardShell(
        title = "This week",
        keyFigure = keyFigure,
        expanded = expanded,
        onToggle = onToggle,
        headerTag = "summary_card_time",
        modifier = modifier,
    ) {
        when (stats) {
            is ScheduledStats.Unknown -> Text(
                text = stats.reason,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            is ScheduledStats.Ready -> {
                Text(
                    text = "${formatDurationMinutes(stats.totalMinutes.toInt())} · ${formatDurationMinutes(stats.todayMinutes.toInt())} today",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.ink,
                    maxLines = 1,
                )
                if (stats.spaces.isEmpty()) {
                    Text(
                        text = "Nothing scheduled this week",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                    )
                } else {
                    val maxMins = stats.spaces.maxOf { it.minutes }.coerceAtLeast(1L)
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        stats.spaces.forEach { space ->
                            val barColor = space.colorProjectId?.let(::spaceColorFor) ?: colors.muted
                            val frac = (space.minutes.toFloat() / maxMins.toFloat()).coerceIn(0.06f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = space.label,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.ink,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    val timeText = if (space.todayMinutes > 0L) {
                                        "${formatDurationMinutes(space.minutes.toInt())} · ${formatDurationMinutes(space.todayMinutes.toInt())} today"
                                    } else {
                                        formatDurationMinutes(space.minutes.toInt())
                                    }
                                    Text(
                                        text = timeText,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.muted,
                                        maxLines = 1,
                                    )
                                }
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
                                            .height(5.dp)
                                            .clip(RoundedCornerShape(999.dp))
                                            .background(barColor),
                                    )
                                }
                            }
                        }
                    }
                }
                if (stats.calendarAccessOff) {
                    Text(
                        text = "Calendar access off · blocks only",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                    )
                }
            }
        }
    }
}

@Composable
fun TasksSummaryCard(
    stats: TasksStats,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val keyFigure = (stats as? TasksStats.Ready)?.let { "${it.open} open" } ?: "—"
    SummaryCardShell(
        title = "This week",
        keyFigure = keyFigure,
        expanded = expanded,
        onToggle = onToggle,
        headerTag = "summary_card_tasks",
        modifier = modifier,
    ) {
        when (stats) {
            is TasksStats.Unknown -> Text(
                text = stats.reason,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            is TasksStats.Ready -> Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SummaryMetric(
                    label = "Done",
                    value = stats.doneThisWeek?.toString() ?: "—",
                    hint = stats.doneUnknownReason,
                    modifier = Modifier.weight(1f),
                )
                SummaryMetric(
                    label = "Open",
                    value = stats.open.toString(),
                    modifier = Modifier.weight(1f),
                )
                SummaryMetric(
                    label = "Overdue",
                    value = stats.overdue.toString(),
                    valueColor = if (stats.overdue > 0) colors.danger else colors.ink,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun HabitsSummaryCard(
    stats: HabitsStats,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val keyFigure = (stats as? HabitsStats.Ready)?.let { "${it.doneToday} of ${it.total}" } ?: "—"
    SummaryCardShell(
        title = "Done today",
        keyFigure = keyFigure,
        expanded = expanded,
        onToggle = onToggle,
        headerTag = "summary_card_habits",
        modifier = modifier,
    ) {
        when (stats) {
            is HabitsStats.Unknown -> Text(
                text = stats.reason,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            HabitsStats.Empty -> Text(
                text = "No habits yet",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            is HabitsStats.Ready -> {
                val frac = if (stats.total > 0) (stats.doneToday.toFloat() / stats.total.toFloat()).coerceIn(0f, 1f) else 0f
                val figure = "${stats.doneToday} of ${stats.total}"
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = figure,
                        style = figureTextStyle(figure, MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold)),
                        color = colors.ink,
                        maxLines = 1,
                    )
                    if (stats.unknownToday > 0) {
                        Text(
                            text = "${stats.unknownToday} no data",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                            maxLines = 1,
                        )
                    }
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
                            .fillMaxWidth(frac)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.accent),
                    )
                }
            }
        }
    }
}

@Composable
fun BodySummaryCard(
    stats: BodyStats,
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onToggle: (Boolean) -> Unit = {},
) {
    val sleepValue = stats.sleepLastNightMinutes?.let { formatDurationMinutes(it) }
    val sleepHint = stats.sleepSevenDayAvgMinutes?.let { "Avg ${formatDurationMinutes(it)}" }
        ?: stats.sleepUnknownReason

    val weightValue = stats.latestWeightKg?.let { formatWeightKg(it) }
    val weightHint = stats.weightDelta30dKg?.let { "${formatWeightDeltaKg(it)} (30d)" }
        ?: stats.weightUnknownReason

    val (stepsValue, stepsHint, workoutsValue, workoutsHint) = when (val act = stats.activity) {
        is ActivityDisplayState.Unknown -> BodyQuad(null, act.reason, null, act.reason)
        is ActivityDisplayState.Ready -> BodyQuad(
            act.stepsToday?.let { SummaryIntFormat.format(it) },
            act.stepsSevenDayAvg?.let { "Avg ${SummaryIntFormat.format(it)}" } ?: act.stepsUnknownReason,
            act.workoutsThisWeek?.toString(),
            act.workoutsUnknownReason ?: "This week",
        )
    }

    SummaryCardShell(
        title = "Summary",
        keyFigure = sleepValue ?: "—",
        expanded = expanded,
        onToggle = onToggle,
        headerTag = "summary_card_body",
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SummaryMetric(
                label = "Sleep",
                value = sleepValue ?: "—",
                hint = sleepHint,
                modifier = Modifier.weight(1f),
            )
            SummaryMetric(
                label = "Weight",
                value = weightValue ?: "—",
                hint = weightHint,
                modifier = Modifier.weight(1f),
            )
        }
        HairlineDivider()
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SummaryMetric(
                label = "Steps",
                value = stepsValue ?: "—",
                hint = stepsHint,
                modifier = Modifier.weight(1f),
            )
            SummaryMetric(
                label = "Workouts",
                value = workoutsValue ?: "—",
                hint = workoutsHint,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private data class BodyQuad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)
