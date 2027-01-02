package com.fromsukong.everything.habits

import com.fromsukong.everything.data.HttpStatusException
import java.io.IOException
import java.text.NumberFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive

object HabitKind {
    const val NFC = "nfc"
    const val WORKOUT = "workout"
    const val SLEEP = "sleep"
    const val STEPS = "steps"
}

object HabitDayState {
    const val DONE = "done"
    const val MISSED = "missed"
    const val PENDING = "pending"
    const val UNKNOWN = "unknown"
    const val BEFORE = "before"
}

@Serializable
data class HabitDayDto(
    val date: String,
    val state: String,
)

@Serializable
data class HabitProgressDto(
    val id: String,
    val name: String,
    val kind: String,
    val params: JsonObject = JsonObject(emptyMap()),
    val perWeek: Int = 7,
    val today: String = HabitDayState.PENDING,
    val weekDone: Int = 0,
    val streak: Int = 0,
    val streakUnit: String = "day",
    val days: List<HabitDayDto> = emptyList(),
)

@Serializable
data class HabitsListResponse(
    val habits: List<HabitProgressDto> = emptyList(),
)

@Serializable
data class HabitResponse(
    val habit: HabitProgressDto,
)

@Serializable
data class PutHabitRequest(
    val name: String,
    val kind: String,
    val perWeek: Int,
    val params: JsonObject,
)

sealed interface HabitParams {
    data class Nfc(val tagIds: List<String>) : HabitParams
    data class Workout(val minMinutes: Int) : HabitParams
    data class Sleep(val minHours: Double, val bedBefore: String? = null) : HabitParams
    data class Steps(val minSteps: Int) : HabitParams

