use crate::error::AppError;
use crate::features::habits::service::{self, DEFAULT_DAYS};
use crate::features::habits::validate::parse_put_body;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::Deserialize;
use serde_json::{Value, json};

#[derive(Debug, Deserialize)]
struct HabitsQuery {
    days: Option<usize>,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/habits", get(list))
        .route("/habits/{id}", put(upsert).delete(remove))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<HabitsQuery>,
) -> Result<Json<Value>, AppError> {
    let days = query.days.unwrap_or(DEFAULT_DAYS);
    let habits = service::list_habits(&state, &token, days).await?;
    Ok(Json(json!({ "habits": habits })))
}

async fn upsert(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<(StatusCode, Json<Value>), AppError> {
    // Check scope before parsing body; parse manually so errors never echo names or tag IDs.
    token.require_scope(TokenScope::WriteHealth, "write:health")?;
    let input = parse_put_body(&id, &body)?;
    let (habit, created) = service::put_habit(&state, &token, input).await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "habit": habit }))))
}

async fn remove(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<StatusCode, AppError> {
    service::delete_habit(&state, &token, &id).await?;
    Ok(StatusCode::NO_CONTENT)
}
