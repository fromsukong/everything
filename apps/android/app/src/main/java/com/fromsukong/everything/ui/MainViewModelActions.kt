package com.fromsukong.everything.ui

import android.content.Context
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.sync.SyncWorker
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.encodeToString

internal const val SNAPSHOT_TASKS_KEY = "tasks"
internal const val SNAPSHOT_PARA_KEY = "para"
internal const val COMPLETE_UNDO_DELAY_MS = 5_000L

internal data class CalendarSnapshot(
    val permissionGranted: Boolean,
    val calendars: List<DeviceCalendarInfo>,
    val events: List<DeviceCalendarEvent>,
    val now: Instant,
)

internal fun readCalendarWindow(reader: DeviceCalendarReader): CalendarSnapshot {
    if (!reader.hasPermission()) {
        return CalendarSnapshot(false, emptyList(), emptyList(), Instant.now())
    }
    val now = Instant.now()
    val today = now.atZone(BangkokZone).toLocalDate()
    val startMs = today.minusDays(1).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
    val endMs = today.plusDays(29).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
    return CalendarSnapshot(
        permissionGranted = true,
        calendars = reader.listCalendars(),
        events = reader.readEvents(startMs, endMs),
        now = now,
    )
}

internal suspend fun refreshSecondarySnapshots(
    api: EverythingApi,
    dao: OutboxDao,
    config: ServerConfig,
) {
    val nowMs = System.currentTimeMillis()
    api.listTasks(config, limit = 200).onSuccess { res ->
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_TASKS_KEY, EverythingJson.encodeToString(res), nowMs))
    }
    api.listPara(config, limit = 200).onSuccess { res ->
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_PARA_KEY, EverythingJson.encodeToString(res), nowMs))
    }
}

internal suspend fun enqueueCreateTask(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    title: String,
    spaceId: String?,
    dueDate: String?,
    taskId: String = UUID.randomUUID().toString(),
    nowMs: Long = System.currentTimeMillis(),
): String {
    val payload = CreateTaskRequest(
        id = taskId,
        title = title,
        priority = 3,
        status = "inbox",
        paraItemId = spaceId,
        dueDate = dueDate,
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = "task:create:$taskId",
            kind = OutboxKind.CREATE_TASK,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
    return taskId
}

internal suspend fun enqueueCompleteTask(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    task: TaskDto,
    notBeforeMs: Long = 0L,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val key = "task:complete:${task.id}"
    val payload = CompleteTaskOutboxPayload(taskId = task.id, expectedRev = null)
    dao.upsertByIdempotencyKey(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.COMPLETE_TASK,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
            notBeforeMs = notBeforeMs,
        ),
    )
    if (isConfigured) {
        val delayMs = (notBeforeMs - nowMs).coerceAtLeast(0L)
        if (delayMs > 0L) {
            SyncWorker.enqueueDelayedComplete(context, delayMs)
        } else {
            SyncWorker.enqueueOneTime(context)
        }
    }
    return key
}

internal suspend fun enqueueManualWeight(
    dao: OutboxDao,
    context: Context,
    config: ServerConfig,
    valueKg: Double,
    nowMs: Long = System.currentTimeMillis(),
) {
    val uid = UUID.randomUUID().toString()
    val payload = WeightLogRequest(
        deviceId = config.deviceId.ifBlank { "android-local" },
        externalId = "manual:$uid",
        valueNum = valueKg,
        unit = "kg",
        measuredAt = Instant.ofEpochMilli(nowMs).toString(),
        source = "manual",
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = "weight:manual:$uid",
            kind = OutboxKind.WEIGHT_LOG,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (config.isConfigured) SyncWorker.enqueueOneTime(context)
}
