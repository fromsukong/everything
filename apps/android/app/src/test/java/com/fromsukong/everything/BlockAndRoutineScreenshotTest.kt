package com.fromsukong.everything

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.RoutineSheetState
import com.fromsukong.everything.ui.RoutinesUiState
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.RoutineSheetContent
import com.fromsukong.everything.ui.screens.RoutinesScreen
import com.fromsukong.everything.ui.screens.TimeScreen
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BlockAndRoutineScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val demoConfig = ServerConfig("https://example.invalid", "demo", "demo")
    private val today = LocalDate.of(2027, 1, 11) // Monday
    private val now = Instant.parse("2027-01-11T02:30:00Z") // 09:30 BKK

    private val demoPlaces = listOf(
        PlaceDto("p-1", "North Library", mapsUrl = "https://maps.example/north-lib"),
        PlaceDto("p-2", "Studio Room", lat = 13.75, lng = 100.52),
    )

    private val demoRoutines = listOf(
        RoutineDto("r-sleep", "Rest hours", "#6D28D9", listOf(1, 2, 3, 4, 5, 6, 7), "22:30", "07:00"),
        RoutineDto("r-focus", "Focus block", "#1E44E8", listOf(1, 2, 3, 4, 5), "08:30", "12:00"),
        RoutineDto("r-move", "Move & errands", "#0F766E", listOf(1, 3, 5), "17:00", "19:00"),
    )

    private val demoBlocks = listOf(
        PlanBlockDto(
            id = "b-1",
            title = "Write quarterly notes",
            startIso = "2027-01-11T09:00:00+07:00",
            endIso = "2027-01-11T10:30:00+07:00",
            repeat = "daily",
            repeatUntil = "2027-01-31",
            date = "2027-01-11",
            seriesStartIso = "2027-01-11T09:00:00+07:00",
            place = BlockPlaceDto("p-1", "North Library", mapsUrl = "https://maps.example/north-lib"),
        ),
        PlanBlockDto(
            id = "b-2",
            title = "Team check-in",
            startIso = "2027-01-11T11:00:00+07:00",
            endIso = "2027-01-11T12:00:00+07:00",
            date = "2027-01-11",
        ),
    )

    private fun captureDayView(dark: Boolean, name: String) {
        val state = MainUiState(
            config = demoConfig,
            nowInstant = now,
            timeSelectedDate = today,
            calendarPermissionGranted = true,
            blocks = demoBlocks,
            places = com.fromsukong.everything.ui.PlacesUiState(supported = true, items = demoPlaces),
            routines = RoutinesUiState(supported = true, items = demoRoutines),
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                TimeScreen(
                    state = state,
                    onRequestCalendarPermission = {},
                )
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun captureRoutinePage(dark: Boolean, name: String) {
        val state = MainUiState(
            config = demoConfig,
            routines = RoutinesUiState(supported = true, items = demoRoutines),
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                RoutinesScreen(
                    state = state,
                    onBack = {},
                    onAddRoutine = {},
                    onEditRoutine = {},
                    onRefresh = {},
                )
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun captureBlockSheet(dark: Boolean, name: String) {
        val existing = demoBlocks.first()
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EverythingThemeTokens.colors.sheet)
                        .padding(vertical = 16.dp),
                ) {
                    BlockSheetContent(
                        sheet = BlockSheetState(
                            existing = existing,
                            initialDraft = BlockDraft(
                                title = existing.title,
                                date = today,
                                startTime = LocalTime.of(9, 0),
                                durationMinutes = 60,
                                repeat = "daily",
                                repeatUntil = TriState.Value("2027-01-31"),
                                placeId = TriState.Value("p-1"),
                            ),
                        ),
                        openTasks = emptyList(),
                        paraChoices = emptyList(),
                        today = today,
                        onSave = { _, _ -> },
                        onRemove = {},
                        places = demoPlaces,
                    )
                }
            }
        }
        composeRule.onNodeWithText("Every time").performClick()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    private fun captureRoutineSheet(dark: Boolean, name: String) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EverythingThemeTokens.colors.sheet)
                        .padding(vertical = 16.dp),
                ) {
                    RoutineSheetContent(
                        sheet = RoutineSheetState(id = demoRoutines.first().id, existing = demoRoutines.first()),
                        onSave = {},
                        onDelete = {},
                    )
                }
            }
        }
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test fun dayViewWithRoutinesLight() = captureDayView(false, "day_view_routines_light")
    @Test fun dayViewWithRoutinesDark() = captureDayView(true, "day_view_routines_dark")
    @Test fun routinePageLight() = captureRoutinePage(false, "routine_page_light")
    @Test fun routinePageDark() = captureRoutinePage(true, "routine_page_dark")
    @Test fun routineSheetLight() = captureRoutineSheet(false, "routine_sheet_light")
    @Test fun routineSheetDark() = captureRoutineSheet(true, "routine_sheet_dark")
    @Test fun blockSheetPlaceAndEndsLight() = captureBlockSheet(false, "block_sheet_place_ends_light")
    @Test fun blockSheetPlaceAndEndsDark() = captureBlockSheet(true, "block_sheet_place_ends_dark")
}
