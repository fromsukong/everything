package com.fromsukong.everything.domain

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.dedupeCalendarEvents
import com.fromsukong.everything.calendar.resolveCalendarSpace
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.HealthSummaryDto
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.goals.GOALS_SERVER_MISSING_MESSAGE
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalPace
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.habits.HabitDayState
import com.fromsukong.everything.habits.HabitProgressDto
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthPermissionState
import com.fromsukong.everything.money.ContactDto
import com.fromsukong.everything.money.MoneyMonthDto
import com.fromsukong.everything.money.computeOweTotals
import com.fromsukong.everything.money.currentMonthKey
import com.fromsukong.everything.tracking.TrackingStatus
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.serialization.Serializable

/** Monday 00:00 inclusive to next Monday 00:00 exclusive in the target timezone. */
data class WeekBounds(
    val monday: LocalDate,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val todayStartEpochMs: Long,
    val todayEndEpochMs: Long,
)

fun weekBounds(today: LocalDate, zone: ZoneId = BangkokZone): WeekBounds {
    val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val nextMonday = monday.plusDays(7)
    return WeekBounds(
        monday = monday,
        startEpochMs = monday.atStartOfDay(zone).toInstant().toEpochMilli(),
        endEpochMs = nextMonday.atStartOfDay(zone).toInstant().toEpochMilli(),
        todayStartEpochMs = today.atStartOfDay(zone).toInstant().toEpochMilli(),
        todayEndEpochMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(),
    )
}

/** Display-only activity read from Health Connect, cached for instant Account screen opens. */
@Serializable
data class AccountActivitySnapshot(
    val todayDate: String = "",
    val weekStartDate: String = "",
    val stepsToday: Long? = null,
    val stepsSevenDayAvg: Long? = null,
    val stepsDaysWithData: Int = 0,
    val workoutsThisWeek: Int? = null,
    val fetchedAtMs: Long = 0L,
)

data class SpaceScheduledMinutes(
    val key: String,
    val label: String,
    val colorProjectId: String?,
    val minutes: Long,
    val todayMinutes: Long,
)

sealed interface ScheduledStats {
    data class Ready(
        val spaces: List<SpaceScheduledMinutes>,
        val totalMinutes: Long,
        val todayMinutes: Long,
        val calendarAccessOff: Boolean,
    ) : ScheduledStats

    data class Unknown(val reason: String) : ScheduledStats
}

sealed interface TasksStats {
    data class Ready(
        val doneThisWeek: Int?,
        val doneUnknownReason: String?,
        val open: Int,
        val overdue: Int,
    ) : TasksStats

    data class Unknown(val reason: String) : TasksStats
}

sealed interface HabitsStats {
    data class Ready(
        val doneToday: Int,
        val total: Int,
        val unknownToday: Int,
    ) : HabitsStats

    data object Empty : HabitsStats
    data class Unknown(val reason: String) : HabitsStats
}

sealed interface GoalsStats {
    data class Ready(
        val onTrack: Int,
        val activeCount: Int,
        val preview: List<GoalDto>,
    ) : GoalsStats

    data object Empty : GoalsStats
    data class Unknown(val reason: String) : GoalsStats
}

sealed interface ActivityDisplayState {
    data class Ready(
        val stepsToday: Long?,
        val stepsSevenDayAvg: Long?,
        val stepsUnknownReason: String?,
        val workoutsThisWeek: Int?,
        val workoutsUnknownReason: String?,
    ) : ActivityDisplayState

    data class Unknown(val reason: String) : ActivityDisplayState
}

data class BodyStats(
    val sleepLastNightMinutes: Int?,
    val sleepSevenDayAvgMinutes: Int?,
    val sleepUnknownReason: String?,
    val latestWeightKg: Double?,
    val weightDelta30dKg: Double?,
    val weightUnknownReason: String?,
    val activity: ActivityDisplayState,
)

sealed interface MoneyStats {
    data class Ready(
        val spentSatang: Long,
        val budgetSatang: Long?,
        val leftSatang: Long?,
        val owedToMeSatang: Long?,
        val iOweSatang: Long?,
        val owesUnknownReason: String?,
    ) : MoneyStats

    data class Unknown(val reason: String) : MoneyStats
}

private const val LIFE_SPACE_KEY = "__life__"
private const val LIFE_SPACE_LABEL = "Life"

private data class EpochInterval(val startMs: Long, val endMs: Long)

