package com.fromsukong.everything

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.AddTaskItemOutboxPayload
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.data.TasksListResponse
import com.fromsukong.everything.ui.GrocerySaveResult
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.SNAPSHOT_TASKS_KEY
import com.fromsukong.everything.ui.afterGrocerySave
import com.fromsukong.everything.ui.enqueueGroceryList
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class GrocerySaveTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var dao: OutboxDao

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        dao = db.outboxDao()
    }

    @After
    fun tearDown() = db.close()

    private suspend fun storeTasks(vararg tasks: TaskDto) {
        val json = EverythingJson.encodeToString(TasksListResponse(tasks.toList()))
        dao.upsertSnapshot(SnapshotEntity(SNAPSHOT_TASKS_KEY, json, 1L))
    }

    private suspend fun save(vararg lines: String): GrocerySaveResult =
        enqueueGroceryList(dao, context, isConfigured = false, lines = lines.toList(), nowMs = 1_000L)

    private suspend fun addedItems() = dao.listAll()
        .filter { it.kind == OutboxKind.ADD_TASK_ITEM }
        .map { it.idempotencyKey to EverythingJson.decodeFromString<AddTaskItemOutboxPayload>(it.payloadJson) }

    @Test
    fun addsToTheExistingListAndSkipsWhatIsWaiting() = runTest {
        storeTasks(
            TaskDto(
                id = "list-1",
                title = "ซื้อของ",
                items = listOf(
                    TaskItemDto("i-1", "นมสด", 0, done = false),
                    TaskItemDto("i-2", "Eggs", 1, done = true),
                ),
            ),
        )

        val result = save("นมสด", "eggs", "ข้าวสาร")

        assertEquals(GrocerySaveResult.Saved("ซื้อของ", added = 2, skipped = 1), result)
        val added = addedItems()
        assertEquals(listOf("eggs", "ข้าวสาร"), added.map { it.second.title })
        assertEquals(listOf("list-1", "list-1"), added.map { it.second.taskId })
        assertEquals(added.map { "task:item:add:${it.second.itemId}" }, added.map { it.first })
        assertEquals(2, added.map { it.second.itemId }.toSet().size)
        assertEquals(2, dao.listAll().size)

        // Saving the same list again writes nothing: the queued items count as already there.
        assertEquals(GrocerySaveResult.Saved("ซื้อของ", added = 0, skipped = 3), save("นมสด", "eggs", "ข้าวสาร"))
        assertEquals(2, dao.listAll().size)
    }

    @Test
    fun createsTheListOnceThenAppendsToItWhileStillQueued() = runTest {
        storeTasks(TaskDto(id = "old", title = "Groceries", status = "done"))

        assertEquals(GrocerySaveResult.Saved("Groceries", added = 2, skipped = 0), save("milk", "ไข่"))
        val create = dao.listAll().single()
        assertEquals(OutboxKind.CREATE_TASK, create.kind)
        val request = EverythingJson.decodeFromString<CreateTaskRequest>(create.payloadJson)
        assertEquals("Groceries", request.title)
        assertEquals("task:create:${request.id}", create.idempotencyKey)
        assertEquals(listOf("milk", "ไข่"), request.items.map { it.title })
        assertEquals(2, request.items.map { it.id }.toSet().size)

        assertEquals(GrocerySaveResult.Saved("Groceries", added = 1, skipped = 1), save("MILK", "tea"))
        assertEquals(request.id, addedItems().single().second.taskId)
    }

    @Test
    fun writesNothingWhenTheListWouldOverflowOrThereIsNothingToAdd() = runTest {
        val items = (1..199).map { TaskItemDto("i-$it", "item $it", it, done = true) }
        storeTasks(TaskDto(id = "list-1", title = "Groceries", items = items))

        assertEquals(GrocerySaveResult.ListFull("Groceries"), save("milk", "eggs"))
        assertEquals(GrocerySaveResult.Empty, save("", "   "))
        assertTrue(dao.listAll().isEmpty())
    }

    @Test
    fun aSaveClosesTheSheetAndAFullListKeepsItOpen() {
        val open = MainUiState(showQuickCaptureSheet = true, quickCaptureInitialText = "milk")

        val saved = open.afterGrocerySave(GrocerySaveResult.Saved("Groceries", added = 2, skipped = 1))
        assertFalse(saved.showQuickCaptureSheet)
        assertEquals("Added 2 to Groceries · 1 already there", saved.transientMessage)

        val full = open.afterGrocerySave(GrocerySaveResult.ListFull("Groceries"))
        assertTrue(full.showQuickCaptureSheet)
        assertEquals("milk", full.quickCaptureInitialText)
        assertEquals("Groceries can hold 200 items. Remove some, then save again.", full.quickCaptureError)
    }
}
