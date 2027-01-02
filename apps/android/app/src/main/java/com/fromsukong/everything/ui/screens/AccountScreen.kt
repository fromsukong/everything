package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightDeltaKg
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.domain.ActivityDisplayState
import com.fromsukong.everything.domain.BodyStats
import com.fromsukong.everything.domain.GoalsStats
import com.fromsukong.everything.domain.HabitsStats
import com.fromsukong.everything.domain.MoneyStats
import com.fromsukong.everything.domain.ScheduledStats
import com.fromsukong.everything.domain.TasksStats
import com.fromsukong.everything.domain.calendarsStatusLine
import com.fromsukong.everything.domain.computeBodyStats
import com.fromsukong.everything.domain.computeGoalsStats
import com.fromsukong.everything.domain.computeHabitsStats
import com.fromsukong.everything.domain.computeMoneyStats
import com.fromsukong.everything.domain.computeScheduledStats
import com.fromsukong.everything.domain.computeTasksStats
import com.fromsukong.everything.domain.healthConnectStatusLine
import com.fromsukong.everything.domain.notificationsStatusLine
import com.fromsukong.everything.domain.serverStatusLine
import com.fromsukong.everything.domain.shouldShowSyncSettings
import com.fromsukong.everything.domain.syncStatusLine
import com.fromsukong.everything.domain.trackingStatusLine
import com.fromsukong.everything.goals.GoalPace
import com.fromsukong.everything.goals.formatGoalPaceLabel
import com.fromsukong.everything.money.currentMonthKey
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import com.fromsukong.everything.ui.spaceColorFor
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.abs

private val AccountNumberFormat: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