private fun mergedDurationMinutes(
    intervals: List<EpochInterval>,
    windowStartMs: Long,
    windowEndMs: Long,
): Long {
    if (intervals.isEmpty() || windowEndMs <= windowStartMs) return 0L
    val clamped = intervals.mapNotNull { interval ->
        val s = maxOf(interval.startMs, windowStartMs)
        val e = minOf(interval.endMs, windowEndMs)
        if (e > s) EpochInterval(s, e) else null
    }
    if (clamped.isEmpty()) return 0L
    val sorted = clamped.sortedWith(compareBy<EpochInterval> { it.startMs }.thenBy { it.endMs })
    var curStart = sorted[0].startMs
    var curEnd = sorted[0].endMs
    var totalMs = 0L
    for (i in 1 until sorted.size) {
        val next = sorted[i]
        if (next.startMs <= curEnd) {
            curEnd = maxOf(curEnd, next.endMs)
        } else {
            totalMs += curEnd - curStart
            curStart = next.startMs
            curEnd = next.endMs
        }
    }
    totalMs += curEnd - curStart
    return totalMs / 60_000L
}

/**
 * Computes weekly "Scheduled" hours per space from time blocks and timed (not all-day)
 * calendar events. Deduplicates calendar copies within each resolved space, merges overlapping
 * intervals within each space and across spaces for totals, and maps unmapped entries to "Life".
 */
fun computeScheduledStats(
    today: LocalDate,
    blocks: List<PlanBlockDto>,
    events: List<DeviceCalendarEvent>,
    calendars: List<DeviceCalendarInfo>,
    calendarSpaceMap: Map<Long, String>,
    paraItems: List<ParaItemDto>,
    calendarPermissionGranted: Boolean,
    zone: ZoneId = BangkokZone,
): ScheduledStats {
    val bounds = weekBounds(today, zone)
    val activeProjects = activeProjectsOf(paraItems)
    val activeProjectIds = activeProjects.mapTo(LinkedHashSet()) { it.id }
    val projectNames = activeProjects.associate { it.id to it.title }

    val eventsBySpace = LinkedHashMap<String, MutableList<DeviceCalendarEvent>>()
    if (calendarPermissionGranted) {
        for (ev in events) {
            if (ev.isDeclined || ev.allDay) continue
            if (ev.endEpochMs <= bounds.startEpochMs || ev.startEpochMs >= bounds.endEpochMs) continue
            val resolved = resolveCalendarSpace(ev.calendarId, calendarSpaceMap, activeProjectIds)
            val key = (resolved as? SpaceSelection.Project)?.projectId ?: LIFE_SPACE_KEY
            eventsBySpace.getOrPut(key) { mutableListOf() }.add(ev)
        }
    }

    val intervalsBySpace = LinkedHashMap<String, MutableList<EpochInterval>>()
    val allIntervals = mutableListOf<EpochInterval>()

    for ((spaceKey, spaceEvents) in eventsBySpace) {
        dedupeCalendarEvents(spaceEvents, calendars).forEach { ev ->
            val interval = EpochInterval(ev.startEpochMs, ev.endEpochMs)
            intervalsBySpace.getOrPut(spaceKey) { mutableListOf() }.add(interval)
            allIntervals.add(interval)
        }
    }

    for (block in blocks) {
        val (bStart, bEnd) = blockBoundsEpochMs(block) ?: continue
        if (bEnd <= bounds.startEpochMs || bStart >= bounds.endEpochMs) continue
        val resolved = resolveBlockSpace(block, activeProjectIds)
        val key = (resolved as? SpaceSelection.Project)?.projectId ?: LIFE_SPACE_KEY
        val interval = EpochInterval(bStart, bEnd)
        intervalsBySpace.getOrPut(key) { mutableListOf() }.add(interval)
        allIntervals.add(interval)
    }

    if (!calendarPermissionGranted && allIntervals.isEmpty()) {
        return ScheduledStats.Unknown("Allow calendar access")
    }

    val spaces = intervalsBySpace.entries.mapNotNull { (key, list) ->
        val weekMins = mergedDurationMinutes(list, bounds.startEpochMs, bounds.endEpochMs)
        if (weekMins <= 0L) return@mapNotNull null
        val todayMins = mergedDurationMinutes(list, bounds.todayStartEpochMs, bounds.todayEndEpochMs)
        val label = if (key == LIFE_SPACE_KEY) LIFE_SPACE_LABEL else (projectNames[key] ?: LIFE_SPACE_LABEL)
        SpaceScheduledMinutes(
            key = key,
            label = label,
            colorProjectId = key.takeUnless { it == LIFE_SPACE_KEY },
            minutes = weekMins,
            todayMinutes = todayMins,
        )
    }.sortedWith(
        compareByDescending<SpaceScheduledMinutes> { it.minutes }
            .thenBy { it.label.lowercase(Locale.US) },
    )

    val totalWeekMins = mergedDurationMinutes(allIntervals, bounds.startEpochMs, bounds.endEpochMs)
    val totalTodayMins = mergedDurationMinutes(allIntervals, bounds.todayStartEpochMs, bounds.todayEndEpochMs)

    return ScheduledStats.Ready(
        spaces = spaces,
        totalMinutes = totalWeekMins,
        todayMinutes = totalTodayMins,
        calendarAccessOff = !calendarPermissionGranted,
    )
}

