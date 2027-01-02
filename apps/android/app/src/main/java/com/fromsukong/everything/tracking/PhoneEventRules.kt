package com.fromsukong.everything.tracking

import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.money.CaptureRules
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.math.roundToLong
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put

/** A call log row. [type] is CallLog.Calls.TYPE. */
data class CallRow(
    val dateMs: Long,
    val type: Int,
    val number: String,
    val cachedName: String?,
    val durationSec: Long,
)

/** A stored text message. [type] is Telephony.Sms.TYPE. */
data class SmsRow(
    val dateMs: Long,
    val type: Int,
    val address: String,
    val body: String,
)

/** What MediaStore knows about a photo or video. No file name and no contents. */
data class MediaRow(
    val mediaId: Long,
    val isVideo: Boolean,
    val mimeType: String,
    val width: Int,
    val height: Int,
    val sizeBytes: Long,
    val dateTakenMs: Long?,
    val dateAddedSec: Long,
    val durationMs: Long?,
    val folder: String,
) {
    val addedMs: Long get() = dateAddedSec * 1_000L
    val occurredAtMs: Long get() = dateTakenMs?.takeIf { it > 0L } ?: addedMs
}

data class StepsBucket(val startMs: Long, val endMs: Long, val count: Long)

data class HeartRateBucket(
    val startMs: Long,
    val endMs: Long,
    val min: Long,
    val avg: Long,
    val max: Long,
    val samples: Long,
)

data class ExerciseItem(
    val recordId: String,
    val startMs: Long,
    val endMs: Long,
    val type: String,
    val title: String?,
)

data class ExerciseTotals(val distanceM: Double? = null, val energyKcal: Double? = null)

/** Pure mapping from phone rows to activity events. No Android framework types cross this boundary. */
object PhoneEventRules {
    const val KIND_STEPS = "steps"
    const val KIND_HEART_RATE = "heart_rate"
    const val KIND_EXERCISE = "exercise"
    const val KIND_CALL = "call"
    const val KIND_SMS = "sms"
    const val KIND_MEDIA = "media"

    /** The server's limit on one event's `data` object. */
    const val MAX_DATA_BYTES = 8 * 1024
    const val MAX_LABEL_CHARS = 200

    const val BUCKET_MS = 15L * 60L * 1_000L

    /** Watches sync late and the server keeps the first copy, so a bucket waits before it is sent. */
    const val HEALTH_SETTLE_MS = 2L * 60L * 60L * 1_000L

    const val SMS_TYPE_INBOX = 1
    const val SMS_TYPE_SENT = 2

    fun floorToBucket(ms: Long): Long = Math.floorDiv(ms, BUCKET_MS) * BUCKET_MS

    fun ceilToBucket(ms: Long): Long = floorToBucket(ms + BUCKET_MS - 1L)

    fun callDirection(type: Int): String = when (type) {
        1 -> "incoming"
        2 -> "outgoing"
        3 -> "missed"
        5 -> "rejected"
        else -> "other"
    }

    // The cached name and duration can be filled in later, so neither is part of the id.
    fun callId(row: CallRow): String = eventId(KIND_CALL, row.dateMs, row.type, row.number)

    fun callEvent(row: CallRow): TrackedEventEntity = event(callId(row), KIND_CALL, row.dateMs) {
        put("direction", callDirection(row.type))
        put("number", label(row.number))
        row.cachedName?.let(::label)?.takeIf { it.isNotBlank() }?.let { put("name", it) }
        put("durationSec", row.durationSec.coerceAtLeast(0L))
    }

    /**
     * The message as it may be stored. The one-time-code mask runs on the whole text first, so
     * cutting it to size cannot hide the word that marked a code. The id uses the masked text:
     * a hash of the original would let a short code be guessed back.
     */
    fun smsEvent(row: SmsRow): TrackedEventEntity {
        val direction = if (row.type == SMS_TYPE_SENT) "sent" else "received"
        val address = label(row.address)
        val masked = TrackingRules.redactOtp(address, CaptureRules.stripNul(row.body)).second
        val payload = { body: String ->
            buildJsonObject {
                put("direction", direction)
                put("address", address)
                put("body", body)
            }.toString()
        }
        return TrackedEventEntity(
            id = eventId(KIND_SMS, row.dateMs, direction, address, masked),
            kind = KIND_SMS,
            occurredAtMs = row.dateMs,
            payload = payload(longestPrefixThatFits(masked, MAX_DATA_BYTES, payload)),
        )
    }

