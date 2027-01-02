use crate::error::AppError;
use crate::features::tasks::items_repo::MAX_LIVE_ITEMS;
use everything_domain::{parse_hhmm, parse_iso_date};
use std::collections::HashSet;
use uuid::Uuid;

#[derive(Debug)]
pub struct NewItemInput {
    pub id: String,
    pub title: String,
}

pub(super) fn validate_item_title(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim().to_string();
    let len = trimmed.chars().count();
    if len == 0 || len > 200 {
        return Err(AppError::BadRequest(
            "item title must be 1..=200 characters".to_string(),
        ));
    }
    Ok(trimmed)
}

pub(super) fn validate_uuid(raw: &str, field: &str) -> Result<String, AppError> {
    Uuid::parse_str(raw.trim())
        .map(|u| u.to_string())
        .map_err(|_| AppError::BadRequest(format!("{field} must be a valid UUID")))
}

pub(super) fn validate_date_opt(
    raw: Option<String>,
    field: &str,
) -> Result<Option<String>, AppError> {
    match raw {
        Some(value) => {
            let trimmed = value.trim();
            if trimmed.is_empty() {
                return Err(AppError::BadRequest(format!("{field} cannot be empty")));
            }
            parse_iso_date(trimmed)
                .map_err(|msg| AppError::BadRequest(format!("{field}: {msg}")))?;
            Ok(Some(trimmed.to_string()))
        }
        None => Ok(None),
    }
}

pub(super) fn validate_time_opt(raw: Option<String>) -> Result<Option<String>, AppError> {
    match raw {
        Some(value) => {
            let trimmed = parse_hhmm(&value)
                .map_err(|msg| AppError::BadRequest(format!("plannedTime: {msg}")))?;
            Ok(Some(trimmed))
        }
        None => Ok(None),
    }
}

pub(super) fn validate_new_items(
    items: Vec<NewItemInput>,
) -> Result<Vec<(String, String)>, AppError> {
    let max_items = usize::try_from(MAX_LIVE_ITEMS).unwrap_or(200);
    if items.len() > max_items {
        return Err(AppError::BadRequest(format!(
            "at most {MAX_LIVE_ITEMS} items allowed per task"
        )));
    }
    let mut seen = HashSet::with_capacity(items.len());
    let mut out = Vec::with_capacity(items.len());
    for item in items {
        let id = validate_uuid(&item.id, "item id")?;
        if !seen.insert(id.clone()) {
            return Err(AppError::BadRequest(
                "duplicate item id in request".to_string(),
            ));
        }
        let title = validate_item_title(&item.title)?;
        out.push((id, title));
    }
    Ok(out)
}
