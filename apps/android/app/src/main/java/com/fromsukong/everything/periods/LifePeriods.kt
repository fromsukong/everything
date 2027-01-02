package com.fromsukong.everything.periods

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.domain.parseIsoDateOrNull
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.UpcomingQuarterDto
import java.io.IOException
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Tri-state date field update matching server semantics: missing keeps, explicit null clears, string sets. */
sealed interface DatePatch {
    data object Keep : DatePatch
    data object Clear : DatePatch
    data class Set(val date: String) : DatePatch

    companion object {
        fun diff(initial: String?, current: String?): DatePatch {
            val cleanInitial = initial?.trim()?.takeIf { it.isNotEmpty() }
            val cleanCurrent = current?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                cleanInitial == cleanCurrent -> Keep
                cleanCurrent == null -> Clear
                else -> Set(cleanCurrent)
            }
        }
    }
}

enum class ByWhenOption {
    THIS_QUARTER,
    NEXT_QUARTER,
    THIS_YEAR,
    PICK_DATE,
    NO_DATE,
}

data class PeriodSelection(
    val startDate: String?,
    val targetDate: String?,
)

private val ShortDayMonthFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM", Locale.US)

private val ShortDayMonthYearFormatter: DateTimeFormatter =
    DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

fun formatPeriodEndDate(iso: String, referenceYear: Int): String {
    val parsed = parseIsoDateOrNull(iso) ?: return iso
    return if (parsed.year == referenceYear) {
        parsed.format(ShortDayMonthFormatter)
    } else {
        parsed.format(ShortDayMonthYearFormatter)
    }
}

fun formatPeriodRange(startIso: String?, targetIso: String?, referenceYear: Int): String? {
    val start = parseIsoDateOrNull(startIso)
    val target = parseIsoDateOrNull(targetIso)
    return when {
        start != null && target != null -> {
            val startText = if (start.year == target.year) {
                start.format(ShortDayMonthFormatter)
            } else {
                start.format(ShortDayMonthYearFormatter)
            }
            val endText = formatPeriodEndDate(target.toString(), referenceYear)
            "$startText – $endText"
        }
        target != null -> "Until ${formatPeriodEndDate(target.toString(), referenceYear)}"
        start != null -> "From ${formatPeriodEndDate(start.toString(), referenceYear)}"
        else -> null
    }
}

/** Returns the quarter immediately after [periods.current], if present in [periods.upcoming]. */
fun nextQuarterOf(periods: LifePeriodsDto?): UpcomingQuarterDto? {
    if (periods == null) return null
    return periods.upcoming.firstOrNull { it.start > periods.current.end }
}

/** Computes the days remaining label relative to [today], e.g. "14 days left", "Due today", "3d overdue". */
fun formatDaysLeft(targetIso: String?, today: LocalDate): String? {
    val target = parseIsoDateOrNull(targetIso) ?: return null
    val days = ChronoUnit.DAYS.between(today, target)
    return when {
        days > 1L -> "$days days left"
        days == 1L -> "1 day left"
        days == 0L -> "Due today"
        days == -1L -> "1d overdue"
        else -> "${-days}d overdue"
    }
}

fun isDateOverdue(targetIso: String?, today: LocalDate): Boolean {
    val target = parseIsoDateOrNull(targetIso) ?: return false
    return target.isBefore(today)
}

/** Applies a [ByWhenOption] to existing dates. Next quarter also sets startDate to that quarter's start. */
fun applyByWhenOption(
    option: ByWhenOption,
    currentStartDate: String?,
    periods: LifePeriodsDto?,
    today: LocalDate,
): PeriodSelection {
    val cleanStart = currentStartDate?.trim()?.takeIf { it.isNotEmpty() }
    return when (option) {
        ByWhenOption.THIS_QUARTER -> {
            val current = periods?.current ?: return PeriodSelection(cleanStart, null)
            val nextStart = when {
                cleanStart != null && cleanStart <= current.end -> cleanStart
                today.toString() <= current.end -> today.toString()
                else -> current.start
            }
            PeriodSelection(startDate = nextStart, targetDate = current.end)
        }
        ByWhenOption.NEXT_QUARTER -> {
            val next = nextQuarterOf(periods) ?: return PeriodSelection(cleanStart, null)
            PeriodSelection(startDate = next.start, targetDate = next.end)
        }
        ByWhenOption.THIS_YEAR -> {
            val year = periods?.year ?: return PeriodSelection(cleanStart, null)
            val nextStart = when {
                cleanStart != null && cleanStart <= year.end -> cleanStart
                today.toString() <= year.end -> today.toString()
                else -> year.start
            }
            PeriodSelection(startDate = nextStart, targetDate = year.end)
        }
        ByWhenOption.NO_DATE -> PeriodSelection(startDate = cleanStart, targetDate = null)
        ByWhenOption.PICK_DATE -> PeriodSelection(startDate = cleanStart, targetDate = null)
    }
}

/** Infers the highlighted [ByWhenOption] from stored dates and personal year periods. */
fun detectByWhenOption(
    startDate: String?,
    targetDate: String?,
    periods: LifePeriodsDto?,
): ByWhenOption {
    val cleanTarget = targetDate?.trim()?.takeIf { it.isNotEmpty() } ?: return ByWhenOption.NO_DATE
    val cleanStart = startDate?.trim()?.takeIf { it.isNotEmpty() }
    if (periods != null) {
        if (cleanTarget == periods.current.end) return ByWhenOption.THIS_QUARTER
        val next = nextQuarterOf(periods)
        if (next != null && cleanTarget == next.end && cleanStart == next.start) {
            return ByWhenOption.NEXT_QUARTER
        }
        if (cleanTarget == periods.year.end) return ByWhenOption.THIS_YEAR
        if (next != null && cleanTarget == next.end) return ByWhenOption.NEXT_QUARTER
    }
    return ByWhenOption.PICK_DATE
}

data class ProjectPeriodSummary(
    val rangeLabel: String,
    val daysLeftLabel: String?,
    val overdue: Boolean,
    val elapsedFraction: Float?,
)

fun computeProjectPeriodSummary(
    startIso: String?,
    targetIso: String?,
    today: LocalDate,
): ProjectPeriodSummary? {
    val range = formatPeriodRange(startIso, targetIso, today.year) ?: return null
    val start = parseIsoDateOrNull(startIso)
    val target = parseIsoDateOrNull(targetIso)
    val fraction = if (start != null && target != null && !target.isBefore(start)) {
        val total = ChronoUnit.DAYS.between(start, target).coerceAtLeast(1L)
        val elapsed = ChronoUnit.DAYS.between(start, today).coerceIn(0L, total)
        elapsed.toFloat() / total.toFloat()
    } else {
        null
    }
    return ProjectPeriodSummary(
        rangeLabel = range,
        daysLeftLabel = formatDaysLeft(targetIso, today),
        overdue = isDateOverdue(targetIso, today),
        elapsedFraction = fraction,
    )
}

const val PARA_EDIT_FORBIDDEN_MESSAGE = "This phone is not allowed to edit projects yet"

fun paraPeriodErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.code == 403 -> PARA_EDIT_FORBIDDEN_MESSAGE
        err.code == 401 -> "Server token needs access for projects. Check Settings."
        err.code == 400 -> "Check the project details and try again."
        err.code >= 500 -> "Server had a problem. Try again in a moment."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Couldn't reach the server. Check your connection and try again."
    else -> "Could not save project changes. Try again."
}
