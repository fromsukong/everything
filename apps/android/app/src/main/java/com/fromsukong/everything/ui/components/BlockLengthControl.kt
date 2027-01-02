package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.domain.LENGTH_STEP_MINUTES
import com.fromsukong.everything.domain.MAX_LENGTH_MINUTES
import com.fromsukong.everything.domain.MIN_LENGTH_MINUTES
import com.fromsukong.everything.domain.QUICK_LENGTH_OPTIONS
import com.fromsukong.everything.domain.buildMinuteWheelItems
import com.fromsukong.everything.domain.clampDurationWheelSelection
import com.fromsukong.everything.domain.clampLengthMinutes
import com.fromsukong.everything.domain.formatEndTimeHint
import com.fromsukong.everything.domain.formatTwoDigitWheelValue
import com.fromsukong.everything.domain.isQuickLengthPreset
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate
import java.time.LocalTime

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun BlockLengthSection(
    date: LocalDate,
    startTime: LocalTime,
    durationMinutes: Int,
    customExpanded: Boolean,
    onSelectPreset: (Int) -> Unit,
    onToggleCustom: () -> Unit,
    onDurationChange: (Int) -> Unit,
    onStep: (Int) -> Unit,
    preservedOffStepMinute: Int? = null,
) {
    val colors = EverythingThemeTokens.colors
    val safeMinutes = clampLengthMinutes(durationMinutes)
    val isPreset = isQuickLengthPreset(safeMinutes)
    val customLabel = if (!isPreset) formatDurationMinutes(safeMinutes) else "Custom"
    val canDecrease = safeMinutes > MIN_LENGTH_MINUTES
    val canIncrease = safeMinutes < MAX_LENGTH_MINUTES

    val curHours = (safeMinutes / 60).coerceIn(0, 24)
    val curMinutes = safeMinutes % 60
    val hourItems = remember { (0..24).toList() }
    val minuteItems = remember(curMinutes, preservedOffStepMinute) {
        val base = buildMinuteWheelItems(curMinutes)
        if (preservedOffStepMinute != null && preservedOffStepMinute in 0..59 && preservedOffStepMinute !in base) {
            (base + preservedOffStepMinute).sorted()
        } else {
            base
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("LENGTH", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            QUICK_LENGTH_OPTIONS.forEach { (value, text) ->
                TaskMetaChip(
                    label = text,
                    active = !customExpanded && safeMinutes == value,
                    onClick = { onSelectPreset(value) },
                )
            }
            TaskMetaChip(
                label = customLabel,
                active = customExpanded || !isPreset,
                onClick = onToggleCustom,
            )
        }

        if (customExpanded) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .border(1.dp, colors.line, RoundedCornerShape(12.dp))
                    .background(colors.bg.copy(alpha = 0.35f))
                    .padding(horizontal = 10.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    LengthStepButton(
                        symbol = "\u2212",
                        description = "Decrease length by 15 minutes",
                        enabled = canDecrease,
                        onClick = { onStep(-LENGTH_STEP_MINUTES) },
                    )
                    NumberWheelColumn(
                        items = hourItems,
                        selectedIndex = hourItems.indexOf(curHours).coerceAtLeast(0),
                        label = "Hours",
                        unit = "h",
                        format = { it.toString() },
                        onSelectedIndex = { idx ->
                            val nextHours = hourItems[idx]
                            val (h, m) = clampDurationWheelSelection(nextHours, curMinutes)
                            onDurationChange(h * 60 + m)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    NumberWheelColumn(
                        items = minuteItems,
                        selectedIndex = minuteItems.indexOf(curMinutes).coerceAtLeast(0),
                        label = "Minutes",
                        unit = "min",
                        format = ::formatTwoDigitWheelValue,
                        onSelectedIndex = { idx ->
                            val nextMinutes = minuteItems[idx]
                            val (h, m) = clampDurationWheelSelection(curHours, nextMinutes)
                            onDurationChange(h * 60 + m)
                        },
                        modifier = Modifier.weight(1f),
                    )
                    LengthStepButton(
                        symbol = "+",
                        description = "Increase length by 15 minutes",
                        enabled = canIncrease,
                        onClick = { onStep(LENGTH_STEP_MINUTES) },
                    )
                }
                Text(
                    text = "15 min to 24 h \u00B7 \u2212/+ steps 15 min",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }
        }

        Text(
            text = formatEndTimeHint(date, startTime, safeMinutes),
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
        )
    }
}

@Composable
private fun LengthStepButton(
    symbol: String,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier = Modifier
            .width(40.dp)
            .height(40.dp)
            .clip(shape)
            .border(1.dp, colors.line, shape)
            .background(if (enabled) colors.sheet else colors.bg.copy(alpha = 0.5f))
            .semantics { contentDescription = description }
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Medium),
            color = if (enabled) colors.ink else colors.muted.copy(alpha = 0.5f),
        )
    }
}
