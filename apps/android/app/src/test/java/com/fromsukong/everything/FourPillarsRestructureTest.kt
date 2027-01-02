package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.domain.computePeaceOfMindSummary
import com.fromsukong.everything.domain.formatRelaxDuration
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.goals.splitGoalsThisYearAndLongTerm
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.profile.UpcomingQuarterDto
import com.fromsukong.everything.profile.buildPurposePatch
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.screens.TASKS_CHIP_TAG_PREFIX
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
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
class FourPillarsRestructureTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val demoConfig = ServerConfig("https://example.invalid", "demo", "demo-dev")
    // Sat 2 Jan 2027 14:00 Bangkok (week: Mon 28 Dec 2026 .. Sun 3 Jan 2027)
    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 14, 0, 0, 0, BangkokZone).toInstant()
    private val today: LocalDate = LocalDate.of(2027, 1, 2)

    private val studioProject = ParaItemDto(
        id = "proj-studio",
        slug = "studio-site",
        title = "Studio Site",
        type = "project",
        status = "active",
        color = "#1E44E8",
        startDate = "2026-12-01",
        targetDate = "2027-02-28",
        githubRepos = listOf("example/studio-site"),
    )
    private val healthArea = ParaItemDto(
        id = "area-health",
        slug = "health",
        title = "Health",
        type = "area",
        status = "active",
        color = "#0F766E",
    )
    private val relaxArea = ParaItemDto(
        id = "area-relax",
        slug = "relax",
        title = "Relax",
        type = "area",
        status = "active",
        color = "#6D28D9",
    )
    private val emptyArea = ParaItemDto(
        id = "area-reading",
        slug = "reading",
        title = "Reading",
        type = "area",
        status = "active",
        color = "#B45309",
    )

    private val demoProfile = ProfileViewDto(
        birthDate = "1996-05-14",
        purpose = "Build calm, useful tools.\nStay strong and present with family.",
        periods = LifePeriodsDto(
            age = 30,
            year = DateSpanDto(start = "2026-05-14", end = "2027-05-13"),
            current = QuarterPeriodDto(number = 3, start = "2026-11-14", end = "2027-02-13"),
            upcoming = listOf(
                UpcomingQuarterDto(age = 30, number = 3, start = "2026-11-14", end = "2027-02-13"),
                UpcomingQuarterDto(age = 30, number = 4, start = "2027-02-14", end = "2027-05-13"),
            ),
        ),
    )

    private val demoTasks = listOf(
        TaskDto(id = "t-1", title = "Draft landing page", status = "todo", paraItemId = "proj-studio", plannedDate = "2027-01-02"),
        TaskDto(id = "t-2", title = "Book annual checkup", status = "todo", paraItemId = "area-health", dueDate = "2027-01-05"),
        TaskDto(id = "t-3", title = "Buy coffee beans", status = "inbox", plannedDate = "2027-01-02"),
        TaskDto(
            id = "gh-1",
            title = "Fix header alignment",
            status = "todo",
            paraItemId = "proj-studio",
            externalSource = "github",
            externalId = "example/studio-site#18",
        ),
    )

    private val demoHabits = listOf(
        HabitProgressDto(id = "h-1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE, weekDone = 4, perWeek = 5),
        HabitProgressDto(id = "h-2", name = "Evening walk", kind = HabitKind.STEPS, today = HabitDayState.PENDING, weekDone = 2, perWeek = 5),
        HabitProgressDto(id = "h-3", name = "Lights out by 23:00", kind = HabitKind.SLEEP, today = HabitDayState.MISSED, weekDone = 3, perWeek = 7),
    )

    private val demoGoals = listOf(
        GoalDto(
            id = "g-q3",
            title = "Finish redesign launch",
            targetDate = "2027-02-10",
            measure = GoalMeasure.None.toJsonObject(),
            steps = listOf(GoalStepDto("s1", "Review copy", done = true), GoalStepDto("s2", "Publish site", done = false, dueDate = "2027-01-25")),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(pace = "on_track"),
        ),
        GoalDto(
            id = "g-q4",
            title = "Save travel fund",
            targetDate = "2027-04-30",
            measure = GoalMeasure.Save(3_000_000L).toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(percent = 65, pace = "on_track"),
        ),
        GoalDto(
            id = "g-lt",
            title = "Run a half marathon",
            targetDate = "2028-01-15",
            measure = GoalMeasure.None.toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(pace = "no_data"),
        ),
        GoalDto(
            id = "g-nodate",
            title = "Learn basic carpentry",
            measure = GoalMeasure.None.toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(pace = "no_data"),
        ),
    )

    private val demoBlocks = listOf(
        // Previous week -> excluded
        PlanBlockDto(id = "b-prev", title = "Last week read", paraItemId = "area-relax", date = "2026-12-27", startIso = "2026-12-27T15:00:00+07:00", endIso = "2026-12-27T17:00:00+07:00"),
        // Ended this week (overlapping 10:00-11:00 and 10:30-12:00 -> merged 120m)
        PlanBlockDto(id = "b-1", title = "Reading in park", paraItemId = "area-relax", date = "2026-12-30", startIso = "2026-12-30T10:00:00+07:00", endIso = "2026-12-30T11:00:00+07:00"),
        PlanBlockDto(id = "b-2", title = "Tea break", paraItemId = "area-relax", date = "2026-12-30", startIso = "2026-12-30T10:30:00+07:00", endIso = "2026-12-30T12:00:00+07:00"),
        // Ended today 09:00-09:45 -> +45m = 165m (2h 45m)
        PlanBlockDto(id = "b-3", title = "Quiet coffee", paraItemId = "area-relax", date = "2027-01-02", startIso = "2027-01-02T09:00:00+07:00", endIso = "2027-01-02T09:45:00+07:00"),
        // Other area -> excluded
        PlanBlockDto(id = "b-other", title = "Gym", paraItemId = "area-health", date = "2027-01-01", startIso = "2027-01-01T18:00:00+07:00", endIso = "2027-01-01T19:00:00+07:00"),
        // Upcoming today & tomorrow
        PlanBlockDto(id = "b-up-1", title = "Evening walk", paraItemId = "area-relax", date = "2027-01-02", startIso = "2027-01-02T17:30:00+07:00", endIso = "2027-01-02T18:30:00+07:00"),
        PlanBlockDto(id = "b-up-2", title = "Sunday nap", paraItemId = "area-relax", date = "2027-01-03", startIso = "2027-01-03T13:00:00+07:00", endIso = "2027-01-03T14:00:00+07:00"),
    )

    private fun baseState(): MainUiState = MainUiState(
        config = demoConfig,
        paraItems = listOf(studioProject, healthArea, relaxArea, emptyArea),
        allTasks = demoTasks,
        habits = demoHabits,
        goals = demoGoals,
        profile = demoProfile,
        blocks = demoBlocks,
        nowInstant = now,
    )

    @Test
    fun peaceOfMindSummaryMergesEndedBlocksAndListsUpcoming() {
        val summary = computePeaceOfMindSummary(demoBlocks, listOf(studioProject, healthArea, relaxArea), now, BangkokZone)
        assertEquals("area-relax", summary.relaxArea?.id)
        assertEquals(165L, summary.relaxedMinutesThisWeek)
        assertEquals("2h 45m", formatRelaxDuration(summary.relaxedMinutesThisWeek))
        assertEquals("45m", formatRelaxDuration(45L))
        assertEquals("2h", formatRelaxDuration(120L))
        assertEquals(listOf("b-up-1", "b-up-2"), summary.upcomingBlocks.map { it.block.id })
        assertEquals("Today", summary.upcomingBlocks[0].dayLabel)
        assertEquals("Tomorrow", summary.upcomingBlocks[1].dayLabel)

        val missing = computePeaceOfMindSummary(demoBlocks, listOf(studioProject, healthArea), now, BangkokZone)
        assertNull(missing.relaxArea)
        assertEquals(0L, missing.relaxedMinutesThisWeek)
        assertTrue(missing.upcomingBlocks.isEmpty())
    }

    @Test
    fun goalsSplitIntoThisYearAndLongTermAndPurposeRedacts() {
        val split = splitGoalsThisYearAndLongTerm(demoGoals, demoProfile.periods, today)
        assertEquals(listOf("g-q3", "g-q4"), split.thisYearGroups.flatMap { it.goals }.map { it.id })
        assertEquals(listOf("g-lt", "g-nodate"), split.longTermGoals.map { it.id })

        assertTrue(buildPurposePatch(demoProfile, demoProfile.purpose.orEmpty()).isEmpty())
        val changed = buildPurposePatch(demoProfile, "Line A\r\nLine B")
        assertEquals(TriState.Value("Line A\nLine B"), changed.purpose)
        assertFalse(changed.toString().contains("Line A"))
        assertFalse(demoProfile.toString().contains("calm, useful tools"))
        assertEquals(TriState.Clear, buildPurposePatch(demoProfile, "   ").purpose)
    }

    @Test
    fun peaceOfMindWithoutRelaxAreaShowsSinglePromptLine() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState().copy(
                        navStack = NavStack.Home.push(NavRoute.PeaceOfMind),
                        paraItems = listOf(studioProject, healthArea),
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Add a \"Relax\" area to track peace of mind.").assertIsDisplayed()
        composeRule.onNodeWithText("Add relax block").assertDoesNotExist()
    }

    @Test
    fun tasksChipsFilterOpenTasksHideGithubIssuesAndPassSelectedIdToAdd() {
        var addedForParaId: String? = "UNSET"
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Tasks)),
                    actions = EverythingAppActions(onOpenCaptureForPara = { addedForParaId = it }),
                )
            }
        }
        composeRule.waitForIdle()

        // GitHub issue never appears in Tasks.
        composeRule.onNodeWithText("Fix header alignment").assertDoesNotExist()
        // Empty area "Reading" has no open tasks so it should not appear as a chip.
        composeRule.onNodeWithTag("${TASKS_CHIP_TAG_PREFIX}area-reading").assertDoesNotExist()

        // All shows all 3 own tasks.
        composeRule.onNodeWithText("Draft landing page").assertIsDisplayed()
        composeRule.onNodeWithText("Book annual checkup").assertIsDisplayed()
        composeRule.onNodeWithText("Buy coffee beans").assertIsDisplayed()

        // Selecting Studio Site filters list and passes id on "+".
        composeRule.onNodeWithTag("${TASKS_CHIP_TAG_PREFIX}proj-studio").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Draft landing page").assertIsDisplayed()
        composeRule.onNodeWithText("Book annual checkup").assertDoesNotExist()
        composeRule.onNodeWithText("Buy coffee beans").assertDoesNotExist()
        composeRule.onNodeWithContentDescription("New task").performClick()
        assertEquals("proj-studio", addedForParaId)

        // Back to All shows all 3 again and passes null.
        composeRule.onNodeWithTag("${TASKS_CHIP_TAG_PREFIX}all").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Book annual checkup").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("New task").performClick()
        assertNull(addedForParaId)
    }

    @Test
    fun projectPageShowsTasksGithubIssuesDatesAndEditAction() {
        var edited: ParaItemDto? = null
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState().copy(
                        navStack = NavStack.Account.push(NavRoute.Projects).push(NavRoute.ParaDetail("proj-studio")),
                    ),
                    actions = EverythingAppActions(onEditParaItem = { edited = it }),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Draft landing page").assertIsDisplayed()
        composeRule.onNodeWithText("GITHUB ISSUES").assertIsDisplayed()
        composeRule.onNodeWithText("Fix header alignment").assertIsDisplayed()
        composeRule.onNodeWithText("#18").assertIsDisplayed()
        composeRule.onNodeWithText("Edit").performClick()
        assertEquals("proj-studio", edited?.id)
    }

    @Test
    fun purposeCardOpensEditorCallback() {
        var openedEditor = false
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Goals)),
                    actions = EverythingAppActions(onOpenPurposeEdit = { openedEditor = true }),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Purpose").assertIsDisplayed()
        composeRule.onNodeWithTag("life_purpose_card").assertIsDisplayed().performClick()
        assertTrue(openedEditor)
    }

    // Roborazzi screenshots: light and dark of Home, Purpose, Peace of mind, Tasks, and a project page.
    private fun capture(name: String, dark: Boolean, state: MainUiState) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun homeLightShot() = capture("pillars_home_light", dark = false, state = baseState())
    @Test fun homeDarkShot() = capture("pillars_home_dark", dark = true, state = baseState())

    @Test fun purposeLightShot() = capture("pillars_purpose_light", dark = false, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Goals)))
    @Test fun purposeDarkShot() = capture("pillars_purpose_dark", dark = true, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Goals)))

    @Test fun peaceOfMindLightShot() = capture("pillars_peace_of_mind_light", dark = false, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.PeaceOfMind)))
    @Test fun peaceOfMindDarkShot() = capture("pillars_peace_of_mind_dark", dark = true, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.PeaceOfMind)))

    @Test fun tasksLightShot() = capture("pillars_tasks_light", dark = false, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Tasks)))
    @Test fun tasksDarkShot() = capture("pillars_tasks_dark", dark = true, state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Tasks)))

    @Test fun projectPageLightShot() = capture("pillars_project_page_light", dark = false, state = baseState().copy(navStack = NavStack.Account.push(NavRoute.Projects).push(NavRoute.ParaDetail("proj-studio"))))
    @Test fun projectPageDarkShot() = capture("pillars_project_page_dark", dark = true, state = baseState().copy(navStack = NavStack.Account.push(NavRoute.Projects).push(NavRoute.ParaDetail("proj-studio"))))
}
