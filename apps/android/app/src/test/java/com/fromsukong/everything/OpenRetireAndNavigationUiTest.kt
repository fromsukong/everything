package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerSummaryDto
import com.fromsukong.everything.career.CareerViewDto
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
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.AccountStatsUiState
import com.fromsukong.everything.ui.AnuphanFamily
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.GeistMonoFamily
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MoneyOwesUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.TimeTab
import com.fromsukong.everything.ui.components.HEADER_SCROLL_DIVIDER_TAG
import com.fromsukong.everything.ui.containsThai
import com.fromsukong.everything.ui.figureTextStyle
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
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
class OpenRetireAndNavigationUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun msBkk(day: Int, hour: Int, min: Int = 0): Long =
        ZonedDateTime.of(2027, 1, day, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun longTasks(): List<TaskDto> = (1..28).map { i ->
        TaskDto(
            id = "task-$i",
            title = if (i == 2) "ซื้อนมและไข่ที่ตลาด" else "Sample task item $i",
            status = "todo",
            plannedDate = "2027-01-02",
        )
    }

    private fun longCalendars(): List<DeviceCalendarInfo> = (1..22).map { i ->
        DeviceCalendarInfo(
            id = i.toLong(),
            displayName = "Calendar $i",
            accountName = "demo@example.invalid",
            ownerAccount = "demo@example.invalid",
            accessLevel = 700,
            color = if (i % 2 == 0) 0xFF0F766E.toInt() else 0xFFC2410C.toInt(),
            visible = true,
        )
    }

    private fun demoState(
        navStack: NavStack = NavStack.Home,
        includeThai: Boolean = false,
    ): MainUiState {
        val tasks = longTasks()
        val calendars = longCalendars()
        val events = (0..10).flatMap { dayOffset ->
            val d = 2 + dayOffset
            listOf(
                DeviceCalendarEvent(
                    id = (dayOffset * 10 + 1).toLong(),
                    calendarId = 1L,
                    calendarName = "Calendar 1",
                    color = 0xFF0F766E.toInt(),
                    title = if (includeThai && dayOffset == 0) "ประชุมทีมตอนสาย" else "Planning session ${dayOffset + 1}",
                    startEpochMs = msBkk(d, 11, 0),
                    endEpochMs = msBkk(d, 12, 0),
                ),
                DeviceCalendarEvent(
                    id = (dayOffset * 10 + 2).toLong(),
                    calendarId = 2L,
                    calendarName = "Calendar 2",
                    color = 0xFFC2410C.toInt(),
                    title = "Evening walk ${dayOffset + 1}",
                    startEpochMs = msBkk(d, 17, 30),
                    endEpochMs = msBkk(d, 18, 30),
                ),
            ) + if (dayOffset == 0) {
                // A fourth remaining row today keeps Home taller than the viewport for scroll tests.
                listOf(
                    DeviceCalendarEvent(
                        id = 999L,
                        calendarId = 2L,
                        calendarName = "Calendar 2",
                        color = 0xFFC2410C.toInt(),
                        title = "Late call",
                        startEpochMs = msBkk(d, 19, 0),
                        endEpochMs = msBkk(d, 20, 0),
                    ),
                )
            } else {
                emptyList()
            }
        }
        val blocks = listOf(
            PlanBlockDto(
                id = "b1",
                title = "Deep focus",
                date = "2027-01-02",
                startIso = "2027-01-02T14:00:00+07:00",
                endIso = "2027-01-02T15:30:00+07:00",
            ),
        )
        val health = HealthSummaryDto(
            targetSleepMinutes = 480,
            latestSleep = SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 465),
            sleepNights = (0..6).map { offset ->
                SleepNightDto(
                    sleepDate = LocalDate.of(2027, 1, 2).minusDays(offset.toLong()).toString(),
                    durationMinutes = 430 + (offset % 3) * 25,
                )
            },
            latestWeight = WeightEntryDto(id = "w1", valueNum = 70.6, localDay = "2027-01-02"),
            weightHistory = listOf(
                WeightEntryDto(id = "w1", valueNum = 70.6, localDay = "2027-01-02"),
                WeightEntryDto(id = "w0", valueNum = 71.2, localDay = "2026-12-26"),
            ),
        )
        val month = MoneyMonthDto(
            month = "2027-01",
            space = "personal",
            budgetSatang = 1_800_000L,
            spentSatang = 540_000L,
            leftSatang = 1_260_000L,
            statementThrough = "2027-01-01",
        )
        val habits = listOf(
            HabitProgressDto(id = "h1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE),
            HabitProgressDto(id = "h2", name = "Evening read", kind = HabitKind.NFC, today = HabitDayState.PENDING),
        )
        val goals = listOf(
            GoalDto(
                id = "g1",
                title = "Save emergency buffer",
                measure = GoalMeasure.Save(5_000_000L).toJsonObject(),
                status = GoalStatus.ACTIVE,
                progress = GoalProgressDto(pace = "on_track"),
            ),
        )
        return MainUiState(
            config = ServerConfig(
                baseUrl = "https://example.invalid",
                bearerToken = "demo",
                deviceId = "android-demo",
            ),
            navStack = navStack,
            today = TodayResponse(
                todayDateBkk = "2027-01-02",
                topTasks = tasks.take(5),
                openTaskCount = tasks.size,
                health = health,
            ),
            allTasks = tasks,
            blocks = blocks,
            paraItems = listOf(
                ParaItemDto(id = "proj-a", title = "Studio Site", type = "project", status = "active"),
                ParaItemDto(id = "proj-old", title = "Reading Archive", type = "project", status = "archived", updatedAt = "2026-11-15T00:00:00Z"),
            ),
            calendarPermissionGranted = true,
            deviceCalendars = calendars,
            calendarEvents = events,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            healthPermissionState = HealthPermissionState(sleepGranted = true, weightGranted = true),
            notificationPermissionGranted = true,
            trackingStatus = TrackingStatus(enabled = true),
            habits = habits,
            goals = goals + listOf(
                GoalDto(id = "g-done-1", title = "Ship mobile prototype", status = GoalStatus.DONE, targetDate = "2026-12-10"),
            ),
            profile = ProfileViewDto(
                birthDate = "1996-09-15",
                periods = LifePeriodsDto(
                    age = 30,
                    year = DateSpanDto(start = "2026-09-15", end = "2027-09-14"),
                    current = QuarterPeriodDto(number = 2, start = "2026-12-15", end = "2027-03-14"),
                ),
            ),
            career = CareerViewDto(
                roles = listOf(
                    CareerRoleDto(
                        id = "role-2",
                        company = "Northwind Studio",
                        title = "Senior Product Engineer",
                        startDate = "2024-03-01",
                        months = 34,
                        pay = listOf(
                            CareerPayDto(id = "p3", effectiveDate = "2026-01-01", monthlySatang = 6_800_000L),
                            CareerPayDto(id = "p2", effectiveDate = "2024-03-01", monthlySatang = 5_200_000L),
                        ),
                    ),
                    CareerRoleDto(
                        id = "role-1",
                        company = "Contoso Labs",
                        title = "Product Engineer",
                        startDate = "2022-01-01",
                        endDate = "2024-02-28",
                        months = 26,
                        pay = listOf(
                            CareerPayDto(id = "p1", effectiveDate = "2022-01-01", monthlySatang = 3_500_000L),
                        ),
                    ),
                ),
                summary = CareerSummaryDto(
                    currentMonthlySatang = 6_800_000L,
                    firstMonthlySatang = 3_500_000L,
                    changePercent = 94L,
                    totalMonths = 60L,
                ),
            ),
            moneyMonth = month,
            moneyMonthKey = "2027-01",
            moneyOwes = MoneyOwesUiState(contacts = listOf(ContactDto(id = "c1", name = "Jordan Lee", balanceSatang = 45_000L))),
            accountStats = AccountStatsUiState(
                tasksLoaded = true,
                doneTasksLoaded = true,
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

    private fun SemanticsNodeInteraction.scrollValue(): Float {
        val range = fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            ?: error("Node does not expose VerticalScrollAxisRange")
        return range.value()
    }

    private fun scrollDown(tag: String) {
        composeRule.onNodeWithTag(tag).performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + height * 0.15f)
        }
        composeRule.waitForIdle()
    }

    private fun advanceNavAnimation() {
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
    }

    @Test
    fun typographyUsesGeistMonoForFiguresAndAnuphanForThai() {
        val base = TextStyle(fontSize = 24.sp)
        assertFalse(containsThai("7h 45m"))
        assertFalse(containsThai("12,600 left"))
        // U+0E3F (฿) is included in Geist Mono, so money figures stay monospaced.
        assertFalse(containsThai("฿12,600 left"))
        assertTrue(containsThai("ซื้อนมและไข่"))
        assertTrue(containsThai("ประชุม 10:00"))
        assertEquals(GeistMonoFamily, figureTextStyle("7h 45m", base).fontFamily)
        assertEquals(GeistMonoFamily, figureTextStyle("12,600 left", base).fontFamily)
        assertEquals(GeistMonoFamily, figureTextStyle("฿12,600 left", base).fontFamily)
        assertEquals(AnuphanFamily, figureTextStyle("ซื้อนมและไข่", base).fontFamily)
        assertEquals(AnuphanFamily, figureTextStyle("ประชุม 10:00", base).fontFamily)
    }

    @Test
    fun openRetireScreenshotsAndFixedHeaderDivider() {
        // Home light (with Thai task text to visually verify Thai glyph rendering)
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = demoState(includeThai = true), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("ประชุมทีมตอนสาย").assertIsDisplayed()
        composeRule.onNodeWithTag(HEADER_SCROLL_DIVIDER_TAG).assertDoesNotExist()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/openretire_home_light.png")
    }

    @Test
    fun openRetireHomeDarkScreenshot() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(state = demoState(includeThai = true), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/openretire_home_dark.png")
    }

    @Test
    fun openRetirePushedTasksWithBackButtonAndScrolledFixedHeader() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(navStack = NavStack.Home.push(NavRoute.Tasks)),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Back").assertIsDisplayed()
        composeRule.onNodeWithText("Back").assertDoesNotExist()
        composeRule.onNodeWithTag(HEADER_SCROLL_DIVIDER_TAG).assertDoesNotExist()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/openretire_tasks_back_light.png")

        val headerTopBefore = composeRule.onNodeWithContentDescription("Back")
            .fetchSemanticsNode().boundsInRoot.top
        scrollDown("scroll_tasks")
        val headerTopAfter = composeRule.onNodeWithContentDescription("Back")
            .fetchSemanticsNode().boundsInRoot.top
        assertEquals(headerTopBefore, headerTopAfter, 0.5f)
        composeRule.onNodeWithTag(HEADER_SCROLL_DIVIDER_TAG).assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/openretire_tasks_scrolled_light.png")
    }

    @Test
    fun homePreservesScrollAcrossTabSwitchAndPushPop() {
        var state by mutableStateOf(demoState(navStack = NavStack.Home))
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(
                        onNavigate = { state = state.copy(navStack = state.navStack.push(it)) },
                        onSwitchTab = { state = state.copy(navStack = state.navStack.switchTab(it)) },
                        onBack = { state = state.copy(navStack = state.navStack.pop()) },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
        scrollDown("scroll_home")
        val scrolledPos = composeRule.onNodeWithTag("scroll_home").scrollValue()
        assertTrue("Expected Home to scroll > 0, got $scrolledPos", scrolledPos > 0f)

        // Switch Home -> Account -> Home
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.switchTab(NavRoute.Account)) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.switchTab(NavRoute.Home)) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag("scroll_home").scrollValue(), 1f)

        // Push Tasks -> Pop back to Home
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Tasks)) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag("scroll_home").scrollValue(), 1f)
    }

    @Test
    fun accountPreservesScrollAcrossTabSwitchAndPushPop() {
        var state by mutableStateOf(demoState(navStack = NavStack.Account))
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        scrollDown("scroll_account")
        val scrolledPos = composeRule.onNodeWithTag("scroll_account").scrollValue()
        assertTrue("Expected Account to scroll > 0, got $scrolledPos", scrolledPos > 0f)

        // Switch Account -> Home -> Account
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.switchTab(NavRoute.Home)) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.switchTab(NavRoute.Account)) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag("scroll_account").scrollValue(), 1f)

        // Push Settings -> Pop back to Account
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Settings(SettingsPage.CALENDARS))) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag("scroll_account").scrollValue(), 1f)
    }

    @Test
    fun tasksPreservesScrollAcrossPushAndPop() {
        var state by mutableStateOf(demoState(navStack = NavStack.Home.push(NavRoute.Tasks)))
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        scrollDown("scroll_tasks")
        val scrolledPos = composeRule.onNodeWithTag("scroll_tasks").scrollValue()
        assertTrue("Expected Tasks to scroll > 0, got $scrolledPos", scrolledPos > 0f)

        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Contacts)) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag("scroll_tasks").scrollValue(), 1f)
    }

    @Test
    fun timePreservesScrollAndSelectedTabAndDateAcrossPushAndPop() {
        val targetDate = LocalDate.of(2027, 1, 5)
        var state by mutableStateOf(
            demoState(navStack = NavStack.Home.push(NavRoute.Time)).copy(
                timeTab = TimeTab.DAY,
                timeSelectedDate = targetDate,
            ),
        )
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        scrollDown("scroll_time_day")
        val dayScrolledPos = composeRule.onNodeWithTag("scroll_time_day").scrollValue()
        assertTrue("Expected Time Day to scroll > 0, got $dayScrolledPos", dayScrolledPos > 0f)

        // Push another screen and pop back to Time Day
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Settings(SettingsPage.CALENDARS))) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(TimeTab.DAY, state.timeTab)
        assertEquals(targetDate, state.timeSelectedDate)
        composeRule.onNodeWithText("Tue 5 Jan").assertIsDisplayed()
        assertEquals(dayScrolledPos, composeRule.onNodeWithTag("scroll_time_day").scrollValue(), 1f)

        // Switch to Agenda, scroll, push and pop
        composeRule.runOnIdle { state = state.copy(timeTab = TimeTab.AGENDA) }
        composeRule.waitForIdle()
        scrollDown("scroll_time_agenda")
        val agendaScrolledPos = composeRule.onNodeWithTag("scroll_time_agenda").scrollValue()
        assertTrue("Expected Time Agenda to scroll > 0, got $agendaScrolledPos", agendaScrolledPos > 0f)

        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Contacts)) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(TimeTab.AGENDA, state.timeTab)
        assertEquals(agendaScrolledPos, composeRule.onNodeWithTag("scroll_time_agenda").scrollValue(), 1f)
    }

    @Test
    fun settingsPreservesScrollAcrossPushAndPop() {
        val calendarsRoute = NavRoute.Settings(SettingsPage.CALENDARS)
        var state by mutableStateOf(demoState(navStack = NavStack.Account.push(calendarsRoute)))
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        val tag = "scroll_settings_${SettingsPage.CALENDARS.id}"
        scrollDown(tag)
        val scrolledPos = composeRule.onNodeWithTag(tag).scrollValue()
        assertTrue("Expected Settings Calendars to scroll > 0, got $scrolledPos", scrolledPos > 0f)

        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.push(NavRoute.Settings(SettingsPage.SERVER))) }
        advanceNavAnimation()
        composeRule.runOnIdle { state = state.copy(navStack = state.navStack.pop()) }
        advanceNavAnimation()
        assertEquals(scrolledPos, composeRule.onNodeWithTag(tag).scrollValue(), 1f)
    }
}
