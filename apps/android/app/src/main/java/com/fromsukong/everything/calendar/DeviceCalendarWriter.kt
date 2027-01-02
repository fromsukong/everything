package com.fromsukong.everything.calendar

import android.Manifest
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat

/**
 * Insert-only writer for device calendar events.
 * Never updates or deletes any calendar row, and never logs event titles.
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
}
