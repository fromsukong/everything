use crate::error::AppError;
use chrono::{NaiveDate, Utc};
use everything_domain::local_day_bkk;

pub fn now_context() -> Result<(NaiveDate, i64), AppError> {
    let day = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    let today = NaiveDate::parse_from_str(&day, "%Y-%m-%d")
        .map_err(|err| AppError::Internal(format!("invalid today date: {err}")))?;
    Ok((today, Utc::now().timestamp_millis()))
}
