use crate::error::AppError;
use crate::features::money::holdings_dto::PutHoldingBody;
use crate::features::money::holdings_repo;
use crate::state::AppState;
use chrono::{Datelike, NaiveDate, SecondsFormat, Utc};
use everything_domain::{
    Holding, HoldingsView, THB, format_quantity, parse_quantity, value_holdings,
};
use std::collections::HashMap;

const MAX_ID_CHARS: usize = 200;
const MAX_ASSET_CHARS: usize = 15;
const MAX_PLACE_CHARS: usize = 100;

// Validation messages name the field only: amounts and places are never echoed.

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

fn validate_asset(raw: &str) -> Result<String, AppError> {
    let code = raw.trim().to_ascii_uppercase();
    if code.is_empty()
        || code.len() > MAX_ASSET_CHARS
        || !code.bytes().all(|b| b.is_ascii_alphanumeric())
    {
        return Err(AppError::BadRequest(
            "asset must be a code of letters and digits, such as THB or BTC".to_string(),
        ));
    }
    Ok(code)
}

fn validate_quantity(raw: &str) -> Result<String, AppError> {
    parse_quantity(raw.trim())
        .map(format_quantity)
        .ok_or_else(|| {
            AppError::BadRequest(
                "quantity must be a non-negative decimal with at most 18 integer \
                 and 8 fraction digits"
                    .to_string(),
            )
        })
}

fn validate_as_of(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    NaiveDate::parse_from_str(s, "%Y-%m-%d")
        .ok()
        .filter(|date| s.len() == 10 && (2000..=2100).contains(&date.year()))
        .map(|_| s.to_string())
        .ok_or_else(|| AppError::BadRequest("asOf must be a date, YYYY-MM-DD".to_string()))
}

fn now_iso() -> String {
    Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true)
}

pub async fn list(state: &AppState) -> Result<HoldingsView, AppError> {
    let holdings = state.read(holdings_repo::list_active).await?;
    // The database lock is released by now; prices are read without it.
    let quotes = if holdings.iter().any(|h| h.asset != THB) {
        state.prices.quotes().await
    } else {
        HashMap::new()
    };
    Ok(value_holdings(holdings, &quotes))
}

pub async fn put(state: &AppState, id: &str, body: PutHoldingBody) -> Result<Holding, AppError> {
    let holding = Holding {
        id: validate_label(id, "id", MAX_ID_CHARS)?,
        asset: validate_asset(&body.asset)?,
        quantity: validate_quantity(&body.quantity)?,
        place: validate_label(&body.place, "place", MAX_PLACE_CHARS)?,
        as_of: validate_as_of(&body.as_of)?,
    };
    let now = now_iso();
    state
        .write(move |conn| {
            holdings_repo::upsert(conn, &holding, &now)?;
            Ok(holding)
        })
        .await
}

pub async fn remove(state: &AppState, id: &str) -> Result<String, AppError> {
    let id = validate_label(id, "id", MAX_ID_CHARS)?;
    let now = now_iso();
    let id_out = id.clone();
    let found = state
        .write(move |conn| holdings_repo::soft_remove(conn, &id, &now))
        .await?;
    if !found {
        return Err(AppError::NotFound("holding not found".to_string()));
    }
    Ok(id_out)
}
