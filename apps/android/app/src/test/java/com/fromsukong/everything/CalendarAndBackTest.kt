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
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import java.time.ZonedDateTime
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
                showSpacesSheet = true,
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
                        onDismissSpaces = { state = state.copy(showSpacesSheet = false) },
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
        assertFalse(state.showSpacesSheet)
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
    fun homeShortcutsAndSeeMoreLinksPushAndReturnToHome() {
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

        // Exactly four quick-action shortcuts push their page and Back returns to Home
        val shortcuts = listOf(
            "Habits" to NavRoute.Habits,
            "Goals" to NavRoute.Goals,
            "Projects" to NavRoute.Projects,
            "Contacts" to NavRoute.Contacts,
        )
        for ((label, route) in shortcuts) {
            composeRule.onNodeWithText(label).assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(route, state.navStack.top)
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(NavRoute.Home, state.navStack.top)
        }

        // All four section headers have "See more ›" which pushes the right page
        val seeMores = listOf(
            "See more time" to NavRoute.Time,
            "See more tasks" to NavRoute.Tasks,
            "See more body" to NavRoute.Body,
            "See more wealth" to NavRoute.Money,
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

    @Test
    fun tappingInProgressTimeRowsOpensLinkedBlockOrEvent() {
        val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()
        val project = ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active")
        val block = PlanBlockDto(
            id = "blk-1",
            title = "Deep writing",
            paraItemId = "proj-a",
            startIso = "2027-01-01T10:30:00+07:00",
            endIso = "2027-01-01T12:00:00+07:00",
            date = "2027-01-01",
        )
        val event = DeviceCalendarEvent(
            id = 42L,
            calendarId = 1L,
            calendarName = "Work",
            color = 0xFFE0762B.toInt(),
            title = "Design review",
            startEpochMs = ZonedDateTime.of(2027, 1, 1, 11, 0, 0, 0, BangkokZone).toInstant().toEpochMilli(),
            endEpochMs = ZonedDateTime.of(2027, 1, 1, 12, 0, 0, 0, BangkokZone).toInstant().toEpochMilli(),
        )
        var openedBlock: PlanBlockDto? = null
        var openedEvent: DeviceCalendarEvent? = null
        var state by mutableStateOf(
            MainUiState(
                config = demoConfig,
                paraItems = listOf(project),
                blocks = listOf(block),
                selectedSpace = SpaceSelection.All,
                nowInstant = now,
            ),
        )

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onOpenExistingBlock = { openedBlock = it },
                        onEventClick = { openedEvent = it },
                    ),
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("In Deep writing until 12:00").assertDoesNotExist()
        composeRule.onNodeWithText("Deep writing").performClick()
        assertEquals(block, openedBlock)

        composeRule.runOnIdle {
            state = state.copy(
                blocks = emptyList(),
                calendarPermissionGranted = true,
                calendarEvents = listOf(event),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("In Design review until 12:00").assertDoesNotExist()
        composeRule.onNodeWithText("Design review").performClick()
        assertEquals(event, openedEvent)
    }
}
