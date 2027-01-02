use crate::error::AppError;
use everything_domain::BlockRepeatRule;
use std::collections::HashSet;

#[derive(Debug)]
pub struct CreateBlockInput {
    pub id: String,
    pub title: String,
    pub task_id: Option<String>,
    pub para_item_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub repeat: Option<BlockRepeatRule>,
    pub contact_ids: Option<Vec<String>>,
}

#[derive(Debug)]
pub struct PatchBlockInput {
    pub title: Option<String>,
    pub task_id: Option<Option<String>>,
    pub para_item_id: Option<Option<String>>,
    pub start_iso: Option<String>,
    pub end_iso: Option<String>,
    pub repeat: Option<Option<BlockRepeatRule>>,
    pub contact_ids: Option<Option<Vec<String>>>,
}

pub(super) fn validate_id(raw: &str, field: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    if trimmed.is_empty()
        || trimmed.len() > 128
        || trimmed.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..=128 non-whitespace characters"
        )));
    }
    Ok(trimmed.to_string())
}

pub(super) fn validate_opt_id(
    raw: Option<String>,
    field: &str,
) -> Result<Option<String>, AppError> {
    raw.map(|v| validate_id(&v, field)).transpose()
}

pub(super) fn validate_title(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim().to_string();
    let len = trimmed.chars().count();
    if len == 0 || len > 200 {
        return Err(AppError::BadRequest(
            "title must be 1..=200 characters".to_string(),
        ));
    }
    Ok(trimmed)
}

const MAX_BLOCK_PEOPLE: usize = 20;

pub(super) fn validate_contact_ids(raw: &[String]) -> Result<Vec<String>, AppError> {
    if raw.len() > MAX_BLOCK_PEOPLE {
        return Err(AppError::BadRequest(format!(
            "contactIds must contain at most {MAX_BLOCK_PEOPLE} entries"
        )));
    }
    let mut seen = HashSet::with_capacity(raw.len());
    let mut out = Vec::with_capacity(raw.len());
    for raw_id in raw {
        let trimmed = raw_id.trim();
        let count = trimmed.chars().count();
        if count == 0 || count > 200 || trimmed.chars().any(char::is_control) {
            return Err(AppError::BadRequest("contactId is invalid".to_string()));
        }
        if seen.insert(trimmed.to_string()) {
            out.push(trimmed.to_string());
        }
    }
    Ok(out)
}
