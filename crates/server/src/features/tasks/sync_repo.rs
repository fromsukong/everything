use crate::error::AppError;
use crate::features::tasks::items_repo::attach_items;
use crate::features::tasks::patch_repo::next_completed_at;
use crate::features::tasks::repo::{
    TASK_COL_COUNT, TASK_COLS, map_task_constraint, map_task_row, status_str,
};
use crate::features::tasks::sync_merge::{ExternalSnapshot, merge_fields};
use everything_domain::{ExternalTaskUpsert, Task, TaskStatus};
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use uuid::Uuid;

pub fn sync_external(
    conn: &mut Connection,
    items: &[ExternalTaskUpsert],
    now_iso: &str,
) -> Result<(usize, usize, Vec<Task>), AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let mut accepted = 0usize;
    let mut updated = 0usize;
    let mut tasks = Vec::with_capacity(items.len());
    let find_sql = format!(
        "SELECT {TASK_COLS}, deleted_at, external_snapshot FROM tasks
         WHERE external_source = ?1 AND external_id = ?2
         ORDER BY deleted_at IS NOT NULL ASC LIMIT 1"
    );
    for item in items {
        let remote_snap = ExternalSnapshot::from_item(item);
        let remote_snap_json = serde_json::to_string(&remote_snap)
            .map_err(|e| AppError::Internal(format!("serialize external snapshot: {e}")))?;
        let existing: Option<(Task, Option<String>, Option<String>)> = tx
            .query_row(
                &find_sql,
                params![item.external_source, item.external_id],
                |r| {
                    Ok((
                        map_task_row(r)?,
                        r.get(TASK_COL_COUNT)?,
                        r.get(TASK_COL_COUNT + 1)?,
                    ))
                },
            )
            .optional()?;
        let Some((current, deleted_at, snap_raw)) = existing else {
            let id = Uuid::new_v4().to_string();
            let prio = item.priority.unwrap_or(3);
            let completed_at = (item.status == TaskStatus::Done).then_some(now_iso);
            tx.execute(
                "INSERT INTO tasks (
                    id, title, notes, status, priority, estimate_minutes, para_item_id,
                    due_date, rev, created_at, completed_at, external_source, external_id,
                    external_url, external_snapshot, updated_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, NULL, ?6, NULL, 0, ?7, ?8, ?9, ?10, ?11, ?12, ?7)",
                params![
                    id,
                    item.title,
                    item.notes,
                    status_str(item.status),
                    prio,
                    item.para_item_id,
                    now_iso,
                    completed_at,
                    item.external_source,
                    item.external_id,
                    item.external_url,
                    remote_snap_json,
                ],
            )
            .map_err(map_task_constraint)?;
            tasks.push(tx.query_row(
                &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1"),
                params![id],
                map_task_row,
            )?);
            accepted += 1;
            continue;
        };
        if deleted_at.is_some() {
            continue;
        }
        let parsed_snap: Option<ExternalSnapshot> = snap_raw
            .as_deref()
            .filter(|s| !s.trim().is_empty())
            .map(|s| {
                serde_json::from_str(s)
                    .map_err(|e| AppError::Internal(format!("invalid external_snapshot: {e}")))
            })
            .transpose()?;
        let merged = merge_fields(&current, item, parsed_snap.as_ref(), remote_snap.closed);
        let visible_changed = merged.title != current.title
            || merged.notes != current.notes.as_deref()
            || merged.status != current.status
            || merged.para_item_id != current.para_item_id.as_deref()
            || current.external_url.as_deref() != Some(merged.external_url);
        let snap_changed = parsed_snap.as_ref() != Some(&remote_snap);
        if !visible_changed && !snap_changed {
            tasks.push(current);
            continue;
        }
        let completed_at = next_completed_at(
            current.status,
            current.completed_at.as_deref(),
            merged.status,
            now_iso,
        );
        let next_rev = current.rev + i64::from(visible_changed);
        let next_updated_at = if visible_changed {
            now_iso
        } else {
            current.updated_at.as_str()
        };
        tx.execute(
            "UPDATE tasks
             SET title = ?1, notes = ?2, status = ?3, para_item_id = ?4, external_url = ?5,
                 completed_at = ?6, external_snapshot = ?7, rev = ?8, updated_at = ?9
             WHERE id = ?10",
            params![
                merged.title,
                merged.notes,
                status_str(merged.status),
                merged.para_item_id,
                merged.external_url,
                completed_at,
                remote_snap_json,
                next_rev,
                next_updated_at,
                current.id,
            ],
        )
        .map_err(map_task_constraint)?;
        tasks.push(tx.query_row(
            &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1"),
            params![current.id],
            map_task_row,
        )?);
        if visible_changed {
            updated += 1;
        }
    }
    attach_items(&tx, &mut tasks)?;
    tx.commit()?;
    Ok((accepted, updated, tasks))
}
