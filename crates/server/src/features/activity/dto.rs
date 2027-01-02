use serde::{Deserialize, Serialize};
use serde_json::Value;
use std::fmt;

#[derive(Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ActivityBatchBody {
    pub device_id: String,
    #[serde(default)]
    pub events: Vec<Value>,
}

impl fmt::Debug for ActivityBatchBody {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ActivityBatchBody")
            .field("device_id", &self.device_id)
            .field("events_len", &self.events.len())
            .field("events", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ActivityBatchResult {
    pub accepted: usize,
    pub duplicates: usize,
    pub rejected_ids: Vec<String>,
}

#[derive(Debug, Deserialize)]
pub struct ActivityEventsQuery {
    pub date: String,
    pub kind: Option<String>,
    pub limit: Option<i64>,
}

#[derive(Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ActivityEventView {
    pub id: String,
    pub kind: String,
    pub occurred_at: String,
    pub data: Value,
}

impl fmt::Debug for ActivityEventView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ActivityEventView")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .field("occurred_at", &self.occurred_at)
            .field("data", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, PartialEq)]
#[serde(rename_all = "camelCase")]
pub struct ActivityEventsResult {
    pub events: Vec<ActivityEventView>,
    pub truncated: bool,
}

#[derive(Clone)]
pub struct ValidatedActivityEvent {
    pub id: String,
    pub kind: String,
    pub occurred_at: String,
    pub occurred_ms: i64,
    pub data_json: String,
}

impl fmt::Debug for ValidatedActivityEvent {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ValidatedActivityEvent")
            .field("id", &self.id)
            .field("kind", &self.kind)
            .field("occurred_at", &self.occurred_at)
            .field("occurred_ms", &self.occurred_ms)
            .field("data_json", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct DayBounds {
    pub start_ms: i64,
    pub end_ms: i64,
}
