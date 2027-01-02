package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.OweKind
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.money.computeEffectiveOwnerPartSatang
import com.fromsukong.everything.money.computeEqualShareSatang
import com.fromsukong.everything.money.defaultPaidBackSatang
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatSatangAsInput
import com.fromsukong.everything.money.hasMixedOweKind
import com.fromsukong.everything.money.oweKindLabel
import com.fromsukong.everything.money.parseBahtToSatang
import com.fromsukong.everything.money.remainingTxAmountSatang
import com.fromsukong.everything.ui.EverythingThemeTokens
import java.util.UUID
import kotlin.math.abs

private data class DraftSplitEntry(
    val clientId: String,
    val contact: ContactDto,
    val rawAmount: String,
)

@Composable
fun MoneyTxOweSection(
    tx: MoneyMonthTxDto,
    selectedSpace: String,
    contacts: List<ContactDto>,
    isBusy: Boolean,
    errorMessage: String?,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto>,
    onSaveOwes: (entries: List<Pair<String, PutOweRequest>>, onDone: () -> Unit) -> Unit,
    onDeleteOwe: (oweId: String) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val isOutgoing = tx.amountSatang < 0L
    val isIncoming = tx.amountSatang > 0L
    if (!isOutgoing && !isIncoming) return

    val targetKind = if (isOutgoing) OweKind.THEY_OWE else OweKind.THEY_PAID
    val mixedBlocked = hasMixedOweKind(tx.owes, targetKind)
    val remainingSatang = remainingTxAmountSatang(tx.amountSatang, tx.owes)

    val draftEntries = remember(tx.id) { mutableStateListOf<DraftSplitEntry>() }
    var splitPreset by remember(tx.id) { mutableStateOf("half") } // "half" | "third" | "custom"
    var showPicker by remember(tx.id) { mutableStateOf(false) }
    var localError by remember(tx.id) { mutableStateOf<String?>(null) }

    val draftSatangs = draftEntries.map { parseBahtToSatang(it.rawAmount) ?: 0L }
    val liveOwnerPart = computeEffectiveOwnerPartSatang(tx.amountSatang, tx.owes, draftSatangs)
    val draftTotal = draftSatangs.fold(0L) { acc, v -> acc + v }
    val exceedsRemaining = draftTotal > remainingSatang

    fun applyPresetToAll(preset: String) {
        splitPreset = preset
        localError = null
        if (!isOutgoing || draftEntries.isEmpty()) return
        val shareSatang = when (preset) {
            "half" -> computeEqualShareSatang(tx.amountSatang, 2)
            "third" -> computeEqualShareSatang(tx.amountSatang, 3)
            else -> return
        }
        val formatted = formatSatangAsInput(shareSatang)
        for (i in draftEntries.indices) {
            draftEntries[i] = draftEntries[i].copy(rawAmount = formatted)
        }
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        Spacer(modifier = Modifier.height(18.dp))
        Text(
            text = if (isOutgoing) "SPLIT" else "PAID BACK BY",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )
        Spacer(modifier = Modifier.height(8.dp))

        // Existing saved owes on this transaction
        if (tx.owes.isNotEmpty()) {
            tx.owes.forEach { owe ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = owe.contactName,
                            style = MaterialTheme.typography.bodyMedium,
                            color = colors.ink,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = "${oweKindLabel(owe.kind)} · ${formatBaht(owe.amountSatang)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.muted,
                        )
                    }
                    TextButton(
                        onClick = { onDeleteOwe(owe.id) },
                        enabled = !isBusy,
                    ) {
                        Text("Remove", color = colors.warn, style = MaterialTheme.typography.labelMedium)
                    }
                }
                HairlineDivider()
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        if (mixedBlocked) {
            Text(
                text = "Remove existing entries before adding a different type.",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
            return@Column
        }

        if (isOutgoing && remainingSatang > 0L) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OwePresetChip("Half", splitPreset == "half") { applyPresetToAll("half") }
                OwePresetChip("Third", splitPreset == "third") { applyPresetToAll("third") }
                OwePresetChip("Custom", splitPreset == "custom") { applyPresetToAll("custom") }
            }
            Spacer(modifier = Modifier.height(8.dp))
        }

        draftEntries.forEachIndexed { index, draft ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = draft.contact.name,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = draft.rawAmount,
                    onValueChange = { typed ->
                        splitPreset = "custom"
                        localError = null
                        draftEntries[index] = draft.copy(rawAmount = typed)
                    },
                    prefix = { Text("฿", color = colors.muted) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = colors.accent,
                        unfocusedBorderColor = colors.line,
                        focusedTextColor = colors.ink,
                        unfocusedTextColor = colors.ink,
                    ),
                    modifier = Modifier.width(120.dp),
                )
                Text(
                    text = "×",
                    style = MaterialTheme.typography.titleMedium,
                    color = colors.muted,
                    modifier = Modifier
                        .clickable { draftEntries.removeAt(index) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                )
            }
        }

        if (remainingSatang > 0L) {
            TextButton(
                onClick = { showPicker = true },
                enabled = !isBusy,
            ) {
                Text(
                    text = if (isOutgoing) "+ Add person to split" else "+ Choose who paid back",
                    color = colors.accent,
                    fontWeight = FontWeight.Medium,
                )
            }
        }

        // Live owner part preview
        if (tx.owes.isNotEmpty() || draftEntries.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "Your part ${formatBaht(abs(liveOwnerPart))} of ${formatBaht(abs(tx.amountSatang))}",
                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                color = if (exceedsRemaining) colors.warn else colors.ink,
            )
        }

        val shownError = localError ?: if (exceedsRemaining) {
            "Shares exceed ${formatBaht(remainingSatang)} remaining."
        } else {
            errorMessage
        }
        if (!shownError.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = shownError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }

        if (draftEntries.isNotEmpty()) {
            Spacer(modifier = Modifier.height(8.dp))
            Button(
                onClick = {
                    val requests = mutableListOf<Pair<String, PutOweRequest>>()
                    for (entry in draftEntries) {
                        val satang = parseBahtToSatang(entry.rawAmount)
                        if (satang == null || satang <= 0L) {
                            localError = "Enter an amount greater than 0."
                            return@Button
                        }
                        requests.add(
                            entry.clientId to PutOweRequest(
                                contactId = entry.contact.id,
                                kind = targetKind,
                                amountSatang = satang,
                                txId = tx.id,
                                occurredOn = tx.occurredAt.take(10),
                                space = selectedSpace.takeUnless { it == "all" },
                            ),
                        )
                    }
                    if (exceedsRemaining) {
                        localError = "Shares exceed ${formatBaht(remainingSatang)} remaining."
                        return@Button
                    }
                    localError = null
                    onSaveOwes(requests) { draftEntries.clear() }
                },
                enabled = !isBusy && !exceedsRemaining,
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.accentSoft,
                    contentColor = colors.accent,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(
                    text = when {
                        isBusy -> "Saving…"
                        isOutgoing -> "Save split"
                        else -> "Save repayment"
                    },
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }

    if (showPicker) {
        val alreadyIds = draftEntries.mapTo(HashSet()) { it.contact.id }
        ContactPickerDialog(
            title = if (isOutgoing) "Split with" else "Paid back by",
            contacts = contacts,
            excludedIds = if (isOutgoing) alreadyIds else alreadyIds,
            onCreateContact = onCreateContact,
            onSelect = { contact ->
                showPicker = false
                localError = null
                val defaultSatang = if (isOutgoing) {
                    when (splitPreset) {
                        "half" -> computeEqualShareSatang(tx.amountSatang, 2)
                        "third" -> computeEqualShareSatang(tx.amountSatang, 3)
                        else -> remainingSatang
                    }
                } else {
                    defaultPaidBackSatang(tx.amountSatang, tx.owes, contact.balanceSatang)
                }
                draftEntries.add(
                    DraftSplitEntry(
                        clientId = UUID.randomUUID().toString(),
                        contact = contact,
                        rawAmount = formatSatangAsInput(defaultSatang),
                    ),
                )
            },
            onDismiss = { showPicker = false },
        )
    }
}

@Composable
private fun OwePresetChip(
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
            .padding(horizontal = 14.dp, vertical = 6.dp),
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
