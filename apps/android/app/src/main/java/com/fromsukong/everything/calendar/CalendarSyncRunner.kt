package com.fromsukong.everything.calendar

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import com.fromsukong.everything.data.BangkokZone
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import com.fromsukong.everything.data.UiPreferences
import com.fromsukong.everything.data.UiPreferencesStore
import com.fromsukong.everything.data.runCatchingNonCancellation
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed class CalendarSyncOutcome {
    data object Skipped : CalendarSyncOutcome()
    data class Uploaded(val sentAtMs: Long) : CalendarSyncOutcome()
    data object MissingWriteScope : CalendarSyncOutcome()
    data object MissingApi : CalendarSyncOutcome()
    /** [httpCode] is null when no answer came back from the server. */
    data class Failed(val httpCode: Int? = null) : CalendarSyncOutcome()
}

object CalendarSyncRunner {
    private val mutex = Mutex()

    suspend fun syncIfNeeded(
        config: ServerConfig,
        hasPermission: Boolean,
        readCalendars: () -> List<DeviceCalendarInfo>,
        readEvents: (startMs: Long, endMs: Long) -> List<DeviceCalendarEvent>,
        prefs: UiPreferences,
        store: CalendarSyncStore,
        api: EverythingApi,
        nowMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        hasWritePermission: Boolean = false,
        insertEvent: ((NewCalendarEventDraft) -> Result<Long>)? = null,
        requestStore: CalendarEventRequestStore? = null,
    ): CalendarSyncOutcome = mutex.withLock {
        if (!config.isConfigured || !hasPermission) {
            return CalendarSyncOutcome.Skipped
        }
        if (hasWritePermission && insertEvent != null && requestStore != null) {
            runCatchingNonCancellation {
                CalendarEventRequestRunner.processPending(
                    config = config,
                    api = api,
                    hasWritePermission = true,
                    insertEvent = insertEvent,
                    store = requestStore,
                )
            }
        }
        val today = Instant.ofEpochMilli(nowMs).atZone(BangkokZone).toLocalDate()
        val (from, to) = calendarSyncWindow(today)
        val (queryStartMs, queryEndMs) = calendarQueryBoundsMs(from, to, BangkokZone)
        val calendars = readCalendars()
        val events = readEvents(queryStartMs, queryEndMs)
        val request = buildDeviceCalendarSyncRequest(
            deviceId = config.deviceId,
            today = today,
            calendars = calendars,
            events = events,
            keyCalendarIds = prefs.keyCalendarIds,
            calendarSpaceIds = prefs.calendarSpaceIds,
            zone = BangkokZone,
        )
        val hash = computeCalendarSyncHash(request)
        val currentState = store.load()
        if (!shouldUploadCalendarSync(currentState, hash, nowMs, force = force)) {
            return CalendarSyncOutcome.Skipped
        }
        val result = api.postDeviceCalendarSync(config, request)
        result.fold(
            onSuccess = {
                store.recordSuccess(hash, nowMs)
                CalendarSyncOutcome.Uploaded(nowMs)
            },
            onFailure = { err ->
                when ((err as? HttpStatusException)?.code) {
                    403 -> {
                        store.recordMissingWriteScope(nowMs)
                        CalendarSyncOutcome.MissingWriteScope
                    }
                    404 -> {
                        store.recordMissingApi(nowMs)
                        CalendarSyncOutcome.MissingApi
                    }
                    else -> CalendarSyncOutcome.Failed((err as? HttpStatusException)?.code)
                }
            },
        )
    }

    suspend fun syncFromContext(
        context: Context,
        config: ServerConfig,
        api: EverythingApi,
        reader: DeviceCalendarReader = DeviceCalendarReader(context.applicationContext),
        uiPrefs: UiPreferencesStore = UiPreferencesStore(context.applicationContext),
        store: CalendarSyncStore = CalendarSyncStore(context.applicationContext),
        nowMs: Long = System.currentTimeMillis(),
        force: Boolean = false,
        writer: DeviceCalendarWriter = DeviceCalendarWriter(context.applicationContext),
        requestStore: CalendarEventRequestStore = PrefsCalendarEventRequestStore(context.applicationContext),
    ): CalendarSyncOutcome = syncIfNeeded(
        config = config,
        hasPermission = reader.hasPermission(),
        readCalendars = reader::listCalendars,
        readEvents = reader::readEvents,
        prefs = uiPrefs.load(),
        store = store,
        api = api,
        nowMs = nowMs,
        force = force,
        hasWritePermission = writer.hasWritePermission(),
        insertEvent = writer::insertEvent,
        requestStore = requestStore,
    )
}

/**
 * Watches the Android calendar provider while the app is running and debounces
 * upload triggers so batched provider updates result in a single sync request.
 */
class CalendarSyncObserver(
    context: Context,
    private val scope: CoroutineScope,
    private val debounceMs: Long = 2_000L,
    private val onSyncRequested: suspend () -> Unit,
) {
    private val resolver = context.applicationContext.contentResolver
    private var registered = false
    private var debounceJob: Job? = null

    private val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            scheduleDebounced()
        }
    }

    fun register() {
        if (registered) return
        val ok = runCatching {
            resolver.registerContentObserver(CalendarContract.Events.CONTENT_URI, true, observer)
            resolver.registerContentObserver(CalendarContract.Calendars.CONTENT_URI, true, observer)
        }.isSuccess
        if (ok) registered = true
    }

    fun scheduleDebounced() {
        debounceJob?.cancel()
        debounceJob = scope.launch(Dispatchers.IO) {
            delay(debounceMs)
            onSyncRequested()
        }
    }

    fun unregister() {
        debounceJob?.cancel()
        debounceJob = null
        if (!registered) return
        runCatching { resolver.unregisterContentObserver(observer) }
        registered = false
    }
}
