package com.fromsukong.everything

import android.app.Application
import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.domain.decodeStoredSpace
import com.fromsukong.everything.domain.partitionTasksForSpace
import com.fromsukong.everything.domain.resolveStoredSpace
import com.fromsukong.everything.domain.taskSpaceLabel
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.money.BankAppEntry
import com.fromsukong.everything.money.MoneySummaryDto
import com.fromsukong.everything.ui.AppDestination
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MainViewModel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class SpaceRulesTest {
    @get:Rule
    val composeRule = createComposeRule()

    private lateinit var app: Application

    private val paraItems = listOf(
        ParaItemDto(id = "proj-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-old", title = "Old Project", type = "project", status = "archived", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "area-health", title = "Health", type = "area", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private fun task(
        id: String,
        paraItemId: String? = null,
        externalSource: String? = null,
    ) = TaskDto(
        id = id,
        title = id,
        status = "todo",
        priority = 3,
        paraItemId = paraItemId,
        externalSource = externalSource,
        externalId = if (externalSource == "github") "example/repo#1" else null,
        updatedAt = "2027-01-01T00:00:00Z",
    )

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        app.getSharedPreferences("everything_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
    }

    @Test
    fun upgradesStoredSpaceAccordingToRules() {
        // Legacy "no space" (null/blank) becomes Personal
        assertEquals(SpaceSelection.Personal, decodeStoredSpace(null))
        assertEquals(SpaceSelection.Personal, decodeStoredSpace(""))
        assertEquals(SpaceSelection.Personal, decodeStoredSpace("   "))
        assertEquals(SpaceSelection.Personal, decodeStoredSpace(SpaceSelection.STORAGE_PERSONAL))
        assertEquals(SpaceSelection.All, decodeStoredSpace(SpaceSelection.STORAGE_ALL))
        assertEquals(SpaceSelection.Project("proj-a"), decodeStoredSpace("proj-a"))

        // Before PARA loads, keep stored project id so cold start doesn't clobber it
        assertEquals(SpaceSelection.Project("proj-a"), resolveStoredSpace(SpaceSelection.Project("proj-a"), emptyList()))

        // Once PARA loads: active project stays, area id becomes Personal, archived/missing becomes Personal
        assertEquals(SpaceSelection.Project("proj-a"), resolveStoredSpace(SpaceSelection.Project("proj-a"), paraItems))
        assertEquals(SpaceSelection.Personal, resolveStoredSpace(SpaceSelection.Project("area-health"), paraItems))
        assertEquals(SpaceSelection.Personal, resolveStoredSpace(SpaceSelection.Project("proj-old"), paraItems))
        assertEquals(SpaceSelection.Personal, resolveStoredSpace(SpaceSelection.Project("missing"), paraItems))
        assertEquals(SpaceSelection.All, resolveStoredSpace(SpaceSelection.All, paraItems))

        // SharedPreferences persistence: absent value upgrades to Personal and persists
        val store = UiPreferencesStore(app)
        val upgraded = store.load()
        assertEquals(SpaceSelection.Personal, upgraded.selectedSpace)
        val rawPrefs = app.getSharedPreferences("everything_ui_prefs", Context.MODE_PRIVATE)
        assertEquals(SpaceSelection.STORAGE_PERSONAL, rawPrefs.getString("selected_space_id", null))

        // Calendar space assignments round-trip
        store.setCalendarSpaceIds(mapOf(10L to "proj-a", 11L to "  "))
        assertEquals(mapOf(10L to "proj-a"), store.load().calendarSpaceIds)
    }

    @Test
    fun partitionsTasksAndGithubIssuesAcrossPersonalProjectAndAll() {
        val tasks = listOf(
            task("no-para"),
            task("area-task", paraItemId = "area-health"),
            task("unknown-para", paraItemId = "not-synced"),
            task("proj-a-own", paraItemId = "proj-a"),
            task("proj-b-own", paraItemId = "proj-b"),
            task("proj-old-own", paraItemId = "proj-old"),
            task("proj-a-gh", paraItemId = "proj-a", externalSource = "github"),
            task("proj-b-gh", paraItemId = "proj-b", externalSource = "github"),
            task("orphan-gh", paraItemId = null, externalSource = "github"),
            task("area-gh", paraItemId = "area-health", externalSource = "github"),
        )

        val personal = partitionTasksForSpace(tasks, SpaceSelection.Personal, paraItems)
        assertEquals(listOf("no-para", "area-task", "unknown-para"), personal.ownTasks.map { it.id })
        assertEquals(emptyList<String>(), personal.githubIssues.map { it.id })

        val projA = partitionTasksForSpace(tasks, SpaceSelection.Project("proj-a"), paraItems)
        assertEquals(listOf("proj-a-own"), projA.ownTasks.map { it.id })
        assertEquals(listOf("proj-a-gh"), projA.githubIssues.map { it.id })

        val all = partitionTasksForSpace(tasks, SpaceSelection.All, paraItems)
        assertEquals(
            listOf("no-para", "area-task", "unknown-para", "proj-a-own", "proj-b-own", "proj-old-own"),
            all.ownTasks.map { it.id },
        )
        assertEquals(emptyList<String>(), all.githubIssues.map { it.id })

        // Row labels: shown outside project's own space, omitted inside it
        assertEquals("Project A", taskSpaceLabel(tasks[3], paraItems, SpaceSelection.All))
        assertEquals("Health", taskSpaceLabel(tasks[1], paraItems, SpaceSelection.Personal))
        assertNull(taskSpaceLabel(tasks[3], paraItems, SpaceSelection.Project("proj-a")))
        assertNull(taskSpaceLabel(tasks[0], paraItems, SpaceSelection.Personal))
    }

    @Test
    fun quickCaptureDefaultsToProjectInProjectSpaceAndNoneInPersonalOrAll() {
        val vm = MainViewModel(app)

        vm.selectSpace(SpaceSelection.Project("proj-a"))
        vm.openCapture()
        assertEquals("proj-a", vm.uiState.value.quickCaptureSpaceId)

        vm.selectSpace(SpaceSelection.Personal)
        vm.openCapture()
        assertNull(vm.uiState.value.quickCaptureSpaceId)

        vm.selectSpace(SpaceSelection.All)
        vm.openCapture()
        assertNull(vm.uiState.value.quickCaptureSpaceId)
    }

    @Test
    fun moneyAndBodyIgnoreAndHideSpaceSwitcher() {
        val baseState = MainUiState(
            config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
            paraItems = paraItems,
            selectedSpace = SpaceSelection.Project("proj-a"),
            today = TodayResponse(
                todayDateBkk = "2027-01-01",
                health = HealthSummaryDto(
                    targetSleepMinutes = 480,
                    latestSleep = SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465),
                    sleepNights = listOf(SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465)),
                    latestWeight = WeightEntryDto(id = "w-1", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z"),
                    weightHistory = listOf(WeightEntryDto(id = "w-1", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z")),
                ),
            ),
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            moneyAccessGranted = true,
            moneyApps = listOf(BankAppEntry("com.example.bank", "Example Bank", suggested = true, enabled = true)),
            moneySummary = MoneySummaryDto(notificationCount = 5, statementCount = 1),
        )

        // Money screen shows full summary and hides space switcher chip
        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = baseState.copy(activeDestination = AppDestination.MONEY),
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Money").assertIsDisplayed()
        composeRule.onNodeWithText("Watching 1 app").assertIsDisplayed()
        composeRule.onNodeWithText("5").assertIsDisplayed()
        composeRule.onNodeWithText("Project A").assertDoesNotExist()
        composeRule.onNodeWithText("Personal").assertDoesNotExist()
    }

    @Test
    fun bodyIgnoresAndHidesSpaceSwitcher() {
        val state = MainUiState(
            config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
            activeDestination = AppDestination.BODY,
            paraItems = paraItems,
            selectedSpace = SpaceSelection.Project("proj-a"),
            today = TodayResponse(
                todayDateBkk = "2027-01-01",
                health = HealthSummaryDto(
                    targetSleepMinutes = 480,
                    latestSleep = SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465),
                    sleepNights = listOf(SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465)),
                    latestWeight = WeightEntryDto(id = "w-1", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z"),
                    weightHistory = listOf(WeightEntryDto(id = "w-1", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z")),
                ),
            ),
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
        )

        composeRule.setContent {
            EverythingTheme {
                EverythingApp(
                    state = state,
                    actions = EverythingAppActions(),
                )
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Body").assertIsDisplayed()
        composeRule.onNodeWithText("7h 45m").assertIsDisplayed()
        composeRule.onNodeWithText("70.4 kg").assertIsDisplayed()
        composeRule.onNodeWithText("Project A").assertDoesNotExist()
        composeRule.onNodeWithText("Personal").assertDoesNotExist()
    }
}
