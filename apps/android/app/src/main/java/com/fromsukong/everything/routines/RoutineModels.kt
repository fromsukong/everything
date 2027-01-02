package com.fromsukong.everything.routines

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.para.ParaColorSwatches
import com.fromsukong.everything.para.normalizeHexColor
import com.fromsukong.everything.para.parseParaColorOrNull
import java.io.IOException
import java.util.Locale
import kotlinx.serialization.Serializable

const val ROUTINE_MAX_TITLE_CHARS = 60
const val ROUTINE_DAY_MINUTES = 24 * 60

val RoutineWeekdayLabels: List<Pair<Int, String>> = listOf(
    1 to "Mon",
    2 to "Tue",
    3 to "Wed",
    4 to "Thu",
    5 to "Fri",
    6 to "Sat",
    7 to "Sun",
)

val DefaultRoutineColorHex: String = ParaColorSwatches.first().hex

@Serializable
data class RoutineDto(
    val id: String,
    val title: String,
    val color: String,
    val days: List<Int>,
    val startTime: String,
    val endTime: String,
) {
    override fun toString(): String =
        "RoutineDto(id=$id, title=<redacted>, color=$color, days=$days, startTime=$startTime, endTime=$endTime)"
}

@Serializable
data class RoutinesListResponseDto(
    val routines: List<RoutineDto> = emptyList(),
)

@Serializable
data class RoutineResponseDto(
    val routine: RoutineDto,
)

@Serializable
data class PutRoutineRequest(
    val title: String,
    val color: String,
    val days: List<Int>,
    val startTime: String,
    val endTime: String,
) {
    override fun toString(): String =
        "PutRoutineRequest(title=<redacted>, color=$color, days=$days, startTime=$startTime, endTime=$endTime)"
}

data class RoutineBand(
    val routineId: String,
    val title: String,
    val colorHex: String,
    val startMinute: Int,
    val endMinute: Int,
    val isContinuation: Boolean = false,
) {
    val durationMinutes: Int get() = endMinute - startMinute
}

