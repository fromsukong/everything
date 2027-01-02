package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.contrastRatio
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.ui.DarkEverythingColors
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingColors
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.LightEverythingColors
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HOME_QUICK_TILE_TAG_PREFIX
import com.fromsukong.everything.ui.components.HomeQuickActions
import com.fromsukong.everything.ui.components.paletteForHomeAction
import com.fromsukong.everything.data.BangkokZone
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class HomeScreenUiTest {
    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    @Test
    fun homeShowsPillarsTasksAndHabitsWithoutTimeBodyWealthOrGithubIssues() {
        val proj = ParaItemDto(id = "proj-1", title = "Studio Site", type = "project", status = "active")
        val state = MainUiState(
            config = demoConfig,
            paraItems = listOf(proj),
            allTasks = listOf(
                TaskDto(id = "t1", title = "Renew pass", status = "todo"),
                TaskDto(
                    id = "gh1",
                    title = "Fix build script",
                    status = "todo",
                    paraItemId = proj.id,
                    externalSource = "github",
                    externalId = "owner/repo#42",
                ),
            ),
            habits = listOf(
                HabitProgressDto(id = "h1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE, weekDone = 3, perWeek = 5),
            ),
            nowInstant = now,
        )
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithText("Fri 1 Jan").assertIsDisplayed()
        composeRule.onNodeWithText("TASKS").assertIsDisplayed()
        composeRule.onNodeWithText("Renew pass").assertIsDisplayed()
        composeRule.onNodeWithText("HABITS").assertIsDisplayed()
        composeRule.onNodeWithText("Morning stretch").assertIsDisplayed()

        composeRule.onNodeWithText("TIME").assertDoesNotExist()
        composeRule.onNodeWithText("BODY").assertDoesNotExist()
        composeRule.onNodeWithText("WEALTH").assertDoesNotExist()
        composeRule.onNodeWithText("GITHUB ISSUES").assertDoesNotExist()
        composeRule.onNodeWithText("Fix build script").assertDoesNotExist()
        // Space switcher chip must not exist.
        composeRule.onNodeWithText("Life").assertDoesNotExist()
        composeRule.onNodeWithText("All").assertDoesNotExist()
    }

    @Test
    fun pillarGridIsTwoByTwoInOrderWithFourDistinctColours() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(config = demoConfig, nowInstant = now),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()

        val tiles = listOf("health", "purpose", "peace_of_mind", "relationship").map { id ->
            composeRule.onNodeWithTag("$HOME_QUICK_TILE_TAG_PREFIX$id").assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
        }
        assertEquals(4, tiles.size)

        // Health & Purpose on top row; Peace of mind & Relationship on bottom row.
        assertEquals(tiles[0].top, tiles[1].top, 0.5f)
        assertEquals(tiles[2].top, tiles[3].top, 0.5f)
        assertEquals(tiles[0].left, tiles[2].left, 0.5f)
        assertEquals(tiles[1].left, tiles[3].left, 0.5f)
        assertTrue(tiles[0].left < tiles[1].left)
        assertTrue(tiles[0].top < tiles[2].top)

        val density = composeRule.activity.resources.displayMetrics.density
        tiles.forEach { bounds ->
            assertTrue("Expected a ~96dp tall tile, got ${bounds.height / density}dp", bounds.height >= 96f * density - 0.5f)
        }

        assertFourDistinctContrastingPalettes(LightEverythingColors)
        assertFourDistinctContrastingPalettes(DarkEverythingColors)
    }

    private fun assertFourDistinctContrastingPalettes(colors: EverythingColors) {
        val palettes = HomeQuickActions.map { paletteForHomeAction(it.icon, colors) }
        assertEquals(4, palettes.map { it.icon.toArgb() }.distinct().size)
        assertEquals(4, palettes.map { it.soft.toArgb() }.distinct().size)
        palettes.forEach { palette ->
            val icon = palette.icon.toArgb()
            val soft = palette.soft.toArgb()
            assertTrue("Icon colour must contrast >= 3:1 with its soft background", contrastRatio(icon, soft) >= 3.0)
            assertTrue("Label ink must contrast >= 4.5:1 with its soft background", contrastRatio(colors.ink.toArgb(), soft) >= 4.5)
        }
    }
}
