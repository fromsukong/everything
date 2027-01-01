use crate::app::GatewayState;
use crate::dedupe::GoogleSeqOutcome;
pub use crate::http_util::MetaChallengeQuery;
use crate::http_util::{
    dedupe_and_forward, err_json, header_delivery_id, header_str, make_envelope, ok_accepted,
    ok_duplicate, parse_json,
};
use crate::verify;
use axum::Json;
use axum::body::Bytes;
use axum::extract::{Query, State};
use axum::http::{HeaderMap, StatusCode, header};
use axum::response::{IntoResponse, Response};
use chrono::Utc;
use serde_json::{Value, json};

pub async fn health() -> Json<Value> {
    Json(json!({ "ok": true, "service": "webhook-gateway" }))
}

pub async fn not_found() -> Response {
    err_json(StatusCode::NOT_FOUND, "not_found")
}

pub async fn google_calendar(
    State(state): State<GatewayState>,
    headers: HeaderMap,
    raw_body: Bytes,
) -> Response {
    let Some(expected) = state.config.google_channel_token.as_deref() else {
        return not_found().await;
    };
    let channel_id = header_str(&headers, "x-goog-channel-id");
    let Ok(msg_num) = verify::verify_google_channel(
        expected,
        &state.config.google_channel_ids,
        channel_id,
        header_str(&headers, "x-goog-channel-token"),
        header_str(&headers, "x-goog-message-number"),
    ) else {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    };
    let Some(channel_id) = channel_id else {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    };
    let body = if raw_body.iter().all(u8::is_ascii_whitespace) {
        json!({
            "channelId": channel_id,
            "messageNumber": msg_num,
            "resourceState": header_str(&headers, "x-goog-resource-state"),
            "resourceId": header_str(&headers, "x-goog-resource-id"),
        })
    } else {
        match parse_json(&raw_body) {
            Ok(v) => v,
            Err(resp) => return resp,
        }
    };
    let delivery_id = format!("{channel_id}:{msg_num}");
    let now = Utc::now();
    let prev =
        match state
            .dedupe
            .record_google_message(channel_id, msg_num, &delivery_id, now.timestamp())
        {
            Ok(GoogleSeqOutcome::Accepted { previous_msg_num }) => previous_msg_num,
            Ok(GoogleSeqOutcome::Stale | GoogleSeqOutcome::Duplicate) => return ok_duplicate(),
            Err(_) => return err_json(StatusCode::INTERNAL_SERVER_ERROR, "dedupe_error"),
        };
    let env = make_envelope(
        "google-calendar",
        &delivery_id,
        now,
        &verify::sha256_hex(&raw_body),
        body,
    );
    if state.forwarder.forward(&env).await.is_err() {
        if state
            .dedupe
            .release_google_message(channel_id, msg_num, prev, &delivery_id)
            .is_err()
        {
            eprintln!(
                "failed to release dedupe provider=google-calendar delivery_id={delivery_id}"
            );
        }
        return err_json(StatusCode::BAD_GATEWAY, "forward_failed");
    }
    ok_accepted()
}

pub async fn github(
    State(state): State<GatewayState>,
    headers: HeaderMap,
    raw_body: Bytes,
) -> Response {
    let Some(secret) = state.config.github_webhook_secret.as_deref() else {
        return not_found().await;
    };
    if verify::verify_github(
        secret,
        &raw_body,
        header_str(&headers, "x-hub-signature-256"),
    )
    .is_err()
    {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    }
    let body = match parse_json(&raw_body) {
        Ok(v) => v,
        Err(r) => return r,
    };
    let body_sha = verify::sha256_hex(&raw_body);
    let delivery_id =
        header_delivery_id(&headers, "x-github-delivery").unwrap_or_else(|| body_sha.clone());
    dedupe_and_forward(&state, "github", &delivery_id, &body_sha, body).await
}

pub async fn line(
    State(state): State<GatewayState>,
    headers: HeaderMap,
    raw_body: Bytes,
) -> Response {
    let Some(secret) = state.config.line_channel_secret.as_deref() else {
        return not_found().await;
    };
    if verify::verify_line(secret, &raw_body, header_str(&headers, "x-line-signature")).is_err() {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    }
    let body = match parse_json(&raw_body) {
        Ok(v) => v,
        Err(r) => return r,
    };
    if body
        .get("events")
        .and_then(Value::as_array)
        .is_some_and(Vec::is_empty)
    {
        return ok_accepted();
    }
    let body_sha = verify::sha256_hex(&raw_body);
    let delivery_id =
        header_delivery_id(&headers, "x-line-delivery-id").unwrap_or_else(|| body_sha.clone());
    dedupe_and_forward(&state, "line", &delivery_id, &body_sha, body).await
}

pub async fn meta_verify(
    State(state): State<GatewayState>,
    Query(query): Query<MetaChallengeQuery>,
) -> Response {
    let Some(expected) = state.config.meta_verify_token.as_deref() else {
        return not_found().await;
    };
    match verify::verify_meta_challenge(
        expected,
        query.mode.as_deref(),
        query.verify_token.as_deref(),
        query.challenge.as_deref(),
    ) {
        Ok(challenge) => (
            StatusCode::OK,
            [(header::CONTENT_TYPE, "text/plain; charset=utf-8")],
            challenge.to_string(),
        )
            .into_response(),
        Err(_) => err_json(StatusCode::FORBIDDEN, "forbidden"),
    }
}

pub async fn meta_event(
    State(state): State<GatewayState>,
    headers: HeaderMap,
    raw_body: Bytes,
) -> Response {
    let Some(secret) = state.config.meta_app_secret.as_deref() else {
        return not_found().await;
    };
    if verify::verify_meta(
        secret,
        &raw_body,
        header_str(&headers, "x-hub-signature-256"),
    )
    .is_err()
    {
        return err_json(StatusCode::UNAUTHORIZED, "unauthorized");
    }
    let body = match parse_json(&raw_body) {
        Ok(v) => v,
        Err(r) => return r,
    };
    let body_sha = verify::sha256_hex(&raw_body);
    dedupe_and_forward(&state, "meta", &body_sha, &body_sha, body).await
}
