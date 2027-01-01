use crate::app::GatewayState;
use crate::forward::ForwardEnvelope;
use axum::Json;
use axum::http::{HeaderMap, StatusCode};
use axum::response::{IntoResponse, Response};
use chrono::Utc;
use serde::Deserialize;
use serde_json::{Value, json};

const MAX_DELIVERY_ID_LEN: usize = 128;

#[derive(Debug, Deserialize)]
pub struct MetaChallengeQuery {
    #[serde(rename = "hub.mode")]
    pub mode: Option<String>,
    #[serde(rename = "hub.verify_token")]
    pub verify_token: Option<String>,
    #[serde(rename = "hub.challenge")]
    pub challenge: Option<String>,
}

pub async fn dedupe_and_forward(
    state: &GatewayState,
    provider: &str,
    delivery_id: &str,
    body_sha256: &str,
    body: Value,
) -> Response {
    let now = Utc::now();
    match state
        .dedupe
        .record_delivery(provider, delivery_id, now.timestamp())
    {
        Ok(true) => {}
        Ok(false) => return ok_duplicate(),
        Err(_) => return err_json(StatusCode::INTERNAL_SERVER_ERROR, "dedupe_error"),
    }
    let env = make_envelope(provider, delivery_id, now, body_sha256, body);
    if state.forwarder.forward(&env).await.is_err() {
        if state.dedupe.remove_delivery(provider, delivery_id).is_err() {
            eprintln!("failed to release dedupe provider={provider} delivery_id={delivery_id}");
        }
        return err_json(StatusCode::BAD_GATEWAY, "forward_failed");
    }
    ok_accepted()
}

pub fn make_envelope(
    provider: &str,
    delivery_id: &str,
    now: chrono::DateTime<Utc>,
    sha: &str,
    body: Value,
) -> ForwardEnvelope {
    ForwardEnvelope {
        provider: provider.to_string(),
        delivery_id: delivery_id.to_string(),
        received_at: now.to_rfc3339(),
        body_sha256: sha.to_string(),
        body,
    }
}

pub fn header_str<'a>(headers: &'a HeaderMap, name: &str) -> Option<&'a str> {
    headers.get(name).and_then(|v| v.to_str().ok())
}

pub fn header_delivery_id(headers: &HeaderMap, name: &str) -> Option<String> {
    let val = header_str(headers, name)?;
    (!val.is_empty()
        && val.len() <= MAX_DELIVERY_ID_LEN
        && val.bytes().all(|b| b.is_ascii_graphic()))
    .then(|| val.to_string())
}

pub fn parse_json(raw_body: &[u8]) -> Result<Value, Response> {
    serde_json::from_slice(raw_body).map_err(|_| err_json(StatusCode::BAD_REQUEST, "invalid_json"))
}

pub fn ok_accepted() -> Response {
    (StatusCode::OK, Json(json!({ "ok": true }))).into_response()
}

pub fn ok_duplicate() -> Response {
    (
        StatusCode::OK,
        Json(json!({ "ok": true, "duplicate": true })),
    )
        .into_response()
}

pub fn err_json(status: StatusCode, code: &'static str) -> Response {
    (status, Json(json!({ "error": code }))).into_response()
}
