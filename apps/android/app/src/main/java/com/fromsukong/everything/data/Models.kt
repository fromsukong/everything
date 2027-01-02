package com.fromsukong.everything.data

import com.fromsukong.everything.BuildConfig
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val EverythingJson: Json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
    coerceInputValues = true
}

val BangkokZone: ZoneId = ZoneId.of("Asia/Bangkok")

private val AsOfTimeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm", Locale.US)

/**
 * Like [runCatching], but always rethrows [CancellationException] so coroutine
 * cancellation propagates properly.
 */
inline fun <T> runCatchingNonCancellation(block: () -> T): Result<T> =
    try {
        Result.success(block())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Throwable) {
        Result.failure(e)
    }

object OutboxKind {
    const val CREATE_TASK = "create_task"
    const val COMPLETE_TASK = "complete_task"
    const val RESCHEDULE_TASK = "reschedule_task"
    const val PATCH_TASK = "patch_task"
    const val ADD_TASK_ITEM = "add_task_item"
    const val SET_TASK_ITEM_DONE = "set_task_item_done"
    const val REMOVE_TASK_ITEM = "remove_task_item"
    const val CREATE_BLOCK = "create_block"
    const val PATCH_BLOCK = "patch_block"
    const val REMOVE_BLOCK = "remove_block"
    const val SKIP_BLOCK = "skip_block"
    const val SLEEP_LOG = "sleep_log"
    const val WEIGHT_LOG = "weight_log"
    const val DELETE_HEALTH = "delete_health"
    const val MONEY_NOTIFICATION = "money_notification"
    const val MONEY_STATEMENT = "money_statement"
}

@Serializable
data class HealthResponse(
    val ok: Boolean = false,
)

@Serializable
data class ParaItemDto(
    val id: String,
    val slug: String = "",
    val title: String,
    val type: String = "project",
    val status: String = "active",
    val parentId: String? = null,
    val role: String? = null,
    val driveFolderId: String? = null,
    val githubRepos: List<String> = emptyList(),
    val obsidianPath: String? = null,
    val reviewCadenceDays: Int = 14,
    val lastActivityAt: String? = null,
    val originalType: String? = null,
    val lastReviewedAt: String? = null,
    val startDate: String? = null,
    val targetDate: String? = null,
    val color: String? = null,
    val hasImage: Boolean = false,
    val imageUpdatedAt: String? = null,
    val createdAt: String? = null,
    val updatedAt: String = "",
)

@Serializable
data class ParaListResponse(
    val items: List<ParaItemDto> = emptyList(),
)

@Serializable
data class TaskItemDto(
    val id: String,
    val title: String,
    val position: Int = 0,
    val done: Boolean = false,
    val doneAt: String? = null,
)

@Serializable
data class CreateTaskItemDto(
    val id: String,
    val title: String,
)

@Serializable
data class TaskDto(
    val id: String,
    val title: String,
    val notes: String? = null,
    val status: String = "inbox",
    val priority: Int = 3,
    val estimateMinutes: Int? = null,
    val paraItemId: String? = null,
    val dueDate: String? = null,
    val plannedDate: String? = null,
    val plannedTime: String? = null,
    val notify: Boolean = true,
    val repeat: String? = null,
    val items: List<TaskItemDto> = emptyList(),
    val externalSource: String? = null,
    val externalId: String? = null,
    val externalUrl: String? = null,
    val rev: Long = 0L,
    val createdAt: String? = null,
    val completedAt: String? = null,
    val updatedAt: String = "",
)

fun TaskDto.issueBadgeLabel(): String? {
    val extId = externalId?.trim().orEmpty()
    val hashIdx = extId.lastIndexOf('#')
    if (hashIdx >= 0 && hashIdx + 1 < extId.length) {
        return "#${extId.substring(hashIdx + 1)}"
    }
    return null
}

@Serializable
data class SleepNightDto(
    val id: String? = null,
    val sleepDate: String = "",
    val startIso: String? = null,
    val endIso: String? = null,
    val durationMinutes: Int = 0,
    val napMinutes: Int = 0,
    val deepMinutes: Int? = null,
    val remMinutes: Int? = null,
    val source: String? = null,
)

@Serializable
data class WeightEntryDto(
    val id: String? = null,
    val valueNum: Double,
    val unit: String = "kg",
    val measuredAt: String = "",
    val localDay: String? = null,
    val source: String? = null,
)

@Serializable
data class HealthSummaryDto(
    val targetSleepMinutes: Int = 480,
    val latestSleep: SleepNightDto? = null,
    val sleepNights: List<SleepNightDto> = emptyList(),
    val latestWeight: WeightEntryDto? = null,
    val weightHistory: List<WeightEntryDto> = emptyList(),
)

@Serializable
data class TodayResponse(
    val todayDateBkk: String = "",
    val topTasks: List<TaskDto> = emptyList(),
    val inboxCount: Int = 0,
    val openTaskCount: Int = 0,
    val paraItems: List<ParaItemDto> = emptyList(),
    val staleParaCount: Int = 0,
    val health: HealthSummaryDto? = null,
)

@Serializable
data class TasksListResponse(
    val tasks: List<TaskDto> = emptyList(),
)

@Serializable
data class CreateTaskRequest(
    val id: String? = null,
    val title: String,
    val priority: Int = 3,
    val status: String = "inbox",
    val paraItemId: String? = null,
    val dueDate: String? = null,
    val plannedDate: String? = null,
    val plannedTime: String? = null,
    val notify: Boolean? = null,
    val repeat: String? = null,
    val items: List<CreateTaskItemDto> = emptyList(),
)

