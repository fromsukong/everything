package com.fromsukong.everything

import android.provider.CalendarContract
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.ui.BlockSheetMode
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.components.BlockSheetContent
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BlockSheetLengthUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 1)

    @Test
    fun customOpensInlineAndTypingIsNotFoughtWhileClampingOnSave() {
        var saved: BlockDraft? = null
        composeRule.setContent {
            EverythingTheme {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = null,
                        initialDraft = BlockDraft(
                            title = "Deep focus",
                            date = today,
                            startTime = LocalTime.of(14, 0),
                            durationMinutes = 60,
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = today,
                    onSave = { _, draft -> saved = draft },
                    onRemove = {},
                )
            }
        }

        composeRule.onNodeWithText("15 min").assertIsDisplayed()
        composeRule.onNodeWithText("30 min").assertIsDisplayed()
        composeRule.onNodeWithText("1 h").assertIsDisplayed()
        composeRule.onNodeWithText("2 h").assertIsDisplayed()
        composeRule.onNodeWithText("Ends 15:00").assertIsDisplayed()

        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithContentDescription("Hours").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Minutes").assertIsDisplayed()

        // Step up by 15 min -> 1h 15m -> Ends 15:15
        composeRule.onNodeWithContentDescription("Increase length by 15 minutes").performClick()
        composeRule.onNodeWithText("Ends 15:15").assertIsDisplayed()

        // Enter 0 h 5 min: field keeps "5", hint and saved value clamp to 15 min
        composeRule.onNodeWithContentDescription("Hours").performTextClearance()
        composeRule.onNodeWithContentDescription("Hours").performTextInput("0")
        composeRule.onNodeWithContentDescription("Minutes").performTextClearance()
        composeRule.onNodeWithContentDescription("Minutes").performTextInput("5")
        composeRule.onNodeWithContentDescription("Minutes").assertTextContains("5")
        composeRule.onNodeWithText("Minimum 15 min (saved as 15 min)").assertIsDisplayed()
        composeRule.onNodeWithText("Ends 14:15").assertIsDisplayed()

        composeRule.onNodeWithText("Save").performClick()
        assertNotNull(saved)
        assertEquals(15, saved?.durationMinutes)
    }

    @Test
    fun editingExistingBlockWithUnusualLengthOpensCustomWithExactValues() {
        val existing = PlanBlockDto(
            id = "blk-9",
            title = "Writing sprint",
            startIso = "2027-01-01T23:00:00+07:00",
            endIso = "2027-01-02T00:45:00+07:00",
            date = "2027-01-01",
            seriesStartIso = "2027-01-01T23:00:00+07:00",
        )
        var saved: BlockDraft? = null
        composeRule.setContent {
            EverythingTheme {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = existing,
                        initialDraft = BlockDraft(
                            title = existing.title,
                            date = today,
                            startTime = LocalTime.of(23, 0),
                            durationMinutes = 105,
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = today,
                    onSave = { _, draft -> saved = draft },
                    onRemove = {},
                )
            }
        }

        composeRule.onNodeWithText("1h 45m").assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Hours").assertTextContains("1")
        composeRule.onNodeWithContentDescription("Minutes").assertTextContains("45")
        composeRule.onNodeWithText("Ends 00:45 \u00B7 Sat 2 Jan").assertIsDisplayed()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(105, saved?.durationMinutes)
    }

    @Test
    fun eventModeClampsAbove24HoursOnSave() {
        val cal = DeviceCalendarInfo(
            id = 1L,
            displayName = "Work",
            accountName = "acct",
            color = 0xFFE0762B.toInt(),
            visible = true,
            accessLevel = CalendarContract.Calendars.CAL_ACCESS_OWNER,
        )
        var created: NewCalendarEventDraft? = null
        composeRule.setContent {
            EverythingTheme {
                BlockSheetContent(
                    sheet = BlockSheetState(
                        existing = null,
                        mode = BlockSheetMode.EVENT,
                        initialDraft = BlockDraft(
                            title = "Offsite",
                            date = today,
                            startTime = LocalTime.of(14, 0),
                            durationMinutes = 60,
                        ),
                    ),
                    openTasks = emptyList(),
                    paraChoices = emptyList(),
                    today = today,
                    onSave = { _, _ -> },
                    onRemove = {},
                    writableCalendars = listOf(cal),
                    rememberedCalendarId = 1L,
                    onCreateEvent = { created = it },
                )
            }
        }

        composeRule.onNodeWithText("Custom").performClick()
        composeRule.onNodeWithContentDescription("Hours").performTextClearance()
        composeRule.onNodeWithContentDescription("Hours").performTextInput("25")
        composeRule.onNodeWithContentDescription("Hours").assertTextContains("25")
        composeRule.onNodeWithText("Maximum 24 h (saved as 24 h)").assertIsDisplayed()
        composeRule.onNodeWithText("Ends 14:00 \u00B7 Sat 2 Jan").assertIsDisplayed()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(1440, created?.durationMinutes)
    }
}
