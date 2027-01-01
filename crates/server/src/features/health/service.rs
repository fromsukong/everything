use crate::error::AppError;
use crate::features::health::repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, SecondsFormat, Utc};
use everything_domain::{BodyMetric, HealthSummary, SleepNight, TokenScope, sleep_night_bkk};
use uuid::Uuid;

const TARGET_SLEEP_MINUTES: i64 = 480;

#[derive(Debug)]
pub struct LogSleepInput {
    pub device_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub deep_minutes: Option<i64>,
    pub rem_minutes: Option<i64>,
    pub source: Option<String>,
}

#[derive(Debug)]
pub struct LogWeightInput {
    pub device_id: Option<String>,
    pub value_num: f64,
    pub unit: Option<String>,
    pub measured_at: Option<String>,
    pub source: Option<String>,
}

pub fn require_health_write(token: &VerifiedToken) -> Result<(), AppError> {
    if token.has_scope(TokenScope::WriteHealth) || token.has_scope(TokenScope::IngestDevice) {
        Ok(())
    } else {
        Err(AppError::Forbidden("write:health or ingest:device"))
    }
}

fn validate_label(
    raw: Option<String>,
    default: &str,
    field: &str,
    max_len: usize,
) -> Result<String, AppError> {
    let val = raw.unwrap_or_else(|| default.to_string());
    let trimmed = val.trim();
    if trimmed.is_empty() || trimmed.len() > max_len || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={max_len} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

fn parse_utc(raw: &str, field: &str) -> Result<DateTime<Utc>, AppError> {
    DateTime::parse_from_rfc3339(raw.trim())
        .map(|dt| dt.with_timezone(&Utc))
        .map_err(|_| AppError::BadRequest(format!("{field} must be valid RFC3339")))
}

pub async fn get_summary(state: &AppState) -> Result<HealthSummary, AppError> {
    let (sleep_nights, weight_history) = state
        .read(|conn| {
            let sleep = repo::list_sleep(conn, 14)?;
            let weights = repo::list_weight(conn, 30)?;
            Ok((sleep, weights))
        })
        .await?;
    Ok(HealthSummary {
        target_sleep_minutes: TARGET_SLEEP_MINUTES,
        latest_sleep: sleep_nights.first().cloned(),
        sleep_nights,
        latest_weight: weight_history.first().cloned(),
        weight_history,
    })
}

pub async fn list_sleep(state: &AppState, days: i64) -> Result<Vec<SleepNight>, AppError> {
    let clamped = days.clamp(1, 90);
    state
        .read(move |conn| repo::list_sleep(conn, clamped))
        .await
}

pub async fn log_sleep(
    state: &AppState,
    token: &VerifiedToken,
    input: LogSleepInput,
) -> Result<(SleepNight, bool), AppError> {
    require_health_write(token)?;
    let device_id = validate_label(input.device_id, "manual", "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    let source = validate_label(input.source, "manual", "source", 64)?;
    let start = parse_utc(&input.start_iso, "startIso")?;
    let end = parse_utc(&input.end_iso, "endIso")?;
    if end <= start {
        return Err(AppError::BadRequest(
            "endIso must be later than startIso".to_string(),
        ));
    }
    if input.deep_minutes.is_some_and(|m| m < 0) || input.rem_minutes.is_some_and(|m| m < 0) {
        return Err(AppError::BadRequest(
            "sleep stage minutes must be non-negative".to_string(),
        ));
    }
    let start_iso = start.to_rfc3339_opts(SecondsFormat::Millis, true);
    let end_iso = end.to_rfc3339_opts(SecondsFormat::Millis, true);
    let sleep_date = sleep_night_bkk(&end_iso).map_err(AppError::BadRequest)?;
    let duration_minutes = end.signed_duration_since(start).num_minutes();
    let night = SleepNight {
        id: Uuid::new_v4().to_string(),
        device_id,
        sleep_date,
        start_iso,
        end_iso,
        duration_minutes,
        deep_minutes: input.deep_minutes,
        rem_minutes: input.rem_minutes,
        source,
        updated_at: Utc::now().to_rfc3339(),
    };
    state
        .write(move |conn| repo::upsert_sleep(conn, &night))
        .await
}

pub async fn list_weight(state: &AppState, limit: i64) -> Result<Vec<BodyMetric>, AppError> {
    let clamped = limit.clamp(1, 365);
    state
        .read(move |conn| repo::list_weight(conn, clamped))
        .await
}

pub async fn log_weight(
    state: &AppState,
    token: &VerifiedToken,
    input: LogWeightInput,
) -> Result<(BodyMetric, bool), AppError> {
    require_health_write(token)?;
    let device_id = validate_label(input.device_id, "manual", "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    let source = validate_label(input.source, "manual", "source", 64)?;
    let unit = validate_label(input.unit, "kg", "unit", 16)?;
    if !input.value_num.is_finite() || input.value_num <= 0.0 || input.value_num > 500.0 {
        return Err(AppError::BadRequest(
            "valueNum must be finite and within (0, 500]".to_string(),
        ));
    }
    let measured_dt = match input.measured_at {
        Some(raw) => parse_utc(&raw, "measuredAt")?,
        None => Utc::now(),
    };
    let metric = BodyMetric {
        id: Uuid::new_v4().to_string(),
        device_id,
        metric: "weight_kg".to_string(),
        value_num: input.value_num,
        unit,
        measured_at: measured_dt.to_rfc3339_opts(SecondsFormat::Millis, true),
        source,
    };
    state
        .write(move |conn| repo::upsert_weight(conn, &metric))
        .await
}
