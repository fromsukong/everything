package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.ContactPhotoCache
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.money.formatLastMetLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.ContactAvatar
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import java.time.LocalDate

@Composable
fun ContactsScreen(
    state: MainUiState,
    onBack: () -> Unit,
    onAddContact: () -> Unit,
    onOpenContactDetail: (ContactDto) -> Unit,
    onRefresh: () -> Unit,
    onFetchContactPhoto: (String) -> Unit = {},
    photoCache: ContactPhotoCache? = null,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val contacts = state.moneyOwes.contacts
    val error = state.moneyOwes.error
    val today = state.todayBkk
    val photoSupported = state.moneyOwes.photoSupported
    val photoCacheEpoch = state.moneyOwes.photoCacheEpoch

    LaunchedEffect(Unit) {
        onRefresh()
    }

    LaunchedEffect(contacts, photoSupported) {
        if (photoSupported) {
            contacts.filter { it.hasPhoto }.forEach { contact ->
                onFetchContactPhoto(contact.id)
            }
        }
    }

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
                        text = "People you meet and split bills with will show up here.",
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
                    today = today,
                    photoCache = photoCache,
                    photoCacheEpoch = photoCacheEpoch,
                    onClick = { onOpenContactDetail(contact) },
                )
            }
        }

        Spacer(modifier = Modifier.height(24.dp))
    }
}

@Composable
private fun ContactListRow(
    contact: ContactDto,
    today: LocalDate,
    photoCache: ContactPhotoCache?,
    photoCacheEpoch: Long,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val statusColor = when {
        contact.balanceSatang > 0L -> colors.success
        contact.balanceSatang < 0L -> colors.danger
        else -> colors.muted
    }
    val secondary = buildList {
        contact.relationship?.trim()?.takeIf { it.isNotEmpty() }?.let(::add)
        add(formatLastMetLabel(contact.lastMetOn, today))
    }.joinToString(" \u00B7 ")
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ContactAvatar(
            contact = contact,
            cache = photoCache,
            epoch = photoCacheEpoch,
            size = 44.dp,
            initialsStyle = MaterialTheme.typography.titleSmall,
        )
        Spacer(modifier = Modifier.width(12.dp))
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
            Text(
                text = secondary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (contact.balanceSatang != 0L) {
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = formatContactBalanceStatus(contact.balanceSatang),
                style = MaterialTheme.typography.bodyMedium,
                color = statusColor,
                maxLines = 1,
            )
        }
    }
    HairlineDivider()
}
