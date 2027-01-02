package com.fromsukong.everything

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class CalendarAndBackTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    private lateinit var app: Application
    private lateinit var prefsStore: UiPreferencesStore

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("everything_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        prefsStore = UiPreferencesStore(app)
    }

    private fun calendars(count: Int): List<DeviceCalendarInfo> =
        (1..count).map { idx ->
            DeviceCalendarInfo(
                id = idx.toLong(),
                displayName = "Calendar $idx",
                accountName = "account-$idx",
                color = 0xFF3B6FE0.toInt(),
                visible = true,
            )
        }

    @Test
    fun toggleKeyCalendarPersistsAcrossBack() {
        val vm = MainViewModel(app)
        val demoCalendars = calendars(3)
        vm.setKeyCalendarsSheetVisible(true)

        composeRule.setContent {
            val vmState by vm.uiState.collectAsStateWithLifecycle()
            EverythingTheme {
                EverythingApp(
                    state = vmState.copy(
                        config = demoConfig,
                        deviceCalendars = demoCalendars,
                    ),
                    actions = EverythingAppActions(
                        onToggleKeyCalendar = vm::toggleKeyCalendar,
                        onDismissKeyCalendars = vm::dismissKeyCalendarsSheet,
                    ),
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Calendar 1").performClick()
        composeRule.onNodeWithText("Calendar 2").performClick()
        composeRule.waitForIdle()

        assertTrue(vm.uiState.value.showKeyCalendarsSheet)
        assertEquals(setOf(1L, 2L), vm.uiState.value.keyCalendarIds)

        composeRule.runOnIdle { composeRule.activity.onBackPressedDispatcher.onBackPressed() }
        composeRule.waitForIdle()

        assertFalse(composeRule.activity.isFinishing)
        assertFalse(vm.uiState.value.showKeyCalendarsSheet)
        assertEquals(setOf(1L, 2L), vm.uiState.value.keyCalendarIds)
        val persisted = prefsStore.load()
        assertEquals(setOf(1L, 2L), persisted.keyCalendarIds)
        assertTrue(persisted.hasPromptedKeyCalendars)
    }

    @Test
    fun keyCalendarsSheetShowsDoneWithFortyCalendars() {
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        deviceCalendars = calendars(40),
                        showKeyCalendarsSheet = true,
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        composeRule.onNodeWithText("Save").assertDoesNotExist()
        composeRule.onNodeWithText("Cancel").assertDoesNotExist()
    }

    @Test
    fun backNavigatesOverlayThenTodayThenExits() {
        var state by mutableStateOf(
            MainUiState(
                config = demoConfig,
                activeDestination = AppDestination.TASKS,
                showSpacesSheet = true,
            ),
        )

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onNavigate = { dest -> state = state.copy(activeDestination = dest) },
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
        assertEquals(AppDestination.TASKS, state.activeDestination)
        assertFalse(composeRule.activity.isFinishing)

        // Tasks with no overlay: back goes to Today.
        assertTrue(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(AppDestination.TODAY, state.activeDestination)
        assertFalse(composeRule.activity.isFinishing)

        // Today with nothing open: back is not intercepted (falls through to finishing the activity).
        assertFalse(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.isFinishing)
    }
}