/** Parses `"HH:MM"` (`00:00`..`23:59`) into minutes since midnight. */
fun parseRoutineStartMinutes(raw: String): Int? {
    val trimmed = raw.trim()
    if (trimmed.length != 5 || trimmed[2] != ':') return null
    val hour = trimmed.substring(0, 2).toIntOrNull() ?: return null
    val minute = trimmed.substring(3, 5).toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/** Parses `"HH:MM"` (`00:00`..`23:59`) or `"24:00"` into minutes since midnight. */
fun parseRoutineEndMinutes(raw: String): Int? {
    val trimmed = raw.trim()
    if (trimmed == "24:00") return ROUTINE_DAY_MINUTES
    return parseRoutineStartMinutes(trimmed)
}

fun formatRoutineTime(totalMinutes: Int, allow24: Boolean = false): String {
    val max = if (allow24) ROUTINE_DAY_MINUTES else ROUTINE_DAY_MINUTES - 1
    val clamped = totalMinutes.coerceIn(0, max)
    return if (allow24 && clamped == ROUTINE_DAY_MINUTES) {
        "24:00"
    } else {
        String.format(Locale.US, "%02d:%02d", clamped / 60, clamped % 60)
    }
}

fun routineCrossesMidnight(startTime: String, endTime: String): Boolean {
    val start = parseRoutineStartMinutes(startTime) ?: return false
    val end = parseRoutineEndMinutes(endTime) ?: return false
    return end in 1 until start
}

fun routineColorArgbOrNull(hex: String?): Int? = parseParaColorOrNull(hex)

fun normalizeRoutineColorHex(raw: String?): String =
    normalizeHexColor(raw) ?: DefaultRoutineColorHex

fun formatRoutineDaysSummary(days: List<Int>): String {
    val clean = days.filter { it in 1..7 }.distinct().sorted()
    if (clean.isEmpty()) return "No days"
    if (clean == listOf(1, 2, 3, 4, 5, 6, 7)) return "Every day"
    if (clean == listOf(1, 2, 3, 4, 5)) return "Weekdays"
    if (clean == listOf(6, 7)) return "Weekends"
    return clean.mapNotNull { d -> RoutineWeekdayLabels.firstOrNull { it.first == d }?.second }
        .joinToString(", ")
}

fun validateRoutineDraft(
    title: String,
    colorHex: String,
    days: Collection<Int>,
    startTime: String,
    endTime: String,
): String? {
    val cleanTitle = title.trim()
    if (cleanTitle.isEmpty()) return "Enter a title."
    if (cleanTitle.length > ROUTINE_MAX_TITLE_CHARS) return "Title is too long (max $ROUTINE_MAX_TITLE_CHARS)."
    if (cleanTitle.any { it.isISOControl() }) return "Title contains invalid characters."
    if (normalizeHexColor(colorHex) == null) return "Choose a colour."
    val cleanDays = days.filter { it in 1..7 }.distinct()
    if (cleanDays.isEmpty()) return "Pick at least one weekday."
    val startMin = parseRoutineStartMinutes(startTime) ?: return "Choose a valid start time."
    val endMin = parseRoutineEndMinutes(endTime) ?: return "Choose a valid end time."
    if (startMin == endMin) return "End time must differ from start time."
    return null
}

/**
 * Computes the soft background bands to render on [dayOfWeek] (1 = Monday .. 7 = Sunday).
 * A routine crossing midnight (`end < start` and `end > 0`) appears on both its start day
 * (`[start, 1440]`) and the following day (`[0, end]`).
 * A routine ending at `24:00` ends at midnight and does not spill onto the next day.
 */
fun routineBandsForDay(
    routines: List<RoutineDto>,
    dayOfWeek: Int,
): List<RoutineBand> {
    if (dayOfWeek !in 1..7 || routines.isEmpty()) return emptyList()
    val prevDay = if (dayOfWeek == 1) 7 else dayOfWeek - 1
    val bands = mutableListOf<RoutineBand>()

    for (routine in routines) {
        val startMin = parseRoutineStartMinutes(routine.startTime) ?: continue
        val endMin = parseRoutineEndMinutes(routine.endTime) ?: continue
        if (startMin == endMin) continue
        val daysSet = routine.days.filter { it in 1..7 }.toSet()
        if (daysSet.isEmpty()) continue
        val safeColor = normalizeRoutineColorHex(routine.color)

        if (endMin > startMin) {
            if (dayOfWeek in daysSet) {
                bands.add(
                    RoutineBand(
                        routineId = routine.id,
                        title = routine.title,
                        colorHex = safeColor,
                        startMinute = startMin,
                        endMinute = endMin,
                        isContinuation = false,
                    ),
                )
            }
        } else {
            // Crosses midnight (e.g. 22:00 -> 06:00). `23:30 -> 00:00` only occupies the start day.
            if (prevDay in daysSet && endMin > 0) {
                bands.add(
                    RoutineBand(
                        routineId = routine.id,
                        title = routine.title,
                        colorHex = safeColor,
                        startMinute = 0,
                        endMinute = endMin,
                        isContinuation = true,
                    ),
                )
            }
            if (dayOfWeek in daysSet) {
                bands.add(
                    RoutineBand(
                        routineId = routine.id,
                        title = routine.title,
                        colorHex = safeColor,
                        startMinute = startMin,
                        endMinute = ROUTINE_DAY_MINUTES,
                        isContinuation = false,
                    ),
                )
            }
        }
    }

    return bands.sortedWith(
        compareBy<RoutineBand> { it.startMinute }
            .thenBy { it.endMinute }
            .thenBy { it.routineId },
    )
}

fun routineErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isNotFound -> "Update the server to use routines."
        err.isAuthError -> "Check server token access for routines."
        err.code == 400 -> "Check the routine details and try again."
        err.code >= 500 -> "Server had a problem. Try again."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Can't reach server."
    else -> "Could not load routines."
}
