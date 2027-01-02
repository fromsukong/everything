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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.domain.buildMinuteWheelItems
import com.fromsukong.everything.domain.formatTwoDigitWheelValue
import com.fromsukong.everything.para.ParaColorSwatches
import com.fromsukong.everything.routines.DefaultRoutineColorHex
import com.fromsukong.everything.routines.PutRoutineRequest
import com.fromsukong.everything.routines.ROUTINE_DAY_MINUTES
import com.fromsukong.everything.routines.ROUTINE_MAX_TITLE_CHARS
import com.fromsukong.everything.routines.RoutineWeekdayLabels
import com.fromsukong.everything.routines.formatRoutineTime
import com.fromsukong.everything.routines.normalizeRoutineColorHex
import com.fromsukong.everything.routines.parseRoutineEndMinutes
import com.fromsukong.everything.routines.parseRoutineStartMinutes
import com.fromsukong.everything.routines.routineCrossesMidnight
import com.fromsukong.everything.routines.validateRoutineDraft
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.RoutineSheetState

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoutineSheetContent(
    sheet: RoutineSheetState,
    onSave: (PutRoutineRequest) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing
    val isEditing = existing != null

    var title by remember(sheet.id) { mutableStateOf(existing?.title.orEmpty()) }
    var colorHex by remember(sheet.id) {
        mutableStateOf(normalizeRoutineColorHex(existing?.color ?: DefaultRoutineColorHex))
    }
    var selectedDays by remember(sheet.id) {
        mutableStateOf(existing?.days?.filter { it in 1..7 }?.toSet() ?: setOf(1, 2, 3, 4, 5))
    }
    var startTime by remember(sheet.id) {
        mutableStateOf(existing?.startTime ?: "09:00")
    }
    var endTime by remember(sheet.id) {
        mutableStateOf(existing?.endTime ?: "12:00")
    }
    var showStartPicker by remember(sheet.id) { mutableStateOf(false) }
    var showEndPicker by remember(sheet.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(sheet.id) { mutableStateOf(false) }

    val validationError = validateRoutineDraft(title, colorHex, selectedDays, startTime, endTime)
    val crossesMidnight = routineCrossesMidnight(startTime, endTime)
    val canSave = !sheet.saving && validationError == null

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = if (isEditing) "EDIT ROUTINE" else "NEW ROUTINE",
                style = MaterialTheme.typography.labelSmall,
                color = colors.muted,
            )

            BasicTextField(
                value = title,
                onValueChange = { if (it.length <= ROUTINE_MAX_TITLE_CHARS) title = it },
                textStyle = MaterialTheme.typography.titleLarge.copy(color = colors.ink),
                cursorBrush = SolidColor(colors.accent),
                decorationBox = { inner ->
                    Box(modifier = Modifier.fillMaxWidth()) {
                        if (title.isEmpty()) {
                            Text(
                                text = "Routine name",
                                style = MaterialTheme.typography.titleLarge,
                                color = colors.muted,
                            )
                        }
                        inner()
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("routine_title_input")
                    .sheetTextInput(),
            )

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("COLOUR", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ParaColorSwatches.forEach { swatch ->
                        val active = colorHex.equals(swatch.hex, ignoreCase = true)
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .testTag("routine_color_${swatch.name.lowercase()}")
                                .clip(CircleShape)
                                .background(Color(swatch.argb))
                                .border(
                                    width = if (active) 2.5.dp else 0.dp,
                                    color = if (active) colors.ink else Color.Transparent,
                                    shape = CircleShape,
                                )
                                .semantics {
                                    contentDescription = swatch.name
                                    selected = active
                                }
                                .clickable(role = Role.RadioButton) { colorHex = swatch.hex },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (active) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(colors.sheet),
                                )
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("DAYS", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    RoutineWeekdayLabels.forEach { (dayNum, label) ->
                        val active = dayNum in selectedDays
                        TaskMetaChip(
                            label = label,
                            active = active,
                            onClick = {
                                selectedDays = if (active) {
                                    selectedDays - dayNum
                                } else {
                                    selectedDays + dayNum
                                }
                            },
                            modifier = Modifier
                                .testTag("routine_day_$dayNum")
                                .semantics { selected = active },
                        )
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("TIME", style = MaterialTheme.typography.labelSmall, color = colors.muted)
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    TaskMetaChip(
                        label = startTime,
                        active = true,
                        onClick = { showStartPicker = true },
                        modifier = Modifier
                            .testTag("routine_start_time")
                            .semantics { contentDescription = "Start time $startTime" },
                    )
                    Text(
                        text = "\u2013",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.muted,
                    )
                    TaskMetaChip(
                        label = endTime,
                        active = true,
                        onClick = { showEndPicker = true },
                        modifier = Modifier
                            .testTag("routine_end_time")
                            .semantics { contentDescription = "End time $endTime" },
                    )
                    if (crossesMidnight) {
                        Text(
                            text = "next day",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.muted,
                        )
                    }
                }
            }

            val displayError = sheet.error ?: if (title.isNotEmpty() || selectedDays.isEmpty()) validationError else null
            if (!displayError.isNullOrBlank()) {
                Text(
                    text = displayError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                )
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        HairlineDivider()
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (isEditing) {
                Text(
                    text = "Delete",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.danger,
                    modifier = Modifier
                        .testTag("routine_delete")
                        .clickable(enabled = !sheet.saving) { showDeleteConfirm = true }
                        .padding(horizontal = 8.dp, vertical = 8.dp),
                )
            } else {
                Spacer(modifier = Modifier.width(1.dp))
            }
            Text(
                text = if (sheet.saving) "Saving…" else "Save",
                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                color = if (canSave) colors.accent else colors.muted,
                modifier = Modifier
                    .testTag("routine_save")
                    .clickable(enabled = canSave) {
                        onSave(
                            PutRoutineRequest(
                                title = title.trim(),
                                color = colorHex,
                                days = selectedDays.sorted(),
                                startTime = startTime,
                                endTime = endTime,
                            ),
                        )
                    }
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }

    if (showStartPicker) {
        RoutineTimeWheelDialog(
            title = "Start time",
            initialMinutes = parseRoutineStartMinutes(startTime) ?: 9 * 60,
            allow24 = false,
            onDismiss = { showStartPicker = false },
            onConfirm = { minutes ->
                startTime = formatRoutineTime(minutes, allow24 = false)
                showStartPicker = false
            },
        )
    }

    if (showEndPicker) {
        RoutineTimeWheelDialog(
            title = "End time",
            initialMinutes = parseRoutineEndMinutes(endTime) ?: 12 * 60,
            allow24 = true,
            onDismiss = { showEndPicker = false },
            onConfirm = { minutes ->
                endTime = formatRoutineTime(minutes, allow24 = true)
                showEndPicker = false
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            containerColor = colors.sheet,
            titleContentColor = colors.ink,
            title = { Text("Delete routine?", style = MaterialTheme.typography.titleMedium) },
            text = {
                Text(
                    "Its weekly band will be removed from the day view.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.muted,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete()
                    },
                ) {
                    Text("Delete", color = colors.danger, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) {
                    Text("Cancel", color = colors.muted)
                }
            },
        )
    }
}

@Composable
private fun RoutineTimeWheelDialog(
    title: String,
    initialMinutes: Int,
    allow24: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val maxHour = if (allow24) 24 else 23
    val hourItems = remember(allow24) { (0..maxHour).toList() }
    val safeInitial = initialMinutes.coerceIn(0, if (allow24) ROUTINE_DAY_MINUTES else ROUTINE_DAY_MINUTES - 1)
    val initHour = safeInitial / 60
    val initMin = safeInitial % 60
    val baseMinuteItems = remember(initMin) { buildMinuteWheelItems(initMin) }

    var selectedHourIdx by remember(safeInitial) { mutableIntStateOf(initHour.coerceIn(0, hourItems.lastIndex)) }
    var selectedMinuteIdx by remember(safeInitial, baseMinuteItems) {
        mutableIntStateOf(baseMinuteItems.indexOf(initMin).coerceAtLeast(0))
    }

    val currentHour = hourItems[selectedHourIdx.coerceIn(0, hourItems.lastIndex)]
    val minuteItems = if (allow24 && currentHour == 24) listOf(0) else baseMinuteItems
    val safeMinIdx = selectedMinuteIdx.coerceIn(0, minuteItems.lastIndex)
    val currentMinute = minuteItems[safeMinIdx]
    val totalMinutes = if (allow24 && currentHour == 24) ROUTINE_DAY_MINUTES else currentHour * 60 + currentMinute
    val formatted = formatRoutineTime(totalMinutes, allow24 = allow24)

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.sheet,
        titleContentColor = colors.ink,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(text = title, style = MaterialTheme.typography.titleMedium)
                Text(
                    text = formatted,
                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                    color = colors.accent,
                )
            }
        },
        text = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                NumberWheelColumn(
                    items = hourItems,
                    selectedIndex = selectedHourIdx,
                    label = "Hour",
                    format = ::formatTwoDigitWheelValue,
                    onSelectedIndex = { nextIdx ->
                        selectedHourIdx = nextIdx
                        if (allow24 && hourItems[nextIdx] == 24) {
                            selectedMinuteIdx = 0
                        }
                    },
                    modifier = Modifier.width(88.dp),
                )
                Text(
                    text = ":",
                    style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                    color = colors.ink,
                    modifier = Modifier.padding(horizontal = 10.dp),
                )
                NumberWheelColumn(
                    items = minuteItems,
                    selectedIndex = safeMinIdx,
                    label = "Minute",
                    format = ::formatTwoDigitWheelValue,
                    onSelectedIndex = { selectedMinuteIdx = it },
                    modifier = Modifier.width(88.dp),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(totalMinutes) }) {
                Text("OK", color = colors.accent, fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel", color = colors.muted)
            }
        },
    )
}
