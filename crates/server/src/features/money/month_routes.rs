use crate::error::AppError;
use crate::features::money::month_dto::{
    MonthQuery, PutBudgetBody, PutRuleBody, PutTxOverrideBody,
};
use crate::features::money::month_service;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{Extension, Path, Query, State};
use axum::routing::{get, put};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/money/month", get(get_month))
        .route("/money/budgets/{space}", put(put_budget))
        .route("/money/rules", put(put_rule))
        .route("/money/transactions/{id}", put(put_tx_override))
}

fn parse_json<T: DeserializeOwned>(body: &Bytes) -> Result<T, AppError> {
    // Avoid axum::Json error messages that could echo sensitive payee/amount content.
    serde_json::from_slice(body).map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))
}

async fn get_month(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<MonthQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let view =
        month_service::get_month(&state, query.month.as_deref(), query.space.as_deref()).await?;
    let payload = serde_json::to_value(view)
        .map_err(|err| AppError::Internal(format!("serialize money month failed: {err}")))?;
    Ok(Json(payload))
}

async fn put_budget(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(space): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutBudgetBody = parse_json(&body)?;
    let (saved_space, budget_satang) =
        month_service::set_budget(&state, &space, payload.amount_satang).await?;
    Ok(Json(json!({
        "space": saved_space,
        "budgetSatang": budget_satang,
    })))
}

async fn put_rule(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutRuleBody = parse_json(&body)?;
    let (space, treatment) = month_service::set_payee_rule(
        &state,
        &payload.payee,
        payload.space.as_deref(),
        &payload.treatment,
    )
    .await?;
    Ok(Json(json!({
        "ok": true,
        "space": space,
        "treatment": treatment.as_str(),
    })))
}

async fn put_tx_override(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PutTxOverrideBody = parse_json(&body)?;
    let (saved_id, space, treatment) = month_service::set_tx_override(
        &state,
        &id,
        payload.space.as_deref(),
        payload.treatment.as_deref(),
    )
    .await?;
    Ok(Json(json!({
        "id": saved_id,
        "space": space,
        "treatment": treatment.map(|t| t.as_str()),
    })))
}
