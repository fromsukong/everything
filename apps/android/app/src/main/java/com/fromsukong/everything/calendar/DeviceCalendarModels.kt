package com.fromsukong.everything.calendar

data class DeviceCalendarInfo(
    val id: Long,
    val displayName: String,
    val accountName: String,
    val color: Int,
    val visible: Boolean,
    val accessLevel: Int = 0,
    val ownerAccount: String = "",
    val accountType: String = "",
)

data class DeviceCalendarEvent(
    val id: Long,
    val calendarId: Long,
    val calendarName: String,
    val color: Int,
    val title: String,
    val startEpochMs: Long,
    val endEpochMs: Long,
    val allDay: Boolean = false,
    val isDeclined: Boolean = false,
)
