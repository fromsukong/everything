use crate::error::AppError;
use everything_domain::BlockRepeatRule;

#[derive(Debug)]
pub struct CreateBlockInput {
    pub id: String,
    pub title: String,
    pub task_id: Option<String>,
    pub para_item_id: Option<String>,
    pub start_iso: String,
    pub end_iso: String,
    pub repeat: Option<BlockRepeatRule>,
}

#[derive(Debug)]
pub struct PatchBlockInput {
    pub title: Option<String>,
    pub task_id: Option<Option<String>>,
    pub para_item_id: Option<Option<String>>,
    pub start_iso: Option<String>,
    pub end_iso: Option<String>,
    pub repeat: Option<Option<BlockRepeatRule>>,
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
