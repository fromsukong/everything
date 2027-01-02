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
    if (!errorMessage.isNullOrBlank()) {
        Text(
            text = errorMessage,
            style = MaterialTheme.typography.bodySmall,
            color = colors.warn,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
        )
    }

    val rawRows = holdings?.holdings.orEmpty()
    val sortedRows = rawRows.sortedWith(
        compareBy<MoneyHoldingDto> { it.valueSatang == null }
            .thenByDescending { it.valueSatang ?: 0L },
    )
    val pricedSum = sortedRows.sumOf { (it.valueSatang ?: 0L).coerceAtLeast(0L) }
    val shareTotal = holdings?.totalSatang?.takeIf { it > 0L } ?: pricedSum

    if (holdings != null && sortedRows.isNotEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            val totalText = formatBaht(holdings.totalSatang)
            Text(
                text = totalText,
                style = figureTextStyle(totalText, MaterialTheme.typography.headlineLarge),
                color = colors.ink,
            )
            if (holdings.unpriced > 0) {
                Text(
                    text = "${holdings.unpriced} unpriced",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.warn,
                    maxLines = 1,
                )
            }
            oldestPriceLabel(sortedRows)?.let { time ->
                Text(
                    text = "Prices as of $time",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 1,
                )
            }
        }
        HairlineDivider()
    }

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

    if (holdings == null || sortedRows.isEmpty()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = if (holdings == null) "Not loaded yet" else "No holdings yet",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
            )
            if (holdings != null) {
                Text(
                    text = "Add holding",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                    modifier = Modifier
                        .clickable(onClick = onAdd)
                        .padding(vertical = 2.dp),
                )
            }
        }
        HairlineDivider()
        return
    }

    sortedRows.forEach { holding ->
        MoneyHoldingRow(
            holding = holding,
            totalSatang = shareTotal,
            today = today,
            onClick = { onSelect(holding) },
        )
    }
}

@Composable
private fun MoneyHoldingRow(
    holding: MoneyHoldingDto,
    totalSatang: Long,
    today: LocalDate,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val value = holding.valueSatang
    val shareFraction = computeShareFraction(value, totalSatang)
    val shareText = if (value != null && value > 0L && totalSatang > 0L) {
        formatSharePercent(value, totalSatang)
    } else {
        null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = "${holding.asset} · ${holding.place}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${formatQuantity(holding.quantity)} · ${formatHoldingDate(holding.asOf, today)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(horizontalAlignment = Alignment.End) {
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
                if (shareText != null) {
                    Text(
                        text = shareText,
                        style = figureTextStyle(shareText, MaterialTheme.typography.bodySmall),
                        color = colors.muted,
                        maxLines = 1,
                    )
                }
            }
        }
        MoneyProgressBar(
            fraction = shareFraction,
            fillColor = colors.accentGraphic,
            height = 5.dp,
        )
    }
    HairlineDivider()
}
