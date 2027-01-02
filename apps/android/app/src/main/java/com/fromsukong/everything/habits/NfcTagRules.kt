package com.fromsukong.everything.habits

import com.fromsukong.everything.data.TrackedEventEntity
import java.nio.charset.StandardCharsets
import java.util.Locale
import java.util.UUID
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject

const val NFC_SCHEME = "everything"
const val NFC_HOST = "nfc"
const val NFC_APP_PACKAGE = "com.fromsukong.everything"
const val NFC_EVENT_KIND = "nfc"
const val NFC_DEDUPE_WINDOW_MS = 60_000L

private val UUID_REGEX = Regex(
    "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$",
)
private val HEX_UID_REGEX = Regex("^[0-9a-f]{8,20}$")
private val STRICT_URI_REGEX = Regex(
    "^everything://nfc/([0-9a-fA-F\\-]+)$",
)

fun normalizeTagId(raw: String): String =
    raw.trim().lowercase(Locale.US)

/**
 * Only canonical UUIDs or ISO14443 hardware UIDs in hex (4..10 bytes, even length).
 * Rejects empty, oversized, whitespace, control, or arbitrary strings from untrusted intents.
 */
fun isValidTagId(raw: String): Boolean {
    if (raw.isEmpty() || raw.any { it.isWhitespace() || it.isISOControl() }) return false
    val norm = raw.lowercase(Locale.US)
    if (UUID_REGEX.matches(norm)) return true
    return norm.length % 2 == 0 && HEX_UID_REGEX.matches(norm)
}

fun encodeNfcUri(tagId: String): String {
    val norm = normalizeTagId(tagId)
    require(isValidTagId(norm)) { "Invalid NFC tag id" }
    return "$NFC_SCHEME://$NFC_HOST/$norm"
}

/**
 * Strictly parses `everything://nfc/<tagId>` with no query, fragment, or extra path segments.
 * Returns normalized lowercase tagId or null when invalid.
 */
fun parseNfcUri(rawUri: String?): String? {
    if (rawUri.isNullOrEmpty() || rawUri.any { it.isWhitespace() || it.isISOControl() }) return null
    val match = STRICT_URI_REGEX.matchEntire(rawUri) ?: return null
    val candidate = match.groupValues[1]
    return if (isValidTagId(candidate)) candidate.lowercase(Locale.US) else null
}

/** Converts raw NFC tag hardware UID bytes (4..10 bytes) to lowercase hex. */
fun uidBytesToHex(uid: ByteArray?): String? {
    if (uid == null || uid.size !in 4..10) return null
    val out = StringBuilder(uid.size * 2)
    for (b in uid) {
        val v = b.toInt() and 0xFF
        out.append("0123456789abcdef"[v ushr 4])
        out.append("0123456789abcdef"[v and 0x0F])
    }
    return out.toString()
}

/** Deterministic UUID per normalized tagId per UTC minute so a double tap counts once. */
fun deterministicNfcEventId(tagId: String, occurredAtMs: Long): String {
    val norm = normalizeTagId(tagId)
    require(isValidTagId(norm)) { "Invalid NFC tag id" }
    val minuteBucket = Math.floorDiv(occurredAtMs, NFC_DEDUPE_WINDOW_MS)
    val seed = "$NFC_EVENT_KIND|$norm|$minuteBucket"
    return UUID.nameUUIDFromBytes(seed.toByteArray(StandardCharsets.UTF_8)).toString()
}

fun buildNfcPayloadJson(tagId: String): String {
    val norm = normalizeTagId(tagId)
    require(isValidTagId(norm)) { "Invalid NFC tag id" }
    return buildJsonObject {
        put("tagId", JsonPrimitive(norm))
    }.toString()
}

fun buildNfcTrackedEvent(tagId: String, occurredAtMs: Long): TrackedEventEntity? {
    val norm = normalizeTagId(tagId)
    if (!isValidTagId(norm)) return null
    return TrackedEventEntity(
        id = deterministicNfcEventId(norm, occurredAtMs),
        kind = NFC_EVENT_KIND,
        occurredAtMs = occurredAtMs,
        payload = buildNfcPayloadJson(norm),
    )
}

fun matchHabitForTag(habits: List<HabitProgressDto>, tagId: String): HabitProgressDto? {
    val norm = normalizeTagId(tagId)
    if (!isValidTagId(norm)) return null
    return habits.firstOrNull { habit ->
        if (habit.kind != HabitKind.NFC) return@firstOrNull false
        val params = habit.parsedParams() as? HabitParams.Nfc ?: return@firstOrNull false
        params.tagIds.any { normalizeTagId(it) == norm }
    }
}

fun formatNfcTapMessage(habitName: String?): String {
    val trimmed = habitName?.trim().orEmpty()
    return if (trimmed.isNotEmpty()) "$trimmed done" else "Tag recorded"
}
