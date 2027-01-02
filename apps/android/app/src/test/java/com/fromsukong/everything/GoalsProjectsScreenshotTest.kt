package com.fromsukong.everything

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.periods.PARA_EDIT_FORBIDDEN_MESSAGE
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
import com.github.takahirom.roborazzi.captureRoboImage
import java.io.ByteArrayOutputStream
import java.time.Instant
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class GoalsProjectsScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    private val now = Instant.parse("2027-01-02T04:00:00Z")

    // Invented birth date for demo screenshots.
    private val demoProfile = ProfileViewDto(
        birthDate = "1996-05-14",
        periods = LifePeriodsDto(
            age = 30,
            year = DateSpanDto(start = "2026-05-14", end = "2027-05-13"),
            current = QuarterPeriodDto(number = 3, start = "2026-11-14", end = "2027-02-13"),
            upcoming = listOf(
                UpcomingQuarterDto(age = 30, number = 3, start = "2026-11-14", end = "2027-02-13"),
                UpcomingQuarterDto(age = 30, number = 4, start = "2027-02-14", end = "2027-05-13"),
                UpcomingQuarterDto(age = 31, number = 1, start = "2027-05-14", end = "2027-08-13"),
            ),
        ),
    )

    private val demoGoals = listOf(
        GoalDto(
            id = "g-past",
            title = "Renew reading card",
            targetDate = "2026-12-28",
            measure = GoalMeasure.None.toJsonObject(),
            steps = listOf(
                GoalStepDto("s1", "Collect form", done = false, dueDate = "2026-12-20"),
                GoalStepDto("s2", "Drop off at desk", done = false, dueDate = "2027-01-10"),
            ),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(percent = 0, pace = "behind"),
        ),
        GoalDto(
            id = "g-now",
            title = "Reach target weight",
            targetDate = "2027-02-13",
            measure = GoalMeasure.Weight(68.0).toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(percent = 55, current = 71.5, target = 68.0, start = 76.0, pace = "on_track"),
        ),
        GoalDto(
            id = "g-career",
            title = "Move to next chapter",
            targetDate = "2027-05-13",
            measure = GoalMeasure.Career(null).toJsonObject(),
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(pace = "no_data"),
        ),
        GoalDto(
            id = "g-unknown",
            title = "Future sensor goal",
            measure = buildJsonObject { put("kind", JsonPrimitive("future_metric")) },
            status = GoalStatus.ACTIVE,
            progress = GoalProgressDto(pace = "no_data"),
        ),
        GoalDto(
            id = "g-done",
            title = "Read six books",
            measure = GoalMeasure.None.toJsonObject(),
            status = GoalStatus.DONE,
            progress = GoalProgressDto(percent = 100, pace = "on_track"),
        ),
        GoalDto(
            id = "g-dropped",
            title = "Start podcast series",
            measure = GoalMeasure.None.toJsonObject(),
            status = GoalStatus.DROPPED,
            progress = GoalProgressDto(pace = "no_data"),
        ),
    )

    private val demoThumbBytes: ByteArray = createSyntheticThumbnail()

    private val demoPara = listOf(
        ParaItemDto(
            id = "p-site",
            slug = "studio-site",
            title = "Studio Site",
            type = "project",
            status = "active",
            startDate = "2026-11-14",
            targetDate = "2027-02-13",
            color = "#1E44E8",
            hasImage = true,
            imageUpdatedAt = "2027-01-01T00:00:00Z",
        ),
        ParaItemDto(
            id = "p-book",
            slug = "field-notes",
            title = "Field Notes Handbook",
            type = "project",
            status = "active",
            startDate = "2026-10-01",
            targetDate = "2026-12-29",
            color = "#BE123C",
        ),
        ParaItemDto(
            id = "p-garden",
            slug = "balcony-garden",
            title = "Balcony Garden",
            type = "project",
            status = "active",
            color = "#15803D",
        ),
        ParaItemDto(
            id = "a-health",
            slug = "health",
            title = "Health",
            type = "area",
            status = "active",
            color = "#0F766E",
        ),
        ParaItemDto(
            id = "a-craft",
            slug = "craft",
            title = "Craft",
            type = "area",
            status = "active",
            color = "#6D28D9",
        ),
    )

    private val demoThumbnails = mapOf("p-site" to demoThumbBytes)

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
    fun goalsGroupedLight() = capture(
        "goals_grouped_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            profile = demoProfile,
            goals = demoGoals,
            nowInstant = now,
        ),
    )

    @Test
    fun goalsGroupedDark() = capture(
        "goals_grouped_dark",
        dark = true,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            profile = demoProfile,
            goals = demoGoals,
            nowInstant = now,
        ),
    )

    @Test
    fun goalSheetWithPeriodsLight() = capture(
        "goal_sheet_periods_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            profile = demoProfile,
            goals = demoGoals,
            goalSheet = GoalSheetState(id = "g-past", existing = demoGoals.first()),
            nowInstant = now,
        ),
    )

    @Test
    fun goalSheetNoBirthDateLight() = capture(
        "goal_sheet_no_birthdate_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Goals),
            profile = ProfileViewDto(birthDate = null, periods = null),
            goals = demoGoals,
            goalSheet = GoalSheetState(id = "g-new", existing = null),
            nowInstant = now,
        ),
    )

    @Test
    fun projectsPeriodLight() = capture(
        "projects_period_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Projects),
            profile = demoProfile,
            paraItems = demoPara,
            paraThumbnails = demoThumbnails,
            nowInstant = now,
        ),
    )

    @Test
    fun projectsPeriodDark() = capture(
        "projects_period_dark",
        dark = true,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Projects),
            profile = demoProfile,
            paraItems = demoPara,
            paraThumbnails = demoThumbnails,
            nowInstant = now,
        ),
    )

    @Test
    fun paraEditSheetForbiddenLight() = capture(
        "project_period_sheet_403_light",
        dark = false,
        state = MainUiState(
            config = demoConfig,
            navStack = NavStack.Home.push(NavRoute.Projects),
            profile = demoProfile,
            paraItems = demoPara,
            paraThumbnails = demoThumbnails,
            paraEditSheet = ParaEditSheetState(
                item = demoPara.first(),
                error = PARA_EDIT_FORBIDDEN_MESSAGE,
            ),
            nowInstant = now,
        ),
    )

    private fun createSyntheticThumbnail(): ByteArray {
        val bmp = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        paint.color = 0xFF1E44E8.toInt()
        canvas.drawRect(0f, 0f, 128f, 128f, paint)
        paint.color = 0xFF60A5FA.toInt()
        canvas.drawCircle(92f, 36f, 28f, paint)
        paint.color = 0xFFEEF2FF.toInt()
        canvas.drawRect(20f, 76f, 108f, 96f, paint)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.JPEG, 90, out)
        bmp.recycle()
        return out.toByteArray()
    }
}
