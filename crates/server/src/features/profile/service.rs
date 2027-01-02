use crate::error::AppError;
use crate::features::profile::repo::{self, ProfileRecord};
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

fn build_view(rec: ProfileRecord, today: NaiveDate) -> Result<ProfileView, AppError> {
    let periods = match rec.birth_date.as_deref() {
        Some(raw) => {
            let parsed = NaiveDate::parse_from_str(raw, "%Y-%m-%d")
                .map_err(|_| AppError::Internal("stored birth date is invalid".to_string()))?;
            compute_life_periods(parsed, today)
        }
        None => None,
    };
    let has_photo = rec.photo_updated_at.is_some();
    Ok(ProfileView {
        birth_date: rec.birth_date,
        periods,
        name: rec.name,
        phone: rec.phone,
        email: rec.email,
        location: rec.location,
        purpose: rec.purpose,
        has_photo,
        photo_updated_at: rec.photo_updated_at,
    })
}

pub async fn get_profile(state: &AppState, token: &VerifiedToken) -> Result<ProfileView, AppError> {
    require_read_scope(token)?;
    let today = today_bkk()?;
    let rec = state.read(repo::get_profile).await?;
    build_view(rec, today)
}

pub async fn put_profile(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedProfileInput,
) -> Result<ProfileView, AppError> {
    require_write_scope(token)?;
    let today = today_bkk()?;
    let now_iso = Utc::now().to_rfc3339();
    let rec = state
        .write(move |conn| repo::upsert_profile(conn, &input, &now_iso))
        .await?;
    build_view(rec, today)
}
