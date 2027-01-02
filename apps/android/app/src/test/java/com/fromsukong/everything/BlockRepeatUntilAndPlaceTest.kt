package com.fromsukong.everything

import com.fromsukong.everything.data.BlockPlaceDto
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.TriState
import com.fromsukong.everything.data.buildPatchBlockJson
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.BlockMutation
import com.fromsukong.everything.domain.DragTimeRange
import com.fromsukong.everything.domain.applyPendingOutboxToBlocks
import com.fromsukong.everything.domain.buildBlockDragDraft
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.domain.expandBlockSeriesLocal
import com.fromsukong.everything.places.safeMapOpenUri
import com.fromsukong.everything.ui.draftForExistingBlock
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockRepeatUntilAndPlaceTest {
    private fun d(raw: String): LocalDate = LocalDate.parse(raw)

    private val baseDraft = BlockDraft(
        title = "Deep focus",
        date = d("2027-01-12"),
        startTime = LocalTime.of(9, 0),
        durationMinutes = 60,
    )

    private val samplePlace = BlockPlaceDto(
        id = "p-lib",
        name = "Central Library",
        mapsUrl = "https://maps.example/central",
        lat = 13.75,
        lng = 100.5,
    )

    @Test
    fun createBlockRequestEncodesRepeatUntilAndPlaceId() {
        val mutations = buildBlockSaveMutations(
            existing = null,
            scope = BlockEditScope.THIS_DAY,
            draft = baseDraft.copy(
                repeat = "daily",
                repeatUntil = TriState.Value("2027-01-20"),
                placeId = TriState.Value("p-lib"),
            ),
        ) { "b-1" }
        val create = mutations.single() as BlockMutation.Create
        assertEquals("2027-01-20", create.request.repeatUntil)
        assertEquals("p-lib", create.request.placeId)
        val json = EverythingJson.encodeToString(create.request)
        assertTrue(json.contains(""""repeatUntil":"2027-01-20""""))
        assertTrue(json.contains(""""placeId":"p-lib""""))
    }

    @Test
    fun createNonRepeatingBlockOmitsRepeatUntilValue() {
        val create = buildBlockSaveMutations(
            existing = null,
            scope = BlockEditScope.THIS_DAY,
            draft = baseDraft.copy(
                repeat = null,
                repeatUntil = TriState.Value("2027-01-20"),
                placeId = TriState.Value("p-lib"),
            ),
        ) { "b-2" }.single() as BlockMutation.Create
        assertNull(create.request.repeatUntil)
        assertEquals("p-lib", create.request.placeId)
    }

    @Test
    fun patchBlockJsonHonorsTriStateForRepeatUntilAndPlaceId() {
        val absent = buildPatchBlockJson(PatchBlockOutboxPayload(blockId = "b-1", title = "Keep"))
        assertFalse(absent.contains("repeatUntil"))
        assertFalse(absent.contains("placeId"))

        val cleared = buildPatchBlockJson(
            PatchBlockOutboxPayload(
                blockId = "b-1",
                setRepeatUntil = true,
                repeatUntil = null,
                setPlaceId = true,
                placeId = null,
            ),
        )
        assertTrue(cleared.contains(""""repeatUntil":null"""))
        assertTrue(cleared.contains(""""placeId":null"""))

        val blankCleared = buildPatchBlockJson(
            PatchBlockOutboxPayload(
                blockId = "b-1",
                setRepeatUntil = true,
                repeatUntil = "   ",
                setPlaceId = true,
                placeId = "",
            ),
        )
        assertTrue(blankCleared.contains(""""repeatUntil":null"""))
        assertTrue(blankCleared.contains(""""placeId":null"""))

        val set = buildPatchBlockJson(
            PatchBlockOutboxPayload(
                blockId = "b-1",
                setRepeatUntil = true,
                repeatUntil = "2027-02-01",
                setPlaceId = true,
                placeId = "p-lib",
            ),
        )
        assertTrue(set.contains(""""repeatUntil":"2027-02-01""""))
        assertTrue(set.contains(""""placeId":"p-lib""""))
    }

    @Test
    fun oldQueuedPatchPayloadDecodesWithoutNewFields() {
        val oldJson = """{"blockId":"b-old","title":"Legacy","setRepeat":false,"setTaskId":false,"setParaItemId":false}"""
        val decoded = EverythingJson.decodeFromString<PatchBlockOutboxPayload>(oldJson)
        assertEquals("b-old", decoded.blockId)
        assertFalse(decoded.setRepeatUntil)
        assertNull(decoded.repeatUntil)
        assertFalse(decoded.setPlaceId)
        assertNull(decoded.placeId)
        val built = buildPatchBlockJson(decoded)
        assertFalse(built.contains("repeatUntil"))
        assertFalse(built.contains("placeId"))
    }

    @Test
    fun repeatingEditThisDayPreservesPlaceAndClearsRepeatUntil() {
        val existing = PlanBlockDto(
            id = "rep-1",
            title = "Morning walk",
            startIso = "2027-01-12T07:00:00+07:00",
            endIso = "2027-01-12T08:00:00+07:00",
            repeat = "daily",
            repeatUntil = "2027-01-31",
            date = "2027-01-12",
            seriesStartIso = "2027-01-10T07:00:00+07:00",
            place = samplePlace,
        )
        val keepPlace = buildBlockSaveMutations(
            existing = existing,
            scope = BlockEditScope.THIS_DAY,
            draft = baseDraft.copy(repeat = "daily", placeId = TriState.Absent),
        ) { "oneoff-1" }
        val createKeep = keepPlace.first() as BlockMutation.Create
        assertNull(createKeep.request.repeat)
        assertNull(createKeep.request.repeatUntil)
        assertEquals("p-lib", createKeep.request.placeId)

        val clearPlace = buildBlockSaveMutations(
            existing = existing,
            scope = BlockEditScope.THIS_DAY,
            draft = baseDraft.copy(repeat = "daily", placeId = TriState.Clear),
        ) { "oneoff-2" }
        val createClear = clearPlace.first() as BlockMutation.Create
        assertNull(createClear.request.placeId)
    }

    @Test
    fun dragDraftAndExistingDraftHandleTriStateCorrectly() {
        val existing = PlanBlockDto(
            id = "rep-1",
            title = "Study",
            startIso = "2027-01-12T09:00:00+07:00",
            endIso = "2027-01-12T10:00:00+07:00",
            repeat = "weekly",
            repeatUntil = "2027-02-28",
            date = "2027-01-12",
            seriesStartIso = "2027-01-05T09:00:00+07:00",
            place = samplePlace,
        )
        val drag = buildBlockDragDraft(existing, d("2027-01-12"), DragTimeRange(10 * 60, 11 * 60))
        assertEquals(TriState.Absent, drag.repeatUntil)
        assertEquals(TriState.Absent, drag.placeId)

        val edit = draftForExistingBlock(existing)
        assertEquals(TriState.Value("2027-02-28"), edit.repeatUntil)
        assertEquals(TriState.Value("p-lib"), edit.placeId)
    }

    @Test
    fun expandBlockSeriesLocalRespectsRepeatUntilInclusive() {
        val occs = expandBlockSeriesLocal(
            id = "rep-end",
            title = "Sprint review",
            taskId = null,
            paraItemId = null,
            startIso = "2027-01-10T10:00:00+07:00",
            endIso = "2027-01-10T11:00:00+07:00",
            repeat = "daily",
            rev = 1L,
            skippedDates = emptySet(),
            from = d("2027-01-10"),
            to = d("2027-01-20"),
            repeatUntil = "2027-01-12",
            place = samplePlace,
        )
        assertEquals(listOf("2027-01-10", "2027-01-11", "2027-01-12"), occs.map { it.date })
        assertTrue(occs.all { it.repeatUntil == "2027-01-12" && it.place == samplePlace })
    }

    @Test
    fun applyPendingOutboxResolvesPlaceAndRepeatUntil() {
        val base = expandBlockSeriesLocal(
            id = "s1",
            title = "Focus",
            taskId = null,
            paraItemId = null,
            startIso = "2027-01-10T09:00:00+07:00",
            endIso = "2027-01-10T10:00:00+07:00",
            repeat = "daily",
            rev = 1L,
            skippedDates = emptySet(),
            from = d("2027-01-10"),
            to = d("2027-01-15"),
        )
        val patch = OutboxEntity(
            idempotencyKey = "k1",
            kind = OutboxKind.PATCH_BLOCK,
            payloadJson = EverythingJson.encodeToString(
                PatchBlockOutboxPayload(
                    blockId = "s1",
                    setRepeatUntil = true,
                    repeatUntil = "2027-01-11",
                    setPlaceId = true,
                    placeId = "p-lib",
                ),
            ),
            createdAtMs = 100L,
        )
        val updated = applyPendingOutboxToBlocks(
            baseBlocks = base,
            pendingEntries = listOf(patch),
            rangeFrom = d("2027-01-10"),
            rangeTo = d("2027-01-15"),
            placesById = mapOf("p-lib" to samplePlace),
        )
        assertEquals(listOf("2027-01-10", "2027-01-11"), updated.map { it.date })
        assertTrue(updated.all { it.place?.name == "Central Library" })
    }

    @Test
    fun blockPlaceToStringRedactsPrivateFieldsAndMapUriRejectsUnsafeSchemes() {
        val text = samplePlace.toString()
        assertFalse(text.contains("Central Library"))
        assertFalse(text.contains("maps.example"))
        assertFalse(text.contains("13.75"))
        assertTrue(text.contains("<redacted>"))

        assertEquals("https://maps.example/central", safeMapOpenUri("https://maps.example/central", null, null))
        assertEquals("http://maps.example/a", safeMapOpenUri("http://maps.example/a", null, null))
        assertEquals("geo:13.75,100.5", safeMapOpenUri("geo:13.75,100.5", null, null))
        assertNull(safeMapOpenUri("javascript:alert(1)", null, null))
        assertNull(safeMapOpenUri("intent://maps#Intent;end", null, null))
        assertNull(safeMapOpenUri("file:///etc/passwd", null, null))
        assertNull(safeMapOpenUri("content://secret", null, null))
    }
}
