package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthPayeeDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatShortMonth
import com.fromsukong.everything.money.formatStatementDate
import com.fromsukong.everything.money.formatTxDateShort
import com.fromsukong.everything.money.treatmentLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneySegment
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.figureTextStyle
import kotlin.math.abs
import kotlin.math.roundToInt

private const val BUDGET_WARN_RATIO = 0.85f

internal data class MoneyBudgetBarItem(
    val spaceKey: String,
    val label: String,
    val spentSatang: Long,
    val budgetSatang: Long?,
    val leftSatang: Long?,
)

internal fun buildBudgetBarItems(state: MainUiState): List<MoneyBudgetBarItem> {
    fun resolveMonth(spaceKey: String): MoneyMonthDto? =
        state.moneySpaceMonths[spaceKey] ?: state.moneyMonth?.takeIf { it.space == spaceKey }

    fun toItem(spaceKey: String, label: String): MoneyBudgetBarItem {
        val month = resolveMonth(spaceKey)
        val spent = month?.spentSatang ?: 0L
        val budget = month?.budgetSatang?.takeIf { it > 0L }
        val left = month?.leftSatang ?: budget?.let { it - spent }
        return MoneyBudgetBarItem(
            spaceKey = spaceKey,
            label = label,
            spentSatang = spent,
            budgetSatang = budget,
            leftSatang = left,
        )
    }

    return buildList {
        add(toItem("personal", "Personal"))
        state.activeProjects.forEach { project ->
            add(toItem(project.id, project.title))
        }
    }
}

internal fun computeBudgetRatio(spentSatang: Long, budgetSatang: Long?): Float {
    val budget = budgetSatang?.takeIf { it > 0L } ?: return 0f
    if (spentSatang <= 0L) return 0f
    return (spentSatang.toFloat() / budget.toFloat()).coerceIn(0f, 1f)
}

internal fun computeShareFraction(valueSatang: Long?, totalSatang: Long): Float {
    if (valueSatang == null || valueSatang <= 0L || totalSatang <= 0L) return 0f
    return (valueSatang.toFloat() / totalSatang.toFloat()).coerceIn(0.02f, 1f)
}

internal fun formatSharePercent(valueSatang: Long, totalSatang: Long): String {
    if (valueSatang <= 0L || totalSatang <= 0L) return "0%"
    val pct = (valueSatang.toDouble() * 100.0) / totalSatang.toDouble()
    return if (pct < 1.0) "<1%" else "${pct.roundToInt()}%"
}