    fun toJsonObject(): JsonObject = when (this) {
        is Nfc -> buildJsonObject {
            put(
                "tagIds",
                buildJsonArray {
                    tagIds.forEach { add(JsonPrimitive(it)) }
                },
            )
        }
        is Workout -> buildJsonObject {
            put("minMinutes", JsonPrimitive(minMinutes))
        }
        is Sleep -> buildJsonObject {
            put("minHours", JsonPrimitive(minHours))
            put("bedBefore", bedBefore?.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
        }
        is Steps -> buildJsonObject {
            put("minSteps", JsonPrimitive(minSteps))
        }
    }

    val kind: String
        get() = when (this) {
            is Nfc -> HabitKind.NFC
            is Workout -> HabitKind.WORKOUT
            is Sleep -> HabitKind.SLEEP
            is Steps -> HabitKind.STEPS
        }
}

fun HabitProgressDto.parsedParams(): HabitParams = when (kind) {
    HabitKind.NFC -> {
        val raw = params["tagIds"] as? JsonArray
        val ids = raw?.mapNotNull { el ->
            (el as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        }.orEmpty()
        HabitParams.Nfc(ids)
    }
    HabitKind.WORKOUT -> {
        val mins = (params["minMinutes"] as? JsonPrimitive)?.intOrNull ?: 30
        HabitParams.Workout(mins)
    }
    HabitKind.SLEEP -> {
        val hours = (params["minHours"] as? JsonPrimitive)?.doubleOrNull ?: 7.5
        val bedBefore = (params["bedBefore"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        HabitParams.Sleep(hours, bedBefore)
    }
    HabitKind.STEPS -> {
        val steps = (params["minSteps"] as? JsonPrimitive)?.intOrNull ?: 8000
        HabitParams.Steps(steps)
    }
    else -> HabitParams.Nfc(emptyList())
}

fun habitKindLabel(kind: String): String = when (kind) {
    HabitKind.NFC -> "NFC tag"
    HabitKind.WORKOUT -> "Workout"
    HabitKind.SLEEP -> "Sleep"
    HabitKind.STEPS -> "Steps"
    else -> "Habit"
}

private val StepsFormatter: NumberFormat = NumberFormat.getIntegerInstance(Locale.US)

fun formatHabitHours(hours: Double): String =
    if (hours % 1.0 == 0.0) {
        hours.toInt().toString()
    } else {
        String.format(Locale.US, "%.1f", hours).trimEnd('0').trimEnd('.')
    }

fun formatHabitDetailLine(habit: HabitProgressDto): String = when (val p = habit.parsedParams()) {
    is HabitParams.Nfc -> when (p.tagIds.size) {
        0 -> "No tag linked"
        1 -> "1 tag linked"
        else -> "${p.tagIds.size} tags linked"
    }
    is HabitParams.Workout -> "At least ${p.minMinutes} min"
    is HabitParams.Sleep -> {
        val base = "At least ${formatHabitHours(p.minHours)} h"
        if (p.bedBefore != null) "$base, bed by ${p.bedBefore}" else base
    }
    is HabitParams.Steps -> "At least ${StepsFormatter.format(p.minSteps)} steps"
}

fun formatHabitTodayLabel(state: String): String = when (state) {
    HabitDayState.DONE -> "Done"
    HabitDayState.MISSED -> "Missed"
    HabitDayState.PENDING -> "Pending"
    HabitDayState.UNKNOWN -> "No data"
    HabitDayState.BEFORE -> "—"
    else -> "Pending"
}

fun formatHabitStreak(streak: Int, unit: String): String {
    if (streak <= 0) return "No streak yet"
    val cleanUnit = if (unit == "week") "week" else "day"
    return "$streak-$cleanUnit streak"
}

fun formatHabitWeekSummary(weekDone: Int, perWeek: Int): String =
    "$weekDone / $perWeek this week"

/**
 * Aligns days into [weekCount] Monday..Sunday rows ending with the week of the latest day.
 * Missing future slots in the last week are `null`.
 */
fun buildHabitWeeks(days: List<HabitDayDto>, weekCount: Int = 5): List<List<HabitDayDto?>> {
    if (days.isEmpty()) return emptyList()
    val byDate = days.associateBy { runCatching { LocalDate.parse(it.date) }.getOrNull() }
        .filterKeys { it != null }
        .mapKeys { it.key!! }
    if (byDate.isEmpty()) {
        return days.takeLast(weekCount * 7).chunked(7)
    }
    val latest = byDate.keys.max()
    val currentMonday = latest.minusDays((latest.dayOfWeek.value - DayOfWeek.MONDAY.value).toLong())
    val firstMonday = currentMonday.minusWeeks((weekCount - 1).toLong())
    return (0 until weekCount).map { w ->
        val weekStart = firstMonday.plusWeeks(w.toLong())
        (0 until 7).map { d ->
            val date = weekStart.plusDays(d.toLong())
            if (date.isAfter(latest)) null else byDate[date]
        }
    }
}

fun habitsErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isAuthError -> "Server token needs health access. Check Settings."
        err.isNotFound -> "Update the server to use habits"
        err.code == 400 -> "Check the habit details and try again."
        err.code >= 500 -> "Server had a problem. Try again in a moment."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Couldn't reach the server. Check your connection and try again."
    else -> "Could not load habits. Try again."
}

fun withAddedTagId(habit: HabitProgressDto, tagId: String): PutHabitRequest? {
    val clean = normalizeTagId(tagId)
    if (!isValidTagId(clean)) return null
    val current = (habit.parsedParams() as? HabitParams.Nfc)?.tagIds.orEmpty()
    val next = LinkedHashSet<String>()
    current.forEach { existing ->
        val norm = existing.trim().lowercase(Locale.US)
        if (norm.isNotEmpty()) next.add(norm)
    }
    next.add(clean)
    return PutHabitRequest(
        name = habit.name,
        kind = HabitKind.NFC,
        perWeek = habit.perWeek.coerceIn(1, 7),
        params = HabitParams.Nfc(next.toList()).toJsonObject(),
    )
}

fun validateBedBefore(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null
    val match = Regex("^([01]\\d|2[0-3]):([0-5]\\d)$").matchEntire(trimmed) ?: return null
    return "${match.groupValues[1]}:${match.groupValues[2]}"
}