    /** The longest prefix, in whole code points, whose payload stays within [maxBytes] of UTF-8. */
    fun longestPrefixThatFits(value: String, maxBytes: Int, payloadOf: (String) -> String): String {
        fun fits(text: String) = payloadOf(text).toByteArray(StandardCharsets.UTF_8).size <= maxBytes
        if (fits(value)) return value
        var low = 0
        var high = value.codePointCount(0, value.length)
        while (low < high) {
            val mid = (low + high + 1) / 2
            if (fits(CaptureRules.truncateCodePoints(value, mid))) low = mid else high = mid - 1
        }
        return CaptureRules.truncateCodePoints(value, low)
    }

    fun mediaId(row: MediaRow): String =
        eventId(KIND_MEDIA, if (row.isVideo) "video" else "image", row.mediaId, row.dateAddedSec)

    fun mediaEvent(row: MediaRow, location: Pair<Double, Double>?): TrackedEventEntity =
        event(mediaId(row), KIND_MEDIA, row.occurredAtMs) {
            put("mimeType", label(row.mimeType))
            put("width", row.width.coerceAtLeast(0))
            put("height", row.height.coerceAtLeast(0))
            put("sizeBytes", row.sizeBytes.coerceAtLeast(0L))
            if (row.isVideo) {
                row.durationMs?.takeIf { it > 0L }?.let { put("durationSec", it / 1_000L) }
            }
            put("folder", label(row.folder))
            location?.let { (lat, lon) ->
                put("lat", lat)
                put("lon", lon)
            }
        }

    fun stepsId(startMs: Long): String = eventId(KIND_STEPS, startMs)

    fun stepsEvent(bucket: StepsBucket): TrackedEventEntity =
        event(stepsId(bucket.startMs), KIND_STEPS, bucket.startMs) {
            putSpan(bucket.startMs, bucket.endMs)
            put("count", bucket.count)
        }

    fun heartRateId(startMs: Long): String = eventId(KIND_HEART_RATE, startMs)

    fun heartRateEvent(bucket: HeartRateBucket): TrackedEventEntity =
        event(heartRateId(bucket.startMs), KIND_HEART_RATE, bucket.startMs) {
            putSpan(bucket.startMs, bucket.endMs)
            put("min", bucket.min)
            put("avg", bucket.avg)
            put("max", bucket.max)
            put("samples", bucket.samples)
        }

    fun exerciseId(item: ExerciseItem): String =
        eventId(KIND_EXERCISE, item.recordId.ifBlank { "${item.startMs}|${item.endMs}|${item.type}" })

    fun exerciseEvent(item: ExerciseItem, totals: ExerciseTotals): TrackedEventEntity =
        event(exerciseId(item), KIND_EXERCISE, item.startMs) {
            putSpan(item.startMs, item.endMs)
            put("type", item.type)
            item.title?.let(::label)?.takeIf { it.isNotBlank() }?.let { put("title", it) }
            totals.distanceM?.takeIf { it.isFinite() && it > 0.0 }?.let { put("distanceM", oneDecimal(it)) }
            totals.energyKcal?.takeIf { it.isFinite() && it > 0.0 }?.let { put("energyKcal", oneDecimal(it)) }
        }

    private fun eventId(vararg parts: Any): String =
        UUID.nameUUIDFromBytes(parts.joinToString("\u0000").toByteArray(StandardCharsets.UTF_8)).toString()

    private fun label(value: String): String = TrackingRules.truncateChars(value, MAX_LABEL_CHARS)

    private fun oneDecimal(value: Double): Double = (value * 10.0).roundToLong() / 10.0

    private fun JsonObjectBuilder.putSpan(startMs: Long, endMs: Long) {
        put("startAt", TrackingRules.formatOccurredAtBkk(startMs))
        put("endAt", TrackingRules.formatOccurredAtBkk(endMs))
    }

    private inline fun event(
        id: String,
        kind: String,
        occurredAtMs: Long,
        data: JsonObjectBuilder.() -> Unit,
    ): TrackedEventEntity =
        TrackedEventEntity(id = id, kind = kind, occurredAtMs = occurredAtMs, payload = buildJsonObject(data).toString())
}
