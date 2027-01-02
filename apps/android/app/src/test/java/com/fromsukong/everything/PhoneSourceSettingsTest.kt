package com.fromsukong.everything

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.tracking.PhoneSource
import com.fromsukong.everything.tracking.SourceAccess
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.screens.TrackingSettingsSection
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class PhoneSourceSettingsTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val requested = mutableListOf<PhoneSource>()

    private val nothingAllowed = TrackingStatus(enabled = true, waitingCount = 0)

    private fun show(status: TrackingStatus, dark: Boolean = false) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                Column(Modifier.fillMaxWidth().background(EverythingThemeTokens.colors.bg)) {
                    TrackingSettingsSection(
                        status = status,
                        onToggleEnabled = {},
                        onRequestLocation = {},
                        onRequestBatteryUnrestricted = {},
                        onOpenUsageAccess = {},
                        onOpenNotificationAccess = {},
                        onRequestPostNotifications = {},
                        onRequestSource = requested::add,
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private val labels = listOf(
        "Steps, heart rate and workouts",
        "Calls",
        "Text messages",
        "Photos and videos (details only, never the files)",
    )

    @Test
    fun eachRowAsksForItsOwnSource() {
        show(nothingAllowed)

        labels.forEach { composeRule.onNodeWithText(it).assertHasClickAction().performClick() }

        assertEquals(
            listOf(PhoneSource.HEALTH, PhoneSource.CALLS, PhoneSource.SMS, PhoneSource.MEDIA),
            requested,
        )
    }

    @Test
    fun anUnavailableHealthConnectCannotBeTapped() {
        show(nothingAllowed.copy(healthAccess = SourceAccess.UNAVAILABLE))

        composeRule.onNodeWithText(labels[0]).assertIsNotEnabled()
        composeRule.onNodeWithText("Not available").assertExists()
    }

    private val mixed = nothingAllowed.copy(
        locationForegroundGranted = true,
        locationBackgroundGranted = true,
        usageAccessGranted = true,
        healthAccess = SourceAccess.ALLOWED,
        smsGranted = true,
        waitingCount = 3,
    )

    @Test
    fun trackingRowsLight() {
        show(mixed)

        // Location, app usage, health and text messages are allowed here; the rest are not.
        assertEquals(4, composeRule.onAllNodesWithText("Allowed").fetchSemanticsNodes().size)
        assertEquals(4, composeRule.onAllNodesWithText("Tap to allow").fetchSemanticsNodes().size)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/settings_tracking_light.png")
    }

    @Test
    fun trackingRowsDark() {
        show(mixed, dark = true)
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/settings_tracking_dark.png")
    }
}
