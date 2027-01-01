use crate::error::AppError;
use crate::features::tasks::patch_repo::next_completed_at;
use crate::features::tasks::repo::{TASK_COLS, map_task_constraint, map_task_row, status_str};
use everything_domain::{ExternalTaskUpsert, Task, TaskStatus};
use rusqlite::{Connection, OptionalExtension, params};
use uuid::Uuid;

pub fn sync_external(
    conn: &mut Connection,
    items: &[ExternalTaskUpsert],
    now_iso: &str,
) -> Result<(usize, usize, Vec<Task>), AppError> {
    let tx = conn.transaction()?;
    let mut accepted = 0usize;
    let mut updated = 0usize;
    let mut tasks = Vec::with_capacity(items.len());
    let find_sql = format!(
        "SELECT {TASK_COLS} FROM tasks
         WHERE external_source = ?1 AND external_id = ?2 AND deleted_at IS NULL LIMIT 1"
    );
    for item in items {
        let prio = item.priority.unwrap_or(3);
        let existing = tx
            .query_row(
                &find_sql,
                params![item.external_source, item.external_id],
                map_task_row,
            )
            .optional()?;
        let Some(current) = existing else {
            let id = Uuid::new_v4().to_string();
            let completed_at = (item.status == TaskStatus::Done).then_some(now_iso);
            tx.execute(
                "INSERT INTO tasks (
                    id, title, notes, status, priority, estimate_minutes,
                    para_item_id, due_date, rev, created_at, completed_at,
                    external_source, external_id, external_url, updated_at
                 ) VALUES (?1, ?2, ?3, ?4, ?5, NULL, ?6, NULL, 0, ?7, ?8, ?9, ?10, ?11, ?7)",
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
        let is_changed = current.title != item.title
            || current.notes != item.notes
            || current.status != item.status
            || current.priority != prio
            || current.para_item_id != item.para_item_id
            || current.external_url.as_deref() != Some(item.external_url.as_str());
        if !is_changed {
            tasks.push(current);
            continue;
        }
        let completed_at = next_completed_at(
            current.status,
            current.completed_at.as_deref(),
            item.status,
            now_iso,
        );
        tx.execute(
            "UPDATE tasks
             SET title = ?1, notes = ?2, status = ?3, priority = ?4, para_item_id = ?5,
                 external_url = ?6, completed_at = ?7, rev = rev + 1, updated_at = ?8
             WHERE id = ?9",
            params![
                item.title,
                item.notes,
                status_str(item.status),
                prio,
                item.para_item_id,
                item.external_url,
                completed_at,
                now_iso,
                current.id,
            ],
        )
        .map_err(map_task_constraint)?;
        tasks.push(tx.query_row(
            &format!("SELECT {TASK_COLS} FROM tasks WHERE id = ?1"),
            params![current.id],
            map_task_row,
        )?);
        updated += 1;
    }
    tx.commit()?;
    Ok((accepted, updated, tasks))
}
