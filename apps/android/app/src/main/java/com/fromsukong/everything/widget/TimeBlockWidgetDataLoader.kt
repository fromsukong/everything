package com.fromsukong.everything.widget

import android.content.Context
import androidx.compose.ui.graphics.toArgb
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.calendar.hideRemovedCopies
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingDatabase
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.reminders.ReminderScheduler
import com.fromsukong.everything.ui.spaceColorFor
import java.time.Instant

/**
 * Loads the widget's state strictly from local sources: cached time blocks (plus pending local
 * outbox mutations) and the phone's switched-on calendars via [DeviceCalendarReader].
 * Makes no network calls and never logs event or block titles.
 */
internal object TimeBlockWidgetDataLoader {
    suspend fun load(
        context: Context,
        nowMs: Long = System.currentTimeMillis(),
    ): TimeBlockWidgetState {
        val appContext = context.applicationContext
        val today = Instant.ofEpochMilli(nowMs).atZone(BangkokZone).toLocalDate()
        val dao = EverythingDatabase.getInstance(appContext).outboxDao()
        val prefs = UiPreferencesStore(appContext).load()

        val blocks = runCatching {
            ReminderScheduler.loadCurrentBlocks(appContext, nowMs, dao)
        }.getOrDefault(emptyList())

        val reader = DeviceCalendarReader(appContext)
        val calendars = if (reader.hasPermission()) reader.listCalendars() else emptyList()
        val events = if (reader.hasPermission()) {
            val startMs = today.minusDays(1).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
            val endMs = today.plusDays(1).atStartOfDay(BangkokZone).toInstant().toEpochMilli()
            val rawEvents = reader.readEvents(startMs, endMs)
            hideRemovedCopies(
                events = rawEvents,
                calendars = calendars,
                removedKeys = UiPreferencesStore(appContext).removedEventCopies(nowMs),
            )
        } else {
            emptyList()
        }

        val items = buildWidgetItems(
            blocks = blocks,
            events = events,
            calendars = calendars,
            keyCalendarIds = prefs.keyCalendarIds,
            day = today,
            zone = BangkokZone,
            colorForParaId = { paraId -> spaceColorFor(paraId).toArgb() },
        )
        return computeTimeBlockWidgetState(
            items = items,
            nowMs = nowMs,
            zone = BangkokZone,
        )
    }
}
