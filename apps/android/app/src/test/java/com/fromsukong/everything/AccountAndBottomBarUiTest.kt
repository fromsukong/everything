package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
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
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.AccountActivitySnapshot
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.AccountStatsUiState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class AccountAndBottomBarUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "android-demo",
    )

    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun msBkk(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun demoState(): MainUiState {
        val projA = ParaItemDto(id = "proj-alpha", title = "Studio Site", type = "project", status = "active")
        val projB = ParaItemDto(id = "proj-beta", title = "Reading App", type = "project", status = "active")
        val calendars = listOf(
            DeviceCalendarInfo(id = 1L, displayName = "Main", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFF2554C7.toInt(), visible = true),
            DeviceCalendarInfo(id = 2L, displayName = "Studio", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFFE0762B.toInt(), visible = true),
        )
        val events = listOf(
            DeviceCalendarEvent(id = 10, calendarId = 1L, calendarName = "Main", color = 0xFF2554C7.toInt(), title = "Morning walk", startEpochMs = msBkk(2027, 1, 2, 7, 30), endEpochMs = msBkk(2027, 1, 2, 8, 30)),
            DeviceCalendarEvent(id = 11, calendarId = 2L, calendarName = "Studio", color = 0xFFE0762B.toInt(), title = "Layout review", startEpochMs = msBkk(2026, 12, 29, 10, 0), endEpochMs = msBkk(2026, 12, 29, 13, 0)),
            DeviceCalendarEvent(id = 12, calendarId = 2L, calendarName = "Studio", color = 0xFFE0762B.toInt(), title = "Sprint planning", startEpochMs = msBkk(2027, 1, 2, 11, 0), endEpochMs = msBkk(2027, 1, 2, 12, 30)),
        )
        val blocks = listOf(
            PlanBlockDto(id = "b1", title = "Prototype build", paraItemId = "proj-beta", date = "2026-12-30", startIso = "2026-12-30T09:00:00+07:00", endIso = "2026-12-30T11:30:00+07:00"),
            PlanBlockDto(id = "b2", title = "Write notes", paraItemId = "proj-alpha", date = "2027-01-02", startIso = "2027-01-02T14:00:00+07:00", endIso = "2027-01-02T16:00:00+07:00"),
        )
        val openTasks = listOf(
            TaskDto(id = "t1", title = "Renew transit card", status = "todo", dueDate = "2027-01-01"),
            TaskDto(id = "t2", title = "Book dentist visit", status = "todo", plannedDate = "2027-01-02"),
            TaskDto(id = "t3", title = "Water balcony plants", status = "inbox", plannedDate = "2027-01-02"),
        )
        val doneTasks = listOf(
            TaskDto(id = "d1", title = "Clean desk", status = "done", completedAt = "2026-12-29T08:00:00Z"),
            TaskDto(id = "d2", title = "File receipt", status = "done", completedAt = "2027-01-01T04:00:00Z"),
            TaskDto(id = "d3", title = "Sort photos", status = "done", completedAt = "2027-01-02T02:00:00Z"),
        )
        val health = HealthSummaryDto(
            targetSleepMinutes = 480,
            latestSleep = SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 458),
            sleepNights = (0..6).map { offset ->
                SleepNightDto(sleepDate = "2027-01-02".let { java.time.LocalDate.parse(it).minusDays(offset.toLong()).toString() }, durationMinutes = 420 + (offset % 3) * 25)
            },
            latestWeight = WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
            weightHistory = listOf(
                WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
                WeightEntryDto(id = "w0", valueNum = 72.8, localDay = "2026-12-03"),
            ),
        )
        val month = MoneyMonthDto(
            month = "2027-01",
            space = "personal",
            budgetSatang = 1_500_000L,
            spentSatang = 420_000L,
            leftSatang = 1_080_000L,
            statementThrough = "2027-01-01",
        )
        val contacts = listOf(
            ContactDto(id = "c1", name = "Jordan", balanceSatang = 65_000L),
            ContactDto(id = "c2", name = "Taylor", balanceSatang = -25_000L),
        )
        val habits = listOf(
            HabitProgressDto(id = "h1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE),
            HabitProgressDto(id = "h2", name = "Evening read", kind = HabitKind.NFC, today = HabitDayState.DONE),
            HabitProgressDto(id = "h3", name = "Daily walk", kind = HabitKind.STEPS, today = HabitDayState.PENDING),
            HabitProgressDto(id = "h4", name = "Strength", kind = HabitKind.WORKOUT, today = HabitDayState.MISSED),
        )
        val goals = listOf(
            GoalDto(id = "g1", title = "Reach target weight", measure = GoalMeasure.Weight(68.0).toJsonObject(), status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "on_track")),
            GoalDto(id = "g2", title = "Emergency fund", measure = GoalMeasure.Save(5_000_000L).toJsonObject(), status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "behind")),
            GoalDto(id = "g3", title = "Read 12 books", measure = GoalMeasure.None.toJsonObject(), status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "on_track")),
        )
        return MainUiState(
            config = demoConfig,
            today = TodayResponse(todayDateBkk = "2027-01-02", topTasks = openTasks, openTaskCount = openTasks.size, paraItems = listOf(projA, projB), health = health),
            allTasks = openTasks,
            blocks = blocks,
            paraItems = listOf(projA, projB),
            calendarPermissionGranted = true,
            deviceCalendars = calendars,
            calendarEvents = events,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            healthPermissionState = HealthPermissionState(sleepGranted = true, weightGranted = true),
            notificationPermissionGranted = true,
            trackingStatus = TrackingStatus(enabled = true, locationForegroundGranted = true, locationBackgroundGranted = true, batteryUnrestricted = true, usageAccessGranted = true),
            habits = habits,
            goals = goals,
            moneyMonth = month,
            moneyMonthKey = "2027-01",
            moneyOwes = MoneyOwesUiState(contacts = contacts),
            accountStats = AccountStatsUiState(
                doneTasks = doneTasks,
                doneTasksLoaded = true,
                tasksLoaded = true,
                habitsLoaded = true,
                goalsLoaded = true,
                contactsLoaded = true,
                accountMoneyMonth = month,
                activitySnapshot = AccountActivitySnapshot(
                    todayDate = "2027-01-02",
                    weekStartDate = "2026-12-28",
                    stepsToday = 6420L,
                    stepsSevenDayAvg = 8150L,
                    stepsDaysWithData = 7,
                    workoutsThisWeek = 3,
                    fetchedAtMs = now.toEpochMilli(),
                ),
                activityAvailability = HealthAvailability.AVAILABLE,
                activityStepsAllowed = true,
                activityWorkoutsAllowed = true,
                activityLoaded = true,
            ),
            nowInstant = now,
        )
    }

    @Test
    fun systemBackFollowsOverlayThenSettingsPageThenAccountThenHomeThenExit() {
        // 1. Overlay closes first.
        var state by mutableStateOf(
            demoState().copy(
                navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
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

        // 1. Overlay closes first.
        composeRule.waitForIdle()
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertFalse(state.showQuickCaptureSheet)
        assertEquals(SettingsPage.CALENDARS, state.navStack.currentSettingsPage)

        // 2. Settings page closes to Account.
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertNull(state.navStack.currentSettingsPage)
        assertEquals(NavRoute.Account, state.navStack.top)

        // 3. Account goes to Home.
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertEquals(NavRoute.Home, state.navStack.top)
        assertFalse(composeRule.activity.isFinishing)

        // 4. Home exits.
        assertFalse(dispatcher.hasEnabledCallbacks())
        composeRule.runOnIdle { dispatcher.onBackPressed() }
        composeRule.waitForIdle()
        assertTrue(composeRule.activity.isFinishing)
    }

    @Test
    fun homeBottomBarLight() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Settings").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Home").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Time").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Quick capture").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Money").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Account").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/home_bottom_bar_light.png")
    }

    @Test
    fun homeBottomBarDark() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/home_bottom_bar_dark.png")
    }

    @Test
    fun accountLight() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(navStack = NavStack.Account),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Scheduled").assertDoesNotExist()
        composeRule.onNodeWithText("PROFILE").assertIsDisplayed()
        composeRule.onNodeWithText("CAREER").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_light.png")
    }

    @Test
    fun accountDark() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(
                    state = demoState().copy(navStack = NavStack.Account),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_dark.png")
    }

    @Test
    fun settingsCalendarsPageLight() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(
                        navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Calendars").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/settings_calendars_page_light.png")
    }

    @Test
    fun settingsCalendarsPageDark() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(
                    state = demoState().copy(
                        navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/settings_calendars_page_dark.png")
    }

    @Test
    fun bottomBarVisibleOnlyOnRootsAndHiddenOnPushedPages() {
        var state by mutableStateOf(demoState())
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        for (root in listOf(NavRoute.Home, NavRoute.Time, NavRoute.Money, NavRoute.Account)) {
            composeRule.runOnIdle { state = state.copy(navStack = NavStack(listOf(root))) }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Home").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Time").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Quick capture").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Money").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Account").assertIsDisplayed()
            composeRule.onNodeWithContentDescription("Back").assertDoesNotExist()
        }
        val pushed = listOf(
            NavRoute.Tasks,
            NavRoute.Habits,
            NavRoute.Goals,
            NavRoute.PeaceOfMind,
            NavRoute.Body,
            NavRoute.Projects,
            NavRoute.Contacts,
            NavRoute.Places,
            NavRoute.Settings(SettingsPage.CALENDARS),
        )
        for (route in pushed) {
            composeRule.runOnIdle { state = state.copy(navStack = NavStack.Home.push(route)) }
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Home").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Time").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Quick capture").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Money").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Account").assertDoesNotExist()
            composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        }
    }
}
