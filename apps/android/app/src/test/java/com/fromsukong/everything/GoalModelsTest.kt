package com.fromsukong.everything.goals

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import kotlinx.coroutines.test.runTest
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalModelsTest {
    @Test
    fun parsesAllFiveGoalMeasuresAndFormatsLines() {
        val raw = """
            {
              "goals": [
                {
                  "id": "g-weight",
                  "title": "Summer weight",
                  "note": null,
                  "areaId": null,
                  "startDate": "2027-01-01",
                  "targetDate": "2027-06-30",
                  "measure": {"kind": "weight", "targetKg": 68.0},
                  "steps": [],
                  "status": "active",
                  "progress": {"percent": 45, "current": 72.4, "target": 68.0, "start": 76.0, "pace": "on_track", "asOf": null, "weekDone": null, "perWeek": null, "streak": null, "streakUnit": null}
                },
                {
                  "id": "g-save",
                  "title": "Emergency fund",
                  "note": "Six months",
                  "areaId": null,
                  "startDate": "2027-01-01",
                  "targetDate": "2027-12-31",
                  "measure": {"kind": "save", "targetSatang": 10000000},
                  "steps": [],
                  "status": "active",
                  "progress": {"percent": 12, "current": 1200000, "target": 10000000, "start": 0, "pace": "behind", "asOf": "2026-12-31", "weekDone": null, "perWeek": null, "streak": null, "streakUnit": null}
                },
                {
                  "id": "g-spend",
                  "title": "Dining budget",
                  "note": null,
                  "areaId": null,
                  "startDate": "2027-01-01",
                  "targetDate": null,
                  "measure": {"kind": "spend", "limitSatang": 1500000, "space": "all"},
                  "steps": [],
                  "status": "active",
                  "progress": {"percent": 105, "current": 1575000, "target": 1500000, "start": 0, "pace": "over", "asOf": "2026-12-31", "weekDone": null, "perWeek": null, "streak": null, "streakUnit": null}
                },
                {
                  "id": "g-habit",
                  "title": "Practice guitar",
                  "note": null,
                  "areaId": null,
                  "startDate": "2027-01-01",
                  "targetDate": null,
                  "measure": {"kind": "habit", "habitId": "h-guitar"},
                  "steps": [],
                  "status": "active",
                  "progress": {"percent": 67, "current": null, "target": null, "start": null, "pace": "on_track", "asOf": null, "weekDone": 2, "perWeek": 3, "streak": 2, "streakUnit": "week"}
                },
                {
                  "id": "g-none",
                  "title": "Learn baking",
                  "note": null,
                  "areaId": null,
                  "startDate": "2027-01-01",
                  "targetDate": null,
                  "measure": {"kind": "none"},
                  "steps": [
                    {"id": "s1", "title": "Buy flour", "done": true},
                    {"id": "s2", "title": "Bake sourdough", "done": false}
                  ],
                  "status": "active",
                  "progress": {"percent": 50, "current": null, "target": null, "start": null, "pace": "no_data", "asOf": null, "weekDone": null, "perWeek": null, "streak": null, "streakUnit": null}
                }
              ]
            }
        """.trimIndent()

        val decoded = EverythingJson.decodeFromString<GoalsListResponse>(raw)
        assertEquals(5, decoded.goals.size)

        assertEquals("72.4 kg, target 68 kg", formatGoalPrimaryLine(decoded.goals[0]))
        assertEquals("On track", formatGoalPaceLabel(decoded.goals[0].progress.pace))
        assertEquals("Target 30 Jun", formatGoalTargetDate(decoded.goals[0].targetDate))
        assertNull(formatGoalAsOf(decoded.goals[0].progress.asOf))

        assertEquals("฿12,000 of ฿100,000 saved", formatGoalPrimaryLine(decoded.goals[1]))
        assertEquals("Behind", formatGoalPaceLabel(decoded.goals[1].progress.pace))
        assertEquals("bank data to 31 Dec", formatGoalAsOf(decoded.goals[1].progress.asOf))

        assertEquals("฿15,750 of ฿15,000 limit", formatGoalPrimaryLine(decoded.goals[2]))
        assertEquals("Over", formatGoalPaceLabel(decoded.goals[2].progress.pace))

        assertEquals("2 of 3 this week", formatGoalPrimaryLine(decoded.goals[3]))
        assertEquals(GoalMeasure.Habit("h-guitar"), decoded.goals[3].parsedMeasure())

        assertEquals("1 of 2 steps done", formatGoalPrimaryLine(decoded.goals[4]))
        assertEquals("No data", formatGoalPaceLabel(decoded.goals[4].progress.pace))
    }

    @Test
    fun parsesCareerGoalAndUnknownMeasureWithoutCrashing() {
        val raw = """
            {
              "goals": [
                {
                  "id": "g-career-any",
                  "title": "Next chapter",
                  "startDate": "2027-01-01",
                  "measure": {"kind": "career"},
                  "status": "active",
                  "progress": {"pace": "no_data"}
                },
                {
                  "id": "g-career-role",
                  "title": "Wrap up studio role",
                  "startDate": "2027-01-01",
                  "measure": {"kind": "career", "roleId": "role-1"},
                  "status": "done",
                  "progress": {"pace": "no_data"}
                },
                {
                  "id": "g-future",
                  "title": "Mystery metric",
                  "startDate": "2027-01-01",
                  "measure": {"kind": "reading_hours", "hours": 40},
                  "status": "active",
                  "progress": {"pace": "no_data"}
                }
              ]
            }
        """.trimIndent()

        val decoded = EverythingJson.decodeFromString<GoalsListResponse>(raw)
        assertEquals(3, decoded.goals.size)

        val anyCareer = decoded.goals[0]
        assertEquals(GoalMeasure.Career(null), anyCareer.parsedMeasure())
        assertEquals("Done when you leave this job", formatGoalPrimaryLine(anyCareer))
        assertEquals("Leave this job", goalMeasureLabel(GoalMeasureKind.CAREER))

        val specificCareer = decoded.goals[1]
        assertEquals(GoalMeasure.Career("role-1"), specificCareer.parsedMeasure())
        assertEquals("Done when you leave this job", formatGoalPrimaryLine(specificCareer))
        assertEquals(
            """{"kind":"career","roleId":"role-1"}""",
            GoalMeasure.Career("role-1").toJsonObject().toString(),
        )
        assertEquals(
            """{"kind":"career"}""",
            GoalMeasure.Career(null).toJsonObject().toString(),
        )

        val unknown = decoded.goals[2]
        assertEquals(GoalMeasure.Unknown("reading_hours"), unknown.parsedMeasure())
        assertEquals("Tracked on a newer version", formatGoalPrimaryLine(unknown))
        assertEquals("Other goal", goalMeasureLabel("reading_hours"))
    }

    @Test
    fun notFoundShowsUpdateServerMessage() {
        val msg = goalsErrorMessage(HttpStatusException(404, "missing"))
        assertEquals("Update the server to use goals", msg)
    }

    @Test
    fun goalsApiCallsAllEndpoints() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = GoalsApi()
            val config = ServerConfig(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")

            server.enqueue(MockResponse().setBody("""{"goals":[]}"""))
            assertTrue(api.fetchGoals(config).isSuccess)
            assertEquals("/v1/goals", server.takeRequest().path)

            server.enqueue(MockResponse().setResponseCode(201))
            assertTrue(
                api.putGoal(
                    config,
                    "g-1",
                    PutGoalRequest("Save", measure = GoalMeasure.Save(500_000L).toJsonObject()),
                ).isSuccess,
            )
            val putReq = server.takeRequest()
            assertEquals("PUT", putReq.method)
            assertEquals("/v1/goals/g-1", putReq.path)

            server.enqueue(MockResponse().setResponseCode(200))
            assertTrue(api.dropGoal(config, "g-1").isSuccess)
            assertEquals("/v1/goals/g-1/drop", server.takeRequest().path)

            server.enqueue(MockResponse().setResponseCode(200))
            assertTrue(api.reopenGoal(config, "g-1").isSuccess)
            assertEquals("/v1/goals/g-1/reopen", server.takeRequest().path)

            server.enqueue(MockResponse().setResponseCode(204))
            assertTrue(api.deleteGoal(config, "g-1").isSuccess)
            val delReq = server.takeRequest()
            assertEquals("DELETE", delReq.method)
            assertEquals("/v1/goals/g-1", delReq.path)

            server.enqueue(MockResponse().setResponseCode(404).setBody("not found"))
            val missing = api.fetchGoals(config)
            assertTrue(missing.isFailure)
            assertEquals("Update the server to use goals", goalsErrorMessage(missing.exceptionOrNull()!!))
        } finally {
            server.shutdown()
        }
    }
}
