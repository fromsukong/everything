package com.fromsukong.everything.ui

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.DeviceCalendarInfo
import com.fromsukong.everything.calendar.DeviceCalendarReader
import com.fromsukong.everything.calendar.DeviceCalendarWriter
import com.fromsukong.everything.calendar.EventRemovalDetails
import com.fromsukong.everything.calendar.EventRemoveScope
import com.fromsukong.everything.calendar.buildEventRemovalDetails
import com.fromsukong.everything.calendar.planCalendarEventRemoval
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EventSheetState(
    val event: DeviceCalendarEvent,
    val calendar: DeviceCalendarInfo? = null,
    val removeScope: EventRemoveScope = EventRemoveScope.THIS_DAY,
    val removalDetails: EventRemovalDetails? = null,
    val isLoadingDetails: Boolean = false,
    val isRemoving: Boolean = false,
    val pendingWritePermissionForRemove: Boolean = false,
    val writePermissionDeniedMessage: String? = null,
)

internal class EventSheetController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val calendarReader: DeviceCalendarReader,
    private val calendarWriter: DeviceCalendarWriter,
    private val refreshCalendars: () -> Unit,
    private val onRemoved: (DeviceCalendarEvent) -> Unit = {},
) {
    fun open(event: DeviceCalendarEvent) {
        uiState.update { s ->
            val cal = s.deviceCalendars.firstOrNull { it.id == event.calendarId }
            s.copy(eventSheet = EventSheetState(event = event, calendar = cal))
        }
    }

    fun dismiss() {
        uiState.update { it.copy(eventSheet = null) }
    }

    fun setRemoveScope(removeScope: EventRemoveScope) {
        uiState.update { s -> s.copy(eventSheet = s.eventSheet?.copy(removeScope = removeScope)) }
    }

    fun cancelRemoval() {
        uiState.update { s ->
            s.copy(
                eventSheet = s.eventSheet?.copy(
                    removalDetails = null,
                    removeScope = EventRemoveScope.THIS_DAY,
                    isLoadingDetails = false,
                    pendingWritePermissionForRemove = false,
                ),
            )
        }
    }

    fun requestRemove(launchWritePermission: () -> Unit) {
        val current = uiState.value.eventSheet ?: return
        if (current.isLoadingDetails || current.isRemoving) return
        if (!calendarWriter.hasWritePermission()) {
            uiState.update { s ->
                s.copy(
                    eventSheet = s.eventSheet?.copy(
                        pendingWritePermissionForRemove = true,
                        writePermissionDeniedMessage = null,
                    ),
                )
            }
            launchWritePermission()
            return
        }
        loadRemovalDetails(current.event, current.calendar)
    }

    fun handleWritePermissionResult(granted: Boolean): Boolean {
        val current = uiState.value.eventSheet ?: return false
        if (!current.pendingWritePermissionForRemove) return false
        val hasWrite = granted && calendarWriter.hasWritePermission()
        if (hasWrite) {
            uiState.update { s ->
                s.copy(
                    writeCalendarPermissionGranted = true,
                    eventSheet = s.eventSheet?.copy(
                        pendingWritePermissionForRemove = false,
                        writePermissionDeniedMessage = null,
                    ),
                )
            }
            loadRemovalDetails(current.event, current.calendar)
        } else {
            uiState.update { s ->
                s.copy(
                    writeCalendarPermissionGranted = false,
                    eventSheet = s.eventSheet?.copy(
                        pendingWritePermissionForRemove = false,
                        writePermissionDeniedMessage = "Calendar write permission is needed to remove events.",
                    ),
                )
            }
        }
        return true
    }

    fun confirmRemove() {
        val current = uiState.value.eventSheet ?: return
        val details = current.removalDetails ?: return
        if (current.isRemoving) return
        uiState.update { s -> s.copy(eventSheet = s.eventSheet?.copy(isRemoving = true)) }
        val op = planCalendarEventRemoval(current.event, details, current.removeScope)
        scope.launch {
            val result = withContext(Dispatchers.IO) { calendarWriter.removeEvent(op) }
            if (result.isSuccess) onRemoved(current.event)
            val message = if (result.isSuccess) "Removed" else "Could not remove"
            uiState.update { it.copy(eventSheet = null, transientMessage = message) }
            refreshCalendars()
        }
    }

    private fun loadRemovalDetails(event: DeviceCalendarEvent, calendar: DeviceCalendarInfo?) {
        uiState.update { s ->
            s.copy(eventSheet = s.eventSheet?.copy(isLoadingDetails = true, writePermissionDeniedMessage = null))
        }
        scope.launch {
            val metadata = withContext(Dispatchers.IO) { calendarReader.readEventRemovalMetadata(event.id) }
            val current = uiState.value.eventSheet
            if (current == null || current.event.id != event.id || current.event.startEpochMs != event.startEpochMs) {
                return@launch
            }
            if (metadata == null) {
                uiState.update { it.copy(eventSheet = null, transientMessage = "Could not remove") }
                refreshCalendars()
                return@launch
            }
            val latestCal = uiState.value.deviceCalendars.firstOrNull { it.id == event.calendarId } ?: calendar
            val details = buildEventRemovalDetails(metadata, latestCal)
            uiState.update { s ->
                s.copy(
                    eventSheet = s.eventSheet?.copy(
                        calendar = latestCal,
                        removalDetails = details,
                        removeScope = EventRemoveScope.THIS_DAY,
                        isLoadingDetails = false,
                    ),
                )
            }
        }
    }
}
