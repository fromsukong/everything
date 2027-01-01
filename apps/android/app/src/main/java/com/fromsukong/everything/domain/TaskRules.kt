package com.fromsukong.everything.domain

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.TaskDto
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.util.Locale

data class TaskGroup(
    val title: String,
    val tasks: List<TaskDto>,
    val isOverdue: Boolean = false,
)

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

fun isTaskGitHubSynced(task: TaskDto): Boolean =
    task.externalSource?.trim()?.equals("github", ignoreCase = true) == true

fun isTaskClosed(task: TaskDto): Boolean {
    val status = task.status.trim().lowercase(Locale.US)
    return status == "done" || status == "archived"
}

fun isTaskOverdue(task: TaskDto, today: LocalDate, zone: ZoneId = BangkokZone): Boolean {
    val due = parseTaskDueDate(task.dueDate, zone) ?: return false
    return due.isBefore(today)
}

fun isTaskDueToday(task: TaskDto, today: LocalDate, zone: ZoneId = BangkokZone): Boolean {
    val due = parseTaskDueDate(task.dueDate, zone) ?: return false
    return due == today
}

fun filterTasksBySpace(tasks: List<TaskDto>, selectedSpaceId: String?): List<TaskDto> {
    val space = selectedSpaceId?.trim()?.takeIf { it.isNotEmpty() } ?: return tasks
    return tasks.filter { it.paraItemId == space }
}

private fun taskBucket(task: TaskDto, today: LocalDate, zone: ZoneId): Int {
    val due = parseTaskDueDate(task.dueDate, zone)
    val status = task.status.trim().lowercase(Locale.US)
    return when {
        due != null && due.isBefore(today) -> 0
        due != null && due == today -> 1
        status == "doing" -> 2
        else -> 3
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
 * 1. Overdue
 * 2. Due today
 * 3. Doing
 * 4. Own tasks before GitHub-synced ones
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
                .thenBy { it.priority.coerceIn(1, 4) }
                .thenByDescending { taskTimestampEpochMs(it) }
                .thenByDescending { it.createdAt ?: it.updatedAt }
                .thenBy { it.id },
        )

/**
 * Groups open tasks into Overdue, Today, Next, and Inbox. Empty groups are omitted.
 */
fun groupTasksForTab(
    tasks: List<TaskDto>,
    today: LocalDate,
    zone: ZoneId = BangkokZone,
): List<TaskGroup> {
    val ordered = orderTasks(tasks, today, zone)
    val overdue = mutableListOf<TaskDto>()
    val dueToday = mutableListOf<TaskDto>()
    val next = mutableListOf<TaskDto>()
    val inbox = mutableListOf<TaskDto>()

    ordered.forEach { task ->
        val due = parseTaskDueDate(task.dueDate, zone)
        val status = task.status.trim().lowercase(Locale.US)
        when {
            due != null && due.isBefore(today) -> overdue.add(task)
            due != null && due == today -> dueToday.add(task)
            status == "doing" && due == null -> dueToday.add(task)
            status == "inbox" -> inbox.add(task)
            else -> next.add(task)
        }
    }

    return buildList {
        if (overdue.isNotEmpty()) add(TaskGroup("Overdue", overdue, isOverdue = true))
        if (dueToday.isNotEmpty()) add(TaskGroup("Today", dueToday))
        if (next.isNotEmpty()) add(TaskGroup("Next", next))
        if (inbox.isNotEmpty()) add(TaskGroup("Inbox", inbox))
    }
}
