package com.fromsukong.everything.ui

import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.provider.CalendarContract
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.BlocksListResponse
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.BlockMutation
import com.fromsukong.everything.domain.buildBlockRemoveMutations
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.domain.snapToHalfHourFloor
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.widget.TimeBlockWidgetUpdater
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.UUID
import kotlinx.serialization.encodeToString

internal const val SNAPSHOT_BLOCKS_KEY = "blocks"
internal const val BLOCK_WINDOW_PAST_DAYS = 7L
internal const val BLOCK_WINDOW_FUTURE_DAYS = 28L

enum class BlockSheetMode(val label: String) {
    BLOCK("Block"),
    EVENT("Event"),
}

data class BlockSheetState(
    val existing: PlanBlockDto? = null,
    val initialDraft: BlockDraft,
    val mode: BlockSheetMode = BlockSheetMode.BLOCK,
    val writePermissionDeniedMessage: String? = null,
)

fun blockWindowRange(today: LocalDate): Pair<LocalDate, LocalDate> =
    today.minusDays(BLOCK_WINDOW_PAST_DAYS) to today.plusDays(BLOCK_WINDOW_FUTURE_DAYS)

internal suspend fun refreshBlocksSnapshot(
    api: EverythingApi,
    dao: OutboxDao,
    config: ServerConfig,
    nowMs: Long = System.currentTimeMillis(),
): Boolean {
    val today = Instant.ofEpochMilli(nowMs).atZone(BangkokZone).toLocalDate()
    val (from, to) = blockWindowRange(today)
    var updated = false
    api.listBlocks(config, from = from.toString(), to = to.toString())
        .onSuccess { res ->
            dao.upsertSnapshot(
                SnapshotEntity(SNAPSHOT_BLOCKS_KEY, EverythingJson.encodeToString(res), nowMs),
            )
            updated = true
        }
        .onFailure { err ->
            if (err is HttpStatusException && (err.code == 403 || err.code == 404)) {
                val empty = BlocksListResponse(emptyList())
                dao.upsertSnapshot(
                    SnapshotEntity(SNAPSHOT_BLOCKS_KEY, EverythingJson.encodeToString(empty), nowMs),
                )
                updated = true
            }
        }
    return updated
}

internal suspend fun enqueueBlockMutations(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    mutations: List<BlockMutation>,
    nowMs: Long = System.currentTimeMillis(),
) {
    if (mutations.isEmpty()) return
    mutations.forEachIndexed { idx, mutation ->
        val createdAt = nowMs + idx
        val entry = when (mutation) {
            is BlockMutation.Create -> OutboxEntity(
                idempotencyKey = "block:create:${mutation.request.id}",
                kind = OutboxKind.CREATE_BLOCK,
                payloadJson = EverythingJson.encodeToString(mutation.request),
                createdAtMs = createdAt,
            )
            is BlockMutation.Patch -> OutboxEntity(
                idempotencyKey = "block:patch:${mutation.payload.blockId}:${UUID.randomUUID()}",
                kind = OutboxKind.PATCH_BLOCK,
                payloadJson = EverythingJson.encodeToString(mutation.payload),
                createdAtMs = createdAt,
            )
            is BlockMutation.Remove -> OutboxEntity(
                idempotencyKey = "block:remove:${mutation.blockId}:${UUID.randomUUID()}",
                kind = OutboxKind.REMOVE_BLOCK,
                payloadJson = EverythingJson.encodeToString(
                    com.fromsukong.everything.data.RemoveBlockOutboxPayload(mutation.blockId),
                ),
                createdAtMs = createdAt,
            )
            is BlockMutation.Skip -> OutboxEntity(
                idempotencyKey = "block:skip:${mutation.blockId}:${mutation.date}:${UUID.randomUUID()}",
                kind = OutboxKind.SKIP_BLOCK,
                payloadJson = EverythingJson.encodeToString(
                    com.fromsukong.everything.data.SkipBlockOutboxPayload(mutation.blockId, mutation.date),
                ),
                createdAtMs = createdAt,
            )
        }
        dao.insertIgnore(entry)
    }
    TimeBlockWidgetUpdater.refresh(context)
    if (isConfigured) SyncWorker.enqueueOneTime(context)
}

