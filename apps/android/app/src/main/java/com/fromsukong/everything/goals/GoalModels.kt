package com.fromsukong.everything.goals

import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.formatWeightKg
import com.fromsukong.everything.money.formatBaht
import com.fromsukong.everything.money.formatStatementDate
import com.fromsukong.everything.periods.DatePatch
import java.io.IOException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull

object GoalStatus {
    const val ACTIVE = "active"
    const val DONE = "done"
    const val DROPPED = "dropped"
}

object GoalPace {
    const val ON_TRACK = "on_track"
    const val BEHIND = "behind"
    const val OVER = "over"
    const val NO_DATA = "no_data"
}

object GoalMeasureKind {
    const val NONE = "none"
    const val WEIGHT = "weight"
    const val SAVE = "save"
    const val SPEND = "spend"
    const val HABIT = "habit"
    const val CAREER = "career"
}

@Serializable
data class GoalStepDto(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val dueDate: String? = null,
)

data class GoalStepWrite(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val dueDatePatch: DatePatch = DatePatch.Keep,
)

@Serializable
data class GoalProgressDto(
    val percent: Int? = null,
    val current: Double? = null,
    val target: Double? = null,
    val start: Double? = null,
    val pace: String = GoalPace.NO_DATA,
    val asOf: String? = null,
    val weekDone: Int? = null,
    val perWeek: Int? = null,
    val streak: Int? = null,
    val streakUnit: String? = null,
)

@Serializable
data class GoalDto(
    val id: String,
    val title: String,
    val note: String? = null,
    val areaId: String? = null,
    val startDate: String = "",
    val targetDate: String? = null,
    val measure: JsonObject = buildJsonObject { put("kind", JsonPrimitive(GoalMeasureKind.NONE)) },
    val steps: List<GoalStepDto> = emptyList(),
    val status: String = GoalStatus.ACTIVE,
    val progress: GoalProgressDto = GoalProgressDto(),
)

@Serializable
data class GoalsListResponse(
    val goals: List<GoalDto> = emptyList(),
)

data class PutGoalRequest(
    val title: String,
    val note: String? = null,
    val areaId: String? = null,
    val startDate: String? = null,
    val targetDate: String? = null,
    val measure: JsonObject,
    val steps: List<GoalStepDto> = emptyList(),
    val stepWrites: List<GoalStepWrite>? = null,
)

/**
 * Encodes a goal PUT body with explicit tri-state step due dates:
 * - [DatePatch.Keep] omits `dueDate` so the server preserves its stored date.
 * - [DatePatch.Clear] emits `"dueDate": null` to clear the stored date.
 * - [DatePatch.Set] emits `"dueDate": "YYYY-MM-DD"`.
 */
fun encodePutGoalJson(body: PutGoalRequest): String {
    val stepsArray = if (body.stepWrites != null) {
        JsonArray(
            body.stepWrites.map { step ->
                buildJsonObject {
                    put("id", JsonPrimitive(step.id))
                    put("title", JsonPrimitive(step.title))
                    put("done", JsonPrimitive(step.done))
                    when (val patch = step.dueDatePatch) {
                        DatePatch.Keep -> Unit
                        DatePatch.Clear -> put("dueDate", JsonNull)
                        is DatePatch.Set -> put("dueDate", JsonPrimitive(patch.date))
                    }
                }
            },
        )
    } else {
        JsonArray(
            body.steps.map { step ->
                buildJsonObject {
                    put("id", JsonPrimitive(step.id))
                    put("title", JsonPrimitive(step.title))
                    put("done", JsonPrimitive(step.done))
                    val date = step.dueDate?.trim()?.takeIf { it.isNotEmpty() }
                    if (date != null) {
                        put("dueDate", JsonPrimitive(date))
                    }
                }
            },
        )
    }
    return buildJsonObject {
        put("title", JsonPrimitive(body.title))
        put("note", body.note?.let(::JsonPrimitive) ?: JsonNull)
        put("areaId", body.areaId?.let(::JsonPrimitive) ?: JsonNull)
        put("startDate", body.startDate?.let(::JsonPrimitive) ?: JsonNull)
        put("targetDate", body.targetDate?.let(::JsonPrimitive) ?: JsonNull)
        put("measure", body.measure)
        put("steps", stepsArray)
    }.toString()
}

