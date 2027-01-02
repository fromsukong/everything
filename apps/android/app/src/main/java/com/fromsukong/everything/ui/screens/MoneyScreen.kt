package com.fromsukong.everything.ui.screens

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.money.currentMonthKey
import com.fromsukong.everything.money.formatMonthLabel
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneySegment
import com.fromsukong.everything.ui.components.FixedHeaderScaffold
import com.fromsukong.everything.ui.components.HairlineDivider
import com.fromsukong.everything.ui.components.HeaderBar
import com.fromsukong.everything.ui.components.SectionHeader
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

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
    onSelectSegment: (MoneySegment) -> Unit = {},
    onOpenBudgetForSpace: ((String) -> Unit)? = null,
) {
    val colors = EverythingThemeTokens.colors
    var activeSegment by remember(state.moneySegment) { mutableStateOf(state.moneySegment) }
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
        MoneySegmentTabs(
            selected = activeSegment,
            onSelect = { segment ->
                activeSegment = segment
                onSelectSegment(segment)
            },
        )

        when (activeSegment) {
            MoneySegment.SPENDING -> {
                if (!state.moneyError.isNullOrBlank()) {
                    Text(
                        text = state.moneyError,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.warn,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                }

                MoneyMonthSwitcher(
                    monthLabel = formatMonthLabel(monthKey),
                    onPrevMonth = onPrevMonth,
                    onNextMonth = onNextMonth,
                )

                MoneyHeroSection(
                    month = month,
                    canEditBudget = !isAllSpace,
                    onOpenBudget = onOpenBudget,
                )

                if (month != null && month.history.isNotEmpty()) {
                    MoneyHistoryBars(
                        history = month.history,
                        selectedMonth = monthKey,
                        onSelectMonth = onSelectMonth,
                    )
                }
                HairlineDivider()

                // Budgets: Personal and each active project as compact bars.
                val budgetItems = buildBudgetBarItems(state)
                if (budgetItems.isNotEmpty()) {
                    SectionHeader(title = "BUDGETS")
                    budgetItems.forEach { item ->
                        MoneyBudgetBarRow(
                            item = item,
                            onClick = {
                                if (onOpenBudgetForSpace != null) {
                                    onOpenBudgetForSpace(item.spaceKey)
                                } else {
                                    onOpenBudget()
                                }
                            },
                        )
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HairlineDivider()
                }

                // Where it went: horizontal bars by amount.
                val payees = month?.payees
                    .orEmpty()
                    .sortedByDescending { it.spentSatang }
                    .take(8)
                if (payees.isNotEmpty()) {
                    val maxPayeeSatang = payees.maxOfOrNull { it.spentSatang.coerceAtLeast(0L) }?.coerceAtLeast(1L) ?: 1L
                    SectionHeader(title = "WHERE IT WENT")
                    payees.forEach { payee ->
                        MoneyPayeeBarRow(payee = payee, maxSpentSatang = maxPayeeSatang)
                    }
                    Spacer(modifier = Modifier.height(6.dp))
                    HairlineDivider()
                }

                // Transactions newest first.
                val transactions = month?.transactions.orEmpty()
                SectionHeader(title = "TRANSACTIONS")
                if (transactions.isEmpty()) {
                    Text(
                        text = if (state.moneyLoading) "Loading…" else "No transactions",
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

                // Not spending (card paid off, own transfers).
                val debtPaid = month?.debtPaidSatang ?: 0L
                val ownTransfer = month?.ownTransferSatang ?: 0L
                if (debtPaid > 0L || ownTransfer > 0L) {
                    SectionHeader(title = "NOT SPENDING")
                    if (debtPaid > 0L) {
                        MoneySimpleAmountRow(label = "Card paid off", amountSatang = debtPaid)
                    }
                    if (ownTransfer > 0L) {
                        MoneySimpleAmountRow(label = "Own transfers", amountSatang = ownTransfer)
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

                // Capture sources at the bottom.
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
                val summaryLine = buildSummaryLine(state)
                if (summaryLine.isNotEmpty()) {
                    Text(
                        text = summaryLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.muted,
                        maxLines = 1,
                        modifier = Modifier
                            .padding(horizontal = 20.dp)
                            .padding(top = 10.dp, bottom = 24.dp),
                    )
                } else {
                    Spacer(modifier = Modifier.height(24.dp))
                }
            }

            MoneySegment.WEALTH -> {
                MoneyHoldingsSection(
                    holdings = state.moneyHoldings,
                    errorMessage = state.moneyHoldingsError,
                    today = state.todayBkk,
                    onAdd = onAddHolding,
                    onSelect = onSelectHolding,
                )
                Spacer(modifier = Modifier.height(24.dp))
            }
        }
    }
}

private fun buildSummaryLine(state: MainUiState): String = buildList {
    val notifCount = state.moneySummary?.notificationCount
    val stmtCount = state.moneySummary?.statementCount
    if (notifCount != null && stmtCount != null) {
        add("$notifCount alerts · $stmtCount statements")
    }
    val last = formatLastCapture(state.moneySummary)
    if (last != "—") add("last $last")
    if (state.pendingOutboxCount > 0) add("${state.pendingOutboxCount} pending")
}.joinToString(" · ")

internal fun formatLastCapture(summary: MoneySummaryDto?): String {
    val latest = listOfNotNull(summary?.lastNotificationAt, summary?.lastStatementAt)
        .mapNotNull { runCatching { Instant.parse(it.trim()) }.getOrNull() }
        .maxOrNull()
        ?: return "—"
    return CaptureTimeFormatter.format(latest.atZone(BangkokZone))
}
