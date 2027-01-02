package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class CalendarAndBackTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    @Test
    fun backNavigatesOverlayThenPopThenExit() {
        var state by mutableStateOf(
            MainUiState(
                config = demoConfig,
                navStack = NavStack.Home.push(NavRoute.Tasks),
                showQuickCaptureSheet = true,
            ),
        )

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onNavigate = { route -> state = state.copy(navStack = state.navStack.push(route)) },
                        onSwitchTab = { root -> state = state.copy(navStack = state.navStack.switchTab(root)) },
                        onBack = { state = state.copy(navStack = state.navStack.pop()) },
                        onDismissCapture = { state = state.copy(showQuickCaptureSheet = false) },
                    ),
                )
            }
        }

        val dispatcher = composeRule.activity.onBackPressedDispatcher

        // Overlay open on Tasks: first back closes only the overlay.
        composeRule.waitForIdle()
        assertTrue(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertFalse(state.showQuickCaptureSheet)
        assertEquals(NavRoute.Tasks, state.navStack.top)
        assertFalse(composeRule.activity.isFinishing)

        // Tasks with no overlay: back pops to Home.
        assertTrue(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(NavRoute.Home, state.navStack.top)
        assertFalse(composeRule.activity.isFinishing)

        // Home with nothing open: back is not intercepted (falls through to exiting).
        assertFalse(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.isFinishing)
    }

    @Test
    fun bottomBarTabsHomePillarsAndSeeMoreLinksNavigateCleanly() {
        var state by mutableStateOf(MainUiState(config = demoConfig))
        var lastCaptureKind: CaptureKind? = null

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onNavigate = { route -> state = state.copy(navStack = state.navStack.push(route)) },
                        onSwitchTab = { root -> state = state.copy(navStack = state.navStack.switchTab(root)) },
                        onBack = { state = state.copy(navStack = state.navStack.pop()) },
                        onOpenSettingsPage = { page -> state = state.copy(navStack = state.navStack.push(NavRoute.Settings(page))) },
                        onOpenCapture = { kind -> lastCaptureKind = kind },
                    ),
                )
            }
        }

        composeRule.waitForIdle()
        // Center "+" button works from home
        composeRule.onNodeWithContentDescription("Quick capture").assertIsDisplayed().performClick()
        assertEquals(CaptureKind.TASK, lastCaptureKind)

        // Time and Money are root tabs with NO back button
        composeRule.onNodeWithContentDescription("Time").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Time, state.navStack.top)
        composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Money").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Money, state.navStack.top)
        composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Home").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Home, state.navStack.top)

        // Four pillars in Home push their page and Back returns to Home
        val pillars = listOf(
            "Health" to NavRoute.Body,
            "Purpose" to NavRoute.Goals,
            "Peace of mind" to NavRoute.PeaceOfMind,
            "Relationship" to NavRoute.Contacts,
        )
        for ((label, route) in pillars) {
            composeRule.onNodeWithText(label).assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(route, state.navStack.top)
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(NavRoute.Home, state.navStack.top)
        }

        // Tasks & Habits see more links push and pop
        val seeMores = listOf(
            "See more tasks" to NavRoute.Tasks,
            "See more habits" to NavRoute.Habits,
        )
        for ((desc, route) in seeMores) {
            composeRule.onNodeWithContentDescription(desc).performScrollTo().assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(route, state.navStack.top)
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(NavRoute.Home, state.navStack.top)
        }

        // Account -> Server page -> Back returns to Account
        composeRule.onNodeWithContentDescription("Account").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Account, state.navStack.top)
        composeRule.onNodeWithText("Server").performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Settings(SettingsPage.SERVER), state.navStack.top)
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(NavRoute.Account, state.navStack.top)
    }
}
