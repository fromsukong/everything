use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct EventPersonDto {
    pub contact_id: String,
    pub name: String,
}

impl fmt::Debug for EventPersonDto {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("EventPersonDto")
            .field("contact_id", &self.contact_id)
            .field("name", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutEventPeopleBody {
    pub calendar_key: String,
    pub event_id: i64,
    pub start_iso: String,
    #[serde(default)]
    pub contact_ids: Vec<String>,
}

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct PutEventRequestBody {
    pub calendar_key: String,
    pub title: String,
    pub date: String,
    pub start_time: String,
    pub duration_minutes: i64,
    #[serde(default)]
    pub repeat: Option<String>,
    #[serde(default)]
    pub contact_ids: Vec<String>,
}

impl fmt::Debug for PutEventRequestBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PutEventRequestBody")
            .field("calendar_key", &self.calendar_key)
            .field("title", &"<redacted>")
            .field("date", &self.date)
            .field("start_time", &self.start_time)
            .field("duration_minutes", &self.duration_minutes)
            .field("repeat", &self.repeat)
            .field("contact_count", &self.contact_ids.len())
            .finish()
    }
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EventRequestsQuery {
    pub status: Option<String>,
    pub device_id: Option<String>,
    pub from: Option<String>,
    pub to: Option<String>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct EventRequestResultBody {
    pub status: String,
    #[serde(default)]
    pub event_id: Option<i64>,
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct CalendarEventRequestDto {
    pub id: String,
    pub calendar_key: String,
    pub title: String,
    pub date: String,
    pub start_time: String,
    pub duration_minutes: i64,
    pub repeat: Option<String>,
    pub contact_ids: Vec<String>,
    pub status: String,
    pub event_id: Option<i64>,
    pub created_at: String,
    pub updated_at: String,
}

impl fmt::Debug for CalendarEventRequestDto {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("CalendarEventRequestDto")
            .field("id", &self.id)
            .field("calendar_key", &self.calendar_key)
            .field("title", &"<redacted>")
            .field("date", &self.date)
            .field("start_time", &self.start_time)
            .field("status", &self.status)
            .field("event_id", &self.event_id)
            .finish()
    }
}

#[derive(Clone)]
pub struct ValidatedEventRequest {
    pub id: String,
    pub device_id: String,
    pub calendar_id: i64,
    pub calendar_key: String,
    pub title: String,
    pub date: String,
    pub start_time: String,
    pub duration_minutes: i64,
    pub repeat: Option<String>,
    pub contact_ids: Vec<String>,
}

impl fmt::Debug for ValidatedEventRequest {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedEventRequest")
            .field("id", &self.id)
            .field("calendar_key", &self.calendar_key)
            .field("title", &"<redacted>")
            .field("date", &self.date)
            .field("start_time", &self.start_time)
            .field("duration_minutes", &self.duration_minutes)
            .finish()
    }
}

#[derive(Clone, Debug)]
pub struct ValidatedEventKey {
    pub device_id: String,
    pub calendar_id: i64,
    pub calendar_key: String,
}
