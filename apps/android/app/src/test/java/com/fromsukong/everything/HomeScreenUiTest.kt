package com.fromsukong.everything

import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.domain.contrastRatio
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.ui.DarkEverythingColors
import com.fromsukong.everything.ui.EverythingColors
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.LightEverythingColors
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.components.HOME_QUICK_TILE_TAG_PREFIX
import com.fromsukong.everything.ui.components.HomeQuickActions
import com.fromsukong.everything.ui.components.paletteForHomeAction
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

    private fun msBkk(hour: Int, min: Int = 0): Long =
        ZonedDateTime.of(2027, 1, 1, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private val demoConfig = ServerConfig(
        baseUrl = "https://example.invalid",
        bearerToken = "demo",
        deviceId = "demo",
    )

    private fun inProgressEventState(): MainUiState = MainUiState(
        config = demoConfig,
        selectedSpace = SpaceSelection.All,
        calendarPermissionGranted = true,
        calendarEvents = listOf(
            DeviceCalendarEvent(
                id = 42L,
                calendarId = 1L,
                calendarName = "Work",
                color = 0xFFE0762B.toInt(),
                title = "Design review",
                startEpochMs = msBkk(11, 0),
                endEpochMs = msBkk(12, 0),
            ),
        ),
        nowInstant = now,
    )

    @Test
    fun headlineIsGoneAndInProgressEventStillShowsInTime() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(state = inProgressEventState(), actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()

        // Date header stays, but the old top headline is gone.
        composeRule.onNodeWithText("Fri 1 Jan").assertIsDisplayed()
        composeRule.onNodeWithText("In Design review until 12:00").assertDoesNotExist()
        composeRule.onNodeWithText("Free until", substring = true).assertDoesNotExist()
        composeRule.onNodeWithText("Free for the rest of today").assertDoesNotExist()

        // The in-progress event is still listed in TIME below.
        composeRule.onNodeWithText("TIME").assertIsDisplayed()
        composeRule.onNodeWithText("Design review").assertIsDisplayed()
    }

    @Test
    fun quickActionGridIsTwoByTwoWithFourDistinctColours() {
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = MainUiState(config = demoConfig, nowInstant = now),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()

        val tiles = listOf("habits", "goals", "projects", "contacts").map { id ->
            composeRule.onNodeWithTag("$HOME_QUICK_TILE_TAG_PREFIX$id").assertIsDisplayed()
                .fetchSemanticsNode().boundsInRoot
        }
        assertEquals(4, tiles.size)

        // Habits and Goals on the first row; Projects and Contacts on the second.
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
