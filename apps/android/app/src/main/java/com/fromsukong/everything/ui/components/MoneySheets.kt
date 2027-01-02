package com.fromsukong.everything.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.PutOweRequest
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatTxDateShort
import com.fromsukong.everything.money.isGenericPayee
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.figureTextStyle

@Composable
fun MoneyTransactionSheetContent(
    tx: MoneyMonthTxDto,
    projects: List<ParaItemDto>,
    isSaving: Boolean,
    errorMessage: String?,
    onSave: (spaceParam: String, treatment: String, alwaysForPayee: Boolean) -> Unit,
    contacts: List<ContactDto> = emptyList(),
    txOweBusy: Boolean = false,
    txOweError: String? = null,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto> = { _, _ ->
        Result.failure(IllegalStateException("Not available"))
    },
    onSaveTxOwes: (entries: List<Pair<String, PutOweRequest>>, onDone: () -> Unit) -> Unit = { _, _ -> },
    onDeleteOwe: (oweId: String) -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    var selectedSpace by remember(tx.id) { mutableStateOf(tx.space) }
    var selectedTreatment by remember(tx.id) { mutableStateOf(tx.treatment) }
    var alwaysForPayee by remember(tx.id) { mutableStateOf(false) }
    val splitDrafts = remember(tx.id) { SplitDrafts() }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 18.dp),
    ) {
        Text(
            text = tx.name,
            style = MaterialTheme.typography.titleLarge,
            color = colors.ink,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.height(4.dp))
        val subline = buildList {
            add(formatBaht(tx.amountSatang, showPlus = tx.amountSatang > 0L))
            add(formatTxDateShort(tx.occurredAt))
            if (tx.provisional) add("Estimated from alert")
        }.joinToString(" · ")
        Text(
            text = subline,
            style = figureTextStyle(subline, MaterialTheme.typography.bodyMedium),
            color = if (tx.provisional) colors.warn else colors.muted,
        )
        tx.note?.takeIf { it.isNotBlank() }?.let { note ->
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = note,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }

        Spacer(modifier = Modifier.height(18.dp))
        SheetSectionLabel("SPACE")
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SelectChip(
                label = "Life",
                selected = selectedSpace == "personal",
                onClick = { selectedSpace = "personal" },
            )
            projects.forEach { project ->
                SelectChip(
                    label = project.title,
                    selected = selectedSpace == project.id,
                    onClick = { selectedSpace = project.id },
                )
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
        SheetSectionLabel("TREATMENT")
        Spacer(modifier = Modifier.height(8.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOfNotNull(
                // Only money the server already counts as income can stay income.
                ("income" to "Income").takeIf { tx.treatment == "income" },
                "spend" to "Spending",
                "debt" to "Paying off debt",
                "not_spending" to "Not spending",
            ).forEach { (value, label) ->
                val selected = selectedTreatment == value
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) colors.accentSoft else Color.Transparent)
                        .border(1.dp, if (selected) colors.accent else colors.line, RoundedCornerShape(12.dp))
                        .clickable { selectedTreatment = value }
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                        ),
                        color = if (selected) colors.accent else colors.ink,
                    )
                    if (selected) {
                        CheckGlyph(color = colors.accent)
                    }
                }
            }
        }

        if (!isGenericPayee(tx.name)) {
            Spacer(modifier = Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        text = "Always for this payee",
                        style = MaterialTheme.typography.bodyLarge,
                        color = colors.ink,
                    )
                    Text(
                        text = "Save a rule for future transactions from ${tx.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Switch(
                    checked = alwaysForPayee,
                    onCheckedChange = { alwaysForPayee = it },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = colors.onAccent,
                        checkedTrackColor = colors.accent,
                    ),
                )
            }
        }

        if (!errorMessage.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = errorMessage,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }

        MoneyTxOweSection(
            tx = tx,
            drafts = splitDrafts,
            contacts = contacts,
            isBusy = txOweBusy,
            errorMessage = txOweError,
            onCreateContact = onCreateContact,
            onDeleteOwe = onDeleteOwe,
        )

        Spacer(modifier = Modifier.height(18.dp))
        Button(
            onClick = {
                val save = { onSave(selectedSpace, selectedTreatment, alwaysForPayee) }
                if (splitDrafts.entries.isEmpty()) {
                    save()
                } else {
                    // The split goes first: the sheet closes on save, and a failure must stay visible.
                    splitDrafts.requests(tx, selectedSpace)?.let { requests ->
                        onSaveTxOwes(requests) {
                            splitDrafts.entries.clear()
                            save()
                        }
                    }
                }
            },
            enabled = !isSaving && !txOweBusy,
            colors = ButtonDefaults.buttonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(if (isSaving || txOweBusy) "Saving…" else "Save")
        }
    }
}

@Composable
private fun SheetSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = EverythingThemeTokens.colors.muted,
    )
}

@Composable
private fun SelectChip(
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
            .padding(horizontal = 14.dp, vertical = 7.dp),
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