internal suspend fun saveBlockViaOutbox(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    existing: PlanBlockDto?,
    scope: BlockEditScope,
    draft: BlockDraft,
) {
    val mutations = buildBlockSaveMutations(existing, scope, draft)
    enqueueBlockMutations(dao, context, isConfigured, mutations)
}

internal suspend fun removeBlockViaOutbox(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    existing: PlanBlockDto,
    scope: BlockEditScope,
) {
    val mutations = buildBlockRemoveMutations(existing, scope)
    enqueueBlockMutations(dao, context, isConfigured, mutations)
}

internal fun draftForNewBlock(
    date: LocalDate,
    startTime: LocalTime,
    durationMinutes: Int = 60,
    currentSpaceProjectId: String?,
): BlockDraft = BlockDraft(
    title = "",
    taskId = null,
    paraItemId = currentSpaceProjectId,
    date = date,
    startTime = startTime,
    durationMinutes = durationMinutes,
    repeat = null,
)

internal fun draftForTask(
    task: TaskDto,
    today: LocalDate,
    now: Instant,
): BlockDraft {
    val plannedDate = task.plannedDate?.takeIf { it.length >= 10 }
        ?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        ?: today
    val plannedTime = task.plannedTime?.takeIf { it.contains(':') }
        ?.let { raw ->
            val parts = raw.split(':')
            val h = parts.getOrNull(0)?.toIntOrNull()
            val m = parts.getOrNull(1)?.toIntOrNull()
            if (h != null && m != null && h in 0..23 && m in 0..59) LocalTime.of(h, m) else null
        }
        ?: snapToHalfHourFloor(now.atZone(BangkokZone).toLocalTime().plusMinutes(30))
    return BlockDraft(
        title = task.title,
        taskId = task.id,
        paraItemId = task.paraItemId,
        date = plannedDate,
        startTime = plannedTime,
        durationMinutes = 60,
        repeat = null,
    )
}

internal fun draftForExistingBlock(block: PlanBlockDto): BlockDraft {
    val start = com.fromsukong.everything.domain.parseBkkDateTime(block.startIso)
    val end = com.fromsukong.everything.domain.parseBkkDateTime(block.endIso)
    val date = start?.toLocalDate()
        ?: block.date.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() }
        ?: LocalDate.now(BangkokZone)
    val startTime = start?.toLocalTime() ?: LocalTime.of(9, 0)
    val durationMins = if (start != null && end != null) {
        java.time.Duration.between(start, end).toMinutes().toInt().coerceIn(15, 24 * 60)
    } else {
        60
    }
    return BlockDraft(
        title = block.title,
        taskId = block.taskId,
        paraItemId = block.paraItemId,
        date = date,
        startTime = startTime,
        durationMinutes = durationMins,
        repeat = block.repeat,
        contactIds = block.people.map { it.contactId },
        repeatUntil = block.repeatUntil
            ?.trim()
            ?.takeIf { it.length >= 10 }
            ?.let { com.fromsukong.everything.data.TriState.Value(it.take(10)) }
            ?: com.fromsukong.everything.data.TriState.Absent,
        placeId = block.place?.id
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { com.fromsukong.everything.data.TriState.Value(it) }
            ?: com.fromsukong.everything.data.TriState.Absent,
    )
}

fun openDeviceCalendarEvent(context: Context, event: DeviceCalendarEvent) {
    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, event.id)
    val intent = Intent(Intent.ACTION_VIEW)
        .setData(uri)
        .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, event.startEpochMs)
        .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, event.endEpochMs)
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}
