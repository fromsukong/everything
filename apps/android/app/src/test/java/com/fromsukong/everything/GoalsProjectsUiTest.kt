package com.fromsukong.everything

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.career.CareerRoleDto
import com.fromsukong.everything.career.CareerViewDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileViewDto
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.profile.UpcomingQuarterDto
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.GoalSheetState
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.ParaEditSheetState
import java.time.Instant
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w412dp-h1400dp-xxhdpi")
class GoalsProjectsUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig("https://example.invalid", "demo", "dev-1")
    private val now = Instant.parse("2027-01-02T04:00:00Z")

    private val demoProfile = ProfileViewDto(
        birthDate = "1996-05-14",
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

    @Test
    fun goalsScreenGroupsByQuartersHidesMarkDoneAndReopensOnlyDropped() {
        val goals = listOf(
            GoalDto(
                id = "g-now",
                title = "Change studio job",
                targetDate = "2027-02-13",
                measure = GoalMeasure.Career(null).toJsonObject(),
                steps = listOf(GoalStepDto("s1", "Update portfolio", done = false, dueDate = "2027-01-20")),
                status = GoalStatus.ACTIVE,
                progress = GoalProgressDto(pace = "no_data"),
            ),
            GoalDto(
                id = "g-unknown",
                title = "Future tracked goal",
                targetDate = "2027-04-01",
                measure = buildJsonObject { put("kind", JsonPrimitive("mystery_kind")) },
                status = GoalStatus.ACTIVE,
                progress = GoalProgressDto(pace = "no_data"),
            ),
            GoalDto(
                id = "g-done",
                title = "Finished goal",
                measure = GoalMeasure.None.toJsonObject(),
                status = GoalStatus.DONE,
                progress = GoalProgressDto(percent = 100, pace = "on_track"),
            ),
            GoalDto(
                id = "g-dropped",
                title = "Paused idea",
                measure = GoalMeasure.None.toJsonObject(),
                status = GoalStatus.DROPPED,
                progress = GoalProgressDto(pace = "no_data"),
            ),
        )

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        navStack = NavStack.Home.push(NavRoute.Goals),
                        profile = demoProfile,
                        goals = goals,
                        nowInstant = now,
                    ),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("THIS YEAR").assertIsDisplayed()
        composeRule.onNodeWithText("This quarter · age 30 Q3").assertIsDisplayed()
        composeRule.onNodeWithText("Next quarter").assertIsDisplayed()
        composeRule.onNodeWithText("LONG TERM").assertIsDisplayed()
        composeRule.onNodeWithText("Done when you leave this job").assertIsDisplayed()
        composeRule.onNodeWithText("Tracked on a newer version").assertIsDisplayed()
        composeRule.onNodeWithText("20 Jan").assertIsDisplayed()

        // Manual "Mark done" is completely gone.
        composeRule.onAllNodesWithText("Mark done").assertCountEquals(0)
        // "Reopen" appears exactly once (for the dropped goal, not the done goal).
        composeRule.onAllNodesWithText("Reopen").assertCountEquals(1)
    }

    @Test
    fun goalSheetChoosesCareerMeasureAndQuarter() {
        var saved: PutGoalRequest? = null
        val career = CareerViewDto(
            roles = listOf(
                CareerRoleDto(
                    id = "role-acme",
                    company = "Example Studio",
                    title = "Designer",
                    startDate = "2024-03-01",
                ),
            ),
        )

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        navStack = NavStack.Home.push(NavRoute.Goals),
                        profile = demoProfile,
                        career = career,
                        goalSheet = GoalSheetState(id = "g-new", existing = null),
                        nowInstant = now,
                    ),
                    actions = EverythingAppActions(onSaveGoal = { saved = it }),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Title").performTextInput("Move on")
        composeRule.onNodeWithText("This quarter · 13 Feb").performScrollTo().performClick()
        composeRule.onNodeWithText("Leave this job").performScrollTo().performClick()
        composeRule.onNodeWithText("Example Studio").performScrollTo().performClick()
        composeRule.onNodeWithText("Save goal").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertNotNull(saved)
        assertEquals("Move on", saved?.title)
        assertEquals("2027-02-13", saved?.targetDate)
        assertEquals("career", saved?.measure?.get("kind")?.jsonPrimitive?.content)
        assertEquals("role-acme", saved?.measure?.get("roleId")?.jsonPrimitive?.content)
    }

    @Test
    fun goalSheetPreservesUnknownMeasureOnSave() {
        var saved: PutGoalRequest? = null
        val existingUnknown = GoalDto(
            id = "g-u",
            title = "Keep tracking",
            startDate = "2027-01-01",
            measure = buildJsonObject {
                put("kind", JsonPrimitive("future_metric"))
                put("target", JsonPrimitive(42))
            },
        )

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        navStack = NavStack.Home.push(NavRoute.Goals),
                        profile = demoProfile,
                        goalSheet = GoalSheetState(id = "g-u", existing = existingUnknown),
                        nowInstant = now,
                    ),
                    actions = EverythingAppActions(onSaveGoal = { saved = it }),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Save goal").performScrollTo().performClick()
        composeRule.waitForIdle()

        assertEquals(existingUnknown.measure, saved?.measure)
    }

    @Test
    fun paraScreenHasNoNewTaskButtonAndOpensParaDetail() {
        var navigated: NavRoute? = null
        val project = ParaItemDto(id = "p-1", slug = "studio", title = "Studio Site", type = "project", status = "active")
        val area = ParaItemDto(id = "a-1", slug = "health", title = "Health", type = "area", status = "active")

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        navStack = NavStack.Home.push(NavRoute.Projects),
                        paraItems = listOf(project, area),
                        profile = demoProfile,
                        nowInstant = now,
                    ),
                    actions = EverythingAppActions(onNavigate = { navigated = it }),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithContentDescription("New task").assertCountEquals(0)
        composeRule.onNodeWithText("Health").performClick()
        assertEquals(NavRoute.ParaDetail("a-1"), navigated)
    }

    @Test
    fun paraEditSheetForAreaShowsColorsWithoutPeriod() {
        var savedColor: ColorPatch? = null
        var savedStart: DatePatch? = null
        var savedTarget: DatePatch? = null

        val project = ParaItemDto(id = "p-1", slug = "studio", title = "Studio Site", type = "project", status = "active")
        val area = ParaItemDto(id = "a-1", slug = "health", title = "Health", type = "area", status = "active")

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(
                        config = demoConfig,
                        navStack = NavStack.Home.push(NavRoute.Projects),
                        paraItems = listOf(project, area),
                        profile = demoProfile,
                        paraEditSheet = ParaEditSheetState(item = area),
                        nowInstant = now,
                    ),
                    actions = EverythingAppActions(
                        onSaveParaItem = { s, t, c ->
                            savedStart = s
                            savedTarget = t
                            savedColor = c
                        },
                    ),
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onAllNodesWithText("BY WHEN").assertCountEquals(0)
        composeRule.onNodeWithContentDescription("Teal").performClick()
        composeRule.onNodeWithText("Save area").performClick()
        composeRule.waitForIdle()

        assertEquals(DatePatch.Keep, savedStart)
        assertEquals(DatePatch.Keep, savedTarget)
        assertEquals(ColorPatch.Set("#0F766E"), savedColor)
    }
}
