package com.fromsukong.everything.money

import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.Locale

data class NotificationSnapshot(
    val packageName: String,
    val key: String?,
    val flags: Int,
    val notificationWhen: Long,
    val postTime: Long,
    val title: String?,
    val bigText: String?,
    val textLines: List<String>?,
    val text: String?,
)

data class CapturedNotification(
    val externalId: String,
    val packageName: String,
    val postedAt: String,
    val title: String,
    val text: String,
)

/** Pure notification capture rules: no Android framework types cross this boundary. */
object CaptureRules {
    const val FLAG_GROUP_SUMMARY = 0x200
    const val FLAG_ONGOING_EVENT = 0x2
    const val MAX_TITLE_CODE_POINTS = 500
    const val MAX_TEXT_CODE_POINTS = 4_000

    fun shouldSkip(snapshot: NotificationSnapshot, ownPackage: String): Boolean {
        if (snapshot.packageName == ownPackage) return true
        if ((snapshot.flags and FLAG_GROUP_SUMMARY) != 0) return true
        if ((snapshot.flags and FLAG_ONGOING_EVENT) != 0) return true
        val title = assembleTitle(snapshot.title)
        val text = assembleText(snapshot.bigText, snapshot.textLines, snapshot.text)
        return title.isEmpty() && text.isEmpty()
    }

    fun capture(snapshot: NotificationSnapshot, ownPackage: String): CapturedNotification? {
        if (shouldSkip(snapshot, ownPackage)) return null
        val title = assembleTitle(snapshot.title)
        val text = assembleText(snapshot.bigText, snapshot.textLines, snapshot.text)
        val timestamp = if (snapshot.notificationWhen > 0) snapshot.notificationWhen else snapshot.postTime
        val id = externalId(
            packageName = snapshot.packageName,
            key = snapshot.key,
            timestamp = timestamp,
            title = title,
            text = text,
        )
        return CapturedNotification(
            externalId = id,
            packageName = snapshot.packageName,
            postedAt = postedAt(snapshot.postTime),
            title = title,
            text = text,
        )
    }

    fun assembleTitle(rawTitle: String?): String =
        truncateCodePoints(stripNul(rawTitle.orEmpty()), MAX_TITLE_CODE_POINTS)

    fun assembleText(bigText: String?, textLines: List<String>?, text: String?): String {
        val raw = when {
            !bigText.isNullOrEmpty() -> bigText
            !textLines.isNullOrEmpty() -> textLines.joinToString("\n")
            else -> text.orEmpty()
        }
        return truncateCodePoints(stripNul(raw), MAX_TEXT_CODE_POINTS)
    }

    fun stripNul(value: String): String = value.replace("\u0000", "")

    fun truncateCodePoints(value: String, maxCodePoints: Int): String {
        if (maxCodePoints <= 0) return ""
        if (value.codePointCount(0, value.length) <= maxCodePoints) return value
        val end = value.offsetByCodePoints(0, maxCodePoints)
        return value.substring(0, end)
    }

    fun postedAt(postTimeMs: Long): String =
        DateTimeFormatter.ISO_INSTANT.format(Instant.ofEpochMilli(postTimeMs))

    fun externalId(
        packageName: String,
        key: String?,
        timestamp: Long,
        title: String,
        text: String,
    ): String {
        val joined = listOf(packageName, key.orEmpty(), timestamp.toString(), title, text)
            .joinToString("\n")
        return sha256Hex(joined.toByteArray(StandardCharsets.UTF_8))
    }

    fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { byte -> String.format(Locale.US, "%02x", byte) }
    }
}
