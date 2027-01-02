package com.fromsukong.everything

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.components.QuickCaptureSheetContent
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class GrocerySheetUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val savedLists = mutableListOf<List<String>>()

    private fun showSheet(shared: Boolean) {
        composeRule.setContent {
            var kind by remember { mutableStateOf(CaptureKind.TASK) }
            EverythingTheme {
                QuickCaptureSheetContent(
                    initialText = if (shared) "- นม\n- eggs" else "",
                    kind = kind,
                    selectedParaItemId = null,
                    paraChoices = emptyList(),
                    today = LocalDate.of(2027, 1, 1),
                    onKindChange = { kind = it },
                    onParaItemChange = {},
                    onSubmitTask = { false },
                    onSubmitWeight = { false },
                    shared = shared,
                    onSubmitGrocery = { savedLists += it },
                )
            }
        }
    }

    @Test
    fun sharedTextOffersTaskOrGroceryListAndSavesTheEditedLines() {
        showSheet(shared = true)
        composeRule.onNodeWithText("Task").assertExists()
        composeRule.onNodeWithText("Weight").assertDoesNotExist()

        composeRule.onNodeWithText("Grocery list").performClick()
        composeRule.onNodeWithText("2 items · adds to Groceries").assertExists()
        composeRule.onNodeWithTag("grocery-items").assertTextEquals("นม\neggs")

        composeRule.onNodeWithTag("grocery-items").performTextReplacement("นม\neggs\nข้าว")
        composeRule.onNodeWithContentDescription("Save capture").performClick()

        assertEquals(listOf(listOf("นม", "eggs", "ข้าว")), savedLists)
    }

    @Test
    fun ordinaryCaptureHasNoGroceryChoice() {
        showSheet(shared = false)
        composeRule.onNodeWithText("Weight").assertExists()
        composeRule.onNodeWithText("Grocery list").assertDoesNotExist()
    }
}
