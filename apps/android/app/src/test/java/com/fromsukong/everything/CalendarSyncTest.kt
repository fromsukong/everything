package com.fromsukong.everything

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.fromsukong.everything.calendar.CALENDAR_SYNC_ONE_DAY_MS
import com.fromsukong.everything.calendar.CalendarSyncOutcome
import com.fromsukong.everything.calendar.CalendarSyncRunner
import com.fromsukong.everything.calendar.CalendarSyncState
import com.fromsukong.everything.calendar.CalendarSyncStore
import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.buildDeviceCalendarSyncRequest
import com.fromsukong.everything.calendar.calendarSyncWindow
import com.fromsukong.everything.calendar.computeCalendarSyncHash
import com.fromsukong.everything.calendar.formatCalendarColorHex
import com.fromsukong.everything.calendar.formatCalendarLastSent
import com.fromsukong.everything.calendar.shouldUploadCalendarSync
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.UiPreferences
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class CalendarSyncTest {
    private lateinit var context: Context
    private lateinit var store: CalendarSyncStore
    private lateinit var server: MockWebServer
    private lateinit var api: EverythingApi

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        store = CalendarSyncStore(context)
        store.reset()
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
        deviceId = "android-cal-test",
    )

    @Test
    fun payloadBuilderWindowFiltersDeclinedMapsAssignmentsAndSortsDeterministically() {
        val today = LocalDate.of(2027, 1, 10)
        val (from, to) = calendarSyncWindow(today)
        assertEquals(LocalDate.of(2027, 1, 3), from)
        assertEquals(LocalDate.of(2027, 3, 11), to)

        val calA = DeviceCalendarInfo(
            id = 2L,
            displayName = "Project A",
            accountName = "owner@example.invalid",
            color = 0xFF3B82E0.toInt(),
            visible = true,
            accessLevel = 700,
            accountType = "com.google",
        )
        val calB = DeviceCalendarInfo(
            id = 1L,
            displayName = "Personal",
            accountName = "owner@example.invalid",
            color = 0xFF2F9E6A.toInt(),
            visible = false,
            accessLevel = 500,
            accountType = "local",
        )
        val timedStart = today.atTime(9, 0).atZone(BangkokZone).toInstant().toEpochMilli()
        val timedEnd = today.atTime(10, 0).atZone(BangkokZone).toInstant().toEpochMilli()
        val allDayStart = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val allDayEnd = today.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val tooEarlyStart = today.minusDays(20).atTime(9, 0).atZone(BangkokZone).toInstant().toEpochMilli()
        val tooEarlyEnd = today.minusDays(20).atTime(10, 0).atZone(BangkokZone).toInstant().toEpochMilli()

        val keptTimed = DeviceCalendarEvent(10L, 2L, "Project A", calA.color, "Standup", timedStart, timedEnd)
        val keptAllDay = DeviceCalendarEvent(20L, 1L, "Personal", calB.color, "Holiday", allDayStart, allDayEnd, allDay = true)
        val declined = DeviceCalendarEvent(30L, 2L, "Project A", calA.color, "Skipped", timedStart, timedEnd, isDeclined = true)
        val outOfWindow = DeviceCalendarEvent(40L, 2L, "Project A", calA.color, "Old", tooEarlyStart, tooEarlyEnd)
        val unknownCal = DeviceCalendarEvent(50L, 99L, "Missing", calA.color, "Ghost", timedStart, timedEnd)

        val req1 = buildDeviceCalendarSyncRequest(
            deviceId = "android-test",
            today = today,
            calendars = listOf(calA, calB),
            events = listOf(keptTimed, keptAllDay, declined, outOfWindow, unknownCal, keptTimed),
            keyCalendarIds = setOf(2L),
            calendarSpaceIds = mapOf(2L to "proj-a"),
        )
        val req2 = buildDeviceCalendarSyncRequest(
            deviceId = "android-test",
            today = today,
            calendars = listOf(calB, calA),
            events = listOf(keptAllDay, keptTimed),
            keyCalendarIds = setOf(2L),
            calendarSpaceIds = mapOf(2L to "proj-a"),
        )

        assertEquals(listOf(1L, 2L), req1.calendars.map { it.calendarId })
        assertEquals("#2F9E6A", req1.calendars[0].color)
        assertNull(req1.calendars[0].spaceId)
        assertFalse(req1.calendars[0].isKey)
        assertEquals("#3B82E0", req1.calendars[1].color)
        assertEquals("proj-a", req1.calendars[1].spaceId)
        assertTrue(req1.calendars[1].isKey)
        assertEquals("com.google", req1.calendars[1].accountType)

        assertEquals(listOf(20L, 10L), req1.events.map { it.eventId })
        assertEquals(computeCalendarSyncHash(req1), computeCalendarSyncHash(req2))

        val flippedKey = buildDeviceCalendarSyncRequest(
            deviceId = "android-test",
            today = today,
            calendars = listOf(calA, calB),
            events = listOf(keptTimed, keptAllDay),
            keyCalendarIds = emptySet(),
            calendarSpaceIds = mapOf(2L to "proj-a"),
        )
        assertNotEquals(computeCalendarSyncHash(req1), computeCalendarSyncHash(flippedKey))
        assertEquals("#00FF0A", formatCalendarColorHex(0xAA00FF0A.toInt()))
    }

    @Test
    fun shouldUploadRespectsHashDailyCadenceAndBackoff() {
        val now = 1_800_000_000_000L
        assertTrue(shouldUploadCalendarSync(CalendarSyncState(), "h1", now))
        val sent = CalendarSyncState(lastPayloadHash = "h1", lastSentAtMs = now)
        assertFalse(shouldUploadCalendarSync(sent, "h1", now + 10_000L))
        assertTrue(shouldUploadCalendarSync(sent, "h2", now + 10_000L))
        assertTrue(shouldUploadCalendarSync(sent, "h1", now + CALENDAR_SYNC_ONE_DAY_MS))
        val deferred = CalendarSyncState(deferUntilMs = now + 60_000L)
        assertFalse(shouldUploadCalendarSync(deferred, "h1", now + 10_000L))
        assertTrue(shouldUploadCalendarSync(deferred, "h1", now + 60_000L))
        assertTrue(shouldUploadCalendarSync(deferred, "h1", now + 10_000L, force = true))

        val sameDay = Instant.parse("2027-01-10T03:15:00Z")
        assertEquals("10:15", formatCalendarLastSent(sameDay.toEpochMilli(), sameDay))
        val prevDay = Instant.parse("2027-01-09T03:15:00Z")
        assertEquals("Jan 9, 10:15", formatCalendarLastSent(prevDay.toEpochMilli(), sameDay))
    }

    @Test
    fun runnerSkipsWithoutPermissionDedupesUnchangedAndHandles403And404() = runTest {
        val now = Instant.parse("2027-01-10T03:00:00Z").toEpochMilli()
        val cal = DeviceCalendarInfo(1L, "Project A", "acct@example.invalid", 0xFF3B82E0.toInt(), true, 700, "com.google")
        val evStart = now + 3_600_000L
        val evEnd = evStart + 3_600_000L
        val ev = DeviceCalendarEvent(1L, 1L, "Project A", cal.color, "Sync Check", evStart, evEnd)

        // Without permission: zero HTTP requests.
        val skipped = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = false,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(ev) },
            prefs = UiPreferences(),
            store = store,
            api = api,
            nowMs = now,
        )
        assertEquals(CalendarSyncOutcome.Skipped, skipped)
        assertEquals(0, server.requestCount)

        // 200 uploads once, skips duplicate unchanged run.
        server.enqueue(MockResponse().setResponseCode(200).setBody("""{"calendars":1,"events":1}"""))
        val uploaded = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(ev) },
            prefs = UiPreferences(keyCalendarIds = setOf(1L), calendarSpaceIds = mapOf(1L to "proj-a")),
            store = store,
            api = api,
            nowMs = now,
        )
        assertEquals(CalendarSyncOutcome.Uploaded(now), uploaded)
        assertEquals(now, store.load().lastSentAtMs)
        assertNull(store.load().lastError)

        val unchanged = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(ev) },
            prefs = UiPreferences(keyCalendarIds = setOf(1L), calendarSpaceIds = mapOf(1L to "proj-a")),
            store = store,
            api = api,
            nowMs = now + 60_000L,
        )
        assertEquals(CalendarSyncOutcome.Skipped, unchanged)
        assertEquals(1, server.requestCount)

        // Assignment change triggers a new upload -> 403 stores message and backs off.
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error":"forbidden"}"""))
        val forbidden = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(ev) },
            prefs = UiPreferences(keyCalendarIds = emptySet()),
            store = store,
            api = api,
            nowMs = now + 120_000L,
        )
        assertEquals(CalendarSyncOutcome.MissingWriteScope, forbidden)
        assertEquals(CalendarSyncStore.MISSING_WRITE_CALENDAR_MESSAGE, store.load().lastError)

        // 404 clears warning message and backs off without throwing.
        store.clearBackoff()
        server.enqueue(MockResponse().setResponseCode(404).setBody("""{"error":"not found"}"""))
        val missingApi = CalendarSyncRunner.syncIfNeeded(
            config = testConfig(),
            hasPermission = true,
            readCalendars = { listOf(cal) },
            readEvents = { _, _ -> listOf(ev) },
            prefs = UiPreferences(keyCalendarIds = emptySet()),
            store = store,
            api = api,
            nowMs = now + 180_000L,
        )
        assertEquals(CalendarSyncOutcome.MissingApi, missingApi)
        assertNull(store.load().lastError)
    }
}
