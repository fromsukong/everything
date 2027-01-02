package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
import com.fromsukong.everything.career.defaultCareerPayEffectiveDate
import com.fromsukong.everything.career.formatCareerPayDate
import com.fromsukong.everything.career.formatSatangForInput
import com.fromsukong.everything.career.parseCareerBahtToSatang
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.ui.CareerPaySheetState
import com.fromsukong.everything.ui.CareerRoleSheetState
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.time.LocalDate

@Composable
fun CareerRoleSheetContent(
    sheet: CareerRoleSheetState,
    today: LocalDate,
    onSave: (PutCareerRoleRequest, Long?) -> Unit,
    onDelete: () -> Unit,
    onAddPay: () -> Unit,
    onEditPay: (CareerPayDto) -> Unit,
    onRetryPay: () -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing

    var company by remember(sheet.id) { mutableStateOf(existing?.company.orEmpty()) }
    var title by remember(sheet.id) { mutableStateOf(existing?.title.orEmpty()) }
    var startDate by remember(sheet.id) { mutableStateOf(existing?.startDate?.takeIf { it.isNotBlank() } ?: today.toString()) }
    var endDate by remember(sheet.id) { mutableStateOf(existing?.endDate.orEmpty()) }
    var monthlySalary by remember(sheet.id) { mutableStateOf("") }
    var notes by remember(sheet.id) { mutableStateOf(existing?.notes.orEmpty()) }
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
            text = if (existing == null) "Add role" else "Edit role",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))

        HabitOutlinedField(
            value = company,
            onValueChange = { company = it; localError = null },
            label = "Company",
            placeholder = "Company name",
        )
        HabitOutlinedField(
            value = title,
            onValueChange = { title = it; localError = null },
            label = "Title",
            placeholder = "Role title",
        )
        DateSelectorField(
            label = "Start date",
            selectedIso = startDate,
            today = today,
            onSelect = { picked ->
                if (!picked.isNullOrBlank()) {
                    startDate = picked
                    localError = null
                }
            },
        )
        DateSelectorField(
            label = "Last day (empty if still there)",
            selectedIso = endDate.takeIf { it.isNotBlank() },
            today = today,
            optional = true,
            onSelect = { picked ->
                endDate = picked.orEmpty()
                localError = null
            },
        )
        if (existing == null) {
            HabitOutlinedField(
                value = monthlySalary,
                onValueChange = { monthlySalary = it; localError = null },
                label = "Monthly salary",
                placeholder = "Optional, e.g. 55000",
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
            )
        }
        HabitOutlinedField(
            value = notes,
            onValueChange = { notes = it; localError = null },
            label = "Notes (optional)",
            placeholder = "Optional notes",
        )

        if (existing != null) {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "PAY HISTORY",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.muted,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "+ Add pay",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onAddPay)
                            .padding(vertical = 4.dp),
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
            if (existing.pay.isEmpty()) {
                Text(
                    text = "No pay entries yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    modifier = Modifier.padding(vertical = 8.dp),
                )
            } else {
                val shape = RoundedCornerShape(10.dp)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .border(1.dp, colors.line, shape),
                ) {
                    existing.pay.sortedByDescending { it.effectiveDate }.forEachIndexed { idx, pay ->
                        if (idx > 0) HairlineDivider()
                        CareerPayRow(
                            pay = pay,
                            today = today,
                            onClick = { onEditPay(pay) },
                        )
                    }
                }
            }
        } else {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = "Add more pay changes after saving.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }

        val err = localError ?: sheet.error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        Spacer(modifier = Modifier.height(16.dp))
        val hasPendingPay = sheet.pendingPay != null
        Button(
            onClick = {
                if (hasPendingPay) {
                    onRetryPay()
                    return@Button
                }
                val cleanCompany = company.trim()
                val cleanTitle = title.trim()
                val cleanStart = startDate.trim()
                val cleanEnd = endDate.trim().takeIf { it.isNotEmpty() }
                val cleanSalary = monthlySalary.trim()
                val salarySatang = if (existing == null && cleanSalary.isNotEmpty()) {
                    parseCareerBahtToSatang(cleanSalary)
                } else {
                    null
                }
                when {
                    cleanCompany.isEmpty() -> localError = "Enter a company name."
                    cleanTitle.isEmpty() -> localError = "Enter a role title."
                    cleanStart.isEmpty() -> localError = "Pick a start date."
                    cleanEnd != null && cleanEnd < cleanStart -> localError = "Last day must be on or after start date."
                    existing == null && cleanSalary.isNotEmpty() && salarySatang == null ->
                        localError = "Enter a valid monthly salary."
                    else -> onSave(
                        PutCareerRoleRequest(
                            company = cleanCompany,
                            title = cleanTitle,
                            startDate = cleanStart,
                            endDate = cleanEnd,
                            notes = notes.trim().takeIf { it.isNotEmpty() },
                        ),
                        salarySatang,
                    )
                }
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(
                when {
                    sheet.saving -> "Saving…"
                    hasPendingPay -> "Retry salary"
                    else -> "Save role"
                },
            )
        }

        if (existing != null) {
            Spacer(modifier = Modifier.height(6.dp))
            if (!confirmDelete) {
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !sheet.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete role", color = colors.danger)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmDelete = false },
                        enabled = !sheet.saving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel", color = colors.muted)
                    }
                    Button(
                        onClick = onDelete,
                        enabled = !sheet.saving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.danger,
                            contentColor = colors.sheet,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Confirm delete")
                    }
                }
            }
        }
    }
}