@Composable
fun AccountScreen(
    state: MainUiState,
    onNavigate: (NavRoute) -> Unit,
    onOpenSettingsPage: (SettingsPage) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val today = state.todayBkk
    val stats = state.accountStats
    val isConfigured = state.config.isConfigured

    val scheduled = computeScheduledStats(
        today = today,
        blocks = state.blocks,
        events = state.calendarEvents,
        calendars = state.deviceCalendars,
        calendarSpaceMap = state.calendarSpaceIds,
        paraItems = state.paraItems,
        calendarPermissionGranted = state.calendarPermissionGranted,
        zone = BangkokZone,
    )
    val tasksSource = state.allTasks.ifEmpty { state.today?.topTasks.orEmpty() }
    val tasks = computeTasksStats(
        today = today,
        openTasksSource = tasksSource,
        doneTasksSource = stats.doneTasks,
        optimisticallyCompletedIds = state.optimisticallyCompletedIds,
        tasksLoaded = stats.tasksLoaded || state.today != null,
        doneTasksLoaded = stats.doneTasksLoaded,
        doneTasksError = stats.doneTasksError,
        isConfigured = isConfigured,
        zone = BangkokZone,
    )
    val habits = computeHabitsStats(
        habits = state.habits,
        loaded = stats.habitsLoaded,
        error = state.habitsError,
        isConfigured = isConfigured,
    )
    val goals = computeGoalsStats(
        goals = state.goals,
        loaded = stats.goalsLoaded,
        error = state.goalsError,
        isConfigured = isConfigured,
    )
    val body = computeBodyStats(
        today = today,
        health = state.today?.health,
        healthAvailability = state.healthAvailability,
        healthPermissions = state.healthPermissionState,
        activityAvailability = stats.activityAvailability,
        activityStepsAllowed = stats.activityStepsAllowed,
        activityWorkoutsAllowed = stats.activityWorkoutsAllowed,
        activitySnapshot = stats.activitySnapshot,
        activityLoaded = stats.activityLoaded,
        activityError = stats.activityError,
        isConfigured = isConfigured,
        zone = BangkokZone,
    )
    val expectedMonth = currentMonthKey(today)
    val currentMoneyMonth = stats.accountMoneyMonth?.takeIf { it.month == expectedMonth }
        ?: state.moneyMonth?.takeIf { it.month == expectedMonth }
    val money = computeMoneyStats(
        today = today,
        month = currentMoneyMonth,
        moneyError = stats.accountMoneyError ?: state.moneyError,
        contacts = state.moneyOwes.contacts,
        contactsError = state.moneyOwes.error,
        contactsLoaded = stats.contactsLoaded,
        isConfigured = isConfigured,
    )

    val showSync = shouldShowSyncSettings(
        deadOutboxCount = state.deadOutboxCount,
        authError = state.authError,
        lastSyncError = state.lastSyncError,
        isConfigured = isConfigured,
    )

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_account",
        header = { HeaderBar(leadingText = "Account") },
    ) {

        SectionHeader(title = "THIS WEEK")
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            ScheduledStatCard(
                stats = scheduled,
                onClick = { onNavigate(NavRoute.Time) },
            )
            TasksStatCard(
                stats = tasks,
                onClick = { onNavigate(NavRoute.Tasks) },
            )
            HabitsStatCard(
                stats = habits,
                onClick = { onNavigate(NavRoute.Habits) },
            )
            GoalsStatCard(
                stats = goals,
                onClick = { onNavigate(NavRoute.Goals) },
            )
            BodyStatCard(
                stats = body,
                onClick = { onNavigate(NavRoute.Body) },
            )
            MoneyStatCard(
                stats = money,
                onClick = { onNavigate(NavRoute.Money) },
            )
        }

        SectionHeader(title = "SETTINGS")
        HairlineDivider()
        SettingsListRow(
            title = "Server",
            status = serverStatusLine(isConfigured, state.authError, state.lastSyncError),
            isWarn = state.authError || !isConfigured,
            onClick = { onOpenSettingsPage(SettingsPage.SERVER) },
        )
        SettingsListRow(
            title = "Calendars",
            status = calendarsStatusLine(
                permissionGranted = state.calendarPermissionGranted,
                calendarCount = state.deviceCalendars.size,
                syncError = state.calendarSyncError,
            ),
            isWarn = !state.calendarSyncError.isNullOrBlank(),
            onClick = { onOpenSettingsPage(SettingsPage.CALENDARS) },
        )
        SettingsListRow(
            title = "Tracking",
            status = trackingStatusLine(state.trackingStatus),
            isWarn = false,
            onClick = { onOpenSettingsPage(SettingsPage.TRACKING) },
        )
        SettingsListRow(
            title = "Health Connect",
            status = healthConnectStatusLine(
                availability = state.healthAvailability,
                permissionState = state.healthPermissionState,
                lastError = state.lastHealthError,
            ),
            isWarn = !state.lastHealthError.isNullOrBlank(),
            onClick = { onOpenSettingsPage(SettingsPage.HEALTH_CONNECT) },
        )
        SettingsListRow(
            title = "Notifications",
            status = notificationsStatusLine(state.notificationPermissionGranted),
            isWarn = !state.notificationPermissionGranted,
            onClick = { onOpenSettingsPage(SettingsPage.NOTIFICATIONS) },
        )
        if (showSync) {
            SettingsListRow(
                title = "Sync",
                status = syncStatusLine(state.deadOutboxCount, state.authError),
                isWarn = true,
                onClick = { onOpenSettingsPage(SettingsPage.SYNC) },
            )
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun StatCard(
    title: String,
    trailing: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(colors.sheet)
            .border(1.dp, colors.line, shape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = colors.ink,
                maxLines = 1,
            )
            trailing?.invoke()
        }
        content()
    }
}

