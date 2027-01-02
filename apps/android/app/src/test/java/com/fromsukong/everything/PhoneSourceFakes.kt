package com.fromsukong.everything

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.ParcelFileDescriptor
import com.fromsukong.everything.health.HealthAvailability
import com.fromsukong.everything.tracking.ExerciseItem
import com.fromsukong.everything.tracking.ExerciseTotals
import com.fromsukong.everything.tracking.HealthActivityGateway
import com.fromsukong.everything.tracking.HeartRateBucket
import com.fromsukong.everything.tracking.StepsBucket
import java.io.File
import java.io.FileNotFoundException
import org.robolectric.Robolectric

data class ProviderQuery(val uri: Uri, val selectionArgs: List<String>)

/** A provider backed by real SQLite, so the app's selection and ordering are actually applied. */
class FakeTableProvider : ContentProvider() {
    private lateinit var db: SQLiteDatabase
    val queries = mutableListOf<ProviderQuery>()
    val files = HashMap<String, File>()

    override fun onCreate(): Boolean {
        db = SQLiteDatabase.create(null)
        db.execSQL(
            "CREATE TABLE calls (_id INTEGER PRIMARY KEY AUTOINCREMENT, date INTEGER, type INTEGER, " +
                "number TEXT, name TEXT, duration INTEGER)",
        )
        db.execSQL(
            "CREATE TABLE sms (_id INTEGER PRIMARY KEY AUTOINCREMENT, date INTEGER, type INTEGER, " +
                "address TEXT, body TEXT)",
        )
        for (table in listOf("images", "video")) {
            db.execSQL(
                "CREATE TABLE $table (_id INTEGER PRIMARY KEY AUTOINCREMENT, mime_type TEXT, width INTEGER, " +
                    "height INTEGER, _size INTEGER, datetaken INTEGER, date_added INTEGER, " +
                    "bucket_display_name TEXT, duration INTEGER, _display_name TEXT)",
            )
        }
        return true
    }

    fun add(table: String, vararg values: Pair<String, Any?>): Long {
        val content = ContentValues()
        for ((column, value) in values) {
            when (value) {
                null -> content.putNull(column)
                is Int -> content.put(column, value)
                is Long -> content.put(column, value)
                else -> content.put(column, value.toString())
            }
        }
        return db.insertOrThrow(table, null, content)
    }

    private fun tableFor(uri: Uri): String = when (uri.authority) {
        "call_log" -> "calls"
        "sms" -> "sms"
        else -> if (uri.pathSegments.contains("video")) "video" else "images"
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        queries.add(ProviderQuery(uri, selectionArgs?.toList().orEmpty()))
        return db.query(tableFor(uri), projection, selection, selectionArgs, null, null, sortOrder)
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        val file = files[uri.lastPathSegment] ?: throw FileNotFoundException()
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
}

/** The call log, message and media providers a test fills with invented rows. */
class FakePhone {
    val callLog: FakeTableProvider = register("call_log")
    val messages: FakeTableProvider = register("sms")
    val media: FakeTableProvider = register("media")

    val queryCount: Int get() = callLog.queries.size + messages.queries.size + media.queries.size

    fun call(
        dateMs: Long,
        type: Int = 1,
        number: String = "000-000-0000",
        name: String? = null,
        durationSec: Long = 30L,
    ) {
        callLog.add("calls", "date" to dateMs, "type" to type, "number" to number, "name" to name, "duration" to durationSec)
    }

    fun sms(dateMs: Long, body: String, type: Int = 1, address: String = "000-000-0000") {
        messages.add("sms", "date" to dateMs, "type" to type, "address" to address, "body" to body)
    }

    fun photo(
        addedMs: Long,
        takenMs: Long? = addedMs,
        folder: String = "Camera",
        displayName: String = "invented-name.jpg",
    ): Long = media.add(
        "images",
        "mime_type" to "image/jpeg",
        "width" to 4000,
        "height" to 3000,
        "_size" to 2_000_000L,
        "datetaken" to takenMs,
        "date_added" to addedMs / 1_000L,
        "bucket_display_name" to folder,
        "_display_name" to displayName,
    )

    fun video(addedMs: Long, durationMs: Long = 12_500L): Long = media.add(
        "video",
        "mime_type" to "video/mp4",
        "width" to 1920,
        "height" to 1080,
        "_size" to 9_000_000L,
        "datetaken" to addedMs,
        "date_added" to addedMs / 1_000L,
        "bucket_display_name" to "Camera",
        "duration" to durationMs,
    )

    private fun register(authority: String): FakeTableProvider =
        Robolectric.buildContentProvider(FakeTableProvider::class.java).create(authority).get()
}

class FakeHealthActivity(
    var status: HealthAvailability = HealthAvailability.AVAILABLE,
    var granted: Set<String> = emptySet(),
) : HealthActivityGateway {
    var stepBuckets: List<StepsBucket> = emptyList()
    var heartBuckets: List<HeartRateBucket> = emptyList()
    var sessions: List<ExerciseItem> = emptyList()
    var totals = ExerciseTotals()
    var failure: Exception? = null
    var onRead: () -> Unit = {}

    /** The windows asked for, as (kind, from, to). */
    val reads = mutableListOf<Triple<String, Long, Long>>()
    val totalsAsked = mutableListOf<Pair<Boolean, Boolean>>()

    override fun availability() = status
    override fun isBackgroundReadSupported() = true
    override suspend fun grantedPermissions() = granted

    private fun read(kind: String, fromMs: Long, toMs: Long) {
        reads.add(Triple(kind, fromMs, toMs))
        onRead()
        failure?.let { throw it }
    }

    override suspend fun steps(fromMs: Long, toMs: Long): List<StepsBucket> {
        read("steps", fromMs, toMs)
        return stepBuckets.filter { it.startMs >= fromMs && it.startMs < toMs }
    }

    override suspend fun heartRate(fromMs: Long, toMs: Long): List<HeartRateBucket> {
        read("heart_rate", fromMs, toMs)
        return heartBuckets.filter { it.startMs >= fromMs && it.startMs < toMs }
    }

    override suspend fun exercise(fromMs: Long, toMs: Long): List<ExerciseItem> {
        read("exercise", fromMs, toMs)
        return sessions.filter { it.endMs > fromMs && it.startMs < toMs }
    }

    override suspend fun exerciseTotals(
        startMs: Long,
        endMs: Long,
        distance: Boolean,
        energy: Boolean,
    ): ExerciseTotals {
        totalsAsked.add(distance to energy)
        return ExerciseTotals(
            distanceM = if (distance) totals.distanceM else null,
            energyKcal = if (energy) totals.energyKcal else null,
        )
    }
}
