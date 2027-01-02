package com.fromsukong.everything

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.QuickCaptureSheetContent
import com.fromsukong.everything.ui.components.SheetOverlayFrame
import java.time.LocalDate
import java.time.LocalTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class BlockSheetFocusUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 1)

    private fun showNewBlock(
        onSave: (BlockDraft) -> Unit,
        onRemove: () -> Unit = {},
    ) {
        composeRule.setContent {
            EverythingTheme {
                SheetOverlayFrame(
                    onDismiss = {},
                    modifier = Modifier.fillMaxSize(),
                    clearFocusOnNonTextTap = true,
                ) {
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
                        onSave = { _, draft -> onSave(draft) },
                        onRemove = { onRemove() },
                    )
                }
            }
        }
    }

    private fun focusTitle() {
        val title = composeRule.onNode(hasSetTextAction())
        title.performClick()
        title.assertIsFocused()
    }

    private fun assertTitleNotFocused() {
        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun tappingLengthPresetClearsFocusAndStillChangesDuration() {
        var saved: BlockDraft? = null
        showNewBlock(onSave = { saved = it }, onRemove = {})

        focusTitle()
        composeRule.onNodeWithText("2 h").performClick()

        assertTitleNotFocused()
        composeRule.onNodeWithText("Ends 16:00").assertIsDisplayed()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals(120, saved?.durationMinutes)
    }

    @Test
    fun tappingStartTimeClearsFocusAndStillOpensDialog() {
        showNewBlock(onSave = {}, onRemove = {})

        focusTitle()
        composeRule.onNodeWithText("14:00").performClick()

        assertTitleNotFocused()
        composeRule.onNodeWithText("Start time").assertIsDisplayed()
    }

    @Test
    fun tappingRepeatChipClearsFocusAndStillSavesRepeat() {
        var saved: BlockDraft? = null
        showNewBlock(onSave = { saved = it }, onRemove = {})

        focusTitle()
        composeRule.onNodeWithText("Daily").performClick()
        assertTitleNotFocused()

        composeRule.onNodeWithText("Save").performClick()
        assertEquals("daily", saved?.repeat)
    }

    @Test
    fun tappingCustomLengthAndWheelStepClearsFocusAndStillSteps() {
        showNewBlock(onSave = {}, onRemove = {})

        focusTitle()
        composeRule.onNodeWithText("Custom").performClick()
        assertTitleNotFocused()
        composeRule.onNodeWithContentDescription("Increase length by 15 minutes").performClick()

        assertTitleNotFocused()
        composeRule.onNodeWithText("Ends 15:15").assertIsDisplayed()
    }

    @Test
    fun tappingEmptySpaceClearsFocus() {
        showNewBlock(onSave = {}, onRemove = {})

        focusTitle()
        composeRule.onNodeWithText("NEW BLOCK").performClick()

        assertTitleNotFocused()
    }

    @Test
    fun editingExistingBlockOpensWithoutNameFocus() {
        val existing = PlanBlockDto(
            id = "blk-9",
            title = "Writing sprint",
            startIso = "2027-01-01T14:00:00+07:00",
            endIso = "2027-01-01T15:00:00+07:00",
            date = "2027-01-01",
            seriesStartIso = "2027-01-01T14:00:00+07:00",
        )
        composeRule.setContent {
            EverythingTheme {
                SheetOverlayFrame(
                    onDismiss = {},
                    modifier = Modifier.fillMaxSize(),
                    clearFocusOnNonTextTap = true,
                ) {
                    BlockSheetContent(
                        sheet = BlockSheetState(
                            existing = existing,
                            initialDraft = BlockDraft(
                                title = existing.title,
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
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNode(hasSetTextAction()).assertIsNotFocused()
    }

    @Test
    fun quickCaptureChipClearsFocusAndStillChangesKind() {
        var kind: CaptureKind? = null
        composeRule.setContent {
            EverythingTheme {
                SheetOverlayFrame(
                    onDismiss = {},
                    modifier = Modifier.fillMaxSize(),
                    clearFocusOnNonTextTap = true,
                ) {
                    QuickCaptureSheetContent(
                        initialText = "",
                        kind = CaptureKind.TASK,
                        selectedParaItemId = null,
                        paraChoices = emptyList(),
                        today = today,
                        onKindChange = { kind = it },
                        onParaItemChange = {},
                        onSubmitTask = { true },
                        onSubmitWeight = { true },
                    )
                }
            }
        }

        val input = composeRule.onNode(hasSetTextAction())
        input.performClick()
        input.assertIsFocused()
        composeRule.onNodeWithText("Weight").performClick()

        assertTitleNotFocused()
        assertEquals(CaptureKind.WEIGHT, kind)
    }
}