@Composable
private fun ScheduledStatCard(
    stats: ScheduledStats,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val trailing: (@Composable () -> Unit)? = when (stats) {
        is ScheduledStats.Ready -> {
            {
                Text(
                    text = "${formatDurationMinutes(stats.totalMinutes.toInt())} · ${formatDurationMinutes(stats.todayMinutes.toInt())} today",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    maxLines = 1,
                )
            }
        }
        is ScheduledStats.Unknown -> null
    }
    StatCard(title = "Scheduled", trailing = trailing, onClick = onClick) {
        when (stats) {
            is ScheduledStats.Unknown -> UnknownReasonText(stats.reason)
            is ScheduledStats.Ready -> {
                if (stats.spaces.isEmpty()) {
                    UnknownReasonText("Nothing scheduled this week")
                } else {
                    val maxMins = stats.spaces.maxOf { it.minutes }.coerceAtLeast(1L)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        stats.spaces.forEach { space ->
                            val barColor = space.colorProjectId?.let(::spaceColorFor) ?: colors.muted
                            val frac = (space.minutes.toFloat() / maxMins.toFloat()).coerceIn(0.06f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                    Text(
                                        text = formatDurationMinutes(space.minutes.toInt()),
                                        style = MaterialTheme.typography.labelMedium,
                                        color = colors.muted,
                                        maxLines = 1,
                                    )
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
private fun TasksStatCard(
    stats: TasksStats,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    StatCard(title = "Tasks", onClick = onClick) {
        when (stats) {
            is TasksStats.Unknown -> UnknownReasonText(stats.reason)
            is TasksStats.Ready -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCell(
                        label = "Done",
                        value = stats.doneThisWeek?.toString() ?: "—",
                        hint = stats.doneUnknownReason,
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "Open",
                        value = stats.open.toString(),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "Overdue",
                        value = stats.overdue.toString(),
                        valueColor = if (stats.overdue > 0) colors.danger else colors.ink,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}

@Composable
private fun HabitsStatCard(
    stats: HabitsStats,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    StatCard(title = "Habits", onClick = onClick) {
        when (stats) {
            is HabitsStats.Unknown -> UnknownReasonText(stats.reason)
            HabitsStats.Empty -> UnknownReasonText("No habits yet")
            is HabitsStats.Ready -> {
                val frac = if (stats.total > 0) (stats.doneToday.toFloat() / stats.total.toFloat()).coerceIn(0f, 1f) else 0f
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "${stats.doneToday} of ${stats.total} done today",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.ink,
                    )
                    if (stats.unknownToday > 0) {
                        Text(
                            text = "${stats.unknownToday} no data",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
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
private fun GoalsStatCard(
    stats: GoalsStats,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val trailing: (@Composable () -> Unit)? = when (stats) {
        is GoalsStats.Ready -> {
            {
                Text(
                    text = "${stats.onTrack} of ${stats.activeCount} on track",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    maxLines = 1,
                )
            }
        }
        else -> null
    }
    StatCard(title = "Goals", trailing = trailing, onClick = onClick) {
        when (stats) {
            is GoalsStats.Unknown -> UnknownReasonText(stats.reason)
            GoalsStats.Empty -> UnknownReasonText("No active goals")
            is GoalsStats.Ready -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    stats.preview.forEach { goal ->
                        val paceLabel = formatGoalPaceLabel(goal.progress.pace)
                        val paceColor = when (goal.progress.pace) {
                            GoalPace.ON_TRACK -> colors.success
                            GoalPace.BEHIND -> colors.warn
                            GoalPace.OVER -> colors.danger
                            else -> colors.muted
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = goal.title,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.ink,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f),
                            )
                            if (paceLabel.isNotEmpty()) {
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = paceLabel,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = paceColor,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun BodyStatCard(
    stats: BodyStats,
    onClick: () -> Unit,
) {
    val sleepValue = stats.sleepLastNightMinutes?.let { formatDurationMinutes(it) }
    val sleepHint = stats.sleepSevenDayAvgMinutes?.let { "Avg ${formatDurationMinutes(it)}" }
        ?: stats.sleepUnknownReason

    val weightValue = stats.latestWeightKg?.let { formatWeightKg(it) }
    val weightHint = stats.weightDelta30dKg?.let { "${formatWeightDeltaKg(it)} (30d)" }
        ?: stats.weightUnknownReason

    val (stepsValue, stepsHint, workoutsValue, workoutsHint) = when (val act = stats.activity) {
        is ActivityDisplayState.Unknown -> Quad(null, act.reason, null, act.reason)
        is ActivityDisplayState.Ready -> Quad(
            act.stepsToday?.let { AccountNumberFormat.format(it) },
            act.stepsSevenDayAvg?.let { "Avg ${AccountNumberFormat.format(it)}" } ?: act.stepsUnknownReason,
            act.workoutsThisWeek?.toString(),
            act.workoutsUnknownReason ?: "This week",
        )
    }

    StatCard(title = "Body", onClick = onClick) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricCell(
                label = "Sleep",
                value = sleepValue ?: "—",
                hint = sleepHint,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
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
            MetricCell(
                label = "Steps",
                value = stepsValue ?: "—",
                hint = stepsHint,
                modifier = Modifier.weight(1f),
            )
            MetricCell(
                label = "Workouts",
                value = workoutsValue ?: "—",
                hint = workoutsHint,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

@Composable
private fun MoneyStatCard(
    stats: MoneyStats,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    StatCard(title = "Money", onClick = onClick) {
        when (stats) {
            is MoneyStats.Unknown -> UnknownReasonText(stats.reason)
            is MoneyStats.Ready -> {
                val budgetValue: String
                val budgetHint: String?
                val budgetColor: Color
                if (stats.budgetSatang != null && stats.leftSatang != null) {
                    val over = stats.leftSatang < 0L
                    budgetValue = formatBaht(abs(stats.leftSatang))
                    budgetHint = if (over) "Over budget" else "Left of ${formatBaht(stats.budgetSatang)}"
                    budgetColor = if (over) colors.danger else colors.ink
                } else {
                    budgetValue = "—"
                    budgetHint = "No budget set"
                    budgetColor = colors.muted
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    MetricCell(
                        label = "Spent this month",
                        value = formatBaht(stats.spentSatang),
                        modifier = Modifier.weight(1f),
                    )
                    MetricCell(
                        label = "Budget",
                        value = budgetValue,
                        hint = budgetHint,
                        valueColor = budgetColor,
                        modifier = Modifier.weight(1f),
                    )
                }
                HairlineDivider()
                if (stats.owesUnknownReason != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Owed", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                        Text(stats.owesUnknownReason, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        MetricCell(
                            label = "Owed to you",
                            value = formatBaht(stats.owedToMeSatang ?: 0L),
                            modifier = Modifier.weight(1f),
                        )
                        MetricCell(
                            label = "You owe",
                            value = formatBaht(stats.iOweSatang ?: 0L),
                            valueColor = if ((stats.iOweSatang ?: 0L) > 0L) colors.danger else colors.ink,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun MetricCell(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    valueColor: Color = EverythingThemeTokens.colors.ink,
) {
    val colors = EverythingThemeTokens.colors
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = value,
            style = figureTextStyle(value, MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)),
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
private fun UnknownReasonText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = EverythingThemeTokens.colors.muted,
    )
}

@Composable
private fun SettingsListRow(
    title: String,
    status: String,
    isWarn: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = status,
                style = MaterialTheme.typography.bodySmall,
                color = if (isWarn) colors.warn else colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        ChevronRightGlyph(color = colors.muted)
    }
    HairlineDivider()
}

@Composable
private fun ChevronRightGlyph(
    color: Color,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier.size(width = 8.dp, height = 14.dp)) {
        val path = Path().apply {
            moveTo(size.width * 0.15f, size.height * 0.10f)
            lineTo(size.width * 0.85f, size.height * 0.50f)
            lineTo(size.width * 0.15f, size.height * 0.90f)
        }
        drawPath(
            path = path,
            color = color,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
        )
    }
}
