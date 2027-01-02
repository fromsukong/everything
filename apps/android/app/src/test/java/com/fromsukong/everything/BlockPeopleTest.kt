package com.fromsukong.everything

import com.fromsukong.everything.data.BlockPersonDto
import com.fromsukong.everything.data.CreateBlockRequest
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.OutboxEntity
import com.fromsukong.everything.data.OutboxKind
import com.fromsukong.everything.data.PatchBlockOutboxPayload
import com.fromsukong.everything.data.PlanBlockDto
import com.fromsukong.everything.data.buildPatchBlockJson
import com.fromsukong.everything.domain.BlockDraft
import com.fromsukong.everything.domain.BlockEditScope
import com.fromsukong.everything.domain.BlockMutation
import com.fromsukong.everything.domain.applyPendingOutboxToBlocks
import com.fromsukong.everything.domain.buildBlockDragDraft
import com.fromsukong.everything.domain.buildBlockSaveMutations
import com.fromsukong.everything.domain.expandBlockSeriesLocal
import com.fromsukong.everything.ui.draftForExistingBlock
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BlockPeopleTest {
    private fun d(raw: String): LocalDate = LocalDate.parse(raw)

    private val draft = BlockDraft(
        title = "Coffee",
        taskId = null,
        paraItemId = null,
        date = d("2027-01-12"),
        startTime = LocalTime.of(10, 0),
        durationMinutes = 60,
    )

    @Test
    fun createBlockSendsCleanedContactIdsInRequestJson() {
        val mutations = buildBlockSaveMutations(
            existing = null,
            scope = BlockEditScope.THIS_DAY,
            draft = draft.copy(contactIds = listOf("c-1", " c-2 ", "c-1", "  ")),
        ) { "b-new" }
        val create = mutations.single() as BlockMutation.Create
        assertEquals(listOf("c-1", "c-2"), create.request.contactIds)
        val json = EverythingJson.encodeToString(create.request)
        assertTrue(json.contains(""""contactIds":["c-1","c-2"]"""))
        // Default create with no people still sends an explicit empty array.
        val emptyJson = EverythingJson.encodeToString(create.request.copy(contactIds = emptyList()))
        assertTrue(emptyJson.contains(""""contactIds":[]"""))
    }

    @Test
    fun editBlockPatchesAndClearsContactIds() {
        val existing = PlanBlockDto(
            id = "b-1",
            title = "Coffee",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T11:00:00+07:00",
            date = "2027-01-12",
        )
        val withPeople = buildBlockSaveMutations(
            existing = existing,
            scope = BlockEditScope.THIS_DAY,
            draft = draft.copy(contactIds = listOf("c-1", "c-2")),
        ).single() as BlockMutation.Patch
        assertTrue(withPeople.payload.setContactIds)
        assertEquals(listOf("c-1", "c-2"), withPeople.payload.contactIds)
        assertTrue(buildPatchBlockJson(withPeople.payload).contains(""""contactIds":["c-1","c-2"]"""))

        // Clearing all people sends an explicit empty array, not an omitted field.
        val cleared = buildBlockSaveMutations(
            existing = existing,
            scope = BlockEditScope.THIS_DAY,
            draft = draft.copy(contactIds = emptyList()),
        ).single() as BlockMutation.Patch
        assertTrue(cleared.payload.setContactIds)
        assertEquals(emptyList<String>(), cleared.payload.contactIds)
        assertTrue(buildPatchBlockJson(cleared.payload).contains(""""contactIds":[]"""))
        // Round-trips through the outbox payload serializer.
        val outboxJson = EverythingJson.encodeToString(cleared.payload)
        assertTrue(outboxJson.contains(""""setContactIds":true"""))
        assertTrue(outboxJson.contains(""""contactIds":[]"""))
        val decoded = EverythingJson.decodeFromString<PatchBlockOutboxPayload>(outboxJson)
        assertTrue(decoded.setContactIds)
        assertEquals(emptyList<String>(), decoded.contactIds)
    }

    @Test
    fun repeatingBlockThisDayAndEveryTimeBothCarryContactIds() {
        val repeating = PlanBlockDto(
            id = "rep-1",
            title = "Standup",
            startIso = "2027-01-12T09:00:00+07:00",
            endIso = "2027-01-12T09:30:00+07:00",
            repeat = "daily",
            date = "2027-01-12",
            seriesStartIso = "2027-01-01T09:00:00+07:00",
        )
        val withPeople = draft.copy(title = "Standup", contactIds = listOf("c-1"))

        val thisDay = buildBlockSaveMutations(repeating, BlockEditScope.THIS_DAY, withPeople) { "rep-1-day" }
        val create = thisDay[0] as BlockMutation.Create
        assertEquals(listOf("c-1"), create.request.contactIds)
        assertTrue(EverythingJson.encodeToString(create.request).contains(""""contactIds":["c-1"]"""))

        val everyTime = buildBlockSaveMutations(repeating, BlockEditScope.EVERY_TIME, withPeople)
        val patch = everyTime.single() as BlockMutation.Patch
        assertTrue(patch.payload.setContactIds)
        assertEquals(listOf("c-1"), patch.payload.contactIds)

        val cleared = buildBlockSaveMutations(
            repeating,
            BlockEditScope.EVERY_TIME,
            withPeople.copy(contactIds = emptyList()),
        ).single() as BlockMutation.Patch
        assertTrue(cleared.payload.setContactIds)
        assertTrue(buildPatchBlockJson(cleared.payload).contains(""""contactIds":[]"""))
    }

    @Test
    fun oldQueuedOutboxPayloadsStillDecodeWithoutPeopleFields() {
        val oldPatch = EverythingJson.decodeFromString<PatchBlockOutboxPayload>(
            """{"blockId":"b-1","title":"Old title","startIso":"2027-01-12T10:00:00+07:00"}""",
        )
        assertFalse(oldPatch.setContactIds)
        assertNull(oldPatch.contactIds)
        val oldPatchJson = buildPatchBlockJson(oldPatch)
        assertFalse(oldPatchJson.contains("contactIds"))
        assertEquals("""{"title":"Old title","startIso":"2027-01-12T10:00:00+07:00"}""", oldPatchJson)

        val oldCreate = EverythingJson.decodeFromString<CreateBlockRequest>(
            """{"id":"b-old","title":"Old block","startIso":"2027-01-12T10:00:00+07:00","endIso":"2027-01-12T11:00:00+07:00"}""",
        )
        assertTrue(oldCreate.contactIds.isEmpty())

        val oldBlock = EverythingJson.decodeFromString<PlanBlockDto>(
            """{"id":"b-old","title":"Old block","startIso":"2027-01-12T10:00:00+07:00","endIso":"2027-01-12T11:00:00+07:00"}""",
        )
        assertTrue(oldBlock.people.isEmpty())
        // Old saved person lists continue to deserialize with names.
        val newBlock = EverythingJson.decodeFromString<PlanBlockDto>(
            """{"id":"b-new","title":"Coffee","startIso":"2027-01-12T10:00:00+07:00","endIso":"2027-01-12T11:00:00+07:00","people":[{"contactId":"c-1","name":"Alex"}]}""",
        )
        assertEquals(listOf(BlockPersonDto("c-1", "Alex")), newBlock.people)
        assertFalse(BlockPersonDto("c-1", "Alex").toString().contains("Alex"))
    }

    @Test
    fun overlayAndSeriesExpansionCarryResolvedPeople() {
        val names = mapOf("c-1" to "Alex", "c-2" to "Sam")
        val existing = PlanBlockDto(
            id = "b-keep",
            title = "Lunch",
            startIso = "2027-01-12T12:00:00+07:00",
            endIso = "2027-01-12T13:00:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-old", "Old Friend")),
        )
        val entries = listOf(
            OutboxEntity(
                1,
                "k1",
                OutboxKind.CREATE_BLOCK,
                EverythingJson.encodeToString(
                    CreateBlockRequest(
                        id = "b-new",
                        title = "Coffee",
                        startIso = "2027-01-12T10:00:00+07:00",
                        endIso = "2027-01-12T11:00:00+07:00",
                        repeat = "daily",
                        contactIds = listOf("c-1", "c-2"),
                    ),
                ),
                createdAtMs = 1,
            ),
            OutboxEntity(
                2,
                "k2",
                OutboxKind.PATCH_BLOCK,
                EverythingJson.encodeToString(
                    PatchBlockOutboxPayload(blockId = "b-keep", title = "Lunch moved"),
                ),
                createdAtMs = 2,
            ),
            OutboxEntity(
                3,
                "k3",
                OutboxKind.PATCH_BLOCK,
                EverythingJson.encodeToString(
                    PatchBlockOutboxPayload(
                        blockId = "b-keep",
                        setContactIds = true,
                        contactIds = listOf("c-2"),
                    ),
                ),
                createdAtMs = 3,
            ),
        )
        val result = applyPendingOutboxToBlocks(
            baseBlocks = listOf(existing),
            pendingEntries = entries,
            rangeFrom = d("2027-01-12"),
            rangeTo = d("2027-01-14"),
            contactNamesById = names,
        )
        val created = result.filter { it.id == "b-new" }
        assertEquals(3, created.size)
        assertTrue(created.all { it.people == listOf(BlockPersonDto("c-1", "Alex"), BlockPersonDto("c-2", "Sam")) })
        val kept = result.single { it.id == "b-keep" }
        assertEquals("Lunch moved", kept.title)
        // The second patch explicitly replaced the original person with c-2.
        assertEquals(listOf(BlockPersonDto("c-2", "Sam")), kept.people)

        // Old patch without setContactIds preserves the server's people list.
        val preserved = applyPendingOutboxToBlocks(
            baseBlocks = listOf(existing),
            pendingEntries = listOf(
                OutboxEntity(
                    4,
                    "k4",
                    OutboxKind.PATCH_BLOCK,
                    """{"blockId":"b-keep","title":"Lunch again"}""",
                    createdAtMs = 4,
                ),
            ),
            rangeFrom = d("2027-01-12"),
            rangeTo = d("2027-01-12"),
        ).single()
        assertEquals(listOf(BlockPersonDto("c-old", "Old Friend")), preserved.people)

        // Clearing people through outbox patch yields an empty list.
        val cleared = applyPendingOutboxToBlocks(
            baseBlocks = listOf(existing),
            pendingEntries = listOf(
                OutboxEntity(
                    5,
                    "k5",
                    OutboxKind.PATCH_BLOCK,
                    EverythingJson.encodeToString(
                        PatchBlockOutboxPayload(blockId = "b-keep", setContactIds = true, contactIds = emptyList()),
                    ),
                    createdAtMs = 5,
                ),
            ),
            rangeFrom = d("2027-01-12"),
            rangeTo = d("2027-01-12"),
        ).single()
        assertTrue(cleared.people.isEmpty())

        // Series expansion repeats the people list on every occurrence.
        val repeated = expandBlockSeriesLocal(
            id = "rep",
            title = "Standup",
            taskId = null,
            paraItemId = null,
            startIso = "2027-01-12T09:00:00+07:00",
            endIso = "2027-01-12T09:30:00+07:00",
            repeat = "daily",
            rev = 0,
            skippedDates = emptySet(),
            from = d("2027-01-12"),
            to = d("2027-01-13"),
            people = listOf(BlockPersonDto("c-1", "Alex")),
        )
        assertEquals(2, repeated.size)
        assertTrue(repeated.all { it.people == listOf(BlockPersonDto("c-1", "Alex")) })
    }

    @Test
    fun existingAndDragDraftsPreserveBlockPeople() {
        val block = PlanBlockDto(
            id = "b-1",
            title = "Coffee",
            startIso = "2027-01-12T10:00:00+07:00",
            endIso = "2027-01-12T11:00:00+07:00",
            date = "2027-01-12",
            people = listOf(BlockPersonDto("c-1", "Alex"), BlockPersonDto("c-2", "Sam")),
        )
        assertEquals(listOf("c-1", "c-2"), draftForExistingBlock(block).contactIds)
        val dragged = buildBlockDragDraft(
            block = block,
            date = d("2027-01-13"),
            range = com.fromsukong.everything.domain.DragTimeRange(600, 660),
        )
        assertEquals(listOf("c-1", "c-2"), dragged.contactIds)
        val mutation = buildBlockSaveMutations(block, BlockEditScope.THIS_DAY, dragged).single() as BlockMutation.Patch
        assertEquals(listOf("c-1", "c-2"), mutation.payload.contactIds)
    }
}
