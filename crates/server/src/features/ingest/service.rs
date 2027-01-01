use crate::error::AppError;
use crate::features::ingest::repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::Utc;
use everything_domain::{IngestBatchRequest, IngestBatchResponse, IngestEvent, local_day_bkk};

pub const MAX_BATCH_SIZE: usize = 500;
const MIN_KEY_LEN: usize = 8;
const MAX_KEY_LEN: usize = 200;
const MAX_DEVICE_ID_LEN: usize = 128;

pub async fn ingest_batch(
    state: &AppState,
    token: &VerifiedToken,
    request: &IngestBatchRequest,
) -> Result<IngestBatchResponse, AppError> {
    if request.events.is_empty() || request.events.len() > MAX_BATCH_SIZE {
        return Err(AppError::BadRequest(format!(
            "batch must contain 1..={MAX_BATCH_SIZE} events"
        )));
    }
    let mut normalized = Vec::with_capacity(request.events.len());
    for event in &request.events {
        let key = event.idempotency_key.trim();
        if key.len() < MIN_KEY_LEN || key.len() > MAX_KEY_LEN || key.chars().any(char::is_control) {
            return Err(AppError::BadRequest(format!(
                "idempotencyKey must be {MIN_KEY_LEN}..={MAX_KEY_LEN} non-control characters"
            )));
        }
        let device_id = event.device_id.trim();
        if device_id.is_empty()
            || device_id.len() > MAX_DEVICE_ID_LEN
            || device_id.chars().any(char::is_control)
        {
            return Err(AppError::BadRequest(
                "deviceId must be 1..=128 non-control characters".to_string(),
            ));
        }
        token.require_bound_device(device_id)?;
        local_day_bkk(&event.occurred_at)
            .map_err(|err| AppError::BadRequest(format!("invalid occurredAt: {err}")))?;
        repo::parse_duration_sec(&event.payload)?;
        normalized.push(IngestEvent {
            idempotency_key: key.to_string(),
            device_id: device_id.to_string(),
            kind: event.kind,
            occurred_at: event.occurred_at.clone(),
            payload: event.payload.clone(),
        });
    }
    let received_at = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::ingest_atomic(conn, &normalized, &received_at))
        .await
}
