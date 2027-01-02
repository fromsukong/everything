package com.fromsukong.everything

import android.app.Application
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MainViewModel
import com.fromsukong.everything.ui.SettingsPage
import java.time.ZonedDateTime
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

    @Test
    fun homeQuickActionsNavigateAndHeaderBackReturnsToday() {
        var state by mutableStateOf(MainUiState(config = demoConfig))
        var captureOpened = 0

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onNavigate = { dest -> state = state.copy(activeDestination = dest, activeSettingsPage = null) },
                        onOpenSettingsPage = { page ->
                            state = state.copy(activeDestination = AppDestination.ACCOUNT, activeSettingsPage = page)
                        },
                        onCloseSettings = { state = state.copy(activeSettingsPage = null) },
                        onOpenCapture = { captureOpened++ },
                    ),
                )
            }
        }

        val destinations = listOf(
            "Time" to AppDestination.TIME,
            "Tasks" to AppDestination.TASKS,
            "Habits" to AppDestination.HABITS,
            "Goals" to AppDestination.GOALS,
            "Body" to AppDestination.BODY,
            "Money" to AppDestination.MONEY,
            "Projects" to AppDestination.PARA,
        )

        composeRule.waitForIdle()
        // Center "+" button works from home
        composeRule.onNodeWithContentDescription("Quick capture").assertIsDisplayed().performClick()
        assertEquals(1, captureOpened)

        // Each destination quick action navigates and its header Back returns to Today
        for ((label, destination) in destinations) {
            composeRule.onNodeWithText(label).assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(destination, state.activeDestination)
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
            composeRule.waitForIdle()
            assertEquals(AppDestination.TODAY, state.activeDestination)
        }

        // Settings tile is no longer on Home; Account tab opens Account -> Server page -> Back closes page
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Account").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(AppDestination.ACCOUNT, state.activeDestination)
        composeRule.onNodeWithText("Server").performClick()
        composeRule.waitForIdle()
        assertEquals(SettingsPage.SERVER, state.activeSettingsPage)
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        assertEquals(null, state.activeSettingsPage)
        assertEquals(AppDestination.ACCOUNT, state.activeDestination)
    }

    @Test
    fun tappingTodayHeadlineOpensLinkedBlockOrEvent() {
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
                selectedSpace = com.fromsukong.everything.domain.SpaceSelection.All,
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
        composeRule.onNodeWithText("In Deep writing until 12:00").performClick()
        assertEquals(block, openedBlock)

        composeRule.runOnIdle {
            state = state.copy(
                blocks = emptyList(),
                calendarPermissionGranted = true,
                calendarEvents = listOf(event),
                keyCalendarIds = setOf(1L),
            )
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("In Design review until 12:00").performClick()
        assertEquals(event, openedEvent)
    }
}
