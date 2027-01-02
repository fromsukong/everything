//! Shared types and parsers for contact time-together computation.

use crate::blocks::bkk_offset;
use chrono::{DateTime, FixedOffset};
use serde::{Deserialize, Serialize};
use std::fmt;

#[derive(Debug, Clone, Copy, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "lowercase")]
pub enum ContactTimeSource {
    Block,
    Event,
    Log,
}

impl ContactTimeSource {
    pub const fn as_str(self) -> &'static str {
        match self {
            Self::Block => "block",
            Self::Event => "event",
            Self::Log => "log",
        }
    }
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ContactTimeEntry {
    #[serde(skip)]
    pub contact_id: String,
    pub id: String,
    pub date: String,
    pub start_iso: Option<String>,
    pub minutes: Option<i64>,
    pub title: String,
    pub source: ContactTimeSource,
}

impl fmt::Debug for ContactTimeEntry {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ContactTimeEntry")
            .field("contact_id", &self.contact_id)
            .field("id", &self.id)
            .field("date", &self.date)
            .field("minutes", &self.minutes)
            .field("source", &self.source)
            .field("title", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ContactTimeSummary {
    pub last_met_on: Option<String>,
    pub minutes_together_90d: i64,
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ContactEventInstance {
    pub calendar_key: String,
    pub event_id: i64,
    pub begin_ms: i64,
    pub end_ms: i64,
    pub title: String,
    pub all_day: bool,
    pub start_iso: String,
    pub start_date: Option<String>,
}

impl fmt::Debug for ContactEventInstance {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ContactEventInstance")
            .field("calendar_key", &self.calendar_key)
            .field("event_id", &self.event_id)
            .field("begin_ms", &self.begin_ms)
            .field("end_ms", &self.end_ms)
            .field("all_day", &self.all_day)
            .field("start_date", &self.start_date)
            .field("title", &"<redacted>")
            .finish()
    }
}

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ContactEventPersonLink {
    pub calendar_key: String,
    pub event_id: i64,
    pub begin_ms: i64,
    pub contact_id: String,
    pub updated_at: String,
}

#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ContactLog {
    pub id: String,
    pub contact_id: String,
    pub date: String,
    pub title: String,
}

impl fmt::Debug for ContactLog {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ContactLog")
            .field("id", &self.id)
            .field("contact_id", &self.contact_id)
            .field("date", &self.date)
            .field("title", &"<redacted>")
            .finish()
    }
}

pub(crate) fn parse_bkk_ts(raw: &str) -> Result<DateTime<FixedOffset>, String> {
    let dt = DateTime::parse_from_rfc3339(raw.trim())
        .map_err(|_| "timestamp must be valid RFC3339".to_string())?;
    let bkk = bkk_offset()?;
    Ok(dt.with_timezone(&bkk))
}

pub(crate) fn bkk_date_from_ms(ms: i64, bkk: &FixedOffset) -> Result<String, String> {
    let dt =
        DateTime::from_timestamp_millis(ms).ok_or_else(|| "timestamp out of range".to_string())?;
    Ok(dt.with_timezone(bkk).format("%Y-%m-%d").to_string())
}

pub(crate) fn bkk_iso_from_ms(ms: i64, bkk: &FixedOffset) -> Result<String, String> {
    let dt =
        DateTime::from_timestamp_millis(ms).ok_or_else(|| "timestamp out of range".to_string())?;
    Ok(dt
        .with_timezone(bkk)
        .format("%Y-%m-%dT%H:%M:%S+07:00")
        .to_string())
}
