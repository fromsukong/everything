package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.formatRelativeDateLabel
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate
import java.time.LocalTime
import java.util.Locale

@Composable
fun TaskMetaChip(
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    showChevron: Boolean = false,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = modifier
            .clip(shape)
            .background(if (active) colors.accentSoft else Color.Transparent)
            .then(if (active) Modifier else Modifier.border(1.dp, colors.line, shape))
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (leading != null) {
            leading()
            Spacer(modifier = Modifier.width(6.dp))
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (active) colors.accent else colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (showChevron) {
            Spacer(modifier = Modifier.width(5.dp))
            ChevronDownGlyph(color = if (active) colors.accent else colors.muted)
        }
    }
}

@Composable
fun DateChipPicker(
    prefix: String,
    selectedIso: String?,
    today: LocalDate,
    onSelect: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var showMenu by remember { mutableStateOf(false) }
    var showDateDialog by remember { mutableStateOf(false) }

    val parsed = parseIsoDateOrNull(selectedIso)
    val label = if (parsed != null) {
        "$prefix: ${formatRelativeDateLabel(parsed, today)}"
    } else {
        prefix
    }

    Box {
        TaskMetaChip(
            label = label,
            active = parsed != null,
            showChevron = true,
            onClick = { showMenu = true },
        )
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = colors.sheet,
        ) {
            DropdownMenuItem(
                text = { Text("Today", color = colors.ink) },
                onClick = {
                    onSelect(today.toString())
                    showMenu = false
                },
            )
            DropdownMenuItem(
                text = { Text("Tomorrow", color = colors.ink) },
                onClick = {
                    onSelect(today.plusDays(1).toString())
                    showMenu = false
                },
            )
            DropdownMenuItem(
                text = { Text("Pick date…", color = colors.ink) },
                onClick = {
                    showMenu = false
                    showDateDialog = true
                },
            )
            if (parsed != null) {
                DropdownMenuItem(
                    text = { Text("Clear", color = colors.muted) },
                    onClick = {
                        onSelect(null)
                        showMenu = false
                    },
                )
            }
        }
    }

    if (showDateDialog) {
        MondayFirstDatePickerDialog(
            initialDate = parsed ?: today,
            onDismiss = { showDateDialog = false },
            onConfirm = { picked ->
                onSelect(picked.toString())
                showDateDialog = false
            },
            onClear = if (parsed != null) {
                {
                    onSelect(null)
                    showDateDialog = false
                }
            } else {
                null
            },
        )
    }
}

@Composable
fun TimeChipPicker(
    selectedTime: String?,
    onSelect: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var showMenu by remember { mutableStateOf(false) }
    var showTimeDialog by remember { mutableStateOf(false) }
    val label = selectedTime?.takeIf { it.isNotBlank() } ?: "Remind time"

    val initialTime = remember(selectedTime) {
        val parts = selectedTime?.split(":")
        val h = parts?.getOrNull(0)?.toIntOrNull()?.coerceIn(0, 23) ?: 20
        val m = parts?.getOrNull(1)?.toIntOrNull()?.coerceIn(0, 59) ?: 0
        LocalTime.of(h, m)
    }

    Box {
        TaskMetaChip(
            label = label,
            active = !selectedTime.isNullOrBlank(),
            showChevron = !selectedTime.isNullOrBlank(),
            onClick = {
                if (selectedTime.isNullOrBlank()) {
                    showTimeDialog = true
                } else {
                    showMenu = true
                }
            },
        )
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = colors.sheet,
        ) {
            DropdownMenuItem(
                text = { Text("Change time…", color = colors.ink) },
                onClick = {
                    showMenu = false
                    showTimeDialog = true
                },
            )
            DropdownMenuItem(
                text = { Text("Clear (default 20:00)", color = colors.muted) },
                onClick = {
                    showMenu = false
                    onSelect(null)
                },
            )
        }
    }

    if (showTimeDialog) {
        Time24WheelDialog(
            title = "Reminder time",
            initialTime = initialTime,
            onDismiss = { showTimeDialog = false },
            onConfirm = { picked ->
                onSelect(String.format(Locale.US, "%02d:%02d", picked.hour, picked.minute))
                showTimeDialog = false
            },
            onClear = if (!selectedTime.isNullOrBlank()) {
                {
                    onSelect(null)
                    showTimeDialog = false
                }
            } else {
                null
            },
        )
    }
}

@Composable
fun RepeatChipPicker(
    selectedRepeat: String?,
    onSelect: (String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var showMenu by remember { mutableStateOf(false) }
    val label = when (selectedRepeat?.lowercase(Locale.US)) {
        "daily" -> "Daily"
        "weekly" -> "Weekly"
        "monthly" -> "Monthly"
        else -> "Repeat"
    }

    Box {
        TaskMetaChip(
            label = label,
            active = !selectedRepeat.isNullOrBlank(),
            showChevron = true,
            onClick = { showMenu = true },
        )
        DropdownMenu(
            expanded = showMenu,
            onDismissRequest = { showMenu = false },
            containerColor = colors.sheet,
        ) {
            listOf(
                null to "Off",
                "daily" to "Daily",
                "weekly" to "Weekly",
                "monthly" to "Monthly",
            ).forEach { (value, text) ->
                DropdownMenuItem(
                    text = {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(text, color = if (value == selectedRepeat) colors.accent else colors.ink)
                        }
                    },
                    onClick = {
                        onSelect(value)
                        showMenu = false
                    },
                )
            }
        }
    }
}
