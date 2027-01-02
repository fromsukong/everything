package com.fromsukong.everything

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.MoneyMonthTxDto
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.components.MoneyTransactionSheetContent
import com.fromsukong.everything.ui.submitMoneyTxDecision
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class MoneyTxSheetTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private val moneyOut = MoneyMonthTxDto(
        id = "notif:m-1",
        occurredAt = "2027-01-02T10:00:00+07:00",
        amountSatang = -8_000,
        name = "EXAMPLE CAFE",
        treatment = "spend",
        space = "personal",
    )
    private val moneyIn = moneyOut.copy(id = "tx-in", amountSatang = 50_000, treatment = "income")

    private data class Saved(val space: String, val treatment: String, val always: Boolean)

    private fun showSheet(tx: MoneyMonthTxDto): MutableList<Saved> {
        val saved = mutableListOf<Saved>()
        composeRule.setContent {
            EverythingTheme {
                MoneyTransactionSheetContent(
                    tx = tx,
                    projects = emptyList(),
                    isSaving = false,
                    errorMessage = null,
                    onSave = { space, treatment, always -> saved.add(Saved(space, treatment, always)) },
                )
            }
        }
        composeRule.waitForIdle()
        return saved
    }

    private fun submit(tx: MoneyMonthTxDto, space: String, treatment: String, always: Boolean): Result<Unit> {
        val config = ServerConfig(server.url("/").toString().trimEnd('/'), "test-token-value", "device-1")
        return runBlocking { submitMoneyTxDecision(EverythingApi(), config, tx, space, treatment, always) }
    }

    private fun ok() = MockResponse().setResponseCode(200).setBody("{}")

    private fun next(): RecordedRequest = requireNotNull(server.takeRequest(5, TimeUnit.SECONDS))

    @Test
    fun incomeSheetShowsIncomeAndSavesItUnchanged() {
        val saved = showSheet(moneyIn)
        composeRule.onNodeWithText("Income").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithText("Save").performScrollTo().performClick()
        assertEquals(listOf(Saved("personal", "income", false)), saved)
    }

    @Test
    fun moneyOutSheetOffersNoIncomeChoice() {
        showSheet(moneyOut)
        composeRule.onNodeWithText("Income").assertDoesNotExist()
    }

    @Test
    fun savingIncomeSendsNoTreatment() {
        server.enqueue(ok())
        assertTrue(submit(moneyIn, "proj-a", "income", always = false).isSuccess)
        val request = next()
        assertEquals("/v1/money/transactions/tx-in", request.path)
        assertEquals("""{"space":"proj-a"}""", request.body.readUtf8())
    }

    @Test
    fun aChosenTreatmentIsStillSent() {
        server.enqueue(ok())
        assertTrue(submit(moneyIn, "personal", "not_spending", always = false).isSuccess)
        assertEquals("""{"space":"personal","treatment":"not_spending"}""", next().body.readUtf8())
    }
}
