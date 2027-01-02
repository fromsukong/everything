package com.fromsukong.everything.ui.components

import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.formatDisplayDate
import com.fromsukong.everything.domain.localDateToUtcMidnightMillis
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.domain.utcMidnightMillisToLocalDate
import com.fromsukong.everything.money.formatBirthdayDisplay
import com.fromsukong.everything.money.parseContactBirthday
import com.fromsukong.everything.money.resolveBirthdayForYear
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate
import java.util.Locale

/**
 * Material3 `DatePickerDialog` configured with `en-GB` locale so the week always starts on Monday.
 * Converts between [LocalDate] and UTC midnight epoch millis to avoid timezone off-by-one shifts.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MondayFirstDatePickerDialog(
    initialDate: LocalDate,
    onDismiss: () -> Unit,
    onConfirm: (LocalDate) -> Unit,
    onClear: (() -> Unit)? = null,
    minDate: LocalDate? = null,
) {
    val colors = EverythingThemeTokens.colors
    val baseConfig = LocalConfiguration.current
    val mondayConfig = remember(baseConfig) {
        Configuration(baseConfig).apply { setLocale(Locale.UK) }
    }

    CompositionLocalProvider(LocalConfiguration provides mondayConfig) {
        val initialMillis = remember(initialDate) {
            localDateToUtcMidnightMillis(initialDate)
        }
        val minMillis = remember(minDate) {
            minDate?.let(::localDateToUtcMidnightMillis)
        }
        val selectableDates = remember(minDate, minMillis) {
            object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean =
                    minMillis == null || utcTimeMillis >= minMillis

                override fun isSelectableYear(year: Int): Boolean =
                    minDate == null || year >= minDate.year
            }
        }
        val state = rememberDatePickerState(
            initialSelectedDateMillis = if (minMillis != null && initialMillis < minMillis) minMillis else initialMillis,
            selectableDates = selectableDates,
        )
        DatePickerDialog(
            onDismissRequest = onDismiss,
            confirmButton = {
                TextButton(
                    onClick = {
                        val millis = state.selectedDateMillis
                        if (millis != null) {
                            val picked = utcMidnightMillisToLocalDate(millis)
                            val clamped = if (minDate != null && picked.isBefore(minDate)) minDate else picked
                            onConfirm(clamped)
                        } else {
                            onDismiss()
                        }
                    },
                ) {
                    Text("OK")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (onClear != null) {
                        TextButton(onClick = onClear) {
                            Text("Clear", color = colors.muted)
                        }
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                }
            },
        ) {
            DatePicker(state = state)
        }
    }
}

/**
 * Clickable form field that displays a date as `"31 Mar 2027"` (or `"Not set"` when optional
 * and empty) and opens [MondayFirstDatePickerDialog]. Includes a Clear button when optional.
 */
@Composable
fun DateSelectorField(
    label: String,
    selectedIso: String?,
    today: LocalDate,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    optional: Boolean = false,
) {
    val colors = EverythingThemeTokens.colors
    var showDialog by remember { mutableStateOf(false) }

    val parsed = parseIsoDateOrNull(selectedIso)
    val display = parsed?.let(::formatDisplayDate)
    val shape = RoundedCornerShape(6.dp)
    val a11yText = if (display != null) "$label: $display" else "$label: Not set"

    Column(modifier = modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .border(1.dp, colors.line, shape)
                .background(colors.sheet)
                .clickable(role = Role.Button) { showDialog = true }
                .semantics { contentDescription = a11yText }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = display ?: "Not set",
                style = MaterialTheme.typography.bodyLarge,
                color = if (display != null) colors.ink else colors.muted,
            )
            if (optional && parsed != null) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { onSelect(null) }
                        .semantics { contentDescription = "Clear $label" }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            } else {
                Text(
                    text = "Pick",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                )
            }
        }
    }

    if (showDialog) {
        MondayFirstDatePickerDialog(
            initialDate = parsed ?: today,
            onDismiss = { showDialog = false },
            onConfirm = { picked ->
                onSelect(picked.toString())
                showDialog = false
            },
            onClear = if (optional && parsed != null) {
                {
                    onSelect(null)
                    showDialog = false
                }
            } else {
                null
            },
        )
    }
}

/**
 * Clickable birthday field accepting `YYYY-MM-DD` or `MM-DD`. Shows the friendly day/month
 * display and opens the existing Monday-first date picker.
 */
@Composable
fun BirthdaySelectorField(
    selectedValue: String?,
    today: LocalDate,
    onSelect: (String?) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Birthday",
) {
    val colors = EverythingThemeTokens.colors
    var showDialog by remember { mutableStateOf(false) }

    val parsed = parseContactBirthday(selectedValue)
    val display = formatBirthdayDisplay(selectedValue)
    val shape = RoundedCornerShape(6.dp)
    val a11yText = if (display != null) "$label: $display" else "$label: Not set"

    Column(modifier = modifier.fillMaxWidth().padding(top = 6.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
            modifier = Modifier.padding(start = 4.dp, bottom = 3.dp),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .border(1.dp, colors.line, shape)
                .background(colors.sheet)
                .clickable(role = Role.Button) { showDialog = true }
                .semantics { contentDescription = a11yText }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = display ?: "Not set",
                style = MaterialTheme.typography.bodyLarge,
                color = if (display != null) colors.ink else colors.muted,
            )
            if (parsed != null) {
                Text(
                    text = "Clear",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(role = Role.Button) { onSelect(null) }
                        .semantics { contentDescription = "Clear $label" }
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            } else {
                Text(
                    text = "Pick",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.accent,
                )
            }
        }
    }

    if (showDialog) {
        val initialDate = parsed?.let { info ->
            resolveBirthdayForYear(info.month, info.day, info.year ?: today.year)
        } ?: today
        MondayFirstDatePickerDialog(
            initialDate = initialDate,
            onDismiss = { showDialog = false },
            onConfirm = { picked ->
                onSelect(picked.toString())
                showDialog = false
            },
            onClear = if (parsed != null) {
                {
                    onSelect(null)
                    showDialog = false
                }
            } else {
                null
            },
        )
    }
}
