package com.fromsukong.everything.ui

import android.content.Context
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.domain.MAX_TASK_ITEMS
import com.fromsukong.everything.domain.applyPendingOutboxToTasks
import com.fromsukong.everything.domain.planGroceryAdd
import java.util.UUID

internal sealed interface GrocerySaveResult {
    data class Saved(val listTitle: String, val added: Int, val skipped: Int) : GrocerySaveResult
    data class ListFull(val listTitle: String) : GrocerySaveResult
    data object Empty : GrocerySaveResult
}

/**
 * Adds [lines] to the grocery task through the outbox, creating the task when there is none.
 * Every row carries a client id, so a retried send does not add an item twice.
 */
internal suspend fun enqueueGroceryList(
    dao: OutboxDao,
    context: Context,
    isConfigured: Boolean,
    lines: List<String>,
    nowMs: Long = System.currentTimeMillis(),
): GrocerySaveResult {
    val plan = planGroceryAdd(storedTasks(dao), lines)
    if (plan.newItems.isEmpty() && plan.skipped == 0) return GrocerySaveResult.Empty
    if (plan.overflows) return GrocerySaveResult.ListFull(plan.listTitle)
    val target = plan.target
    if (target == null) {
        enqueueCreateTask(
            dao = dao,
            context = context,
            isConfigured = isConfigured,
            title = plan.listTitle,
            spaceId = null,
            dueDate = null,
            items = plan.newItems.map { CreateTaskItemDto(id = UUID.randomUUID().toString(), title = it) },
            nowMs = nowMs,
        )
    } else {
        plan.newItems.forEachIndexed { index, title ->
            enqueueAddTaskItem(
                dao = dao,
                context = context,
                isConfigured = isConfigured,
                taskId = target.id,
                title = title,
                nowMs = nowMs + index,
            )
        }
    }
    return GrocerySaveResult.Saved(plan.listTitle, plan.newItems.size, plan.skipped)
}

/** Read from the database: a share can open the app before the screen state has loaded. */
private suspend fun storedTasks(dao: OutboxDao): List<TaskDto> {
    val synced = dao.getSnapshot(SNAPSHOT_TASKS_KEY)
        ?.let { runCatching { EverythingJson.decodeFromString<TasksListResponse>(it.payloadJson).tasks }.getOrNull() }
        ?: dao.getSnapshot(EverythingDatabase.SNAPSHOT_TODAY_KEY)
            ?.let { runCatching { EverythingJson.decodeFromString<TodayResponse>(it.payloadJson).topTasks }.getOrNull() }
            .orEmpty()
    return applyPendingOutboxToTasks(synced, dao.listAll())
}

internal fun MainUiState.afterGrocerySave(result: GrocerySaveResult): MainUiState = when (result) {
    is GrocerySaveResult.Saved -> copy(
        showQuickCaptureSheet = false,
        quickCaptureInitialText = "",
        quickCaptureError = null,
        transientMessage = grocerySavedMessage(result),
    )
    // The snackbar sits under the sheet, so this one is shown on the sheet, which keeps its text.
    is GrocerySaveResult.ListFull -> copy(
        quickCaptureError = "${result.listTitle} can hold $MAX_TASK_ITEMS items. Remove some, then save again.",
    )
    GrocerySaveResult.Empty -> this
}

private fun grocerySavedMessage(result: GrocerySaveResult.Saved): String = when {
    result.added == 0 -> "Already on ${result.listTitle}"
    result.skipped == 0 -> "Added ${result.added} to ${result.listTitle}"
    else -> "Added ${result.added} to ${result.listTitle} · ${result.skipped} already there"
}
