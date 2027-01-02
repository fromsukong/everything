package com.fromsukong.everything.goals

import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.periods.formatDaysLeft
import com.fromsukong.everything.periods.formatPeriodEndDate
import com.fromsukong.everything.periods.isDateOverdue
import com.fromsukong.everything.periods.nextQuarterOf
import com.fromsukong.everything.profile.LifePeriodsDto
import java.time.LocalDate

enum class GoalBucket {
    PAST_DUE,
    THIS_QUARTER,
    NEXT_QUARTER,
    LATER,
    NO_DATE,
}

data class GoalGroup(
    val bucket: GoalBucket,
    val title: String,
    val trailing: String? = null,
    val goals: List<GoalDto>,
)

/** Returns `(onTrackCount, totalActiveCount)` across active goals. */
fun onTrackSummary(goals: List<GoalDto>): Pair<Int, Int> {
    val active = goals.filter { it.status == GoalStatus.ACTIVE }
    val onTrack = active.count { it.progress.pace == GoalPace.ON_TRACK }
    return onTrack to active.size
}

/**
 * Groups active goals by target date relative to the owner's personal quarters.
 * Empty groups are omitted. Goals without a birth date group into Past due, Later, or No date.
 */
fun groupActiveGoals(
    goals: List<GoalDto>,
    periods: LifePeriodsDto?,
    today: LocalDate,
): List<GoalGroup> {
    val active = goals.filter { it.status == GoalStatus.ACTIVE }
    if (active.isEmpty()) return emptyList()

    val curEnd = parseIsoDateOrNull(periods?.current?.end)
    val nextQ = nextQuarterOf(periods)
    val nextEnd = parseIsoDateOrNull(nextQ?.end)

    val byBucket = active.groupBy { goal ->
        val target = parseIsoDateOrNull(goal.targetDate)
        when {
            target == null -> GoalBucket.NO_DATE
            target.isBefore(today) -> GoalBucket.PAST_DUE
            curEnd != null && !target.isAfter(curEnd) -> GoalBucket.THIS_QUARTER
            nextEnd != null && !target.isAfter(nextEnd) -> GoalBucket.NEXT_QUARTER
            else -> GoalBucket.LATER
        }
    }

    val comparator = compareBy<GoalDto>(
        { parseIsoDateOrNull(it.targetDate) ?: LocalDate.MAX },
        { it.title.lowercase() },
    )

    return GoalBucket.entries.mapNotNull { bucket ->
        val items = byBucket[bucket]?.sortedWith(comparator).orEmpty()
        if (items.isEmpty()) return@mapNotNull null
        val (title, trailing) = when (bucket) {
            GoalBucket.PAST_DUE -> "Past due" to null
            GoalBucket.THIS_QUARTER -> {
                val pTitle = if (periods != null) {
                    "This quarter · age ${periods.age} Q${periods.current.number}"
                } else {
                    "This quarter"
                }
                pTitle to formatDaysLeft(periods?.current?.end, today)
            }
            GoalBucket.NEXT_QUARTER -> {
                val nextLabel = nextQ?.let { "age ${it.age} Q${it.number}" }
                "Next quarter" to nextLabel
            }
            GoalBucket.LATER -> "Later" to null
            GoalBucket.NO_DATE -> "No date" to null
        }
        GoalGroup(bucket = bucket, title = title, trailing = trailing, goals = items)
    }
}

data class PurposeGoalSplit(
    val thisYearGroups: List<GoalGroup>,
    val longTermGoals: List<GoalDto>,
)

/**
 * Splits active goals into:
 * - **This year**: goals with a target date on or before the end of the current personal year
 *   (or Dec 31 of the current calendar year when no birth date is configured), grouped by quarter.
 * - **Long term**: goals with a target date after that boundary, or with no target date.
 */
fun splitGoalsThisYearAndLongTerm(
    goals: List<GoalDto>,
    periods: LifePeriodsDto?,
    today: LocalDate,
): PurposeGoalSplit {
    val active = goals.filter { it.status == GoalStatus.ACTIVE }
    if (active.isEmpty()) return PurposeGoalSplit(emptyList(), emptyList())

    val yearEnd = parseIsoDateOrNull(periods?.year?.end)
        ?: LocalDate.of(today.year, 12, 31)

    val thisYear = mutableListOf<GoalDto>()
    val longTerm = mutableListOf<GoalDto>()
    for (goal in active) {
        val target = parseIsoDateOrNull(goal.targetDate)
        if (target != null && !target.isAfter(yearEnd)) {
            thisYear.add(goal)
        } else {
            longTerm.add(goal)
        }
    }

    val comparator = compareBy<GoalDto>(
        { parseIsoDateOrNull(it.targetDate) ?: LocalDate.MAX },
        { it.title.lowercase() },
    )
    return PurposeGoalSplit(
        thisYearGroups = groupActiveGoals(thisYear, periods, today),
        longTermGoals = longTerm.sortedWith(comparator),
    )
}

fun formatStepDueDate(dueDate: String?, today: LocalDate): String? {
    val clean = dueDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return formatPeriodEndDate(clean, today.year)
}

fun isStepOverdue(step: GoalStepDto, today: LocalDate): Boolean =
    !step.done && isDateOverdue(step.dueDate, today)
