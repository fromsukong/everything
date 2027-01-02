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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.money.formatSatangAsInput
import com.fromsukong.everything.money.formatStatementDate
import com.fromsukong.everything.money.oweKindLabel
import com.fromsukong.everything.money.relationshipPresets
import com.fromsukong.everything.ui.ContactProfileDraft
import com.fromsukong.everything.ui.ContactSheetState
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.figureTextStyle
import java.time.LocalDate
import java.util.UUID
import kotlin.math.abs

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoneyContactSheetContent(
    sheet: ContactSheetState,
    today: LocalDate,
    onSaveContact: (id: String, draft: ContactProfileDraft) -> Unit,
    onDeleteContact: (id: String) -> Unit,
    onSaveOwe: (clientId: String, contactId: String, kind: String, rawAmount: String, occurredOn: String, note: String?) -> Unit,
    onDeleteOwe: (oweId: String, contactId: String) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val contact = sheet.contact
    var name by remember(sheet.draftId) { mutableStateOf(contact?.name.orEmpty()) }
    var relationship by remember(sheet.draftId) { mutableStateOf(contact?.relationship.orEmpty()) }
    var howMet by remember(sheet.draftId) { mutableStateOf(contact?.howMet.orEmpty()) }
    var firstMetOn by remember(sheet.draftId) { mutableStateOf(contact?.firstMetOn) }
    var birthday by remember(sheet.draftId) { mutableStateOf(contact?.birthday) }
    var note by remember(sheet.draftId) { mutableStateOf(contact?.note.orEmpty()) }
    var confirmRemove by remember(sheet.draftId) { mutableStateOf(false) }
    var oweFormKind by remember(sheet.draftId) { mutableStateOf(sheet.initialOweMode) }
    var oweClientId by remember(sheet.draftId) { mutableStateOf(UUID.randomUUID().toString()) }
    var oweAmount by remember(sheet.draftId) {
        mutableStateOf(
            if (contact != null && contact.balanceSatang != 0L) formatSatangAsInput(abs(contact.balanceSatang)) else "",
        )
    }
    var oweDate by remember(sheet.draftId) { mutableStateOf(today.toString()) }
    var oweNote by remember(sheet.draftId) { mutableStateOf("") }

    val launchPhonePicker = rememberPhoneContactNamePicker { picked ->
        name = picked
    }

    fun clean(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (contact == null) "New person" else contact.name,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (contact != null) {
            Spacer(modifier = Modifier.height(2.dp))
            val balanceText = formatContactBalanceStatus(contact.balanceSatang)
            Text(
                text = balanceText,
                style = figureTextStyle(balanceText, MaterialTheme.typography.bodyMedium),
                color = when {
                    contact.balanceSatang > 0L -> colors.accent
                    contact.balanceSatang < 0L -> colors.warn
                    else -> colors.muted
                },
            )
        }

        Spacer(modifier = Modifier.height(12.dp))
        OweTextField(
            value = name,
            onValueChange = { name = it },
            label = "Name",
            placeholder = "Person's name",
            testTag = "contact_name_field",
        )
        if (contact == null) {
            TextButton(onClick = launchPhonePicker) {
                Text("From phone", color = colors.accent)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            relationshipPresets.forEach { preset ->
                val selected = relationship.trim().equals(preset, ignoreCase = true)
                OweModeChip(preset, selected) {
                    relationship = if (selected) "" else preset
                }
            }
        }
        OweTextField(
            value = relationship,
            onValueChange = { relationship = it },
            label = "Relationship",
            placeholder = "Friend, family, partner, work…",
            testTag = "contact_relationship_field",
        )
        OweTextField(
            value = howMet,
            onValueChange = { howMet = it },
            label = "How we met",
            placeholder = "Optional",
            testTag = "contact_how_met_field",
        )
        DateSelectorField(
            label = "First met",
            selectedIso = firstMetOn,
            today = today,
            optional = true,
            onSelect = { picked -> firstMetOn = picked },
        )
        BirthdaySelectorField(
            label = "Birthday",
            selectedValue = birthday,
            today = today,
            onSelect = { picked -> birthday = picked },
        )
        OweTextField(
            value = note,
            onValueChange = { note = it },
            label = "Notes",
            placeholder = "Optional notes",
            singleLine = false,
            minLines = 3,
            testTag = "contact_notes_field",
        )

        sheet.error?.let { err ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.warn)
        }

        Spacer(modifier = Modifier.height(12.dp))
        Button(
            onClick = {
                onSaveContact(
                    contact?.id ?: sheet.draftId,
                    ContactProfileDraft(
                        name = name,
                        note = clean(note),
                        relationship = clean(relationship),
                        howMet = clean(howMet),
                        firstMetOn = firstMetOn?.trim()?.takeIf { it.isNotEmpty() },
                        birthday = birthday?.trim()?.takeIf { it.isNotEmpty() },
                    ),
                )
            },
            enabled = !sheet.saving,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (sheet.saving) "Saving…" else if (contact == null) "Add person" else "Save person")
        }

        if (contact != null) {
            Spacer(modifier = Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OweModeChip("Record cash", oweFormKind == OweKind.THEY_PAID || oweFormKind == OweKind.I_PAID) {
                    oweFormKind = if (contact.balanceSatang < 0L) OweKind.I_PAID else OweKind.THEY_PAID
                    oweClientId = UUID.randomUUID().toString()
                    oweAmount = if (contact.balanceSatang != 0L) formatSatangAsInput(abs(contact.balanceSatang)) else ""
                }
                OweModeChip("They paid for me", oweFormKind == OweKind.I_OWE) {
                    oweFormKind = OweKind.I_OWE
                    oweClientId = UUID.randomUUID().toString()
                    oweAmount = ""
                }
            }

            oweFormKind?.let { activeKind ->
                Spacer(modifier = Modifier.height(10.dp))
                if (activeKind != OweKind.I_OWE) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OweModeChip("They paid me", activeKind == OweKind.THEY_PAID) { oweFormKind = OweKind.THEY_PAID }
                        OweModeChip("I paid them", activeKind == OweKind.I_PAID) { oweFormKind = OweKind.I_PAID }
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                }
                OweTextField(
                    value = oweAmount,
                    onValueChange = { oweAmount = it },
                    label = "Amount (฿)",
                    placeholder = "0",
                    keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                )
                DateSelectorField(
                    label = "Date",
                    selectedIso = oweDate,
                    today = today,
                    optional = false,
                    onSelect = { picked -> if (picked != null) oweDate = picked },
                )
                OweTextField(value = oweNote, onValueChange = { oweNote = it }, label = "Note (optional)", placeholder = "Lunch, taxi…")
                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        onSaveOwe(oweClientId, contact.id, activeKind, oweAmount, oweDate, oweNote.ifBlank { null })
                        oweClientId = UUID.randomUUID().toString()
                        oweNote = ""
                    },
                    enabled = !sheet.saving,
                    colors = ButtonDefaults.buttonColors(containerColor = colors.accentSoft, contentColor = colors.accent),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (activeKind == OweKind.I_OWE) "Save entry" else "Record payment", fontWeight = FontWeight.Bold)
                }
            }

            Spacer(modifier = Modifier.height(18.dp))
            Text(text = "HISTORY", style = MaterialTheme.typography.labelSmall, color = colors.muted)
            Spacer(modifier = Modifier.height(6.dp))
            when {
                sheet.loadingOwes && sheet.owes.isEmpty() -> {
                    Text("Loading…", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
                sheet.owes.isEmpty() -> {
                    Text("No entries yet.", style = MaterialTheme.typography.bodySmall, color = colors.muted)
                }
                else -> {
                    sheet.owes.forEach { entry ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                val entryLine = "${oweKindLabel(entry.kind)} · ${formatBaht(entry.amountSatang)}"
                                Text(
                                    text = entryLine,
                                    style = figureTextStyle(entryLine, MaterialTheme.typography.bodyMedium),
                                    color = colors.ink,
                                )
                                val meta = buildList {
                                    add(formatStatementDate(entry.occurredOn))
                                    entry.note?.takeIf { it.isNotBlank() }?.let(::add)
                                }.joinToString(" · ")
                                Text(text = meta, style = MaterialTheme.typography.bodySmall, color = colors.muted)
                            }
                            TextButton(
                                onClick = { onDeleteOwe(entry.id, contact.id) },
                                enabled = !sheet.saving,
                            ) {
                                Text("Delete", color = colors.warn, style = MaterialTheme.typography.labelMedium)
                            }
                        }
                        HairlineDivider()
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))
            TextButton(
                onClick = { if (confirmRemove) onDeleteContact(contact.id) else confirmRemove = true },
                enabled = !sheet.saving,
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) {
                Text(
                    text = if (confirmRemove) "Tap again to remove" else "Remove person",
                    color = colors.warn,
                )
            }
        }
    }
}

