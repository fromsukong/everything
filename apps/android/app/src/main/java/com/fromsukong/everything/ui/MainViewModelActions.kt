package com.fromsukong.everything.ui

import android.content.Context
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.data.AddTaskItemOutboxPayload
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.RemoveTaskItemOutboxPayload
import com.fromsukong.everything.data.RescheduleTaskOutboxPayload
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SetTaskItemDoneOutboxPayload
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.sync.SyncWorker
import java.time.Instant
import java.util.UUID
import kotlinx.serialization.encodeToString

internal const val SNAPSHOT_TASKS_KEY = "tasks"
internal const val SNAPSHOT_DONE_TASKS_KEY = "tasks_done"
internal const val SNAPSHOT_PARA_KEY = "para"
internal const val SNAPSHOT_SUGGESTIONS_KEY = "task_item_suggestions"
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
    val startMs = today.minusDays(7).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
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
    api.listTasks(config, limit = 200, status = "done").onSuccess { res ->
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_DONE_TASKS_KEY, EverythingJson.encodeToString(res), nowMs))
    }
    api.listPara(config, limit = 200).onSuccess { res ->
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_PARA_KEY, EverythingJson.encodeToString(res), nowMs))
    }
    api.fetchItemSuggestions(config, limit = 30).onSuccess { res ->
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_SUGGESTIONS_KEY, EverythingJson.encodeToString(res), nowMs))
    }
    refreshBlocksSnapshot(api, dao, config, nowMs)
}

internal suspend fun enqueueCreateTask(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    title: String,
    spaceId: String?,
    dueDate: String?,
    plannedDate: String? = null,
    plannedTime: String? = null,
    notify: Boolean = true,
    repeat: String? = null,
    items: List<CreateTaskItemDto> = emptyList(),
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
        plannedDate = plannedDate,
        plannedTime = plannedTime,
        notify = notify,
        repeat = repeat,
        items = items,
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

internal suspend fun enqueueRescheduleTask(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    taskId: String,
    plannedDate: String,
    setPlannedTime: Boolean = false,
    plannedTime: String? = null,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val opId = UUID.randomUUID().toString()
    val key = "task:reschedule:$taskId:$opId"
    val payload = RescheduleTaskOutboxPayload(
        taskId = taskId,
        plannedDate = plannedDate,
        setPlannedTime = setPlannedTime,
        plannedTime = plannedTime,
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.RESCHEDULE_TASK,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
    return key
}

internal suspend fun enqueuePatchTask(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    payload: PatchTaskOutboxPayload,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val opId = UUID.randomUUID().toString()
    val key = "task:patch:${payload.taskId}:$opId"
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.PATCH_TASK,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
    return key
}

internal suspend fun enqueueAddTaskItem(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    taskId: String,
    title: String,
    itemId: String = UUID.randomUUID().toString(),
    nowMs: Long = System.currentTimeMillis(),
): String {
    val key = "task:item:add:$itemId"
    val payload = AddTaskItemOutboxPayload(
        taskId = taskId,
        itemId = itemId,
        title = title,
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.ADD_TASK_ITEM,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
    return itemId
}

internal suspend fun enqueueSetTaskItemDone(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    taskId: String,
    itemId: String,
    done: Boolean,
    nowMs: Long = System.currentTimeMillis(),
): String {
    // One row per tap: replacing a row that is being sent would delete the newer tap with it.
    val key = "task:item:done:$itemId:${UUID.randomUUID()}"
    val payload = SetTaskItemDoneOutboxPayload(
        taskId = taskId,
        itemId = itemId,
        done = done,
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.SET_TASK_ITEM_DONE,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
    return key
}

internal suspend fun enqueueRemoveTaskItem(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    taskId: String,
    itemId: String,
    nowMs: Long = System.currentTimeMillis(),
): String {
    val key = "task:item:remove:$itemId"
    val payload = RemoveTaskItemOutboxPayload(
        taskId = taskId,
        itemId = itemId,
    )
    dao.insertIgnore(
        OutboxEntity(
            idempotencyKey = key,
            kind = OutboxKind.REMOVE_TASK_ITEM,
            payloadJson = EverythingJson.encodeToString(payload),
            createdAtMs = nowMs,
        ),
    )
    if (isConfigured) SyncWorker.enqueueOneTime(context)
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
