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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.isCareerRoleCurrent
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalMeasureKind
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.goals.GoalStepWrite
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.goals.formatStepDueDate
import com.fromsukong.everything.goals.goalMeasureLabel
import com.fromsukong.everything.goals.parsedMeasure
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.money.parseBahtToSatang
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.GoalSheetState
import java.time.LocalDate
import java.util.UUID

private val GoalKinds = listOf(
    GoalMeasureKind.WEIGHT,
    GoalMeasureKind.SAVE,
    GoalMeasureKind.SPEND,
    GoalMeasureKind.HABIT,
    GoalMeasureKind.CAREER,
    GoalMeasureKind.NONE,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GoalSheetContent(
    sheet: GoalSheetState,
    habits: List<HabitProgressDto>,
    careerRoles: List<CareerRoleDto> = emptyList(),
    periods: LifePeriodsDto? = null,
    today: LocalDate = LocalDate.now(),
    onSave: (PutGoalRequest) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing
    val initialMeasure = existing?.parsedMeasure() ?: GoalMeasure.None
    val initialStepDueDates = remember(sheet.id) {
        existing?.steps?.associate { step ->
            step.id to step.dueDate?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()
    }

    var title by remember(sheet.id) { mutableStateOf(existing?.title.orEmpty()) }
    var note by remember(sheet.id) { mutableStateOf(existing?.note.orEmpty()) }
    var startDate by remember(sheet.id) {
        mutableStateOf(existing?.startDate?.takeIf { it.isNotBlank() } ?: today.toString())
    }
    var targetDate by remember(sheet.id) { mutableStateOf(existing?.targetDate.orEmpty()) }
    var kind by remember(sheet.id) { mutableStateOf(initialMeasure.kind) }
    var targetKg by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Weight)?.targetKg?.toString().orEmpty())
    }
    var saveBaht by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Save)?.let { (it.targetSatang / 100L).toString() }.orEmpty())
    }
    var spendBaht by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Spend)?.let { (it.limitSatang / 100L).toString() }.orEmpty())
    }
    var spendSpace by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Spend)?.space ?: "all")
    }
    var habitId by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Habit)?.habitId ?: habits.firstOrNull()?.id.orEmpty())
    }
    var careerRoleId by remember(sheet.id) {
        mutableStateOf((initialMeasure as? GoalMeasure.Career)?.roleId)
    }
    var steps by remember(sheet.id) { mutableStateOf(existing?.steps.orEmpty()) }
    var newStepTitle by remember(sheet.id) { mutableStateOf("") }
    var editingStepDateId by remember(sheet.id) { mutableStateOf<String?>(null) }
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
            text = if (existing == null) "New goal" else "Edit goal",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))

        HabitOutlinedField(
            value = title,
            onValueChange = { title = it; localError = null },
            label = "Title",
            placeholder = "Run 5 km, Emergency fund, Learn Thai",
        )
        HabitOutlinedField(
            value = note,
            onValueChange = { note = it },
            label = "Note (optional)",
            placeholder = "Why this matters",
        )
        ByWhenChooser(
            startDate = startDate,
            targetDate = targetDate.takeIf { it.isNotBlank() },
            periods = periods,
            today = today,
            onChange = { nextStart, nextTarget ->
                if (!nextStart.isNullOrBlank()) startDate = nextStart
                targetDate = nextTarget.orEmpty()
                localError = null
            },
        )
        Spacer(modifier = Modifier.height(6.dp))
        DateSelectorField(
            label = "Start date",
            selectedIso = startDate,
            today = today,
            optional = false,
            onSelect = { picked ->
                if (picked != null) startDate = picked
                localError = null
            },
        )

        Spacer(modifier = Modifier.height(12.dp))
        Text("TYPE", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        Spacer(modifier = Modifier.height(6.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            GoalKinds.forEach { k ->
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
                        text = goalMeasureLabel(k),
                        style = MaterialTheme.typography.labelMedium,
                        color = if (selected) colors.accent else colors.ink,
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))
        when (kind) {
            GoalMeasureKind.WEIGHT -> {
                HabitOutlinedField(
                    value = targetKg,
                    onValueChange = { targetKg = it; localError = null },
                    label = "Target weight (kg)",
                    placeholder = "68.0",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            GoalMeasureKind.SAVE -> {
                HabitOutlinedField(
                    value = saveBaht,
                    onValueChange = { saveBaht = it; localError = null },
                    label = "Target savings (฿)",
                    placeholder = "100000",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
            }
            GoalMeasureKind.SPEND -> {
                HabitOutlinedField(
                    value = spendBaht,
                    onValueChange = { spendBaht = it; localError = null },
                    label = "Monthly limit (฿)",
                    placeholder = "15000",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("all" to "All spaces", "personal" to "Personal").forEach { (value, label) ->
                        val selected = spendSpace == value
                        val shape = RoundedCornerShape(999.dp)
                        Box(
                            modifier = Modifier
                                .clip(shape)
                                .background(if (selected) colors.accentSoft else colors.bg)
                                .border(1.dp, if (selected) colors.accent else colors.line, shape)
                                .clickable(role = Role.RadioButton) { spendSpace = value }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (selected) colors.accent else colors.ink,
                            )
                        }
                    }
                }
            }
            GoalMeasureKind.HABIT -> {
                if (habits.isEmpty()) {
                    Text(
                        text = "No habits available yet. Add a habit first.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        habits.forEach { h ->
                            val selected = habitId == h.id
                            val shape = RoundedCornerShape(999.dp)
                            Box(
                                modifier = Modifier
                                    .clip(shape)
                                    .background(if (selected) colors.accentSoft else colors.bg)
                                    .border(1.dp, if (selected) colors.accent else colors.line, shape)
                                    .clickable(role = Role.RadioButton) {
                                        habitId = h.id
                                        localError = null
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = h.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) colors.accent else colors.ink,
                                )
                            }
                        }
                    }
                }
            }
            GoalMeasureKind.CAREER -> {
                Text(
                    text = "Done when you leave this job.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                val selectableRoles = careerRoles.filter {
                    isCareerRoleCurrent(it, today) || it.id == careerRoleId
                }
                if (selectableRoles.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        val anySelected = careerRoleId == null
                        val chipShape = RoundedCornerShape(999.dp)
                        Box(
                            modifier = Modifier
                                .clip(chipShape)
                                .background(if (anySelected) colors.accentSoft else colors.bg)
                                .border(1.dp, if (anySelected) colors.accent else colors.line, chipShape)
                                .clickable(role = Role.RadioButton) {
                                    careerRoleId = null
                                    localError = null
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text(
                                text = "Current job",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (anySelected) colors.accent else colors.ink,
                            )
                        }
                        selectableRoles.forEach { role ->
                            val selected = careerRoleId == role.id
                            val label = role.company.trim().ifEmpty { role.title.trim() }.ifEmpty { "Job" }
                            Box(
                                modifier = Modifier
                                    .clip(chipShape)
                                    .background(if (selected) colors.accentSoft else colors.bg)
                                    .border(1.dp, if (selected) colors.accent else colors.line, chipShape)
                                    .clickable(role = Role.RadioButton) {
                                        careerRoleId = role.id
                                        localError = null
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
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
                    }
                }
            }
            GoalMeasureKind.NONE -> {
                Text(
                    text = "Break this goal into small steps below.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }
            else -> {
                Text(
                    text = "Tracked on a newer version. Its tracking setting will be kept.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
            }
        }

        Spacer(modifier = Modifier.height(14.dp))
        Text("STEPS", style = MaterialTheme.typography.labelSmall, color = colors.muted)
        steps.forEach { step ->
            val stepDateLabel = formatStepDueDate(step.dueDate, today)
            val dateShape = RoundedCornerShape(999.dp)
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = step.title,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                Box(
                    modifier = Modifier
                        .clip(dateShape)
                        .background(if (stepDateLabel != null) colors.accentSoft else colors.bg)
                        .border(1.dp, if (stepDateLabel != null) colors.accent else colors.line, dateShape)
                        .clickable(role = Role.Button) { editingStepDateId = step.id }
                        .padding(horizontal = 9.dp, vertical = 4.dp),
                ) {
                    Text(
                        text = stepDateLabel ?: "Add date",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (stepDateLabel != null) colors.accent else colors.muted,
                        maxLines = 1,
                    )
                }
                Text(
                    text = "Remove",
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.muted,
                    modifier = Modifier.clickable { steps = steps.filterNot { it.id == step.id } },
                )
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(modifier = Modifier.weight(1f)) {
                HabitOutlinedField(
                    value = newStepTitle,
                    onValueChange = { newStepTitle = it },
                    label = "Add a step",
                    placeholder = "Finish chapter 1",
                )
            }
            TextButton(
                onClick = {
                    val clean = newStepTitle.trim()
                    if (clean.isNotEmpty()) {
                        steps = steps + GoalStepDto(id = UUID.randomUUID().toString(), title = clean, done = false)
                        newStepTitle = ""
                    }
                },
            ) {
                Text("Add", color = colors.accent)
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
                val cleanTitle = title.trim()
                if (cleanTitle.isEmpty()) {
                    localError = "Enter a title for this goal."
                    return@Button
                }
                val cleanStartDate = startDate.trim().takeIf { it.isNotEmpty() }
                val cleanTargetDate = targetDate.trim().takeIf { it.isNotEmpty() }
                val parsedStart = cleanStartDate?.let { parseIsoDateOrNull(it) }
                val parsedTarget = cleanTargetDate?.let { parseIsoDateOrNull(it) }
                if (cleanStartDate != null && parsedStart == null) {
                    localError = "Pick a valid start date."
                    return@Button
                }
                if (cleanTargetDate != null && parsedTarget == null) {
                    localError = "Pick a valid target date."
                    return@Button
                }
                if (parsedStart != null && parsedTarget != null && parsedTarget.isBefore(parsedStart)) {
                    localError = "Target date must be on or after start date."
                    return@Button
                }
                val measureJson = when (kind) {
                    GoalMeasureKind.WEIGHT -> {
                        val kg = targetKg.trim().toDoubleOrNull()
                        if (kg == null || !kg.isFinite() || kg <= 0.0 || kg > 500.0) {
                            localError = "Enter a valid weight in kg."
                            return@Button
                        }
                        GoalMeasure.Weight(kg).toJsonObject()
                    }
                    GoalMeasureKind.SAVE -> {
                        val satang = parseBahtToSatang(saveBaht)
                        if (satang == null || satang <= 0L) {
                            localError = "Enter a savings amount in baht."
                            return@Button
                        }
                        GoalMeasure.Save(satang).toJsonObject()
                    }
                    GoalMeasureKind.SPEND -> {
                        val satang = parseBahtToSatang(spendBaht)
                        if (satang == null || satang <= 0L) {
                            localError = "Enter a monthly spending limit in baht."
                            return@Button
                        }
                        GoalMeasure.Spend(satang, spendSpace).toJsonObject()
                    }
                    GoalMeasureKind.HABIT -> {
                        if (habitId.isBlank()) {
                            localError = "Choose a habit to track."
                            return@Button
                        }
                        GoalMeasure.Habit(habitId).toJsonObject()
                    }
                    GoalMeasureKind.CAREER -> GoalMeasure.Career(careerRoleId).toJsonObject()
                    GoalMeasureKind.NONE -> GoalMeasure.None.toJsonObject()
                    else -> if (existing != null && kind == initialMeasure.kind) {
                        existing.measure
                    } else {
                        GoalMeasure.None.toJsonObject()
                    }
                }
                val stepWrites = steps.map { step ->
                    GoalStepWrite(
                        id = step.id,
                        title = step.title,
                        done = step.done,
                        dueDatePatch = DatePatch.diff(initialStepDueDates[step.id], step.dueDate),
                    )
                }
                onSave(
                    PutGoalRequest(
                        title = cleanTitle,
                        note = note.trim().takeIf { it.isNotEmpty() },
                        areaId = existing?.areaId,
                        startDate = cleanStartDate,
                        targetDate = cleanTargetDate,
                        measure = measureJson,
                        steps = steps,
                        stepWrites = stepWrites,
                    ),
                )
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else "Save goal")
        }

        if (existing != null) {
            Spacer(modifier = Modifier.height(4.dp))
            TextButton(
                onClick = { if (confirmDelete) onDelete() else confirmDelete = true },
                enabled = !sheet.saving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(if (confirmDelete) "Tap again to delete" else "Delete goal", color = colors.warn)
            }
        }
    }

    val activeStep = editingStepDateId?.let { id -> steps.firstOrNull { it.id == id } }
    if (activeStep != null) {
        val currentStepDate = parseIsoDateOrNull(activeStep.dueDate)
        MondayFirstDatePickerDialog(
            initialDate = currentStepDate ?: today,
            onDismiss = { editingStepDateId = null },
            onConfirm = { picked ->
                val iso = picked.toString()
                steps = steps.map { if (it.id == activeStep.id) it.copy(dueDate = iso) else it }
                editingStepDateId = null
            },
            onClear = if (currentStepDate != null) {
                {
                    steps = steps.map { if (it.id == activeStep.id) it.copy(dueDate = null) else it }
                    editingStepDateId = null
                }
            } else {
                null
            },
        )
    }
}
