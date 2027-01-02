package com.fromsukong.everything.tracking

import android.content.ContentUris
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.provider.CallLog
import android.provider.MediaStore
import android.provider.Telephony
import androidx.exifinterface.media.ExifInterface
import com.fromsukong.everything.data.TrackedEventEntity

/** One row of a phone provider. [build] does the rest of the work, only for rows that are taken. */
class SourceRow(
    val id: String,
    /** The time the provider is queried and ordered by. */
    val timeMs: Long,
    val occurredAtMs: Long,
    val build: () -> TrackedEventEntity,
)

fun interface RowReader {
    /** Visits rows timed within [fromMs, toMs], oldest first, until [visit] returns false. */
    fun read(fromMs: Long, toMs: Long, visit: (SourceRow) -> Boolean)
}

/** Call log, text message and media rows. Never logs anything it reads. */
class PhoneProviderSources(context: Context) {
    private val appContext = context.applicationContext
    private val resolver = appContext.contentResolver

    val calls = RowReader { fromMs, toMs, visit ->
        resolver.query(
            CallLog.Calls.CONTENT_URI,
            arrayOf(
                CallLog.Calls.DATE,
                CallLog.Calls.TYPE,
                CallLog.Calls.NUMBER,
                CallLog.Calls.CACHED_NAME,
                CallLog.Calls.DURATION,
            ),
            "${CallLog.Calls.DATE} >= ? AND ${CallLog.Calls.DATE} <= ?",
            arrayOf(fromMs.toString(), toMs.toString()),
            "${CallLog.Calls.DATE} ASC, ${CallLog.Calls._ID} ASC",
        )?.use { cursor ->
            cursor.visitEach(visit) {
                val row = CallRow(
                    dateMs = getLong(0),
                    type = getInt(1),
                    number = getString(2).orEmpty(),
                    cachedName = getString(3),
                    durationSec = getLong(4),
                )
                SourceRow(PhoneEventRules.callId(row), row.dateMs, row.dateMs) { PhoneEventRules.callEvent(row) }
            }
        }
    }

    val sms = RowReader { fromMs, toMs, visit ->
        resolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms.DATE, Telephony.Sms.TYPE, Telephony.Sms.ADDRESS, Telephony.Sms.BODY),
            // Drafts and messages still waiting to go are read once they have been sent.
            "${Telephony.Sms.DATE} >= ? AND ${Telephony.Sms.DATE} <= ? AND ${Telephony.Sms.TYPE} IN " +
                "(${PhoneEventRules.SMS_TYPE_INBOX}, ${PhoneEventRules.SMS_TYPE_SENT})",
            arrayOf(fromMs.toString(), toMs.toString()),
            "${Telephony.Sms.DATE} ASC, ${Telephony.Sms._ID} ASC",
        )?.use { cursor ->
            cursor.visitEach(visit) {
                val event = PhoneEventRules.smsEvent(
                    SmsRow(
                        dateMs = getLong(0),
                        type = getInt(1),
                        address = getString(2).orEmpty(),
                        body = getString(3).orEmpty(),
                    ),
                )
                SourceRow(event.id, event.occurredAtMs, event.occurredAtMs) { event }
            }
        }
    }

    val images = media(isVideo = false)

    val videos = media(isVideo = true)

    /** Queried by date added, so a file that arrives late is still seen. */
    private fun media(isVideo: Boolean) = RowReader { fromMs, toMs, visit ->
        val collection = if (isVideo) {
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI
        } else {
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        }
        val columns = arrayListOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.MIME_TYPE,
            MediaStore.MediaColumns.WIDTH,
            MediaStore.MediaColumns.HEIGHT,
            MediaStore.MediaColumns.SIZE,
            MediaStore.Images.ImageColumns.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_ADDED,
            MediaStore.Images.ImageColumns.BUCKET_DISPLAY_NAME,
        )
        if (isVideo) columns.add(MediaStore.Video.VideoColumns.DURATION)
        val readLocation = !isVideo && PhoneSourceAccess.hasMediaLocation(appContext)
        resolver.query(
            collection,
            columns.toTypedArray(),
            "${MediaStore.MediaColumns.DATE_ADDED} >= ? AND ${MediaStore.MediaColumns.DATE_ADDED} <= ?",
            // Whole seconds, rounded so that nothing added before fromMs can match.
            arrayOf(Math.floorDiv(fromMs + 999L, 1_000L).toString(), Math.floorDiv(toMs, 1_000L).toString()),
            "${MediaStore.MediaColumns.DATE_ADDED} ASC, ${MediaStore.MediaColumns._ID} ASC",
        )?.use { cursor ->
            cursor.visitEach(visit) {
                val row = MediaRow(
                    mediaId = getLong(0),
                    isVideo = isVideo,
                    mimeType = getString(1).orEmpty(),
                    width = getInt(2),
                    height = getInt(3),
                    sizeBytes = getLong(4),
                    dateTakenMs = if (isNull(5)) null else getLong(5),
                    dateAddedSec = getLong(6),
                    durationMs = if (isVideo && !isNull(8)) getLong(8) else null,
                    folder = getString(7).orEmpty(),
                )
                SourceRow(PhoneEventRules.mediaId(row), row.addedMs, row.occurredAtMs) {
                    val location = if (readLocation) {
                        exifLocation(ContentUris.withAppendedId(collection, row.mediaId))
                    } else {
                        null
                    }
                    PhoneEventRules.mediaEvent(row, location)
                }
            }
        }
    }

    /** Where a photo says it was taken, or null. Any failure just leaves the location out. */
    private fun exifLocation(uri: Uri): Pair<Double, Double>? {
        // Older Android has no separate media location permission, so nothing is read there.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return runCatching {
            resolver.openInputStream(MediaStore.setRequireOriginal(uri))
                ?.use { stream -> ExifInterface(stream).latLong }
                ?.let { (lat, lon) -> (lat to lon).takeIf { lat in -90.0..90.0 && lon in -180.0..180.0 } }
                ?.takeIf { (lat, lon) -> lat != 0.0 || lon != 0.0 }
        }.getOrNull()
    }

    private inline fun Cursor.visitEach(visit: (SourceRow) -> Boolean, row: Cursor.() -> SourceRow) {
        while (moveToNext()) {
            if (!visit(row())) return
        }
    }
}