@Composable
internal fun MoneySegmentTabs(
    selected: MoneySegment,
    onSelect: (MoneySegment) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    val outerShape = RoundedCornerShape(10.dp)
    val innerShape = RoundedCornerShape(8.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(top = 10.dp, bottom = 6.dp)
            .clip(outerShape)
            .background(colors.softFill)
            .padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        MoneySegment.entries.forEach { segment ->
            val isSelected = segment == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(innerShape)
                    .then(
                        if (isSelected) {
                            Modifier
                                .background(colors.sheet)
                                .border(1.dp, colors.line, innerShape)
                        } else {
                            Modifier
                        },
                    )
                    .testTag("money_segment_${segment.name.lowercase()}")
                    .selectable(
                        selected = isSelected,
                        role = Role.Tab,
                        onClick = { onSelect(segment) },
                    )
                    .padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = segment.label,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (isSelected) colors.ink else colors.muted,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
internal fun MoneyProgressBar(
    fraction: Float,
    fillColor: Color,
    modifier: Modifier = Modifier,
    height: Dp = 6.dp,
    trackColor: Color = EverythingThemeTokens.colors.line,
) {
    val pill = RoundedCornerShape(999.dp)
    val clamped = fraction.coerceIn(0f, 1f)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(pill)
            .background(trackColor),
    ) {
        if (clamped > 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth(clamped)
                    .fillMaxHeight()
                    .clip(pill)
                    .background(fillColor),
            )
        }
    }
}

@Composable
internal fun MoneyHeroSection(
    month: MoneyMonthDto?,
    canEditBudget: Boolean,
    onOpenBudget: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val spent = month?.spentSatang ?: 0L
    val budget = month?.budgetSatang?.takeIf { it > 0L }
    val left = month?.leftSatang ?: budget?.let { it - spent }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .then(if (canEditBudget) Modifier.clickable(onClick = onOpenBudget) else Modifier)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (budget != null && left != null) {
            val isOver = left < 0L
            val ratio = computeBudgetRatio(spent, budget)
            val barColor = when {
                isOver -> colors.danger
                ratio >= BUDGET_WARN_RATIO -> colors.warn
                else -> colors.accentGraphic
            }
            val heroText = if (isOver) "${formatBaht(abs(left))} over" else "${formatBaht(left)} left"
            Text(
                text = heroText,
                style = figureTextStyle(heroText, MaterialTheme.typography.headlineLarge),
                color = if (isOver) colors.danger else colors.ink,
            )
            MoneyProgressBar(
                fraction = ratio,
                fillColor = barColor,
                height = 8.dp,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val spentText = "${formatBaht(spent)} spent"
                Text(
                    text = spentText,
                    style = figureTextStyle(spentText, MaterialTheme.typography.bodySmall),
                    color = colors.muted,
                )
                val budgetText = "of ${formatBaht(budget)}"
                Text(
                    text = budgetText,
                    style = figureTextStyle(budgetText, MaterialTheme.typography.bodySmall),
                    color = colors.muted,
                )
            }
        } else {
            val heroText = "${formatBaht(spent)} spent"
            Text(
                text = heroText,
                style = figureTextStyle(heroText, MaterialTheme.typography.headlineLarge),
                color = colors.ink,
            )
            MoneyProgressBar(
                fraction = 0f,
                fillColor = colors.accentGraphic,
                height = 6.dp,
            )
            if (canEditBudget) {
                Text(
                    text = "Set budget",
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.accent,
                )
            }
        }
        val provisional = month?.provisionalSatang ?: 0L
        if (provisional > 0L) {
            val provisionalText = "${formatBaht(provisional)} estimated from alerts"
            Text(
                text = provisionalText,
                style = figureTextStyle(provisionalText, MaterialTheme.typography.bodySmall),
                color = colors.warn,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        month?.statementThrough?.takeIf { it.isNotBlank() }?.let { through ->
            val statementText = "Statement to ${formatStatementDate(through)}"
            Text(
                text = statementText,
                style = figureTextStyle(statementText, MaterialTheme.typography.bodySmall),
                color = colors.muted,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun MoneyMonthSwitcher(
    monthLabel: String,
    onPrevMonth: () -> Unit,
    onNextMonth: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = EverythingThemeTokens.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = "‹",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.muted,
            modifier = Modifier
                .semantics { contentDescription = "Previous month" }
                .clickable(onClick = onPrevMonth)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
        Text(
            text = monthLabel,
            style = figureTextStyle(monthLabel, MaterialTheme.typography.titleMedium),
            color = colors.ink,
        )
        Text(
            text = "›",
            style = MaterialTheme.typography.headlineSmall,
            color = colors.muted,
            modifier = Modifier
                .semantics { contentDescription = "Next month" }
                .clickable(onClick = onNextMonth)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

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
    val maxBarHeight = 48.dp

    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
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
                Spacer(modifier = Modifier.height(5.dp))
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
internal fun MoneyBudgetBarRow(
    item: MoneyBudgetBarItem,
    onClick: () -> Unit,
) {
    val colors = EverythingThemeTokens.colors
    val budget = item.budgetSatang
    val left = item.leftSatang
    val isOver = left != null && left < 0L
    val ratio = computeBudgetRatio(item.spentSatang, budget)
    val barColor = when {
        isOver -> colors.danger
        ratio >= BUDGET_WARN_RATIO -> colors.warn
        else -> colors.accentGraphic
    }
    val valueText = when {
        budget != null && isOver -> "${formatBaht(abs(left))} over"
        budget != null -> "${formatBaht(item.spentSatang)} / ${formatBaht(budget)}"
        item.spentSatang > 0L -> "${formatBaht(item.spentSatang)} · Set"
        else -> "Set"
    }
    val valueColor = when {
        isOver -> colors.danger
        budget == null -> colors.accent
        else -> colors.muted
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit ${item.label} budget", onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = item.label,
                style = MaterialTheme.typography.bodyMedium,
                color = colors.ink,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = valueText,
                style = figureTextStyle(valueText, MaterialTheme.typography.bodySmall),
                color = valueColor,
                maxLines = 1,
            )
        }
        MoneyProgressBar(
            fraction = ratio,
            fillColor = barColor,
            height = 5.dp,
        )
    }
}

@Composable
internal fun MoneyPayeeBarRow(
    payee: MoneyMonthPayeeDto,
    maxSpentSatang: Long,
) {
    val colors = EverythingThemeTokens.colors
    val fraction = if (payee.spentSatang > 0L && maxSpentSatang > 0L) {
        (payee.spentSatang.toFloat() / maxSpentSatang.toFloat()).coerceIn(0.04f, 1f)
    } else {
        0f
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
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
        MoneyProgressBar(
            fraction = fraction,
            fillColor = colors.accentGraphic,
            height = 6.dp,
            trackColor = colors.softFill,
        )
    }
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
                val totalText = "of ${formatBaht(abs(tx.amountSatang))}"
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
