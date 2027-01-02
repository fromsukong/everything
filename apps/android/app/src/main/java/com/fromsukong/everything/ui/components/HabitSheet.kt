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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitParams
import com.fromsukong.everything.habits.PutHabitRequest
import com.fromsukong.everything.habits.habitKindLabel
import com.fromsukong.everything.habits.parsedParams
import com.fromsukong.everything.habits.validateBedBefore
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.HabitSheetState

private val HabitKinds = listOf(HabitKind.NFC, HabitKind.WORKOUT, HabitKind.SLEEP, HabitKind.STEPS)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HabitSheetContent(
    sheet: HabitSheetState,
    onSave: (PutHabitRequest) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing
    val initialParams = existing?.parsedParams()

    var name by remember(sheet.id) { mutableStateOf(existing?.name.orEmpty()) }
    var kind by remember(sheet.id) { mutableStateOf(existing?.kind ?: HabitKind.NFC) }
    var perWeek by remember(sheet.id) { mutableIntStateOf((existing?.perWeek ?: 7).coerceIn(1, 7)) }
    var tagIds by remember(sheet.id) {
        mutableStateOf((initialParams as? HabitParams.Nfc)?.tagIds.orEmpty())
    }
    var minMinutes by remember(sheet.id) {
        mutableStateOf(((initialParams as? HabitParams.Workout)?.minMinutes ?: 30).toString())
    }
    var minHours by remember(sheet.id) {
        mutableStateOf(((initialParams as? HabitParams.Sleep)?.minHours ?: 7.5).toString())
    }
    var bedBefore by remember(sheet.id) {
        mutableStateOf((initialParams as? HabitParams.Sleep)?.bedBefore.orEmpty())
    }
    var minSteps by remember(sheet.id) {
        mutableStateOf(((initialParams as? HabitParams.Steps)?.minSteps ?: 8000).toString())
    }
    var localError by remember(sheet.id) { mutableStateOf<String?>(null) }
    var confirmDelete by remember(sheet.id) { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (existing == null) "New habit" else "Edit habit",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))

        HabitOutlinedField(
            value = name,
            onValueChange = { name = it; localError = null },
            label = "Name",
            placeholder = "Sunscreen, Guitar practice, Walk",
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text("MEASURED BY", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HabitKinds.forEach { k ->
                val selected = kind == k
                val shape = RoundedCornerShape(999.dp)
                Box(
                    modifier = Modifier
                        .clip(shape)
                        .background(if (selected) colors.accentSoft else colors.bg)
                        .border(1.dp, if (selected) colors.accent else colors.line, shape)
                        .clickable(role = Role.RadioButton) {
                            kind = k
                            localError = null
                        }
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                ) {
                    Text(
                        text = habitKindLabel(k),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) colors.accent else colors.ink,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        Text("DAYS PER WEEK", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            (1..7).forEach { count ->
                val selected = perWeek == count
                val shape = RoundedCornerShape(10.dp)
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(shape)
                        .background(if (selected) colors.accent else colors.bg)
                        .border(1.dp, if (selected) colors.accent else colors.line, shape)
                        .clickable(role = Role.RadioButton) { perWeek = count }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = count.toString(),
                        style = MaterialTheme.typography.labelLarge,
                        color = if (selected) colors.bg else colors.ink,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        when (kind) {
            HabitKind.NFC -> {
                Text(
                    text = when (tagIds.size) {
                        0 -> "No NFC tags linked yet. Save, then tap Link a tag."
                        1 -> "1 NFC tag linked."
                        else -> "${tagIds.size} NFC tags linked."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                if (tagIds.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    TextButton(onClick = { tagIds = emptyList() }) {
                        Text("Clear linked tags", color = colors.warn)
                    }
                }
            }
            HabitKind.WORKOUT -> {
                HabitOutlinedField(
                    value = minMinutes,
                    onValueChange = { minMinutes = it; localError = null },
                    label = "Minimum minutes",
                    placeholder = "30",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
            HabitKind.SLEEP -> {
                HabitOutlinedField(
                    value = minHours,
                    onValueChange = { minHours = it; localError = null },
                    label = "Minimum hours",
                    placeholder = "7.5",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                HabitOutlinedField(
                    value = bedBefore,
                    onValueChange = { bedBefore = it; localError = null },
                    label = "Bed before (optional, 24-hour HH:MM)",
                    placeholder = "23:30",
                )
            }
            HabitKind.STEPS -> {
                HabitOutlinedField(
                    value = minSteps,
                    onValueChange = { minSteps = it; localError = null },
                    label = "Minimum steps",
                    placeholder = "8000",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        }

        val errMsg = localError ?: sheet.error
        if (!errMsg.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = errMsg, style = MaterialTheme.typography.bodySmall, color = colors.warn)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                val trimmedName = name.trim()
                if (trimmedName.isEmpty()) {
                    localError = "Enter a name for this habit."
                    return@Button
                }
                val params = when (kind) {
                    HabitKind.NFC -> HabitParams.Nfc(tagIds)
                    HabitKind.WORKOUT -> {
                        val mins = minMinutes.trim().toIntOrNull()
                        if (mins == null || mins !in 1..1440) {
                            localError = "Enter workout minutes between 1 and 1440."
                            return@Button
                        }
                        HabitParams.Workout(mins)
                    }
                    HabitKind.SLEEP -> {
                        val hrs = minHours.trim().toDoubleOrNull()
                        if (hrs == null || !hrs.isFinite() || hrs <= 0.0 || hrs > 24.0) {
                            localError = "Enter sleep hours between 0.5 and 24."
                            return@Button
                        }
                        val trimmedBed = bedBefore.trim()
                        val validBed = if (trimmedBed.isEmpty()) {
                            null
                        } else {
                            validateBedBefore(trimmedBed) ?: run {
                                localError = "Use 24-hour time like 23:30."
                                return@Button
                            }
                        }
                        HabitParams.Sleep(hrs, validBed)
                    }
                    HabitKind.STEPS -> {
                        val steps = minSteps.trim().replace(",", "").toIntOrNull()
                        if (steps == null || steps !in 1..200_000) {
                            localError = "Enter a step goal between 1 and 200,000."
                            return@Button
                        }
                        HabitParams.Steps(steps)
                    }
                    else -> HabitParams.Nfc(tagIds)
                }
                onSave(
                    PutHabitRequest(
                        name = trimmedName,
                        kind = kind,
                        perWeek = perWeek,
                        params = params.toJsonObject(),
                    ),
                )
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(containerColor = colors.accent, contentColor = colors.bg),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else "Save habit")
        }

        if (existing != null) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                enabled = !sheet.saving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(if (confirmDelete) "Tap again to delete" else "Delete habit", color = colors.warn)
            }
        }
    }
}

@Composable
internal fun HabitOutlinedField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
) {
    val colors = EverythingThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = keyboard,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.line,
            focusedTextColor = colors.ink,
            unfocusedTextColor = colors.ink,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
        ),
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
    )
}