sealed interface GoalMeasure {
    data object None : GoalMeasure
    data class Weight(val targetKg: Double) : GoalMeasure
    data class Save(val targetSatang: Long) : GoalMeasure
    data class Spend(val limitSatang: Long, val space: String = "all") : GoalMeasure
    data class Habit(val habitId: String) : GoalMeasure
    data class Career(val roleId: String? = null) : GoalMeasure
    data class Unknown(val rawKind: String) : GoalMeasure

    val kind: String
        get() = when (this) {
            None -> GoalMeasureKind.NONE
            is Weight -> GoalMeasureKind.WEIGHT
            is Save -> GoalMeasureKind.SAVE
            is Spend -> GoalMeasureKind.SPEND
            is Habit -> GoalMeasureKind.HABIT
            is Career -> GoalMeasureKind.CAREER
            is Unknown -> rawKind
        }

    fun toJsonObject(): JsonObject = when (this) {
        None -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.NONE))
        }
        is Weight -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.WEIGHT))
            put("targetKg", JsonPrimitive(targetKg))
        }
        is Save -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.SAVE))
            put("targetSatang", JsonPrimitive(targetSatang))
        }
        is Spend -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.SPEND))
            put("limitSatang", JsonPrimitive(limitSatang))
            put("space", JsonPrimitive(space.ifBlank { "all" }))
        }
        is Habit -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.HABIT))
            put("habitId", JsonPrimitive(habitId))
        }
        is Career -> buildJsonObject {
            put("kind", JsonPrimitive(GoalMeasureKind.CAREER))
            val cleanRoleId = roleId?.trim()?.takeIf { it.isNotEmpty() }
            if (cleanRoleId != null) {
                put("roleId", JsonPrimitive(cleanRoleId))
            }
        }
        is Unknown -> buildJsonObject {
            put("kind", JsonPrimitive(rawKind))
        }
    }
}

