package com.fromsukong.everything

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitParams
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.GoalSheetState
import com.fromsukong.everything.ui.HabitSheetState
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.fromsukong.everything.ui.components.GoalSheetContent
import com.fromsukong.everything.ui.components.HabitSheetContent
import com.github.takahirom.roborazzi.captureRoboImage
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
class PickersScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 2)

    private fun capture(name: String, dark: Boolean, content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                val colors = EverythingThemeTokens.colors
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.sheet)
                        .padding(top = 12.dp),
                ) {
                    content()
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun blockWheelLight() = capture("picker_block_wheel_light", dark = false) {
        BlockSheetContent(
            sheet = BlockSheetState(
                existing = null,
                initialDraft = BlockDraft(
                    title = "Writing sprint",
                    date = today,
                    startTime = LocalTime.of(9, 30),
                    durationMinutes = 77,
                ),
            ),
            openTasks = emptyList(),
            paraChoices = emptyList(),
            today = today,
            onSave = { _, _ -> },
            onRemove = {},
        )
    }

    @Test
    fun blockWheelDark() = capture("picker_block_wheel_dark", dark = true) {
        BlockSheetContent(
            sheet = BlockSheetState(
                existing = null,
                initialDraft = BlockDraft(
                    title = "Writing sprint",
                    date = today,
                    startTime = LocalTime.of(9, 30),
                    durationMinutes = 77,
                ),
            ),
            openTasks = emptyList(),
            paraChoices = emptyList(),
            today = today,
            onSave = { _, _ -> },
            onRemove = {},
        )
    }

    @Test
    fun habitSleepWheelLight() = capture("picker_habit_sleep_wheel_light", dark = false) {
        HabitSheetContent(
            sheet = HabitSheetState(
                id = "h-1",
                existing = HabitProgressDto(
                    id = "h-1",
                    name = "Restful sleep",
                    kind = HabitKind.SLEEP,
                    params = HabitParams.Sleep(minHours = 7.5, bedBefore = "23:30").toJsonObject(),
                    perWeek = 7,
                ),
            ),
            onSave = {},
            onDelete = {},
        )
    }

    @Test
    fun goalDateFieldsLight() = capture("picker_goal_date_field_light", dark = false) {
        GoalSheetContent(
            sheet = GoalSheetState(
                id = "g-1",
                existing = GoalDto(
                    id = "g-1",
                    title = "Emergency savings",
                    startDate = "2027-01-02",
                    targetDate = "2027-03-31",
                    measure = GoalMeasure.Save(5_000_000L).toJsonObject(),
                ),
            ),
            habits = emptyList(),
            today = today,
            onSave = {},
            onDelete = {},
        )
    }

    @Test
    fun goalDatePickerDialogLight() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(EverythingThemeTokens.colors.sheet)
                        .padding(top = 12.dp),
                ) {
                    GoalSheetContent(
                        sheet = GoalSheetState(
                            id = "g-1",
                            existing = GoalDto(
                                id = "g-1",
                                title = "Emergency savings",
                                startDate = "2027-01-02",
                                targetDate = "2027-03-31",
                                measure = GoalMeasure.Save(5_000_000L).toJsonObject(),
                            ),
                        ),
                        habits = emptyList(),
                        today = today,
                        onSave = {},
                        onDelete = {},
                    )
                }
            }
        }
        composeRule.onNodeWithContentDescription("Target date (optional): 31 Mar 2027").performClick()
        composeRule.waitForIdle()
        composeRule.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/picker_date_dialog_light.png")
    }
}
