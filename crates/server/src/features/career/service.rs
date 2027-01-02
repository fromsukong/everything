use crate::error::AppError;
use crate::features::career::repo;
use crate::features::career::validate::{ValidatedPayInput, ValidatedRoleInput, validate_id};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{NaiveDate, Utc};
use everything_domain::{
    CareerPay, CareerRole, CareerView, TokenScope, build_career_role, build_career_view,
    local_day_bkk,
};

pub fn today_bkk() -> Result<NaiveDate, AppError> {
    let day = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    NaiveDate::parse_from_str(&day, "%Y-%m-%d")
        .map_err(|err| AppError::Internal(format!("invalid today date: {err}")))
}

pub fn require_read_scope(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::ReadMoney, "read:money")
}

pub fn require_write_scope(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::WriteMoney, "write:money")
}

pub async fn get_career(state: &AppState, token: &VerifiedToken) -> Result<CareerView, AppError> {
    require_read_scope(token)?;
    let today = today_bkk()?;
    let rows = state.read(repo::list_roles).await?;
    Ok(build_career_view(rows, today))
}

pub async fn put_role(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedRoleInput,
) -> Result<(CareerRole, bool), AppError> {
    require_write_scope(token)?;
    let today = today_bkk()?;
    let now_iso = Utc::now().to_rfc3339();
    let (raw, created) = state
        .write(move |conn| repo::upsert_role(conn, &input, &now_iso))
        .await?;
    Ok((build_career_role(raw, today), created))
}

pub async fn delete_role(
    state: &AppState,
    token: &VerifiedToken,
    raw_id: &str,
) -> Result<(), AppError> {
    require_write_scope(token)?;
    let id = validate_id(raw_id)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::soft_delete_role(conn, &id, &now_iso))
        .await
}

pub async fn put_pay(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedPayInput,
) -> Result<(CareerPay, bool), AppError> {
    require_write_scope(token)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::upsert_pay(conn, &input, &now_iso))
        .await
}

pub async fn delete_pay(
    state: &AppState,
    token: &VerifiedToken,
    raw_role_id: &str,
    raw_id: &str,
) -> Result<(), AppError> {
    require_write_scope(token)?;
    let role_id = validate_id(raw_role_id)?;
    let id = validate_id(raw_id)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::soft_delete_pay(conn, &role_id, &id, &now_iso))
        .await
}