private fun parseCompletedInstant(raw: String?): Instant? {
    val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    runCatching { Instant.parse(clean) }.getOrNull()?.let { return it }
    return runCatching { OffsetDateTime.parse(clean).toInstant() }.getOrNull()
}

fun computeTasksStats(
    today: LocalDate,
    openTasksSource: List<TaskDto>,
    doneTasksSource: List<TaskDto>,
    optimisticallyCompletedIds: Set<String>,
    tasksLoaded: Boolean,
    doneTasksLoaded: Boolean,
    doneTasksError: String?,
    isConfigured: Boolean,
    zone: ZoneId = BangkokZone,
): TasksStats {
    if (!isConfigured) return TasksStats.Unknown("Set up server")
    if (!tasksLoaded && openTasksSource.isEmpty() && !doneTasksLoaded && doneTasksSource.isEmpty()) {
        return TasksStats.Unknown(if (!doneTasksError.isNullOrBlank()) "Can't reach server" else "Loading…")
    }

    val bounds = weekBounds(today, zone)
    val openTasks = openTasksSource.filterNot {
        isTaskClosed(it) || isTaskGitHubSynced(it) || it.id in optimisticallyCompletedIds
    }
    val overdueCount = openTasks.count { isTaskOverdue(it, today, zone) }

    val (doneCount, doneUnknownReason) = when {
        doneTasksLoaded || doneTasksSource.isNotEmpty() -> {
            val count = doneTasksSource.count { task ->
                val completed = parseCompletedInstant(task.completedAt) ?: return@count false
                val ms = completed.toEpochMilli()
                ms >= bounds.startEpochMs && ms < bounds.endEpochMs
            }
            count to null
        }
        !doneTasksError.isNullOrBlank() -> null to "Can't reach server"
        else -> null to "Loading…"
    }

    return TasksStats.Ready(
        doneThisWeek = doneCount,
        doneUnknownReason = doneUnknownReason,
        open = openTasks.size,
        overdue = overdueCount,
    )
}

fun computeHabitsStats(
    habits: List<HabitProgressDto>,
    loaded: Boolean,
    error: String?,
    isConfigured: Boolean,
): HabitsStats {
    if (!isConfigured) return HabitsStats.Unknown("Set up server")
    if (habits.isEmpty()) {
        return when {
            !error.isNullOrBlank() -> HabitsStats.Unknown(shortErrorReason(error))
            !loaded -> HabitsStats.Unknown("Loading…")
            else -> HabitsStats.Empty
        }
    }
    val done = habits.count { it.today == HabitDayState.DONE }
    val unknown = habits.count { it.today == HabitDayState.UNKNOWN }
    return HabitsStats.Ready(doneToday = done, total = habits.size, unknownToday = unknown)
}

fun computeGoalsStats(
    goals: List<GoalDto>,
    loaded: Boolean,
    error: String?,
    isConfigured: Boolean,
): GoalsStats {
    if (!isConfigured) return GoalsStats.Unknown("Set up server")
    val active = goals.filter { it.status == GoalStatus.ACTIVE }
    if (goals.isEmpty()) {
        return when {
            error == GOALS_SERVER_MISSING_MESSAGE -> GoalsStats.Unknown("Update server")
            !error.isNullOrBlank() -> GoalsStats.Unknown(shortErrorReason(error))
            !loaded -> GoalsStats.Unknown("Loading…")
            else -> GoalsStats.Empty
        }
    }
    if (active.isEmpty()) return GoalsStats.Empty
    val onTrack = active.count { it.progress.pace == GoalPace.ON_TRACK }
    return GoalsStats.Ready(
        onTrack = onTrack,
        activeCount = active.size,
        preview = active.take(3),
    )
}

/**
 * Computes weight change against the reading closest to 30 days before [latest]'s Bangkok day
 * (within 15..45 days prior). Returns null if no reading exists in that window.
 */
