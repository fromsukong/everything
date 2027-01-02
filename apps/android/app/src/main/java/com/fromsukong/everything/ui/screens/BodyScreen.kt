package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.domain.computeBodyStats
import com.fromsukong.everything.domain.formatNapBadge
import com.fromsukong.everything.domain.parseWeightLocalDay
import com.fromsukong.everything.domain.sleepPillHeightFraction
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.BodySummaryCard
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.format.DateTimeFormatter
import java.util.Locale

private val ShortDayFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE d MMM", Locale.US)

@Composable
fun BodyScreen(
    state: MainUiState,
    onLogWeight: (String) -> Boolean,
    onRequestHealthPermissions: () -> Unit,
    onOpenHealthSettings: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
    onAddWeight: (() -> Unit)? = null,
    summaryExpanded: Boolean = false,
    onSummaryToggle: (Boolean) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val health = state.today?.health
    val stats = state.accountStats
    val bodyStats = computeBodyStats(
        today = state.todayBkk,
        health = health,
        healthAvailability = state.healthAvailability,
        healthPermissions = state.healthPermissionState,
        activityAvailability = stats.activityAvailability,
        activityStepsAllowed = stats.activityStepsAllowed,
        activityWorkoutsAllowed = stats.activityWorkoutsAllowed,
        activitySnapshot = stats.activitySnapshot,
        activityLoaded = stats.activityLoaded,
        activityError = stats.activityError,
        isConfigured = state.config.isConfigured,
        zone = BangkokZone,
    )
    val targetSleep = health?.targetSleepMinutes?.takeIf { it > 0 } ?: 480
    val nights = health?.sleepNights.orEmpty().take(14)
    val weights = health?.weightHistory.orEmpty().take(14)
    var weightInput by remember { mutableStateOf("") }

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_body",
        header = {
            HeaderBar(
                leadingText = "Body",
                onBack = onBack,
                onAdd = onAddWeight,
                addContentDescription = "Log weight",
            )
        },
    ) {
        BodySummaryCard(
            stats = bodyStats,
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .padding(top = 8.dp, bottom = 4.dp),
            expanded = summaryExpanded,
            onToggle = onSummaryToggle,
        )

        if (!state.lastHealthError.isNullOrBlank()) {
            Text(
                text = state.lastHealthError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            )
            HairlineDivider()
        }

        if (state.healthAvailability != HealthAvailability.UNAVAILABLE && !state.healthPermissionsGranted) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (state.healthAvailability == HealthAvailability.UPDATE_REQUIRED) {
                            onOpenHealthSettings()
                        } else {
                            onRequestHealthPermissions()
                        }
                    }
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "Health Connect access off",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
                Text(
                    text = if (state.healthAvailability == HealthAvailability.UPDATE_REQUIRED) "Open" else "Allow",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
            }
            HairlineDivider()
        }

        SectionHeader(title = "LOG WEIGHT")
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicTextField(
                value = weightInput,
                onValueChange = { weightInput = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Decimal,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { if (onLogWeight(weightInput)) weightInput = "" },
                ),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (weightInput.isEmpty()) {
                            Text(
                                text = "kg (e.g. 71.8)",
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.muted,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "Log",
                style = MaterialTheme.typography.labelLarge,
                color = if (weightInput.isNotBlank()) colors.accent else colors.muted,
                modifier = Modifier
                    .clickable(enabled = weightInput.isNotBlank()) {
                        if (onLogWeight(weightInput)) weightInput = ""
                    }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
        HairlineDivider()

        SectionHeader(title = "LAST 14 NIGHTS")
        if (nights.isEmpty()) {
            Text(
                text = "No sleep entries yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
            HairlineDivider()
        } else {
            nights.forEach { night ->
                val frac = sleepPillHeightFraction(night.durationMinutes, targetSleep)
                val nap = formatNapBadge(night.napMinutes)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = night.sleepDate.ifBlank { "—" },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.width(96.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = formatDurationMinutes(night.durationMinutes),
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                        )
                        if (nap != null) {
                            Text(
                                text = nap,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.muted,
                            )
                        }
                    }
                    Box(
                        modifier = Modifier
                            .width(72.dp)
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(colors.line),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .height(6.dp)
                                .alpha(if (night.durationMinutes >= targetSleep) 1f else 0.55f)
                                .clip(RoundedCornerShape(999.dp))
                                .background(colors.accent),
                        )
                    }
                }
                HairlineDivider()
            }
        }

        SectionHeader(title = "WEIGHT")
        if (weights.isEmpty()) {
            Text(
                text = "No weight entries yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
            HairlineDivider()
        } else {
            weights.forEachIndexed { idx, entry ->
                val dayLabel = parseWeightLocalDay(entry, BangkokZone)?.format(ShortDayFormatter)
                    ?: entry.measuredAt.take(10)
                val prev = weights.getOrNull(idx + 1)
                val deltaText = prev?.let {
                    val d = entry.valueNum - it.valueNum
                    val sign = if (d > 0.0) "+" else ""
                    String.format(Locale.US, "%s%.1f", sign, d)
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = dayLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = formatWeightKg(entry.valueNum),
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.ink,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = deltaText ?: "",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        modifier = Modifier.width(42.dp),
                    )
                }
                HairlineDivider()
            }
        }
        Spacer(modifier = Modifier.height(24.dp))
    }
}
