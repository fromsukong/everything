package com.fromsukong.everything

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.money.StatementImportScreen
import com.fromsukong.everything.money.StatementImportUiState
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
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
        BankAppEntry("com.example.notes", "Example Notes", suggested = false, enabled = false),
    )

    private fun moneyState(accessGranted: Boolean): MainUiState = MainUiState(
        config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
        activeDestination = AppDestination.MONEY,
        moneyAccessGranted = accessGranted,
        moneyApps = demoApps,
        moneySummary = MoneySummaryDto(
            notificationCount = 12,
            statementCount = 2,
            lastNotificationAt = "2027-01-01T04:20:00Z",
            lastStatementAt = "2026-12-30T01:00:00Z",
        ),
        pendingOutboxCount = 3,
        nowInstant = Instant.parse("2027-01-01T04:20:00Z"),
    )

    private fun captureApp(name: String, dark: Boolean, state: MainUiState) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun captureStatementPassword(name: String, dark: Boolean) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                StatementImportScreen(
                    state = StatementImportUiState.NeedsPassword(wrongPassword = false),
                    onSubmitPassword = {},
                    onDone = {},
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun moneyAccessOffLight() = captureApp("money_access_off_light", dark = false, state = moneyState(accessGranted = false))

    @Test
    fun moneyAccessOffDark() = captureApp("money_access_off_dark", dark = true, state = moneyState(accessGranted = false))

    @Test
    fun moneyWatchingLight() = captureApp("money_watching_light", dark = false, state = moneyState(accessGranted = true))

    @Test
    fun moneyWatchingDark() = captureApp("money_watching_dark", dark = true, state = moneyState(accessGranted = true))

    @Test
    fun statementPasswordLight() = captureStatementPassword("statement_password_light", dark = false)

    @Test
    fun statementPasswordDark() = captureStatementPassword("statement_password_dark", dark = true)
}
