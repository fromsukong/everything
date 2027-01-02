use crate::features::habits::events_repo::HabitEventRow;
use chrono::NaiveDate;
use chrono::{DateTime, TimeZone, Utc};
use everything_domain::{
    HabitEvidence, SleepEvent, SleepNight, SleepSignal, bkk_offset, merge_sleep_with_phone,
    sleep_window_ms,
};
use serde_json::Value;
use std::collections::HashSet;

pub const SLEEP_KINDS: &[&str] = &["screen", "app", "laptop", "web", "nfc", "location"];

pub const MAX_EVENTS_PER_NIGHT: i64 = 20_000;

/// Query windows (end exclusive) for the nights that end on `dates`.
pub fn sleep_windows(dates: &[NaiveDate]) -> Vec<(i64, i64)> {
    dates
        .iter()
        .filter_map(|date| sleep_window_ms(*date))
        .map(|(start, end)| (start, end.saturating_add(1)))
        .collect()
}

pub fn bkk_day_from_ms(ms: i64) -> Option<String> {
    let bkk = bkk_offset().ok()?;
    let dt = Utc.timestamp_millis_opt(ms).single()?;
    Some(dt.with_timezone(&bkk).format("%Y-%m-%d").to_string())
}

fn parse_ms(raw: &str) -> Option<i64> {
    DateTime::parse_from_rfc3339(raw.trim())
        .ok()
        .map(|dt| dt.timestamp_millis())
}

pub fn build_sleep_events(rows: &[HabitEventRow]) -> Vec<SleepEvent> {
    let mut out = Vec::new();
    for row in rows {
        if !SLEEP_KINDS.contains(&row.kind.as_str()) {
            continue;
        }
        let Ok(data) = serde_json::from_str::<Value>(&row.data_json) else {
            continue;
        };
        let Some(signal) = SleepSignal::from_data(&row.kind, &data) else {
            continue;
        };
        out.push(SleepEvent {
            device_id: row.device_id.clone(),
            at_ms: row.at_ms,
            signal,
        });
    }
    out
}

pub fn build_evidence(
    metric_rows: Vec<HabitEventRow>,
    sleep_rows: &[HabitEventRow],
    recorded_sleep: Vec<SleepNight>,
    sleep_dates: &[NaiveDate],
    phone_data_days: Vec<String>,
    need_sleep: bool,
) -> HabitEvidence {
    let mut ev = HabitEvidence::default();
    for day in phone_data_days {
        ev.phone_data_days.insert(day);
    }

    let mut seen_steps = HashSet::new();
    let mut seen_exercise = HashSet::new();

    for row in metric_rows {
        let Ok(data) = serde_json::from_str::<Value>(&row.data_json) else {
            continue;
        };
        match row.kind.as_str() {
            "nfc" => {
                if let Some(tag_id) = data.get("tagId").and_then(Value::as_str)
                    && let Some(day) = bkk_day_from_ms(row.at_ms)
                {
                    ev.record_nfc(day, tag_id);
                }
            }
            "steps" => {
                if !seen_steps.insert(row.id) {
                    continue;
                }
                let count = data.get("count").and_then(Value::as_i64).unwrap_or(0);
                let start_ms = data
                    .get("startAt")
                    .and_then(Value::as_str)
                    .and_then(parse_ms)
                    .unwrap_or(row.at_ms);
                if let Some(day) = bkk_day_from_ms(start_ms) {
                    ev.record_steps(day, count);
                }
            }
            "exercise" => {
                if !seen_exercise.insert(row.id) {
                    continue;
                }
                let start_ms = data
                    .get("startAt")
                    .and_then(Value::as_str)
                    .and_then(parse_ms)
                    .unwrap_or(row.at_ms);
                let Some(end_ms) = data.get("endAt").and_then(Value::as_str).and_then(parse_ms)
                else {
                    continue;
                };
                if end_ms > start_ms
                    && let Some(day) = bkk_day_from_ms(start_ms)
                {
                    ev.record_workout(day, end_ms - start_ms);
                }
            }
            _ => {}
        }
    }

    if need_sleep {
        let sleep_events = build_sleep_events(sleep_rows);
        let merged = merge_sleep_with_phone(recorded_sleep, sleep_dates, &sleep_events);
        for night in merged {
            ev.record_sleep(night);
        }
    }

    ev
}
