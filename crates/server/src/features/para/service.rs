use crate::error::AppError;
use crate::features::para::repo::{self, UpsertParaRow};
use crate::state::AppState;
use chrono::Utc;
use everything_domain::{ParaItem, ParaStatus, ParaType, parse_hex_color, parse_iso_date};
use uuid::Uuid;

#[derive(Debug)]
pub struct UpsertParaInput {
    pub id: Option<String>,
    pub slug: String,
    pub title: String,
    pub r#type: ParaType,
    pub status: Option<ParaStatus>,
    pub parent_id: Option<String>,
    pub role: Option<String>,
    pub drive_folder_id: Option<String>,
    pub github_repos: Option<Vec<String>>,
    pub obsidian_path: Option<String>,
    pub review_cadence_days: Option<i64>,
    pub last_activity_at: Option<String>,
    pub start_date: Option<Option<String>>,
    pub target_date: Option<Option<String>>,
    pub color: Option<Option<String>>,
}

fn normalize_color_patch(raw: Option<Option<String>>) -> Result<Option<Option<String>>, AppError> {
    match raw {
        None => Ok(None),
        Some(None) => Ok(Some(None)),
        Some(Some(value)) => {
            if value.trim().is_empty() {
                Ok(Some(None))
            } else {
                parse_hex_color(&value)
                    .map(|c| Some(Some(c)))
                    .map_err(AppError::BadRequest)
            }
        }
    }
}

fn normalize_date_patch(
    raw: Option<Option<String>>,
    field: &str,
) -> Result<Option<Option<String>>, AppError> {
    match raw {
        None => Ok(None),
        Some(None) => Ok(Some(None)),
        Some(Some(value)) => {
            let parsed = parse_iso_date(&value)
                .map_err(|msg| AppError::BadRequest(format!("{field}: {msg}")))?;
            Ok(Some(Some(parsed.format("%Y-%m-%d").to_string())))
        }
    }
}

pub async fn list_items(state: &AppState, limit: i64) -> Result<Vec<ParaItem>, AppError> {
    let clamped = limit.clamp(1, 250);
    state.read(move |conn| repo::list(conn, clamped)).await
}

pub async fn get_item(state: &AppState, id: &str) -> Result<ParaItem, AppError> {
    let id = id.to_string();
    let item = state
        .read({
            let id = id.clone();
            move |conn| repo::get_by_id(conn, &id)
        })
        .await?;
    item.ok_or_else(|| AppError::NotFound(format!("para item {id}")))
}

pub async fn upsert_item(
    state: &AppState,
    input: UpsertParaInput,
) -> Result<(ParaItem, bool), AppError> {
    let slug = input.slug.trim().to_string();
    if slug.is_empty()
        || slug.len() > 120
        || !slug
            .chars()
            .all(|c| c.is_ascii_alphanumeric() || c == '-' || c == '_')
    {
        return Err(AppError::BadRequest(
            "slug must be 1..=120 ASCII alphanumeric, '-', or '_' characters".to_string(),
        ));
    }
    let title = input.title.trim().to_string();
    let title_len = title.chars().count();
    if title_len == 0 || title_len > 200 {
        return Err(AppError::BadRequest(
            "title must be 1..=200 characters".to_string(),
        ));
    }
    if let Some(days) = input.review_cadence_days
        && !(1..=3650).contains(&days)
    {
        return Err(AppError::BadRequest(
            "reviewCadenceDays must be between 1 and 3650".to_string(),
        ));
    }
    let explicit_id = match input.id {
        Some(raw) => {
            let trimmed = raw.trim().to_string();
            if trimmed.is_empty() || trimmed.len() > 128 {
                return Err(AppError::BadRequest("invalid para item id".to_string()));
            }
            Some(trimmed)
        }
        None => None,
    };
    let start_date = normalize_date_patch(input.start_date, "startDate")?;
    let target_date = normalize_date_patch(input.target_date, "targetDate")?;
    let color = normalize_color_patch(input.color)?;
    let generated_id = Uuid::new_v4().to_string();
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| {
            let row = UpsertParaRow {
                id: explicit_id.as_deref().unwrap_or(&generated_id),
                match_by_slug: explicit_id.is_none(),
                slug: &slug,
                title: &title,
                r#type: input.r#type,
                status: input.status,
                parent_id: input.parent_id.as_deref(),
                role: input.role.as_deref(),
                drive_folder_id: input.drive_folder_id.as_deref(),
                github_repos: input.github_repos.as_deref(),
                obsidian_path: input.obsidian_path.as_deref(),
                review_cadence_days: input.review_cadence_days,
                last_activity_at: input.last_activity_at.as_deref(),
                start_date: start_date.as_ref().map(Option::as_deref),
                target_date: target_date.as_ref().map(Option::as_deref),
                color: color.as_ref().map(Option::as_deref),
            };
            repo::upsert(conn, &row, &now_iso)
        })
        .await
}

pub async fn archive_item(state: &AppState, id: &str) -> Result<(), AppError> {
    let id = id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let changed = state
        .write({
            let id = id.clone();
            move |conn| repo::archive(conn, &id, &now_iso)
        })
        .await?;
    if changed == 0 {
        return Err(AppError::NotFound(format!("para item {id}")));
    }
    Ok(())
}

pub async fn review_item(state: &AppState, id: &str) -> Result<String, AppError> {
    let id = id.to_string();
    let now_iso = Utc::now().to_rfc3339();
    let changed = state
        .write({
            let id = id.clone();
            let now_iso = now_iso.clone();
            move |conn| repo::mark_reviewed(conn, &id, &now_iso)
        })
        .await?;
    if changed == 0 {
        return Err(AppError::NotFound(format!("para item {id}")));
    }
    Ok(now_iso)
}
