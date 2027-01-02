use crate::error::AppError;
use crate::features::money::dto::ReparseResult;
use crate::features::money::{parse_repo, repo, summary_repo};
use crate::state::AppState;
use chrono::NaiveDate;
use everything_domain::{MoneySummary, MoneyTransactionView};

const DEFAULT_SUMMARY_MONTHS: i64 = 6;
const MAX_SUMMARY_MONTHS: i64 = 24;
const DEFAULT_TX_LIMIT: i64 = 200;
const MAX_TX_LIMIT: i64 = 1000;

fn parse_iso_date_opt(raw: Option<&str>, field: &str) -> Result<Option<String>, AppError> {
    match raw.map(str::trim).filter(|s| !s.is_empty()) {
        Some(s) => {
            if s.len() != 10 {
                return Err(AppError::BadRequest(format!("{field} must be YYYY-MM-DD")));
            }
            let d = NaiveDate::parse_from_str(s, "%Y-%m-%d")
                .map_err(|_| AppError::BadRequest(format!("{field} must be YYYY-MM-DD")))?;
            Ok(Some(d.to_string()))
        }
        None => Ok(None),
    }
}

pub async fn backfill_unparsed(state: &AppState) -> Result<ReparseResult, AppError> {
    state.write(parse_repo::backfill_unparsed).await
}

pub async fn reparse_statements(state: &AppState) -> Result<ReparseResult, AppError> {
    state.write(parse_repo::reparse_non_parsed).await
}

pub async fn get_summary(state: &AppState, months: Option<i64>) -> Result<MoneySummary, AppError> {
    let clamped = months
        .unwrap_or(DEFAULT_SUMMARY_MONTHS)
        .clamp(1, MAX_SUMMARY_MONTHS) as usize;
    state
        .read(move |conn| summary_repo::get_summary(conn, clamped))
        .await
}

pub async fn list_transactions(
    state: &AppState,
    from: Option<&str>,
    to: Option<&str>,
    limit: Option<i64>,
) -> Result<Vec<MoneyTransactionView>, AppError> {
    let from_date = parse_iso_date_opt(from, "from")?;
    let to_date = parse_iso_date_opt(to, "to")?;
    if let (Some(f), Some(t)) = (from_date.as_deref(), to_date.as_deref())
        && f > t
    {
        return Err(AppError::BadRequest(
            "from must be on or before to".to_string(),
        ));
    }
    let clamped = limit.unwrap_or(DEFAULT_TX_LIMIT).clamp(1, MAX_TX_LIMIT);
    state
        .read(move |conn| {
            repo::list_transactions(conn, from_date.as_deref(), to_date.as_deref(), clamped)
        })
        .await
}
