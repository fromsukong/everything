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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.money.currentMonthKey
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatMonthLabel
import com.fromsukong.everything.money.formatStatementDate
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import com.fromsukong.everything.ui.figureTextStyle
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs

private val CaptureTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM HH:mm", Locale.US)

@Composable
fun MoneyScreen(
    state: MainUiState,
    onOpenSpaces: () -> Unit = {},
    onPrevMonth: () -> Unit = {},
    onNextMonth: () -> Unit = {},
    onSelectMonth: (String) -> Unit = {},
    onOpenBudget: () -> Unit = {},
    onSelectTransaction: (MoneyMonthTxDto) -> Unit = {},
    onAddHolding: () -> Unit = {},
    onSelectHolding: (MoneyHoldingDto) -> Unit = {},
    onAddPerson: () -> Unit = {},
    onSelectPerson: (ContactDto) -> Unit = {},
    onRecordCashPayment: () -> Unit = {},
    onTheyPaidForMe: () -> Unit = {},
    onOpenNotificationAccessSettings: () -> Unit,
    onChooseApps: () -> Unit,
    onImportStatement: () -> Unit,
    modifier: Modifier = Modifier,
    onBack: () -> Unit = {},
) {
    val colors = EverythingThemeTokens.colors
    val monthKey = state.moneyMonthKey ?: currentMonthKey(state.todayBkk)
    val month = state.moneyMonth
    val isAllSpace = state.effectiveSpace == SpaceSelection.All
    val watchingCount = state.moneyApps.count { it.enabled }

    FixedHeaderScaffold(
        modifier = modifier,
        contentTestTag = "scroll_money",
        header = {
            HeaderBar(
                leadingText = "Wealth",
                selectedSpace = state.effectiveSpace,
                selectedProject = state.selectedProject,
                onOpenSpaces = onOpenSpaces,
                onBack = onBack,
            )
        },
    ) {

        if (!state.moneyError.isNullOrBlank()) {
            Text(
                text = state.moneyError,
                style = MaterialTheme.typography.bodySmall,
                color = colors.warn,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }

        // Month switcher: ‹ Jan 2027 ›
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "‹",
                style = MaterialTheme.typography.headlineSmall,
                color = colors.muted,
                modifier = Modifier
                    .clickable(onClick = onPrevMonth)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
            val monthLabel = formatMonthLabel(monthKey)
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
                    .clickable(onClick = onNextMonth)
                    .padding(horizontal = 12.dp, vertical = 4.dp),
            )
        }

        // Hero: left to spend (with budget) OR spent (no budget)
        val spent = month?.spentSatang ?: 0L
        val budget = month?.budgetSatang
        val left = month?.leftSatang
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (!isAllSpace) Modifier.clickable(onClick = onOpenBudget) else Modifier)
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            if (budget != null && left != null) {
                val isOver = left < 0L
                val heroText = if (isOver) "${formatBaht(abs(left))} over" else "${formatBaht(left)} left"
                Text(
                    text = heroText,
                    style = figureTextStyle(heroText, MaterialTheme.typography.headlineLarge),
                    color = if (isOver) colors.danger else colors.ink,
                )
                Spacer(modifier = Modifier.height(4.dp))
                val breakdownText = "${formatBaht(spent)} spent of ${formatBaht(budget)}"
                Text(
                    text = breakdownText,
                    style = figureTextStyle(breakdownText, MaterialTheme.typography.bodyMedium),
                    color = colors.muted,
                )
            } else {
                val heroText = "${formatBaht(spent)} spent"
                Text(
                    text = heroText,
                    style = figureTextStyle(heroText, MaterialTheme.typography.headlineLarge),
                    color = colors.ink,
                )
                if (!isAllSpace) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = "Set a budget",
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.accent,
                    )
                }
            }
            if ((month?.provisionalSatang ?: 0L) > 0L) {
                Spacer(modifier = Modifier.height(4.dp))
                val provisionalText = "includes ${formatBaht(month?.provisionalSatang ?: 0L)} estimated from alerts"
                Text(
                    text = provisionalText,
                    style = figureTextStyle(provisionalText, MaterialTheme.typography.bodySmall),
                    color = colors.warn,
                )
            }
            month?.statementThrough?.takeIf { it.isNotBlank() }?.let { through ->
                Spacer(modifier = Modifier.height(2.dp))
                val statementText = "Statement to ${formatStatementDate(through)}"
                Text(
                    text = statementText,
                    style = figureTextStyle(statementText, MaterialTheme.typography.bodySmall),
                    color = colors.muted,
                )
            }
        }

        // Six-month spend bars
        if (month != null && month.history.isNotEmpty()) {
            MoneyHistoryBars(
                history = month.history,
                selectedMonth = monthKey,
                onSelectMonth = onSelectMonth,
            )
            HairlineDivider()
        }

        // Where it went (payees)
        val payees = month?.payees.orEmpty()
        if (payees.isNotEmpty()) {
            SectionHeader(title = "WHERE IT WENT")
            payees.take(8).forEach { payee ->
                MoneyPayeeRow(payee = payee)
            }
        }

        // Not spending (card paid off, own transfers)
        val debtPaid = month?.debtPaidSatang ?: 0L
        val ownTransfer = month?.ownTransferSatang ?: 0L
        if (debtPaid > 0L || ownTransfer > 0L) {
            SectionHeader(title = "NOT SPENDING")
            if (debtPaid > 0L) {
                MoneySimpleAmountRow(label = "Card paid off", amountSatang = debtPaid)
            }
            if (ownTransfer > 0L) {
                MoneySimpleAmountRow(label = "Moved between own accounts", amountSatang = ownTransfer)
            }
        }

        // People who owe you / whom you owe.
        MoneyOwedSection(
            contacts = state.moneyOwes.contacts,
            owedToMeOverrideSatang = month?.owedToMeSatang?.takeIf { state.moneyOwes.contacts.isEmpty() },
            iOweOverrideSatang = month?.iOweSatang?.takeIf { state.moneyOwes.contacts.isEmpty() },
            errorMessage = state.moneyOwes.error,
            onAddPerson = onAddPerson,
            onSelectPerson = onSelectPerson,
            onRecordCashPayment = onRecordCashPayment,
            onTheyPaidForMe = onTheyPaidForMe,
        )

        // What is owned; above the transactions, which can run long.
        MoneyHoldingsSection(
            holdings = state.moneyHoldings,
            errorMessage = state.moneyHoldingsError,
            today = state.todayBkk,
            onAdd = onAddHolding,
            onSelect = onSelectHolding,
        )

        // Transactions newest first
        val transactions = month?.transactions.orEmpty()
        SectionHeader(title = "TRANSACTIONS")
        if (transactions.isEmpty()) {
            Text(
                text = if (state.moneyLoading) "Loading…" else "No transactions for this month yet.",
                style = MaterialTheme.typography.bodyMedium,
                color = colors.muted,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
            )
            HairlineDivider()
        } else {
            transactions.forEach { tx ->
                MoneyTxRow(
                    tx = tx,
                    onClick = { onSelectTransaction(tx) },
                )
            }
        }

        // Sources (capture settings moved to the bottom)
        SectionHeader(title = "SOURCES")
        if (!state.moneyAccessGranted) {
            QuietActionRow(
                label = "Allow notification access",
                action = "Open",
                onClick = onOpenNotificationAccessSettings,
            )
        }
        val appsLabel = when {
            !state.moneyAccessGranted -> "Choose apps"
            watchingCount == 1 -> "Watching 1 app"
            watchingCount > 1 -> "Watching $watchingCount apps"
            else -> "Choose apps"
        }
        QuietActionRow(
            label = appsLabel,
            action = "Choose",
            onClick = onChooseApps,
        )
        QuietActionRow(
            label = "Import statement",
            action = "Import",
            onClick = onImportStatement,
        )
        val summaryLine = buildString {
            val notifCount = state.moneySummary?.notificationCount
            val stmtCount = state.moneySummary?.statementCount
            if (notifCount != null && stmtCount != null) {
                append("$notifCount alerts · $stmtCount statements")
            } else {
                append("Captured locally and uploaded to your server")
            }
            val last = formatLastCapture(state.moneySummary)
            if (last != "—") append(" · last $last")
            if (state.pendingOutboxCount > 0) append(" · ${state.pendingOutboxCount} pending")
        }
        Text(
            text = summaryLine,
            style = MaterialTheme.typography.bodySmall,
            color = colors.muted,
            modifier = Modifier.padding(horizontal = 20.dp).padding(top = 10.dp, bottom = 24.dp),
        )
    }
}

internal fun formatLastCapture(summary: MoneySummaryDto?): String {
    val latest = listOfNotNull(summary?.lastNotificationAt, summary?.lastStatementAt)
        .mapNotNull { runCatching { Instant.parse(it.trim()) }.getOrNull() }
        .maxOrNull()
        ?: return "—"
    return CaptureTimeFormatter.format(latest.atZone(BangkokZone))
}
