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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.ui.EverythingThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BlockWithPeopleRow(
    people: List<BlockPersonDto>,
    contacts: List<ContactDto>,
    onCreateContact: suspend (name: String, clientId: String) -> Result<ContactDto>,
    onAddPerson: (ContactDto) -> Unit,
    onRemovePerson: (contactId: String) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    var showPicker by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "WITH",
            style = MaterialTheme.typography.labelSmall,
            color = colors.muted,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            people.forEach { person ->
                val displayName = contacts.firstOrNull { it.id == person.contactId }?.name
                    ?.trim()?.takeIf { it.isNotEmpty() }
                    ?: person.name.trim().takeIf { it.isNotEmpty() }
                    ?: "Unknown"
                val shape = RoundedCornerShape(999.dp)
                Row(
                    modifier = Modifier
                        .clip(shape)
                        .background(colors.accentSoft)
                        .border(1.dp, colors.accent.copy(alpha = 0.35f), shape)
                        .padding(start = 12.dp, end = 8.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                        color = colors.accent,
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = "×",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable { onRemovePerson(person.contactId) }
                            .semantics { contentDescription = "Remove $displayName" }
                            .padding(horizontal = 4.dp),
                    )
                }
            }
            val addShape = RoundedCornerShape(999.dp)
            Box(
                modifier = Modifier
                    .clip(addShape)
                    .background(Color.Transparent)
                    .border(1.dp, colors.line, addShape)
                    .clickable { showPicker = true }
                    .padding(horizontal = 12.dp, vertical = 5.dp),
            ) {
                Text(
                    text = "+ Add",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                    color = colors.muted,
                )
            }
        }
    }

    if (showPicker) {
        val attachedIds = people.mapTo(HashSet()) { it.contactId }
        ContactPickerDialog(
            title = "Add person to block",
            contacts = contacts,
            excludedIds = attachedIds,
            showBalances = false,
            onCreateContact = onCreateContact,
            onSelect = { contact ->
                showPicker = false
                onAddPerson(contact)
            },
            onDismiss = { showPicker = false },
        )
    }
}
