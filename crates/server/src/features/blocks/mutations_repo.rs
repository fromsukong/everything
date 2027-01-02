use crate::error::AppError;
use crate::features::blocks::repo::{BLOCK_COLS, ensure_refs_exist, map_block_row};
use crate::features::blocks::validate::check_repeat_until;
use crate::features::blocks::{people_repo, place_repo};
use everything_domain::{BlockRepeatRule, PlanBlock, normalize_block_bounds};
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use std::collections::HashSet;

#[derive(Debug)]
pub struct BlockPatch {
    pub title: Option<String>,
    pub task_id: Option<Option<String>>,
    pub para_item_id: Option<Option<String>>,
    pub start_iso: Option<String>,
    pub end_iso: Option<String>,
    pub repeat: Option<Option<BlockRepeatRule>>,
    pub repeat_until: Option<Option<String>>,
    pub contact_ids: Option<Option<Vec<String>>>,
    pub place_id: Option<Option<String>>,
}

#[derive(Debug)]
pub enum RemoveOutcome {
    Removed(i64),
    AlreadyRemoved(i64),
    NotFound,
}

fn set_changed(current: &[String], desired: &[String]) -> bool {
    let cur: HashSet<&str> = current.iter().map(String::as_str).collect();
    let des: HashSet<&str> = desired.iter().map(String::as_str).collect();
    cur != des
}

pub fn patch(
    conn: &mut Connection,
    id: &str,
    fields: &BlockPatch,
    now_iso: &str,
) -> Result<PlanBlock, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let Some((mut current, current_place_id)) = tx
        .query_row(
            &format!(
                "SELECT {BLOCK_COLS} FROM plan_blocks WHERE id = ?1 AND deleted_at IS NULL LIMIT 1"
            ),
            params![id],
            map_block_row,
        )
        .optional()?
    else {
        tx.commit()?;
        return Err(AppError::NotFound(format!("block not found: {id}")));
    };
    current.people = people_repo::load_block_people(&tx, &current.id)?;
    current.place = place_repo::load_block_place(&tx, current_place_id.as_deref())?;
    let desired_people = match &fields.contact_ids {
        None => None,
        Some(None) => Some(Vec::new()),
        Some(Some(ids)) => Some(ids.clone()),
    };
    if let Some(desired) = desired_people.as_deref() {
        people_repo::ensure_contacts_exist(&tx, desired)?;
    }
    let current_ids = people_repo::load_block_contact_ids(&tx, id)?;
    let people_changed = desired_people
        .as_ref()
        .is_some_and(|desired| set_changed(&current_ids, desired));

    let title = fields.title.as_deref().unwrap_or(&current.title);
    let task_id = fields
        .task_id
        .as_ref()
        .map_or(current.task_id.as_deref(), Option::as_deref);
    let para_item_id = fields
        .para_item_id
        .as_ref()
        .map_or(current.para_item_id.as_deref(), Option::as_deref);
    let place_id = fields
        .place_id
        .as_ref()
        .map_or(current_place_id.as_deref(), Option::as_deref);
    let raw_start = fields.start_iso.as_deref().unwrap_or(&current.start_iso);
    let raw_end = fields.end_iso.as_deref().unwrap_or(&current.end_iso);
    let (start_iso, end_iso) =
        normalize_block_bounds(raw_start, raw_end).map_err(AppError::BadRequest)?;
    let repeat = fields.repeat.unwrap_or(current.repeat);
    let repeat_until = if fields.repeat == Some(None) {
        if matches!(fields.repeat_until, Some(Some(_))) {
            return Err(AppError::BadRequest(
                "repeatUntil requires a repeating block".to_string(),
            ));
        }
        None
    } else {
        fields
            .repeat_until
            .as_ref()
            .map_or(current.repeat_until.as_deref(), Option::as_deref)
    };
    check_repeat_until(&start_iso, repeat, repeat_until)?;

    let changed = title != current.title
        || task_id != current.task_id.as_deref()
        || para_item_id != current.para_item_id.as_deref()
        || place_id != current_place_id.as_deref()
        || start_iso != current.start_iso
        || end_iso != current.end_iso
        || repeat != current.repeat
        || repeat_until != current.repeat_until.as_deref()
        || people_changed;
    if !changed {
        tx.commit()?;
        return Ok(current);
    }

    let check_task = task_id.filter(|_| task_id != current.task_id.as_deref());
    let check_para = para_item_id.filter(|_| para_item_id != current.para_item_id.as_deref());
    ensure_refs_exist(&tx, check_task, check_para)?;
    if place_id != current_place_id.as_deref() {
        place_repo::ensure_place_exists(&tx, place_id)?;
    }

    tx.execute(
        "UPDATE plan_blocks
         SET title = ?1, task_id = ?2, para_item_id = ?3, start_iso = ?4,
             end_iso = ?5, repeat_rule = ?6, repeat_until = ?7, place_id = ?8,
             rev = rev + 1, updated_at = ?9
         WHERE id = ?10 AND deleted_at IS NULL",
        params![
            title,
            task_id,
            para_item_id,
            start_iso,
            end_iso,
            repeat.map(BlockRepeatRule::as_str),
            repeat_until,
            place_id,
            now_iso,
            id,
        ],
    )?;
    let people = if people_changed {
        people_repo::replace_block_people(
            &tx,
            id,
            desired_people.as_deref().unwrap_or(&[]),
            now_iso,
        )?
    } else {
        current.people
    };
    let place = place_repo::load_block_place(&tx, place_id)?;
    let updated = PlanBlock {
        id: current.id,
        title: title.to_string(),
        task_id: task_id.map(ToOwned::to_owned),
        para_item_id: para_item_id.map(ToOwned::to_owned),
        start_iso,
        end_iso,
        repeat,
        repeat_until: repeat_until.map(ToOwned::to_owned),
        rev: current.rev + 1,
        updated_at: now_iso.to_string(),
        people,
        place,
    };
    tx.commit()?;
    Ok(updated)
}

pub fn soft_remove(
    conn: &mut Connection,
    id: &str,
    now_iso: &str,
) -> Result<RemoveOutcome, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let row: Option<(i64, Option<String>)> = tx
        .query_row(
            "SELECT rev, deleted_at FROM plan_blocks WHERE id = ?1 LIMIT 1",
            params![id],
            |r| Ok((r.get(0)?, r.get(1)?)),
        )
        .optional()?;
    let Some((rev, deleted_at)) = row else {
        tx.commit()?;
        return Ok(RemoveOutcome::NotFound);
    };
    if deleted_at.is_some() {
        tx.commit()?;
        return Ok(RemoveOutcome::AlreadyRemoved(rev));
    }
    tx.execute(
        "UPDATE plan_blocks SET deleted_at = ?1, updated_at = ?1, rev = rev + 1 WHERE id = ?2",
        params![now_iso, id],
    )?;
    tx.commit()?;
    Ok(RemoveOutcome::Removed(rev + 1))
}
