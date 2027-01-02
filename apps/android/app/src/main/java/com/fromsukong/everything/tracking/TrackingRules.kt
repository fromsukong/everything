package com.fromsukong.everything.tracking

import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.NotificationSnapshot
import java.nio.charset.StandardCharsets
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.UUID
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject

@Serializable
data class ActivityEventWire(
    val id: String,
    val kind: String,
    val occurredAt: String,
    val data: JsonObject,
)

@Serializable
data class ActivityBatchRequest(
    val deviceId: String,
    val events: List<ActivityEventWire>,
)

@Serializable
data class ActivityBatchResponse(
    val accepted: Int = 0,
    val duplicates: Int = 0,
    val rejectedIds: List<String> = emptyList(),
)

data class RawUsageEvent(
    val eventType: Int,
    val timeMs: Long,
    val packageName: String,
)

data class BuiltActivityBatch(
    val json: String,
    val sentIds: List<String>,
    val invalidIds: List<String>,
)

/** Thread-safe in-memory deduper skipping identical package+title+text within [windowMs]. */
class NotificationDeduper(
    private val windowMs: Long = TrackingRules.NOTIFICATION_DEDUPE_WINDOW_MS,
    private val maxEntries: Int = 512,
) {
    private val seen = LinkedHashMap<String, Long>()

    @Synchronized
    fun shouldSkipAndRecord(
        packageName: String,
        title: String,
        text: String,
        nowMs: Long,
    ): Boolean {
        val cutoff = nowMs - windowMs
        val iter = seen.entries.iterator()
        while (iter.hasNext()) {
            val entry = iter.next()
            if (entry.value < cutoff) {
                iter.remove()
            }
        }
        val key = CaptureRules.sha256Hex(
            "$packageName\u0000$title\u0000$text".toByteArray(StandardCharsets.UTF_8),
        )
        val previous = seen[key]
        if (previous != null && (nowMs - previous) in 0L..windowMs) {
            return true
        }
        seen.remove(key)
        seen[key] = nowMs
        while (seen.size > maxEntries) {
            val oldest = seen.entries.iterator()
            if (oldest.hasNext()) {
                oldest.next()
                oldest.remove()
            } else {
                break
            }
        }
        return false
    }
}

/** Pure tracking rules: no Android framework types cross this boundary. */
object TrackingRules {
    const val KIND_LOCATION = "location"
    const val KIND_APP = "app"
    const val KIND_SCREEN = "screen"
    const val KIND_NOTIFICATION = "notification"

    // Android UsageEvents.Event integer constants (stable from API 26 onward).
    const val EVENT_ACTIVITY_RESUMED = 1
    const val EVENT_ACTIVITY_PAUSED = 2
    const val EVENT_SCREEN_INTERACTIVE = 15
    const val EVENT_SCREEN_NON_INTERACTIVE = 16
    const val EVENT_KEYGUARD_HIDDEN = 18

    const val MAX_BATCH_EVENTS = 500
    const val MAX_BATCH_BYTES = 600_000
    const val NOTIFICATION_TITLE_MAX_CHARS = 200
    const val NOTIFICATION_TEXT_MAX_CHARS = 1_000
    const val NOTIFICATION_DEDUPE_WINDOW_MS = 60_000L
    const val USAGE_LOOKBACK_MS = 7L * 24L * 60L * 60L * 1000L
    const val ACTIVITY_UPLOAD_THROTTLE_MS = 15L * 60L * 1000L
    const val MAX_BATCHES_PER_RUN = 5
    const val NOT_READY_BACKOFF_MS = 60L * 60L * 1000L

    private const val OTP_MASK = "••••"
    private val OTP_KEYWORD_REGEX = Regex(
        "(?i)(otp|code|verif|one[- ]?time|password|(?<![a-z])pin(?![a-z])|รหัส|เลขยืนยัน|โอทีพี|พิน)",
    )

    // 4-8 digits, or two groups ("123-456", "1234 5678"). A further group of 3+ digits on either
    // side means a longer number, such as a phone number. Digits that continue across a decimal
    // point or thousands separator are an amount and stay.
    private val OTP_DIGITS_REGEX = Regex(
        "(?<!\\d)(?<!\\d[.,])" +
            "(?:(?<!\\d{3}[- \u00a0])(?:\\d{3}[- \u00a0]\\d{3}|\\d{4}[- \u00a0]\\d{4})(?![- \u00a0]\\d{3})|\\d{4,8})" +
            "(?![.,]?\\d)",
    )
    private val OCCURRED_AT_FORMATTER: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSxxx").withZone(BangkokZone)

    fun formatOccurredAtBkk(epochMs: Long): String =
        OCCURRED_AT_FORMATTER.format(Instant.ofEpochMilli(epochMs))

