use crate::error::AppError;
use crate::features::activity::dto::{
    ActivityBatchBody, ActivityBatchResult, ActivityEventsQuery, ActivityEventsResult, DayBounds,
    ValidatedActivityEvent,
};
use crate::features::activity::repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, Duration, NaiveDate, NaiveTime, SecondsFormat, TimeZone, Utc};
use everything_domain::{TokenScope, bkk_offset, format_bkk_iso};
use serde_json::{Map, Value};

pub const MAX_BATCH_EVENTS: usize = 500;
pub const MAX_DATA_BYTES: usize = 8 * 1024;
pub const MAX_LIST_LIMIT: i64 = 5_000;
const MAX_DEVICE_ID_CHARS: usize = 128;
const MAX_EVENT_ID_CHARS: usize = 128;
const MAX_KIND_LEN: usize = 32;

fn validate_device_id(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let count = trimmed.chars().count();
    if count == 0 || count > MAX_DEVICE_ID_CHARS || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "deviceId must be 1..={MAX_DEVICE_ID_CHARS} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

fn is_valid_kind(raw: &str) -> bool {
    (1..=MAX_KIND_LEN).contains(&raw.len())
        && raw.bytes().all(|b| b.is_ascii_lowercase() || b == b'_')
}

fn extract_reject_id(obj: &Map<String, Value>) -> Option<String> {
    let raw = obj.get("id")?.as_str()?;
    let trimmed = raw.trim();
    if trimmed.chars().count() <= MAX_EVENT_ID_CHARS && !trimmed.chars().any(char::is_control) {
        Some(trimmed.to_string())
    } else {
        None
    }
}

fn has_valid_location(map: &Map<String, Value>) -> bool {
    let Some(lat) = map.get("lat").and_then(Value::as_f64) else {
        return false;
    };
    let Some(lon) = map.get("lon").and_then(Value::as_f64) else {
        return false;
    };
    lat.is_finite()
        && lon.is_finite()
        && (-90.0..=90.0).contains(&lat)
        && (-180.0..=180.0).contains(&lon)
}

fn validate_event(raw: &Value) -> Result<ValidatedActivityEvent, Option<String>> {
    let obj = raw.as_object().ok_or(None)?;
    let reject_id = extract_reject_id(obj);
    let id = match reject_id.as_deref() {
        Some(s) if !s.is_empty() => s.to_string(),
        _ => return Err(reject_id),
    };
    let fail = || Err(Some(id.clone()));

    let Some(kind) = obj.get("kind").and_then(Value::as_str) else {
        return fail();
    };
    if !is_valid_kind(kind) {
        return fail();
    }
    let Some(occurred_raw) = obj.get("occurredAt").and_then(Value::as_str) else {
        return fail();
    };
    let Ok(dt) = DateTime::parse_from_rfc3339(occurred_raw.trim()) else {
        return fail();
    };
    let Ok(occurred_at) = format_bkk_iso(dt) else {
        return fail();
    };
    let occurred_ms = dt.timestamp_millis();

    let Some(data_val) = obj.get("data") else {
        return fail();
    };
    let Some(data_map) = data_val.as_object() else {
        return fail();
    };
    if kind == "location" && !has_valid_location(data_map) {
        return fail();
    }
    let Ok(data_json) = serde_json::to_string(data_val) else {
        return fail();
    };
    if data_json.len() > MAX_DATA_BYTES {
        return fail();
    }

    Ok(ValidatedActivityEvent {
        id,
        kind: kind.to_string(),
        occurred_at,
        occurred_ms,
        data_json,
    })
}

fn parse_day_bounds(raw_date: &str) -> Result<DayBounds, AppError> {
    let trimmed = raw_date.trim();
    if trimmed.len() != 10 {
        return Err(AppError::BadRequest("date must be YYYY-MM-DD".to_string()));
    }
    let date = NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
        .map_err(|_| AppError::BadRequest("date must be YYYY-MM-DD".to_string()))?;
    let next_date = date
        .checked_add_signed(Duration::days(1))
        .ok_or_else(|| AppError::BadRequest("date out of range".to_string()))?;
    let bkk = bkk_offset().map_err(AppError::Internal)?;
    let start_ms = bkk
        .from_local_datetime(&date.and_time(NaiveTime::MIN))
        .single()
        .ok_or_else(|| AppError::BadRequest("date out of range".to_string()))?
        .timestamp_millis();
    let end_ms = bkk
        .from_local_datetime(&next_date.and_time(NaiveTime::MIN))
        .single()
        .ok_or_else(|| AppError::BadRequest("date out of range".to_string()))?
        .timestamp_millis();
    Ok(DayBounds { start_ms, end_ms })
}

pub async fn ingest_batch(
    state: &AppState,
    token: &VerifiedToken,
    body: ActivityBatchBody,
) -> Result<ActivityBatchResult, AppError> {
    token.require_scope(TokenScope::WriteActivity, "write:activity")?;
    let device_id = validate_device_id(&body.device_id)?;
    token.require_bound_device(&device_id)?;
    if body.events.len() > MAX_BATCH_EVENTS {
        return Err(AppError::BadRequest(format!(
            "events must contain at most {MAX_BATCH_EVENTS} entries"
        )));
    }
    let mut valid = Vec::with_capacity(body.events.len());
    let mut rejected_ids = Vec::new();
    for raw in &body.events {
        match validate_event(raw) {
            Ok(ev) => valid.push(ev),
            Err(Some(id)) => rejected_ids.push(id),
            Err(None) => {}
        }
    }
    if valid.is_empty() {
        return Ok(ActivityBatchResult {
            accepted: 0,
            duplicates: 0,
            rejected_ids,
        });
    }
    let received_at = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    let (accepted, duplicates) = state
        .write(move |conn| repo::insert_batch(conn, &device_id, &valid, &received_at))
        .await?;
    Ok(ActivityBatchResult {
        accepted,
        duplicates,
        rejected_ids,
    })
}

pub async fn list_events(
    state: &AppState,
    query: ActivityEventsQuery,
) -> Result<ActivityEventsResult, AppError> {
    let bounds = parse_day_bounds(&query.date)?;
    let kind = match query.kind.as_deref() {
        Some("") | None => None,
        Some(raw) if is_valid_kind(raw) => Some(raw.to_string()),
        Some(_) => {
            return Err(AppError::BadRequest(
                "kind must match [a-z_]{1,32}".to_string(),
            ));
        }
    };
    let limit = query
        .limit
        .unwrap_or(MAX_LIST_LIMIT)
        .clamp(1, MAX_LIST_LIMIT);
    let (events, truncated) = state
        .read(move |conn| repo::list_events(conn, &bounds, kind.as_deref(), limit))
        .await?;
    Ok(ActivityEventsResult { events, truncated })
}
