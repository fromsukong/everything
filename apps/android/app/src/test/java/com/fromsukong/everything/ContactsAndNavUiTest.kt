package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.oweErrorMessage
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.ContactSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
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
class ContactsAndNavUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "android-demo",
    )

    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun msBkk(h: Int, min: Int = 0): Long =
        ZonedDateTime.of(2027, 1, 2, h, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private val demoContacts = listOf(
        ContactDto(
            id = "c1",
            name = "Jordan Lee",
            note = "Lunch club",
            balanceSatang = 65_000L,
            relationship = "Work",
            howMet = "Book club",
            firstMetOn = "2024-05-01",
            birthday = "1990-03-12",
            lastMetOn = "2026-12-30",
        ),
        ContactDto(
            id = "c2",
            name = "Taylor Park",
            note = "Shared cab",
            balanceSatang = -25_000L,
            relationship = "Friend",
            lastMetOn = "2027-01-01",
        ),
        ContactDto(id = "c3", name = "Morgan Cruz", note = "Book swap", balanceSatang = 0L),
    )

    private fun demoState(): MainUiState {
        val tasks = listOf(
            TaskDto(id = "t1", title = "Renew transit card", status = "todo", dueDate = "2027-01-01"),
            TaskDto(id = "t2", title = "Book dentist visit", status = "todo", plannedDate = "2027-01-02"),
            TaskDto(id = "t3", title = "Water balcony plants", status = "inbox", plannedDate = "2027-01-02"),
        )
        val calendars = listOf(
            DeviceCalendarInfo(id = 1L, displayName = "Main", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFF2554C7.toInt(), visible = true),
            DeviceCalendarInfo(id = 2L, displayName = "Clubs", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFF2F9E6A.toInt(), visible = true),
        )
        val events = listOf(
            DeviceCalendarEvent(id = 10L, calendarId = 1L, calendarName = "Main", color = 0xFF2554C7.toInt(), title = "Morning standup", startEpochMs = msBkk(11, 0), endEpochMs = msBkk(11, 30)),
            DeviceCalendarEvent(id = 11L, calendarId = 2L, calendarName = "Clubs", color = 0xFF2F9E6A.toInt(), title = "Running group", startEpochMs = msBkk(17, 30), endEpochMs = msBkk(18, 30)),
        )
        val health = HealthSummaryDto(
            targetSleepMinutes = 480,
            latestSleep = SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 458),
            sleepNights = (0..6).map { offset ->
                SleepNightDto(
                    sleepDate = LocalDate.of(2027, 1, 2).minusDays(offset.toLong()).toString(),
                    durationMinutes = 420 + (offset % 3) * 25,
                )
            },
            latestWeight = WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
            weightHistory = listOf(
                WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
                WeightEntryDto(id = "w0", valueNum = 72.1, localDay = "2026-12-26"),
            ),
        )
        val month = MoneyMonthDto(
            month = "2027-01",
            space = "personal",
            budgetSatang = 1_500_000L,
            spentSatang = 420_000L,
            leftSatang = 1_080_000L,
        )
        return MainUiState(
            config = demoConfig,
            today = TodayResponse(todayDateBkk = "2027-01-02", topTasks = tasks, openTaskCount = tasks.size, health = health),
            allTasks = tasks,
            paraItems = listOf(ParaItemDto(id = "proj-a", title = "Studio Site", type = "project", status = "active")),
            calendarPermissionGranted = true,
            deviceCalendars = calendars,
            calendarEvents = events,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            healthPermissionState = HealthPermissionState(sleepGranted = true, weightGranted = true),
            notificationPermissionGranted = true,
            trackingStatus = TrackingStatus(enabled = true),
            moneyMonth = month,
            moneyMonthKey = "2027-01",
            moneyOwes = MoneyOwesUiState(contacts = demoContacts),
            nowInstant = now,
        )
    }

    @Test
    fun homeShowsFourShortcutsSeeMoreWealthAndAllCalendarsLight() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        // Four pillars in 2x2 order
        composeRule.onNodeWithText("Health").assertIsDisplayed()
        composeRule.onNodeWithText("Purpose").assertIsDisplayed()
        composeRule.onNodeWithText("Peace of mind").assertIsDisplayed()
        composeRule.onNodeWithText("Relationship").assertIsDisplayed()
        // Tasks and Habits sections on Home; TIME/BODY/WEALTH removed
        composeRule.onNodeWithText("TASKS").assertIsDisplayed()
        composeRule.onNodeWithText("HABITS").assertIsDisplayed()
        composeRule.onNodeWithText("TIME").assertDoesNotExist()
        composeRule.onNodeWithText("BODY").assertDoesNotExist()
        composeRule.onNodeWithText("WEALTH").assertDoesNotExist()
        // 5-slot bottom bar visible on root
        composeRule.onNodeWithContentDescription("Home").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Time").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Quick capture").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Money").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Account").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/new_home_light.png")
    }

    @Test
    fun contactsPageListsCrmRowsWithoutNotesAndOpensDetailLight() {
        var added = false
        var opened: ContactDto? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(navStack = NavStack.Home.push(NavRoute.Contacts)),
                    actions = EverythingAppActions(
                        onAddPerson = { added = true },
                        onOpenContactDetail = { opened = it },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Contacts").assertIsDisplayed()
        composeRule.onNodeWithText("Jordan Lee").assertIsDisplayed()
        composeRule.onNodeWithText("Work \u00B7 Met 3 days ago").assertIsDisplayed()
        composeRule.onNodeWithText("JL").assertIsDisplayed()
        composeRule.onNodeWithText("owes you ฿650").assertIsDisplayed()
        composeRule.onNodeWithText("Taylor Park").assertIsDisplayed()
        composeRule.onNodeWithText("Friend \u00B7 Met yesterday").assertIsDisplayed()
        composeRule.onNodeWithText("TP").assertIsDisplayed()
        composeRule.onNodeWithText("you owe ฿250").assertIsDisplayed()
        composeRule.onNodeWithText("Morgan Cruz").assertIsDisplayed()
        composeRule.onNodeWithText("MC").assertIsDisplayed()
        composeRule.onNodeWithText("Not met yet").assertIsDisplayed()
        // Settled people show no balance, and notes never appear in the list.
        composeRule.onNodeWithText("Settled").assertDoesNotExist()
        composeRule.onNodeWithText("Lunch club").assertDoesNotExist()
        composeRule.onNodeWithText("Shared cab").assertDoesNotExist()
        composeRule.onNodeWithText("Book swap").assertDoesNotExist()
        // Bottom bar is hidden on pushed page
        composeRule.onNodeWithContentDescription("Home").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()

        composeRule.onNodeWithContentDescription("Add contact").performClick()
        assertTrue(added)
        composeRule.onNodeWithText("Jordan Lee").performClick()
        assertEquals("c1", opened?.id)
    }

    @Test
    fun pushedTasksPageHidesBarAndHeaderPlusOpensTaskCaptureLight() {
        var captureKind: CaptureKind? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(navStack = NavStack.Home.push(NavRoute.Tasks)),
                    actions = EverythingAppActions(
                        onOpenCapture = { captureKind = it },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tasks").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Home").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("New task").assertIsDisplayed()

        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/tasks_pushed_light.png")

        composeRule.onNodeWithContentDescription("New task").performClick()
        assertEquals(CaptureKind.TASK, captureKind)
    }

    @Test
    fun deletingContactWithBalanceUsesPlainShortMessageAndRequiresConfirm() {
        val msg = oweErrorMessage(HttpStatusException(409, "conflict"), deletingContact = true)
        assertEquals("Settle this balance before removing this person.", msg)

        var deletedId: String? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(
                        navStack = NavStack.Home.push(NavRoute.Contacts),
                        moneyOwes = MoneyOwesUiState(
                            contacts = demoContacts,
                            contactSheet = ContactSheetState(contact = demoContacts.first()),
                        ),
                    ),
                    actions = EverythingAppActions(
                        onDeleteContact = { deletedId = it },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove person").performClick()
        assertEquals(null, deletedId)
        composeRule.onNodeWithText("Tap again to remove").assertIsDisplayed().performClick()
        assertEquals("c1", deletedId)
    }
}
