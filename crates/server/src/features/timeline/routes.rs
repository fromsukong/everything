use crate::error::AppError;
use crate::features::timeline::service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Query, State};
use axum::routing::get;
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Debug, Deserialize)]
struct TimelineQuery {
    date: String,
}

pub fn router() -> Router<AppState> {
    Router::new().route("/activity/timeline", get(timeline))
}

async fn timeline(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<TimelineQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadActivity, "read:activity")?;
    // Plans and sleep are only shown to a token that may read them on their own routes.
    let sources = service::Sources {
        plan: token
            .require_scope(TokenScope::ReadCalendar, "read:calendar")
            .is_ok(),
        sleep: token
            .require_scope(TokenScope::ReadHealth, "read:health")
            .is_ok(),
    };
    let blocks = service::day_timeline(&state, &query.date, sources).await?;
    Ok(Json(json!({ "blocks": blocks })))
}
