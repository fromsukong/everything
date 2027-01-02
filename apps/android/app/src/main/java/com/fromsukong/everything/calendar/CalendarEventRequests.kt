package com.fromsukong.everything.calendar

import android.content.Context
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.data.ServerConfig
import java.time.LocalDate
import java.time.LocalTime
import kotlinx.serialization.Serializable

@Serializable
data class PendingCalendarEventRequestDto(
    val id: String,
    val calendarKey: String,
    val title: String,
    val date: String,
    val startTime: String,
    val durationMinutes: Int,
    val repeat: String? = null,
    val contactIds: List<String> = emptyList(),
    val status: String = "pending",
    val eventId: Long? = null,
)

@Serializable
data class CalendarEventRequestsResponse(
    val requests: List<PendingCalendarEventRequestDto> = emptyList(),
)

@Serializable
data class CalendarEventRequestResultBody(
    val status: String,
    val eventId: Long? = null,
)

data class CalendarEventRequestOutcome(
    val insertedCount: Int = 0,
    val reportedCount: Int = 0,
    val failedReportCount: Int = 0,
)

/**
 * Persists requestId -> local device calendar eventId synchronously (using `commit()`)
 * BEFORE reporting results to the server, guaranteeing at-most-once event insertion.
 * Never stores or logs event titles.
 */
interface CalendarEventRequestStore {
    fun getInsertedEventId(requestId: String): Long?
    fun saveInsertedEventId(requestId: String, eventId: Long): Boolean
}

class PrefsCalendarEventRequestStore(context: Context) : CalendarEventRequestStore {
    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getInsertedEventId(requestId: String): Long? {
        val key = keyFor(requestId)
        return if (prefs.contains(key)) prefs.getLong(key, -1L).takeIf { it >= 0L } else null
    }

    override fun saveInsertedEventId(requestId: String, eventId: Long): Boolean =
        prefs.edit().putLong(keyFor(requestId), eventId).commit()

    private fun keyFor(requestId: String): String = "$KEY_PREFIX$requestId"

    companion object {
        private const val PREFS_NAME = "everything_calendar_event_requests"
        private const val KEY_PREFIX = "inserted_event_id_"
    }
}

/**
 * Parses a pending server request into a [NewCalendarEventDraft] for this [deviceId].
 * Returns null if the calendar key does not belong to this device or fields are invalid.
 */
fun toCalendarEventDraft(
    request: PendingCalendarEventRequestDto,
    deviceId: String,
): NewCalendarEventDraft? {
    val prefix = "$deviceId:"
    if (!request.calendarKey.startsWith(prefix)) return null
    val calendarId = request.calendarKey.removePrefix(prefix).toLongOrNull() ?: return null
    if (calendarId < 0L) return null
    val title = request.title.trim()
    if (title.isEmpty()) return null
    val date = runCatching { LocalDate.parse(request.date.trim()) }.getOrNull() ?: return null
    val time = runCatching { LocalTime.parse(request.startTime.trim()) }.getOrNull() ?: return null
    val duration = request.durationMinutes.coerceIn(15, 24 * 60)
    return NewCalendarEventDraft(
        title = title,
        date = date,
        startTime = time,
        durationMinutes = duration,
        repeat = EventRepeat.fromWireValue(request.repeat),
        calendarId = calendarId,
    )
}

object CalendarEventRequestRunner {
    /**
     * Fetches pending calendar event requests for this device, inserts each into the
     * device calendar at most once, persists requestId -> eventId locally BEFORE
     * reporting, and reports the result to the server. Never logs titles or errors
     * containing titles.
     */
    suspend fun processPending(
        config: ServerConfig,
        api: EverythingApi,
        hasWritePermission: Boolean,
        insertEvent: (NewCalendarEventDraft) -> Result<Long>,
        store: CalendarEventRequestStore,
    ): CalendarEventRequestOutcome {
        if (!config.isConfigured || !hasWritePermission) {
            return CalendarEventRequestOutcome()
        }
        val pending = api.fetchPendingCalendarEventRequests(config, config.deviceId)
            .getOrElse { return CalendarEventRequestOutcome() }
        if (pending.requests.isEmpty()) {
            return CalendarEventRequestOutcome()
        }
        var inserted = 0
        var reported = 0
        var failedReports = 0
        for (req in pending.requests) {
            val savedEventId = store.getInsertedEventId(req.id)
            if (savedEventId != null) {
                if (reportResult(api, config, req.id, "created", savedEventId)) {
                    reported += 1
                } else {
                    failedReports += 1
                }
                continue
            }
            val draft = toCalendarEventDraft(req, config.deviceId)
            if (draft == null) {
                if (reportResult(api, config, req.id, "failed", null)) {
                    reported += 1
                } else {
                    failedReports += 1
                }
                continue
            }
            val insertResult = insertEvent(draft)
            val err = insertResult.exceptionOrNull()
            if (err != null) {
                // Leave request pending if write permission was revoked between check and insert.
                if (err is SecurityException) {
                    return CalendarEventRequestOutcome(inserted, reported, failedReports)
                }
                if (reportResult(api, config, req.id, "failed", null)) {
                    reported += 1
                } else {
                    failedReports += 1
                }
                continue
            }
            val eventId = insertResult.getOrNull() ?: continue
            // Persist locally BEFORE posting result so a failed report never inserts twice.
            val persisted = store.saveInsertedEventId(req.id, eventId)
            inserted += 1
            if (!persisted) {
                failedReports += 1
                continue
            }
            if (reportResult(api, config, req.id, "created", eventId)) {
                reported += 1
            } else {
                failedReports += 1
            }
        }
        return CalendarEventRequestOutcome(
            insertedCount = inserted,
            reportedCount = reported,
            failedReportCount = failedReports,
        )
    }

    private suspend fun reportResult(
        api: EverythingApi,
        config: ServerConfig,
        requestId: String,
        status: String,
        eventId: Long?,
    ): Boolean {
        val res = api.postCalendarEventRequestResult(
            config = config,
            requestId = requestId,
            payload = CalendarEventRequestResultBody(status = status, eventId = eventId),
        )
        if (res.isSuccess) return true
        val httpCode = (res.exceptionOrNull() as? HttpStatusException)?.code
        // 404 (removed) or 409 (already cancelled/settled) are terminal; stop retrying.
        return httpCode == 404 || httpCode == 409
    }
}
