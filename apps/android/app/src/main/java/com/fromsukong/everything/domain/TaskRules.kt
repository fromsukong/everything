package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class TaskGroup(
    val title: String,
    val tasks: List<TaskDto>,
    val isOverdue: Boolean = false,
)

data class TaskSecondLine(
    val text: String,
    val isWarn: Boolean = false,
)

private val WeekdayShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("EEE", Locale.US)
private val DateShortFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM", Locale.US)

fun parseTaskDueDate(raw: String?, zone: ZoneId = BangkokZone): LocalDate? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    if (trimmed.length >= 10) {
        val datePrefix = trimmed.substring(0, 10)
        runCatching { LocalDate.parse(datePrefix) }.getOrNull()?.let { parsed ->
            if (trimmed.length == 10) return parsed
        }
    }
    runCatching { Instant.parse(trimmed) }.getOrNull()?.let {
        return it.atZone(zone).toLocalDate()
    }
    runCatching { OffsetDateTime.parse(trimmed) }.getOrNull()?.let {
        return it.atZoneSameInstant(zone).toLocalDate()
    }
    return null
}

fun taskPlannedDate(task: TaskDto, zone: ZoneId = BangkokZone): LocalDate? =
    parseTaskDueDate(task.plannedDate, zone)

fun taskDeadlineDate(task: TaskDto, zone: ZoneId = BangkokZone): LocalDate? =
    parseTaskDueDate(task.dueDate, zone)

/**
 * Date used to bucket and sort tasks: `plannedDate`, falling back to `dueDate`.
 */
fun taskEffectiveDate(task: TaskDto, zone: ZoneId = BangkokZone): LocalDate? =
    taskPlannedDate(task, zone) ?: taskDeadlineDate(task, zone)

fun isTaskGitHubSynced(task: TaskDto): Boolean =
    task.externalSource?.trim()?.equals("github", ignoreCase = true) == true

fun isTaskClosed(task: TaskDto): Boolean {
    val status = task.status.trim().lowercase(Locale.US)
    return status == "done" || status == "archived"
}

fun isTaskOverdue(task: TaskDto, today: LocalDate, zone: ZoneId = BangkokZone): Boolean {
    val date = taskEffectiveDate(task, zone) ?: return false
    return date.isBefore(today)
}

fun isTaskDueToday(task: TaskDto, today: LocalDate, zone: ZoneId = BangkokZone): Boolean {
    val date = taskEffectiveDate(task, zone) ?: return false
    return date == today
}

fun isDeadlineOverdue(task: TaskDto, today: LocalDate, zone: ZoneId = BangkokZone): Boolean {
    val due = taskDeadlineDate(task, zone) ?: return false
    return due.isBefore(today)
}

private fun taskBucket(task: TaskDto, today: LocalDate, zone: ZoneId): Int {
    val date = taskEffectiveDate(task, zone)
    return when {
        date != null && date.isBefore(today) -> 0
        date != null && date == today -> 1
        date != null && date == today.plusDays(1) -> 2
        date != null -> 3
        else -> 4
    }
}

private fun taskTimestampEpochMs(task: TaskDto): Long {
    val raw = task.createdAt?.takeIf { it.isNotBlank() }
        ?: task.updatedAt.takeIf { it.isNotBlank() }
        ?: return Long.MIN_VALUE
    runCatching { Instant.parse(raw.trim()).toEpochMilli() }.getOrNull()?.let { return it }
    runCatching { OffsetDateTime.parse(raw.trim()).toInstant().toEpochMilli() }.getOrNull()?.let { return it }
    return Long.MIN_VALUE
}

/**
 * Excludes done/archived tasks and orders by:
 * 1. Effective date bucket (Overdue, Today, Tomorrow, Later, No date)
 * 2. Own tasks before GitHub-synced ones
 * 3. Effective date ascending (nulls last)
 * 4. Planned time ascending (nulls last)
 * 5. Priority ascending (P1 before P4)
 * 6. Newest first (createdAt, falling back to updatedAt)
 */
