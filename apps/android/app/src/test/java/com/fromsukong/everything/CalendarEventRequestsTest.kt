package com.fromsukong.everything

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.CalendarEventRequestRunner
import com.fromsukong.everything.calendar.CalendarEventRequestStore
import com.fromsukong.everything.calendar.CalendarSyncOutcome
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.EventRepeat
import com.fromsukong.everything.calendar.NewCalendarEventDraft
import com.fromsukong.everything.calendar.PendingCalendarEventRequestDto
import com.fromsukong.everything.calendar.PrefsCalendarEventRequestStore
import com.fromsukong.everything.calendar.toCalendarEventDraft
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.UiPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CalendarEventRequestsTest {
    private lateinit var context: Context
    private lateinit var syncStore: CalendarSyncStore
    private lateinit var reqStore: PrefsCalendarEventRequestStore
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        syncStore = CalendarSyncStore(context)
        syncStore.reset()
        context.getSharedPreferences("everything_calendar_event_requests", Context.MODE_PRIVATE)
            .edit().clear().commit()
        reqStore = PrefsCalendarEventRequestStore(context)
        server = MockWebServer()
        server.start()
        api = EverythingApi(
            OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .readTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(5, TimeUnit.SECONDS)
                .build(),
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun testConfig() = ServerConfig(
        baseUrl = server.url("/").toString().trimEnd('/'),
        bearerToken = "ev_test_token_012345678901234567890123",
        deviceId = "pixel",
    )

    @Test
    fun withoutWritePermissionLeavesRequestsPendingAndMakesNoHttpCalls() = runTest {
        var inserts = 0
        val outcome = CalendarEventRequestRunner.processPending(
            config = testConfig(),
            api = api,
            hasWritePermission = false,
            insertEvent = { inserts += 1; Result.success(99L) },
            store = reqStore,
        )
        assertEquals(0, outcome.insertedCount)
        assertEquals(0, inserts)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun storesEventIdBeforeReportingSoFailedReportNeverInsertsTwice() = runTest {
        val pendingJson = """
            {"requests":[{
              "id":"req-1",
              "calendarKey":"pixel:7",
              "title":"Team Coffee",
              "date":"2027-01-12",
              "startTime":"10:30",
              "durationMinutes":45,
              "repeat":"weekly",
              "contactIds":["c-1"]
            }]}
        """.trimIndent()
        val insertedDrafts = mutableListOf<NewCalendarEventDraft>()
        val eventsLog = mutableListOf<String>()

        val recordingStore = object : CalendarEventRequestStore {
            override fun getInsertedEventId(requestId: String): Long? =
                reqStore.getInsertedEventId(requestId)

            override fun saveInsertedEventId(requestId: String, eventId: Long): Boolean {
                eventsLog += "saved:$requestId=$eventId"
                return reqStore.saveInsertedEventId(requestId, eventId)
            }
        }

        // Pass 1: GET pending -> insert succeeds -> store persisted -> POST result fails with 500.
        server.enqueue(MockResponse().setResponseCode(200).setBody(pendingJson))
        server.enqueue(MockResponse().setResponseCode(500).setBody("""{"error":"boom"}"""))

        val first = CalendarEventRequestRunner.processPending(
            config = testConfig(),
            api = api,
            hasWritePermission = true,
            insertEvent = { draft ->
                insertedDrafts += draft
                eventsLog += "inserted"
                Result.success(4242L)
            },
            store = recordingStore,
        )
        assertEquals(1, first.insertedCount)
        assertEquals(0, first.reportedCount)
        assertEquals(1, first.failedReportCount)
        assertEquals(listOf("inserted", "saved:req-1=4242"), eventsLog)
        assertEquals(4242L, reqStore.getInsertedEventId("req-1"))
        assertEquals(1, insertedDrafts.size)
        assertEquals(7L, insertedDrafts[0].calendarId)
        assertEquals(EventRepeat.WEEKLY, insertedDrafts[0].repeat)

        val getReq1 = server.takeRequest()
        assertEquals("GET", getReq1.method)
        assertTrue(getReq1.path!!.contains("status=pending"))
        assertTrue(getReq1.path!!.contains("deviceId=pixel"))
        val postReq1 = server.takeRequest()
        assertEquals("POST", postReq1.method)
        assertEquals("/v1/calendar/event-requests/req-1/result", postReq1.path)
        assertTrue(postReq1.body.readUtf8().contains(""""eventId":4242"""))

        // Pass 2: server still lists req-1 pending -> must NOT insert again, just re-POST eventId 4242.
        server.enqueue(MockResponse().setResponseCode(200).setBody(pendingJson))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"request":{"id":"req-1","status":"created"}}"""))

        val second = CalendarEventRequestRunner.processPending(
            config = testConfig(),
            api = api,
            hasWritePermission = true,
            insertEvent = { draft ->
                insertedDrafts += draft
                Result.success(9999L)
            },
            store = recordingStore,
        )
        assertEquals(0, second.insertedCount)
        assertEquals(1, second.reportedCount)
        assertEquals(0, second.failedReportCount)
        assertEquals(1, insertedDrafts.size)
        server.takeRequest() // GET
        val postReq2 = server.takeRequest()
        assertTrue(postReq2.body.readUtf8().contains(""""eventId":4242"""))
    }

    @Test
    fun syncIfNeededInsertsPendingBeforeReadingEventsAndIncludesNewEventInUpload() = runTest {
        val now = Instant.parse("2027-01-10T03:00:00Z").toEpochMilli()
        val cal = DeviceCalendarInfo(1L, "Work", "acct@example.invalid", 0xFF3B82E0.toInt(), true, 700, "com.google")
        val events = mutableListOf<DeviceCalendarEvent>()

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"requests":[{"id":"req-sync","calendarKey":"pixel:1","title":"New Sync Event","date":"2027-01-10","startTime":"14:00","durationMinutes":60,"repeat":"once","contactIds":[]}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"request":{"id":"req-sync","status":"created"}}"""))
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"calendars":1,"events":1}"""))

        val outcome = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> events.toList() },
            prefs = UiPreferences(),
            store = syncStore,
            api = api,
            nowMs = now,
            hasWritePermission = true,
            insertEvent = { draft ->
                val startMs = draft.date.atTime(draft.startTime).atZone(BangkokZone).toInstant().toEpochMilli()
                val endMs = startMs + draft.durationMinutes * 60_000L
                events += DeviceCalendarEvent(888L, draft.calendarId, "Work", cal.color, draft.title, startMs, endMs)
                Result.success(888L)
            },
            requestStore = reqStore,
        )

        assertEquals(CalendarSyncOutcome.Uploaded(now), outcome)
        server.takeRequest() // GET pending
        server.takeRequest() // POST result
        val syncReq = server.takeRequest()
        assertEquals("/v1/calendar/device-sync", syncReq.path)
        assertTrue(syncReq.body.readUtf8().contains(""""eventId":888"""))
    }

    @Test
    fun invalidDraftReportsFailedAndConflictIsTerminal() = runTest {
        assertNull(
            toCalendarEventDraft(
                PendingCalendarEventRequestDto("r", "other:1", "Title", "2027-01-10", "09:00", 30),
                "pixel",
            ),
        )
        val good = toCalendarEventDraft(
            PendingCalendarEventRequestDto("r", "pixel:3", "Standup", "2027-01-10", "09:15", 30, "weekdays"),
            "pixel",
        )
        assertEquals(LocalDate.of(2027, 1, 10), good?.date)
        assertEquals(LocalTime.of(9, 15), good?.startTime)
        assertEquals(EventRepeat.WEEKDAYS, good?.repeat)

        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"requests":[{"id":"req-bad","calendarKey":"other:1","title":"Wrong Device","date":"2027-01-10","startTime":"09:00","durationMinutes":30}]}""",
            ),
        )
        server.enqueue(MockResponse().setResponseCode(409).setBody("""{"error":"cancelled"}"""))
        val out = CalendarEventRequestRunner.processPending(
            config = testConfig(),
            api = api,
            hasWritePermission = true,
            insertEvent = { Result.success(1L) },
            store = reqStore,
        )
        assertEquals(0, out.insertedCount)
        assertEquals(1, out.reportedCount)
        assertEquals(0, out.failedReportCount)
    }
}
