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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.domain.LENGTH_STEP_MINUTES
import com.fromsukong.everything.domain.MAX_LENGTH_MINUTES
import com.fromsukong.everything.domain.MIN_LENGTH_MINUTES
import com.fromsukong.everything.domain.QUICK_LENGTH_OPTIONS
import com.fromsukong.everything.domain.clampLengthMinutes
import com.fromsukong.everything.domain.formatEndTimeHint
import com.fromsukong.everything.domain.isQuickLengthPreset
import com.fromsukong.everything.domain.parseRawLengthMinutes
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
    hoursText: String,
    minutesText: String,
    onSelectPreset: (Int) -> Unit,
    onToggleCustom: () -> Unit,
    onHoursChange: (String) -> Unit,
    onMinutesChange: (String) -> Unit,
    onStep: (Int) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val safeMinutes = clampLengthMinutes(durationMinutes)
    val isPreset = isQuickLengthPreset(safeMinutes)
    val customLabel = if (!isPreset) formatDurationMinutes(safeMinutes) else "Custom"
    val rawMinutes = parseRawLengthMinutes(hoursText, minutesText)
    val canDecrease = (rawMinutes ?: safeMinutes) > MIN_LENGTH_MINUTES
    val canIncrease = (rawMinutes ?: safeMinutes) < MAX_LENGTH_MINUTES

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
                    LengthNumberField(
                        value = hoursText,
                        unit = "h",
                        description = "Hours",
                        onValueChange = onHoursChange,
                        modifier = Modifier.weight(1f),
                    )
                    LengthNumberField(
                        value = minutesText,
                        unit = "min",
                        description = "Minutes",
                        onValueChange = onMinutesChange,
                        modifier = Modifier.weight(1f),
                    )
                    LengthStepButton(
                        symbol = "+",
                        description = "Increase length by 15 minutes",
                        enabled = canIncrease,
                        onClick = { onStep(LENGTH_STEP_MINUTES) },
                    )
                }
                val limitNote = when {
                    rawMinutes != null && rawMinutes < MIN_LENGTH_MINUTES -> "Minimum 15 min (saved as 15 min)"
                    rawMinutes != null && rawMinutes > MAX_LENGTH_MINUTES -> "Maximum 24 h (saved as 24 h)"
                    else -> "15 min to 24 h \u00B7 \u2212/+ steps 15 min"
                }
                Text(
                    text = limitNote,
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

@Composable
private fun LengthNumberField(
    value: String,
    unit: String,
    description: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .height(40.dp)
            .clip(shape)
            .border(1.dp, colors.line, shape)
            .background(colors.sheet)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = colors.ink,
                textAlign = TextAlign.End,
                fontWeight = FontWeight.Medium,
            ),
            cursorBrush = SolidColor(colors.accent),
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = description },
            decorationBox = { inner ->
                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) {
                        Text(
                            text = "0",
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.muted.copy(alpha = 0.6f),
                            textAlign = TextAlign.End,
                        )
                    }
                    inner()
                }
            },
        )
        Text(
            text = unit,
            style = MaterialTheme.typography.labelMedium,
            color = colors.muted,
        )
    }
}
