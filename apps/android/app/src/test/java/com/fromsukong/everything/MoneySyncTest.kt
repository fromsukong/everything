package com.fromsukong.everything

import android.content.Context
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.money.MoneyNotificationItem
import com.fromsukong.everything.money.MoneyStatementJson
import com.fromsukong.everything.money.MoneyStatementRequest
import com.fromsukong.everything.money.ParsedStatement
import com.fromsukong.everything.money.PostMoneyNotificationsRequest
import com.fromsukong.everything.money.StatementImport
import com.fromsukong.everything.sync.SyncWorker
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.reflect.KClass
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class MoneySyncTest {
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
        configStore.save(server.url("/").toString().trimEnd('/'), "test-token-value", "android-device-1")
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
        File(context.filesDir, "money").deleteRecursively()
    }

    private fun notificationRow(externalId: String, nowMs: Long): OutboxEntity = OutboxEntity(
        idempotencyKey = "money:$externalId",
        kind = OutboxKind.MONEY_NOTIFICATION,
        payloadJson = EverythingJson.encodeToString(
            MoneyNotificationItem(
                externalId = externalId,
                packageName = "com.example.bank",
                postedAt = "2027-01-01T00:00:00Z",
                title = "Synthetic title",
                text = "Synthetic body",
            ),
        ),
        createdAtMs = nowMs,
    )

    private suspend fun queueStatement(sha: String, nowMs: Long) {
        val statement = ParsedStatement(
            sha256 = sha,
            filename = "synthetic statement.pdf",
            sourcePackage = null,
            pageCount = 1,
            text = "Synthetic statement body",
        )
        StatementImport.queue(db.outboxDao(), context.filesDir, statement, nowMs = nowMs)
    }

    @Test
    fun money403DefersRowAndFollowingTaskStillSends() = runTest {
        val now = 1_000_000L
        val dao = db.outboxDao()
        val externalId = "c".repeat(64)
        val moneyRow = notificationRow(externalId, now)
        dao.insertIgnore(moneyRow)
        val taskId = UUID.randomUUID().toString()
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:create:$taskId",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = taskId, title = "Synthetic task")),
                createdAtMs = now + 1,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
        server.enqueue(
            MockResponse().setResponseCode(201).setBody(
                """{"task":{"id":"$taskId","title":"Synthetic task","status":"inbox","priority":3,"rev":0,"updatedAt":"2027-01-01T00:00:00Z"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertEquals(1, outcome.flushedCount)
        assertFalse(outcome.authFailed)
        assertFalse(outcome.shouldRetry)
        val deferred = dao.findByIdempotencyKey("money:$externalId")!!
        assertFalse(deferred.dead)
        assertEquals(0, deferred.retryCount)
        assertEquals(now + 6L * 60L * 60L * 1000L, deferred.notBeforeMs)
        assertEquals("Server token lacks write:money", deferred.lastError)
        assertTrue(dao.listPending(nowMs = now).isEmpty())
        assertEquals(listOf(deferred.id), dao.listPending(nowMs = now + 6L * 60L * 60L * 1000L).map { it.id })

        val moneyReq = server.takeRequest()
        assertEquals("/v1/money/notifications", moneyReq.path)
        val body = EverythingJson.decodeFromString<PostMoneyNotificationsRequest>(moneyReq.body.readUtf8())
        assertEquals("android-device-1", body.deviceId)
        assertEquals(1, body.items.size)
        assertEquals(externalId, body.items.single().externalId)
        assertEquals("/v1/tasks", server.takeRequest().path)
        assertEquals("/v1/today", server.takeRequest().path)
        assertEquals("/v1/tasks?limit=200", server.takeRequest().path)
        assertTrue(server.takeRequest().path.orEmpty().startsWith("/v1/blocks?"))
    }

    @Test
    fun money404DefersAndWakeMoneyRowsResetsDelay() = runTest {
        val now = 2_000_000L
        val dao = db.outboxDao()
        val externalId = "d".repeat(64)
        dao.insertIgnore(notificationRow(externalId, now))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertFalse(outcome.authFailed)
        assertFalse(outcome.shouldRetry)
        val row = dao.findByIdempotencyKey("money:$externalId")!!
        assertEquals(now + 6L * 60L * 60L * 1000L, row.notBeforeMs)
        assertEquals("Server has no money API", row.lastError)
        assertEquals("/v1/money/notifications", server.takeRequest().path)
        assertEquals("/v1/today", server.takeRequest().path)

        dao.wakeMoneyRows()
        assertEquals(0L, dao.findByIdempotencyKey("money:$externalId")!!.notBeforeMs)
    }

    @Test
    fun statement2xxDeletesStoredFileAndSendsCurrentDeviceId() = runTest {
        val now = 3_000_000L
        val dao = db.outboxDao()
        val sha = "e".repeat(64)
        queueStatement(sha, now)
        val file = StatementImport.statementFile(context.filesDir, sha)
        assertTrue(file.isFile)
        server.enqueue(MockResponse().setResponseCode(201).setBody("{}"))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertEquals(1, outcome.flushedCount)
        assertFalse(file.exists())
        assertTrue(dao.listAll().isEmpty())
        val req = server.takeRequest()
        assertEquals("/v1/money/statements", req.path)
        val payload = MoneyStatementJson.decodeFromString<MoneyStatementRequest>(req.body.readUtf8())
        assertEquals("android-device-1", payload.deviceId)
        assertEquals(sha, payload.sha256)
        assertEquals("synthetic statement.pdf", payload.filename)
        assertNull(payload.sourcePackage)
        assertEquals(1, payload.pageCount)
        assertEquals("Synthetic statement body", payload.text)
        assertEquals("/v1/today", server.takeRequest().path)
    }

    @Test
    fun statement500KeepsStoredFileAndRowForRetry() = runTest {
        val now = 4_000_000L
        val dao = db.outboxDao()
        val sha = "f".repeat(64)
        queueStatement(sha, now)
        val file = StatementImport.statementFile(context.filesDir, sha)
        server.enqueue(MockResponse().setResponseCode(503).setBody("""{"error":"down"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertTrue(outcome.shouldRetry)
        assertFalse(outcome.authFailed)
        val row = dao.findByIdempotencyKey("stmt:$sha")!!
        assertEquals(1, row.retryCount)
        assertFalse(row.dead)
        assertEquals("Money request failed (HTTP 503)", row.lastError)
        assertTrue(file.isFile)
        assertEquals(1, server.requestCount)
        assertEquals("/v1/money/statements", server.takeRequest().path)
    }

    @Test
    fun permanent400MarksDeadSanitizesErrorKeepsFileAndDiscardSkipsMoney() = runTest {
        val now = 5_000_000L
        val dao = db.outboxDao()
        val sha = "1".repeat(64)
        queueStatement(sha, now)
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "dead-task",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = """{"title":"Synthetic task"}""",
                createdAtMs = now + 1,
                dead = true,
            ),
        )
        val file = StatementImport.statementFile(context.filesDir, sha)
        server.enqueue(
            MockResponse().setResponseCode(400).setBody(
                """{"error":"Synthetic statement body synthetic statement.pdf"}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-01"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertFalse(outcome.shouldRetry)
        assertFalse(outcome.authFailed)
        val row = dao.findByIdempotencyKey("stmt:$sha")!!
        assertTrue(row.dead)
        assertEquals("Money request rejected (HTTP 400)", row.lastError)
        assertFalse(row.lastError.orEmpty().contains("Synthetic"))
        assertFalse(row.lastError.orEmpty().contains(".pdf"))
        assertTrue(file.isFile)

        dao.discardDead()
        assertNull(dao.findByIdempotencyKey("dead-task"))
        assertNotNull(dao.findByIdempotencyKey("stmt:$sha"))
        assertTrue(file.isFile)
    }

    @Test
    fun money401UsesExistingAuthBehaviourAndStopsRun() = runTest {
        val now = 6_000_000L
        val dao = db.outboxDao()
        val externalId = "2".repeat(64)
        dao.insertIgnore(notificationRow(externalId, now))
        val taskId = UUID.randomUUID().toString()
        dao.insertIgnore(
            OutboxEntity(
                idempotencyKey = "task:create:$taskId",
                kind = OutboxKind.CREATE_TASK,
                payloadJson = EverythingJson.encodeToString(CreateTaskRequest(id = taskId, title = "Synthetic task")),
                createdAtMs = now + 1,
            ),
        )
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":"unauthorized"}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now)

        assertTrue(outcome.authFailed)
        assertFalse(outcome.shouldRetry)
        assertEquals("Check your server token (HTTP 401)", outcome.errorMessage)
        assertEquals(1, server.requestCount)
        val row = dao.findByIdempotencyKey("money:$externalId")!!
        assertFalse(row.dead)
        assertEquals("Check your server token (HTTP 401)", row.lastError)
        assertNotNull(dao.findByIdempotencyKey("task:create:$taskId"))
        assertEquals(2, dao.listAll().size)
    }
}
