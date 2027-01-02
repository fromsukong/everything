use crate::error::AppError;
use crate::features::money::{month_repo, rules_repo};
use crate::state::AppState;
use chrono::{NaiveDate, SecondsFormat, Utc};
use everything_domain::{
    LedgerContext, MoneyMonthView, TxTreatment, compute_money_month, is_generic_payee,
    local_day_bkk, normalize_payee,
};

const MAX_ID_CHARS: usize = 200;
const MAX_PAYEE_CHARS: usize = 200;
const MAX_BUDGET_SATANG: i64 = 1_000_000_000_000; // 10B THB safety cap

fn validate_month(raw: Option<&str>) -> Result<String, AppError> {
    match raw.map(str::trim).filter(|s| !s.is_empty()) {
        None => {
            let today = local_day_bkk(&Utc::now().to_rfc3339())
                .map_err(|_| AppError::Internal("clock error".to_string()))?;
            Ok(today.chars().take(7).collect())
        }
        Some(s) => {
            if s.len() != 7 || s.as_bytes()[4] != b'-' {
                return Err(AppError::BadRequest("month must be YYYY-MM".to_string()));
            }
            let year: i32 = s[..4]
                .parse()
                .map_err(|_| AppError::BadRequest("month must be YYYY-MM".to_string()))?;
            if !(2000..=2100).contains(&year) {
                return Err(AppError::BadRequest("month out of range".to_string()));
            }
            NaiveDate::parse_from_str(&format!("{s}-01"), "%Y-%m-%d")
                .map_err(|_| AppError::BadRequest("month must be YYYY-MM".to_string()))?;
            Ok(s.to_string())
        }
    }
}

fn validate_space_query(raw: Option<&str>) -> Result<String, AppError> {
    match raw.map(str::trim).filter(|s| !s.is_empty()) {
        None => Ok("personal".to_string()),
        Some(s) => {
            if s.chars().count() > MAX_ID_CHARS || s.chars().any(char::is_control) {
                return Err(AppError::BadRequest("invalid space".to_string()));
            }
            Ok(s.to_string())
        }
    }
}

fn validate_writable_space(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty()
        || s == "all"
        || s.chars().count() > MAX_ID_CHARS
        || s.chars().any(char::is_control)
    {
        return Err(AppError::BadRequest("invalid space".to_string()));
    }
    Ok(s.to_string())
}

fn validate_tx_id(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty() || s.chars().count() > MAX_ID_CHARS || s.chars().any(char::is_control) {
        return Err(AppError::BadRequest("invalid transaction id".to_string()));
    }
    Ok(s.to_string())
}

fn validate_treatment(raw: &str) -> Result<TxTreatment, AppError> {
    TxTreatment::parse_user_value(raw).ok_or_else(|| {
        AppError::BadRequest("treatment must be spend, debt, or not_spending".to_string())
    })
}

pub async fn get_month(
    state: &AppState,
    month: Option<&str>,
    space: Option<&str>,
) -> Result<MoneyMonthView, AppError> {
    let month = validate_month(month)?;
    let space = validate_space_query(space)?;
    state
        .read(move |conn| {
            let snap = month_repo::load_ledger_snapshot(conn)?;
            let ctx = LedgerContext {
                month: &month,
                space: &space,
                statement_through: snap.statement_through.as_deref(),
                statement_cutoffs: &snap.statement_cutoffs,
                active_projects: &snap.active_projects,
                budgets: &snap.budgets,
                rules: &snap.rules,
                overrides: &snap.overrides,
                contacts: &snap.contacts,
                owes: &snap.owes,
            };
            Ok(compute_money_month(&ctx, snap.transactions))
        })
        .await
}

pub async fn set_budget(
    state: &AppState,
    space: &str,
    amount_satang: i64,
) -> Result<(String, Option<i64>), AppError> {
    let space = validate_writable_space(space)?;
    if !(0..=MAX_BUDGET_SATANG).contains(&amount_satang) {
        return Err(AppError::BadRequest(
            "amountSatang must be >= 0".to_string(),
        ));
    }
    let now_iso = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    let space_out = space.clone();
    state
        .write(move |conn| {
            if space != "personal" && !rules_repo::is_active_project(conn, &space)? {
                return Err(AppError::BadRequest("invalid space".to_string()));
            }
            rules_repo::set_budget(conn, &space, amount_satang, &now_iso)
        })
        .await?;
    Ok((space_out, (amount_satang != 0).then_some(amount_satang)))
}

pub async fn set_payee_rule(
    state: &AppState,
    payee: &str,
    space: Option<&str>,
    treatment: &str,
) -> Result<(Option<String>, TxTreatment), AppError> {
    let payee_norm = normalize_payee(payee);
    if payee_norm.is_empty()
        || payee_norm.chars().count() > MAX_PAYEE_CHARS
        || payee_norm.chars().any(char::is_control)
    {
        return Err(AppError::BadRequest("invalid payee".to_string()));
    }
    if is_generic_payee(&payee_norm) {
        return Err(AppError::BadRequest("payee name is too generic".into()));
    }
    let space = space
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(validate_writable_space)
        .transpose()?;
    let treatment = validate_treatment(treatment)?;
    let now_iso = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    let space_out = space.clone();
    state
        .write(move |conn| {
            if let Some(sp) = space.as_deref()
                && sp != "personal"
                && !rules_repo::is_active_project(conn, sp)?
            {
                return Err(AppError::BadRequest("invalid space".to_string()));
            }
            rules_repo::set_payee_rule(conn, &payee_norm, space.as_deref(), treatment, &now_iso)
        })
        .await?;
    Ok((space_out, treatment))
}

pub async fn set_tx_override(
    state: &AppState,
    tx_id: &str,
    space: Option<&str>,
    treatment: Option<&str>,
) -> Result<(String, Option<String>, Option<TxTreatment>), AppError> {
    let tx_id = validate_tx_id(tx_id)?;
    let space = space
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(validate_writable_space)
        .transpose()?;
    let treatment = treatment
        .map(str::trim)
        .filter(|s| !s.is_empty())
        .map(validate_treatment)
        .transpose()?;
    let now_iso = Utc::now().to_rfc3339_opts(SecondsFormat::Millis, true);
    let id_out = tx_id.clone();
    let space_out = space.clone();
    state
        .write(move |conn| {
            if !rules_repo::transaction_exists(conn, &tx_id)? {
                return Err(AppError::NotFound("transaction not found".to_string()));
            }
            if let Some(sp) = space.as_deref()
                && sp != "personal"
                && !rules_repo::is_active_project(conn, sp)?
            {
                return Err(AppError::BadRequest("invalid space".to_string()));
            }
            rules_repo::set_tx_override(conn, &tx_id, space.as_deref(), treatment, &now_iso)
        })
        .await?;
    Ok((id_out, space_out, treatment))
}
