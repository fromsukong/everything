package com.fromsukong.everything

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyHistoryPointDto
import com.fromsukong.everything.money.MoneyHoldingDto
import com.fromsukong.everything.money.MoneyHoldingsDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.MoneyMonthPayeeDto
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.MoneySegment
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.screens.buildBudgetBarItems
import com.fromsukong.everything.ui.screens.computeBudgetRatio
import com.fromsukong.everything.ui.screens.computeShareFraction
import com.fromsukong.everything.ui.screens.formatSharePercent
import java.time.Instant
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MoneyScreenUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoProjects = listOf(
        ParaItemDto(id = "proj-a", slug = "project-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", slug = "project-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private val demoContacts = listOf(
        ContactDto(id = "c-1", name = "Alex", note = "Brother", balanceSatang = 6_000L),
        ContactDto(id = "c-2", name = "Sam", balanceSatang = -4_000L),
    )

    private val demoTxs = listOf(
        MoneyMonthTxDto(
            id = "tx-1",
            occurredAt = "2027-01-02T10:48:00+07:00",
            amountSatang = -120_000L,
            name = "Example Shop",
            note = "supplies",
            treatment = "spend",
            space = "personal",
            provisional = true,
        ),
        MoneyMonthTxDto(
            id = "tx-2",
            occurredAt = "2027-01-01T09:00:00+07:00",
            amountSatang = -500_000L,
            name = "Sample Card",
            treatment = "debt",
            space = "personal",
        ),
    )

    private val personalMonth = MoneyMonthDto(
        month = "2027-01",
        space = "personal",
        budgetSatang = 2_000_000L,
        spentSatang = 600_000L,
        leftSatang = 1_400_000L,
        debtPaidSatang = 500_000L,
        ownTransferSatang = 300_000L,
        provisionalSatang = 120_000L,
        statementThrough = "2026-12-31",
        history = listOf(
            MoneyHistoryPointDto("2026-12", 1_500_000L),
            MoneyHistoryPointDto("2027-01", 600_000L),
        ),
        payees = listOf(
            MoneyMonthPayeeDto("Sample Market", 2, 200_000L),
            MoneyMonthPayeeDto("Top Vendor", 3, 400_000L),
        ),
        transactions = demoTxs,
    )

    private val demoHoldings = MoneyHoldingsDto(
        holdings = listOf(
            MoneyHoldingDto("h-btc", "BTC", "0.05", "Sample wallet", "2027-01-02", 8_000_000L, "2027-01-02T03:45:00Z"),
            MoneyHoldingDto("h-thb", "THB", "120000", "Example Bank", "2027-01-01", 12_000_000L),
            MoneyHoldingDto("h-xyz", "XYZ", "10", "Sample drawer", "2026-12-01"),
        ),
        totalSatang = 20_000_000L,
        unpriced = 1,
    )

    private fun baseState(
        segment: MoneySegment = MoneySegment.SPENDING,
        accessGranted: Boolean = false,
        holdings: MoneyHoldingsDto? = demoHoldings,
    ) = MainUiState(
        config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
        navStack = NavStack.Home.push(NavRoute.Money),
        paraItems = demoProjects,
        moneyAccessGranted = accessGranted,
        moneyApps = listOf(BankAppEntry("com.example.bank", "Example Bank", suggested = true, enabled = true)),
        moneySummary = MoneySummaryDto(
            notificationCount = 5,
            statementCount = 1,
            lastNotificationAt = "2027-01-02T03:48:00Z",
        ),
        moneySegment = segment,
        moneyMonthKey = "2027-01",
        moneyMonth = personalMonth,
        moneySpaceMonths = mapOf(
            "personal" to personalMonth,
            "proj-a" to MoneyMonthDto(
                month = "2027-01",
                space = "proj-a",
                budgetSatang = 300_000L,
                spentSatang = 350_000L,
                leftSatang = -50_000L,
            ),
        ),
        moneyHoldings = holdings,
        moneyOwes = MoneyOwesUiState(contacts = demoContacts),
        nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
    )

    @Test
    fun pureBudgetAndShareMathHelpersWork() {
        val items = buildBudgetBarItems(baseState())
        assertEquals(listOf("personal", "proj-a", "proj-b"), items.map { it.spaceKey })
        assertEquals(listOf("Personal", "Project A", "Project B"), items.map { it.label })
        assertEquals(2_000_000L, items[0].budgetSatang)
        assertEquals(-50_000L, items[1].leftSatang)
        assertEquals(null, items[2].budgetSatang)

        assertEquals(0f, computeBudgetRatio(0L, 1_000L), 0.001f)
        assertEquals(0f, computeBudgetRatio(500L, null), 0.001f)
        assertEquals(0.5f, computeBudgetRatio(500L, 1_000L), 0.001f)
        assertEquals(1f, computeBudgetRatio(2_000L, 1_000L), 0.001f)

        assertEquals(0f, computeShareFraction(null, 1_000L), 0.001f)
        assertEquals(0.02f, computeShareFraction(1L, 10_000L), 0.001f)
        assertEquals(0.4f, computeShareFraction(4_000L, 10_000L), 0.001f)
        assertEquals("40%", formatSharePercent(8_000_000L, 20_000_000L))
        assertEquals("60%", formatSharePercent(12_000_000L, 20_000_000L))
        assertEquals("<1%", formatSharePercent(1L, 1_000L))
        assertEquals("0%", formatSharePercent(0L, 1_000L))
    }

    @Test
    fun spendingSegmentShowsOrderedSectionsAndFactLines() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = baseState(), actions = EverythingAppActions())
            }
        }

        composeRule.onNodeWithTag("money_segment_spending").assertIsSelected()
        composeRule.onNodeWithTag("money_segment_wealth").assertIsNotSelected()

        // Hero & terse single fact lines
        composeRule.onNodeWithText("฿14,000 left").assertIsDisplayed()
        composeRule.onNodeWithText("฿6,000 spent").assertIsDisplayed()
        composeRule.onNodeWithText("of ฿20,000").assertIsDisplayed()
        composeRule.onNodeWithText("฿1,200 estimated from alerts").assertIsDisplayed()
        composeRule.onNodeWithText("Statement to 31 Dec").assertIsDisplayed()

        // Budgets section for personal + each project
        composeRule.onNodeWithText("BUDGETS").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Personal").assertIsDisplayed()
        composeRule.onNodeWithText("฿6,000 / ฿20,000").assertIsDisplayed()
        composeRule.onNodeWithText("Project A").assertIsDisplayed()
        composeRule.onNodeWithText("฿500 over").assertIsDisplayed()
        composeRule.onNodeWithText("Project B").assertIsDisplayed()
        composeRule.onNodeWithText("Set").assertIsDisplayed()

        // Where it went sorted descending by amount
        composeRule.onNodeWithText("WHERE IT WENT").performScrollTo().assertIsDisplayed()
        val topPayeeTop = composeRule.onNodeWithText("Top Vendor").getUnclippedBoundsInRoot().top
        val secondPayeeTop = composeRule.onNodeWithText("Sample Market").getUnclippedBoundsInRoot().top
        assertTrue(topPayeeTop < secondPayeeTop)

        // Transactions before Not Spending and Owed
        composeRule.onNodeWithText("TRANSACTIONS").performScrollTo().assertIsDisplayed()
        val txTop = composeRule.onNodeWithText("TRANSACTIONS").getUnclippedBoundsInRoot().top
        val notSpendingTop = composeRule.onNodeWithText("NOT SPENDING").getUnclippedBoundsInRoot().top
        val owedTop = composeRule.onNodeWithText("OWED").getUnclippedBoundsInRoot().top
        assertTrue(txTop < notSpendingTop)
        assertTrue(notSpendingTop < owedTop)

        // Holdings stay on Wealth segment only
        composeRule.onNodeWithText("HOLDINGS").assertDoesNotExist()
    }

    @Test
    fun allSpendingActionsAreReachable() {
        var prevClicks = 0
        var nextClicks = 0
        val selectedMonths = mutableListOf<String>()
        var heroBudgetClicks = 0
        val budgetSpaces = mutableListOf<String>()
        val selectedTxs = mutableListOf<String>()
        var addPersonClicks = 0
        val selectedPeople = mutableListOf<String>()
        var recordCashClicks = 0
        var theyPaidClicks = 0
        var openNotifClicks = 0
        var chooseAppsClicks = 0
        var importClicks = 0

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState(accessGranted = false),
                    actions = EverythingAppActions(
                        onMoneyPrevMonth = { prevClicks++ },
                        onMoneyNextMonth = { nextClicks++ },
                        onMoneySelectMonth = { selectedMonths.add(it) },
                        onOpenMoneyBudget = { heroBudgetClicks++ },
                        onOpenMoneyBudgetForSpace = { budgetSpaces.add(it) },
                        onSelectMoneyTx = { it?.let { tx -> selectedTxs.add(tx.id) } },
                        onAddPerson = { addPersonClicks++ },
                        onSelectPerson = { selectedPeople.add(it.id) },
                        onOpenQuickOwe = { kind ->
                            if (kind == "they_paid") recordCashClicks++ else theyPaidClicks++
                        },
                        onOpenNotificationAccessSettings = { openNotifClicks++ },
                        onOpenMoneyBankPicker = { chooseAppsClicks++ },
                        onImportStatement = { importClicks++ },
                    ),
                )
            }
        }

        composeRule.onNodeWithContentDescription("Previous month").performClick()
        composeRule.onNodeWithContentDescription("Next month").performClick()
        composeRule.onNodeWithText("฿14,000 left").performClick()
        composeRule.onNodeWithText("Dec").performClick()

        composeRule.onNodeWithText("Personal").performScrollTo().performClick()
        composeRule.onNodeWithText("Project A").performScrollTo().performClick()
        composeRule.onNodeWithText("Project B").performScrollTo().performClick()

        composeRule.onNodeWithText("Sample Card").performScrollTo().performClick()

        composeRule.onNodeWithText("Add person").performScrollTo().performClick()
        composeRule.onNodeWithText("Record cash payment").performScrollTo().performClick()
        composeRule.onNodeWithText("They paid for me").performScrollTo().performClick()
        composeRule.onNodeWithText("Alex").performScrollTo().performClick()

        composeRule.onNodeWithText("Open").performScrollTo().performClick()
        composeRule.onNodeWithText("Choose").performScrollTo().performClick()
        composeRule.onNodeWithText("Import").performScrollTo().performClick()

        assertEquals(1, prevClicks)
        assertEquals(1, nextClicks)
        assertEquals(1, heroBudgetClicks)
        assertEquals(listOf("2026-12"), selectedMonths)
        assertEquals(listOf("personal", "proj-a", "proj-b"), budgetSpaces)
        assertEquals(listOf("tx-2"), selectedTxs)
        assertEquals(1, addPersonClicks)
        assertEquals(1, recordCashClicks)
        assertEquals(1, theyPaidClicks)
        assertEquals(listOf("c-1"), selectedPeople)
        assertEquals(1, openNotifClicks)
        assertEquals(1, chooseAppsClicks)
        assertEquals(1, importClicks)
    }

    @Test
    fun wealthSegmentShowsTotalShareBarsAndActions() {
        val selectedSegments = mutableListOf<MoneySegment>()
        var addHoldingClicks = 0
        val selectedHoldings = mutableListOf<String>()

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState(segment = MoneySegment.SPENDING),
                    actions = EverythingAppActions(
                        onSelectMoneySegment = { selectedSegments.add(it) },
                        onAddHolding = { addHoldingClicks++ },
                        onSelectHolding = { selectedHoldings.add(it.id) },
                    ),
                )
            }
        }

        // Switch from default Spending to Wealth.
        composeRule.onNodeWithTag("money_segment_wealth").performClick()
        assertEquals(listOf(MoneySegment.WEALTH), selectedSegments)
        composeRule.onNodeWithTag("money_segment_wealth").assertIsSelected()

        // Spending sections hidden; Wealth total, facts, share % and rows visible.
        composeRule.onNodeWithText("WHERE IT WENT").assertDoesNotExist()
        composeRule.onNodeWithText("฿200,000").assertIsDisplayed()
        composeRule.onNodeWithText("1 unpriced").assertIsDisplayed()
        composeRule.onNodeWithText("Prices as of 2 Jan 10:45").assertIsDisplayed()
        composeRule.onNodeWithText("60%").assertIsDisplayed()
        composeRule.onNodeWithText("40%").assertIsDisplayed()
        composeRule.onNodeWithText("No price").assertIsDisplayed()

        // Priced holdings sorted descending (THB 120k above BTC 80k).
        val thbTop = composeRule.onNodeWithText("THB · Example Bank").getUnclippedBoundsInRoot().top
        val btcTop = composeRule.onNodeWithText("BTC · Sample wallet").getUnclippedBoundsInRoot().top
        val xyzTop = composeRule.onNodeWithText("XYZ · Sample drawer").getUnclippedBoundsInRoot().top
        assertTrue(thbTop < btcTop)
        assertTrue(btcTop < xyzTop)

        composeRule.onNodeWithText("Add").performClick()
        composeRule.onNodeWithText("BTC · Sample wallet").performClick()
        assertEquals(1, addHoldingClicks)
        assertEquals(listOf("h-btc"), selectedHoldings)
    }

    @Test
    fun wealthEmptyStateOffersAddWithoutInventedBalance() {
        var addClicks = 0
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState(segment = MoneySegment.WEALTH, holdings = MoneyHoldingsDto()),
                    actions = EverythingAppActions(onAddHolding = { addClicks++ }),
                )
            }
        }

        composeRule.onNodeWithText("No holdings yet").assertIsDisplayed()
        composeRule.onNodeWithText("Add holding").performClick()
        assertEquals(1, addClicks)
    }
}
