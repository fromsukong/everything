package com.fromsukong.everything

import com.fromsukong.everything.data.CreateTaskRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HealthResponse
import com.fromsukong.everything.data.ParaListResponse
import com.fromsukong.everything.data.SleepLogRequest
import com.fromsukong.everything.data.SleepNightDto
import com.fromsukong.everything.data.TodayResponse
import com.fromsukong.everything.data.WeightEntryDto
import com.fromsukong.everything.data.WeightLogRequest
import com.fromsukong.everything.data.formatDurationMinutes
import com.fromsukong.everything.data.formatWeightDeltaKg
import com.fromsukong.everything.data.isAllowedServerUrl
import com.fromsukong.everything.data.issueBadgeLabel
import com.fromsukong.everything.data.sleepDurationMinutes
import com.fromsukong.everything.data.sleepProgressFraction
import com.fromsukong.everything.data.weightDeltaKg
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelsTest {
    @Test
    fun decodesHealthResponseWithExtraFields() {
        val raw = """{"ok":true,"service":"everything-server","runtime":"rust-axum-sqlite"}"""
        val parsed = EverythingJson.decodeFromString<HealthResponse>(raw)
        assertTrue(parsed.ok)
    }

    @Test
    fun decodesTodayResponseWithTasksAndHealthSummary() {
        val raw = """
            {
              "todayDateBkk": "2027-01-01",
              "inboxCount": 4,
              "openTaskCount": 9,
              "topTasks": [
                {
                  "id": "t-1",
                  "title": "Ship Android v1 scaffold",
                  "status": "todo",
                  "priority": 1,
                  "externalSource": "github",
                  "externalId": "fromsukong/everything#42",
                  "externalUrl": "https://github.com/fromsukong/everything/issues/42",
                  "rev": 3,
                  "updatedAt": "2027-01-01T08:00:00Z"
                }
              ],
              "health": {
                "targetSleepMinutes": 480,
                "latestSleep": {
                  "sleepDate": "2027-01-01",
                  "durationMinutes": 435,
                  "deepMinutes": 90,
                  "remMinutes": 105
                },
                "sleepNights": [
                  { "sleepDate": "2027-01-01", "durationMinutes": 435 },
                  { "sleepDate": "2026-12-31", "durationMinutes": 410 }
                ],
                "latestWeight": {
                  "id": "w-2",
                  "valueNum": 72.4,
                  "unit": "kg",
                  "measuredAt": "2027-01-01T01:00:00Z"
                },
                "weightHistory": [
                  {
                    "id": "w-2",
                    "valueNum": 72.4,
                    "unit": "kg",
                    "measuredAt": "2027-01-01T01:00:00Z"
                  },
                  {
                    "id": "w-1",
                    "valueNum": 72.7,
                    "unit": "kg",
                    "measuredAt": "2026-12-31T01:00:00Z"
                  }
                ]
              }
            }
        """.trimIndent()

        val parsed = EverythingJson.decodeFromString<TodayResponse>(raw)
        assertEquals("2027-01-01", parsed.todayDateBkk)
        assertEquals(4, parsed.inboxCount)
        assertEquals(9, parsed.openTaskCount)
        assertEquals(1, parsed.topTasks.size)
        assertEquals("#42", parsed.topTasks[0].issueBadgeLabel())
        assertEquals(3L, parsed.topTasks[0].rev)

        val health = parsed.health
        assertNotNull(health)
        assertEquals(480, health?.targetSleepMinutes)
        assertEquals(435, health?.latestSleep?.durationMinutes)
        val delta = weightDeltaKg(health?.latestWeight, health?.weightHistory.orEmpty())
        assertNotNull(delta)
        assertEquals(-0.3, delta ?: 0.0, 0.0001)
        assertEquals("-0.3 kg", formatWeightDeltaKg(delta ?: 0.0))
    }

    @Test
    fun encodesWriteRequestsWithExpectedContractFields() {
        val createJson = EverythingJson.encodeToString(
            CreateTaskRequest(id = "00000000-0000-0000-0000-000000000001", title = "Buy coffee"),
        )
        assertTrue(createJson.contains(""""id":"00000000-0000-0000-0000-000000000001""""))
        assertTrue(createJson.contains(""""title":"Buy coffee""""))
        assertTrue(createJson.contains(""""priority":3"""))
        assertTrue(createJson.contains(""""status":"inbox""""))

        val sleepJson = EverythingJson.encodeToString(
            SleepLogRequest(
                deviceId = "android-test",
                externalId = "sleep-rec-1",
                startIso = "2026-12-31T16:30:00Z",
                endIso = "2027-01-01T00:00:00Z",
                awakeMinutes = 18,
                deepMinutes = 80,
                remMinutes = 95,
            ),
        )
        assertTrue(sleepJson.contains(""""externalId":"sleep-rec-1""""))
        assertTrue(sleepJson.contains(""""awakeMinutes":18"""))
        assertTrue(sleepJson.contains(""""source":"health_connect""""))
        assertTrue(sleepJson.contains(""""deepMinutes":80"""))

        val weightJson = EverythingJson.encodeToString(
            WeightLogRequest(
                deviceId = "android-test",
                externalId = "weight-rec-1",
                valueNum = 72.1,
                measuredAt = "2027-01-01T01:00:00Z",
            ),
        )
        assertTrue(weightJson.contains(""""externalId":"weight-rec-1""""))
        assertTrue(weightJson.contains(""""unit":"kg""""))
        assertTrue(weightJson.contains(""""source":"health_connect""""))
    }

    @Test
    fun computesSleepDurationAndFormatting() {
        assertEquals(450, sleepDurationMinutes("2026-12-31T16:30:00Z", "2027-01-01T00:00:00Z"))
        assertEquals(0, sleepDurationMinutes("2027-01-01T01:00:00Z", "2027-01-01T00:00:00Z"))
        assertEquals(0, sleepDurationMinutes("invalid", "2027-01-01T00:00:00Z"))

        assertEquals("7h 30m", formatDurationMinutes(450))
        assertEquals("8h", formatDurationMinutes(480))
        assertEquals("45m", formatDurationMinutes(45))
        assertEquals("0m", formatDurationMinutes(-10))

        assertEquals(0.5f, sleepProgressFraction(240, 480), 0.0001f)
        assertEquals(1.0f, sleepProgressFraction(600, 480), 0.0001f)
    }

    @Test
    fun computesNullDeltaWithoutPreviousWeight() {
        val only = WeightEntryDto(id = "w-1", valueNum = 72.0, measuredAt = "2027-01-01T01:00:00Z")
        assertNull(weightDeltaKg(only, listOf(only)))
        assertNull(weightDeltaKg(null, emptyList()))
    }

    @Test
    fun enforcesAllowedServerUrls() {
        // HTTPS allowed everywhere in both debug and release builds.
        assertTrue(isAllowedServerUrl("https://node.tailnet.ts.net", allowDebugLoopbackHttp = false))
        assertTrue(isAllowedServerUrl("https://node.tailnet.ts.net", allowDebugLoopbackHttp = true))

        // Plain HTTP loopback allowed ONLY in debug builds, matching network_security_config.xml.
        assertTrue(isAllowedServerUrl("http://localhost:8788", allowDebugLoopbackHttp = true))
        assertTrue(isAllowedServerUrl("http://127.0.0.1:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://localhost:8788", allowDebugLoopbackHttp = false))
        assertFalse(isAllowedServerUrl("http://127.0.0.1:8788", allowDebugLoopbackHttp = false))

        // Everything else over plain HTTP is rejected in both debug and release builds.
        assertFalse(isAllowedServerUrl("http://[::1]:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://100.64.0.10:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://100.127.255.254:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://example.com:8788", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("http://100.63.0.1:8788", allowDebugLoopbackHttp = false))
        assertFalse(isAllowedServerUrl("http://100.128.0.1:8788", allowDebugLoopbackHttp = false))
        assertFalse(isAllowedServerUrl("ftp://node.tailnet.ts.net", allowDebugLoopbackHttp = true))
        assertFalse(isAllowedServerUrl("", allowDebugLoopbackHttp = true))
    }

    @Test
    fun defaultsNapMinutesWhenAbsentOrNullAndDecodesParaList() {
        val absent = EverythingJson.decodeFromString<SleepNightDto>("""{"sleepDate":"2027-01-01","durationMinutes":450}""")
        assertEquals(0, absent.napMinutes)
        val nullVal = EverythingJson.decodeFromString<SleepNightDto>("""{"sleepDate":"2027-01-01","durationMinutes":450,"napMinutes":null}""")
        assertEquals(0, nullVal.napMinutes)
        val present = EverythingJson.decodeFromString<SleepNightDto>("""{"sleepDate":"2027-01-01","durationMinutes":450,"napMinutes":30}""")
        assertEquals(30, present.napMinutes)

        val para = EverythingJson.decodeFromString<ParaListResponse>(
            """{"items":[{"id":"p-1","slug":"project-a","title":"Project A","type":"project","status":"active","updatedAt":"2027-01-01T00:00:00Z"}]}""",
        )
        assertEquals(1, para.items.size)
        assertEquals("Project A", para.items[0].title)
    }
}