fun weightThirtyDayDelta(
    latest: WeightEntryDto?,
    history: List<WeightEntryDto>,
    zone: ZoneId = BangkokZone,
): Double? {
    val current = latest ?: history.firstOrNull() ?: return null
    val currentDay = parseWeightLocalDay(current, zone) ?: return null
    val targetDay = currentDay.minusDays(30)

    val baseline = history
        .filter { candidate ->
            val sameId = current.id != null && candidate.id != null && current.id == candidate.id
            val sameTime = current.measuredAt.isNotEmpty() && candidate.measuredAt == current.measuredAt
            if (sameId || (current.id == null && sameTime)) {
                false
            } else {
                val day = parseWeightLocalDay(candidate, zone) ?: return@filter false
                ChronoUnit.DAYS.between(day, currentDay) in 15..45
            }
        }
        .minByOrNull { candidate ->
            val day = parseWeightLocalDay(candidate, zone) ?: return@minByOrNull Long.MAX_VALUE
            abs(ChronoUnit.DAYS.between(targetDay, day))
        } ?: return null

    return current.valueNum - baseline.valueNum
}

fun computeBodyStats(
    today: LocalDate,
    health: HealthSummaryDto?,
    healthAvailability: HealthAvailability,
    healthPermissions: HealthPermissionState,
    activityAvailability: HealthAvailability,
    activityStepsAllowed: Boolean,
    activityWorkoutsAllowed: Boolean,
    activitySnapshot: AccountActivitySnapshot?,
    activityLoaded: Boolean,
    activityError: String?,
    isConfigured: Boolean,
    zone: ZoneId = BangkokZone,
): BodyStats {
    val nights = buildSevenNightPills(health?.sleepNights.orEmpty(), today)
    val validNights = nights.mapNotNull { it.durationMinutes }
    val sleepLastNight = health?.latestSleep?.durationMinutes?.takeIf { it > 0 }
        ?: validNights.lastOrNull()
    val sleepAvg = if (validNights.isNotEmpty()) {
        validNights.average().roundToInt()
    } else {
        null
    }
    val sleepReason = if (sleepLastNight == null && sleepAvg == null) {
        when {
            !isConfigured -> "Set up server"
            healthAvailability == HealthAvailability.UPDATE_REQUIRED -> "Update Health Connect"
            healthAvailability == HealthAvailability.AVAILABLE && !healthPermissions.sleepGranted -> "Allow Health Connect"
            else -> "No sleep data"
        }
    } else {
        null
    }

    val latestWeight = health?.latestWeight
    val weightDelta30d = weightThirtyDayDelta(latestWeight, health?.weightHistory.orEmpty(), zone)
    val weightReason = if (latestWeight == null) {
        when {
            !isConfigured -> "Set up server"
            healthAvailability == HealthAvailability.UPDATE_REQUIRED -> "Update Health Connect"
            healthAvailability == HealthAvailability.AVAILABLE && !healthPermissions.weightGranted -> "Allow Health Connect"
            else -> "No weight yet"
        }
    } else {
        null
    }

    val activity: ActivityDisplayState = when {
        activityAvailability == HealthAvailability.UNAVAILABLE ->
            ActivityDisplayState.Unknown("Health Connect unavailable")
        activityAvailability == HealthAvailability.UPDATE_REQUIRED ->
            ActivityDisplayState.Unknown("Update Health Connect")
        !activityStepsAllowed && !activityWorkoutsAllowed ->
            ActivityDisplayState.Unknown("Allow Health Connect")
        else -> {
            val expectedWeek = weekBounds(today, zone).monday.toString()
            val expectedToday = today.toString()
            val snapMatchesDay = activitySnapshot?.todayDate == expectedToday
            val snapMatchesWeek = activitySnapshot?.weekStartDate == expectedWeek

            val stepsToday = if (activityStepsAllowed && snapMatchesDay) activitySnapshot?.stepsToday else null
            val stepsAvg = if (activityStepsAllowed && snapMatchesDay) activitySnapshot?.stepsSevenDayAvg else null
            val stepsReason = when {
                !activityStepsAllowed -> "Allow Health Connect"
                stepsToday != null || stepsAvg != null -> null
                !activityError.isNullOrBlank() -> "Health read failed"
                !activityLoaded -> "Reading…"
                else -> "No steps yet"
            }

            val workouts = if (activityWorkoutsAllowed && snapMatchesWeek) activitySnapshot?.workoutsThisWeek else null
            val workoutsReason = when {
                !activityWorkoutsAllowed -> "Allow Health Connect"
                workouts != null -> null
                !activityError.isNullOrBlank() -> "Health read failed"
                !activityLoaded -> "Reading…"
                else -> "No workout data"
            }

            ActivityDisplayState.Ready(
                stepsToday = stepsToday,
                stepsSevenDayAvg = stepsAvg,
                stepsUnknownReason = stepsReason,
                workoutsThisWeek = workouts,
                workoutsUnknownReason = workoutsReason,
            )
        }
    }

    return BodyStats(
        sleepLastNightMinutes = sleepLastNight,
        sleepSevenDayAvgMinutes = sleepAvg,
        sleepUnknownReason = sleepReason,
        latestWeightKg = latestWeight?.valueNum,
        weightDelta30dKg = weightDelta30d,
        weightUnknownReason = weightReason,
        activity = activity,
    )
}