fun orderTasks(
    tasks: List<TaskDto>,
    today: LocalDate,
    zone: ZoneId = BangkokZone,
): List<TaskDto> =
    tasks
        .filterNot(::isTaskClosed)
        .sortedWith(
            compareBy<TaskDto> { taskBucket(it, today, zone) }
                .thenBy { if (isTaskGitHubSynced(it)) 1 else 0 }
                .thenBy { taskEffectiveDate(it, zone) ?: LocalDate.MAX }
                .thenBy { it.plannedTime?.takeIf { t -> t.isNotBlank() } ?: "99:99" }
                .thenBy { it.priority.coerceIn(1, 4) }
                .thenByDescending { taskTimestampEpochMs(it) }
                .thenByDescending { it.createdAt ?: it.updatedAt }
                .thenBy { it.id },
        )

/**
 * Groups open tasks by `plannedDate` (falling back to `dueDate`) into:
 * Overdue, Today, Tomorrow, Later, and No date. Empty groups are omitted.
 */
fun groupTasksForTab(
    tasks: List<TaskDto>,
    today: LocalDate,
    zone: ZoneId = BangkokZone,
): List<TaskGroup> {
    val ordered = orderTasks(tasks, today, zone)
    val overdue = mutableListOf<TaskDto>()
    val dueToday = mutableListOf<TaskDto>()
    val tomorrow = mutableListOf<TaskDto>()
    val later = mutableListOf<TaskDto>()
    val noDate = mutableListOf<TaskDto>()
    val tomorrowDate = today.plusDays(1)

    ordered.forEach { task ->
        val date = taskEffectiveDate(task, zone)
        when {
            date != null && date.isBefore(today) -> overdue.add(task)
            date != null && date == today -> dueToday.add(task)
            date != null && date == tomorrowDate -> tomorrow.add(task)
            date != null -> later.add(task)
            else -> noDate.add(task)
        }
    }

    return buildList {
        if (overdue.isNotEmpty()) add(TaskGroup("Overdue", overdue, isOverdue = true))
        if (dueToday.isNotEmpty()) add(TaskGroup("Today", dueToday))
        if (tomorrow.isNotEmpty()) add(TaskGroup("Tomorrow", tomorrow))
        if (later.isNotEmpty()) add(TaskGroup("Later", later))
        if (noDate.isNotEmpty()) add(TaskGroup("No date", noDate))
    }
}

fun formatRelativeDateLabel(date: LocalDate, today: LocalDate): String {
    val diff = ChronoUnit.DAYS.between(today, date)
    return when {
        diff == -1L -> "yesterday"
        diff == 0L -> "today"
        diff == 1L -> "tomorrow"
        diff in 2L..6L -> date.format(WeekdayShortFormatter)
        else -> date.format(DateShortFormatter)
    }
}

/**
 * Builds the optional second line for a task row: e.g.
 * `"deadline Fri · 2 of 5 · repeats monthly"`.
 * Returns `null` when there is nothing worth displaying.
 */
fun buildTaskSecondLine(
    task: TaskDto,
    today: LocalDate,
    zone: ZoneId = BangkokZone,
): TaskSecondLine? {
    val parts = ArrayList<String>(4)
    val due = taskDeadlineDate(task, zone)
    val deadlinePast = due != null && due.isBefore(today)
    if (due != null) {
        parts.add("deadline ${formatRelativeDateLabel(due, today)}")
    }
    if (!task.plannedTime.isNullOrBlank()) {
        parts.add(task.plannedTime.trim())
    }
    if (task.items.isNotEmpty()) {
        val doneCount = task.items.count { it.done }
        parts.add("$doneCount of ${task.items.size}")
    }
    val repeat = task.repeat?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
    if (repeat != null) {
        parts.add("repeats $repeat")
    }
    if (parts.isEmpty()) return null
    return TaskSecondLine(
        text = parts.joinToString(" · "),
        isWarn = deadlinePast,
    )
}
