package com.fromsukong.everything.habits

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.ServerConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HabitModelsTest {
    @Test
    fun parsesAllHabitKindsFromServerJson() {
        val raw = """
            {
              "habits": [
                {
                  "id": "h-nfc",
                  "name": "Sunscreen",
                  "kind": "nfc",
                  "params": {"tagIds": ["550e8400-e29b-41d4-a716-446655440000"]},
                  "perWeek": 7,
                  "today": "done",
                  "weekDone": 4,
                  "streak": 6,
                  "streakUnit": "day",
                  "days": [
                    {"date": "2027-01-01", "state": "done"},
                    {"date": "2027-01-02", "state": "done"}
                  ]
                },
                {
                  "id": "h-workout",
                  "name": "Workout",
                  "kind": "workout",
                  "params": {"minMinutes": 30},
                  "perWeek": 4,
                  "today": "pending",
                  "weekDone": 2,
                  "streak": 3,
                  "streakUnit": "week",
                  "days": []
                },
                {
                  "id": "h-sleep",
                  "name": "Sleep",
                  "kind": "sleep",
                  "params": {"minHours": 7.5, "bedBefore": "23:30"},
                  "perWeek": 7,
                  "today": "missed",
                  "weekDone": 3,
                  "streak": 0,
                  "streakUnit": "day",
                  "days": []
                },
                {
                  "id": "h-steps",
                  "name": "Walk",
                  "kind": "steps",
                  "params": {"minSteps": 8000},
                  "perWeek": 5,
                  "today": "unknown",
                  "weekDone": 1,
                  "streak": 1,
                  "streakUnit": "week",
                  "days": []
                }
              ]
            }
        """.trimIndent()

        val decoded = EverythingJson.decodeFromString<HabitsListResponse>(raw)
        assertEquals(4, decoded.habits.size)

        val nfc = decoded.habits[0]
        assertEquals("1 tag linked", formatHabitDetailLine(nfc))
        assertEquals("Done", formatHabitTodayLabel(nfc.today))
        assertEquals("4 / 7 this week", formatHabitWeekSummary(nfc.weekDone, nfc.perWeek))
        assertEquals("6-day streak", formatHabitStreak(nfc.streak, nfc.streakUnit))

        val workout = decoded.habits[1]
        assertEquals("At least 30 min", formatHabitDetailLine(workout))
        assertEquals("3-week streak", formatHabitStreak(workout.streak, workout.streakUnit))

        val sleep = decoded.habits[2]
        assertEquals("At least 7.5 h, bed by 23:30", formatHabitDetailLine(sleep))
        assertEquals("No streak yet", formatHabitStreak(sleep.streak, sleep.streakUnit))

        val steps = decoded.habits[3]
        assertEquals("At least 8,000 steps", formatHabitDetailLine(steps))
        assertEquals("No data", formatHabitTodayLabel(steps.today))
    }

    @Test
    fun buildsFiveWeekMondayAlignedGrid() {
        // 2027-01-02 is a Saturday.
        val days = (0L until 35L).map { offset ->
            val date = java.time.LocalDate.of(2027, 1, 2).minusDays(34L - offset)
            HabitDayDto(date = date.toString(), state = if (offset % 2L == 0L) "done" else "missed")
        }
        val weeks = buildHabitWeeks(days, weekCount = 5)
        assertEquals(5, weeks.size)
        assertTrue(weeks.all { it.size == 7 })
        assertEquals("2027-01-02", weeks.last()[5]?.date) // Saturday
        assertNull(weeks.last()[6]) // Sunday is after latest day
    }

    @Test
    fun withAddedTagIdDedupesAndNormalizes() {
        val existingTag = "550e8400-e29b-41d4-a716-446655440000"
        val newTag = "04A1B2C3D4E5F6"
        val habit = HabitProgressDto(
            id = "h1",
            name = "Sunscreen",
            kind = HabitKind.NFC,
            params = HabitParams.Nfc(listOf(existingTag)).toJsonObject(),
            perWeek = 7,
        )
        val sameReq = withAddedTagId(habit, existingTag.uppercase())
        assertNotNull(sameReq)
        assertEquals(listOf(existingTag), (HabitProgressDto("h1", "Sunscreen", HabitKind.NFC, sameReq!!.params).parsedParams() as HabitParams.Nfc).tagIds)

        val addedReq = withAddedTagId(habit, newTag)
        assertNotNull(addedReq)
        assertEquals(
            listOf(existingTag, "04a1b2c3d4e5f6"),
            (HabitProgressDto("h1", "Sunscreen", HabitKind.NFC, addedReq!!.params).parsedParams() as HabitParams.Nfc).tagIds,
        )
        assertNull(withAddedTagId(habit, "not-valid"))
    }

    @Test
    fun validatesBedBefore24HourTime() {
        assertEquals("23:30", validateBedBefore("23:30"))
        assertEquals("00:15", validateBedBefore(" 00:15 "))
        assertNull(validateBedBefore("24:00"))
        assertNull(validateBedBefore("9:30"))
        assertNull(validateBedBefore("11:30 pm"))
    }

    @Test
    fun habitsApiCallsCorrectPathsAndHidesErrorBodies() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = HabitsApi()
            val config = ServerConfig(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")

            server.enqueue(MockResponse().setBody("""{"habits":[]}"""))
            val fetched = api.fetchHabits(config, days = 35)
            assertTrue(fetched.isSuccess)
            val getReq = server.takeRequest()
            assertEquals("GET", getReq.method)
            assertEquals("/v1/habits?days=35", getReq.path)
            assertEquals("Bearer tok-test", getReq.getHeader("Authorization"))

            server.enqueue(MockResponse().setResponseCode(400).setBody("secret-habit-name"))
            val putRes = api.putHabit(
                config,
                "h-1",
                PutHabitRequest("Secret", HabitKind.STEPS, 5, HabitParams.Steps(8000).toJsonObject()),
            )
            assertTrue(putRes.isFailure)
            val errMsg = habitsErrorMessage(putRes.exceptionOrNull()!!)
            assertTrue(!errMsg.contains("secret-habit-name"))
            val putReq = server.takeRequest()
            assertEquals("PUT", putReq.method)
            assertEquals("/v1/habits/h-1", putReq.path)

            server.enqueue(MockResponse().setResponseCode(204))
            assertTrue(api.deleteHabit(config, "h-1").isSuccess)
            val delReq = server.takeRequest()
            assertEquals("DELETE", delReq.method)
            assertEquals("/v1/habits/h-1", delReq.path)
        } finally {
            server.shutdown()
        }
    }
}