fun computeMoneyStats(
    today: LocalDate,
    month: MoneyMonthDto?,
    moneyError: String?,
    contacts: List<ContactDto>,
    contactsError: String?,
    contactsLoaded: Boolean,
    isConfigured: Boolean,
): MoneyStats {
    if (!isConfigured) return MoneyStats.Unknown("Set up server")
    val expectedMonth = currentMonthKey(today)
    val matchingMonth = month?.takeIf { it.month == expectedMonth }
    if (matchingMonth == null) {
        val reason = if (!moneyError.isNullOrBlank()) shortErrorReason(moneyError) else "Loading…"
        return MoneyStats.Unknown(reason)
    }

    val owesKnown = contacts.isNotEmpty() || contactsLoaded
    val (owedToMe, iOwe, owesReason) = if (owesKnown) {
        val (toMe, mine) = computeOweTotals(contacts)
        Triple(toMe, mine, null)
    } else if (!contactsError.isNullOrBlank()) {
        Triple(null, null, shortErrorReason(contactsError))
    } else {
        Triple(null, null, "Loading…")
    }

    return MoneyStats.Ready(
        spentSatang = matchingMonth.spentSatang,
        budgetSatang = matchingMonth.budgetSatang,
        leftSatang = matchingMonth.leftSatang,
        owedToMeSatang = owedToMe,
        iOweSatang = iOwe,
        owesUnknownReason = owesReason,
    )
}

fun shouldShowSyncSettings(
    deadOutboxCount: Int,
    authError: Boolean,
    lastSyncError: String?,
    isConfigured: Boolean,
): Boolean = deadOutboxCount > 0 || authError || (isConfigured && !lastSyncError.isNullOrBlank())

fun serverStatusLine(
    isConfigured: Boolean,
    authError: Boolean,
    lastSyncError: String?,
): String = when {
    !isConfigured -> "Not set up"
    authError -> "Token issue"
    !lastSyncError.isNullOrBlank() -> "Offline"
    else -> "Connected"
}

fun calendarsStatusLine(
    permissionGranted: Boolean,
    keyCalendarCount: Int,
    syncError: String?,
): String = when {
    !permissionGranted -> "Allow access"
    !syncError.isNullOrBlank() -> "Sync error"
    keyCalendarCount == 0 -> "No key calendars"
    keyCalendarCount == 1 -> "1 key calendar"
    else -> "$keyCalendarCount key calendars"
}

fun trackingStatusLine(status: TrackingStatus): String = when {
    !status.enabled -> "Off"
    !status.locationAllTimeGranted || !status.batteryUnrestricted || !status.usageAccessGranted -> "On · needs setup"
    else -> "On"
}

fun healthConnectStatusLine(
    availability: HealthAvailability,
    permissionState: HealthPermissionState,
    lastError: String?,
): String = when {
    availability == HealthAvailability.UNAVAILABLE -> "Unavailable"
    availability == HealthAvailability.UPDATE_REQUIRED -> "Update needed"
    !lastError.isNullOrBlank() -> "Read error"
    permissionState.allGranted && permissionState.backgroundSupported && !permissionState.backgroundGranted ->
        "Background off"
    permissionState.allGranted -> "Connected"
    permissionState.sleepGranted -> "Sleep only"
    permissionState.weightGranted -> "Weight only"
    else -> "Allow access"
}

fun notificationsStatusLine(granted: Boolean): String = if (granted) "Allowed" else "Off"

fun syncStatusLine(
    deadOutboxCount: Int,
    authError: Boolean,
): String = when {
    authError -> "Auth error"
    deadOutboxCount == 1 -> "1 failed item"
    deadOutboxCount > 1 -> "$deadOutboxCount failed items"
    else -> "Needs attention"
}

private fun shortErrorReason(raw: String): String {
    val lower = raw.lowercase(Locale.US)
    return when {
        "reach" in lower || "connection" in lower || "offline" in lower -> "Can't reach server"
        "token" in lower || "access" in lower -> "Check token"
        "update the server" in lower -> "Update server"
        else -> "Can't reach server"
    }
}
