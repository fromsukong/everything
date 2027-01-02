package com.fromsukong.everything

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthPayeeDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.money.StatementImportScreen
import com.fromsukong.everything.money.StatementImportUiState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.HoldingSheetState
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneySegment
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MoneyScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoApps = listOf(
        BankAppEntry("com.example.bank.one", "Example Bank", suggested = true, enabled = true),
        BankAppEntry("com.example.wallet", "Example Wallet", suggested = true, enabled = true),
    )

    private val demoProjects = listOf(
        ParaItemDto(id = "proj-a", slug = "project-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", slug = "project-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private val demoTxs = listOf(
        MoneyMonthTxDto(
            id = "notif:m-1",
            occurredAt = "2027-01-02T10:48:00+07:00",
            amountSatang = -123_400,
            name = "นาย ตัวอย่าง ทดสอบ",
            note = "shopping",
            treatment = "spend",
            space = "personal",
            provisional = true,
        ),
        MoneyMonthTxDto(
            id = "tx-1",
            occurredAt = "2026-12-30T12:15:00+07:00",
            amountSatang = -45_000,
            name = "EXAMPLE SHOP",
            note = null,
            treatment = "spend",
            space = "personal",
            provisional = false,
        ),
        MoneyMonthTxDto(
            id = "tx-2",
            occurredAt = "2026-12-28T09:00:00+07:00",
            amountSatang = -800_000,
            name = "Sample Card",
            note = null,
            treatment = "debt",
            space = "personal",
            provisional = false,
        ),
    )

    private fun demoMonth(withBudget: Boolean): MoneyMonthDto = MoneyMonthDto(
        month = "2027-01",
        space = "personal",
        budgetSatang = if (withBudget) 2_500_000 else null,
        spentSatang = 680_000,
        leftSatang = if (withBudget) 1_820_000 else null,
        incomeSatang = 0,
        debtPaidSatang = 800_000,
        ownTransferSatang = 500_000,
        provisionalSatang = 123_400,
        statementThrough = "2026-12-31",
        history = listOf(
            MoneyHistoryPointDto("2026-08", 1_900_000),
            MoneyHistoryPointDto("2026-09", 2_250_000),
            MoneyHistoryPointDto("2026-10", 1_450_000),
            MoneyHistoryPointDto("2026-11", 2_600_000),
            MoneyHistoryPointDto("2026-12", 1_780_000),
            MoneyHistoryPointDto("2027-01", 680_000),
        ),
        payees = listOf(
            MoneyMonthPayeeDto("EXAMPLE SHOP", 4, 340_000),
            MoneyMonthPayeeDto("SAMPLE MARKET", 2, 216_600),
            MoneyMonthPayeeDto("นาย ตัวอย่าง ทดสอบ", 1, 123_400),
        ),
        transactions = demoTxs,
    )

    private fun demoSpaceMonths(withBudget: Boolean): Map<String, MoneyMonthDto> = mapOf(
        "personal" to demoMonth(withBudget),
        "proj-a" to MoneyMonthDto(
            month = "2027-01",
            space = "proj-a",
            budgetSatang = if (withBudget) 500_000 else null,
            spentSatang = 440_000,
            leftSatang = if (withBudget) 60_000 else null,
        ),
        "proj-b" to MoneyMonthDto(
            month = "2027-01",
            space = "proj-b",
            budgetSatang = if (withBudget) 200_000 else null,
            spentSatang = 250_000,
            leftSatang = if (withBudget) -50_000 else null,
        ),
    )

    private fun moneyState(
        withBudget: Boolean,
        segment: MoneySegment = MoneySegment.SPENDING,
        selectedTx: MoneyMonthTxDto? = null,
    ): MainUiState = MainUiState(
        config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
        navStack = NavStack.Home.push(NavRoute.Money),
        paraItems = demoProjects,
        moneyAccessGranted = true,
        moneyApps = demoApps,
        moneySummary = MoneySummaryDto(
            notificationCount = 12,
            statementCount = 2,
            lastNotificationAt = "2027-01-02T03:48:00Z",
            lastStatementAt = "2026-12-31T01:00:00Z",
        ),
        moneySegment = segment,
        moneyMonthKey = "2027-01",
        moneyMonth = demoMonth(withBudget),
        moneySpaceMonths = demoSpaceMonths(withBudget),
        selectedMoneyTx = selectedTx,
        pendingOutboxCount = 0,
        nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
    )

    private fun captureApp(name: String, dark: Boolean, state: MainUiState, scrollToText: String? = null) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        if (scrollToText != null) {
            composeRule.onNodeWithText(scrollToText).performScrollTo()
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private val demoHoldings = MoneyHoldingsDto(
        holdings = listOf(
            MoneyHoldingDto("h-1", "BTC", "0.05", "Sample wallet", "2027-01-02", 8_000_000, "2027-01-02T03:45:00Z"),
            MoneyHoldingDto("h-2", "THB", "125000.5", "Example Bank savings", "2027-01-01", 12_500_050),
            MoneyHoldingDto("h-3", "XYZ", "1200", "Sample drawer with a long label", "2026-12-01"),
        ),
        totalSatang = 20_500_050,
        unpriced = 1,
    )

    private fun captureHoldings(name: String, dark: Boolean, holdings: MoneyHoldingsDto) {
        val state = moneyState(withBudget = true, segment = MoneySegment.WEALTH).copy(moneyHoldings = holdings)
        captureApp(name, dark = dark, state = state)
    }

    private fun holdingSheetState(existing: MoneyHoldingDto?) =
        moneyState(withBudget = true, segment = MoneySegment.WEALTH).copy(
            moneyHoldings = demoHoldings,
            holdingSheet = HoldingSheetState(id = existing?.id ?: "new", existing = existing),
        )

    @Test
    fun moneyHoldingsLight() = captureHoldings("money_holdings_light", dark = false, holdings = demoHoldings)

    @Test
    fun moneyHoldingsDark() = captureHoldings("money_holdings_dark", dark = true, holdings = demoHoldings)

    @Test
    fun moneyHoldingsEmptyLight() = captureHoldings("money_holdings_empty_light", dark = false, holdings = MoneyHoldingsDto())

    @Test
    fun moneyHoldingsEmptyDark() = captureHoldings("money_holdings_empty_dark", dark = true, holdings = MoneyHoldingsDto())

    @Test
    fun moneyHoldingSheetLight() = captureApp("money_holding_sheet_light", dark = false, state = holdingSheetState(demoHoldings.holdings[1]))

    @Test
    fun moneyHoldingSheetDark() = captureApp("money_holding_sheet_dark", dark = true, state = holdingSheetState(demoHoldings.holdings[1]))

    @Test
    fun moneyHoldingNewSheetLight() = captureApp("money_holding_new_sheet_light", dark = false, state = holdingSheetState(null))

    private fun captureStatementPassword(name: String, dark: Boolean) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                StatementImportScreen(
                    state = StatementImportUiState.NeedsPassword(wrongPassword = false),
                    onConfirm = {},
                    onSubmitPassword = {},
                    onDone = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun moneyWithBudgetLight() = captureApp("money_with_budget_light", dark = false, state = moneyState(withBudget = true))

    @Test
    fun moneyWithBudgetDark() = captureApp("money_with_budget_dark", dark = true, state = moneyState(withBudget = true))

    @Test
    fun moneySpendingLowerLight() = captureApp("money_spending_lower_light", dark = false, state = moneyState(withBudget = true), scrollToText = "Own transfers")

    @Test
    fun moneySpendingLowerDark() = captureApp("money_spending_lower_dark", dark = true, state = moneyState(withBudget = true), scrollToText = "Own transfers")

    @Test
    fun moneyNoBudgetLight() = captureApp("money_no_budget_light", dark = false, state = moneyState(withBudget = false))

    @Test
    fun moneyNoBudgetDark() = captureApp("money_no_budget_dark", dark = true, state = moneyState(withBudget = false))

    @Test
    fun moneyTxSheetLight() = captureApp("money_tx_sheet_light", dark = false, state = moneyState(withBudget = true, selectedTx = demoTxs.first()))

    @Test
    fun moneyTxSheetDark() = captureApp("money_tx_sheet_dark", dark = true, state = moneyState(withBudget = true, selectedTx = demoTxs.first()))

    @Test
    fun statementPasswordLight() = captureStatementPassword("statement_password_light", dark = false)

    @Test
    fun statementPasswordDark() = captureStatementPassword("statement_password_dark", dark = true)
}