@Serializable
data class CreateTaskResponse(
    val task: TaskDto,
)

@Serializable
data class RescheduleTaskOutboxPayload(
    val taskId: String,
    val plannedDate: String,
    val setPlannedTime: Boolean = false,
    val plannedTime: String? = null,
)

@Serializable
data class PatchTaskOutboxPayload(
    val taskId: String,
    val expectedRev: Long? = null,
    val title: String? = null,
    val status: String? = null,
    val setDueDate: Boolean = false,
    val dueDate: String? = null,
    val setPlannedDate: Boolean = false,
    val plannedDate: String? = null,
    val setPlannedTime: Boolean = false,
    val plannedTime: String? = null,
    val notify: Boolean? = null,
    val setRepeat: Boolean = false,
    val repeat: String? = null,
    val setParaItemId: Boolean = false,
    val paraItemId: String? = null,
)

@Serializable
data class AddTaskItemOutboxPayload(
    val taskId: String,
    val itemId: String,
    val title: String,
)

@Serializable
data class SetTaskItemDoneOutboxPayload(
    val taskId: String,
    val itemId: String,
    val done: Boolean,
)

@Serializable
data class RemoveTaskItemOutboxPayload(
    val taskId: String,
    val itemId: String,
)

@Serializable
data class ItemSuggestionDto(
    val title: String,
    val count: Int = 0,
    val lastUsedAt: String? = null,
)

@Serializable
data class ItemSuggestionsResponse(
    val suggestions: List<ItemSuggestionDto> = emptyList(),
)

@Serializable
data class CompleteTaskOutboxPayload(
    val taskId: String,
    val expectedRev: Long? = null,
)

@Serializable
data class CompleteTaskResponse(
    val id: String,
    val status: String,
    val rev: Long,
)

@Serializable
data class SleepLogRequest(
    val deviceId: String,
    val externalId: String? = null,
    val startIso: String,
    val endIso: String,
    val awakeMinutes: Int? = null,
    val deepMinutes: Int? = null,
    val remMinutes: Int? = null,
    val source: String = "health_connect",
)

@Serializable
data class WeightLogRequest(
    val deviceId: String,
    val externalId: String? = null,
    val valueNum: Double,
    val unit: String = "kg",
    val measuredAt: String,
    val source: String = "health_connect",
)

@Serializable
data class DeleteHealthOutboxPayload(
    val externalId: String,
    val deleteSleep: Boolean = true,
    val deleteWeight: Boolean = true,
)

fun normalizeBaseUrl(rawUrl: String): String = rawUrl.trim().trimEnd('/')

/**
 * Matches the app's network security config: `https://` for any host, and plain
 * `http://` strictly to `localhost` / `127.0.0.1` in debug builds only.
 */
fun isAllowedServerUrl(
    rawUrl: String,
    allowDebugLoopbackHttp: Boolean = BuildConfig.DEBUG,
): Boolean {
    val trimmed = normalizeBaseUrl(rawUrl)
    if (trimmed.isEmpty()) return false
    val uri = runCatching { URI(trimmed) }.getOrNull() ?: return false
    val scheme = uri.scheme?.lowercase(Locale.US) ?: return false
    val host = uri.host?.lowercase(Locale.US)?.trim('[', ']') ?: return false
    if (host.isEmpty()) return false
    return when (scheme) {
        "https" -> true
        "http" -> allowDebugLoopbackHttp && (host == "localhost" || host == "127.0.0.1")
        else -> false
    }
}

const val SERVER_URL_POLICY_MESSAGE =
    "Use https:// (or http:// to localhost / 127.0.0.1 in debug builds)."

fun formatDurationMinutes(minutes: Int): String {
    val safe = minutes.coerceAtLeast(0)
    val hours = safe / 60
    val mins = safe % 60
    return when {
        hours > 0 && mins > 0 -> "${hours}h ${mins}m"
        hours > 0 -> "${hours}h"
        else -> "${mins}m"
    }
}

fun sleepDurationMinutes(startIso: String, endIso: String): Int {
    val start = runCatching { Instant.parse(startIso.trim()) }.getOrNull() ?: return 0
    val end = runCatching { Instant.parse(endIso.trim()) }.getOrNull() ?: return 0
    val mins = Duration.between(start, end).toMinutes()
    return mins.coerceAtLeast(0L).coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
}

fun sleepProgressFraction(minutes: Int, targetMinutes: Int): Float {
    val safeTarget = if (targetMinutes > 0) targetMinutes else 480
    return (minutes.coerceAtLeast(0).toFloat() / safeTarget.toFloat()).coerceIn(0f, 1f)
}

fun weightDeltaKg(latest: WeightEntryDto?, history: List<WeightEntryDto>): Double? {
    val current = latest ?: history.firstOrNull() ?: return null
    val previous = history.firstOrNull { entry ->
        if (current.id != null && entry.id != null) {
            entry.id != current.id
        } else if (current.measuredAt.isNotEmpty() && entry.measuredAt.isNotEmpty()) {
            entry.measuredAt != current.measuredAt
        } else {
            entry !== current
        }
    } ?: return null
    return current.valueNum - previous.valueNum
}

fun formatWeightKg(value: Double): String = String.format(Locale.US, "%.1f kg", value)

fun formatWeightDeltaKg(delta: Double): String {
    val sign = if (delta >= 0.0) "+" else ""
    return String.format(Locale.US, "%s%.1f kg", sign, delta)
}

fun formatAsOfTimeBkk(epochMs: Long): String =
    Instant.ofEpochMilli(epochMs).atZone(BangkokZone).format(AsOfTimeFormatter)
