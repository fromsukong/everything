use crate::error::AppError;
use crate::features::goals::progress::evaluate_goals;
use crate::features::goals::repo;
use crate::features::goals::validate::{ValidatedGoalInput, validate_id};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{NaiveDate, Utc};
use everything_domain::{Goal, GoalMeasure, GoalStatus, TokenScope, local_day_bkk};

pub fn today_bkk() -> Result<NaiveDate, AppError> {
    let day = local_day_bkk(&Utc::now().to_rfc3339()).map_err(AppError::Internal)?;
    NaiveDate::parse_from_str(&day, "%Y-%m-%d")
        .map_err(|err| AppError::Internal(format!("invalid today date: {err}")))
}

pub fn require_read_scopes(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::ReadHealth, "read:health")?;
    token.require_scope(TokenScope::ReadMoney, "read:money")?;
    Ok(())
}

pub fn require_write_scope(token: &VerifiedToken) -> Result<(), AppError> {
    token.require_scope(TokenScope::WritePlan, "write:plan")
}

pub async fn list_goals(state: &AppState, token: &VerifiedToken) -> Result<Vec<Goal>, AppError> {
    require_read_scopes(token)?;
    let today = today_bkk()?;
    let rows = state.read(repo::list_goals).await?;
    let decoded = rows
        .into_iter()
        .map(repo::decode_goal)
        .collect::<Result<Vec<_>, _>>()?;
    let mut goals = evaluate_goals(state, decoded, today).await?;
    goals.sort_by_key(|g| match g.status {
        GoalStatus::Active => 0u8,
        GoalStatus::Done => 1u8,
        GoalStatus::Dropped => 2u8,
    });
    Ok(goals)
}

pub async fn put_goal(
    state: &AppState,
    token: &VerifiedToken,
    input: ValidatedGoalInput,
) -> Result<(Goal, bool), AppError> {
    require_write_scope(token)?;
    let today = today_bkk()?;
    let now_iso = Utc::now().to_rfc3339();
    let (raw, created) = state
        .write(move |conn| {
            if let Some(area_id) = input.area_id.as_deref()
                && !repo::area_exists(conn, area_id)?
            {
                return Err(AppError::BadRequest("areaId does not exist".to_string()));
            }
            if let GoalMeasure::Habit { habit_id } = &input.measure
                && !repo::habit_exists(conn, habit_id)?
            {
                return Err(AppError::BadRequest(
                    "measure.habitId does not exist".to_string(),
                ));
            }
            repo::upsert_goal(conn, &input, &now_iso)
        })
        .await?;
    let decoded = repo::decode_goal(raw)?;
    let mut results = evaluate_goals(state, vec![decoded], today).await?;
    let goal = results
        .pop()
        .ok_or_else(|| AppError::Internal("failed to evaluate saved goal".to_string()))?;
    Ok((goal, created))
}

pub async fn change_status(
    state: &AppState,
    token: &VerifiedToken,
    raw_id: &str,
    status: GoalStatus,
) -> Result<Goal, AppError> {
    require_write_scope(token)?;
    let id = validate_id(raw_id)?;
    let today = today_bkk()?;
    let now_iso = Utc::now().to_rfc3339();
    let raw = state
        .write(move |conn| repo::set_status(conn, &id, status, &now_iso))
        .await?
        .ok_or_else(|| AppError::NotFound("goal not found".to_string()))?;
    let decoded = repo::decode_goal(raw)?;
    let mut results = evaluate_goals(state, vec![decoded], today).await?;
    results
        .pop()
        .ok_or_else(|| AppError::Internal("failed to evaluate updated goal".to_string()))
}

pub async fn delete_goal(
    state: &AppState,
    token: &VerifiedToken,
    raw_id: &str,
) -> Result<(), AppError> {
    require_write_scope(token)?;
    let id = validate_id(raw_id)?;
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| repo::soft_delete_goal(conn, &id, &now_iso))
        .await
}
