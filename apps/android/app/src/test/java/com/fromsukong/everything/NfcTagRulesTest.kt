package com.fromsukong.everything.habits

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NfcTagRulesTest {
    private val sampleUuid = "550e8400-e29b-41d4-a716-446655440000"
    private val sampleUid = "04a1b2c3d4e5f6"

    @Test
    fun encodeAndParseUuidRoundTrip() {
        val uri = encodeNfcUri(sampleUuid.uppercase())
        assertEquals("everything://nfc/$sampleUuid", uri)
        assertEquals(sampleUuid, parseNfcUri(uri))
        assertEquals(sampleUuid, parseNfcUri("everything://nfc/${sampleUuid.uppercase()}"))
    }

    @Test
    fun encodeAndParseHardwareUidRoundTrip() {
        val uri = encodeNfcUri("04A1B2C3D4E5F6")
        assertEquals("everything://nfc/$sampleUid", uri)
        assertEquals(sampleUid, parseNfcUri(uri))
    }

    @Test
    fun rejectsMalformedOrUntrustedUris() {
        assertNull(parseNfcUri(null))
        assertNull(parseNfcUri(""))
        assertNull(parseNfcUri("https://example.invalid/nfc/$sampleUuid"))
        assertNull(parseNfcUri("everything://other/$sampleUuid"))
        assertNull(parseNfcUri("everything://nfc/"))
        assertNull(parseNfcUri("everything://nfc/not-a-valid-tag"))
        assertNull(parseNfcUri("everything://nfc/$sampleUuid/extra"))
        assertNull(parseNfcUri("everything://nfc/$sampleUuid?foo=bar"))
        assertNull(parseNfcUri("everything://nfc/$sampleUuid#frag"))
        assertNull(parseNfcUri("everything://nfc/04a1b2c")) // odd hex length
        assertNull(parseNfcUri("everything://nfc/04a1")) // too short
        assertNull(parseNfcUri("everything://nfc/00112233445566778899aa")) // too long (>10 bytes)
    }

    @Test
    fun validatesTagIdsStrictly() {
        assertTrue(isValidTagId(sampleUuid))
        assertTrue(isValidTagId(sampleUid))
        assertTrue(isValidTagId("DEADBEEF")) // 4-byte UID
        assertFalse(isValidTagId(""))
        assertFalse(isValidTagId("   "))
        assertFalse(isValidTagId("sunscreen-tag"))
        assertFalse(isValidTagId("../$sampleUuid"))
        assertFalse(isValidTagId("$sampleUuid\n"))
        assertFalse(isValidTagId("abc123")) // 3 bytes / odd
    }

    @Test
    fun uidBytesToHexConvertsValidLengths() {
        assertEquals("04a1b2c3", uidBytesToHex(byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte())))
        assertEquals("04a1b2c3d4e5f6", uidBytesToHex(byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte(), 0xD4.toByte(), 0xE5.toByte(), 0xF6.toByte())))
        assertNull(uidBytesToHex(null))
        assertNull(uidBytesToHex(byteArrayOf(0x01, 0x02, 0x03)))
        assertNull(uidBytesToHex(ByteArray(11)))
    }

    @Test
    fun deterministicEventIdDedupesPerTagPerMinute() {
        val baseMinuteMs = 1_798_855_200_000L // exact minute boundary
        val id1 = deterministicNfcEventId(sampleUuid, baseMinuteMs + 1_000L)
        val id2 = deterministicNfcEventId(sampleUuid.uppercase(), baseMinuteMs + 59_999L)
        val nextMinuteId = deterministicNfcEventId(sampleUuid, baseMinuteMs + 60_000L)
        val otherTagId = deterministicNfcEventId(sampleUid, baseMinuteMs + 1_000L)

        assertEquals(id1, id2)
        assertNotEquals(id1, nextMinuteId)
        assertNotEquals(id1, otherTagId)
    }

    @Test
    fun buildNfcTrackedEventCreatesValidPayload() {
        val event = buildNfcTrackedEvent(sampleUuid.uppercase(), 1_798_855_205_000L)
        assertNotNull(event)
        assertEquals("nfc", event!!.kind)
        assertEquals(deterministicNfcEventId(sampleUuid, 1_798_855_205_000L), event.id)
        val parsed = Json.parseToJsonElement(event.payload).jsonObject
        assertEquals(sampleUuid, parsed["tagId"]?.jsonPrimitive?.content)

        assertNull(buildNfcTrackedEvent("invalid-tag", 1_798_855_205_000L))
    }

    @Test
    fun matchHabitAndFormatMessage() {
        val habits = listOf(
            HabitProgressDto(
                id = "h1",
                name = "Sunscreen",
                kind = HabitKind.NFC,
                params = HabitParams.Nfc(listOf(sampleUuid.uppercase())).toJsonObject(),
            ),
            HabitProgressDto(
                id = "h2",
                name = "Walk",
                kind = HabitKind.STEPS,
                params = HabitParams.Steps(8000).toJsonObject(),
            ),
        )
        assertEquals("Sunscreen", matchHabitForTag(habits, sampleUuid)?.name)
        assertNull(matchHabitForTag(habits, sampleUid))
        assertEquals("Sunscreen done", formatNfcTapMessage("Sunscreen"))
        assertEquals("Tag recorded", formatNfcTapMessage(null))
        assertEquals("Tag recorded", formatNfcTapMessage("  "))
    }
}