    fun deterministicId(kind: String, timeMs: Long, pkg: String, event: String): String =
        UUID.nameUUIDFromBytes("$kind|$timeMs|$pkg|$event".toByteArray(StandardCharsets.UTF_8)).toString()

    fun redactOtp(title: String, text: String): Pair<String, String> {
        val triggered = OTP_KEYWORD_REGEX.containsMatchIn(title) || OTP_KEYWORD_REGEX.containsMatchIn(text)
        if (!triggered) return title to text
        return title.replace(OTP_DIGITS_REGEX, OTP_MASK) to text.replace(OTP_DIGITS_REGEX, OTP_MASK)
    }

    /** Stable across listener reconnects and restarts, which deliver showing notifications again. */
    private fun notificationId(packageName: String, key: String?, postTimeMs: Long, title: String, text: String): String =
        UUID.nameUUIDFromBytes(
            listOf(KIND_NOTIFICATION, packageName, key.orEmpty(), postTimeMs.toString(), title, text)
                .joinToString("\u0000")
                .toByteArray(StandardCharsets.UTF_8),
        ).toString()

    fun truncateChars(value: String, maxChars: Int): String =
        CaptureRules.truncateCodePoints(CaptureRules.stripNul(value), maxChars)

    fun buildLocationPayload(
        lat: Double,
        lon: Double,
        accuracyM: Double,
        altitudeM: Double?,
        speedMps: Double?,
        bearingDeg: Double?,
        batteryPct: Int?,
        charging: Boolean?,
    ): String = buildJsonObject {
        put("lat", JsonPrimitive(lat))
        put("lon", JsonPrimitive(lon))
        put("accuracyM", JsonPrimitive(accuracyM))
        put("altitudeM", altitudeM?.let(::JsonPrimitive) ?: JsonNull)
        put("speedMps", speedMps?.let(::JsonPrimitive) ?: JsonNull)
        put("bearingDeg", bearingDeg?.let(::JsonPrimitive) ?: JsonNull)
        put("batteryPct", batteryPct?.let(::JsonPrimitive) ?: JsonNull)
        put("charging", charging?.let(::JsonPrimitive) ?: JsonNull)
    }.toString()

    fun buildAppPayload(packageName: String, label: String, event: String): String = buildJsonObject {
        put("package", JsonPrimitive(packageName))
        put("label", JsonPrimitive(label))
        put("event", JsonPrimitive(event))
    }.toString()

    fun buildScreenPayload(state: String): String = buildJsonObject {
        put("state", JsonPrimitive(state))
    }.toString()

    fun buildNotificationPayload(
        packageName: String,
        label: String,
        title: String,
        text: String,
        category: String?,
    ): String = buildJsonObject {
        put("package", JsonPrimitive(packageName))
        put("label", JsonPrimitive(label))
        put("title", JsonPrimitive(title))
        put("text", JsonPrimitive(text))
        put("category", category?.let(::JsonPrimitive) ?: JsonNull)
    }.toString()

    fun mapUsageEvent(
        raw: RawUsageEvent,
        labelForPackage: (String) -> String,
    ): TrackedEventEntity? {
        return when (raw.eventType) {
            EVENT_ACTIVITY_RESUMED -> {
                val pkg = raw.packageName.trim()
                if (pkg.isEmpty()) return null
                val event = "foreground"
                TrackedEventEntity(
                    id = deterministicId(KIND_APP, raw.timeMs, pkg, event),
                    kind = KIND_APP,
                    occurredAtMs = raw.timeMs,
                    payload = buildAppPayload(pkg, labelForPackage(pkg).ifBlank { pkg }, event),
                )
            }

            EVENT_ACTIVITY_PAUSED -> {
                val pkg = raw.packageName.trim()
                if (pkg.isEmpty()) return null
                val event = "background"
                TrackedEventEntity(
                    id = deterministicId(KIND_APP, raw.timeMs, pkg, event),
                    kind = KIND_APP,
                    occurredAtMs = raw.timeMs,
                    payload = buildAppPayload(pkg, labelForPackage(pkg).ifBlank { pkg }, event),
                )
            }

            EVENT_SCREEN_INTERACTIVE -> {
                val state = "on"
                TrackedEventEntity(
                    id = deterministicId(KIND_SCREEN, raw.timeMs, "", state),
                    kind = KIND_SCREEN,
                    occurredAtMs = raw.timeMs,
                    payload = buildScreenPayload(state),
                )
            }

            EVENT_SCREEN_NON_INTERACTIVE -> {
                val state = "off"
                TrackedEventEntity(
                    id = deterministicId(KIND_SCREEN, raw.timeMs, "", state),
                    kind = KIND_SCREEN,
                    occurredAtMs = raw.timeMs,
                    payload = buildScreenPayload(state),
                )
            }

            EVENT_KEYGUARD_HIDDEN -> {
                val state = "unlocked"
                TrackedEventEntity(
                    id = deterministicId(KIND_SCREEN, raw.timeMs, "", state),
                    kind = KIND_SCREEN,
                    occurredAtMs = raw.timeMs,
                    payload = buildScreenPayload(state),
                )
            }

            else -> null
        }
    }

