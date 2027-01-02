use crate::error::AppError;
use crate::features::calendar::device_validate::{bkk_offset, validate_device_id, validate_text};
use crate::features::calendar::people_dto::ValidatedEventKey;
use chrono::{DateTime, Datelike, NaiveDate, NaiveTime, TimeZone};
use std::collections::HashSet;

pub const WRITABLE_ACCESS_LEVEL: i64 = 500;
pub const MAX_REQUEST_ID_CHARS: usize = 128;
pub const MAX_EVENT_TITLE_CHARS: usize = 500;
pub const MAX_CONTACTS_PER_EVENT: usize = 100;
pub const MIN_DURATION_MINUTES: i64 = 15;
pub const MAX_DURATION_MINUTES: i64 = 24 * 60;

pub fn parse_calendar_key(raw: &str) -> Result<ValidatedEventKey, AppError> {
    let trimmed = raw.trim();
    let (dev_raw, cal_raw) = trimmed
        .rsplit_once(':')
        .ok_or_else(|| AppError::BadRequest("invalid calendarKey".to_string()))?;
    let device_id = validate_device_id(dev_raw)?;
    let calendar_id: i64 = cal_raw
        .trim()
        .parse()
        .map_err(|_| AppError::BadRequest("invalid calendarKey".to_string()))?;
    if calendar_id < 0 {
        return Err(AppError::BadRequest("invalid calendarKey".to_string()));
    }
    Ok(ValidatedEventKey {
        calendar_key: format!("{device_id}:{calendar_id}"),
        device_id,
        calendar_id,
    })
}

pub fn validate_id(raw: &str, field: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let count = trimmed.chars().count();
    if count == 0 || count > MAX_REQUEST_ID_CHARS || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={MAX_REQUEST_ID_CHARS} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

pub fn validate_title(raw: &str) -> Result<String, AppError> {
    validate_text(raw, "title", 1, MAX_EVENT_TITLE_CHARS)
}

pub fn validate_date(raw: &str, field: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
        .ok()
        .filter(|d| trimmed.len() == 10 && (2000..=2100).contains(&d.year()))
        .map(|d| d.format("%Y-%m-%d").to_string())
        .ok_or_else(|| AppError::BadRequest(format!("{field} must be YYYY-MM-DD")))
}

pub fn validate_start_time(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    if trimmed.len() != 5 || !trimmed.as_bytes().get(2).is_some_and(|b| *b == b':') {
        return Err(AppError::BadRequest("startTime must be HH:MM".to_string()));
    }
    NaiveTime::parse_from_str(trimmed, "%H:%M")
        .map(|t| t.format("%H:%M").to_string())
        .map_err(|_| AppError::BadRequest("startTime must be HH:MM".to_string()))
}

pub fn validate_duration(minutes: i64) -> Result<i64, AppError> {
    if !(MIN_DURATION_MINUTES..=MAX_DURATION_MINUTES).contains(&minutes) {
        return Err(AppError::BadRequest(format!(
            "durationMinutes must be {MIN_DURATION_MINUTES}..={MAX_DURATION_MINUTES}"
        )));
    }
    Ok(minutes)
}

pub fn validate_repeat(raw: Option<&str>) -> Result<Option<String>, AppError> {
    let Some(s) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    match s.to_ascii_lowercase().as_str() {
        "once" => Ok(None),
        "daily" => Ok(Some("daily".to_string())),
        "weekdays" => Ok(Some("weekdays".to_string())),
        "weekly" => Ok(Some("weekly".to_string())),
        _ => Err(AppError::BadRequest(
            "repeat must be once, daily, weekdays, or weekly".to_string(),
        )),
    }
}

pub fn validate_status_filter(raw: Option<&str>) -> Result<Option<String>, AppError> {
    let Some(s) = raw.map(str::trim).filter(|s| !s.is_empty()) else {
        return Ok(None);
    };
    match s {
        "pending" | "created" | "failed" | "cancelled" => Ok(Some(s.to_string())),
        _ => Err(AppError::BadRequest("invalid status filter".to_string())),
    }
}

pub fn validate_contact_ids(raw: Vec<String>) -> Result<Vec<String>, AppError> {
    if raw.len() > MAX_CONTACTS_PER_EVENT {
        return Err(AppError::BadRequest(format!(
            "contactIds must contain at most {MAX_CONTACTS_PER_EVENT} entries"
        )));
    }
    let mut seen = HashSet::with_capacity(raw.len());
    let mut out = Vec::with_capacity(raw.len());
    for cid in raw {
        let clean = validate_id(&cid, "contactId")?;
        if seen.insert(clean.clone()) {
            out.push(clean);
        }
    }
    Ok(out)
}

pub fn parse_start_iso_ms(raw: &str) -> Result<(String, i64), AppError> {
    let trimmed = raw.trim();
    let parsed = DateTime::parse_from_rfc3339(trimmed)
        .map_err(|_| AppError::BadRequest("startIso must be valid RFC3339".to_string()))?;
    Ok((trimmed.to_string(), parsed.timestamp_millis()))
}

pub fn bkk_local_begin_ms(date_str: &str, time_str: &str) -> Result<i64, AppError> {
    let date = NaiveDate::parse_from_str(date_str, "%Y-%m-%d")
        .map_err(|_| AppError::BadRequest("date must be YYYY-MM-DD".to_string()))?;
    let time = NaiveTime::parse_from_str(time_str, "%H:%M")
        .map_err(|_| AppError::BadRequest("startTime must be HH:MM".to_string()))?;
    let bkk = bkk_offset()?;
    let dt = bkk
        .from_local_datetime(&date.and_time(time))
        .single()
        .ok_or_else(|| AppError::BadRequest("event start out of range".to_string()))?;
    Ok(dt.timestamp_millis())
}
