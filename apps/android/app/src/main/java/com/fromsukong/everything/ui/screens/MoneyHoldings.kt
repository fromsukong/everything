package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatHoldingDate
import com.fromsukong.everything.money.formatQuantity
import com.fromsukong.everything.money.oldestPriceLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import java.time.LocalDate

@Composable
internal fun MoneyHoldingsSection(
    holdings: MoneyHoldingsDto?,
    errorMessage: String?,
    today: LocalDate,
    onAdd: () -> Unit,
    onSelect: (MoneyHoldingDto) -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    SectionHeader(title = "HOLDINGS") {
        Text(
            text = "Add",
            style = MaterialTheme.typography.labelLarge,
            color = colors.accent,
            modifier = Modifier
                .clickable(onClickLabel = "Add holding", onClick = onAdd)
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
    val rows = holdings?.holdings.orEmpty()
    if (holdings == null || rows.isEmpty()) {
        Text(
            text = if (holdings == null) "Not loaded yet." else "Add a balance to see what you own.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
        )
        HairlineDivider()
        return
    }
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp)) {
        val totalText = "${formatBaht(holdings.totalSatang)} total"
        Text(
            text = totalText,
            style = figureTextStyle(totalText, MaterialTheme.typography.headlineSmall),
            color = colors.ink,
        )
        if (holdings.unpriced > 0) {
            Text(
                text = "${holdings.unpriced} without a price, not counted",
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
            )
        }
        oldestPriceLabel(rows)?.let { time ->
            Text(
                text = "Prices as of $time",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
            )
        }
    }
    HairlineDivider()
    rows.forEach { holding -> MoneyHoldingRow(holding, today, onClick = { onSelect(holding) }) }
}

@Composable
private fun MoneyHoldingRow(holding: MoneyHoldingDto, today: LocalDate, onClick: () -> Unit) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = "${holding.asset} · ${holding.place}",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${formatQuantity(holding.quantity)} · as of ${formatHoldingDate(holding.asOf, today)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        val value = holding.valueSatang
        val valueText = if (value != null) formatBaht(value) else "No price"
        Text(
            text = valueText,
            style = if (value != null) {
                figureTextStyle(valueText, MaterialTheme.typography.bodyMedium)
            } else {
                MaterialTheme.typography.bodyMedium
            },
            color = if (value != null) colors.ink else colors.muted,
            maxLines = 1,
        )
    }
    HairlineDivider()
}
