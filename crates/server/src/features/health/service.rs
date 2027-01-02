use crate::error::AppError;
use crate::features::habits::events_repo;
use crate::features::habits::evidence::{SLEEP_KINDS, build_sleep_events};
use crate::features::health::repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, Days, Duration, NaiveDate, SecondsFormat, Utc};
use everything_domain::{
    HealthSummary, SleepNight, SleepSession, TokenScope, local_day_bkk, merge_sleep_with_phone,
    sleep_window_ms,
};
use uuid::Uuid;

pub use super::weight_service::{LogWeightInput, delete_weight, list_weight, log_weight};

const TARGET_SLEEP_MINUTES: i64 = 480;
const MAX_FUTURE_SKEW_MINUTES: i64 = 10;
const SUMMARY_NIGHTS: usize = 14;
const MAX_PHONE_SLEEP_EVENTS: i64 = 60_000;

#[derive(Debug)]
pub struct LogSleepInput {
    pub device_id: Option<String>,
    pub external_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub awake_minutes: Option<i64>,
    pub deep_minutes: Option<i64>,
    pub rem_minutes: Option<i64>,
    pub source: Option<String>,
}

pub fn require_health_write(token: &VerifiedToken) -> Result<(), AppError> {
    if token.has_scope(TokenScope::WriteHealth) || token.has_scope(TokenScope::IngestDevice) {
        Ok(())
    } else {
        Err(AppError::Forbidden("write:health or ingest:device"))
    }
}

pub(super) fn validate_label(raw: &str, field: &str, max_len: usize) -> Result<String, AppError> {
    let trimmed = raw.trim();
    if trimmed.is_empty() || trimmed.len() > max_len || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={max_len} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

pub(super) fn validate_opt_label(
    raw: Option<String>,
    default: &str,
    field: &str,
    max_len: usize,
) -> Result<String, AppError> {
    match raw {
        Some(val) => validate_label(&val, field, max_len),
        None => Ok(default.to_string()),
    }
}

pub(super) fn parse_utc_not_future(
    raw: &str,
    field: &str,
    now: DateTime<Utc>,
) -> Result<DateTime<Utc>, AppError> {
    let dt = DateTime::parse_from_rfc3339(raw.trim())
        .map(|d| d.with_timezone(&Utc))
        .map_err(|_| AppError::BadRequest(format!("{field} must be valid RFC3339")))?;
    if dt > now + Duration::minutes(MAX_FUTURE_SKEW_MINUTES) {
        return Err(AppError::BadRequest(format!(
            "{field} must not be more than {MAX_FUTURE_SKEW_MINUTES} minutes in the future"
        )));
    }
    Ok(dt)
}

pub async fn get_summary(state: &AppState) -> Result<HealthSummary, AppError> {
    let today_str = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    let today = NaiveDate::parse_from_str(&today_str, "%Y-%m-%d")
        .map_err(|err| AppError::Internal(format!("invalid today date: {err}")))?;
    let dates: Vec<NaiveDate> = (0..SUMMARY_NIGHTS)
        .filter_map(|i| today.checked_sub_days(Days::new(i as u64)))
        .collect();
    let oldest = dates.last().copied().unwrap_or(today);
    let win = sleep_window_ms(oldest)
        .zip(sleep_window_ms(today))
        .map(|((s, _), (_, e))| (s, e));
    let (recorded, sleep_rows, weight_history) = state
        .read(move |conn| {
            let sleep = repo::list_sleep(conn, SUMMARY_NIGHTS as i64)?;
            let rows = match win {
                Some((ws, we)) => events_repo::list_events_by_kinds(
                    conn,
                    SLEEP_KINDS,
                    ws,
                    we,
                    MAX_PHONE_SLEEP_EVENTS,
                )?,
                None => Vec::new(),
            };
            let weights = repo::list_weight(conn, 30)?;
            Ok((sleep, rows, weights))
        })
        .await?;
    let sleep_events = build_sleep_events(&sleep_rows);
    let mut sleep_nights = merge_sleep_with_phone(recorded, &dates, &sleep_events);
    sleep_nights.truncate(SUMMARY_NIGHTS);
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
    let now = Utc::now();
    let device_id = validate_opt_label(input.device_id, "manual", "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    let source = validate_opt_label(input.source, "manual", "source", 64)?;
    let start = parse_utc_not_future(&input.start_iso, "startIso", now)?;
    let end = parse_utc_not_future(&input.end_iso, "endIso", now)?;
    if end <= start {
        return Err(AppError::BadRequest(
            "endIso must be later than startIso".to_string(),
        ));
    }
    let awake_minutes = input.awake_minutes.unwrap_or(0);
    if awake_minutes < 0
        || input.deep_minutes.is_some_and(|m| m < 0)
        || input.rem_minutes.is_some_and(|m| m < 0)
    {
        return Err(AppError::BadRequest(
            "sleep minutes must be non-negative".to_string(),
        ));
    }
    let start_iso = start.to_rfc3339_opts(SecondsFormat::Millis, true);
    let end_iso = end.to_rfc3339_opts(SecondsFormat::Millis, true);
    let external_id = match input.external_id {
        Some(raw) => validate_label(&raw, "externalId", 200)?,
        None => format!("manual:{start_iso}"),
    };
    let session = SleepSession {
        id: Uuid::new_v4().to_string(),
        device_id,
        external_id,
        start_iso,
        end_iso,
        awake_minutes,
        deep_minutes: input.deep_minutes,
        rem_minutes: input.rem_minutes,
        source,
        updated_at: now.to_rfc3339(),
        deleted_at: None,
    };
    state
        .write(move |conn| repo::upsert_sleep_session(conn, &session))
        .await
}

pub async fn delete_sleep(
    state: &AppState,
    token: &VerifiedToken,
    device_id: &str,
    external_id: &str,
) -> Result<(), AppError> {
    require_health_write(token)?;
    let device_id = validate_label(device_id, "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    let external_id = validate_label(external_id, "externalId", 200)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::soft_delete_sleep(conn, &device_id, &external_id, &now_iso))
        .await
}
