use crate::error::AppError;
use crate::features::health::service::{
    parse_utc_not_future, require_health_write, validate_label, validate_opt_label,
};
use crate::features::health::weight_repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{SecondsFormat, Utc};
use everything_domain::BodyMetric;
use uuid::Uuid;

const MIN_WEIGHT_KG: f64 = 20.0;
const MAX_WEIGHT_KG: f64 = 400.0;

#[derive(Debug)]
pub struct LogWeightInput {
    pub device_id: Option<String>,
    pub external_id: Option<String>,
    pub value_num: f64,
    pub unit: Option<String>,
    pub measured_at: Option<String>,
    pub source: Option<String>,
}

pub async fn list_weight(state: &AppState, limit: i64) -> Result<Vec<BodyMetric>, AppError> {
    let clamped = limit.clamp(1, 365);
    state
        .read(move |conn| weight_repo::list_weight(conn, clamped))
        .await
}

pub async fn log_weight(
    state: &AppState,
    token: &VerifiedToken,
    input: LogWeightInput,
) -> Result<(BodyMetric, bool), AppError> {
    require_health_write(token)?;
    let now = Utc::now();
    let device_id = validate_opt_label(input.device_id, "manual", "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    let external_id = input
        .external_id
        .map(|raw| validate_label(&raw, "externalId", 200))
        .transpose()?;
    let source = validate_opt_label(input.source, "manual", "source", 64)?;
    let unit = validate_opt_label(input.unit, "kg", "unit", 16)?;
    if unit != "kg" {
        return Err(AppError::BadRequest("unit must be 'kg'".to_string()));
    }
    if !input.value_num.is_finite() || !(MIN_WEIGHT_KG..=MAX_WEIGHT_KG).contains(&input.value_num) {
        return Err(AppError::BadRequest(format!(
            "valueNum must be finite and within {MIN_WEIGHT_KG}..={MAX_WEIGHT_KG}"
        )));
    }
    let measured_dt = match input.measured_at {
        Some(raw) => parse_utc_not_future(&raw, "measuredAt", now)?,
        None => now,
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
        .write(move |conn| weight_repo::upsert_weight(conn, &metric, external_id.as_deref()))
        .await
}

pub async fn delete_weight(
    state: &AppState,
    token: &VerifiedToken,
    device_id: &str,
    external_id: Option<&str>,
    id: Option<&str>,
) -> Result<(), AppError> {
    require_health_write(token)?;
    let device_id = validate_label(device_id, "deviceId", 128)?;
    token.require_bound_device(&device_id)?;
    if external_id.is_some() == id.is_some() {
        return Err(AppError::BadRequest(
            "exactly one of externalId or id is required".to_string(),
        ));
    }
    let external_id = external_id
        .map(|raw| validate_label(raw, "externalId", 200))
        .transpose()?;
    let id = id.map(|raw| validate_label(raw, "id", 200)).transpose()?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| {
            weight_repo::soft_delete_weight(
                conn,
                &device_id,
                external_id.as_deref(),
                id.as_deref(),
                &now_iso,
            )
        })
        .await
}
