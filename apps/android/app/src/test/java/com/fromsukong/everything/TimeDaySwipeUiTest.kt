package com.fromsukong.everything

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.screens.TimeScreen
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
class TimeDaySwipeUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today: LocalDate = LocalDate.of(2027, 1, 31)
    private val now: Instant = ZonedDateTime.of(2027, 1, 31, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun msBkk(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun demoCalendars(): List<DeviceCalendarInfo> = listOf(
        DeviceCalendarInfo(
            id = 1L,
            displayName = "Main",
            accountName = "demo@example.invalid",
            ownerAccount = "demo@example.invalid",
            accessLevel = 700,
            color = 0xFF2554C7.toInt(),
            visible = true,
        ),
    )

    private fun demoState(
        selectedDate: LocalDate? = null,
        blocks: List<PlanBlockDto> = emptyList(),
        events: List<DeviceCalendarEvent> = emptyList(),
        calendars: List<DeviceCalendarInfo> = emptyList(),
    ): MainUiState = MainUiState(
        config = ServerConfig(
            baseUrl = "https://example.invalid",
            bearerToken = "demo-token",
            deviceId = "demo-android",
        ),
        today = TodayResponse(todayDateBkk = today.toString()),
        blocks = blocks,
        calendarPermissionGranted = true,
        deviceCalendars = calendars,
        calendarEvents = events,
        timeSelectedDate = selectedDate,
        nowInstant = now,
    )

    private fun SemanticsNodeInteraction.scrollValue(): Float {
        val range = fetchSemanticsNode().config.getOrNull(SemanticsProperties.VerticalScrollAxisRange)
            ?: error("Node does not expose VerticalScrollAxisRange")
        return range.value()
    }

    @Test
    fun swipeChangesDayAndSyncsHeaderMonthWithoutAgenda() {
        val changes = mutableListOf<LocalDate>()
        var uiState by mutableStateOf(demoState())
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                TimeScreen(
                    state = uiState,
                    onOpenSpaces = {},
                    onTimeDateChange = { date ->
                        changes += date
                        uiState = uiState.copy(timeSelectedDate = date)
                    },
                    onRequestCalendarPermission = {},
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("January").assertIsDisplayed()
        composeRule.onNodeWithText("Sun 31 Jan").assertIsDisplayed()
        composeRule.onNodeWithTag("scroll_time_day").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Previous day").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Next day").assertIsDisplayed()
        composeRule.onNodeWithTag("time_prev_day").assertIsDisplayed()
        composeRule.onNodeWithTag("time_next_day").assertIsDisplayed()
        composeRule.onNodeWithText("Agenda").assertDoesNotExist()
        composeRule.onNodeWithTag("time_agenda_toggle").assertDoesNotExist()
        composeRule.onNodeWithText("Today").assertDoesNotExist()
        composeRule.onAllNodesWithText("10:00").assertCountEquals(1)

        composeRule.onNodeWithTag("scroll_time_day").performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertIsDisplayed()
        assertEquals(LocalDate.of(2027, 2, 1), changes.last())

        composeRule.onNodeWithTag("scroll_time_day").performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("January").assertIsDisplayed()
        composeRule.onNodeWithText("Sun 31 Jan").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertDoesNotExist()
        assertEquals(today, changes.last())

        composeRule.onNodeWithContentDescription("Next day").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()
        composeRule.onNodeWithText("Today").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("January").assertIsDisplayed()
        composeRule.onNodeWithText("Sun 31 Jan").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertDoesNotExist()

        composeRule.onNodeWithContentDescription("Previous day").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("January").assertIsDisplayed()
        composeRule.onNodeWithText("Sat 30 Jan").assertIsDisplayed()
        composeRule.onNodeWithText("Today").assertIsDisplayed()
    }

    @Test
    fun dayKeepsBlockEventEmptySlotAndVerticalScrollBehavior() {
        val selected = LocalDate.of(2027, 2, 1)
        val block = PlanBlockDto(
            id = "blk-focus",
            title = "Deep focus",
            date = "2027-02-01",
            startIso = "2027-02-01T10:00:00+07:00",
            endIso = "2027-02-01T11:00:00+07:00",
        )
        val event = DeviceCalendarEvent(
            id = 7,
            calendarId = 1L,
            calendarName = "Main",
            color = 0xFF2554C7.toInt(),
            title = "Design review",
            startEpochMs = msBkk(2027, 2, 1, 11, 0),
            endEpochMs = msBkk(2027, 2, 1, 12, 0),
        )
        var clickedBlock: PlanBlockDto? = null
        var clickedEvent: DeviceCalendarEvent? = null
        val emptySlots = mutableListOf<Pair<LocalDate, LocalTime>>()

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                TimeScreen(
                    state = demoState(
                        selectedDate = selected,
                        blocks = listOf(block),
                        events = listOf(event),
                        calendars = demoCalendars(),
                    ),
                    onOpenSpaces = {},
                    onRequestCalendarPermission = {},
                    onEventClick = { clickedEvent = it },
                    onBlockClick = { clickedBlock = it },
                    onEmptySlotClick = { date, time -> emptySlots += date to time },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()
        val scrollBefore = composeRule.onNodeWithTag("scroll_time_day").scrollValue()
        assertEquals(1260f, scrollBefore, 1f)

        composeRule.onNodeWithText("Deep focus").performClick()
        composeRule.waitForIdle()
        assertEquals(block, clickedBlock)
        composeRule.onNodeWithText("Design review").performClick()
        composeRule.waitForIdle()
        assertEquals(event, clickedEvent)
        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()
        assertTrue(emptySlots.isEmpty())

        composeRule.onNodeWithTag("scroll_time_day").performTouchInput {
            click(Offset(width * 0.65f, 60.dp.toPx()))
        }
        composeRule.waitForIdle()
        assertEquals(listOf(selected to LocalTime.of(8, 0)), emptySlots)

        composeRule.onNodeWithTag("scroll_time_day").performTouchInput {
            swipeUp(startY = bottom * 0.85f, endY = top + height * 0.15f)
        }
        composeRule.waitForIdle()
        val scrollAfter = composeRule.onNodeWithTag("scroll_time_day").scrollValue()
        assertTrue(
            "Expected vertical scroll to increase, got before=$scrollBefore after=$scrollAfter",
            scrollAfter > scrollBefore,
        )
        assertEquals(listOf(selected to LocalTime.of(8, 0)), emptySlots)
    }

    @Test
    fun longPressBlockDragOnNonTodayDaySendsMovedRangeWithoutSwipeOrClick() {
        val selected = LocalDate.of(2027, 2, 1)
        val block = PlanBlockDto(
            id = "blk-focus",
            title = "Deep focus",
            date = "2027-02-01",
            startIso = "2027-02-01T10:00:00+07:00",
            endIso = "2027-02-01T11:00:00+07:00",
        )
        var clickedBlock: PlanBlockDto? = null
        var moved: Triple<PlanBlockDto, LocalDate, DragTimeRange>? = null
        val emptySlots = mutableListOf<Pair<LocalDate, LocalTime>>()

        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                TimeScreen(
                    state = demoState(
                        selectedDate = selected,
                        blocks = listOf(block),
                        calendars = demoCalendars(),
                    ),
                    onOpenSpaces = {},
                    onRequestCalendarPermission = {},
                    onBlockClick = { clickedBlock = it },
                    onBlockMoveOrResize = { movedBlock, date, range ->
                        moved = Triple(movedBlock, date, range)
                    },
                    onEmptySlotClick = { date, time -> emptySlots += date to time },
                )
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()

        composeRule.onNodeWithText("Deep focus").performTouchInput {
            down(center)
            advanceEventTime(700)
            moveBy(Offset(-120.dp.toPx(), 30.dp.toPx()))
            advanceEventTime(50)
            up()
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("February").assertIsDisplayed()
        composeRule.onNodeWithText("Mon 1 Feb").assertIsDisplayed()
        assertNull(clickedBlock)
        assertTrue(emptySlots.isEmpty())
        val result = moved
        assertNotNull(result)
        assertEquals("blk-focus", result?.first?.id)
        assertEquals(selected, result?.second)
        assertEquals(DragTimeRange(630, 690), result?.third)
    }
}
