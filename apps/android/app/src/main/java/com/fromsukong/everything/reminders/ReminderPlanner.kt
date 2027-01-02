package com.fromsukong.everything.reminders

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.isTaskClosed
import com.fromsukong.everything.domain.isTaskGitHubSynced
import com.fromsukong.everything.domain.parseBkkDateTime
import com.fromsukong.everything.domain.taskDeadlineDate
import com.fromsukong.everything.domain.taskPlannedDate
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.util.Locale
import kotlinx.serialization.Serializable

const val DEFAULT_PLAN_REMINDER_HOUR = 20
const val DEFAULT_PLAN_REMINDER_MINUTE = 0
const val DEADLINE_REMINDER_HOUR = 8
const val DEADLINE_REMINDER_MINUTE = 0
const val BLOCK_END_HORIZON_DAYS = 7L

/** How long after its time an already scheduled alarm is kept when Android delivers it late. */
const val LATE_ALARM_GRACE_MS = 12 * 60 * 60 * 1000L

@Serializable
enum class ReminderKind {
    PLAN,
    DEADLINE,
    BLOCK_END,
}

@Serializable
data class PlannedAlarm(
    val key: String,
    val taskId: String,
    val kind: ReminderKind,
    val triggerAtMs: Long,
    val targetDate: String,
    val targetTime: String,
)

/**
 * Pure alarm planner for task reminders:
 * - Open, non-GitHub tasks with `notify == true` and `plannedDate` trigger at
 *   `plannedTime` (default 20:00 in [zone]).
 * - Open, non-GitHub tasks with `dueDate` trigger at 08:00 on the deadline date in [zone].
 * - Blocks linked to an open, non-GitHub task trigger at the block's end time (`BLOCK_END`)
 *   when ending within the next [BLOCK_END_HORIZON_DAYS] days.
 * - Never schedules new alarms in the past (`triggerAtMs <= nowMs`). An alarm already in
 *   [scheduledKeys] that has not fired yet is kept for [LATE_ALARM_GRACE_MS], so a sync
 *   between its time and its late delivery does not cancel it.
 * - Never schedules duplicates for the same `(taskId, kind, date, time)` key or for keys
 *   already present in [deliveredKeys].
 */
fun planReminders(
    tasks: List<TaskDto>,
    nowMs: Long,
    deliveredKeys: Set<String> = emptySet(),
    zone: ZoneId = BangkokZone,
    scheduledKeys: Set<String> = emptySet(),
    blocks: List<PlanBlockDto> = emptyList(),
): List<PlannedAlarm> {
    val planned = LinkedHashMap<String, PlannedAlarm>()
    val openTasksById = LinkedHashMap<String, TaskDto>()

    fun isDue(key: String, triggerAtMs: Long): Boolean =
        key !in deliveredKeys &&
            !planned.containsKey(key) &&
            (triggerAtMs > nowMs || (key in scheduledKeys && nowMs - triggerAtMs <= LATE_ALARM_GRACE_MS))

    for (task in tasks) {
        if (isTaskClosed(task) || isTaskGitHubSynced(task)) continue
        openTasksById.putIfAbsent(task.id, task)

        if (task.notify) {
            val planDate = taskPlannedDate(task, zone)
            if (planDate != null) {
                val planTime = parseReminderTime(task.plannedTime)
                    ?: LocalTime.of(DEFAULT_PLAN_REMINDER_HOUR, DEFAULT_PLAN_REMINDER_MINUTE)
                val triggerAtMs = planDate.atTime(planTime).atZone(zone).toInstant().toEpochMilli()
                val timeStr = formatHhMm(planTime)
                val dateStr = planDate.toString()
                val key = reminderKey(task.id, ReminderKind.PLAN, dateStr, timeStr)
                if (isDue(key, triggerAtMs)) {
                    planned[key] = PlannedAlarm(
                        key = key,
                        taskId = task.id,
                        kind = ReminderKind.PLAN,
                        triggerAtMs = triggerAtMs,
                        targetDate = dateStr,
                        targetTime = timeStr,
                    )
                }
            }
        }

        val deadlineDate = taskDeadlineDate(task, zone)
        if (deadlineDate != null) {
            val deadlineTime = LocalTime.of(DEADLINE_REMINDER_HOUR, DEADLINE_REMINDER_MINUTE)
            val triggerAtMs = deadlineDate.atTime(deadlineTime).atZone(zone).toInstant().toEpochMilli()
            val timeStr = formatHhMm(deadlineTime)
            val dateStr = deadlineDate.toString()
            val key = reminderKey(task.id, ReminderKind.DEADLINE, dateStr, timeStr)
            if (isDue(key, triggerAtMs)) {
                planned[key] = PlannedAlarm(
                    key = key,
                    taskId = task.id,
                    kind = ReminderKind.DEADLINE,
                    triggerAtMs = triggerAtMs,
                    targetDate = dateStr,
                    targetTime = timeStr,
                )
            }
        }
    }

    val horizonMs = nowMs + Duration.ofDays(BLOCK_END_HORIZON_DAYS).toMillis()
    for (block in blocks) {
        val taskId = block.taskId?.trim()?.takeIf { it.isNotEmpty() } ?: continue
        if (!openTasksById.containsKey(taskId)) continue
        val endDt = parseBkkDateTime(block.endIso)?.withZoneSameInstant(zone) ?: continue
        val triggerAtMs = endDt.toInstant().toEpochMilli()
        if (triggerAtMs > horizonMs) continue
        val dateStr = endDt.toLocalDate().toString()
        val timeStr = formatHhMm(endDt.toLocalTime())
        val key = reminderKey(taskId, ReminderKind.BLOCK_END, dateStr, timeStr)
        if (isDue(key, triggerAtMs)) {
            planned[key] = PlannedAlarm(
                key = key,
                taskId = taskId,
                kind = ReminderKind.BLOCK_END,
                triggerAtMs = triggerAtMs,
                targetDate = dateStr,
                targetTime = timeStr,
            )
        }
    }

    return planned.values.sortedWith(compareBy<PlannedAlarm> { it.triggerAtMs }.thenBy { it.key })
}

fun reminderKey(
    taskId: String,
    kind: ReminderKind,
    targetDate: String,
    targetTime: String,
): String = "$taskId|${kind.name}|$targetDate|$targetTime"

fun parseReminderTime(raw: String?): LocalTime? {
    val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val match = Regex("""^(\d{1,2}):(\d{2})$""").matchEntire(trimmed) ?: return null
    val hour = match.groupValues[1].toIntOrNull() ?: return null
    val minute = match.groupValues[2].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return LocalTime.of(hour, minute)
}

fun formatHhMm(time: LocalTime): String = String.format(Locale.US, "%02d:%02d", time.hour, time.minute)

fun isTodayInZone(dateStr: String, nowMs: Long, zone: ZoneId = BangkokZone): Boolean {
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    return dateStr == today.toString()
}
