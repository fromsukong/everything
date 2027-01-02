package com.fromsukong.everything

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.CalendarSendState
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRemovalDetails
import com.fromsukong.everything.calendar.EventRemoveKind
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.ItemSuggestionDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.SpaceSelection
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.ui.BlockSheetMode
import com.fromsukong.everything.ui.BlockSheetState
import com.fromsukong.everything.ui.CaptureKind
import com.fromsukong.everything.ui.EventSheetState
import com.fromsukong.everything.ui.EverythingApp
import com.fromsukong.everything.ui.EverythingAppActions
import com.fromsukong.everything.ui.EverythingTheme
import com.fromsukong.everything.ui.EverythingThemeTokens
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.NavRoute
import com.fromsukong.everything.ui.NavStack
import com.fromsukong.everything.ui.SettingsPage
import com.fromsukong.everything.ui.components.BlockSheetContent
import com.github.takahirom.roborazzi.captureRoboImage
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZonedDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w412dp-h915dp-xxhdpi")
class ScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private val now = ZonedDateTime.of(2027, 1, 1, 11, 20, 0, 0, BangkokZone).toInstant()

    private val demoProjects = listOf(
        ParaItemDto(id = "proj-a", slug = "project-a", title = "Project A", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "proj-b", slug = "project-b", title = "Project B", type = "project", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
        ParaItemDto(id = "area-1", slug = "health", title = "Health", type = "area", status = "active", updatedAt = "2027-01-01T00:00:00Z"),
    )

    private val demoTasks = listOf(
        TaskDto(id = "t-1", title = "Submit expense sheet", status = "todo", priority = 2, plannedDate = "2026-12-30", dueDate = "2026-12-31", paraItemId = "proj-a", createdAt = "2026-12-28T01:00:00Z", updatedAt = "2026-12-28T01:00:00Z"),
        TaskDto(
            id = "t-2",
            title = "Weekly groceries",
            status = "todo",
            priority = 2,
            plannedDate = "2027-01-01",
            plannedTime = "18:30",
            paraItemId = "area-1",
            items = listOf(
                TaskItemDto("i-1", "Milk", 0, done = true),
                TaskItemDto("i-2", "Eggs", 1, done = true),
                TaskItemDto("i-3", "Bread", 2, done = false),
                TaskItemDto("i-4", "Apples", 3, done = false),
                TaskItemDto("i-5", "Coffee beans", 4, done = false),
            ),
            createdAt = "2027-01-01T01:00:00Z",
            updatedAt = "2027-01-01T01:00:00Z",
        ),
        TaskDto(id = "t-3", title = "Draft release notes", status = "todo", priority = 2, plannedDate = "2027-01-02", dueDate = "2027-01-05", paraItemId = "proj-a", createdAt = "2026-12-31T08:00:00Z", updatedAt = "2026-12-31T08:00:00Z"),
        TaskDto(id = "t-4", title = "Pay utility bill", status = "todo", priority = 3, plannedDate = "2027-01-10", dueDate = "2027-01-12", repeat = "monthly", paraItemId = "area-1", createdAt = "2026-12-30T08:00:00Z", updatedAt = "2026-12-30T08:00:00Z"),
        TaskDto(id = "t-5", title = "Clean desk", status = "inbox", priority = 4, createdAt = "2026-12-28T07:00:00Z", updatedAt = "2026-12-28T07:00:00Z"),
        TaskDto(id = "t-6", title = "Book dental checkup", status = "todo", priority = 2, plannedDate = "2027-01-01", paraItemId = "area-1", createdAt = "2026-12-28T08:00:00Z", updatedAt = "2026-12-28T08:00:00Z"),
        TaskDto(id = "t-7", title = "Archive old docs", status = "todo", priority = 4, paraItemId = "proj-a", externalSource = "github", externalId = "org/repo#12", createdAt = "2026-12-27T08:00:00Z", updatedAt = "2026-12-27T08:00:00Z"),
        TaskDto(id = "t-8", title = "Update README", status = "todo", priority = 3, paraItemId = "proj-a", externalSource = "github", externalId = "org/repo#15", createdAt = "2026-12-26T08:00:00Z", updatedAt = "2026-12-26T08:00:00Z"),
    )

    private val demoSuggestions = listOf(
        ItemSuggestionDto("Milk", 9),
        ItemSuggestionDto("Bananas", 7),
        ItemSuggestionDto("Yogurt", 6),
        ItemSuggestionDto("Oats", 5),
        ItemSuggestionDto("Spinach", 4),
        ItemSuggestionDto("Olive oil", 3),
        ItemSuggestionDto("Rice", 3),
    )

    private fun ms(day: Int, hour: Int, min: Int): Long =
        ZonedDateTime.of(2027, 1, day, hour, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private fun allDayMs(day: Int): Long =
        Instant.parse(String.format("2027-01-%02dT00:00:00Z", day)).toEpochMilli()

    private val demoCalendars = listOf(
        DeviceCalendarInfo(1L, "Work", "account-a", 0xFFE0762B.toInt(), true, android.provider.CalendarContract.Calendars.CAL_ACCESS_OWNER),
        DeviceCalendarInfo(2L, "Focus", "account-a", 0xFF3B6FE0.toInt(), true, android.provider.CalendarContract.Calendars.CAL_ACCESS_OWNER),
        DeviceCalendarInfo(3L, "Health", "account-b", 0xFF2F9E6A.toInt(), true, android.provider.CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR),
        DeviceCalendarInfo(4L, "Routine", "account-b", 0xFF8B5CD6.toInt(), true, android.provider.CalendarContract.Calendars.CAL_ACCESS_READ),
    )

    private val demoEvents = listOf(
        DeviceCalendarEvent(1L, 4L, "Routine", 0xFF8B5CD6.toInt(), "Morning routine", ms(1, 7, 0), ms(1, 7, 45)),
        DeviceCalendarEvent(2L, 3L, "Health", 0xFF2F9E6A.toInt(), "Exercise", ms(1, 8, 0), ms(1, 9, 0)),
        DeviceCalendarEvent(3L, 2L, "Focus", 0xFF3B6FE0.toInt(), "Deep work", ms(1, 9, 0), ms(1, 11, 0)),
        DeviceCalendarEvent(4L, 2L, "Focus", 0xFF3B6FE0.toInt(), "Reading block", ms(1, 11, 0), ms(1, 12, 0)),
        DeviceCalendarEvent(5L, 1L, "Work", 0xFFE0762B.toInt(), "Project A sync", ms(1, 14, 0), ms(1, 15, 0)),
        DeviceCalendarEvent(6L, 2L, "Focus", 0xFF3B6FE0.toInt(), "Workshop prep", ms(1, 16, 0), ms(1, 17, 30)),
        DeviceCalendarEvent(7L, 4L, "Routine", 0xFF8B5CD6.toInt(), "Wind down for 8h", ms(1, 21, 30), ms(1, 22, 0)),
        DeviceCalendarEvent(8L, 1L, "Work", 0xFFC4432B.toInt(), "Form deadline", allDayMs(5), allDayMs(6), allDay = true),
        DeviceCalendarEvent(9L, 3L, "Health", 0xFF2F9E6A.toInt(), "Weekend run", ms(9, 10, 0), ms(9, 11, 0)),
        DeviceCalendarEvent(10L, 4L, "Routine", 0xFF3B6FE0.toInt(), "Dentist", ms(14, 13, 0), ms(14, 14, 0)),
    )

    private val demoHealth = HealthSummaryDto(
        targetSleepMinutes = 480,
        latestSleep = SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465, napMinutes = 30),
        sleepNights = listOf(
            SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 465, napMinutes = 30),
            SleepNightDto(sleepDate = "2026-12-31", durationMinutes = 490),
            SleepNightDto(sleepDate = "2026-12-30", durationMinutes = 330),
            SleepNightDto(sleepDate = "2026-12-29", durationMinutes = 485),
            SleepNightDto(sleepDate = "2026-12-28", durationMinutes = 480),
            SleepNightDto(sleepDate = "2026-12-26", durationMinutes = 495),
        ),
        latestWeight = WeightEntryDto(id = "w-2", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z"),
        weightHistory = listOf(
            WeightEntryDto(id = "w-2", valueNum = 70.4, measuredAt = "2027-01-01T00:30:00Z"),
            WeightEntryDto(id = "w-1", valueNum = 70.8, measuredAt = "2026-12-25T00:30:00Z"),
        ),
    )

    private val demoBlocks = listOf(
        PlanBlockDto(
            id = "blk-1", title = "Deep writing", paraItemId = null,
            startIso = "2027-01-01T10:30:00+07:00", endIso = "2027-01-01T12:00:00+07:00",
            repeat = "weekdays", date = "2027-01-01", rev = 1,
            seriesStartIso = "2026-12-28T10:30:00+07:00",
        ),
        PlanBlockDto(
            id = "blk-2", title = "Project A build", paraItemId = "proj-a",
            startIso = "2027-01-01T13:30:00+07:00", endIso = "2027-01-01T15:30:00+07:00",
            repeat = null, date = "2027-01-01", rev = 0,
            seriesStartIso = "2027-01-01T13:30:00+07:00",
        ),
        PlanBlockDto(
            id = "blk-3", title = "Errands", paraItemId = null,
            startIso = "2027-01-03T15:00:00+07:00", endIso = "2027-01-03T16:00:00+07:00",
            repeat = null, date = "2027-01-03", rev = 0,
            seriesStartIso = "2027-01-03T15:00:00+07:00",
        ),
    )

    private val demoCalendarSpaces = mapOf(1L to "proj-a")

    private fun baseState(): MainUiState = MainUiState(
        config = ServerConfig(baseUrl = "https://example.invalid", bearerToken = "demo", deviceId = "demo"),
        today = TodayResponse(todayDateBkk = "2027-01-01", topTasks = demoTasks.take(5), inboxCount = 2, openTaskCount = 7, paraItems = demoProjects, health = demoHealth),
        allTasks = demoTasks,
        blocks = demoBlocks,
        paraItems = demoProjects,
        itemSuggestions = demoSuggestions,
        healthAvailability = HealthAvailability.AVAILABLE,
        healthPermissionsGranted = true,
        calendarPermissionGranted = true,
        deviceCalendars = demoCalendars,
        calendarEvents = demoEvents,
        calendarSpaceIds = demoCalendarSpaces,
        moneyMonthKey = "2027-01",
        moneyMonth = MoneyMonthDto(
            month = "2027-01",
            space = "personal",
            budgetSatang = 2_500_000,
            spentSatang = 680_000,
            leftSatang = 1_820_000,
            statementThrough = "2026-12-31",
        ),
        nowInstant = now,
    )

    private fun capture(name: String, dark: Boolean = false, state: MainUiState) {
        composeRule.setContent {
            EverythingTheme(darkTheme = dark) {
                EverythingApp(state = state, actions = EverythingAppActions())
            }
        }
        composeRule.waitForIdle()
        composeRule.onRoot().captureRoboImage("build/outputs/roborazzi/$name.png")
    }

    @Test
    fun todayLight() = capture("today_light", dark = false, state = baseState())

    @Test
    fun todayDark() = capture("today_dark", dark = true, state = baseState())

    @Test
    fun todayColoredProjectLight() = capture(
        "today_colored_project_light",
        dark = false,
        state = baseState().copy(
            selectedSpace = SpaceSelection.All,
            blocks = demoBlocks.map {
                if (it.id == "blk-1") it.copy(paraItemId = "proj-a") else it
            },
        ),
    )

    @Test
    fun todayColoredProjectDark() = capture(
        "today_colored_project_dark",
        dark = true,
        state = baseState().copy(
            selectedSpace = SpaceSelection.All,
            blocks = demoBlocks.map {
                if (it.id == "blk-1") it.copy(paraItemId = "proj-a") else it
            },
        ),
    )

    @Test
    fun timeDayAll() = capture(
        "time_day_all",
        dark = false,
        state = baseState().copy(navStack = NavStack.Home.push(NavRoute.Time)),
    )

    @Test
    fun spacesSheet() = capture(
        "spaces_sheet",
        dark = false,
        state = baseState().copy(showSpacesSheet = true),
    )

    @Test
    fun tasksPersonal() = capture(
        "tasks_personal",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Tasks),
            selectedSpace = SpaceSelection.Personal,
        ),
    )

    @Test
    fun tasksProjectGithub() = capture(
        "tasks_project_github",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Tasks),
            selectedSpace = SpaceSelection.Project("proj-a"),
        ),
    )

    @Test
    fun quickCapture() = capture(
        "quick_capture",
        dark = false,
        state = baseState().copy(
            showQuickCaptureSheet = true,
            quickCaptureKind = CaptureKind.TASK,
            quickCaptureInitialText = "Groceries tomorrow: milk, eggs, bread, coffee",
            quickCaptureSpaceId = "proj-a",
        ),
    )

    private val sharedMessage = "10:01\tNok\tนมสด\n10:02\tNok\tไข่ไก่ 10 ฟอง\n10:02\tNok\t- oat milk\n10:03\tNok\tผักบุ้ง"

    private fun sharedCapture(name: String, kind: CaptureKind) = capture(
        name,
        dark = false,
        state = baseState().copy(
            showQuickCaptureSheet = true,
            quickCaptureKind = kind,
            quickCaptureInitialText = sharedMessage,
            quickCaptureShared = true,
        ),
    )

    @Test
    fun quickCaptureShared() = sharedCapture("quick_capture_shared", CaptureKind.TASK)

    @Test
    fun quickCaptureGrocery() = sharedCapture("quick_capture_grocery", CaptureKind.GROCERY)

    @Test
    fun taskDetailChecklist() = capture(
        "task_detail_checklist",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Tasks),
            selectedSpace = SpaceSelection.All,
            selectedTask = demoTasks.first { it.id == "t-2" },
        ),
    )

    @Test
    fun tasksAllGrouped() = capture(
        "tasks_all_grouped",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Tasks),
            selectedSpace = SpaceSelection.All,
        ),
    )

    @Test
    fun timeDayPersonalStrip() = capture(
        "time_day_personal_strip",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.Personal,
        ),
    )

    @Test
    fun timeDayProject() = capture(
        "time_day_project",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.Project("proj-a"),
        ),
    )

    @Test
    fun blockSheetRepeating() = capture(
        "block_sheet_repeating",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            blockSheet = BlockSheetState(
                existing = demoBlocks.first(),
                initialDraft = BlockDraft(
                    title = demoBlocks.first().title,
                    paraItemId = null,
                    date = LocalDate.of(2027, 1, 1),
                    startTime = LocalTime.of(10, 30),
                    durationMinutes = 90,
                    repeat = "weekdays",
                ),
            ),
        ),
    )

    @Test
    fun timeDayCollapsedSummaryLight() = capture(
        "time_day_collapsed_summary_light",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.Personal,
        ),
    )

    @Test
    fun blockSheetRemoveChoiceLight() {
        val existing = demoBlocks.first()
        composeRule.setContent {
            EverythingTheme(darkTheme = false) {
                val colors = EverythingThemeTokens.colors
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.sheet)
                        .padding(top = 12.dp),
                ) {
                    BlockSheetContent(
                        sheet = BlockSheetState(
                            existing = existing,
                            initialDraft = BlockDraft(
                                title = existing.title,
                                paraItemId = null,
                                date = LocalDate.of(2027, 1, 1),
                                startTime = LocalTime.of(10, 30),
                                durationMinutes = 90,
                                repeat = "weekdays",
                            ),
                        ),
                        openTasks = emptyList(),
                        paraChoices = emptyList(),
                        today = LocalDate.of(2027, 1, 1),
                        onSave = { _, _ -> },
                        onRemove = {},
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Remove").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNode(isDialog()).captureRoboImage("build/outputs/roborazzi/block_sheet_remove_choice_light.png")
    }

    @Test
    fun blockSheetCustomLength() = capture(
        "block_sheet_custom_length",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.Personal,
            writeCalendarPermissionGranted = true,
            lastEventCalendarBySpace = mapOf("personal" to 2L),
            blockSheet = BlockSheetState(
                existing = null,
                mode = BlockSheetMode.BLOCK,
                initialDraft = BlockDraft(
                    title = "Evening study",
                    date = LocalDate.of(2027, 1, 1),
                    startTime = LocalTime.of(23, 0),
                    durationMinutes = 105,
                    repeat = null,
                ),
            ),
        ),
    )

    @Test
    fun blockSheetEventMode() = capture(
        "block_sheet_event_mode",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.Personal,
            writeCalendarPermissionGranted = true,
            lastEventCalendarBySpace = mapOf("personal" to 2L),
            blockSheet = BlockSheetState(
                existing = null,
                mode = BlockSheetMode.EVENT,
                initialDraft = BlockDraft(
                    title = "Team standup",
                    date = LocalDate.of(2027, 1, 1),
                    startTime = LocalTime.of(14, 0),
                    durationMinutes = 30,
                    repeat = "weekdays",
                ),
            ),
        ),
    )

    @Test
    fun eventSheet() = capture(
        "event_sheet",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.All,
            eventSheet = EventSheetState(
                event = demoEvents.first { it.id == 5L },
                calendar = demoCalendars.first { it.id == 1L },
            ),
        ),
    )

    @Test
    fun eventSheetRepeatingConfirm() = capture(
        "event_sheet_repeating_confirm",
        dark = false,
        state = baseState().copy(
            navStack = NavStack.Home.push(NavRoute.Time),
            selectedSpace = SpaceSelection.All,
            eventSheet = EventSheetState(
                event = demoEvents.first { it.id == 5L },
                calendar = demoCalendars.first { it.id == 1L }.copy(
                    accountType = "com.microsoft.office.outlook.USER_ACCOUNT",
                ),
                removeScope = EventRemoveScope.THIS_DAY,
                removalDetails = EventRemovalDetails(
                    kind = EventRemoveKind.REPEATING,
                    originalId = null,
                    isOrganizer = true,
                    otherAttendeeCount = 3,
                    accountType = "com.microsoft.office.outlook.USER_ACCOUNT",
                ),
            ),
        ),
    )

    @Test
    fun settingsCalendarsSent() = capture(
        "settings_calendars_sent",
        state = baseState().copy(
            navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
            calendarLastSentAtMs = now.toEpochMilli(),
            calendarSend = CalendarSendState.Sent(now.toEpochMilli()),
        ),
    )

    @Test
    fun settingsCalendarsSending() = capture(
        "settings_calendars_sending",
        dark = true,
        state = baseState().copy(
            navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
            calendarSend = CalendarSendState.Sending,
        ),
    )

    @Test
    fun settingsCalendarsRefused() = capture(
        "settings_calendars_refused",
        state = baseState().copy(
            navStack = NavStack.Account.push(NavRoute.Settings(SettingsPage.CALENDARS)),
            calendarSyncError = CalendarSyncStore.MISSING_WRITE_CALENDAR_MESSAGE,
            calendarSend = CalendarSendState.Failed(CalendarSyncStore.MISSING_WRITE_CALENDAR_MESSAGE),
        ),
    )
}
