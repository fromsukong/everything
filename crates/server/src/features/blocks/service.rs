use crate::error::AppError;
use crate::features::blocks::mutations_repo::{self, BlockPatch, RemoveOutcome};
use crate::features::blocks::repo;
use crate::features::blocks::skip_repo::{self, SkipOutcome};
pub use crate::features::blocks::validate::{CreateBlockInput, PatchBlockInput};
use crate::features::blocks::validate::{
    check_repeat_until, validate_contact_ids, validate_id, validate_opt_date, validate_opt_id,
    validate_title,
};
use crate::state::AppState;
use chrono::{Duration, Utc};
use everything_domain::{
    MAX_BLOCK_RANGE_DAYS, PlanBlock, PlanBlockOccurrence, expand_blocks, normalize_bkk_iso,
    normalize_block_bounds, parse_iso_date,
};

pub async fn list_blocks(
    state: &AppState,
    from_raw: &str,
    to_raw: &str,
) -> Result<Vec<PlanBlockOccurrence>, AppError> {
    let from =
        parse_iso_date(from_raw).map_err(|msg| AppError::BadRequest(format!("from: {msg}")))?;
    let to = parse_iso_date(to_raw).map_err(|msg| AppError::BadRequest(format!("to: {msg}")))?;
    if to < from {
        return Err(AppError::BadRequest(
            "to must be on or after from".to_string(),
        ));
    }
    if (to - from).num_days() >= MAX_BLOCK_RANGE_DAYS {
        return Err(AppError::BadRequest(format!(
            "date range must be at most {MAX_BLOCK_RANGE_DAYS} inclusive days"
        )));
    }
    let from_minus_1 = from
        .checked_sub_signed(Duration::days(1))
        .unwrap_or(from)
        .format("%Y-%m-%d")
        .to_string();
    let to_str = to.format("%Y-%m-%d").to_string();
    let range_start_bound = format!("{from_minus_1}T00:00:00+07:00");
    let to_plus_2 = to
        .checked_add_signed(Duration::days(2))
        .unwrap_or(to)
        .format("%Y-%m-%d")
        .to_string();
    let range_end_bound = format!("{to_plus_2}T00:00:00+07:00");

    let series = state
        .read(move |conn| {
            repo::list_series(
                conn,
                &range_start_bound,
                &range_end_bound,
                &from_minus_1,
                &to_str,
            )
        })
        .await?;
    expand_blocks(&series, from, to).map_err(AppError::BadRequest)
}

pub async fn create_block(
    state: &AppState,
    input: CreateBlockInput,
) -> Result<(PlanBlock, bool), AppError> {
    let id = validate_id(&input.id, "id")?;
    let title = validate_title(&input.title)?;
    let task_id = validate_opt_id(input.task_id, "taskId")?;
    let para_item_id = validate_opt_id(input.para_item_id, "paraItemId")?;
    let (start_iso, end_iso) =
        normalize_block_bounds(&input.start_iso, &input.end_iso).map_err(AppError::BadRequest)?;
    let repeat_until = validate_opt_date(input.repeat_until, "repeatUntil")?;
    check_repeat_until(&start_iso, input.repeat, repeat_until.as_deref())?;
    let place_id = validate_opt_id(input.place_id, "placeId")?;
    let contact_ids = input
        .contact_ids
        .as_deref()
        .map(validate_contact_ids)
        .transpose()?
        .unwrap_or_default();
    let now_iso = Utc::now().to_rfc3339();
    let block = PlanBlock {
        id,
        title,
        task_id,
        para_item_id,
        start_iso,
        end_iso,
        repeat: input.repeat,
        repeat_until,
        rev: 0,
        updated_at: now_iso,
        people: Vec::new(),
        place: None,
    };
    state
        .write(move |conn| repo::insert_or_get(conn, &block, &contact_ids, place_id.as_deref()))
        .await
}

pub async fn patch_block(
    state: &AppState,
    id: &str,
    input: PatchBlockInput,
) -> Result<PlanBlock, AppError> {
    let id = validate_id(id, "id")?;
    let title = input.title.map(|raw| validate_title(&raw)).transpose()?;
    let task_id = input
        .task_id
        .map(|opt| validate_opt_id(opt, "taskId"))
        .transpose()?;
    let para_item_id = input
        .para_item_id
        .map(|opt| validate_opt_id(opt, "paraItemId"))
        .transpose()?;
    let start_iso = input
        .start_iso
        .map(|raw| normalize_bkk_iso(&raw))
        .transpose()
        .map_err(|msg| AppError::BadRequest(format!("startIso: {msg}")))?;
    let end_iso = input
        .end_iso
        .map(|raw| normalize_bkk_iso(&raw))
        .transpose()
        .map_err(|msg| AppError::BadRequest(format!("endIso: {msg}")))?;
    let repeat_until = input
        .repeat_until
        .map(|opt| validate_opt_date(opt, "repeatUntil"))
        .transpose()?;
    let place_id = input
        .place_id
        .map(|opt| validate_opt_id(opt, "placeId"))
        .transpose()?;
    let contact_ids = input
        .contact_ids
        .map(|opt| opt.map(|v| validate_contact_ids(&v)).transpose())
        .transpose()?;
    let patch = BlockPatch {
        title,
        task_id,
        para_item_id,
        start_iso,
        end_iso,
        repeat: input.repeat,
        repeat_until,
        contact_ids,
        place_id,
    };
    let now_iso = Utc::now().to_rfc3339();
    state
        .write(move |conn| mutations_repo::patch(conn, &id, &patch, &now_iso))
        .await
}

pub async fn remove_block(state: &AppState, id: &str) -> Result<i64, AppError> {
    let id = validate_id(id, "id")?;
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let id = id.clone();
            move |conn| mutations_repo::soft_remove(conn, &id, &now_iso)
        })
        .await?;
    match outcome {
        RemoveOutcome::Removed(rev) | RemoveOutcome::AlreadyRemoved(rev) => Ok(rev),
        RemoveOutcome::NotFound => Err(AppError::NotFound(format!("block not found: {id}"))),
    }
}

pub async fn skip_occurrence(
    state: &AppState,
    id: &str,
    date_raw: &str,
) -> Result<String, AppError> {
    let id = validate_id(id, "id")?;
    let date = parse_iso_date(date_raw)
        .map_err(|msg| AppError::BadRequest(format!("date: {msg}")))?
        .format("%Y-%m-%d")
        .to_string();
    let now_iso = Utc::now().to_rfc3339();
    let outcome = state
        .write({
            let id = id.clone();
            let date = date.clone();
            move |conn| skip_repo::add_skip(conn, &id, &date, &now_iso)
        })
        .await?;
    match outcome {
        SkipOutcome::Skipped => Ok(date),
        SkipOutcome::NotFound => Err(AppError::NotFound(format!("block not found: {id}"))),
        SkipOutcome::NotRepeating => Err(AppError::BadRequest(
            "skip is only allowed on repeating blocks".to_string(),
        )),
    }
}
