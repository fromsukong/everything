use crate::error::AppError;
use crate::features::blocks::service::{self, CreateBlockInput, PatchBlockInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, patch, post};
use axum::{Json, Router};
use everything_domain::{BlockRepeatRule, TokenScope};
use serde::{Deserialize, Deserializer};
use serde_json::{Value, json};

fn double_option<'de, T, D>(deserializer: D) -> Result<Option<Option<T>>, D::Error>
where
    T: Deserialize<'de>,
    D: Deserializer<'de>,
{
    Option::<T>::deserialize(deserializer).map(Some)
}

#[derive(Debug, Deserialize)]
struct ListQuery {
    from: String,
    to: String,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct CreateBody {
    id: String,
    title: String,
    task_id: Option<String>,
    para_item_id: Option<String>,
    start_iso: String,
    end_iso: String,
    repeat: Option<BlockRepeatRule>,
    contact_ids: Option<Vec<String>>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct PatchBody {
    title: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    task_id: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    para_item_id: Option<Option<String>>,
    start_iso: Option<String>,
    end_iso: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    repeat: Option<Option<BlockRepeatRule>>,
    #[serde(default, deserialize_with = "double_option")]
    contact_ids: Option<Option<Vec<String>>>,
}

#[derive(Debug, Deserialize)]
struct SkipBody {
    date: String,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/blocks", get(list).post(create))
        .route("/blocks/{id}", patch(patch_one))
        .route("/blocks/{id}/remove", post(remove))
        .route("/blocks/{id}/skip", post(skip))
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<ListQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadCalendar, "read:calendar")?;
    let blocks = service::list_blocks(&state, &query.from, &query.to).await?;
    Ok(Json(json!({ "blocks": blocks })))
}

async fn create(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<CreateBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let (block, created) = service::create_block(
        &state,
        CreateBlockInput {
            id: body.id,
            title: body.title,
            task_id: body.task_id,
            para_item_id: body.para_item_id,
            start_iso: body.start_iso,
            end_iso: body.end_iso,
            repeat: body.repeat,
            contact_ids: body.contact_ids,
        },
    )
    .await?;
    let status = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((status, Json(json!({ "block": block }))))
}

async fn patch_one(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<PatchBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let block = service::patch_block(
        &state,
        &id,
        PatchBlockInput {
            title: body.title,
            task_id: body.task_id,
            para_item_id: body.para_item_id,
            start_iso: body.start_iso,
            end_iso: body.end_iso,
            repeat: body.repeat,
            contact_ids: body.contact_ids,
        },
    )
    .await?;
    Ok(Json(json!({ "block": block })))
}

async fn remove(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let rev = service::remove_block(&state, &id).await?;
    Ok(Json(json!({ "id": id, "deleted": true, "rev": rev })))
}

async fn skip(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
    Json(body): Json<SkipBody>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")?;
    let date = service::skip_occurrence(&state, &id, &body.date).await?;
    Ok(Json(
        json!({ "blockId": id, "date": date, "skipped": true }),
    ))
}
