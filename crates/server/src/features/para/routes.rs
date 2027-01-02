use crate::error::AppError;
use crate::features::para::image_routes;
use crate::features::para::service::{self, UpsertParaInput};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use axum::extract::{Extension, Path, Query, State};
use axum::http::StatusCode;
use axum::routing::{get, post};
use axum::{Json, Router};
use everything_domain::{ParaStatus, ParaType, TokenScope};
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
    limit: Option<i64>,
}

#[derive(Debug, Deserialize)]
#[serde(rename_all = "camelCase")]
struct UpsertBody {
    id: Option<String>,
    slug: String,
    title: String,
    r#type: ParaType,
    status: Option<ParaStatus>,
    parent_id: Option<String>,
    role: Option<String>,
    drive_folder_id: Option<String>,
    github_repos: Option<Vec<String>>,
    obsidian_path: Option<String>,
    review_cadence_days: Option<i64>,
    last_activity_at: Option<String>,
    #[serde(default, deserialize_with = "double_option")]
    start_date: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    target_date: Option<Option<String>>,
    #[serde(default, deserialize_with = "double_option")]
    color: Option<Option<String>>,
}

pub fn router() -> Router<AppState> {
    Router::new()
        .route("/para", get(list).post(upsert))
        .route("/para/{id}", get(get_one))
        .route("/para/{id}/archive", post(archive))
        .route("/para/{id}/review", post(review))
        .merge(image_routes::router())
}

async fn list(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Query(query): Query<ListQuery>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadPara, "read:para")?;
    let items = service::list_items(&state, query.limit.unwrap_or(100)).await?;
    Ok(Json(json!({ "items": items })))
}

async fn get_one(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::ReadPara, "read:para")?;
    let item = service::get_item(&state, &id).await?;
    Ok(Json(json!({ "item": item })))
}

async fn upsert(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Json(body): Json<UpsertBody>,
) -> Result<(StatusCode, Json<Value>), AppError> {
    token.require_scope(TokenScope::WritePara, "write:para")?;
    let (item, created) = service::upsert_item(
        &state,
        UpsertParaInput {
            id: body.id,
            slug: body.slug,
            title: body.title,
            r#type: body.r#type,
            status: body.status,
            parent_id: body.parent_id,
            role: body.role,
            drive_folder_id: body.drive_folder_id,
            github_repos: body.github_repos,
            obsidian_path: body.obsidian_path,
            review_cadence_days: body.review_cadence_days,
            last_activity_at: body.last_activity_at,
            start_date: body.start_date,
            target_date: body.target_date,
            color: body.color,
        },
    )
    .await?;
    let code = if created {
        StatusCode::CREATED
    } else {
        StatusCode::OK
    };
    Ok((code, Json(json!({ "item": item }))))
}

async fn archive(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePara, "write:para")?;
    service::archive_item(&state, &id).await?;
    Ok(Json(json!({ "id": id, "status": "archived" })))
}

async fn review(
    State(state): State<AppState>,
    Extension(token): Extension<VerifiedToken>,
    Path(id): Path<String>,
) -> Result<Json<Value>, AppError> {
    token.require_scope(TokenScope::WritePara, "write:para")?;
    let last_reviewed_at = service::review_item(&state, &id).await?;
    Ok(Json(
        json!({ "id": id, "lastReviewedAt": last_reviewed_at }),
    ))
}
