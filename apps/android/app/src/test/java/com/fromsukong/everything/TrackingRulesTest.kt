package com.fromsukong.everything

import com.fromsukong.everything.data.EverythingJson
import com.fromsukong.everything.data.TrackedEventEntity
import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.NotificationSnapshot
import com.fromsukong.everything.tracking.ActivityBatchRequest
import com.fromsukong.everything.tracking.NotificationDeduper
import com.fromsukong.everything.tracking.RawUsageEvent
import com.fromsukong.everything.tracking.TrackingRules
import java.nio.charset.StandardCharsets
import java.time.Instant
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackingRulesTest {

    @Test
    fun occurredAtUsesBangkokOffset() {
        val ms = Instant.parse("2027-01-02T04:00:00Z").toEpochMilli()
        assertEquals("2027-01-02T11:00:00.000+07:00", TrackingRules.formatOccurredAtBkk(ms))
    }

    @Test
    fun redactOtpMasksFourToEightDigitsInBothTitleAndTextWhenKeywordPresent() {
        val (t1, b1) = TrackingRules.redactOtp("Security Alert", "Your OTP is 482910")
        assertEquals("Security Alert", t1)
        assertEquals("Your OTP is ••••", b1)

        val (t2, b2) = TrackingRules.redactOtp("Code 1234", "Use verification 98765432")
        assertEquals("Code ••••", t2)
        assertEquals("Use verification ••••", b2)

        val (t3, b3) = TrackingRules.redactOtp("Ref 5678", "กรุณากรอกรหัสยืนยัน 123456")
        assertEquals("Ref ••••", t3)
        assertEquals("กรุณากรอกรหัสยืนยัน ••••", b3)

        // Keyword in text also masks digits in title.
        val (t4, b4) = TrackingRules.redactOtp("4321", "your code below")
        assertEquals("••••", t4)
        assertEquals("your code below", b4)

        // Longer digit runs (e.g. 10-digit phone number) are left untouched.
        val (t5, b5) = TrackingRules.redactOtp("OTP", "Call 0800000000 code 654321")
        assertEquals("OTP", t5)
        assertEquals("Call 0800000000 code ••••", b5)

        // No trigger keyword leaves digits alone.
        val (t6, b6) = TrackingRules.redactOtp("Delivery", "Order 123456 arrived")
        assertEquals("Delivery", t6)
        assertEquals("Order 123456 arrived", b6)
    }

    @Test
    fun notificationRulesSkipInvalidTruncateAndDedupeWithin60Seconds() {
        val own = "com.fromsukong.everything"
        val deduper = NotificationDeduper(windowMs = 60_000L)
        val base = NotificationSnapshot(
            packageName = "com.example.chat",
            key = "k1",
            flags = 0,
            notificationWhen = 1_000L,
            postTime = 100_000L,
            title = "a".repeat(250),
            bigText = "b".repeat(1_200),
            textLines = null,
            text = "ignored",
        )

        assertNull(TrackingRules.buildNotificationEvent(base.copy(packageName = own), own, null, { it }, deduper))
        assertNull(TrackingRules.buildNotificationEvent(base.copy(flags = CaptureRules.FLAG_ONGOING_EVENT), own, null, { it }, deduper))
        assertNull(TrackingRules.buildNotificationEvent(base.copy(flags = CaptureRules.FLAG_GROUP_SUMMARY), own, null, { it }, deduper))
        assertNull(TrackingRules.buildNotificationEvent(base.copy(title = "", bigText = "", text = ""), own, null, { it }, deduper))

        val first = TrackingRules.buildNotificationEvent(
            base,
            own,
            category = "msg",
            labelForPackage = { "Example Chat" },
            deduper = deduper,
        )
        assertNotNull(first)
        val data = EverythingJson.parseToJsonElement(first!!.payload).jsonObject
        assertEquals(200, data["title"]!!.jsonPrimitive.content.length)
        assertEquals(1_000, data["text"]!!.jsonPrimitive.content.length)
        assertEquals("Example Chat", data["label"]!!.jsonPrimitive.content)
        assertEquals("msg", data["category"]!!.jsonPrimitive.content)

        // Identical within 60 s is skipped.
        assertNull(
            TrackingRules.buildNotificationEvent(
                base.copy(postTime = 160_000L),
                own,
                category = "msg",
                labelForPackage = { "Example Chat" },
                deduper = deduper,
            ),
        )
        // After 60 s is recorded again.
        assertNotNull(
            TrackingRules.buildNotificationEvent(
                base.copy(postTime = 160_001L),
                own,
                category = "msg",
                labelForPackage = { "Example Chat" },
                deduper = deduper,
            ),
        )
    }

    @Test
    fun usageEventMappingProducesExpectedKindsAndStableDeterministicIds() {
        val labeler: (String) -> String = { "App $it" }
        val t = 1_800_000_000_000L

        val resumed1 = TrackingRules.mapUsageEvent(RawUsageEvent(1, t, "com.example.one"), labeler)!!
        val resumed2 = TrackingRules.mapUsageEvent(RawUsageEvent(1, t, "com.example.one"), labeler)!!
        assertEquals(resumed1.id, resumed2.id)
        assertEquals("app", resumed1.kind)
        val rData = EverythingJson.parseToJsonElement(resumed1.payload).jsonObject
        assertEquals("foreground", rData["event"]!!.jsonPrimitive.content)
        assertEquals("App com.example.one", rData["label"]!!.jsonPrimitive.content)

        val paused = TrackingRules.mapUsageEvent(RawUsageEvent(2, t, "com.example.one"), labeler)!!
        assertEquals("app", paused.kind)
        assertNotEquals(resumed1.id, paused.id)
        assertEquals("background", EverythingJson.parseToJsonElement(paused.payload).jsonObject["event"]!!.jsonPrimitive.content)

        val screenOn = TrackingRules.mapUsageEvent(RawUsageEvent(15, t, ""), labeler)!!
        val screenOff = TrackingRules.mapUsageEvent(RawUsageEvent(16, t, ""), labeler)!!
        val unlocked = TrackingRules.mapUsageEvent(RawUsageEvent(18, t, ""), labeler)!!
        assertEquals("screen", screenOn.kind)
        assertEquals("on", EverythingJson.parseToJsonElement(screenOn.payload).jsonObject["state"]!!.jsonPrimitive.content)
        assertEquals("off", EverythingJson.parseToJsonElement(screenOff.payload).jsonObject["state"]!!.jsonPrimitive.content)
        assertEquals("unlocked", EverythingJson.parseToJsonElement(unlocked.payload).jsonObject["state"]!!.jsonPrimitive.content)
        assertEquals(screenOn.id, TrackingRules.mapUsageEvent(RawUsageEvent(15, t, ""), labeler)!!.id)
        assertNotEquals(screenOn.id, screenOff.id)
        assertNotEquals(screenOff.id, unlocked.id)

        assertNull(TrackingRules.mapUsageEvent(RawUsageEvent(99, t, "com.example.one"), labeler))
        assertNull(TrackingRules.mapUsageEvent(RawUsageEvent(1, t, "  "), labeler))
    }

    @Test
    fun batchingEnforces500EventLimitAnd600KbByteLimit() {
        val t = Instant.parse("2027-01-02T04:00:00Z").toEpochMilli()
        val many = (1..650).map { i ->
            TrackedEventEntity(
                id = "id-$i",
                kind = "screen",
                occurredAtMs = t + i * 1_000L,
                payload = TrackingRules.buildScreenPayload("on"),
            )
        }
        val countBatch = TrackingRules.buildActivityBatch("dev-1", many)
        assertEquals(500, countBatch.sentIds.size)
        assertEquals("id-1", countBatch.sentIds.first())
        assertEquals("id-500", countBatch.sentIds.last())
        assertTrue(countBatch.invalidIds.isEmpty())
        val decoded = EverythingJson.decodeFromString<ActivityBatchRequest>(countBatch.json)
        assertEquals("dev-1", decoded.deviceId)
        assertEquals(500, decoded.events.size)
        assertEquals("2027-01-02T11:00:01.000+07:00", decoded.events.first().occurredAt)

        // Multi-byte Thai text forces byte-cap well below 500 events.
        val heavyText = "ก".repeat(900)
        val heavyRows = (1..300).map { i ->
            TrackedEventEntity(
                id = "heavy-$i",
                kind = "notification",
                occurredAtMs = t + i * 1_000L,
                payload = TrackingRules.buildNotificationPayload(
                    packageName = "com.example.msg",
                    label = "Msg",
                    title = "Hello",
                    text = heavyText,
                    category = null,
                ),
            )
        }
        val byteBatch = TrackingRules.buildActivityBatch("dev-1", heavyRows)
        val actualBytes = byteBatch.json.toByteArray(StandardCharsets.UTF_8).size
        assertTrue("Expected batch <= 600000 bytes, got $actualBytes", actualBytes <= 600_000)
        assertTrue("Expected fewer than 300 events, got ${byteBatch.sentIds.size}", byteBatch.sentIds.size in 1..299)
        assertTrue(byteBatch.invalidIds.isEmpty())

        // Invalid JSON payload is reported in invalidIds so queue does not stall.
        val invalidBatch = TrackingRules.buildActivityBatch(
            "dev-1",
            listOf(
                TrackedEventEntity("bad-1", "screen", t, "not-json"),
                TrackedEventEntity("ok-1", "screen", t + 1, TrackingRules.buildScreenPayload("off")),
            ),
        )
        assertEquals(listOf("bad-1"), invalidBatch.invalidIds)
        assertEquals(listOf("ok-1"), invalidBatch.sentIds)
    }
}
