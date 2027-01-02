use crate::error::AppError;
use crate::features::contacts::dto::PutMeetingBody;
use crate::features::contacts::meeting_service;
use crate::features::contacts::routes::parse_json;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, State};
use axum::http::StatusCode;
use axum::routing::put;
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new().route(
        "/contacts/{id}/meetings/{meetingId}",
        put(put_meeting).delete(delete_meeting),
    )
}

async fn put_meeting(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((id, meeting_id)): Path<(String, String)>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutMeetingBody = parse_json(&body)?;
    let meeting = meeting_service::put_meeting(&state, &id, &meeting_id, payload).await?;
    Ok(Json(json!({ "meeting": meeting })))
}

async fn delete_meeting(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path((id, meeting_id)): Path<(String, String)>,
) -> Result<StatusCode, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    meeting_service::delete_meeting(&state, &id, &meeting_id).await?;
    Ok(StatusCode::NO_CONTENT)
}
