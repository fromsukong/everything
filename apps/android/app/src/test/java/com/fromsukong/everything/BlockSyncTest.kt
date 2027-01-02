package com.fromsukong.everything

import android.content.Context
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.request.ReadRecordsRequest
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.data.BlocksListResponse
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.RemoveBlockOutboxPayload
import com.fromsukong.everything.data.ServerConfigStore
import com.fromsukong.everything.data.SkipBlockOutboxPayload
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.health.HealthConnectGateway
import com.fromsukong.everything.health.HealthConnectReader
import com.fromsukong.everything.sync.SyncWorker
import com.fromsukong.everything.ui.SNAPSHOT_BLOCKS_KEY
import com.fromsukong.everything.ui.refreshBlocksSnapshot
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
class BlockSyncTest {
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
        configStore.save(server.url("/").toString().trimEnd('/'), "test-token", "dev-1")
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
    fun refreshBlocksSnapshotQueriesWindowAndTreats403And404AsEmpty() = runTest {
        val dao = db.outboxDao()
        val nowMs = ZonedDateTime.of(2027, 1, 10, 12, 0, 0, 0, com.fromsukong.everything.data.BangkokZone).toInstant().toEpochMilli()

        // 200 caches blocks
        server.enqueue(MockResponse().setResponseCode(200).setBody(
            """{"blocks":[{"id":"b1","title":"Focus","startIso":"2027-01-10T09:00:00+07:00","endIso":"2027-01-10T10:00:00+07:00","date":"2027-01-10","rev":0,"seriesStartIso":"2027-01-10T09:00:00+07:00"}]}""",
        ))
        refreshBlocksSnapshot(api, dao, configStore.load(), nowMs)
        val req = server.takeRequest()
        assertEquals("/v1/blocks?from=2027-01-03&to=2027-02-07", req.path)
        val saved = EverythingJson.decodeFromString<BlocksListResponse>(dao.getSnapshot(SNAPSHOT_BLOCKS_KEY)!!.payloadJson)
        assertEquals(listOf("b1"), saved.blocks.map { it.id })

        // 403 -> empty snapshot
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
        refreshBlocksSnapshot(api, dao, configStore.load(), nowMs)
        val after403 = EverythingJson.decodeFromString<BlocksListResponse>(dao.getSnapshot(SNAPSHOT_BLOCKS_KEY)!!.payloadJson)
        assertTrue(after403.blocks.isEmpty())

        // 404 -> empty snapshot
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        refreshBlocksSnapshot(api, dao, configStore.load(), nowMs)
        val after404 = EverythingJson.decodeFromString<BlocksListResponse>(dao.getSnapshot(SNAPSHOT_BLOCKS_KEY)!!.payloadJson)
        assertTrue(after404.blocks.isEmpty())
    }

    @Test
    fun replaysFourBlockOutboxKindsAndDrops404SilentlyOnPatchRemoveSkip() = runTest {
        val dao = db.outboxDao()
        val now = 100_000L
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:c", kind = OutboxKind.CREATE_BLOCK, payloadJson = EverythingJson.encodeToString(
            CreateBlockRequest("b1", "Focus", null, "proj-a", "2027-01-10T09:00:00+07:00", "2027-01-10T10:00:00+07:00", "daily"),
        ), createdAtMs = now))
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:p", kind = OutboxKind.PATCH_BLOCK, payloadJson = EverythingJson.encodeToString(
            PatchBlockOutboxPayload("b1", title = "Deep", setParaItemId = true, paraItemId = null),
        ), createdAtMs = now + 1))
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:s", kind = OutboxKind.SKIP_BLOCK, payloadJson = EverythingJson.encodeToString(
            SkipBlockOutboxPayload("b1", "2027-01-11"),
        ), createdAtMs = now + 2))
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:r", kind = OutboxKind.REMOVE_BLOCK, payloadJson = EverythingJson.encodeToString(
            RemoveBlockOutboxPayload("b1"),
        ), createdAtMs = now + 3))

        val blockJson = """{"block":{"id":"b1","title":"Focus","startIso":"2027-01-10T09:00:00+07:00","endIso":"2027-01-10T10:00:00+07:00","date":"2027-01-10","rev":0}}"""
        server.enqueue(MockResponse().setResponseCode(201).setBody(blockJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody(blockJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"skipped":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"deleted":true}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-10"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val outcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 10)
        assertEquals(4, outcome.flushedCount)
        assertTrue(dao.listAll().isEmpty())

        val rCreate = server.takeRequest()
        val rPatch = server.takeRequest()
        val rSkip = server.takeRequest()
        val rRemove = server.takeRequest()
        assertEquals("POST", rCreate.method)
        assertEquals("/v1/blocks", rCreate.path)
        assertEquals("PATCH", rPatch.method)
        assertEquals("/v1/blocks/b1", rPatch.path)
        assertTrue(rPatch.body.readUtf8().contains(""""paraItemId":null"""))
        assertEquals("POST", rSkip.method)
        assertEquals("/v1/blocks/b1/skip", rSkip.path)
        assertEquals("""{"date":"2027-01-11"}""", rSkip.body.readUtf8())
        assertEquals("POST", rRemove.method)
        assertEquals("/v1/blocks/b1/remove", rRemove.path)
        server.takeRequest() // /v1/today
        server.takeRequest() // /v1/tasks?limit=200
        server.takeRequest() // /v1/blocks

        // 404 on patch / skip / remove drops silently without dead rows or retry
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:p404", kind = OutboxKind.PATCH_BLOCK, payloadJson = EverythingJson.encodeToString(
            PatchBlockOutboxPayload("gone", title = "X"),
        ), createdAtMs = now + 20))
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:s404", kind = OutboxKind.SKIP_BLOCK, payloadJson = EverythingJson.encodeToString(
            SkipBlockOutboxPayload("gone", "2027-01-11"),
        ), createdAtMs = now + 21))
        dao.insertIgnore(OutboxEntity(idempotencyKey = "b:r404", kind = OutboxKind.REMOVE_BLOCK, payloadJson = EverythingJson.encodeToString(
            RemoveBlockOutboxPayload("gone"),
        ), createdAtMs = now + 22))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"todayDateBkk":"2027-01-10"}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"tasks":[]}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"blocks":[]}"""))

        val dropOutcome = SyncWorker.syncNow(context, api, dao, configStore, unavailableHealth, nowMs = now + 30)
        assertFalse(dropOutcome.shouldRetry)
        assertNull(dropOutcome.errorMessage)
        assertTrue(dao.listAll().isEmpty())
        assertEquals(0, dao.observeDeadCount().first())
    }
}
