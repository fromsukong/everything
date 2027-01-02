package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.periods.ByWhenOption
import com.fromsukong.everything.periods.applyByWhenOption
import com.fromsukong.everything.periods.detectByWhenOption
import com.fromsukong.everything.periods.formatPeriodEndDate
import com.fromsukong.everything.periods.nextQuarterOf
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate

/**
 * Shared `"By when"` target-date chooser used by Goal and Project sheets.
 * Choosing Next quarter also updates `startDate` to that quarter's start.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ByWhenChooser(
    startDate: String?,
    targetDate: String?,
    periods: LifePeriodsDto?,
    today: LocalDate,
    onChange: (startDate: String?, targetDate: String?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val nextQuarter = remember(periods) { nextQuarterOf(periods) }
    val selectedOption = remember(startDate, targetDate, periods) {
        detectByWhenOption(startDate, targetDate, periods)
    }
    var showDatePicker by remember { mutableStateOf(false) }

    val customDateLabel = if (selectedOption == ByWhenOption.PICK_DATE && !targetDate.isNullOrBlank()) {
        "Pick a date · ${formatPeriodEndDate(targetDate, today.year)}"
    } else {
        "Pick a date"
    }

    Column(modifier = modifier.fillMaxWidth().padding(top = 12.dp)) {
        Text("BY WHEN", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (periods != null) {
                ByWhenChip(
                    label = "This quarter · ${formatPeriodEndDate(periods.current.end, today.year)}",
                    selected = selectedOption == ByWhenOption.THIS_QUARTER,
                    onClick = {
                        val next = applyByWhenOption(ByWhenOption.THIS_QUARTER, startDate, periods, today)
                        onChange(next.startDate, next.targetDate)
                    },
                )
                if (nextQuarter != null) {
                    ByWhenChip(
                        label = "Next quarter · ${formatPeriodEndDate(nextQuarter.end, today.year)}",
                        selected = selectedOption == ByWhenOption.NEXT_QUARTER,
                        onClick = {
                            val next = applyByWhenOption(ByWhenOption.NEXT_QUARTER, startDate, periods, today)
                            onChange(next.startDate, next.targetDate)
                        },
                    )
                }
                ByWhenChip(
                    label = "This year of yours · ${formatPeriodEndDate(periods.year.end, today.year)}",
                    selected = selectedOption == ByWhenOption.THIS_YEAR,
                    onClick = {
                        val next = applyByWhenOption(ByWhenOption.THIS_YEAR, startDate, periods, today)
                        onChange(next.startDate, next.targetDate)
                    },
                )
            }
            ByWhenChip(
                label = customDateLabel,
                selected = selectedOption == ByWhenOption.PICK_DATE,
                onClick = { showDatePicker = true },
            )
            ByWhenChip(
                label = "No date",
                selected = selectedOption == ByWhenOption.NO_DATE,
                onClick = {
                    val next = applyByWhenOption(ByWhenOption.NO_DATE, startDate, periods, today)
                    onChange(next.startDate, next.targetDate)
                },
            )
        }
        if (periods == null) {
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Add your birth date in Account to use your quarters.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }

    if (showDatePicker) {
        val initial = parseIsoDateOrNull(targetDate) ?: today
        MondayFirstDatePickerDialog(
            initialDate = initial,
            onDismiss = { showDatePicker = false },
            onConfirm = { picked ->
                showDatePicker = false
                onChange(startDate, picked.toString())
            },
            onClear = if (!targetDate.isNullOrBlank()) {
                {
                    showDatePicker = false
                    onChange(startDate, null)
                }
            } else {
                null
            },
        )
    }
}

@Composable
private fun ByWhenChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.accentSoft else colors.bg)
            .border(1.dp, if (selected) colors.accent else colors.line, shape)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = if (selected) colors.accent else colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}
