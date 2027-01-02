package com.fromsukong.everything

import android.provider.CalendarContract
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRemovalDetails
import com.fromsukong.everything.calendar.EventRemoveKind
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.ui.EventSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import java.time.ZonedDateTime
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
class EventSheetUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    private val demoEvent = DeviceCalendarEvent(
        id = 10L,
        calendarId = 1L,
        calendarName = "Project A",
        color = 0xFFE0762B.toInt(),
        title = "Project A sync",
        startEpochMs = ZonedDateTime.of(2027, 1, 1, 14, 0, 0, 0, BangkokZone).toInstant().toEpochMilli(),
        endEpochMs = ZonedDateTime.of(2027, 1, 1, 15, 0, 0, 0, BangkokZone).toInstant().toEpochMilli(),
    )

    @Test
    fun readOnlyCalendarShowsNoticeAndHidesRemoveButton() {
        val readOnlyCal = DeviceCalendarInfo(
            id = 1L,
            displayName = "Project A",
            accountName = "acct",
            color = 0xFFE0762B.toInt(),
            visible = true,
            accessLevel = CalendarContract.Calendars.CAL_ACCESS_READ,
        )
        var openedInApp = false
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        deviceCalendars = listOf(readOnlyCal),
                        eventSheet = EventSheetState(event = demoEvent, calendar = readOnlyCal),
                    ),
                    actions = EverythingAppActions(
                        onOpenEventInCalendarApp = { openedInApp = true },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Project A sync").assertIsDisplayed()
        composeRule.onNodeWithText("Read-only calendar").assertIsDisplayed()
        composeRule.onNodeWithText("Remove").assertDoesNotExist()
        composeRule.onNodeWithText("Open in calendar app").performClick()
        assertTrue(openedInApp)
    }

    @Test
    fun repeatingConfirmationShowsScopeGuestWarningAndOutlookHint() {
        val outlookCal = DeviceCalendarInfo(
            id = 1L,
            displayName = "Project A",
            accountName = "acct",
            color = 0xFFE0762B.toInt(),
            visible = true,
            accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER,
            accountType = "com.microsoft.office.outlook.USER_ACCOUNT",
        )
        val details = EventRemovalDetails(
            kind = EventRemoveKind.REPEATING,
            originalId = null,
            isOrganizer = true,
            otherAttendeeCount = 2,
            accountType = outlookCal.accountType,
        )
        var selectedScope: EventRemoveScope? = null
        var confirmed = false
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        deviceCalendars = listOf(outlookCal),
                        eventSheet = EventSheetState(
                            event = demoEvent,
                            calendar = outlookCal,
                            removeScope = EventRemoveScope.THIS_DAY,
                            removalDetails = details,
                        ),
                    ),
                    actions = EverythingAppActions(
                        onEventRemoveScopeChange = { selectedScope = it },
                        onConfirmRemoveEvent = { confirmed = true },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("This day").assertIsDisplayed()
        composeRule.onNodeWithText("Every time").assertIsDisplayed()
        composeRule.onNodeWithText("This removes the event from the calendar itself.").assertIsDisplayed()
        composeRule.onNodeWithText("It also cancels for 2 guests.").assertIsDisplayed()
        composeRule.onNodeWithText("If it comes back, remove it in Outlook.").assertIsDisplayed()

        composeRule.onNodeWithText("Every time").performClick()
        assertEquals(EventRemoveScope.EVERY_TIME, selectedScope)

        composeRule.onNodeWithText("Remove").performClick()
        assertTrue(confirmed)
    }
}
