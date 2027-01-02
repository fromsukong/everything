package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.career.CareerPayDto
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerSummaryDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.career.PutCareerPayRequest
import com.fromsukong.everything.career.PutCareerRoleRequest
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
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.AccountStatsUiState
import com.fromsukong.everything.ui.CareerPaySheetState
import com.fromsukong.everything.ui.CareerRoleSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.components.CareerPaySheetContent
import com.fromsukong.everything.ui.components.CareerRoleSheetContent
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class AccountHistoryAndInfoUiTest {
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

    private fun demoProfile(): ProfileViewDto = ProfileViewDto(
        birthDate = "1996-09-15",
        periods = LifePeriodsDto(
            age = 30,
            year = DateSpanDto(start = "2026-09-15", end = "2027-09-14"),
            current = QuarterPeriodDto(number = 2, start = "2026-12-15", end = "2027-03-14"),
        ),
    )

    private fun demoCareer(): CareerViewDto = CareerViewDto(
        roles = listOf(
            CareerRoleDto(
                id = "role-2",
                company = "Northwind Studio",
                title = "Senior Product Engineer",
                startDate = "2024-03-01",
                endDate = null,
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
    )

    private fun demoState(
        navStack: NavStack = NavStack.Account,
        profile: ProfileViewDto? = demoProfile(),
        career: CareerViewDto? = demoCareer(),
        goals: List<GoalDto> = listOf(
            GoalDto(id = "g-done", title = "Read 12 books", status = GoalStatus.DONE, targetDate = "2026-12-20"),
        ),
        paraItems: List<ParaItemDto> = listOf(
            ParaItemDto(id = "proj-alpha", title = "Studio Site", type = "project", status = "active"),
            ParaItemDto(id = "proj-old", title = "Desk Setup", type = "project", status = "archived", updatedAt = "2026-11-10T00:00:00Z"),
        ),
    ): MainUiState {
        val calendars = listOf(
            DeviceCalendarInfo(id = 1L, displayName = "Main", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFF2554C7.toInt(), visible = true),
            DeviceCalendarInfo(id = 2L, displayName = "Studio", accountName = "demo@example.invalid", ownerAccount = "demo@example.invalid", accessLevel = 700, color = 0xFFE0762B.toInt(), visible = true),
        )
        val events = listOf(
            DeviceCalendarEvent(id = 10, calendarId = 1L, calendarName = "Main", color = 0xFF2554C7.toInt(), title = "Morning walk", startEpochMs = msBkk(2027, 1, 2, 7, 30), endEpochMs = msBkk(2027, 1, 2, 8, 30)),
            DeviceCalendarEvent(id = 11, calendarId = 2L, calendarName = "Studio", color = 0xFFE0762B.toInt(), title = "Design review", startEpochMs = msBkk(2026, 12, 29, 10, 0), endEpochMs = msBkk(2026, 12, 29, 13, 0)),
        )
        val blocks = listOf(
            PlanBlockDto(id = "b1", title = "Write notes", paraItemId = "proj-alpha", date = "2027-01-02", startIso = "2027-01-02T14:00:00+07:00", endIso = "2027-01-02T16:00:00+07:00"),
        )
        val openTasks = listOf(
            TaskDto(id = "t1", title = "Renew transit card", status = "todo", dueDate = "2027-01-01"),
            TaskDto(id = "t2", title = "Book dentist", status = "todo", plannedDate = "2027-01-02"),
        )
        val doneTasks = listOf(
            TaskDto(id = "d1", title = "File receipt", status = "done", completedAt = "2027-01-01T04:00:00Z"),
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
                WeightEntryDto(id = "w0", valueNum = 72.8, localDay = "2026-12-03"),
            ),
        )
        val habits = listOf(
            HabitProgressDto(id = "h1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE),
            HabitProgressDto(id = "h2", name = "Evening read", kind = HabitKind.NFC, today = HabitDayState.PENDING),
            HabitProgressDto(id = "h3", name = "Daily walk", kind = HabitKind.STEPS, today = HabitDayState.DONE),
        )
        return MainUiState(
            config = demoConfig,
            navStack = navStack,
            today = TodayResponse(todayDateBkk = "2027-01-02", topTasks = openTasks, openTaskCount = openTasks.size, paraItems = paraItems, health = health),
            allTasks = openTasks,
            blocks = blocks,
            paraItems = paraItems,
            calendarPermissionGranted = true,
            deviceCalendars = calendars,
            calendarEvents = events,
            calendarSpaceIds = mapOf(2L to "proj-alpha"),
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            healthPermissionState = HealthPermissionState(sleepGranted = true, weightGranted = true),
            notificationPermissionGranted = true,
            trackingStatus = TrackingStatus(enabled = true, locationForegroundGranted = true, locationBackgroundGranted = true, batteryUnrestricted = true, usageAccessGranted = true),
            habits = habits,
            goals = goals,
            profile = profile,
            career = career,
            accountStats = AccountStatsUiState(
                doneTasks = doneTasks,
                doneTasksLoaded = true,
                tasksLoaded = true,
                habitsLoaded = true,
                goalsLoaded = true,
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

    private fun setSummaryPage(route: NavRoute) {
        val uiState = mutableStateOf(demoState(navStack = NavStack.Home.push(route)))
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = uiState.value,
                    actions = EverythingAppActions(
                        onSummaryToggle = { key, expanded ->
                            val current = uiState.value
                            uiState.value = current.copy(
                                expandedSummaryCards = if (expanded) {
                                    current.expandedSummaryCards + key
                                } else {
                                    current.expandedSummaryCards - key
                                },
                            )
                        },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun accountShowsProfileCareerHistoryAndNoWeeklyStatsAndCapturesScreenshots() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()

        // Weekly stats are gone from Account.
        composeRule.onNodeWithText("THIS WEEK").assertDoesNotExist()
        composeRule.onNodeWithText("Scheduled").assertDoesNotExist()
        composeRule.onNodeWithText("Steps").assertDoesNotExist()
        composeRule.onNodeWithText("Workouts").assertDoesNotExist()

        // Profile, Career (pay always shown), History, and Settings are present.
        composeRule.onNodeWithText("Age 30 · Q2").assertIsDisplayed()
        composeRule.onNodeWithText("71 days left").assertIsDisplayed()
        composeRule.onNodeWithText("฿68,000").assertIsDisplayed()
        composeRule.onNodeWithText("฿••,•••").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Show pay").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Hide pay").assertDoesNotExist()
        composeRule.onNodeWithText("฿74k").assertIsDisplayed()
        composeRule.onNodeWithText("+94% since first").assertIsDisplayed()
        composeRule.onNodeWithText("Read 12 books").assertExists()
        composeRule.onNodeWithText("Desk Setup").assertExists()
        composeRule.onNodeWithText("Server").assertExists()

        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_history_light.png")
    }

    @Test
    fun accountDarkScreenshot() {
        composeRule.setContent {
            EverythingTheme(darkTheme = true) {
                EverythingApp(state = demoState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("฿68,000").assertIsDisplayed()
        composeRule.onNodeWithText("฿••,•••").assertDoesNotExist()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/account_history_dark.png")
    }

    @Test
    fun currentRoleWithFutureLastDayReadsAsCurrentAndFuturePayIsNotCurrentSalary() {
        val futureLastDayCareer = demoCareer().let { view ->
            view.copy(
                roles = listOf(
                    view.roles[0].copy(
                        endDate = "2027-12-08",
                        pay = listOf(
                            CareerPayDto(id = "p3", effectiveDate = "2026-01-01", monthlySatang = 6_800_000L),
                            CareerPayDto(id = "p4", effectiveDate = "2027-02-08", monthlySatang = 9_900_000L),
                            CareerPayDto(id = "p2", effectiveDate = "2024-03-01", monthlySatang = 5_200_000L),
                        ),
                    ),
                    view.roles[1],
                ),
            )
        }
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(career = futureLastDayCareer),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Expected last day 8 Dec 2027").assertIsDisplayed()
        // Summary stays on the current non-future rate, not the future pay.
        composeRule.onNodeWithText("฿68,000").assertIsDisplayed()
        composeRule.onNodeWithText("฿99,000").assertDoesNotExist()
        composeRule.onNodeWithText("From 8 Feb 2027").assertDoesNotExist()
        composeRule.onNodeWithText("Mar 2024 – Present · 2 yr 10 mo").assertIsDisplayed()
    }

    @Test
    fun accountHidesHistoryBlockWhenEmptyAndShowsAddBirthDateRow() {
        var savedDate: String? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(
                        profile = ProfileViewDto(birthDate = null, periods = null),
                        goals = emptyList(),
                        paraItems = listOf(ParaItemDto(id = "proj-active", title = "Active", type = "project", status = "active")),
                    ),
                    actions = EverythingAppActions(onSaveBirthDate = { savedDate = it }),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("HISTORY").assertDoesNotExist()
        composeRule.onNodeWithText("Add your birth date").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitForIdle()
        assertNotNull(savedDate)
        assertEquals("1997-01-02", savedDate)
    }

    @Test
    fun accountShowsPlainMessagesForProfileAndCareerErrors() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(profile = null, career = null).copy(
                        profileError = "Update the server to use profile.",
                        careerError = "Check token money access in Settings.",
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Update the server to use profile.").assertIsDisplayed()
        composeRule.onNodeWithText("Check token money access in Settings.").assertIsDisplayed()
    }

    @Test
    fun tappingProfileOpensDatePickerToEditBirthDate() {
        var savedDate: String? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState(),
                    actions = EverythingAppActions(onSaveBirthDate = { savedDate = it }),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Age 30 · Q2").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("OK").performClick()
        composeRule.waitForIdle()
        assertEquals("1996-09-15", savedDate)
    }

    @Test
    fun careerPaySheetSavesExactIntegerSatang() {
        var saved: PutCareerPayRequest? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerPaySheetContent(
                    sheet = CareerPaySheetState(roleId = "role-2", id = "pay-new"),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { saved = it },
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithText("Paid this rate from").assertIsDisplayed()
        composeRule.onNodeWithText("Effective date").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("Paid this rate from: 2 Jan 2027").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly pay (baht)").performTextInput("72500.50")
        composeRule.onNodeWithText("Bonus (baht, optional)").performTextInput("15000")
        composeRule.onNodeWithText("Save pay").performClick()
        composeRule.waitForIdle()
        assertNotNull(saved)
        assertEquals(7_250_050L, saved?.monthlySatang)
        assertEquals(1_500_000L, saved?.bonusSatang)
        assertEquals("2027-01-02", saved?.effectiveDate)
    }

    @Test
    fun paySheetDefaultsToRoleStartWhenRoleHasNoPayYet() {
        var saved: PutCareerPayRequest? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerPaySheetContent(
                    sheet = CareerPaySheetState(
                        roleId = "role-2",
                        id = "pay-new",
                        roleStartDate = "2027-02-08",
                        roleEndDate = "2027-12-08",
                        roleHasPay = false,
                    ),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { saved = it },
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithContentDescription("Paid this rate from: 8 Feb 2027").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly pay (baht)").performTextInput("50000")
        composeRule.onNodeWithText("Save pay").performClick()
        composeRule.waitForIdle()
        assertEquals("2027-02-08", saved?.effectiveDate)
    }

    @Test
    fun paySheetDefaultsToTodayWhenRoleAlreadyHasPayButNeverAfterLastDay() {
        var saved: PutCareerPayRequest? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerPaySheetContent(
                    sheet = CareerPaySheetState(
                        roleId = "role-2",
                        id = "pay-new",
                        roleStartDate = "2022-01-01",
                        roleEndDate = "2026-12-31",
                        roleHasPay = true,
                    ),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { saved = it },
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithContentDescription("Paid this rate from: 31 Dec 2026").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly pay (baht)").performTextInput("50000")
        composeRule.onNodeWithText("Save pay").performClick()
        composeRule.waitForIdle()
        assertEquals("2026-12-31", saved?.effectiveDate)
    }

    @Test
    fun addRoleSheetSendsMonthlySalaryWithRoleStartDate() {
        var savedRole: PutCareerRoleRequest? = null
        var savedSalary: Long? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerRoleSheetContent(
                    sheet = CareerRoleSheetState(id = "role-new"),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { role, salary -> savedRole = role; savedSalary = salary },
                    onDelete = {},
                    onAddPay = {},
                    onEditPay = {},
                )
            }
        }
        composeRule.onNodeWithText("Company").performTextInput("Paperkite Co")
        composeRule.onNodeWithText("Title").performTextInput("Product Engineer")
        composeRule.onNodeWithText("Monthly salary").performTextInput("65000.50")
        composeRule.onNodeWithText("Save role").performClick()
        composeRule.waitForIdle()
        assertEquals("Paperkite Co", savedRole?.company)
        assertEquals("Product Engineer", savedRole?.title)
        assertEquals("2027-01-02", savedRole?.startDate)
        assertEquals(6_500_050L, savedSalary)
    }

    @Test
    fun addRoleSheetShowsRetrySalaryWhenRoleSavedButPayFailed() {
        var retried = false
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerRoleSheetContent(
                    sheet = CareerRoleSheetState(
                        id = "role-new",
                        error = "Role saved, but the salary could not be saved. Retry salary.",
                        pendingPay = PutCareerPayRequest(effectiveDate = "2027-01-02", monthlySatang = 5_000_000L),
                    ),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { _, _ -> },
                    onDelete = {},
                    onAddPay = {},
                    onEditPay = {},
                    onRetryPay = { retried = true },
                )
            }
        }
        composeRule.onNodeWithText("Role saved, but the salary could not be saved. Retry salary.").assertIsDisplayed()
        composeRule.onNodeWithText("Retry salary").performClick()
        composeRule.waitForIdle()
        assertTrue(retried)
    }

    @Test
    fun roleSheetListsFuturePayAsFromDateAndNeverMasksPay() {
        val existingRole = CareerRoleDto(
            id = "role-2",
            company = "Northwind Studio",
            title = "Product Engineer",
            startDate = "2024-03-01",
            endDate = "2027-12-08",
            months = 34,
            pay = listOf(
                CareerPayDto(id = "p2", effectiveDate = "2024-03-01", monthlySatang = 5_200_000L),
                CareerPayDto(id = "p4", effectiveDate = "2027-02-08", monthlySatang = 7_400_000L, bonusSatang = 1_200_000L),
            ),
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                CareerRoleSheetContent(
                    sheet = CareerRoleSheetState(id = "role-2", existing = existingRole),
                    today = LocalDate.of(2027, 1, 2),
                    onSave = { _, _ -> },
                    onDelete = {},
                    onAddPay = {},
                    onEditPay = {},
                )
            }
        }
        composeRule.onNodeWithText("Last day (empty if still there)").assertIsDisplayed()
        composeRule.onNodeWithText("From 8 Feb 2027").assertIsDisplayed()
        composeRule.onAllNodesWithText("1 Mar 2024").onFirst().assertIsDisplayed()
        composeRule.onNodeWithText("฿74,000").assertIsDisplayed()
        composeRule.onNodeWithText("฿52,000").assertIsDisplayed()
        composeRule.onNodeWithText("Show").assertDoesNotExist()
        composeRule.onNodeWithText("Hide").assertDoesNotExist()
        composeRule.onNodeWithText("Monthly salary").assertDoesNotExist()
    }

    @Test
    fun careerAddRoleSheetShowsFieldsAndCapturesScreenshot() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = demoState().copy(careerRoleSheet = CareerRoleSheetState(id = "role-new")),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add role").assertIsDisplayed()
        composeRule.onNodeWithText("Last day (empty if still there)").assertIsDisplayed()
        composeRule.onNodeWithText("Monthly salary").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/career_add_role_sheet_light.png")
    }

    @Test
    fun sectionSummariesAppearOnTimeTasksHabitsAndBodyPages() {
        // Time
        setSummaryPage(NavRoute.Time)
        composeRule.onNodeWithText("6h").assertIsDisplayed()
        composeRule.onNodeWithText("6h · 3h today").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_time").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("6h · 3h today").assertIsDisplayed()
        composeRule.onNodeWithText("Studio Site").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/time_summary_light.png")
    }

    @Test
    fun tasksSummaryCardLight() {
        setSummaryPage(NavRoute.Tasks)
        composeRule.onNodeWithText("2 open").assertIsDisplayed()
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_tasks").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        composeRule.onNodeWithText("Open").assertIsDisplayed()
        composeRule.onNodeWithText("Overdue").assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/tasks_summary_light.png")
    }

    @Test
    fun habitsSummaryCardLight() {
        setSummaryPage(NavRoute.Habits)
        composeRule.onNodeWithText("DONE TODAY").assertIsDisplayed()
        composeRule.onNodeWithText("2 of 3").assertIsDisplayed()
        composeRule.onNodeWithTag("summary_card_habits").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("2 of 3").assertCountEquals(2)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/habits_summary_light.png")
    }

    @Test
    fun bodySummaryCardLight() {
        setSummaryPage(NavRoute.Body)
        composeRule.onAllNodesWithText("7h 38m").assertCountEquals(1)
        composeRule.onAllNodesWithText("71.4 kg").assertCountEquals(1)
        composeRule.onNodeWithText("-1.4 kg (30d)").assertDoesNotExist()
        composeRule.onNodeWithText("6,420").assertDoesNotExist()
        composeRule.onNodeWithText("Avg 8,150").assertDoesNotExist()
        composeRule.onNodeWithTag("summary_card_body").performClick()
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("7h 38m").assertCountEquals(2)
        composeRule.onAllNodesWithText("71.4 kg").assertCountEquals(2)
        composeRule.onNodeWithText("-1.4 kg (30d)").assertIsDisplayed()
        composeRule.onNodeWithText("6,420").assertIsDisplayed()
        composeRule.onNodeWithText("Avg 8,150").assertIsDisplayed()
        composeRule.onAllNodesWithText("3").onFirst().assertIsDisplayed()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/body_summary_light.png")
    }
}
