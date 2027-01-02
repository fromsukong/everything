package com.fromsukong.everything.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat

/**
 * Writer for device calendar events: supports creating events and the explicit, confirmed
 * Remove action only. Performs no other updates or deletes, and never logs event titles.
 */
class DeviceCalendarWriter(private val context: Context) {
    private val appContext: Context = context.applicationContext

    fun hasWritePermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.WRITE_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

    fun insertEvent(draft: NewCalendarEventDraft): Result<Long> {
        if (!hasWritePermission()) {
            return Result.failure(SecurityException("Calendar write permission is required."))
        }
        val values = buildCalendarEventValues(draft)
            ?: return Result.failure(IllegalArgumentException("Event title is required."))
        val contentValues = ContentValues().apply {
            put(CalendarContract.Events.CALENDAR_ID, values.calendarId)
            put(CalendarContract.Events.TITLE, values.title)
            put(CalendarContract.Events.DTSTART, values.dtStartMs)
            put(CalendarContract.Events.EVENT_TIMEZONE, values.eventTimezone)
            if (values.dtEndMs != null) {
                put(CalendarContract.Events.DTEND, values.dtEndMs)
            }
            if (values.duration != null) {
                put(CalendarContract.Events.DURATION, values.duration)
            }
            if (values.rrule != null) {
                put(CalendarContract.Events.RRULE, values.rrule)
            }
        }
        return runCatching {
            val insertedUri = appContext.contentResolver.insert(
                CalendarContract.Events.CONTENT_URI,
                contentValues,
            ) ?: error("Calendar insert returned no URI")
            ContentUris.parseId(insertedUri)
        }
    }

    /**
     * Executes the explicit, confirmed event removal operation produced by
     * [planCalendarEventRemoval]. Never logs event titles.
     */
    fun removeEvent(op: CalendarRemoveOp): Result<Unit> {
        if (!hasWritePermission()) {
            return Result.failure(SecurityException("Calendar write permission is required."))
        }
        return runCatching {
            when (op) {
                is CalendarRemoveOp.DeleteEvent -> {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, op.eventId)
                    val deleted = appContext.contentResolver.delete(uri, null, null)
                    check(deleted > 0) { "Calendar delete affected 0 rows" }
                }
                is CalendarRemoveOp.InsertCanceledException -> {
                    val uri = ContentUris.withAppendedId(
                        CalendarContract.Events.CONTENT_EXCEPTION_URI,
                        op.seriesEventId,
                    )
                    val values = ContentValues().apply {
                        put(CalendarContract.Events.ORIGINAL_INSTANCE_TIME, op.originalInstanceTimeMs)
                        put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CANCELED)
                    }
                    val inserted = appContext.contentResolver.insert(uri, values)
                        ?: error("Calendar exception insert returned no URI")
                    check(inserted.toString().isNotEmpty())
                }
                is CalendarRemoveOp.CancelModifiedOccurrence -> {
                    val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, op.eventId)
                    val values = ContentValues().apply {
                        put(CalendarContract.Events.STATUS, CalendarContract.Events.STATUS_CANCELED)
                    }
                    val updated = appContext.contentResolver.update(uri, values, null, null)
                    check(updated > 0) { "Calendar update affected 0 rows" }
                }
            }
        }
    }
}
