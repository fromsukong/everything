package com.fromsukong.everything.calendar

import android.content.Context
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.ServerConfig
import kotlin.coroutines.cancellation.CancellationException

/** What the "Sync calendars now" button shows. */
sealed interface CalendarSendState {
    data object Sending : CalendarSendState
    data class Sent(val atMs: Long) : CalendarSendState
    data class Failed(val message: String) : CalendarSendState
}

/** Uploads the calendars now, even when unchanged or backing off after a refusal. */
suspend fun sendCalendarsNow(
    context: Context,
    config: ServerConfig,
    api: EverythingApi,
    nowMs: Long = System.currentTimeMillis(),
): CalendarSendState = try {
    calendarSendStateOf(
        CalendarSyncRunner.syncFromContext(context, config, api, nowMs = nowMs, force = true),
    )
} catch (e: CancellationException) {
    throw e
} catch (e: Exception) {
    CalendarSendState.Failed("Could not send calendars")
}

fun calendarSendStateOf(outcome: CalendarSyncOutcome): CalendarSendState = when (outcome) {
    is CalendarSyncOutcome.Uploaded -> CalendarSendState.Sent(outcome.sentAtMs)
    CalendarSyncOutcome.MissingWriteScope ->
        CalendarSendState.Failed(CalendarSyncStore.MISSING_WRITE_CALENDAR_MESSAGE)
    CalendarSyncOutcome.MissingApi -> CalendarSendState.Failed("Server is not ready for calendars")
    is CalendarSyncOutcome.Failed -> CalendarSendState.Failed(
        when (val code = outcome.httpCode) {
            null -> "Offline: can't reach the server"
            401 -> "Server rejected the token"
            else -> "Server is not ready (HTTP $code)"
        },
    )
    // A forced run is only skipped without a server or calendar access.
    CalendarSyncOutcome.Skipped -> CalendarSendState.Failed("Set up the server and calendar access first")
}