    fun buildNotificationEvent(
        snapshot: NotificationSnapshot,
        ownPackage: String,
        category: String?,
        labelForPackage: (String) -> String,
        deduper: NotificationDeduper,
        nowMs: Long = System.currentTimeMillis(),
    ): TrackedEventEntity? {
        if (snapshot.packageName == ownPackage) return null
        if ((snapshot.flags and CaptureRules.FLAG_ONGOING_EVENT) != 0) return null
        if ((snapshot.flags and CaptureRules.FLAG_GROUP_SUMMARY) != 0) return null
        val rawTitle = truncateChars(snapshot.title.orEmpty(), NOTIFICATION_TITLE_MAX_CHARS)
        val rawBody = when {
            !snapshot.bigText.isNullOrEmpty() -> snapshot.bigText
            !snapshot.textLines.isNullOrEmpty() -> snapshot.textLines.joinToString("\n")
            else -> snapshot.text.orEmpty()
        }
        val rawText = truncateChars(rawBody, NOTIFICATION_TEXT_MAX_CHARS)
        if (rawTitle.isEmpty() && rawText.isEmpty()) return null
        val (title, text) = redactOtp(rawTitle, rawText)
        val seenAt = if (snapshot.postTime > 0L) snapshot.postTime else nowMs
        if (deduper.shouldSkipAndRecord(snapshot.packageName, title, text, seenAt)) {
            return null
        }
        val label = labelForPackage(snapshot.packageName).ifBlank { snapshot.packageName }
        return TrackedEventEntity(
            id = notificationId(snapshot.packageName, snapshot.key, snapshot.postTime, title, text),
            kind = KIND_NOTIFICATION,
            occurredAtMs = seenAt,
            payload = buildNotificationPayload(
                packageName = snapshot.packageName,
                label = label,
                title = title,
                text = text,
                category = category,
            ),
        )
    }

    fun buildActivityBatch(
        deviceId: String,
        rows: List<TrackedEventEntity>,
        maxEvents: Int = MAX_BATCH_EVENTS,
        maxBytes: Int = MAX_BATCH_BYTES,
    ): BuiltActivityBatch {
        val prefix = """{"deviceId":${EverythingJson.encodeToString(deviceId)},"events":["""
        val suffix = "]}"
        val prefixBytes = prefix.toByteArray(StandardCharsets.UTF_8).size
        val suffixBytes = suffix.toByteArray(StandardCharsets.UTF_8).size
        var usedBytes = prefixBytes + suffixBytes

        val encodedEvents = ArrayList<String>()
        val sentIds = ArrayList<String>()
        val invalidIds = ArrayList<String>()

        for (row in rows) {
            if (sentIds.size >= maxEvents) break
            val dataObj = runCatching { EverythingJson.parseToJsonElement(row.payload).jsonObject }.getOrNull()
            if (dataObj == null) {
                invalidIds.add(row.id)
                continue
            }
            val wire = ActivityEventWire(
                id = row.id,
                kind = row.kind,
                occurredAt = formatOccurredAtBkk(row.occurredAtMs),
                data = dataObj,
            )
            val wireJson = EverythingJson.encodeToString(wire)
            val wireBytes = wireJson.toByteArray(StandardCharsets.UTF_8).size
            val commaBytes = if (encodedEvents.isEmpty()) 0 else 1
            if (usedBytes + commaBytes + wireBytes > maxBytes) {
                if (encodedEvents.isEmpty()) {
                    // Single row alone exceeds limit; drop so queue cannot stall forever.
                    invalidIds.add(row.id)
                    continue
                }
                break
            }
            encodedEvents.add(wireJson)
            sentIds.add(row.id)
            usedBytes += commaBytes + wireBytes
        }

        val json = if (sentIds.isEmpty()) {
            ""
        } else {
            buildString(usedBytes) {
                append(prefix)
                encodedEvents.forEachIndexed { idx, ev ->
                    if (idx > 0) append(',')
                    append(ev)
                }
                append(suffix)
            }
        }
        return BuiltActivityBatch(json = json, sentIds = sentIds, invalidIds = invalidIds)
    }
}
