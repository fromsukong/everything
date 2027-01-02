package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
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
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyMonthPayeeDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatShortMonth
import com.fromsukong.everything.money.formatTxDateShort
import com.fromsukong.everything.money.treatmentLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.figureTextStyle

@Composable
internal fun MoneyHistoryBars(
    history: List<MoneyHistoryPointDto>,
    selectedMonth: String,
    onSelectMonth: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (history.isEmpty()) return
    val colors = EverythingThemeTokens.colors
    val maxSpent = history.maxOfOrNull { it.spentSatang.coerceAtLeast(0L) }?.coerceAtLeast(1L) ?: 1L
    val maxBarHeight = 64.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.Bottom,
    ) {
        history.forEach { point ->
            val selected = point.month == selectedMonth
            val fraction = (point.spentSatang.coerceAtLeast(0L).toFloat() / maxSpent.toFloat())
                .let { if (point.spentSatang <= 0L) 0.08f else it.coerceIn(0.14f, 1f) }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clickable { onSelectMonth(point.month) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(maxBarHeight),
                    contentAlignment = Alignment.BottomCenter,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.68f)
                            .height(maxBarHeight * fraction)
                            .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp))
                            .background(if (selected) colors.accentGraphic else colors.line),
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                val monthLabel = formatShortMonth(point.month)
                Text(
                    text = monthLabel,
                    style = figureTextStyle(
                        monthLabel,
                        MaterialTheme.typography.labelMedium.copy(
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        ),
                    ),
                    color = if (selected) colors.ink else colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MoneyPayeeRow(payee: MoneyMonthPayeeDto) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = payee.name,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (payee.count > 1) {
            Spacer(modifier = Modifier.width(8.dp))
            val countText = "${payee.count}×"
            Text(
                text = countText,
                style = figureTextStyle(countText, MaterialTheme.typography.bodySmall),
                color = colors.muted,
                maxLines = 1,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        val amountText = formatBaht(payee.spentSatang)
        Text(
            text = amountText,
            style = figureTextStyle(amountText, MaterialTheme.typography.bodyMedium),
            color = colors.ink,
            maxLines = 1,
        )
    }
    HairlineDivider()
}

@Composable
internal fun MoneySimpleAmountRow(label: String, amountSatang: Long) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = colors.muted,
        )
        val amountText = formatBaht(amountSatang)
        Text(
            text = amountText,
            style = figureTextStyle(amountText, MaterialTheme.typography.bodyMedium),
            color = colors.ink,
        )
    }
    HairlineDivider()
}

@Composable
internal fun MoneyTxRow(
    tx: MoneyMonthTxDto,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val metaParts = buildList {
        add(formatTxDateShort(tx.occurredAt))
        if (tx.provisional) add("Estimated")
        if (tx.treatment == "debt" || tx.treatment == "not_spending") add(treatmentLabel(tx.treatment))
    }
    val amountColor = when {
        tx.treatment == "income" -> colors.success
        tx.treatment == "debt" || tx.treatment == "not_spending" -> colors.muted
        else -> colors.ink
    }
    val hasOwes = tx.owes.isNotEmpty()
    val displayAmount = if (hasOwes) tx.effectiveMyAmountSatang else tx.amountSatang
    val amountText = when {
        displayAmount > 0L -> formatBaht(displayAmount, showPlus = true)
        else -> formatBaht(displayAmount)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = tx.name,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val subline = buildList {
                tx.note?.takeIf { it.isNotBlank() }?.let(::add)
                add(metaParts.joinToString(" · "))
            }.joinToString(" · ")
            Text(
                text = subline,
                style = MaterialTheme.typography.bodySmall,
                color = if (tx.provisional) colors.warn else colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = amountText,
                style = figureTextStyle(amountText, MaterialTheme.typography.bodyMedium),
                color = amountColor,
                maxLines = 1,
            )
            if (hasOwes) {
                val totalText = "of ${formatBaht(kotlin.math.abs(tx.amountSatang))}"
                Text(
                    text = totalText,
                    style = figureTextStyle(totalText, MaterialTheme.typography.bodySmall),
                    color = colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
    HairlineDivider()
}
