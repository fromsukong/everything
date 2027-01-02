package com.fromsukong.everything

import androidx.exifinterface.media.ExifInterface
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ParaItemDto
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.goals.GoalBucket
import com.fromsukong.everything.goals.GoalDto
import com.fromsukong.everything.goals.GoalMeasure
import com.fromsukong.everything.goals.GoalMeasureKind
import com.fromsukong.everything.goals.GoalProgressDto
import com.fromsukong.everything.goals.GoalStatus
import com.fromsukong.everything.goals.GoalStepDto
import com.fromsukong.everything.goals.GoalStepWrite
import com.fromsukong.everything.goals.PutGoalRequest
import com.fromsukong.everything.goals.encodePutGoalJson
import com.fromsukong.everything.goals.goalMeasureLabel
import com.fromsukong.everything.goals.groupActiveGoals
import com.fromsukong.everything.goals.isStepOverdue
import com.fromsukong.everything.goals.onTrackSummary
import com.fromsukong.everything.goals.toPutRequest
import com.fromsukong.everything.para.ColorPatch
import com.fromsukong.everything.para.ParaColorSwatches
import com.fromsukong.everything.para.computeScaledDimensions
import com.fromsukong.everything.para.exifOrientationTransform
import com.fromsukong.everything.para.normalizeHexColor
import com.fromsukong.everything.para.paraAccentArgbFor
import com.fromsukong.everything.para.parseParaColorOrNull
import com.fromsukong.everything.periods.ByWhenOption
import com.fromsukong.everything.periods.DatePatch
import com.fromsukong.everything.periods.PARA_EDIT_FORBIDDEN_MESSAGE
import com.fromsukong.everything.periods.applyByWhenOption
import com.fromsukong.everything.periods.computeProjectPeriodSummary
import com.fromsukong.everything.periods.detectByWhenOption
import com.fromsukong.everything.periods.paraPeriodErrorMessage
import com.fromsukong.everything.profile.DateSpanDto
import com.fromsukong.everything.profile.LifePeriodsDto
import com.fromsukong.everything.profile.ProfileApi
import com.fromsukong.everything.profile.QuarterPeriodDto
import com.fromsukong.everything.profile.UpcomingQuarterDto
import java.time.LocalDate
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PeriodsGoalsProjectsTest {
    private val today = LocalDate.of(2027, 1, 2)

    // Invented birth date: 1996-05-14 -> age 30 personal year 2026-05-14..2027-05-13.
    private val samplePeriods = LifePeriodsDto(
        age = 30,
        year = DateSpanDto(start = "2026-05-14", end = "2027-05-13"),
        current = QuarterPeriodDto(number = 3, start = "2026-11-14", end = "2027-02-13"),
        upcoming = listOf(
            UpcomingQuarterDto(age = 30, number = 3, start = "2026-11-14", end = "2027-02-13"),
            UpcomingQuarterDto(age = 30, number = 4, start = "2027-02-14", end = "2027-05-13"),
            UpcomingQuarterDto(age = 31, number = 1, start = "2027-05-14", end = "2027-08-13"),
            UpcomingQuarterDto(age = 31, number = 2, start = "2027-08-14", end = "2027-11-13"),
            UpcomingQuarterDto(age = 31, number = 3, start = "2027-11-14", end = "2028-02-13"),
        ),
    )

    @Test
    fun byWhenChooserComputesQuarterAndYearDates() {
        val thisQ = applyByWhenOption(ByWhenOption.THIS_QUARTER, "2027-01-02", samplePeriods, today)
        assertEquals("2027-01-02", thisQ.startDate)
        assertEquals("2027-02-13", thisQ.targetDate)

        // Next quarter also sets startDate to that quarter's start.
        val nextQ = applyByWhenOption(ByWhenOption.NEXT_QUARTER, "2027-01-02", samplePeriods, today)
        assertEquals("2027-02-14", nextQ.startDate)
        assertEquals("2027-05-13", nextQ.targetDate)

        // Switching back from Next quarter to This quarter clamps startDate so start <= target.
        val backToThisQ = applyByWhenOption(ByWhenOption.THIS_QUARTER, nextQ.startDate, samplePeriods, today)
        assertEquals("2027-01-02", backToThisQ.startDate)
        assertEquals("2027-02-13", backToThisQ.targetDate)

        val thisYear = applyByWhenOption(ByWhenOption.THIS_YEAR, "2027-01-02", samplePeriods, today)
        assertEquals("2027-01-02", thisYear.startDate)
        assertEquals("2027-05-13", thisYear.targetDate)

        val noDate = applyByWhenOption(ByWhenOption.NO_DATE, "2027-01-02", samplePeriods, today)
        assertEquals("2027-01-02", noDate.startDate)
        assertNull(noDate.targetDate)

        // Q3 active means Q4 end == personal year end; startDate disambiguates Next quarter vs This year.
        assertEquals(ByWhenOption.THIS_QUARTER, detectByWhenOption("2027-01-02", "2027-02-13", samplePeriods))
        assertEquals(ByWhenOption.NEXT_QUARTER, detectByWhenOption("2027-02-14", "2027-05-13", samplePeriods))
        assertEquals(ByWhenOption.THIS_YEAR, detectByWhenOption("2027-01-02", "2027-05-13", samplePeriods))
        assertEquals(ByWhenOption.PICK_DATE, detectByWhenOption("2027-01-02", "2027-04-01", samplePeriods))
        assertEquals(ByWhenOption.NO_DATE, detectByWhenOption("2027-01-02", null, samplePeriods))
    }

    @Test
    fun groupsActiveGoalsByPersonalQuarterAndHidesEmptyGroups() {
        val goals = listOf(
            GoalDto(id = "g-past", title = "Old goal", targetDate = "2026-12-20", progress = GoalProgressDto(pace = "behind")),
            GoalDto(id = "g-now", title = "Current goal", targetDate = "2027-02-13", progress = GoalProgressDto(pace = "on_track")),
            GoalDto(id = "g-next", title = "Next goal", targetDate = "2027-04-10", progress = GoalProgressDto(pace = "on_track")),
            GoalDto(id = "g-later", title = "Later goal", targetDate = "2027-09-01", progress = GoalProgressDto(pace = "no_data")),
            GoalDto(id = "g-none", title = "Open goal", targetDate = null, progress = GoalProgressDto(pace = "no_data")),
            GoalDto(id = "g-done", title = "Done goal", status = GoalStatus.DONE, targetDate = "2026-12-01", progress = GoalProgressDto(pace = "on_track")),
        )

        assertEquals(2 to 5, onTrackSummary(goals))

        val groups = groupActiveGoals(goals, samplePeriods, today)
        assertEquals(
            listOf(
                GoalBucket.PAST_DUE,
                GoalBucket.THIS_QUARTER,
                GoalBucket.NEXT_QUARTER,
                GoalBucket.LATER,
                GoalBucket.NO_DATE,
            ),
            groups.map { it.bucket },
        )
        assertEquals("Past due", groups[0].title)
        assertEquals("This quarter · age 30 Q3", groups[1].title)
        assertEquals("42 days left", groups[1].trailing)
        assertEquals("Next quarter", groups[2].title)
        assertEquals("age 30 Q4", groups[2].trailing)
        assertEquals("Later", groups[3].title)
        assertEquals("No date", groups[4].title)

        // Empty groups are hidden.
        val sparseGroups = groupActiveGoals(listOf(goals[1], goals[4]), samplePeriods, today)
        assertEquals(listOf(GoalBucket.THIS_QUARTER, GoalBucket.NO_DATE), sparseGroups.map { it.bucket })

        // Without birth date, future dated goals fall into Later.
        val noBirthGroups = groupActiveGoals(goals, periods = null, today = today)
        assertEquals(
            listOf(GoalBucket.PAST_DUE, GoalBucket.LATER, GoalBucket.NO_DATE),
            noBirthGroups.map { it.bucket },
        )
    }

    @Test
    fun goalMeasureRenameAndStepOverdueRules() {
        assertEquals("Achieve something", goalMeasureLabel(GoalMeasureKind.NONE))

        assertTrue(isStepOverdue(GoalStepDto("s1", "Draft", done = false, dueDate = "2027-01-01"), today))
        assertFalse(isStepOverdue(GoalStepDto("s2", "Done early", done = true, dueDate = "2027-01-01"), today))
        assertFalse(isStepOverdue(GoalStepDto("s3", "Due today", done = false, dueDate = "2027-01-02"), today))
        assertFalse(isStepOverdue(GoalStepDto("s4", "Undated", done = false, dueDate = null), today))
    }

    @Test
    fun goalStepDueDateKeepClearAndSetSerialization() {
        val req = PutGoalRequest(
            title = "Publish guide",
            startDate = "2027-01-02",
            targetDate = "2027-02-13",
            measure = GoalMeasure.None.toJsonObject(),
            stepWrites = listOf(
                GoalStepWrite("s-keep", "Keep me", done = false, dueDatePatch = DatePatch.Keep),
                GoalStepWrite("s-clear", "Clear me", done = false, dueDatePatch = DatePatch.Clear),
                GoalStepWrite("s-set", "Set me", done = true, dueDatePatch = DatePatch.Set("2027-01-20")),
            ),
        )
        val obj = EverythingJson.parseToJsonElement(encodePutGoalJson(req)).jsonObject
        val steps = obj.getValue("steps").jsonArray.map { it.jsonObject }
        assertEquals(3, steps.size)

        // Missing key keeps the stored date on the server.
        assertFalse(steps[0].containsKey("dueDate"))
        // Explicit JSON null clears the stored date on the server.
        assertTrue(steps[1].containsKey("dueDate"))
        assertEquals(JsonNull, steps[1]["dueDate"])
        // ISO date string sets the stored date on the server.
        assertEquals(JsonPrimitive("2027-01-20"), steps[2]["dueDate"])

        // Toggling a step via toPutRequest uses Keep so existing step due dates are never cleared.
        val existingGoal = GoalDto(
            id = "g-1",
            title = "Publish guide",
            startDate = "2027-01-02",
            steps = listOf(GoalStepDto("s1", "Outline", done = false, dueDate = "2027-01-15")),
        )
        val toggleJson = EverythingJson.parseToJsonElement(
            encodePutGoalJson(existingGoal.toPutRequest(stepsOverride = listOf(existingGoal.steps[0].copy(done = true)))),
        ).jsonObject
        val toggledStep = toggleJson.getValue("steps").jsonArray[0].jsonObject
        assertFalse(toggledStep.containsKey("dueDate"))
        assertEquals(JsonPrimitive(true), toggledStep["done"])
    }

    @Test
    fun paraUpsertPreservesEveryFieldUsesTriStateAndMaps403() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = EverythingApi()
            val config = ServerConfig(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")
            val item = ParaItemDto(
                id = "proj-1",
                slug = "studio-site",
                title = "Studio Site",
                type = "project",
                status = "active",
                parentId = "area-work",
                role = "owner",
                driveFolderId = "drive-123",
                githubRepos = listOf("example/studio-site"),
                obsidianPath = "1 Project/Studio",
                reviewCadenceDays = 7,
                lastActivityAt = "2027-01-01T10:00:00Z",
                startDate = "2026-11-14",
                targetDate = "2027-02-13",
                color = "#1E44E8",
            )

            server.enqueue(
                MockResponse().setBody(
                    """{"item":{"id":"proj-1","slug":"studio-site","title":"Studio Site","type":"project","status":"active","startDate":"2027-02-14","targetDate":null,"color":"#0F766E","updatedAt":"2027-01-02T00:00:00Z"}}""",
                ),
            )
            val saved = api.upsertPara(
                config = config,
                item = item,
                startDatePatch = DatePatch.Set("2027-02-14"),
                targetDatePatch = DatePatch.Clear,
                colorPatch = ColorPatch.Set("#0F766E"),
            )
            assertTrue(saved.isSuccess)
            val req = server.takeRequest()
            assertEquals("POST", req.method)
            assertEquals("/v1/para", req.path)
            val body = EverythingJson.parseToJsonElement(req.body.readUtf8()).jsonObject
            assertEquals("proj-1", body["id"]?.jsonPrimitive?.content)
            assertEquals("studio-site", body["slug"]?.jsonPrimitive?.content)
            assertEquals("Studio Site", body["title"]?.jsonPrimitive?.content)
            assertEquals("project", body["type"]?.jsonPrimitive?.content)
            assertEquals("active", body["status"]?.jsonPrimitive?.content)
            assertEquals("area-work", body["parentId"]?.jsonPrimitive?.content)
            assertEquals("owner", body["role"]?.jsonPrimitive?.content)
            assertEquals("drive-123", body["driveFolderId"]?.jsonPrimitive?.content)
            assertEquals("example/studio-site", body["githubRepos"]?.jsonArray?.first()?.jsonPrimitive?.content)
            assertEquals("1 Project/Studio", body["obsidianPath"]?.jsonPrimitive?.content)
            assertEquals("7", body["reviewCadenceDays"]?.jsonPrimitive?.content)
            assertEquals("2027-01-01T10:00:00Z", body["lastActivityAt"]?.jsonPrimitive?.content)
            assertEquals("2027-02-14", body["startDate"]?.jsonPrimitive?.content)
            assertEquals(JsonNull, body["targetDate"])
            assertEquals("#0F766E", body["color"]?.jsonPrimitive?.content)

            // Keep omits tri-state fields; Clear emits explicit null.
            server.enqueue(
                MockResponse().setBody(
                    """{"item":{"id":"proj-1","slug":"studio-site","title":"Studio Site","type":"project","status":"active","updatedAt":"2027-01-02T00:00:00Z"}}""",
                ),
            )
            assertTrue(
                api.upsertPara(
                    config = config,
                    item = item,
                    startDatePatch = DatePatch.Keep,
                    targetDatePatch = DatePatch.Keep,
                    colorPatch = ColorPatch.Clear,
                ).isSuccess,
            )
            val keepBody: JsonObject = EverythingJson.parseToJsonElement(server.takeRequest().body.readUtf8()).jsonObject
            assertFalse(keepBody.containsKey("startDate"))
            assertFalse(keepBody.containsKey("targetDate"))
            assertEquals(JsonNull, keepBody["color"])

            // 403 maps to the exact user-facing message.
            server.enqueue(MockResponse().setResponseCode(403).setBody("forbidden"))
            val forbidden = api.upsertPara(
                config,
                item,
                DatePatch.Set("2027-01-02"),
                DatePatch.Set("2027-02-13"),
                ColorPatch.Set("#BE123C"),
            )
            assertTrue(forbidden.isFailure)
            assertEquals(
                "This phone is not allowed to edit projects yet",
                paraPeriodErrorMessage(forbidden.exceptionOrNull()!!),
            )
            assertEquals(PARA_EDIT_FORBIDDEN_MESSAGE, paraPeriodErrorMessage(HttpStatusException(403, "nope")))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun paraImageUploadFetchDeleteWorkAndMap403() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = EverythingApi()
            val config = ServerConfig(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")
            val jpegBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x01, 0x02)

            server.enqueue(
                MockResponse().setBody("""{"image":{"mime":"image/jpeg","updatedAt":"2027-01-02T05:00:00Z"}}"""),
            )
            val putRes = api.putParaImage(config, "proj-1", jpegBytes)
            assertTrue(putRes.isSuccess)
            assertEquals("2027-01-02T05:00:00Z", putRes.getOrThrow().updatedAt)
            val putReq = server.takeRequest()
            assertEquals("PUT", putReq.method)
            assertEquals("/v1/para/proj-1/image", putReq.path)
            assertEquals("image/jpeg", putReq.getHeader("Content-Type"))
            assertEquals("Bearer tok-test", putReq.getHeader("Authorization"))
            assertArrayEquals(jpegBytes, putReq.body.readByteArray())

            val bodyBuffer = Buffer().write(jpegBytes)
            server.enqueue(MockResponse().setHeader("Content-Type", "image/jpeg").setBody(bodyBuffer))
            val getRes = api.getParaImage(config, "proj-1")
            assertTrue(getRes.isSuccess)
            assertArrayEquals(jpegBytes, getRes.getOrThrow())
            val getReq = server.takeRequest()
            assertEquals("GET", getReq.method)
            assertEquals("/v1/para/proj-1/image", getReq.path)

            server.enqueue(MockResponse().setResponseCode(204))
            assertTrue(api.deleteParaImage(config, "proj-1").isSuccess)
            val delReq = server.takeRequest()
            assertEquals("DELETE", delReq.method)
            assertEquals("/v1/para/proj-1/image", delReq.path)

            server.enqueue(MockResponse().setResponseCode(403).setBody("nope"))
            val forbidden = api.putParaImage(config, "proj-1", jpegBytes)
            assertTrue(forbidden.isFailure)
            assertEquals(
                "This phone is not allowed to edit projects yet",
                paraPeriodErrorMessage(forbidden.exceptionOrNull()!!),
            )
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun paraColorsAndImageGeometryHelpers() {
        assertEquals(
            listOf("Blue", "Teal", "Violet", "Amber", "Green", "Rose"),
            ParaColorSwatches.map { it.name },
        )
        ParaColorSwatches.forEach { swatch ->
            assertEquals(swatch.hex, normalizeHexColor(swatch.hex.lowercase()))
            assertNotNull(parseParaColorOrNull(swatch.hex))
        }
        assertNull(normalizeHexColor("not-a-color"))
        assertNull(normalizeHexColor("#123"))

        assertEquals(ColorPatch.Keep, ColorPatch.diff("#1e44e8", "#1E44E8"))
        assertEquals(ColorPatch.Clear, ColorPatch.diff("#1E44E8", null))
        assertEquals(ColorPatch.Set("#0F766E"), ColorPatch.diff(null, "#0f766e"))

        val coloredItem = ParaItemDto(id = "p-1", title = "Studio", color = "#0F766E")
        assertEquals(0xFF0F766E.toInt(), paraAccentArgbFor(coloredItem))

        // Downscales proportionally to max 640px and never upscales smaller images.
        val wide = computeScaledDimensions(1600, 800, 640)
        assertEquals(640, wide.width)
        assertEquals(320, wide.height)
        val tall = computeScaledDimensions(1000, 2000, 640)
        assertEquals(320, tall.width)
        assertEquals(640, tall.height)
        val small = computeScaledDimensions(320, 240, 640)
        assertEquals(320, small.width)
        assertEquals(240, small.height)

        assertEquals(90f to false, exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_90))
        assertEquals(180f to false, exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_180))
        assertEquals(270f to false, exifOrientationTransform(ExifInterface.ORIENTATION_ROTATE_270))
        assertEquals(0f to false, exifOrientationTransform(ExifInterface.ORIENTATION_NORMAL))
    }

    @Test
    fun profileApiParsesPeriodsAndRedactsBirthDateInToString() = runTest {
        val server = MockWebServer()
        server.start()
        try {
            val api = ProfileApi()
            val config = ServerConfig(server.url("/").toString().trimEnd('/'), "tok-test", "dev-1")
            server.enqueue(
                MockResponse().setBody(
                    """{"birthDate":"1996-05-14","periods":{"age":30,"year":{"start":"2026-05-14","end":"2027-05-13"},"current":{"number":3,"start":"2026-11-14","end":"2027-02-13"},"upcoming":[{"age":30,"number":3,"start":"2026-11-14","end":"2027-02-13"},{"age":30,"number":4,"start":"2027-02-14","end":"2027-05-13"}]}}""",
                ),
            )
            val res = api.fetchProfile(config)
            assertTrue(res.isSuccess)
            val req = server.takeRequest()
            assertEquals("GET", req.method)
            assertEquals("/v1/profile", req.path)
            val profile = res.getOrThrow()
            assertEquals(30, profile.periods?.age)
            assertEquals(3, profile.periods?.current?.number)
            assertFalse(profile.toString().contains("1996-05-14"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun projectPeriodSummaryComputesElapsedFractionAndDaysLeft() {
        val summary = computeProjectPeriodSummary("2026-12-23", "2027-01-12", today)
        assertNotNull(summary)
        assertEquals("10 days left", summary?.daysLeftLabel)
        assertFalse(summary?.overdue == true)
        assertEquals(0.5f, summary?.elapsedFraction ?: 0f, 0.01f)

        val overdue = computeProjectPeriodSummary("2026-11-01", "2026-12-30", today)
        assertTrue(overdue?.overdue == true)
        assertEquals("3d overdue", overdue?.daysLeftLabel)
        assertEquals(1.0f, overdue?.elapsedFraction ?: 0f, 0.01f)

        assertNull(computeProjectPeriodSummary(null, null, today))
    }
}