fun GoalDto.parsedMeasure(): GoalMeasure {
    val kind = (measure["kind"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
    return when (kind) {
        "", GoalMeasureKind.NONE -> GoalMeasure.None
        GoalMeasureKind.WEIGHT -> {
            val target = (measure["targetKg"] as? JsonPrimitive)?.doubleOrNull ?: 0.0
            GoalMeasure.Weight(target)
        }
        GoalMeasureKind.SAVE -> {
            val target = (measure["targetSatang"] as? JsonPrimitive)?.longOrNull ?: 0L
            GoalMeasure.Save(target)
        }
        GoalMeasureKind.SPEND -> {
            val limit = (measure["limitSatang"] as? JsonPrimitive)?.longOrNull ?: 0L
            val space = (measure["space"] as? JsonPrimitive)?.contentOrNull?.trim()?.ifEmpty { "all" } ?: "all"
            GoalMeasure.Spend(limit, space)
        }
        GoalMeasureKind.HABIT -> {
            val habitId = (measure["habitId"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            GoalMeasure.Habit(habitId)
        }
        GoalMeasureKind.CAREER -> {
            val roleId = (measure["roleId"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
            GoalMeasure.Career(roleId)
        }
        else -> GoalMeasure.Unknown(kind)
    }
}

fun goalMeasureLabel(kind: String): String = when (kind) {
    GoalMeasureKind.WEIGHT -> "Reach a weight"
    GoalMeasureKind.SAVE -> "Save an amount"
    GoalMeasureKind.SPEND -> "Keep spending under"
    GoalMeasureKind.HABIT -> "Keep a habit"
    GoalMeasureKind.CAREER -> "Leave this job"
    GoalMeasureKind.NONE -> "Achieve something"
    else -> "Other goal"
}

private fun formatKgClean(kg: Double): String {
    val rounded = kotlin.math.round(kg * 10.0) / 10.0
    return if (rounded % 1.0 == 0.0) {
        "${rounded.toInt()} kg"
    } else {
        formatWeightKg(rounded)
    }
}

fun formatGoalPrimaryLine(goal: GoalDto): String {
    val p = goal.progress
    return when (val m = goal.parsedMeasure()) {
        is GoalMeasure.Weight -> {
            val target = formatKgClean(p.target ?: m.targetKg)
            val current = p.current
            if (current != null) {
                "${formatKgClean(current)}, target $target"
            } else {
                "Target $target"
            }
        }
        is GoalMeasure.Save -> {
            val targetSatang = (p.target?.toLong()) ?: m.targetSatang
            val currentSatang = p.current?.toLong()
            if (currentSatang != null) {
                "${formatBaht(currentSatang)} of ${formatBaht(targetSatang)} saved"
            } else {
                "Target ${formatBaht(targetSatang)}"
            }
        }
        is GoalMeasure.Spend -> {
            val limitSatang = (p.target?.toLong()) ?: m.limitSatang
            val currentSatang = p.current?.toLong()
            if (currentSatang != null) {
                "${formatBaht(currentSatang)} of ${formatBaht(limitSatang)} limit"
            } else {
                "Under ${formatBaht(limitSatang)} / month"
            }
        }
        is GoalMeasure.Habit -> {
            val done = p.weekDone
            val perWeek = p.perWeek
            if (done != null && perWeek != null && perWeek > 0) {
                "$done of $perWeek this week"
            } else if (p.streak != null && p.streak > 0) {
                val unit = if (p.streakUnit == "week") "week" else "day"
                "${p.streak}-$unit streak"
            } else {
                "Linked habit"
            }
        }
        is GoalMeasure.Career -> "Done when you leave this job"
        is GoalMeasure.Unknown -> "Tracked on a newer version"
        GoalMeasure.None -> {
            if (goal.steps.isNotEmpty()) {
                val doneCount = goal.steps.count { it.done }
                "$doneCount of ${goal.steps.size} steps done"
            } else {
                "No steps yet"
            }
        }
    }
}

fun formatGoalPaceLabel(pace: String): String = when (pace) {
    GoalPace.ON_TRACK -> "On track"
    GoalPace.BEHIND -> "Behind"
    GoalPace.OVER -> "Over"
    GoalPace.NO_DATA -> "No data"
    else -> ""
}

fun formatGoalAsOf(asOf: String?): String? {
    val clean = asOf?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return "bank data to ${formatStatementDate(clean)}"
}

fun formatGoalTargetDate(targetDate: String?): String? {
    val clean = targetDate?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return "Target ${formatStatementDate(clean)}"
}

const val GOALS_SERVER_MISSING_MESSAGE = "Update the server to use goals"

fun goalsErrorMessage(err: Throwable): String = when (err) {
    is HttpStatusException -> when {
        err.isNotFound -> GOALS_SERVER_MISSING_MESSAGE
        err.isAuthError -> "Server token needs access for goals. Check Settings."
        err.code == 400 -> "Check the goal details and try again."
        err.code >= 500 -> "Server had a problem. Try again in a moment."
        else -> "Request failed (${err.code})."
    }
    is IOException -> "Couldn't reach the server. Check your connection and try again."
    else -> "Could not load goals. Try again."
}

fun GoalDto.toPutRequest(
    stepsOverride: List<GoalStepDto> = steps,
    preserveStepDueDates: Boolean = true,
): PutGoalRequest = PutGoalRequest(
    title = title,
    note = note,
    areaId = areaId,
    startDate = startDate.takeIf { it.isNotBlank() },
    targetDate = targetDate?.takeIf { it.isNotBlank() },
    measure = measure,
    steps = stepsOverride,
    stepWrites = if (preserveStepDueDates) {
        stepsOverride.map { step ->
            GoalStepWrite(
                id = step.id,
                title = step.title,
                done = step.done,
                dueDatePatch = DatePatch.Keep,
            )
        }
    } else {
        null
    },
)
