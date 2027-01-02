use crate::error::AppError;
use crate::features::money::dto::{
    NotificationsQuery, PostNotificationsBody, PostStatementBody, StatementsQuery, SummaryQuery,
    TransactionsQuery,
};
use crate::features::money::ledger_service;
use crate::features::money::service::{self, NewNotificationInput, NewStatementInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::body::Bytes;
use axum::extract::{DefaultBodyLimit, Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::TokenScope;
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

/// Allows up to 800k UTF-8 characters (up to 4 bytes/char) plus JSON metadata and escaping.
const STATEMENT_MAX_BODY_BYTES: usize = 6 * 1024 * 1024;

pub fn router() -> Router<AppState> {
    let post_statement_route =
        post(post_statement).layer(DefaultBodyLimit::max(STATEMENT_MAX_BODY_BYTES));
    Router::new()
        .route(
            "/money/notifications",
            get(list_notifications).post(post_notifications),
        )
        .route(
            "/money/statements",
            get(list_statements).merge(post_statement_route),
        )
        .route("/money/statements/{id}", get(get_statement))
        .route("/money/reparse", post(reparse))
        .route("/money/transactions", get(list_transactions))
        .route("/money/summary", get(summary))
        .merge(super::month_routes::router())
        .merge(super::contacts_routes::router())
        .merge(super::holdings_routes::router())
}

pub(super) fn parse_json<T: DeserializeOwned>(body: &Bytes) -> Result<T, AppError> {
    // Avoid axum::Json error messages that could echo sensitive notification/statement content.
    serde_json::from_slice(body).map_err(|_| AppError::BadRequest("invalid JSON body".to_string()))
}

async fn post_notifications(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PostNotificationsBody = parse_json(&body)?;
    let items = payload
        .items
        .into_iter()
        .map(|item| NewNotificationInput {
            external_id: item.external_id,
            package: item.package,
            posted_at: item.posted_at,
            title: item.title,
            text: item.text,
        })
        .collect();
    let (accepted, duplicates) =
        service::ingest_notifications(&state, &token, &payload.device_id, items).await?;
    Ok(Json(json!({
        "accepted": accepted,
        "duplicates": duplicates,
    })))
}

async fn list_notifications(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<NotificationsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let notifications =
        service::list_notifications(&state, query.since.as_deref(), query.limit).await?;
    Ok(Json(json!({ "notifications": notifications })))
}

async fn post_statement(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    body: Bytes,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let payload: PostStatementBody = parse_json(&body)?;
    let (statement, created) = service::ingest_statement(
        &state,
        &token,
        NewStatementInput {
            device_id: payload.device_id,
            sha256: payload.sha256,
            filename: payload.filename,
            source_package: payload.source_package,
            page_count: payload.page_count,
            text: payload.text,
        },
    )
    .await?;
    let status = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((status, Json(json!({ "statement": statement }))))
}

async fn list_statements(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<StatementsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let statements = service::list_statements(&state, query.limit).await?;
    Ok(Json(json!({ "statements": statements })))
}

async fn get_statement(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let statement = service::get_statement(&state, &id).await?;
    Ok(Json(json!({ "statement": statement })))
}

async fn reparse(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let result = ledger_service::reparse_statements(&state).await?;
    let payload = serde_json::to_value(result)
        .map_err(|err| AppError::Internal(format!("serialize reparse result failed: {err}")))?;
    Ok(Json(payload))
}

async fn list_transactions(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<TransactionsQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let transactions = ledger_service::list_transactions(
        &state,
        query.from.as_deref(),
        query.to.as_deref(),
        query.limit,
    )
    .await?;
    Ok(Json(json!({ "transactions": transactions })))
}

async fn summary(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<SummaryQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    let data = ledger_service::get_summary(&state, query.months).await?;
    let payload = serde_json::to_value(data)
        .map_err(|err| AppError::Internal(format!("serialize money summary failed: {err}")))?;
    Ok(Json(payload))
}
