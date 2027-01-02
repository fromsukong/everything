package com.fromsukong.everything

import android.content.Context
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.AddTaskItemOutboxPayload
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.CompleteTaskOutboxPayload
import com.fromsukong.everything.data.CreateTaskItemDto
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ItemSuggestionDto
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchTaskOutboxPayload
import com.fromsukong.everything.data.RemoveTaskItemOutboxPayload
import com.fromsukong.everything.data.RescheduleTaskOutboxPayload
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SetTaskItemDoneOutboxPayload
import com.fromsukong.everything.data.TaskDto
import com.fromsukong.everything.data.TaskItemDto
import com.fromsukong.everything.domain.applyPendingOutboxToTasks
import com.fromsukong.everything.domain.filterItemSuggestions
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.reminders.ReminderKind
import com.fromsukong.everything.reminders.planReminders
import com.fromsukong.everything.reminders.LATE_ALARM_GRACE_MS
import com.fromsukong.everything.ui.enqueueSetTaskItemDone
import com.fromsukong.everything.reminders.reminderKey
import com.fromsukong.everything.sync.SyncWorker
import java.time.ZonedDateTime
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class TaskOverlayAndRemindersTest {
    private lateinit var context: Context
    private lateinit var db: EverythingDatabase
    private lateinit var configStore: ServerConfigStore
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi

    private val unavailableHealth = HealthConnectReader(
        object : HealthConnectGateway {
            override fun availability() = HealthAvailability.UNAVAILABLE
            override suspend fun getGrantedPermissions() = emptySet<String>()
            override fun isBackgroundReadSupported() = false
            override suspend fun getChangesToken(recordType: KClass<out Record>) = ""
            override suspend fun getChanges(token: String) = throw UnsupportedOperationException()
            override suspend fun <T : Record> readRecords(request: ReadRecordsRequest<T>) =
                throw UnsupportedOperationException()
        },
    )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, EverythingDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        configStore = ServerConfigStore(context)
        configStore.clearCredentials()
        server = MockWebServer()
        server.start()
        configStore.save(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")
        val client = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(2, TimeUnit.SECONDS)
            .writeTimeout(2, TimeUnit.SECONDS)
            .build()
        api = EverythingApi(client)
    }

    @After
    fun tearDown() {
        server.shutdown()
        db.close()
    }

    @Test
    fun optimisticOverlayAppliesAllPendingOpsAndIgnoresDeadRows() {
        val base = listOf(
            TaskDto(
                id = "t-1",
                title = "Old title",
                plannedDate = "2027-01-01",
                plannedTime = "09:00",
                dueDate = "2027-01-05",
                repeat = "weekly",
                items = listOf(TaskItemDto("i-1", "Milk", 0, done = false)),
                rev = 2,
                updatedAt = "2027-01-01T00:00:00Z",
            ),
            TaskDto(id = "t-2", title = "Complete me", updatedAt = "2027-01-01T00:00:00Z"),
        )
        val pending = listOf(
            OutboxEntity(
                id = 1,
                idempotencyKey = "k-create",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(
                    CreateTaskRequest(
                        id = "t-new",
                        title = "Groceries",
                        plannedDate = "2027-01-02",
                        items = listOf(CreateTaskItemDto("i-new", "Eggs")),
                    ),
                ),
                createdAtMs = 1000,
            ),
            OutboxEntity(
                id = 2,
                idempotencyKey = "k-resched",
                kind = OutboxKind.RESCHEDULE_TASK,
                payloadJson = EverythingJson.encodeToString(
                    RescheduleTaskOutboxPayload("t-1", "2027-01-03", setPlannedTime = true, plannedTime = "18:30"),
                ),
                createdAtMs = 1001,
            ),
            OutboxEntity(
                id = 3,
                idempotencyKey = "k-patch",
                kind = OutboxKind.PATCH_TASK,
                payloadJson = EverythingJson.encodeToString(
                    PatchTaskOutboxPayload(
                        taskId = "t-1",
                        title = "New title",
                        setDueDate = true,
                        dueDate = null,
                        notify = false,
                        setRepeat = true,
                        repeat = "monthly",
                    ),
                ),
                createdAtMs = 1002,
            ),
            OutboxEntity(
                id = 4,
                idempotencyKey = "k-add",
                kind = OutboxKind.ADD_TASK_ITEM,
                payloadJson = EverythingJson.encodeToString(AddTaskItemOutboxPayload("t-1", "i-2", "Bread")),
                createdAtMs = 1003,
            ),
            OutboxEntity(
                id = 5,
                idempotencyKey = "k-done",
                kind = OutboxKind.SET_TASK_ITEM_DONE,
                payloadJson = EverythingJson.encodeToString(SetTaskItemDoneOutboxPayload("t-1", "i-2", true)),
                createdAtMs = 1004,
            ),
            OutboxEntity(
                id = 6,
                idempotencyKey = "k-rm",
                kind = OutboxKind.REMOVE_TASK_ITEM,
                payloadJson = EverythingJson.encodeToString(RemoveTaskItemOutboxPayload("t-1", "i-1")),
                createdAtMs = 1005,
            ),
            OutboxEntity(
                id = 7,
                idempotencyKey = "k-complete",
                kind = OutboxKind.COMPLETE_TASK,
                payloadJson = EverythingJson.encodeToString(CompleteTaskOutboxPayload("t-2")),
                createdAtMs = 1006,
            ),
            OutboxEntity(
                id = 8,
                idempotencyKey = "k-dead",
                kind = OutboxKind.PATCH_TASK,
                payloadJson = EverythingJson.encodeToString(PatchTaskOutboxPayload("t-1", title = "DEAD")),
                createdAtMs = 1007,
                dead = true,
            ),
        )

        val result = applyPendingOutboxToTasks(base, pending)
        val t1 = result.first { it.id == "t-1" }
        assertEquals("New title", t1.title)
        assertEquals("2027-01-03", t1.plannedDate)
        assertEquals("18:30", t1.plannedTime)
        assertNull(t1.dueDate)
        assertFalse(t1.notify)
        assertEquals("monthly", t1.repeat)
        assertEquals(listOf("i-2"), t1.items.map { it.id })
        assertTrue(t1.items.single().done)

        assertEquals("done", result.first { it.id == "t-2" }.status)
        val created = result.first { it.id == "t-new" }
        assertEquals("Groceries", created.title)
        assertEquals(listOf("Eggs"), created.items.map { it.title })
    }

    @Test
    fun filtersSuggestionsCaseInsensitivelyAndCapsAtEight() {
        val suggestions = (1..12).map { ItemSuggestionDto("Item $it", 12 - it) } +
            listOf(ItemSuggestionDto("  MILK ", 99), ItemSuggestionDto("item 2", 50))
        val existing = listOf(TaskItemDto("e1", "milk", 0))

        val filtered = filterItemSuggestions(suggestions, existing, limit = 8)
        assertEquals(8, filtered.size)
        assertFalse(filtered.any { it.title.trim().equals("milk", ignoreCase = true) })
        assertEquals(8, filtered.map { it.title.trim().lowercase() }.toSet().size)
    }

    @Test
    fun alarmPlannerRespectsTimesNoPastClosedGithubAndNoDuplicates() {
        val nowMs = ZonedDateTime.of(2027, 1, 2, 10, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val tasks = listOf(
            // Default 20:00 plan reminder today (future)
            TaskDto(id = "t-default", title = "Plan default", plannedDate = "2027-01-02", notify = true, updatedAt = ""),
            // Explicit time in the past today -> skipped
            TaskDto(id = "t-past-plan", title = "Past plan", plannedDate = "2027-01-02", plannedTime = "09:30", notify = true, updatedAt = ""),
            // Deadline today 08:00 already passed -> skipped
            TaskDto(id = "t-past-deadline", title = "Past deadline", dueDate = "2027-01-02", updatedAt = ""),
            // Deadline tomorrow 08:00 -> scheduled
            TaskDto(id = "t-future-deadline", title = "Future deadline", dueDate = "2027-01-03", updatedAt = ""),
            // Explicit plan time tomorrow + deadline tomorrow
            TaskDto(id = "t-both", title = "Both", plannedDate = "2027-01-03", plannedTime = "14:15", dueDate = "2027-01-03", notify = true, updatedAt = ""),
            // Duplicate task id/time -> only one alarm
            TaskDto(id = "t-default", title = "Plan default dup", plannedDate = "2027-01-02", notify = true, updatedAt = ""),
            // notify = false -> no PLAN alarm
            TaskDto(id = "t-silent", title = "Silent", plannedDate = "2027-01-03", notify = false, updatedAt = ""),
            // Closed and GitHub tasks -> excluded
            TaskDto(id = "t-done", title = "Done", status = "done", plannedDate = "2027-01-03", dueDate = "2027-01-03", updatedAt = ""),
            TaskDto(id = "t-gh", title = "GH", externalSource = "github", plannedDate = "2027-01-03", dueDate = "2027-01-03", updatedAt = ""),
            // Already delivered -> skipped
            TaskDto(id = "t-delivered", title = "Delivered", plannedDate = "2027-01-02", plannedTime = "19:00", notify = true, updatedAt = ""),
        )
        val delivered = setOf(reminderKey("t-delivered", ReminderKind.PLAN, "2027-01-02", "19:00"))
        val alarms = planReminders(tasks, nowMs = nowMs, deliveredKeys = delivered, zone = BangkokZone)

        assertEquals(
            listOf(
                "t-default|PLAN|2027-01-02|20:00",
                "t-both|DEADLINE|2027-01-03|08:00",
                "t-future-deadline|DEADLINE|2027-01-03|08:00",
                "t-both|PLAN|2027-01-03|14:15",
            ),
            alarms.map { it.key },
        )
    }

    @Test
    fun alarmPlannerKeepsALateAlarmUntilItFiresOrTheGraceEnds() {
        val dueMs = ZonedDateTime.of(2027, 1, 2, 20, 0, 0, 0, BangkokZone).toInstant().toEpochMilli()
        val tasks = listOf(
            TaskDto(id = "t-late", title = "Late", plannedDate = "2027-01-02", notify = true, updatedAt = ""),
        )
        val key = reminderKey("t-late", ReminderKind.PLAN, "2027-01-02", "20:00")
        fun keys(nowMs: Long, scheduled: Set<String>, delivered: Set<String> = emptySet()) =
            planReminders(tasks, nowMs, delivered, BangkokZone, scheduled).map { it.key }

        assertEquals(listOf(key), keys(dueMs + 60_000L, scheduled = setOf(key)))
        assertEquals(emptyList<String>(), keys(dueMs + 60_000L, scheduled = emptySet()))
        assertEquals(emptyList<String>(), keys(dueMs + 60_000L, scheduled = setOf(key), delivered = setOf(key)))
        assertEquals(emptyList<String>(), keys(dueMs + LATE_ALARM_GRACE_MS + 1, scheduled = setOf(key)))
    }

    @Test
    fun everyItemTickIsQueuedInOrder() = runTest {
        val dao = db.outboxDao()
        enqueueSetTaskItemDone(dao, context, false, "t-1", "i-1", done = true, nowMs = 1L)
        enqueueSetTaskItemDone(dao, context, false, "t-1", "i-1", done = false, nowMs = 2L)

        val queued = dao.listAll().map {
            EverythingJson.decodeFromString<SetTaskItemDoneOutboxPayload>(it.payloadJson).done
        }
        assertEquals(listOf(true, false), queued)
    }

    @Test
    fun patch409RefetchesAndRetriesOnceAndDouble409DeadLettersWithoutBlocking() = runTest {
        val dao = db.outboxDao()
        val now = 1000L
        // 1. First PATCH hits 409, refetches rev=5, retries with expectedRev=5 -> 200.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "p-retry-ok",
                kind = OutboxKind.PATCH_TASK,
                payloadJson = EverythingJson.encodeToString(
                    PatchTaskOutboxPayload(taskId = "t-1", expectedRev = 2, title = "Renamed"),
                ),
                createdAtMs = now,
            ),
        )
        // 2. Second PATCH hits 409 twice -> dead-lettered, does not block third row.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "p-double-409",
                kind = OutboxKind.PATCH_TASK,
                payloadJson = EverythingJson.encodeToString(
                    PatchTaskOutboxPayload(taskId = "t-2", expectedRev = 1, title = "Stuck"),
                ),
                createdAtMs = now + 1,
            ),
        )
        // 3. Third row (reschedule) must still flush right after dead row.
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "r-after-dead",
                kind = OutboxKind.RESCHEDULE_TASK,
                payloadJson = EverythingJson.encodeToString(
                    RescheduleTaskOutboxPayload(taskId = "t-3", plannedDate = "2027-01-09"),
                ),
                createdAtMs = now + 2,
            ),
        )

        val taskJson1 = """{"task":{"id":"t-1","title":"Old","rev":5,"updatedAt":"2027-01-01T00:00:00Z"}}"""
        val taskJson2 = """{"task":{"id":"t-2","title":"Old2","rev":9,"updatedAt":"2027-01-01T00:00:00Z"}}"""
        val taskJson3 = """{"task":{"id":"t-3","title":"Three","plannedDate":"2027-01-09","rev":1,"updatedAt":"2027-01-01T00:00:00Z"}}"""

        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"conflict"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(taskJson1))
        server.enqueue(MockResponse().setResponseCode(200).setBody(taskJson1))
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"conflict"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(taskJson2))
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"conflict"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody(taskJson3))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 10)
        assertEquals(2, outcome.flushedCount)
        assertFalse(outcome.shouldRetry)
        assertEquals(1, dao.observeDeadCount().first())
        assertEquals("p-double-409", dao.listAll().single().idempotencyKey)

        val r1 = server.takeRequest()
        assertEquals("PATCH", r1.method)
        assertTrue(r1.body.readUtf8().contains(""""expectedRev":2"""))
        val r2 = server.takeRequest()
        assertEquals("GET", r2.method)
        assertEquals("/v1/tasks/t-1", r2.path)
        val r3 = server.takeRequest()
        assertEquals("PATCH", r3.method)
        assertTrue(r3.body.readUtf8().contains(""""expectedRev":5"""))
        server.takeRequest() // t-2 first 409
        server.takeRequest() // t-2 GET rev=9
        server.takeRequest() // t-2 second 409
        val r7 = server.takeRequest()
        assertEquals("POST", r7.method)
        assertEquals("/v1/tasks/t-3/reschedule", r7.path)
    }

    @Test
    fun replaysItemAddSetDoneAndRemove() = runTest {
        val dao = db.outboxDao()
        val now = 2000L
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "it-add",
                kind = OutboxKind.ADD_TASK_ITEM,
                payloadJson = EverythingJson.encodeToString(AddTaskItemOutboxPayload("t-1", "i-1", "Milk")),
                createdAtMs = now,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "it-done",
                kind = OutboxKind.SET_TASK_ITEM_DONE,
                payloadJson = EverythingJson.encodeToString(SetTaskItemDoneOutboxPayload("t-1", "i-1", true)),
                createdAtMs = now + 1,
            ),
        )
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "it-rm",
                kind = OutboxKind.REMOVE_TASK_ITEM,
                payloadJson = EverythingJson.encodeToString(RemoveTaskItemOutboxPayload("t-1", "i-1")),
                createdAtMs = now + 2,
            ),
        )
        val okTask = """{"task":{"id":"t-1","title":"List","rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}"""
        server.enqueue(MockResponse().setResponseCode(201).setBody(okTask))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okTask))
        server.enqueue(MockResponse().setResponseCode(200).setBody(okTask))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-02"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 10)
        assertEquals(3, outcome.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        assertEquals("/v1/tasks/t-1/items", server.takeRequest().path)
        val doneReq = server.takeRequest()
        assertEquals("PATCH", doneReq.method)
        assertEquals("/v1/tasks/t-1/items/i-1", doneReq.path)
        assertEquals("""{"done":true}""", doneReq.body.readUtf8())
        val rmReq = server.takeRequest()
        assertEquals("POST", rmReq.method)
        assertEquals("/v1/tasks/t-1/items/i-1/remove", rmReq.path)
    }
}
