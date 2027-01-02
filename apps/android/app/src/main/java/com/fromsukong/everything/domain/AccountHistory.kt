package com.fromsukong.everything.domain

import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalStatus
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private val HistoryMonthYearFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("MMM yyyy", Locale.US)

enum class HistoryEntryKind {
    GOAL,
    PROJECT,
}

data class AccountHistoryEntry(
    val id: String,
    val title: String,
    val kind: HistoryEntryKind,
    val statusLabel: String,
    val sortDate: String,
    val displayDate: String,
)

private fun extractIsoDay(raw: String?): String {
    val clean = raw?.trim()?.take(10)?.takeIf { it.length == 10 } ?: return ""
    return if (runCatching { LocalDate.parse(clean) }.isSuccess) clean else ""
}

private fun formatHistoryDate(isoDay: String): String {
    if (isoDay.isEmpty()) return ""
    val parsed = runCatching { LocalDate.parse(isoDay) }.getOrNull() ?: return isoDay
    return parsed.format(HistoryMonthYearFormatter)
}

/**
 * Builds the owner's History list from completed goals and done/archived PARA projects,
 * sorted newest first. Returns an empty list when nothing qualifies.
 */
fun buildAccountHistory(
    goals: List<GoalDto>,
    paraItems: List<ParaItemDto>,
): List<AccountHistoryEntry> {
    val goalEntries = goals
        .filter { it.status == GoalStatus.DONE }
        .map { goal ->
            val date = extractIsoDay(goal.targetDate).ifEmpty { extractIsoDay(goal.startDate) }
            AccountHistoryEntry(
                id = "goal:${goal.id}",
                title = goal.title,
                kind = HistoryEntryKind.GOAL,
                statusLabel = "Goal · Done",
                sortDate = date,
                displayDate = formatHistoryDate(date),
            )
        }

    val projectEntries = paraItems
        .filter { item ->
            item.type.equals("project", ignoreCase = true) &&
                (item.status.equals("done", ignoreCase = true) || item.status.equals("archived", ignoreCase = true))
        }
        .map { project ->
            val date = extractIsoDay(project.lastActivityAt)
                .ifEmpty { extractIsoDay(project.updatedAt) }
                .ifEmpty { extractIsoDay(project.createdAt) }
            val statusLabel = if (project.status.equals("archived", ignoreCase = true)) {
                "Project · Archived"
            } else {
                "Project · Done"
            }
            AccountHistoryEntry(
                id = "project:${project.id}",
                title = project.title,
                kind = HistoryEntryKind.PROJECT,
                statusLabel = statusLabel,
                sortDate = date,
                displayDate = formatHistoryDate(date),
            )
        }

    return (goalEntries + projectEntries).sortedWith(
        compareByDescending<AccountHistoryEntry> { it.sortDate }
            .thenBy { it.title.lowercase(Locale.US) },
    )
}
