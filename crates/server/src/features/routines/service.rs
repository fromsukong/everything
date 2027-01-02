use crate::error::AppError;
use crate::features::routines::dto::{PutRoutineBody, RoutineView};
use crate::features::routines::repo;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};
use everything_domain::{parse_hex_color, parse_hhmm, parse_hhmm_or_24};
use std::collections::BTreeSet;

const MAX_ID_CHARS: usize = 128;
const MAX_TITLE_CHARS: usize = 60;
pub const MAX_ROUTINES: usize = 100;

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

fn validate_id(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty()
        || s.len() > MAX_ID_CHARS
        || s.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest(
            "id must be 1..=128 non-whitespace characters".to_string(),
        ));
    }
    Ok(s.to_string())
}

fn validate_title(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    let count = s.chars().count();
    if count == 0 || count > MAX_TITLE_CHARS || s.chars().any(char::is_control) {
        return Err(AppError::BadRequest(
            "title must be 1..=60 non-control characters".to_string(),
        ));
    }
    Ok(s.to_string())
}

fn validate_days(raw: &[i64]) -> Result<Vec<u8>, AppError> {
    if raw.is_empty() {
        return Err(AppError::BadRequest(
            "days must contain at least one weekday in 1..=7".to_string(),
        ));
    }
    let mut set = BTreeSet::new();
    for day in raw {
        if !(1..=7).contains(day) {
            return Err(AppError::BadRequest(
                "days entries must be between 1 (Monday) and 7 (Sunday)".to_string(),
            ));
        }
        set.insert(*day as u8);
    }
    Ok(set.into_iter().collect())
}

pub async fn list_routines(state: &AppState) -> Result<Vec<RoutineView>, AppError> {
    state.read(repo::list_active).await
}

pub async fn put_routine(
    state: &AppState,
    raw_id: &str,
    body: PutRoutineBody,
) -> Result<RoutineView, AppError> {
    let id = validate_id(raw_id)?;
    let title = validate_title(&body.title)?;
    let color = parse_hex_color(&body.color).map_err(AppError::BadRequest)?;
    let days = validate_days(&body.days)?;
    let start_time = parse_hhmm(&body.start_time)
        .map_err(|msg| AppError::BadRequest(format!("startTime: {msg}")))?;
    let end_time = parse_hhmm_or_24(&body.end_time)
        .map_err(|msg| AppError::BadRequest(format!("endTime: {msg}")))?;
    if start_time == end_time {
        return Err(AppError::BadRequest(
            "endTime must differ from startTime".to_string(),
        ));
    }
    let now = now_iso();
    let routine = RoutineView {
        id,
        title,
        color,
        days,
        start_time,
        end_time,
    };
    state
        .write(move |conn| repo::upsert(conn, &routine, &now, MAX_ROUTINES))
        .await
}

pub async fn delete_routine(state: &AppState, raw_id: &str) -> Result<(), AppError> {
    let id = validate_id(raw_id)?;
    let now = now_iso();
    state
        .write(move |conn| repo::soft_delete(conn, &id, &now))
        .await
}
