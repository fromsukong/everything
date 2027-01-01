use crate::features::mcp::service::{self, RpcOutcome};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, State};
use axum::http::StatusCode;
use axum::response::{IntoResponse, Response};
use axum::routing::post;
use axum::{Json, Router};
use serde_json::Value;

pub fn router() -> Router<AppState> {
    Router::new().route("/mcp", post(rpc))
}

async fn rpc(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<Value>,
) -> Response {
    match service::handle_rpc(&state, &token, &body).await {
        RpcOutcome::Notification => StatusCode::ACCEPTED.into_response(),
        RpcOutcome::Response(payload) => (StatusCode::OK, Json(payload)).into_response(),
    }
}
