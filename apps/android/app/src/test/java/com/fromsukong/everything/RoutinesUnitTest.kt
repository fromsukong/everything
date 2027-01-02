package com.fromsukong.everything

import com.fromsukong.everything.data.OutboxDao
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.SnapshotEntity
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.routines.PutRoutineRequest
import com.fromsukong.everything.routines.RoutineDto
import com.fromsukong.everything.routines.RoutinesApi
import com.fromsukong.everything.routines.formatRoutineDaysSummary
import com.fromsukong.everything.routines.routineBandsForDay
import com.fromsukong.everything.routines.validateRoutineDraft
import com.fromsukong.everything.ui.MainUiState
import com.fromsukong.everything.ui.ROUTINES_CACHE_KEY
import com.fromsukong.everything.ui.RoutinesController
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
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

@OptIn(ExperimentalCoroutinesApi::class)
class RoutinesUnitTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig(): ServerConfig = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "test-token",
        deviceId = "dev-1",
    )

    @Test
    fun sameDayAndMidnight2400BandsDoNotSpill() {
        val focus = RoutineDto("r-focus", "Focus block", "#1E44E8", listOf(1, 3, 5), "09:00", "12:00")
        val evening = RoutineDto("r-eve", "Wind down", "#6D28D9", listOf(1), "21:00", "24:00")

        val mon = routineBandsForDay(listOf(focus, evening), 1)
        assertEquals(2, mon.size)
        assertEquals(540, mon[0].startMinute)
        assertEquals(720, mon[0].endMinute)
        assertFalse(mon[0].isContinuation)
        assertEquals(1260, mon[1].startMinute)
        assertEquals(1440, mon[1].endMinute)

        // 24:00 does NOT spill into Tuesday.
        val tue = routineBandsForDay(listOf(focus, evening), 2)
        assertTrue(tue.isEmpty())
    }

    @Test
    fun midnightCrossingBandShowsOnBothDaysIncludingSundayToMondayWrap() {
        val sleep = RoutineDto("r-sleep", "Rest", "#0F766E", listOf(7), "22:30", "06:30")

        val sun = routineBandsForDay(listOf(sleep), 7)
        assertEquals(1, sun.size)
        assertEquals(22 * 60 + 30, sun[0].startMinute)
        assertEquals(24 * 60, sun[0].endMinute)
        assertFalse(sun[0].isContinuation)

        val mon = routineBandsForDay(listOf(sleep), 1)
        assertEquals(1, mon.size)
        assertEquals(0, mon[0].startMinute)
        assertEquals(6 * 60 + 30, mon[0].endMinute)
        assertTrue(mon[0].isContinuation)

        assertTrue(routineBandsForDay(listOf(sleep), 6).isEmpty())
        assertTrue(routineBandsForDay(listOf(sleep), 2).isEmpty())
    }

    @Test
    fun dailyMidnightCrossingProducesBothTailAndStartOnSameDay() {
        val sleep = RoutineDto("r-sleep", "Rest", "#0F766E", listOf(1, 2, 3, 4, 5, 6, 7), "23:00", "07:00")
        val wed = routineBandsForDay(listOf(sleep), 3)
        assertEquals(2, wed.size)
        assertEquals(0 to 420, wed[0].startMinute to wed[0].endMinute)
        assertTrue(wed[0].isContinuation)
        assertEquals(1380 to 1440, wed[1].startMinute to wed[1].endMinute)
        assertFalse(wed[1].isContinuation)
    }

    @Test
    fun endingAtZeroZeroOnlyShowsOnStartDayAndInvalidEntriesIgnored() {
        val late = RoutineDto("r-late", "Reading", "#B45309", listOf(2), "23:30", "00:00")
        assertEquals(1, routineBandsForDay(listOf(late), 2).size)
        assertTrue(routineBandsForDay(listOf(late), 3).isEmpty())

        val same = RoutineDto("r-same", "Bad", "#1E44E8", listOf(1), "08:00", "08:00")
        val malformed = RoutineDto("r-mal", "Bad2", "nope", listOf(1), "25:00", "09:00")
        assertTrue(routineBandsForDay(listOf(same, malformed), 1).isEmpty())

        val fallbackColor = RoutineDto("r-col", "Walk", "not-hex", listOf(1), "07:00", "08:00")
        assertEquals("#1E44E8", routineBandsForDay(listOf(fallbackColor), 1).single().colorHex)
    }

    @Test
    fun validationAndDaySummaryAndRedactedToString() {
        assertNull(validateRoutineDraft("Focus", "#1E44E8", listOf(1, 2), "22:00", "06:00"))
        assertNull(validateRoutineDraft("Evening", "#0F766E", listOf(1), "20:00", "24:00"))
        assertNotNull(validateRoutineDraft("   ", "#1E44E8", listOf(1), "09:00", "10:00"))
        assertNotNull(validateRoutineDraft("Focus", "#1E44E8", emptyList(), "09:00", "10:00"))
        assertNotNull(validateRoutineDraft("Focus", "#1E44E8", listOf(1), "09:00", "09:00"))

        assertEquals("Every day", formatRoutineDaysSummary(listOf(7, 6, 5, 4, 3, 2, 1)))
        assertEquals("Weekdays", formatRoutineDaysSummary(listOf(1, 2, 3, 4, 5)))
        assertEquals("Weekends", formatRoutineDaysSummary(listOf(6, 7)))
        assertEquals("Mon, Wed", formatRoutineDaysSummary(listOf(3, 1)))

        val dto = RoutineDto("r1", "Secret Routine Title", "#1E44E8", listOf(1), "09:00", "10:00")
        assertFalse(dto.toString().contains("Secret Routine Title"))
        assertTrue(dto.toString().contains("<redacted>"))
        val req = PutRoutineRequest("Secret Routine Title", "#1E44E8", listOf(1), "09:00", "10:00")
        assertFalse(req.toString().contains("Secret Routine Title"))
        assertTrue(req.toString().contains("<redacted>"))
    }

    @Test
    fun routinesApiListPutDeleteAndRedactedErrors() = runTest {
        server.enqueue(
            MockResponse().setBody(
                """{"routines":[{"id":"r1","title":"Deep work","color":"#1E44E8","days":[1,2,3,4,5],"startTime":"09:00","endTime":"12:00"}]}""",
            ),
        )
        server.enqueue(
            MockResponse().setBody(
                """{"routine":{"id":"r1","title":"Focus","color":"#0F766E","days":[1,3],"startTime":"08:00","endTime":"11:00"}}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(204))
        server.enqueue(MockResponse().setResponseCode(400).setBody("""{"error":"Secret title rejected"}"""))

        val api = RoutinesApi(OkHttpClient())
        val cfg = testConfig()

        val listed = api.listRoutines(cfg).getOrThrow()
        assertEquals(1, listed.size)
        assertEquals("GET", server.takeRequest().method)

        val putRes = api.putRoutine(cfg, "r1", PutRoutineRequest("Focus", "#0F766E", listOf(1, 3), "08:00", "11:00")).getOrThrow()
        assertEquals("Focus", putRes.title)
        val putReq = server.takeRequest()
        assertEquals("PUT", putReq.method)
        assertEquals("/v1/routines/r1", putReq.path)
        assertTrue(putReq.body.readUtf8().contains(""""startTime":"08:00""""))

        api.deleteRoutine(cfg, "r1").getOrThrow()
        val delReq = server.takeRequest()
        assertEquals("DELETE", delReq.method)
        assertEquals("/v1/routines/r1", delReq.path)

        val err = api.listRoutines(cfg).exceptionOrNull()!!
        assertFalse(err.message.orEmpty().contains("Secret"))
    }

    @Test
    fun controllerCachesOfflineAndHidesOn404WithoutError() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val dao = FakeRoutinesDao()
        val state = MutableStateFlow(MainUiState(config = testConfig()))
        val controller = RoutinesController(state, TestScope(dispatcher), dao, RoutinesApi(OkHttpClient()))

        // 1. Refresh populates state and cache
        server.enqueue(
            MockResponse().setBody(
                """{"routines":[{"id":"r1","title":"Morning","color":"#15803D","days":[1,2],"startTime":"07:00","endTime":"09:00"}]}""",
            ),
        )
        controller.refresh()
        waitUntil(dispatcher) { !state.value.routines.loading && state.value.routines.items.isNotEmpty() }
        assertTrue(state.value.routines.supported)
        assertEquals(1, state.value.routines.items.size)
        assertNotNull(dao.snapshots[ROUTINES_CACHE_KEY])

        // 2. Fresh controller loads from cache
        val state2 = MutableStateFlow(MainUiState(config = testConfig()))
        val controller2 = RoutinesController(state2, TestScope(dispatcher), dao, RoutinesApi(OkHttpClient()))
        controller2.loadCached()
        advanceUntilIdle()
        assertEquals("Morning", state2.value.routines.items.single().title)

        // 3. 404 hides feature silently without error
        server.enqueue(MockResponse().setResponseCode(404))
        controller2.openSheet(null)
        controller2.refresh()
        waitUntil(dispatcher) { !state2.value.routines.loading && !state2.value.routines.supported }
        assertFalse(state2.value.routines.supported)
        assertNull(state2.value.routines.error)
        assertNull(state2.value.routines.sheet)
    }

    private suspend fun waitUntil(
        dispatcher: kotlinx.coroutines.test.TestDispatcher,
        timeoutMs: Long = 5_000L,
        condition: () -> Boolean,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            dispatcher.scheduler.runCurrent()
            if (condition()) return
            Thread.sleep(20L)
        }
        dispatcher.scheduler.runCurrent()
    }

    private class FakeRoutinesDao : OutboxDao {
        val snapshots = mutableMapOf<String, SnapshotEntity>()
        override suspend fun insertIgnore(entry: OutboxEntity): Long = 0L
        override suspend fun findByIdempotencyKey(key: String): OutboxEntity? = null
        override suspend fun replaceRow(id: Long, kind: String, payloadJson: String, notBeforeMs: Long) = Unit
        override suspend fun listPending(nowMs: Long, limit: Int): List<OutboxEntity> = emptyList()
        override suspend fun listAll(): List<OutboxEntity> = emptyList()
        override fun observePendingRows(): Flow<List<OutboxEntity>> = emptyFlow()
        override fun observePendingCount(): Flow<Int> = emptyFlow()
        override fun observeDeadCount(): Flow<Int> = emptyFlow()
        override suspend fun deleteById(id: Long) = Unit
        override suspend fun deleteByIdempotencyKey(key: String) = Unit
        override suspend fun deleteByIdempotencyKeys(keys: List<String>) = Unit
        override suspend fun markReadyNow(key: String) = Unit
        override suspend fun recordFailure(id: Long, error: String) = Unit
        override suspend fun recordLastError(id: Long, error: String) = Unit
        override suspend fun markDead(id: Long, error: String) = Unit
        override suspend fun deferRow(id: Long, notBeforeMs: Long, error: String) = Unit
        override suspend fun wakeMoneyRows() = Unit
        override suspend fun retryDead() = Unit
        override suspend fun discardDead() = Unit
        override suspend fun upsertSnapshot(snapshot: SnapshotEntity) { snapshots[snapshot.key] = snapshot }
        override suspend fun getSnapshot(key: String): SnapshotEntity? = snapshots[key]
        override fun observeSnapshot(key: String): Flow<SnapshotEntity?> = emptyFlow()
    }
}
