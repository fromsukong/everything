package com.fromsukong.everything.ui

import com.fromsukong.everything.calendar.DeviceCalendarEvent
import com.fromsukong.everything.calendar.EventPeopleKey
import com.fromsukong.everything.calendar.EventPersonDto
import com.fromsukong.everything.calendar.PutEventPeopleRequest
import com.fromsukong.everything.calendar.buildEventPeopleMap
import com.fromsukong.everything.calendar.eventPeopleKeyFor
import com.fromsukong.everything.calendar.eventPeopleWindow
import com.fromsukong.everything.data.EverythingApi
import com.fromsukong.everything.data.HttpStatusException
import com.fromsukong.everything.money.ContactDto
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Event-people state bundled cleanly so MainUiState stays compact. */
data class EventPeopleUiState(
    val supported: Boolean = true,
    val byEvent: Map<EventPeopleKey, List<EventPersonDto>> = emptyMap(),
    val saving: Boolean = false,
)

/**
 * Fetches and updates people attached to device calendar events on the server.
 * Silently hides the People row when the server returns 404 (not deployed yet).
 */
internal class EventPeopleController(
    private val uiState: MutableStateFlow<MainUiState>,
    private val scope: CoroutineScope,
    private val api: EverythingApi,
) {
    private val fetchSeq = AtomicLong(0L)

    fun refresh() {
        val state = uiState.value
        if (!state.config.isConfigured) return
        val (from, to) = eventPeopleWindow(state.todayBkk)
        val seq = fetchSeq.incrementAndGet()
        scope.launch {
            api.fetchDeviceCalendarEvents(state.config, from, to)
                .onSuccess { res ->
                    if (fetchSeq.get() != seq) return@onSuccess
                    val map = buildEventPeopleMap(res.events)
                    uiState.update { s ->
                        s.copy(eventPeople = s.eventPeople.copy(supported = true, byEvent = map))
                    }
                }
                .onFailure { err ->
                    if (fetchSeq.get() != seq) return@onFailure
                    if ((err as? HttpStatusException)?.isNotFound == true) {
                        uiState.update { s ->
                            s.copy(eventPeople = s.eventPeople.copy(supported = false))
                        }
                    }
                }
        }
    }

    fun setPeople(event: DeviceCalendarEvent, people: List<ContactDto>) {
        val state = uiState.value
        if (!state.config.isConfigured || !state.eventPeople.supported) return
        val key = eventPeopleKeyFor(state.config.deviceId, event)
        val uniqueIds = people.map { it.id }.distinct()
        val request = PutEventPeopleRequest(
            calendarKey = key.calendarKey,
            eventId = key.eventId,
            startIso = key.startIso,
            contactIds = uniqueIds,
        )
        val optimistic = people.distinctBy { it.id }.map { EventPersonDto(it.id, it.name) }
        val previous = state.eventPeople.byEvent[key]
        uiState.update { s ->
            s.copy(
                eventPeople = s.eventPeople.copy(
                    saving = true,
                    byEvent = s.eventPeople.byEvent + (key to optimistic),
                ),
            )
        }
        scope.launch {
            api.putCalendarEventPeople(state.config, request)
                .onSuccess {
                    uiState.update { s -> s.copy(eventPeople = s.eventPeople.copy(saving = false)) }
                }
                .onFailure { err ->
                    val is404 = (err as? HttpStatusException)?.isNotFound == true
                    uiState.update { s ->
                        val restored = if (previous == null) {
                            s.eventPeople.byEvent - key
                        } else {
                            s.eventPeople.byEvent + (key to previous)
                        }
                        s.copy(
                            eventPeople = s.eventPeople.copy(
                                supported = if (is404) false else s.eventPeople.supported,
                                saving = false,
                                byEvent = restored,
                            ),
                            transientMessage = if (is404) null else "Could not update people on event.",
                        )
                    }
                }
        }
    }

    fun addPerson(event: DeviceCalendarEvent, contact: ContactDto) {
        val state = uiState.value
        val key = eventPeopleKeyFor(state.config.deviceId, event)
        val existing = state.eventPeople.byEvent[key].orEmpty()
        if (existing.any { it.contactId == contact.id }) return
        val merged = existing.map { ContactDto(it.contactId, it.name) } + contact
        setPeople(event, merged)
    }

    fun removePerson(event: DeviceCalendarEvent, contactId: String) {
        val state = uiState.value
        val key = eventPeopleKeyFor(state.config.deviceId, event)
        val remaining = state.eventPeople.byEvent[key]
            .orEmpty()
            .filterNot { it.contactId == contactId }
            .map { ContactDto(it.contactId, it.name) }
        setPeople(event, remaining)
    }
}
