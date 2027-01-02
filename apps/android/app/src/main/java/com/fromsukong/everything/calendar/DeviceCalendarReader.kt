package com.fromsukong.everything.calendar

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.content.ContextCompat

class DeviceCalendarReader(private val context: Context) {
    private val appContext: Context = context.applicationContext

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.READ_CALENDAR,
        ) == PackageManager.PERMISSION_GRANTED

    fun listCalendars(): List<DeviceCalendarInfo> {
        if (!hasPermission()) return emptyList()
        return runCatching {
            val projection = arrayOf(
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.CALENDAR_COLOR,
                CalendarContract.Calendars.VISIBLE,
                CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
            )
            val results = mutableListOf<DeviceCalendarInfo>()
            appContext.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                projection,
                null,
                null,
                "${CalendarContract.Calendars.ACCOUNT_NAME} ASC, ${CalendarContract.Calendars.CALENDAR_DISPLAY_NAME} ASC",
            )?.use { cursor ->
                val idIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID)
                val nameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME)
                val accountIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR)
                val visibleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.VISIBLE)
                val accessIdx = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL)
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameIdx)?.trim().orEmpty().ifEmpty { "Calendar" }
                    results.add(
                        DeviceCalendarInfo(
                            id = cursor.getLong(idIdx),
                            displayName = name,
                            accountName = cursor.getString(accountIdx)?.trim().orEmpty(),
                            color = cursor.getInt(colorIdx),
                            visible = cursor.getInt(visibleIdx) == 1,
                            accessLevel = cursor.getInt(accessIdx),
                        ),
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }

    fun readEvents(startEpochMs: Long, endEpochMs: Long): List<DeviceCalendarEvent> {
        if (!hasPermission()) return emptyList()
        return runCatching {
            val uriBuilder = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(uriBuilder, startEpochMs)
            ContentUris.appendId(uriBuilder, endEpochMs)
            val projection = arrayOf(
                CalendarContract.Instances.EVENT_ID,
                CalendarContract.Instances.CALENDAR_ID,
                CalendarContract.Instances.CALENDAR_DISPLAY_NAME,
                CalendarContract.Instances.DISPLAY_COLOR,
                CalendarContract.Instances.TITLE,
                CalendarContract.Instances.BEGIN,
                CalendarContract.Instances.END,
                CalendarContract.Instances.ALL_DAY,
                CalendarContract.Instances.SELF_ATTENDEE_STATUS,
            )
            val results = mutableListOf<DeviceCalendarEvent>()
            appContext.contentResolver.query(
                uriBuilder.build(),
                projection,
                null,
                null,
                "${CalendarContract.Instances.BEGIN} ASC",
            )?.use { cursor ->
                val eventIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_ID)
                val calIdIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID)
                val calNameIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_DISPLAY_NAME)
                val colorIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.DISPLAY_COLOR)
                val titleIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE)
                val beginIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN)
                val endIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END)
                val allDayIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY)
                val statusIdx = cursor.getColumnIndexOrThrow(CalendarContract.Instances.SELF_ATTENDEE_STATUS)

                while (cursor.moveToNext()) {
                    val title = cursor.getString(titleIdx)?.trim().orEmpty().ifEmpty { "Untitled" }
                    val begin = cursor.getLong(beginIdx)
                    val end = cursor.getLong(endIdx)
                    if (end <= begin) continue
                    val attendeeStatus = cursor.getInt(statusIdx)
                    results.add(
                        DeviceCalendarEvent(
                            id = cursor.getLong(eventIdIdx),
                            calendarId = cursor.getLong(calIdIdx),
                            calendarName = cursor.getString(calNameIdx)?.trim().orEmpty(),
                            color = cursor.getInt(colorIdx),
                            title = title,
                            startEpochMs = begin,
                            endEpochMs = end,
                            allDay = cursor.getInt(allDayIdx) == 1,
                            isDeclined = attendeeStatus == CalendarContract.Attendees.ATTENDEE_STATUS_DECLINED,
                        ),
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }
}
