use crate::features::calendar::people_dto::EventPersonDto;
use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Debug, Deserialize)]
#[serde(untagged)]
pub enum ColorInput {
    Int(i64),
    Hex(String),
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceCalendarInput {
    pub calendar_id: i64,
    pub name: String,
    pub color: ColorInput,
    pub access_level: i64,
    #[serde(default)]
    pub owner_account: String,
    #[serde(default)]
    pub account_type: String,
    #[serde(default)]
    pub space_id: Option<String>,
    #[serde(default)]
    pub is_key: bool,
}

impl fmt::Debug for DeviceCalendarInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DeviceCalendarInput")
            .field("calendar_id", &self.calendar_id)
            .field("name", &"<redacted>")
            .field("owner_account", &"<redacted>")
            .field("account_type", &"<redacted>")
            .field("is_key", &self.is_key)
            .finish()
    }
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceEventInput {
    pub calendar_id: i64,
    pub event_id: i64,
    pub begin: i64,
    pub end: i64,
    #[serde(default)]
    pub title: String,
    #[serde(default)]
    pub all_day: bool,
}

impl fmt::Debug for DeviceEventInput {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DeviceEventInput")
            .field("calendar_id", &self.calendar_id)
            .field("event_id", &self.event_id)
            .field("begin", &self.begin)
            .field("end", &self.end)
            .field("title", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DeviceSyncBody {
    pub device_id: String,
    pub from: String,
    pub to: String,
    #[serde(default)]
    pub calendars: Vec<DeviceCalendarInput>,
    #[serde(default)]
    pub events: Vec<DeviceEventInput>,
}

#[derive(Debug, Deserialize)]
pub struct DeviceEventsQuery {
    pub from: String,
    pub to: String,
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DeviceCalendarDto {
    pub key: String,
    pub name: String,
    pub color: String,
    pub access_level: i64,
    pub space_id: Option<String>,
    pub is_key: bool,
    pub owner_key: String,
}

impl fmt::Debug for DeviceCalendarDto {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DeviceCalendarDto")
            .field("key", &self.key)
            .field("name", &"<redacted>")
            .field("owner_key", &self.owner_key)
            .finish()
    }
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DeviceCalendarEventDto {
    pub calendar_key: String,
    pub event_id: i64,
    pub title: String,
    pub start_iso: String,
    pub end_iso: String,
    pub all_day: bool,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub start_date: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none")]
    pub end_date: Option<String>,
    pub people: Vec<EventPersonDto>,
}

impl fmt::Debug for DeviceCalendarEventDto {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("DeviceCalendarEventDto")
            .field("calendar_key", &self.calendar_key)
            .field("event_id", &self.event_id)
            .field("title", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct DeviceSyncResult {
    pub device_id: String,
    pub from: String,
    pub to: String,
    pub calendars: usize,
    pub events: usize,
    pub deleted_calendars: usize,
    pub deleted_events: usize,
}

#[derive(Clone)]
pub struct ValidatedCalendar {
    pub calendar_id: i64,
    pub name: String,
    pub color_hex: String,
    pub access_level: i64,
    pub owner_key: String,
    pub account_type: String,
    pub space_id: Option<String>,
    pub is_key: bool,
}

impl fmt::Debug for ValidatedCalendar {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedCalendar")
            .field("calendar_id", &self.calendar_id)
            .field("name", &"<redacted>")
            .field("owner_key", &self.owner_key)
            .finish()
    }
}

#[derive(Clone)]
pub struct ValidatedEvent {
    pub calendar_id: i64,
    pub event_id: i64,
    pub begin_ms: i64,
    pub end_ms: i64,
    pub title: String,
    pub all_day: bool,
    pub start_iso: String,
    pub end_iso: String,
    pub start_date: Option<String>,
    pub end_date: Option<String>,
}

impl fmt::Debug for ValidatedEvent {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedEvent")
            .field("calendar_id", &self.calendar_id)
            .field("event_id", &self.event_id)
            .field("title", &"<redacted>")
            .finish()
    }
}

#[derive(Debug)]
pub struct WindowBounds {
    pub from: String,
    pub to: String,
    pub bkk_start_ms: i64,
    pub bkk_end_ms: i64,
    pub utc_start_ms: i64,
    pub utc_end_ms: i64,
}