@Composable
fun MoneyQuickOweSheetContent(
    initialKind: String,
    contacts: List<ContactDto>,
    today: LocalDate,
    saving: Boolean,
    errorMessage: String?,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto>,
    onSave: (clientId: String, contactId: String, kind: String, rawAmount: String, occurredOn: String, note: String?) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var clientId by remember(initialKind) { mutableStateOf(UUID.randomUUID().toString()) }
    var kind by remember(initialKind) { mutableStateOf(initialKind) }
    var selectedContact by remember(initialKind) { mutableStateOf<ContactDto?>(null) }
    var amount by remember(initialKind) { mutableStateOf("") }
    var date by remember(initialKind) { mutableStateOf(today.toString()) }
    var note by remember(initialKind) { mutableStateOf("") }
    var showPicker by remember { mutableStateOf(false) }

    val isTheyPaidForMe = kind == OweKind.I_OWE

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = if (isTheyPaidForMe) "They paid for me" else "Record cash payment",
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
        )
        Spacer(modifier = Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OweModeChip("They paid me", kind == OweKind.THEY_PAID) { kind = OweKind.THEY_PAID }
            OweModeChip("I paid them", kind == OweKind.I_PAID) { kind = OweKind.I_PAID }
            OweModeChip("They paid", kind == OweKind.I_OWE) { kind = OweKind.I_OWE }
        }
        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = { showPicker = true }) {
            Text(
                text = selectedContact?.let { "${it.name} (${formatContactBalanceStatus(it.balanceSatang)})" }
                    ?: "Choose person",
                color = colors.accent,
                fontWeight = FontWeight.Medium,
            )
        }
        OweTextField(
            value = amount,
            onValueChange = { amount = it },
            label = "Amount (฿)",
            placeholder = "0",
            keyboard = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        )
        DateSelectorField(
            label = "Date",
            selectedIso = date,
            today = today,
            optional = false,
            onSelect = { picked -> if (picked != null) date = picked },
        )
        OweTextField(value = note, onValueChange = { note = it }, label = "Note (optional)", placeholder = "Optional note")

        errorMessage?.let { err ->
            Spacer(modifier = Modifier.height(8.dp))
            Text(text = err, style = MaterialTheme.typography.bodySmall, color = colors.warn)
        }

        Spacer(modifier = Modifier.height(14.dp))
        Button(
            onClick = { onSave(clientId, selectedContact?.id.orEmpty(), kind, amount, date, note.ifBlank { null }) },
            enabled = !saving,
            colors = ButtonDefaults.buttonColors(containerColor = colors.primary, contentColor = colors.onPrimary),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (saving) "Saving…" else "Save")
        }
    }

    if (showPicker) {
        ContactPickerDialog(
            contacts = contacts,
            onCreateContact = onCreateContact,
            onSelect = { contact ->
                selectedContact = contact
                if (amount.isBlank() && kind != OweKind.I_OWE && contact.balanceSatang != 0L) {
                    amount = formatSatangAsInput(abs(contact.balanceSatang))
                }
                showPicker = false
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
internal fun OweTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    placeholder: String,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    singleLine: Boolean = true,
    minLines: Int = 1,
    testTag: String? = null,
) {
    val colors = EverythingThemeTokens.colors
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboard,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = colors.accent,
            unfocusedBorderColor = colors.line,
            focusedTextColor = colors.ink,
            unfocusedTextColor = colors.ink,
            focusedLabelColor = colors.accent,
            unfocusedLabelColor = colors.muted,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp)
            .then(if (testTag != null) Modifier.testTag(testTag) else Modifier),
    )
}

@Composable
private fun OweModeChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val shape = RoundedCornerShape(999.dp)
    Box(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) colors.accentSoft else Color.Transparent)
            .border(1.dp, if (selected) colors.accent else colors.line, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            ),
            color = if (selected) colors.accent else colors.muted,
            maxLines = 1,
        )
    }
}
