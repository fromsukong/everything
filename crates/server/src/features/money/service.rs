use crate::error::AppError;
pub use crate::features::money::dto::{NewNotificationInput, NewStatementInput};
use crate::features::money::repo;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, SecondsFormat, Utc};
use everything_domain::{
    MoneyNotification, MoneyStatement, MoneyStatementMeta, MoneySummary, TokenScope,
};
use uuid::Uuid;

const MAX_BATCH_ITEMS: usize = 100;
const MAX_DEVICE_ID_CHARS: usize = 128;
const MAX_EXTERNAL_ID_CHARS: usize = 200;
const MAX_PACKAGE_CHARS: usize = 200;
const MAX_NOTIF_TITLE_CHARS: usize = 500;
const MAX_NOTIF_TEXT_CHARS: usize = 4_000;
const MAX_FILENAME_CHARS: usize = 255;
const MAX_PAGE_COUNT: i64 = 10_000;
const MAX_STATEMENT_TEXT_CHARS: usize = 800_000;
const DEFAULT_LIST_LIMIT: i64 = 100;
const MAX_LIST_LIMIT: i64 = 500;

fn validate_label(raw: &str, field: &str, max_chars: usize) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let count = trimmed.chars().count();
    if count == 0 || count > max_chars || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "{field} must be 1..={max_chars} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

fn validate_text(raw: String, field: &str, max_chars: usize) -> Result<String, AppError> {
    if raw.chars().count() > max_chars || raw.contains('\0') {
        return Err(AppError::BadRequest(format!(
            "{field} must be at most {max_chars} characters without NUL bytes"
        )));
    }
    Ok(raw)
}

fn parse_utc_millis(raw: &str, field: &str) -> Result<String, AppError> {
    let dt = DateTime::parse_from_rfc3339(raw.trim())
        .map(|d| d.with_timezone(&Utc))
        .map_err(|_| AppError::BadRequest(format!("{field} must be valid RFC3339")))?;
    Ok(dt.to_rfc3339_opts(SecondsFormat::Millis, true))
}

fn validate_sha256(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    if trimmed.len() != 64 || !trimmed.bytes().all(|b| b.is_ascii_hexdigit()) {
        return Err(AppError::BadRequest(
            "sha256 must be 64 hex characters".to_string(),
        ));
    }
    Ok(trimmed.to_ascii_lowercase())
}

pub async fn ingest_notifications(
    state: &AppState,
    token: &VerifiedToken,
    device_id: &str,
    items: Vec<NewNotificationInput>,
) -> Result<(usize, usize), AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let device_id = validate_label(device_id, "deviceId", MAX_DEVICE_ID_CHARS)?;
    token.require_bound_device(&device_id)?;
    if items.is_empty() || items.len() > MAX_BATCH_ITEMS {
        return Err(AppError::BadRequest(format!(
            "items must contain 1..={MAX_BATCH_ITEMS} entries"
        )));
    }
    let received_at = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    let mut records = Vec::with_capacity(items.len());
    for item in items {
        let external_id = validate_label(&item.external_id, "externalId", MAX_EXTERNAL_ID_CHARS)?;
        let package = validate_label(&item.package, "package", MAX_PACKAGE_CHARS)?;
        let posted_at = parse_utc_millis(&item.posted_at, "postedAt")?;
        let title = validate_text(item.title, "title", MAX_NOTIF_TITLE_CHARS)?;
        let text = validate_text(item.text, "text", MAX_NOTIF_TEXT_CHARS)?;
        records.push(MoneyNotification {
            id: Uuid::new_v4().to_string(),
            device_id: device_id.clone(),
            external_id,
            package,
            posted_at,
            title,
            text,
            received_at: received_at.clone(),
        });
    }
    state
        .write(move |conn| repo::insert_notifications(conn, &records))
        .await
}

pub async fn list_notifications(
    state: &AppState,
    since: Option<&str>,
    limit: Option<i64>,
) -> Result<Vec<MoneyNotification>, AppError> {
    let since_iso = match since.map(str::trim).filter(|s| !s.is_empty()) {
        Some(raw) => Some(parse_utc_millis(raw, "since")?),
        None => None,
    };
    let clamped = limit.unwrap_or(DEFAULT_LIST_LIMIT).clamp(1, MAX_LIST_LIMIT);
    state
        .read(move |conn| repo::list_notifications(conn, since_iso.as_deref(), clamped))
        .await
}

pub async fn ingest_statement(
    state: &AppState,
    token: &VerifiedToken,
    input: NewStatementInput,
) -> Result<(MoneyStatementMeta, bool), AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")?;
    let device_id = validate_label(&input.device_id, "deviceId", MAX_DEVICE_ID_CHARS)?;
    token.require_bound_device(&device_id)?;
    let sha256 = validate_sha256(&input.sha256)?;
    let filename = validate_label(&input.filename, "filename", MAX_FILENAME_CHARS)?;
    let source_package = input
        .source_package
        .map(|raw| validate_label(&raw, "sourcePackage", MAX_PACKAGE_CHARS))
        .transpose()?;
    if !(1..=MAX_PAGE_COUNT).contains(&input.page_count) {
        return Err(AppError::BadRequest(format!(
            "pageCount must be within 1..={MAX_PAGE_COUNT}"
        )));
    }
    let text = validate_text(input.text, "text", MAX_STATEMENT_TEXT_CHARS)?;
    let record = MoneyStatement {
        id: Uuid::new_v4().to_string(),
        sha256,
        filename,
        source_package,
        page_count: input.page_count,
        received_at: Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true),
        text,
    };
    state
        .write(move |conn| repo::insert_statement(conn, &record))
        .await
}

pub async fn list_statements(
    state: &AppState,
    limit: Option<i64>,
) -> Result<Vec<MoneyStatementMeta>, AppError> {
    let clamped = limit.unwrap_or(DEFAULT_LIST_LIMIT).clamp(1, MAX_LIST_LIMIT);
    state
        .read(move |conn| repo::list_statements(conn, clamped))
        .await
}

pub async fn get_statement(state: &AppState, id: &str) -> Result<MoneyStatement, AppError> {
    let id = validate_label(id, "id", MAX_EXTERNAL_ID_CHARS)?;
    state
        .read(move |conn| repo::get_statement(conn, &id))
        .await?
        .ok_or_else(|| AppError::NotFound("statement not found".to_string()))
}

pub async fn get_summary(state: &AppState) -> Result<MoneySummary, AppError> {
    state.read(repo::get_summary).await
}
