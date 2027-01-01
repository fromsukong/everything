use crate::error::AppError;
use crate::features::webhooks::repo;
use crate::state::AppState;
use chrono::DateTime;
use everything_domain::WebhookEnvelope;

#[derive(Debug)]
pub struct WebhookReceipt {
    pub provider: String,
    pub delivery_id: String,
    pub duplicate: bool,
}

pub async fn accept_delivery(
    state: &AppState,
    path_provider: &str,
    envelope: WebhookEnvelope,
) -> Result<WebhookReceipt, AppError> {
    let provider = path_provider.trim().to_string();
    if provider.is_empty()
        || provider.len() > 64
        || !provider
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        return Err(AppError::BadRequest("invalid webhook provider".to_string()));
    }
    if envelope.provider.trim() != provider {
        return Err(AppError::BadRequest(
            "envelope provider does not match route provider".to_string(),
        ));
    }
    let delivery_id = envelope.delivery_id.trim().to_string();
    if delivery_id.is_empty()
        || delivery_id.len() > 200
        || delivery_id.chars().any(char::is_control)
    {
        return Err(AppError::BadRequest(
            "deliveryId must be 1..=200 non-control characters".to_string(),
        ));
    }
    DateTime::parse_from_rfc3339(&envelope.received_at)
        .map_err(|_| AppError::BadRequest("receivedAt must be valid RFC3339".to_string()))?;
    let body_sha256 = envelope.body_sha256.trim().to_ascii_lowercase();
    if body_sha256.len() != 64 || !body_sha256.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(AppError::BadRequest(
            "bodySha256 must be a 64-character hex digest".to_string(),
        ));
    }
    let payload_json = serde_json::to_string(&envelope.body)
        .map_err(|err| AppError::Internal(format!("serialize webhook body failed: {err}")))?;
    let received_at = envelope.received_at;

    let inserted = state
        .write({
            let provider = provider.clone();
            let delivery_id = delivery_id.clone();
            move |conn| {
                repo::record_delivery(
                    conn,
                    &provider,
                    &delivery_id,
                    &body_sha256,
                    &payload_json,
                    &received_at,
                )
            }
        })
        .await?;

    Ok(WebhookReceipt {
        provider,
        delivery_id,
        duplicate: !inserted,
    })
}
