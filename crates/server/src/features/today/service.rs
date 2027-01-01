use crate::error::AppError;
use crate::features::{health, para, tasks};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use chrono::{DateTime, Duration, Utc};
use everything_domain::{
    HealthSummary, ParaItem, ParaStatus, ParaType, Task, TokenScope, local_day_bkk,
};
use serde::Serialize;

#[derive(Debug, Serialize)]
#[serde(rename_all = "camelCase")]
pub struct TodaySummary {
    pub today_date_bkk: String,
    pub top_tasks: Vec<Task>,
    pub inbox_count: i64,
    pub open_task_count: i64,
    pub para_items: Vec<ParaItem>,
    pub stale_para_count: usize,
    pub health: Option<HealthSummary>,
}

fn is_stale(item: &ParaItem, now: DateTime<Utc>) -> bool {
    if item.r#type == ParaType::Archive
        || item.status == ParaStatus::Archived
        || item.status == ParaStatus::Done
    {
        return false;
    }
    let reference = item
        .last_reviewed_at
        .as_deref()
        .or(item.last_activity_at.as_deref())
        .or(item.created_at.as_deref())
        .unwrap_or(&item.updated_at);
    let Ok(dt) = DateTime::parse_from_rfc3339(reference) else {
        return false;
    };
    now.signed_duration_since(dt.with_timezone(&Utc)) > Duration::days(item.review_cadence_days)
}

pub async fn build_today(
    state: &AppState,
    token: &VerifiedToken,
) -> Result<TodaySummary, AppError> {
    token.require_scope(TokenScope::ReadTasks, "read:tasks")?;
    let now = Utc::now();
    let today_date_bkk = local_day_bkk(&now.to_rfc3339()).map_err(AppError::Internal)?;
    let (top_tasks, inbox_count, open_task_count) = tasks::service::open_summary(state).await?;
    let (para_items, stale_para_count) = if token.has_scope(TokenScope::ReadPara) {
        let items = para::service::list_items(state, 250).await?;
        let stale = items.iter().filter(|item| is_stale(item, now)).count();
        (items, stale)
    } else {
        (Vec::new(), 0)
    };
    let health = if token.has_scope(TokenScope::ReadHealth) {
        Some(health::service::get_summary(state).await?)
    } else {
        None
    };
    Ok(TodaySummary {
        today_date_bkk,
        top_tasks,
        inbox_count,
        open_task_count,
        para_items,
        stale_para_count,
        health,
    })
}
