package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar

@Composable
fun ContactsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onAddContact: () -> Unit,
    onSelectContact: (ContactDto) -> Unit,
    onRefresh: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val contacts = state.moneyOwes.contacts
    val error = state.moneyOwes.error

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_contacts",
        header = {
            HeaderBar(
                leadingText = "Contacts",
                onBack = onBack,
                onAdd = onAddContact,
                addContentDescription = "Add contact",
            )
        },
    ) {

        if (!error.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = error,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                    modifier = Modifier.weight(1f).padding(end = 12.dp),
                )
                Text(
                    text = "Retry",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(role = Role.Button, onClick = onRefresh)
                        .padding(vertical = 4.dp),
                )
            }
            HairlineDivider()
        }

        if (contacts.isEmpty()) {
            if (error.isNullOrBlank()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "No contacts yet",
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.ink,
                    )
                    Text(
                        text = "Keep track of people you split bills with or owe money to.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.muted,
                    )
                    Text(
                        text = "Add your first contact",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                        modifier = Modifier
                            .clickable(role = Role.Button, onClick = onAddContact)
                            .padding(vertical = 4.dp),
                    )
                }
            }
        } else {
            contacts.forEach { contact ->
                ContactListRow(
                    contact = contact,
                    onClick = { onSelectContact(contact) },
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ContactListRow(
    contact: ContactDto,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val statusColor = when {
        contact.balanceSatang > 0L -> colors.success
        contact.balanceSatang < 0L -> colors.danger
        else -> colors.muted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = contact.name,
                style = MaterialTheme.typography.bodyLarge,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            contact.note?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Text(
            text = formatContactBalanceStatus(contact.balanceSatang),
            style = MaterialTheme.typography.bodyMedium,
            color = statusColor,
            maxLines = 1,
        )
    }
    HairlineDivider()
}
