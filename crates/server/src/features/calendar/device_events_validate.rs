use crate::error::AppError;
use crate::features::calendar::device_dto::{DeviceEventInput, ValidatedEvent};
use crate::features::calendar::device_validate::{bkk_offset, validate_text};
use chrono::{DateTime, FixedOffset, NaiveTime, SecondsFormat};
use std::collections::{HashMap, HashSet};

pub const MAX_EVENTS: usize = 10_000;
const MAX_TITLE_CHARS: usize = 500;

pub fn validate_events(
    raw: Vec<DeviceEventInput>,
    known_calendars: &HashSet<i64>,
) -> Result<Vec<ValidatedEvent>, AppError> {
    if raw.len() > MAX_EVENTS {
        return Err(AppError::BadRequest(format!(
            "events must contain at most {MAX_EVENTS} entries"
        )));
    }
    let bkk = bkk_offset()?;
    let mut dedup: HashMap<(i64, i64, i64, i64), ValidatedEvent> =
        HashMap::with_capacity(raw.len());
    for item in raw {
        if item.calendar_id < 0 || item.event_id < 0 || item.end <= item.begin {
            return Err(AppError::BadRequest(
                "event ids must be non-negative and end must exceed begin".to_string(),
            ));
        }
        if !known_calendars.contains(&item.calendar_id) {
            return Err(AppError::BadRequest(
                "event references unknown calendarId".to_string(),
            ));
        }
        let title = validate_text(&item.title, "event.title", 0, MAX_TITLE_CHARS)?;
        let (start_iso, end_iso, start_date, end_date) = format_event_times(&bkk, &item)?;
        let key = (item.calendar_id, item.event_id, item.begin, item.end);
        dedup.insert(
            key,
            ValidatedEvent {
                calendar_id: item.calendar_id,
                event_id: item.event_id,
                begin_ms: item.begin,
                end_ms: item.end,
                title,
                all_day: item.all_day,
                start_iso,
                end_iso,
                start_date,
                end_date,
            },
        );
    }
    Ok(dedup.into_values().collect())
}

fn format_event_times(
    bkk: &FixedOffset,
    item: &DeviceEventInput,
) -> Result<(String, String, Option<String>, Option<String>), AppError> {
    let start_utc = DateTime::from_timestamp_millis(item.begin)
        .ok_or_else(|| AppError::BadRequest("event begin timestamp out of range".to_string()))?;
    let end_utc = DateTime::from_timestamp_millis(item.end)
        .ok_or_else(|| AppError::BadRequest("event end timestamp out of range".to_string()))?;
    if item.all_day {
        let start_d = start_utc.date_naive();
        let mut end_d = end_utc.date_naive();
        if end_utc.time() != NaiveTime::MIN || end_d <= start_d {
            end_d = end_d
                .succ_opt()
                .ok_or_else(|| AppError::BadRequest("event end date out of range".to_string()))?;
        }
        let sd = start_d.format("%Y-%m-%d").to_string();
        let ed = end_d.format("%Y-%m-%d").to_string();
        Ok((
            format!("{sd}T00:00:00+07:00"),
            format!("{ed}T00:00:00+07:00"),
            Some(sd),
            Some(ed),
        ))
    } else {
        Ok((
            start_utc
                .with_timezone(bkk)
                .to_rfc3339_opts(SecondsFormat::Secs, false),
            end_utc
                .with_timezone(bkk)
                .to_rfc3339_opts(SecondsFormat::Secs, false),
            None,
            None,
        ))
    }
}
