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

    /**
     * The calendars switched on on this phone. One switched off does not exist for the app:
     * everything that shows or uploads calendars and events reads them through this class.
     */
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
                CalendarContract.Calendars.OWNER_ACCOUNT,
                CalendarContract.Calendars.ACCOUNT_TYPE,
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
                val ownerIdx = cursor.getColumnIndex(CalendarContract.Calendars.OWNER_ACCOUNT)
                val accountTypeIdx = cursor.getColumnIndex(CalendarContract.Calendars.ACCOUNT_TYPE)
                while (cursor.moveToNext()) {
                    if (cursor.getInt(visibleIdx) != 1) continue
                    val name = cursor.getString(nameIdx)?.trim().orEmpty().ifEmpty { "Calendar" }
                    results.add(
                        DeviceCalendarInfo(
                            id = cursor.getLong(idIdx),
                            displayName = name,
                            accountName = cursor.getString(accountIdx)?.trim().orEmpty(),
                            color = cursor.getInt(colorIdx),
                            visible = true,
                            accessLevel = cursor.getInt(accessIdx),
                            ownerAccount = if (ownerIdx >= 0) cursor.getString(ownerIdx)?.trim().orEmpty() else "",
                            accountType = if (accountTypeIdx >= 0) cursor.getString(accountTypeIdx)?.trim().orEmpty() else "",
                        ),
                    )
                }
            }
            results
        }.getOrDefault(emptyList())
    }

    fun readEvents(startEpochMs: Long, endEpochMs: Long): List<DeviceCalendarEvent> {
        if (!hasPermission()) return emptyList()
        val shownIds = listCalendars().mapTo(HashSet()) { it.id }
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
                    if (end <= begin || cursor.getLong(calIdIdx) !in shownIds) continue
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

    /**
     * Reads RRULE, ORIGINAL_ID, IS_ORGANIZER, and attendees for a single event row.
     * Returns null if permission is missing or the event row does not exist.
     * Never logs event titles or attendee details.
     */
    fun readEventRemovalMetadata(eventId: Long): CalendarEventMetadata? {
        if (!hasPermission()) return null
        return runCatching {
            val eventUri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, eventId)
            val projection = arrayOf(
                CalendarContract.Events.RRULE,
                CalendarContract.Events.ORIGINAL_ID,
                CalendarContract.Events.IS_ORGANIZER,
            )
            var found = false
            var rrule: String? = null
            var originalId: Long? = null
            var isOrganizer = false
            appContext.contentResolver.query(eventUri, projection, null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    found = true
                    val rruleIdx = cursor.getColumnIndex(CalendarContract.Events.RRULE)
                    val origIdIdx = cursor.getColumnIndex(CalendarContract.Events.ORIGINAL_ID)
                    val isOrgIdx = cursor.getColumnIndex(CalendarContract.Events.IS_ORGANIZER)
                    if (rruleIdx >= 0 && !cursor.isNull(rruleIdx)) {
                        rrule = cursor.getString(rruleIdx)?.trim()?.takeIf { it.isNotEmpty() }
                    }
                    if (origIdIdx >= 0 && !cursor.isNull(origIdIdx)) {
                        val rawOrig = cursor.getLong(origIdIdx)
                        if (rawOrig > 0L) originalId = rawOrig
                    }
                    if (isOrgIdx >= 0 && !cursor.isNull(isOrgIdx)) {
                        isOrganizer = cursor.getInt(isOrgIdx) == 1
                    }
                }
            }
            if (!found) return@runCatching null

            val attendees = mutableListOf<CalendarAttendeeInfo>()
            val attendeeProjection = arrayOf(
                CalendarContract.Attendees.ATTENDEE_EMAIL,
                CalendarContract.Attendees.ATTENDEE_RELATIONSHIP,
            )
            appContext.contentResolver.query(
                CalendarContract.Attendees.CONTENT_URI,
                attendeeProjection,
                "${CalendarContract.Attendees.EVENT_ID} = ?",
                arrayOf(eventId.toString()),
                null,
            )?.use { cursor ->
                val emailIdx = cursor.getColumnIndex(CalendarContract.Attendees.ATTENDEE_EMAIL)
                val relIdx = cursor.getColumnIndex(CalendarContract.Attendees.ATTENDEE_RELATIONSHIP)
                while (cursor.moveToNext()) {
                    val email = if (emailIdx >= 0 && !cursor.isNull(emailIdx)) {
                        cursor.getString(emailIdx)
                    } else {
                        null
                    }
                    val relationship = if (relIdx >= 0 && !cursor.isNull(relIdx)) {
                        cursor.getInt(relIdx)
                    } else {
                        CalendarContract.Attendees.RELATIONSHIP_ATTENDEE
                    }
                    attendees.add(CalendarAttendeeInfo(email = email, relationship = relationship))
                }
            }

            CalendarEventMetadata(
                eventId = eventId,
                rrule = rrule,
                originalId = originalId,
                isOrganizer = isOrganizer,
                attendees = attendees,
            )
        }.getOrNull()
    }
}