@Composable
private fun CareerPayRow(
    pay: CareerPayDto,
    today: LocalDate,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.sheet)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = formatCareerPayDate(pay.effectiveDate, today),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
            )
            val meta = buildList {
                if (pay.bonusSatang != null && pay.bonusSatang > 0L) {
                    add("Bonus ${formatBaht(pay.bonusSatang)}")
                }
                if (!pay.note.isNullOrBlank()) add(pay.note)
            }.joinToString(" · ")
            if (meta.isNotEmpty()) {
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(10.dp))
        Text(
            text = formatBaht(pay.monthlySatang),
            style = MaterialTheme.typography.labelLarge,
            color = colors.ink,
            maxLines = 1,
        )
    }
}

@Composable
fun CareerPaySheetContent(
    sheet: CareerPaySheetState,
    today: LocalDate,
    onSave: (PutCareerPayRequest) -> Unit,
    onDelete: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val existing = sheet.existing

    var effectiveDate by remember(sheet.id) {
        mutableStateOf(
            defaultCareerPayEffectiveDate(
                existing = existing,
                roleStartDate = sheet.roleStartDate,
                roleEndDate = sheet.roleEndDate,
                roleHasPay = sheet.roleHasPay,
                today = today,
            ),
        )
    }
    var monthlyBaht by remember(sheet.id) {
        mutableStateOf(existing?.let { formatSatangForInput(it.monthlySatang) }.orEmpty())
    }
    var bonusBaht by remember(sheet.id) {
        mutableStateOf(existing?.bonusSatang?.let(::formatSatangForInput).orEmpty())
    }
    var note by remember(sheet.id) { mutableStateOf(existing?.note.orEmpty()) }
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
            text = if (existing == null) "Add pay change" else "Edit pay change",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))

        DateSelectorField(
            label = "Paid this rate from",
            selectedIso = effectiveDate,
            today = today,
            onSelect = { picked ->
                if (!picked.isNullOrBlank()) {
                    effectiveDate = picked
                    localError = null
                }
            },
        )
        HabitOutlinedField(
            value = monthlyBaht,
            onValueChange = { monthlyBaht = it; localError = null },
            label = "Monthly pay (baht)",
            placeholder = "e.g. 55000",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        HabitOutlinedField(
            value = bonusBaht,
            onValueChange = { bonusBaht = it; localError = null },
            label = "Bonus (baht, optional)",
            placeholder = "e.g. 30000",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        HabitOutlinedField(
            value = note,
            onValueChange = { note = it; localError = null },
            label = "Note (optional)",
            placeholder = "Optional note",
        )

        val err = localError ?: sheet.error
        if (!err.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.danger)
        }

        Spacer(modifier = Modifier.height(16.dp))
        Button(
            onClick = {
                val monthlySatang = parseCareerBahtToSatang(monthlyBaht)
                val bonusTrimmed = bonusBaht.trim()
                val bonusSatang = if (bonusTrimmed.isEmpty()) null else parseCareerBahtToSatang(bonusTrimmed)
                when {
                    effectiveDate.isBlank() -> localError = "Pick a date."
                    monthlySatang == null -> localError = "Enter a valid monthly amount."
                    bonusTrimmed.isNotEmpty() && bonusSatang == null -> localError = "Enter a valid bonus amount."
                    else -> onSave(
                        PutCareerPayRequest(
                            effectiveDate = effectiveDate.trim(),
                            monthlySatang = monthlySatang,
                            bonusSatang = bonusSatang,
                            note = note.trim().takeIf { it.isNotEmpty() },
                        ),
                    )
                }
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.accent,
                contentColor = colors.onAccent,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else "Save pay")
        }

        if (existing != null) {
            Spacer(modifier = Modifier.height(6.dp))
            if (!confirmDelete) {
                TextButton(
                    onClick = { confirmDelete = true },
                    enabled = !sheet.saving,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Delete pay", color = colors.danger)
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = { confirmDelete = false },
                        enabled = !sheet.saving,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Cancel", color = colors.muted)
                    }
                    Button(
                        onClick = onDelete,
                        enabled = !sheet.saving,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.danger,
                            contentColor = colors.sheet,
                        ),
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Confirm delete")
                    }
                }
            }
        }
    }
}
