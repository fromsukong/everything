package com.fromsukong.everything

import android.app.Application
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.SummaryCardKey
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.AccountActivitySnapshot
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitKind
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.ui.AccountStatsUiState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.MainViewModel
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import java.time.Instant
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class SummaryCardUiTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val today = LocalDate.of(2027, 1, 2)
    private val now: Instant = ZonedDateTime.of(2027, 1, 2, 10, 30, 0, 0, BangkokZone).toInstant()

    private fun msBkk(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun demoState(): MainUiState {
        val paraItems = listOf(
            ParaItemDto(id = "proj-alpha", title = "Studio Site", type = "project", status = "active"),
        )
        val calendars = listOf(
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
        val events = listOf(
            DeviceCalendarEvent(
                id = 10,
                calendarId = 1L,
                calendarName = "Main",
                color = 0xFF2554C7.toInt(),
                title = "Morning walk",
                startEpochMs = msBkk(2027, 1, 2, 9, 0),
                endEpochMs = msBkk(2027, 1, 2, 10, 0),
            ),
        )
        val blocks = listOf(
            PlanBlockDto(
                id = "blk-project",
                title = "Write notes",
                paraItemId = "proj-alpha",
                date = "2027-01-02",
                startIso = "2027-01-02T14:00:00+07:00",
                endIso = "2027-01-02T16:00:00+07:00",
            ),
            PlanBlockDto(
                id = "blk-life",
                title = "Long walk",
                paraItemId = null,
                date = "2026-12-29",
                startIso = "2026-12-29T10:00:00+07:00",
                endIso = "2026-12-29T11:30:00+07:00",
            ),
        )
        val openTasks = listOf(
            TaskDto(id = "t1", title = "Renew transit card", status = "todo", dueDate = "2027-01-01"),
            TaskDto(id = "t2", title = "Book dentist", status = "todo", plannedDate = "2027-01-02"),
        )
        val doneTasks = listOf(
            TaskDto(id = "d1", title = "File receipt", status = "done", completedAt = "2027-01-01T04:00:00Z"),
        )
        val health = HealthSummaryDto(
            targetSleepMinutes = 480,
            latestSleep = SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 458),
            sleepNights = (0..6).map { offset ->
                SleepNightDto(
                    sleepDate = LocalDate.of(2027, 1, 2).minusDays(offset.toLong()).toString(),
                    durationMinutes = 420 + (offset % 3) * 25,
                )
            },
            latestWeight = WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
            weightHistory = listOf(
                WeightEntryDto(id = "w1", valueNum = 71.4, localDay = "2027-01-02"),
                WeightEntryDto(id = "w0", valueNum = 72.8, localDay = "2026-12-03"),
            ),
        )
        val habits = listOf(
            HabitProgressDto(id = "h1", name = "Morning stretch", kind = HabitKind.NFC, today = HabitDayState.DONE),
            HabitProgressDto(id = "h2", name = "Evening read", kind = HabitKind.NFC, today = HabitDayState.PENDING),
            HabitProgressDto(id = "h3", name = "Daily walk", kind = HabitKind.STEPS, today = HabitDayState.DONE),
        )
        return MainUiState(
            config = ServerConfig(
                baseUrl = "https://example.invalid",
                bearerToken = "demo-token",
                deviceId = "demo-android",
            ),
            today = TodayResponse(
                todayDateBkk = "2027-01-02",
                topTasks = openTasks,
                openTaskCount = openTasks.size,
                paraItems = paraItems,
                health = health,
            ),
            allTasks = openTasks,
            blocks = blocks,
            paraItems = paraItems,
            calendarPermissionGranted = true,
            deviceCalendars = calendars,
            calendarEvents = events,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissionsGranted = true,
            healthPermissionState = HealthPermissionState(sleepGranted = true, weightGranted = true),
            habits = habits,
            accountStats = AccountStatsUiState(
                doneTasks = doneTasks,
                doneTasksLoaded = true,
                tasksLoaded = true,
                habitsLoaded = true,
                activitySnapshot = AccountActivitySnapshot(
                    todayDate = "2027-01-02",
                    weekStartDate = "2026-12-28",
                    stepsToday = 6420L,
                    stepsSevenDayAvg = 8150L,
                    stepsDaysWithData = 7,
                    workoutsThisWeek = 3,
                    fetchedAtMs = now.toEpochMilli(),
                ),
                activityAvailability = HealthAvailability.AVAILABLE,
                activityStepsAllowed = true,
                activityWorkoutsAllowed = true,
                activityLoaded = true,
            ),
            nowInstant = now,
        )
    }

    private fun setSummaryApp(
        route: NavRoute,
        onToggle: (SummaryCardKey, Boolean) -> Unit = { _, _ -> },
    ) {
        var uiState by mutableStateOf(demoState().copy(navStack = NavStack.Home.push(route)))
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                EverythingApp(
                    state = uiState,
                    actions = EverythingAppActions(
                        onSummaryToggle = { key, expanded ->
                            uiState = uiState.copy(
                                expandedSummaryCards = if (expanded) {
                                    uiState.expandedSummaryCards + key
                                } else {
                                    uiState.expandedSummaryCards - key
                                },
                            )
                            onToggle(key, expanded)
                        },
                    ),
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun headerState(tag: String): String =
        composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode()
            .config
            .getOrNull(SemanticsProperties.StateDescription)
            .orEmpty()

    @Test
    fun timeSummaryCardExpandsAndCollapsesWithKeyFigureAndSpaceDetails() {
        val toggles = mutableListOf<Pair<SummaryCardKey, Boolean>>()
        setSummaryApp(NavRoute.Time) { key, expanded -> toggles += key to expanded }

        composeRule.onNodeWithText("4h 30m").assertIsDisplayed()
        assertEquals("Collapsed", headerState("summary_card_time"))
        composeRule.onNodeWithText("4h 30m · 3h today").assertDoesNotExist()
        composeRule.onAllNodesWithText("Studio Site", substring = true).assertCountEquals(1)
        composeRule.onNodeWithText("2h 30m · 1h today").assertDoesNotExist()
        composeRule.onNodeWithText("2h · 2h today").assertDoesNotExist()

        composeRule.onNodeWithTag("summary_card_time").performClick()
        composeRule.waitForIdle()
        assertEquals("Expanded", headerState("summary_card_time"))
        composeRule.onNodeWithText("4h 30m · 3h today").assertIsDisplayed()
        composeRule.onAllNodesWithText("Studio Site", substring = true).assertCountEquals(2)
        composeRule.onNodeWithText("2h 30m · 1h today").assertIsDisplayed()
        composeRule.onNodeWithText("2h · 2h today").assertIsDisplayed()

        composeRule.onNodeWithTag("summary_card_time").performClick()
        composeRule.waitForIdle()
        assertEquals("Collapsed", headerState("summary_card_time"))
        composeRule.onNodeWithText("4h 30m · 3h today").assertDoesNotExist()
        assertEquals(
            listOf(SummaryCardKey.TIME to true, SummaryCardKey.TIME to false),
            toggles,
        )
    }

    @Test
    fun tasksSummaryCardExpandsAndCollapsesWithDoneOpenOverdue() {
        val toggles = mutableListOf<Pair<SummaryCardKey, Boolean>>()
        setSummaryApp(NavRoute.Tasks) { key, expanded -> toggles += key to expanded }

        composeRule.onNodeWithText("2 open").assertIsDisplayed()
        assertEquals("Collapsed", headerState("summary_card_tasks"))
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        composeRule.onNodeWithText("Open").assertDoesNotExist()
        composeRule.onNodeWithText("Overdue").assertDoesNotExist()

        composeRule.onNodeWithTag("summary_card_tasks").performClick()
        composeRule.waitForIdle()
        assertEquals("Expanded", headerState("summary_card_tasks"))
        composeRule.onNodeWithText("Done").assertIsDisplayed()
        composeRule.onNodeWithText("Open").assertIsDisplayed()
        composeRule.onNodeWithText("Overdue").assertIsDisplayed()

        composeRule.onNodeWithTag("summary_card_tasks").performClick()
        composeRule.waitForIdle()
        assertEquals("Collapsed", headerState("summary_card_tasks"))
        composeRule.onNodeWithText("Done").assertDoesNotExist()
        assertEquals(
            listOf(SummaryCardKey.TASKS to true, SummaryCardKey.TASKS to false),
            toggles,
        )
    }

    @Test
    fun habitsSummaryCardExpandsAndCollapsesWithDoneTodayFigure() {
        val toggles = mutableListOf<Pair<SummaryCardKey, Boolean>>()
        setSummaryApp(NavRoute.Habits) { key, expanded -> toggles += key to expanded }

        composeRule.onNodeWithText("DONE TODAY").assertIsDisplayed()
        composeRule.onAllNodesWithText("2 of 3").assertCountEquals(1)
        assertEquals("Collapsed", headerState("summary_card_habits"))

        composeRule.onNodeWithTag("summary_card_habits").performClick()
        composeRule.waitForIdle()
        assertEquals("Expanded", headerState("summary_card_habits"))
        composeRule.onAllNodesWithText("2 of 3").assertCountEquals(2)

        composeRule.onNodeWithTag("summary_card_habits").performClick()
        composeRule.waitForIdle()
        assertEquals("Collapsed", headerState("summary_card_habits"))
        composeRule.onAllNodesWithText("2 of 3").assertCountEquals(1)
        assertEquals(
            listOf(SummaryCardKey.HABITS to true, SummaryCardKey.HABITS to false),
            toggles,
        )
    }

    @Test
    fun bodySummaryCardExpandsAndCollapsesSleepWeightStepsAndWorkouts() {
        val toggles = mutableListOf<Pair<SummaryCardKey, Boolean>>()
        setSummaryApp(NavRoute.Body) { key, expanded -> toggles += key to expanded }

        composeRule.onAllNodesWithText("7h 38m").assertCountEquals(1)
        composeRule.onAllNodesWithText("71.4 kg").assertCountEquals(1)
        assertEquals("Collapsed", headerState("summary_card_body"))
        composeRule.onNodeWithText("-1.4 kg (30d)").assertDoesNotExist()
        composeRule.onNodeWithText("6,420").assertDoesNotExist()
        composeRule.onNodeWithText("Avg 8,150").assertDoesNotExist()

        composeRule.onNodeWithTag("summary_card_body").performClick()
        composeRule.waitForIdle()
        assertEquals("Expanded", headerState("summary_card_body"))
        composeRule.onAllNodesWithText("7h 38m").assertCountEquals(2)
        composeRule.onAllNodesWithText("71.4 kg").assertCountEquals(2)
        composeRule.onNodeWithText("-1.4 kg (30d)").assertIsDisplayed()
        composeRule.onNodeWithText("6,420").assertIsDisplayed()
        composeRule.onNodeWithText("Avg 8,150").assertIsDisplayed()

        composeRule.onNodeWithTag("summary_card_body").performClick()
        composeRule.waitForIdle()
        assertEquals("Collapsed", headerState("summary_card_body"))
        composeRule.onAllNodesWithText("7h 38m").assertCountEquals(1)
        composeRule.onAllNodesWithText("71.4 kg").assertCountEquals(1)
        composeRule.onNodeWithText("-1.4 kg (30d)").assertDoesNotExist()
        composeRule.onNodeWithText("Avg 8,150").assertDoesNotExist()
        assertEquals(
            listOf(SummaryCardKey.BODY to true, SummaryCardKey.BODY to false),
            toggles,
        )
    }

    @Test
    fun summaryCardExpansionPersistsAcrossStoreAndViewModelRestarts() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("everything_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        ServerConfigStore(app).clearCredentials()

        val store = UiPreferencesStore(app)
        store.setSummaryExpanded(SummaryCardKey.TIME, true)
        store.setSummaryExpanded(SummaryCardKey.HABITS, true)
        assertEquals(
            setOf(SummaryCardKey.TIME, SummaryCardKey.HABITS),
            store.load().expandedSummaryCards,
        )

        val first = MainViewModel(app)
        assertEquals(
            setOf(SummaryCardKey.TIME, SummaryCardKey.HABITS),
            first.uiState.value.expandedSummaryCards,
        )
        first.setSummaryExpanded(SummaryCardKey.TASKS, true)
        assertEquals(
            setOf(SummaryCardKey.TIME, SummaryCardKey.HABITS, SummaryCardKey.TASKS),
            first.uiState.value.expandedSummaryCards,
        )
        assertEquals(
            setOf(SummaryCardKey.TIME, SummaryCardKey.HABITS, SummaryCardKey.TASKS),
            store.load().expandedSummaryCards,
        )

        val second = MainViewModel(app)
        assertEquals(
            setOf(SummaryCardKey.TIME, SummaryCardKey.HABITS, SummaryCardKey.TASKS),
            second.uiState.value.expandedSummaryCards,
        )
        second.setSummaryExpanded(SummaryCardKey.TIME, false)
        assertEquals(
            setOf(SummaryCardKey.HABITS, SummaryCardKey.TASKS),
            second.uiState.value.expandedSummaryCards,
        )
        assertEquals(
            setOf(SummaryCardKey.HABITS, SummaryCardKey.TASKS),
            store.load().expandedSummaryCards,
        )
    }
}
