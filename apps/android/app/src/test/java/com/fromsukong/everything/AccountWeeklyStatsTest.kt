package com.fromsukong.everything

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.domain.ActivityDisplayState
import com.fromsukong.everything.domain.GoalsStats
import com.fromsukong.everything.domain.HabitsStats
import com.fromsukong.everything.domain.MoneyStats
import com.fromsukong.everything.domain.ScheduledStats
import com.fromsukong.everything.domain.TasksStats
import com.fromsukong.everything.domain.calendarsStatusLine
import com.fromsukong.everything.domain.computeBodyStats
import com.fromsukong.everything.domain.computeGoalsStats
import com.fromsukong.everything.domain.computeHabitsStats
import com.fromsukong.everything.domain.computeMoneyStats
import com.fromsukong.everything.domain.computeScheduledStats
import com.fromsukong.everything.domain.computeTasksStats
import com.fromsukong.everything.domain.healthConnectStatusLine
import com.fromsukong.everything.domain.notificationsStatusLine
import com.fromsukong.everything.domain.serverStatusLine
import com.fromsukong.everything.domain.shouldShowSyncSettings
import com.fromsukong.everything.domain.syncStatusLine
import com.fromsukong.everything.domain.trackingStatusLine
import com.fromsukong.everything.domain.weekBounds
import com.fromsukong.everything.domain.weightThirtyDayDelta
import com.fromsukong.everything.goals.GOALS_SERVER_MISSING_MESSAGE
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.tracking.ExerciseItem
import com.fromsukong.everything.tracking.HealthActivityPermissions
import com.fromsukong.everything.tracking.StepsBucket
import com.fromsukong.everything.tracking.TrackingStatus
import com.fromsukong.everything.ui.aggregateStepsForDisplay
import com.fromsukong.everything.ui.readAccountActivity
import java.time.LocalDate
import java.time.ZonedDateTime
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountWeeklyStatsTest {
    // Saturday 2027-01-02 in Asia/Bangkok -> week is Mon 2026-12-28 .. Sun 2027-01-03.
    private val today = LocalDate.of(2027, 1, 2)

    private fun msBkk(y: Int, m: Int, d: Int, h: Int, min: Int = 0): Long =
        ZonedDateTime.of(y, m, d, h, min, 0, 0, BangkokZone).toInstant().toEpochMilli()

    private val projAlpha = ParaItemDto(id = "proj-alpha", title = "Alpha", type = "project", status = "active")
    private val projBeta = ParaItemDto(id = "proj-beta", title = "Beta", type = "project", status = "active")

    @Test
    fun weekBoundsUsesMondayStartInBangkok() {
        val bounds = weekBounds(today, BangkokZone)
        assertEquals(LocalDate.of(2026, 12, 28), bounds.monday)
        assertEquals(msBkk(2026, 12, 28, 0, 0), bounds.startEpochMs)
        assertEquals(msBkk(2027, 1, 4, 0, 0), bounds.endEpochMs)

        // When today IS Monday, monday == today.
        val mondayBounds = weekBounds(LocalDate.of(2026, 12, 28), BangkokZone)
        assertEquals(LocalDate.of(2026, 12, 28), mondayBounds.monday)

        // When today IS Sunday, monday is 6 days earlier.
        val sundayBounds = weekBounds(LocalDate.of(2027, 1, 3), BangkokZone)
        assertEquals(LocalDate.of(2026, 12, 28), sundayBounds.monday)
    }

    @Test
    fun scheduledDeduplicatesCopiesMergesOverlapsAndSkipsAllDayAndDeclined() {
        val calendars = listOf(
            DeviceCalendarInfo(id = 1L, displayName = "Alpha Primary", accountName = "work", ownerAccount = "owner@example.invalid", accessLevel = 700, color = 0xFF2554C7.toInt(), visible = true),
            DeviceCalendarInfo(id = 2L, displayName = "Alpha Copy", accountName = "sync", ownerAccount = "owner@example.invalid", accessLevel = 200, color = 0xFF2554C7.toInt(), visible = true),
            DeviceCalendarInfo(id = 3L, displayName = "Personal", accountName = "home", ownerAccount = "home@example.invalid", accessLevel = 700, color = 0xFF4CAF50.toInt(), visible = true),
        )
        val events = listOf(
            // Duplicate pair in Alpha (Mon 09:00-11:00) -> should count 120m once.
            DeviceCalendarEvent(id = 10, calendarId = 1L, calendarName = "Alpha Primary", color = 0, title = "Sprint", startEpochMs = msBkk(2026, 12, 28, 9), endEpochMs = msBkk(2026, 12, 28, 11)),
            DeviceCalendarEvent(id = 11, calendarId = 2L, calendarName = "Alpha Copy", color = 0, title = "Sprint", startEpochMs = msBkk(2026, 12, 28, 9), endEpochMs = msBkk(2026, 12, 28, 11)),
            // All-day event -> ignored.
            DeviceCalendarEvent(id = 12, calendarId = 1L, calendarName = "Alpha Primary", color = 0, title = "Holiday", startEpochMs = msBkk(2026, 12, 29, 0), endEpochMs = msBkk(2026, 12, 30, 0), allDay = true),
            // Declined event -> ignored.
            DeviceCalendarEvent(id = 13, calendarId = 1L, calendarName = "Alpha Primary", color = 0, title = "Skipped", startEpochMs = msBkk(2026, 12, 29, 14), endEpochMs = msBkk(2026, 12, 29, 16), isDeclined = true),
            // Life timed event on Saturday (today) 10:00-11:30 -> 90m.
            DeviceCalendarEvent(id = 14, calendarId = 3L, calendarName = "Personal", color = 0, title = "Errands", startEpochMs = msBkk(2027, 1, 2, 10), endEpochMs = msBkk(2027, 1, 2, 11, 30)),
            // Event spanning Sunday midnight into next week (23:00-01:00) -> only 60m inside week.
            DeviceCalendarEvent(id = 15, calendarId = 3L, calendarName = "Personal", color = 0, title = "Late call", startEpochMs = msBkk(2027, 1, 3, 23), endEpochMs = msBkk(2027, 1, 4, 1)),
            // Previous Sunday event (23:00-01:00 Mon) -> only 60m inside week.
            DeviceCalendarEvent(id = 16, calendarId = 3L, calendarName = "Personal", color = 0, title = "Early", startEpochMs = msBkk(2026, 12, 27, 23), endEpochMs = msBkk(2026, 12, 28, 1)),
        )
        val blocks = listOf(
            // Overlaps Sprint on Mon 10:00-12:00 in Alpha -> merged Alpha Monday = 09:00-12:00 (180m).
            PlanBlockDto(id = "b1", title = "Deep Alpha", paraItemId = "proj-alpha", date = "2026-12-28", startIso = "2026-12-28T10:00:00+07:00", endIso = "2026-12-28T12:00:00+07:00"),
            // Today (Sat) Beta block 11:00-12:00 -> overlaps Life 11:00-11:30, so total today = 10:00-12:00 (120m).
            PlanBlockDto(id = "b2", title = "Beta work", paraItemId = "proj-beta", date = "2027-01-02", startIso = "2027-01-02T11:00:00+07:00", endIso = "2027-01-02T12:00:00+07:00"),
        )

        val stats = computeScheduledStats(
            today = today,
            blocks = blocks,
            events = events,
            calendars = calendars,
            calendarSpaceMap = mapOf(1L to "proj-alpha", 2L to "proj-alpha"),
            paraItems = listOf(projAlpha, projBeta),
            calendarPermissionGranted = true,
            zone = BangkokZone,
        ) as ScheduledStats.Ready

        assertFalse(stats.calendarAccessOff)
        val byKey = stats.spaces.associateBy { it.key }
        assertEquals(210L, byKey["__life__"]?.minutes) // 90 + 60 + 60
        assertEquals(90L, byKey["__life__"]?.todayMinutes)
        assertEquals(180L, byKey["proj-alpha"]?.minutes) // merged 09:00-12:00
        assertEquals(0L, byKey["proj-alpha"]?.todayMinutes)
        assertEquals(60L, byKey["proj-beta"]?.minutes)
        assertEquals(60L, byKey["proj-beta"]?.todayMinutes)
        // Total merges the 30m overlap between Life (10:00-11:30) and Beta (11:00-12:00) on Saturday.
        assertEquals(420L, stats.totalMinutes)
        assertEquals(120L, stats.todayMinutes)
    }

    @Test
    fun scheduledWithoutCalendarPermissionSaysWhyInsteadOfZero() {
        val unknown = computeScheduledStats(
            today = today,
            blocks = emptyList(),
            events = emptyList(),
            calendars = emptyList(),
            calendarSpaceMap = emptyMap(),
            paraItems = emptyList(),
            calendarPermissionGranted = false,
            zone = BangkokZone,
        )
        assertEquals(ScheduledStats.Unknown("Allow calendar access"), unknown)
    }

    @Test
    fun tasksCountsDoneThisWeekInBangkokAndExcludesGithubIssues() {
        val openTasks = listOf(
            TaskDto(id = "t1", title = "Overdue", status = "todo", dueDate = "2027-01-01"),
            TaskDto(id = "t2", title = "Today", status = "inbox", plannedDate = "2027-01-02"),
            TaskDto(id = "t3", title = "Issue", status = "todo", dueDate = "2026-12-01", externalSource = "github", externalId = "org/repo#1"),
            TaskDto(id = "t4", title = "Closed", status = "done", dueDate = "2026-12-01"),
        )
        val doneTasks = listOf(
            // 2026-12-27 16:59:59Z == 2026-12-27 23:59:59+07:00 (previous Sunday -> excluded)
            TaskDto(id = "d0", title = "Prev Sun", status = "done", completedAt = "2026-12-27T16:59:59Z"),
            // 2026-12-27 17:00:00Z == 2026-12-28 00:00:00+07:00 (Monday start -> included)
            TaskDto(id = "d1", title = "Mon start", status = "done", completedAt = "2026-12-27T17:00:00Z"),
            // Saturday inside week -> included
            TaskDto(id = "d2", title = "Sat", status = "done", completedAt = "2027-01-02T05:00:00+07:00"),
            // 2027-01-03 17:00:00Z == 2027-01-04 00:00:00+07:00 (next Monday -> excluded)
            TaskDto(id = "d3", title = "Next Mon", status = "done", completedAt = "2027-01-03T17:00:00Z"),
        )

        val stats = computeTasksStats(
            today = today,
            openTasksSource = openTasks,
            doneTasksSource = doneTasks,
            optimisticallyCompletedIds = emptySet(),
            tasksLoaded = true,
            doneTasksLoaded = true,
            doneTasksError = null,
            isConfigured = true,
            zone = BangkokZone,
        ) as TasksStats.Ready

        assertEquals(2, stats.doneThisWeek)
        assertNull(stats.doneUnknownReason)
        assertEquals(2, stats.open)
        assertEquals(1, stats.overdue)

        val doneUnknown = computeTasksStats(
            today = today,
            openTasksSource = openTasks,
            doneTasksSource = emptyList(),
            optimisticallyCompletedIds = emptySet(),
            tasksLoaded = true,
            doneTasksLoaded = false,
            doneTasksError = "Can't reach server",
            isConfigured = true,
            zone = BangkokZone,
        ) as TasksStats.Ready
        assertNull(doneUnknown.doneThisWeek)
        assertEquals("Can't reach server", doneUnknown.doneUnknownReason)
    }

    @Test
    fun habitsAndGoalsReportUnknownEmptyAndPreviewCap() {
        assertEquals(
            HabitsStats.Unknown("Can't reach server"),
            computeHabitsStats(emptyList(), loaded = false, error = "Couldn't reach the server", isConfigured = true),
        )
        assertEquals(
            HabitsStats.Empty,
            computeHabitsStats(emptyList(), loaded = true, error = null, isConfigured = true),
        )
        val habitStats = computeHabitsStats(
            habits = listOf(
                HabitProgressDto(id = "h1", name = "A", kind = "nfc", today = HabitDayState.DONE),
                HabitProgressDto(id = "h2", name = "B", kind = "steps", today = HabitDayState.UNKNOWN),
                HabitProgressDto(id = "h3", name = "C", kind = "sleep", today = HabitDayState.PENDING),
            ),
            loaded = true,
            error = null,
            isConfigured = true,
        )
        assertEquals(HabitsStats.Ready(doneToday = 1, total = 3, unknownToday = 1), habitStats)

        assertEquals(
            GoalsStats.Unknown("Update server"),
            computeGoalsStats(emptyList(), loaded = false, error = GOALS_SERVER_MISSING_MESSAGE, isConfigured = true),
        )
        val goals = listOf(
            GoalDto(id = "g1", title = "One", status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "on_track")),
            GoalDto(id = "g2", title = "Two", status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "behind")),
            GoalDto(id = "g3", title = "Three", status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "on_track")),
            GoalDto(id = "g4", title = "Four", status = GoalStatus.ACTIVE, progress = GoalProgressDto(pace = "over")),
            GoalDto(id = "g5", title = "Done", status = GoalStatus.DONE, progress = GoalProgressDto(pace = "on_track")),
        )
        val goalsStats = computeGoalsStats(goals, loaded = true, error = null, isConfigured = true) as GoalsStats.Ready
        assertEquals(2, goalsStats.onTrack)
        assertEquals(4, goalsStats.activeCount)
        assertEquals(listOf("g1", "g2", "g3"), goalsStats.preview.map { it.id })
    }

    @Test
    fun bodyAndWeightThirtyDayDeltaHandleUnknownStatesAndDisplayWithoutTracking() = runTest {
        val latest = WeightEntryDto(id = "w3", valueNum = 70.0, localDay = "2027-01-02")
        val history = listOf(
            latest,
            WeightEntryDto(id = "w2", valueNum = 70.8, localDay = "2026-12-26"), // 7d ago (out of 30d window)
            WeightEntryDto(id = "w1", valueNum = 72.5, localDay = "2026-12-04"), // 29d ago (closest to 30d)
            WeightEntryDto(id = "w0", valueNum = 74.0, localDay = "2026-11-25"), // 38d ago
        )
        assertEquals(-2.5, weightThirtyDayDelta(latest, history, BangkokZone)!!, 0.001)
        assertNull(weightThirtyDayDelta(latest, listOf(latest, history[1]), BangkokZone))

        val healthSummary = HealthSummaryDto(
            latestSleep = SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 450),
            sleepNights = listOf(
                SleepNightDto(sleepDate = "2027-01-01", durationMinutes = 420),
                SleepNightDto(sleepDate = "2027-01-02", durationMinutes = 480),
            ),
            latestWeight = latest,
            weightHistory = history,
        )

        val gateway = FakeHealthActivity(
            granted = setOf(HealthActivityPermissions.STEPS, HealthActivityPermissions.EXERCISE),
        ).apply {
            stepBuckets = listOf(
                StepsBucket(msBkk(2027, 1, 1, 8), msBkk(2027, 1, 1, 8, 15), 6000),
                StepsBucket(msBkk(2027, 1, 2, 9), msBkk(2027, 1, 2, 9, 15), 4000),
            )
            sessions = listOf(
                ExerciseItem("ex1", msBkk(2026, 12, 29, 7), msBkk(2026, 12, 29, 8), "running", null),
                ExerciseItem("ex1", msBkk(2026, 12, 29, 7), msBkk(2026, 12, 29, 8), "running", null), // duplicate id
                ExerciseItem("ex2", msBkk(2027, 1, 2, 7), msBkk(2027, 1, 2, 7, 45), "strength", null),
            )
        }
        val read = readAccountActivity(gateway, today, msBkk(2027, 1, 2, 12), BangkokZone)
        assertTrue(read.stepsAllowed)
        assertTrue(read.workoutsAllowed)
        assertEquals(4000L, read.snapshot?.stepsToday)
        assertEquals(5000L, read.snapshot?.stepsSevenDayAvg)
        assertEquals(2, read.snapshot?.workoutsThisWeek)

        val bodyReady = computeBodyStats(
            today = today,
            health = healthSummary,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissions = HealthPermissionState(sleepGranted = true, weightGranted = true),
            activityAvailability = read.availability,
            activityStepsAllowed = read.stepsAllowed,
            activityWorkoutsAllowed = read.workoutsAllowed,
            activitySnapshot = read.snapshot,
            activityLoaded = true,
            activityError = read.error,
            isConfigured = true,
            zone = BangkokZone,
        )
        assertEquals(450, bodyReady.sleepLastNightMinutes)
        assertEquals(450, bodyReady.sleepSevenDayAvgMinutes)
        assertEquals(70.0, bodyReady.latestWeightKg!!, 0.001)
        assertEquals(-2.5, bodyReady.weightDelta30dKg!!, 0.001)
        assertEquals(
            ActivityDisplayState.Ready(4000L, 5000L, null, 2, null),
            bodyReady.activity,
        )

        val bodyDenied = computeBodyStats(
            today = today,
            health = null,
            healthAvailability = HealthAvailability.AVAILABLE,
            healthPermissions = HealthPermissionState(),
            activityAvailability = HealthAvailability.AVAILABLE,
            activityStepsAllowed = false,
            activityWorkoutsAllowed = false,
            activitySnapshot = null,
            activityLoaded = true,
            activityError = null,
            isConfigured = true,
            zone = BangkokZone,
        )
        assertEquals("Allow Health Connect", bodyDenied.sleepUnknownReason)
        assertEquals("Allow Health Connect", bodyDenied.weightUnknownReason)
        assertEquals(ActivityDisplayState.Unknown("Allow Health Connect"), bodyDenied.activity)

        // Steps aggregation returns nulls for empty input.
        assertEquals(null to null, aggregateStepsForDisplay(emptyList(), today, BangkokZone))
    }

    @Test
    fun moneyStatsAndSettingsStatusLines() {
        val month = MoneyMonthDto(month = "2027-01", space = "personal", spentSatang = 150_000L, budgetSatang = null, leftSatang = null)
        val contacts = listOf(
            ContactDto(id = "c1", name = "Person A", balanceSatang = 50_000L),
            ContactDto(id = "c2", name = "Person B", balanceSatang = -20_000L),
        )
        val money = computeMoneyStats(today, month, null, contacts, null, contactsLoaded = true, isConfigured = true) as MoneyStats.Ready
        assertEquals(150_000L, money.spentSatang)
        assertNull(money.budgetSatang)
        assertEquals(50_000L, money.owedToMeSatang)
        assertEquals(20_000L, money.iOweSatang)

        assertEquals(
            MoneyStats.Unknown("Can't reach server"),
            computeMoneyStats(today, null, "Couldn't reach the server", emptyList(), null, contactsLoaded = false, isConfigured = true),
        )

        assertFalse(shouldShowSyncSettings(0, false, null, isConfigured = true))
        assertTrue(shouldShowSyncSettings(2, false, null, isConfigured = true))
        assertTrue(shouldShowSyncSettings(0, true, null, isConfigured = true))
        assertEquals("Connected", serverStatusLine(true, false, null))
        assertEquals("Token issue", serverStatusLine(true, true, null))
        assertEquals("2 key calendars", calendarsStatusLine(true, 2, null))
        assertEquals("Off", trackingStatusLine(TrackingStatus(enabled = false)))
        assertEquals("Allow access", healthConnectStatusLine(HealthAvailability.AVAILABLE, HealthPermissionState(), null))
        assertEquals("Off", notificationsStatusLine(false))
        assertEquals("2 failed items", syncStatusLine(2, false))
    }
}
