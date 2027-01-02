package com.fromsukong.everything

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.goals.GOALS_SERVER_MISSING_MESSAGE
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.habits.HabitDayDto
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitParams
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HabitsGoalsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    private val today = LocalDate.of(2027, 1, 2)

    private fun sampleDays(pattern: (Int) -> String): List<HabitDayDto> =
        (0 until 35).map { idx ->
            val date = today.minusDays((34 - idx).toLong())
            HabitDayDto(date = date.toString(), state = pattern(idx))
        }

    private val demoHabits = listOf(
        HabitProgressDto(
            id = "h-nfc",
            name = "Morning sunscreen",
            kind = HabitKind.NFC,
            params = HabitParams.Nfc(listOf("550e8400-e29b-41d4-a716-446655440000")).toJsonObject(),
            perWeek = 7,
            today = "done",
            weekDone = 5,
            streak = 9,
            streakUnit = "day",
            days = sampleDays { idx ->
                when {
                    idx < 5 -> "before"
                    idx % 6 == 0 -> "missed"
                    else -> "done"
                }
            },
        ),
        HabitProgressDto(
            id = "h-workout",
            name = "Strength session",
            kind = HabitKind.WORKOUT,
            params = HabitParams.Workout(minMinutes = 40).toJsonObject(),
            perWeek = 3,
            today = "pending",
            weekDone = 2,
            streak = 4,
            streakUnit = "week",
            days = sampleDays { idx ->
                when {
                    idx == 34 -> "pending"
                    idx % 3 == 0 -> "done"
                    idx % 5 == 0 -> "unknown"
                    else -> "missed"
                }
            },
        ),
        HabitProgressDto(
            id = "h-sleep",
            name = "Sleep 7.5 hours",
            kind = HabitKind.SLEEP,
            params = HabitParams.Sleep(minHours = 7.5, bedBefore = "23:30").toJsonObject(),
            perWeek = 7,
            today = "missed",
            weekDone = 4,
            streak = 0,
            streakUnit = "day",
            days = sampleDays { idx ->
                when {
                    idx == 34 -> "missed"
                    idx % 4 == 0 -> "unknown"
                    idx % 7 == 2 -> "missed"
                    else -> "done"
                }
            },
        ),
        HabitProgressDto(
            id = "h-steps",
            name = "Daily walk",
            kind = HabitKind.STEPS,
            params = HabitParams.Steps(minSteps = 8000).toJsonObject(),
            perWeek = 5,
            today = "unknown",
            weekDone = 3,
            streak = 2,
            streakUnit = "week",
            days = sampleDays { idx ->
                when {
                    idx == 34 -> "unknown"
                    idx % 2 == 0 -> "done"
                    else -> "missed"
                }
            },
        ),
    )

    private val demoGoals = listOf(
        GoalDto(
            id = "g-weight",
            title = "Reach target weight",
            targetDate = "2027-06-30",
            measure = GoalMeasure.Weight(68.0).toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(
                percent = 45,
                current = 72.4,
                target = 68.0,
                start = 76.0,
                pace = "on_track",
            ),
        ),
        GoalDto(
            id = "g-save",
            title = "Rainy-day fund",
            targetDate = "2027-12-31",
            measure = GoalMeasure.Save(10_000_000L).toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(
                percent = 12,
                current = 1_200_000.0,
                target = 10_000_000.0,
                start = 0.0,
                pace = "behind",
                asOf = "2026-12-31",
            ),
        ),
        GoalDto(
            id = "g-spend",
            title = "Keep monthly spending down",
            measure = GoalMeasure.Spend(1_500_000L, "all").toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(
                percent = 104,
                current = 1_560_000.0,
                target = 1_500_000.0,
                pace = "over",
                asOf = "2026-12-31",
            ),
        ),
        GoalDto(
            id = "g-habit",
            title = "Practice acoustic guitar",
            measure = GoalMeasure.Habit("h-nfc").toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(
                percent = 67,
                pace = "on_track",
                weekDone = 2,
                perWeek = 3,
                streak = 3,
                streakUnit = "week",
            ),
        ),
        GoalDto(
            id = "g-learn",
            title = "Learn basic baking",
            measure = GoalMeasure.None.toJsonObject(),
            steps = listOf(
                GoalStepDto("s1", "Read starter guide", done = true),
                GoalStepDto("s2", "Bake first loaf", done = false),
            ),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(percent = 50, pace = "no_data"),
        ),
        GoalDto(
            id = "g-done",
            title = "Read six books",
            measure = GoalMeasure.None.toJsonObject(),
            status = GoalStatus.DONE,
            progress = GoalProgressDto(percent = 100, pace = "on_track"),
        ),
    )

    private fun capture(name: String, dark: Boolean, state: MainUiState) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun habitsLight() = capture(
        "habits_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Habits),
            habits = demoHabits,
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun habitsDark() = capture(
        "habits_dark",
        dark = true,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Habits),
            habits = demoHabits,
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun goalsLight() = capture(
        "goals_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            goals = demoGoals,
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun goalsDark() = capture(
        "goals_dark",
        dark = true,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            goals = demoGoals,
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun goalsServerMissingLight() = capture(
        "goals_server_missing_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            goalsError = GOALS_SERVER_MISSING_MESSAGE,
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun todayTrackingOffLight() = capture(
        "today_tracking_off_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home,
            trackingStatus = TrackingStatus(enabled = false),
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )

    @Test
    fun todayTrackingOffDark() = capture(
        "today_tracking_off_dark",
        dark = true,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home,
            trackingStatus = TrackingStatus(enabled = false),
            nowInstant = Instant.parse("2027-01-02T04:00:00Z"),
        ),
    )
}
