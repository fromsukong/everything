package com.fromsukong.everything

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.places.PlaceDto
import com.fromsukong.everything.routines.PutRoutineRequest
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.RoutineSheetState
import com.fromsukong.everything.ui.RoutinesUiState
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.RoutineSheetContent
import com.fromsukong.everything.ui.screens.RoutinesScreen
import com.fromsukong.everything.ui.screens.TimeScreen
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class BlockAndRoutineUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 11) // Monday
    private val now = Instant.parse("2027-01-11T02:00:00Z") // 09:00 BKK

    private val libraryPlace = PlaceDto(
        id = "p-lib",
        name = "North Library",
        mapsUrl = "https://maps.example/north-lib",
    )
    private val unsafePlace = PlaceDto(
        id = "p-bad",
        name = "Plain Cafe",
        mapsUrl = "javascript:alert(1)",
    )

    @Test
    fun blockSheetShowsRepeatEndsOnlyWhenRepeatingAndEmitsTriState() {
        var savedDraft: BlockDraft? = null
        val existing = PlanBlockDto(
            id = "b-rep",
            title = "Standup",
            startIso = "2027-01-11T09:00:00+07:00",
            endIso = "2027-01-11T09:30:00+07:00",
            repeat = "daily",
            repeatUntil = "2027-01-25",
            date = "2027-01-11",
            seriesStartIso = "2027-01-11T09:00:00+07:00",
            place = BlockPlaceDto("p-lib", "North Library", "https://maps.example/north-lib"),
        )
        var openedUri: String? = null

        composeRule.setContent {
            EverythingTheme {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = existing,
                        initialDraft = BlockDraft(
                            title = existing.title,
                            date = today,
                            startTime = LocalTime.of(9, 0),
                            durationMinutes = 30,
                            repeat = "daily",
                            repeatUntil = TriState.Value("2027-01-25"),
                            placeId = TriState.Value("p-lib"),
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = today,
                    onSave = { _, draft -> savedDraft = draft },
                    onRemove = {},
                    places = listOf(libraryPlace, unsafePlace),
                    onOpenInMaps = { openedUri = it },
                )
            }
        }

        // Open in Maps fires safe URI.
        composeRule.onNodeWithTag("block_open_in_maps").performClick()
        assertEquals("https://maps.example/north-lib", openedUri)

        // Saving untouched repeating block keeps both fields as Absent.
        composeRule.onNodeWithText("Every time").performClick()
        composeRule.onNodeWithTag("block_repeat_ends_date").assertIsDisplayed()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(TriState.Absent, savedDraft?.repeatUntil)
        assertEquals(TriState.Absent, savedDraft?.placeId)

        // Clear repeatUntil ("Never") and clear place ("None").
        composeRule.onNodeWithTag("block_repeat_ends_never").performClick()
        composeRule.onNodeWithTag("block_place_chip").performClick()
        composeRule.onNodeWithText("None").performClick()
        composeRule.onNodeWithText("Save").performClick()
        assertEquals(TriState.Clear, savedDraft?.repeatUntil)
        assertEquals(TriState.Clear, savedDraft?.placeId)
    }

    @Test
    fun blockSheetHidesOpenInMapsForUnsafeScheme() {
        composeRule.setContent {
            EverythingTheme {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = null,
                        initialDraft = BlockDraft(
                            title = "Meetup",
                            date = today,
                            startTime = LocalTime.of(10, 0),
                            durationMinutes = 60,
                            placeId = TriState.Value("p-bad"),
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = today,
                    onSave = { _, _ -> },
                    onRemove = {},
                    places = listOf(unsafePlace),
                )
            }
        }
        composeRule.onNodeWithTag("block_open_in_maps").assertDoesNotExist()
    }

    @Test
    fun timeScreenRendersRoutineBandsBehindBlocksAndDoesNotInterceptTaps() {
        var emptyTappedTime: LocalTime? = null
        var clickedBlock: PlanBlockDto? = null
        var routinesOpened = false

        val block = PlanBlockDto(
            id = "b-1",
            title = "Team review",
            startIso = "2027-01-11T10:00:00+07:00",
            endIso = "2027-01-11T11:00:00+07:00",
            date = "2027-01-11",
            place = BlockPlaceDto("p-lib", "North Library"),
        )
        val routine = RoutineDto("r-focus", "Focus hours", "#1E44E8", listOf(1), "08:00", "12:00")
        val state = MainUiState(
            nowInstant = now,
            timeSelectedDate = today,
            calendarPermissionGranted = true,
            blocks = listOf(block),
            routines = RoutinesUiState(supported = true, items = listOf(routine)),
        )

        composeRule.setContent {
            EverythingTheme {
                TimeScreen(
                    state = state,
                    onRequestCalendarPermission = {},
                    onBlockClick = { clickedBlock = it },
                    onEmptySlotClick = { _, t -> emptyTappedTime = t },
                    onOpenRoutines = { routinesOpened = true },
                )
            }
        }

        // Header Routine button opens the page.
        composeRule.onNodeWithTag("time_open_routines").performClick()
        assertTrue(routinesOpened)

        // Block shows its place name and remains clickable.
        composeRule.onNodeWithText("North Library").assertIsDisplayed()
        composeRule.onNodeWithText("Team review").performClick()
        assertEquals("b-1", clickedBlock?.id)

        // Tapping directly on an uncovered part of the routine band (08:30, above the 10:00 block)
        // passes straight through to the empty-slot tap handler.
        composeRule.onNodeWithTag("routine_band_r-focus_480").performTouchInput {
            click(androidx.compose.ui.geometry.Offset(x = width / 2f, y = height * 0.15f))
        }
        composeRule.waitForIdle()
        assertEquals(LocalTime.of(8, 30), emptyTappedTime)
    }

    @Test
    fun timeScreenHidesRoutineFeatureOn404UnsupportedServer() {
        val state = MainUiState(
            nowInstant = now,
            timeSelectedDate = today,
            calendarPermissionGranted = true,
            routines = RoutinesUiState(
                supported = false,
                items = listOf(RoutineDto("r-focus", "Focus hours", "#1E44E8", listOf(1), "08:00", "12:00")),
            ),
        )
        composeRule.setContent {
            EverythingTheme {
                TimeScreen(
                    state = state,
                    onRequestCalendarPermission = {},
                )
            }
        }
        composeRule.onNodeWithTag("time_open_routines").assertDoesNotExist()
        composeRule.onNodeWithTag("routine_band_r-focus_480").assertDoesNotExist()
    }

    @Test
    fun routinesScreenListsMidnightRoutineAndSheetSaves() {
        val night = RoutineDto("r-night", "Quiet hours", "#6D28D9", listOf(1, 2, 3, 4, 5), "22:30", "06:30")
        var edited: RoutineDto? = null
        composeRule.setContent {
            EverythingTheme {
                RoutinesScreen(
                    state = MainUiState(routines = RoutinesUiState(supported = true, items = listOf(night))),
                    onBack = {},
                    onAddRoutine = {},
                    onEditRoutine = { edited = it },
                    onRefresh = {},
                )
            }
        }
        composeRule.onNodeWithText("Quiet hours").assertIsDisplayed()
        composeRule.onNodeWithText("22:30–06:30 (+1)").assertIsDisplayed()
        composeRule.onNodeWithText("Weekdays").assertIsDisplayed()
        composeRule.onNodeWithTag("routine_card_r-night").performClick()
        assertEquals("r-night", edited?.id)
    }

    @Test
    fun routineSheetCreatesWithSwatchAndWeekdays() {
        var saved: PutRoutineRequest? = null
        composeRule.setContent {
            EverythingTheme {
                RoutineSheetContent(
                    sheet = RoutineSheetState(id = "new-1"),
                    onSave = { saved = it },
                    onDelete = {},
                )
            }
        }
        composeRule.onNodeWithTag("routine_title_input").performTextInput("Deep work")
        composeRule.onNodeWithTag("routine_color_teal").performClick()
        composeRule.onNodeWithTag("routine_day_6").performClick()
        composeRule.onNodeWithTag("routine_save").performClick()
        assertNotNull(saved)
        assertEquals("Deep work", saved?.title)
        assertEquals("#0F766E", saved?.color)
        assertEquals(listOf(1, 2, 3, 4, 5, 6), saved?.days)
        assertEquals("09:00", saved?.startTime)
        assertEquals("12:00", saved?.endTime)
    }
}
