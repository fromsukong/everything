use crate::error::AppError;
use crate::features::profile::repo;
use crate::features::profile::validate::ValidatedProfileInput;
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{NaiveDate, Utc};
use everything_domain::{ProfileView, TokenScope, compute_life_periods, local_day_bkk};

pub fn today_bkk() -> Result<NaiveDate, AppError> {
    let day = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    NaiveDate::parse_from_str(&day, "%Y-%m-%d")
        .map_err(|_| AppError::Internal("invalid today date".to_string()))
}

pub fn require_read_scope(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")
}

pub fn require_write_scope(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")
}

fn build_view(birth_date: Option<String>, today: NaiveDate) -> Result<ProfileView, AppError> {
    let periods = match birth_date.as_deref() {
        Some(raw) => {
            let parsed = NaiveDate::parse_from_str(raw, "%Y-%m-%d")
                .map_err(|_| AppError::Internal("stored birth date is invalid".to_string()))?;
            compute_life_periods(parsed, today)
        }
        None => None,
    };
    Ok(ProfileView {
        birth_date,
        periods,
    })
}

pub async fn get_profile(state: &AppState, token: &VerifiedToken) -> Result<ProfileView, AppError> {
    require_read_scope(token)?;
    let today = today_bkk()?;
    let birth_date = state.read(repo::get_birth_date).await?;
    build_view(birth_date, today)
}

pub async fn put_profile(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedProfileInput,
) -> Result<ProfileView, AppError> {
    require_write_scope(token)?;
    let today = today_bkk()?;
    let now_iso = Utc::now().to_rfc3339();
    let stored = input.birth_date;
    let to_write = stored.clone();
    state
        .write(move |conn| repo::upsert_birth_date(conn, to_write.as_deref(), &now_iso))
        .await?;
    build_view(stored, today)
}
