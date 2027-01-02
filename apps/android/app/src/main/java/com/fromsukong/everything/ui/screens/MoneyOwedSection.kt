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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.computeOweTotals
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatContactBalanceStatus
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle

@Composable
internal fun MoneyOwedSection(
    contacts: List<ContactDto>,
    owedToMeOverrideSatang: Long?,
    iOweOverrideSatang: Long?,
    errorMessage: String?,
    onAddPerson: () -> Unit,
    onSelectPerson: (ContactDto) -> Unit,
    onRecordCashPayment: () -> Unit,
    onTheyPaidForMe: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val (computedOwedToMe, computedIOwe) = computeOweTotals(contacts)
    val owedToMe = owedToMeOverrideSatang ?: computedOwedToMe
    val iOwe = iOweOverrideSatang ?: computedIOwe

    SectionHeader(title = "OWED") {
        Text(
            text = "Add person",
            style = MaterialTheme.typography.labelLarge,
            color = colors.accent,
            modifier = Modifier
                .clickable(onClickLabel = "Add person", onClick = onAddPerson)
                .padding(start = 16.dp),
        )
    }

    if (!errorMessage.isNullOrBlank()) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
        ) {
            Column {
                Text(
                    text = "Owed to you",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                val owedText = formatBaht(owedToMe)
                Text(
                    text = owedText,
                    style = figureTextStyle(
                        owedText,
                        MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    ),
                    color = if (owedToMe > 0L) colors.accent else colors.ink,
                )
            }
            Column {
                Text(
                    text = "You owe",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                )
                val oweText = formatBaht(iOwe)
                Text(
                    text = oweText,
                    style = figureTextStyle(
                        oweText,
                        MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold),
                    ),
                    color = if (iOwe > 0L) colors.warn else colors.ink,
                )
            }
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            Text(
                text = "Record cash payment",
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                modifier = Modifier
                    .clickable(onClick = onRecordCashPayment)
                    .padding(vertical = 4.dp),
            )
            Text(
                text = "They paid for me",
                style = MaterialTheme.typography.labelMedium,
                color = colors.accent,
                modifier = Modifier
                    .clickable(onClick = onTheyPaidForMe)
                    .padding(vertical = 4.dp),
            )
        }
    }
    HairlineDivider()

    if (contacts.isEmpty()) {
        Text(
            text = "No people yet. Add someone or split a transaction.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
        HairlineDivider()
        return
    }

    contacts.forEach { contact ->
        MoneyContactRow(contact = contact, onClick = { onSelectPerson(contact) })
    }
}

@Composable
private fun MoneyContactRow(
    contact: ContactDto,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val statusColor = when {
        contact.balanceSatang > 0L -> colors.accent
        contact.balanceSatang < 0L -> colors.warn
        else -> colors.muted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = contact.name,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            contact.note?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        val balanceText = formatContactBalanceStatus(contact.balanceSatang)
        Text(
            text = balanceText,
            style = figureTextStyle(balanceText, MaterialTheme.typography.bodyMedium),
            color = statusColor,
            maxLines = 1,
        )
    }
    HairlineDivider()
}
