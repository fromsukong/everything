package com.fromsukong.everything

import com.fromsukong.everything.money.CaptureRules
import com.fromsukong.everything.money.NotificationSnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import java.time.Instant
import org.junit.Test

class CaptureRulesTest {
    private fun snapshot(
        packageName: String = "com.example.bank",
        key: String? = "key-1",
        flags: Int = 0,
        whenMs: Long = 123_456L,
        postTime: Long = 200_000L,
        title: String? = "Title",
        bigText: String? = null,
        textLines: List<String>? = null,
        text: String? = "Body",
    ) = NotificationSnapshot(
        packageName = packageName,
        key = key,
        flags = flags,
        notificationWhen = whenMs,
        postTime = postTime,
        title = title,
        bigText = bigText,
        textLines = textLines,
        text = text,
    )

    @Test
    fun externalIdMatchesPinnedSha256AndIsStableOnRepost() {
        val first = CaptureRules.capture(snapshot(), "com.fromsukong.everything")!!
        assertEquals("1f3e7268a93c8e48427dbb647be6443491a7c9f2df7beecf18c2db06ce26cb4d", first.externalId)
        assertEquals(first.externalId, CaptureRules.capture(snapshot(), "com.fromsukong.everything")!!.externalId)
        assertEquals("2027-01-01T00:00:00.123Z", CaptureRules.postedAt(Instant.parse("2027-01-01T00:00:00.123Z").toEpochMilli()))
    }

    @Test
    fun externalIdChangesWithWhenAndFallsBackToPostTime() {
        val base = CaptureRules.capture(snapshot(), "com.fromsukong.everything")!!
        val differentWhen = CaptureRules.capture(snapshot(whenMs = 123_457L), "com.fromsukong.everything")!!
        assertNotEquals(base.externalId, differentWhen.externalId)

        val zeroWhenA = CaptureRules.capture(snapshot(whenMs = 0L, postTime = 500L), "com.fromsukong.everything")!!
        val zeroWhenB = CaptureRules.capture(snapshot(whenMs = 0L, postTime = 501L), "com.fromsukong.everything")!!
        assertNotEquals(zeroWhenA.externalId, zeroWhenB.externalId)
    }

    @Test
    fun skipsSummariesOngoingOwnPackageAndEmpty() {
        val own = "com.fromsukong.everything"
        assertNull(CaptureRules.capture(snapshot(flags = CaptureRules.FLAG_GROUP_SUMMARY), own))
        assertNull(CaptureRules.capture(snapshot(flags = CaptureRules.FLAG_ONGOING_EVENT), own))
        assertNull(CaptureRules.capture(snapshot(packageName = own), own))
        assertNull(CaptureRules.capture(snapshot(title = null, text = null), own))
        assertNull(CaptureRules.capture(snapshot(title = "", text = "\u0000\u0000"), own))
        assertNotNull(CaptureRules.capture(snapshot(flags = 0x40), own))
    }

    @Test
    fun assemblesTextPrecedenceAndStripsNul() {
        val captured = CaptureRules.capture(
            snapshot(
                title = "\u0000Title\u0000",
                bigText = "\u0000Big\u0000Text",
                textLines = listOf("line one", "line two"),
                text = "ignored",
            ),
            "com.fromsukong.everything",
        )!!
        assertEquals("Title", captured.title)
        assertEquals("BigText", captured.text)

        val lines = CaptureRules.capture(
            snapshot(title = "Title", bigText = null, textLines = listOf("line one", "line two"), text = "ignored"),
            "com.fromsukong.everything",
        )!!
        assertEquals("line one\nline two", lines.text)

        val plain = CaptureRules.capture(
            snapshot(title = "Title", bigText = null, textLines = emptyList(), text = "plain text"),
            "com.fromsukong.everything",
        )!!
        assertEquals("plain text", plain.text)
    }

    @Test
    fun truncatesTitleAndTextByCodePointsWithoutSplittingSurrogatePairs() {
        val emoji = "😀"
        val captured = CaptureRules.capture(
            snapshot(
                title = emoji.repeat(600),
                text = "a" + emoji.repeat(4_000),
            ),
            "com.fromsukong.everything",
        )!!
        assertEquals(emoji.repeat(500), captured.title)
        assertEquals("a" + emoji.repeat(3_999), captured.text)
        assertEquals(500, captured.title.codePointCount(0, captured.title.length))
        assertEquals(4_000, captured.text.codePointCount(0, captured.text.length))

        assertEquals("a😀", CaptureRules.truncateCodePoints("a😀b", 2))
        assertEquals(0, CaptureRules.truncateCodePoints("a😀", 0).length)
    }
}
