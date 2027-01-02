package com.fromsukong.everything.domain

import com.fromsukong.everything.data.AddTaskItemOutboxPayload
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ItemSuggestionDto
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.RemoveTaskItemOutboxPayload
import com.fromsukong.everything.data.RescheduleTaskOutboxPayload
import com.fromsukong.everything.data.SetTaskItemDoneOutboxPayload
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import java.time.Instant
import java.util.Locale

/**
 * Overlays non-dead pending outbox operations in order onto the synced task snapshot
 * so every local write shows immediately and stays consistent while offline.
 */
fun applyPendingOutboxToTasks(
    baseTasks: List<TaskDto>,
    pendingEntries: List<OutboxEntity>,
): List<TaskDto> {
    if (pendingEntries.isEmpty()) return baseTasks

    val byId = LinkedHashMap<String, TaskDto>(baseTasks.size + pendingEntries.size)
    baseTasks.forEach { byId[it.id] = it }

    pendingEntries
        .asSequence()
        .filterNot { it.dead }
        .forEach { entry -> applyOne(byId, entry) }

    return byId.values.toList()
}

private fun applyOne(byId: LinkedHashMap<String, TaskDto>, entry: OutboxEntity) {
    val updatedAt = Instant.ofEpochMilli(entry.createdAtMs.coerceAtLeast(0L)).toString()
    when (entry.kind) {
        OutboxKind.CREATE_TASK -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<CreateTaskRequest>(entry.payloadJson)
            }.getOrNull() ?: return
            val id = payload.id?.trim()?.takeIf { it.isNotEmpty() } ?: return
            if (byId.containsKey(id)) return
            byId[id] = TaskDto(
                id = id,
                title = payload.title,
                status = payload.status,
                priority = payload.priority,
                paraItemId = payload.paraItemId,
                dueDate = payload.dueDate,
                plannedDate = payload.plannedDate,
                plannedTime = payload.plannedTime,
                notify = payload.notify ?: true,
                repeat = payload.repeat,
                items = payload.items.mapIndexed { idx, item ->
                    TaskItemDto(
                        id = item.id,
                        title = item.title,
                        position = idx,
                        done = false,
                        doneAt = null,
                    )
                },
                rev = 0L,
                createdAt = updatedAt,
                updatedAt = updatedAt,
            )
        }

        OutboxKind.COMPLETE_TASK -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<CompleteTaskOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            byId[payload.taskId] = existing.copy(
                status = "done",
                completedAt = existing.completedAt ?: updatedAt,
                updatedAt = updatedAt,
            )
        }

        OutboxKind.RESCHEDULE_TASK -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<RescheduleTaskOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            byId[payload.taskId] = existing.copy(
                plannedDate = payload.plannedDate,
                plannedTime = if (payload.setPlannedTime) payload.plannedTime else existing.plannedTime,
                updatedAt = updatedAt,
            )
        }

        OutboxKind.PATCH_TASK -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<PatchTaskOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            byId[payload.taskId] = existing.copy(
                title = payload.title ?: existing.title,
                status = payload.status ?: existing.status,
                dueDate = if (payload.setDueDate) payload.dueDate else existing.dueDate,
                plannedDate = if (payload.setPlannedDate) payload.plannedDate else existing.plannedDate,
                plannedTime = if (payload.setPlannedTime) payload.plannedTime else existing.plannedTime,
                notify = payload.notify ?: existing.notify,
                repeat = if (payload.setRepeat) payload.repeat else existing.repeat,
                paraItemId = if (payload.setParaItemId) payload.paraItemId else existing.paraItemId,
                updatedAt = updatedAt,
            )
        }

        OutboxKind.ADD_TASK_ITEM -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<AddTaskItemOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            if (existing.items.any { it.id == payload.itemId }) return
            val nextPos = (existing.items.maxOfOrNull { it.position } ?: -1) + 1
            byId[payload.taskId] = existing.copy(
                items = existing.items + TaskItemDto(
                    id = payload.itemId,
                    title = payload.title,
                    position = nextPos,
                    done = false,
                    doneAt = null,
                ),
                updatedAt = updatedAt,
            )
        }

        OutboxKind.SET_TASK_ITEM_DONE -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<SetTaskItemDoneOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            val nextItems = existing.items.map { item ->
                if (item.id == payload.itemId) {
                    item.copy(
                        done = payload.done,
                        doneAt = if (payload.done) (item.doneAt ?: updatedAt) else null,
                    )
                } else {
                    item
                }
            }
            byId[payload.taskId] = existing.copy(items = nextItems, updatedAt = updatedAt)
        }

        OutboxKind.REMOVE_TASK_ITEM -> {
            val payload = runCatching {
                EverythingJson.decodeFromString<RemoveTaskItemOutboxPayload>(entry.payloadJson)
            }.getOrNull() ?: return
            val existing = byId[payload.taskId] ?: return
            byId[payload.taskId] = existing.copy(
                items = existing.items.filterNot { it.id == payload.itemId },
                updatedAt = updatedAt,
            )
        }
    }
}

/**
 * Filters cached item suggestions to exclude items already on the task list (case-insensitive)
 * and deduplicates while preserving server order.
 */
fun filterItemSuggestions(
    suggestions: List<ItemSuggestionDto>,
    existingItems: List<TaskItemDto>,
    limit: Int = 8,
): List<ItemSuggestionDto> {
    if (limit <= 0) return emptyList()
    val excluded = existingItems
        .map { normalizeItemTitle(it.title) }
        .toHashSet()
    val seen = HashSet<String>()
    val out = ArrayList<ItemSuggestionDto>(minOf(limit, suggestions.size))
    for (suggestion in suggestions) {
        val norm = normalizeItemTitle(suggestion.title)
        if (norm.isEmpty() || norm in excluded || !seen.add(norm)) continue
        out.add(suggestion)
        if (out.size >= limit) break
    }
    return out
}

private fun normalizeItemTitle(raw: String): String =
    raw.trim().lowercase(Locale.ROOT)
