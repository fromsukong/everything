use crate::error::AppError;
use crate::features::para::mapper::{
    map_constraint, map_row, resolve_period, status_str, type_str,
};
use everything_domain::{ParaItem, ParaStatus, ParaType};
use rusqlite::{Connection, OptionalExtension, params};

const PARA_COLS: &str = "p.id, p.slug, p.title, p.type, p.original_type, p.status, p.parent_id, \
    p.role, p.drive_folder_id, p.github_repos_json, p.obsidian_path, p.review_cadence_days, \
    p.last_activity_at, p.last_reviewed_at, p.start_date, p.target_date, p.created_at, \
    p.updated_at, p.color, pi.updated_at";
const PARA_FROM: &str = "para_items p \
    LEFT JOIN para_images pi ON pi.para_item_id = p.id AND pi.deleted_at IS NULL";

#[derive(Debug)]
pub struct UpsertParaRow<'a> {
    pub id: &'a str,
    pub match_by_slug: bool,
    pub slug: &'a str,
    pub title: &'a str,
    pub r#type: ParaType,
    pub status: Option<ParaStatus>,
    pub parent_id: Option<&'a str>,
    pub role: Option<&'a str>,
    pub drive_folder_id: Option<&'a str>,
    pub github_repos: Option<&'a [String]>,
    pub obsidian_path: Option<&'a str>,
    pub review_cadence_days: Option<i64>,
    pub last_activity_at: Option<&'a str>,
    pub start_date: Option<Option<&'a str>>,
    pub target_date: Option<Option<&'a str>>,
    pub color: Option<Option<&'a str>>,
}

pub fn list(conn: &Connection, limit: i64) -> Result<Vec<ParaItem>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {PARA_COLS} FROM {PARA_FROM} WHERE p.deleted_at IS NULL ORDER BY p.type, p.title LIMIT ?1"
    ))?;
    let rows = stmt.query_map(params![limit], map_row)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn get_by_id(conn: &Connection, id: &str) -> Result<Option<ParaItem>, AppError> {
    let mut stmt = conn.prepare_cached(&format!(
        "SELECT {PARA_COLS} FROM {PARA_FROM} WHERE p.id = ?1 AND p.deleted_at IS NULL LIMIT 1"
    ))?;
    stmt.query_row(params![id], map_row)
        .optional()
        .map_err(AppError::from)
}

pub fn upsert(
    conn: &mut Connection,
    item: &UpsertParaRow<'_>,
    now_iso: &str,
) -> Result<(ParaItem, bool), AppError> {
    let repos_json = item
        .github_repos
        .map(serde_json::to_string)
        .transpose()
        .map_err(|err| AppError::Internal(format!("serialize github_repos failed: {err}")))?;
    let tx = conn.transaction()?;
    struct ExistingPara {
        id: String,
        deleted_at: Option<String>,
        start_date: Option<String>,
        target_date: Option<String>,
        color: Option<String>,
    }
    let map_existing = |r: &rusqlite::Row<'_>| -> rusqlite::Result<ExistingPara> {
        Ok(ExistingPara {
            id: r.get(0)?,
            deleted_at: r.get(1)?,
            start_date: r.get(2)?,
            target_date: r.get(3)?,
            color: r.get(4)?,
        })
    };
    let existing = if item.match_by_slug {
        tx.query_row(
            "SELECT id, deleted_at, start_date, target_date, color FROM para_items WHERE slug = ?1",
            params![item.slug],
            map_existing,
        )
        .optional()?
    } else {
        tx.query_row(
            "SELECT id, deleted_at, start_date, target_date, color FROM para_items WHERE id = ?1",
            params![item.id],
            map_existing,
        )
        .optional()?
    };
    let kind = type_str(item.r#type);
    let status = item.status.map(status_str);
    let (target_id, created) = match existing {
        None => {
            let (start_date, target_date) =
                resolve_period(item.start_date, item.target_date, None, None)?;
            let color = item.color.flatten();
            tx.execute(
                "INSERT INTO para_items (id, slug, title, type, original_type, status, parent_id,
                    role, drive_folder_id, github_repos_json, obsidian_path, review_cadence_days,
                    last_activity_at, last_reviewed_at, start_date, target_date, color, created_at, updated_at)
                 VALUES (?1, ?2, ?3, ?4, NULL, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, NULL, ?13, ?14, ?15, ?16, ?16)",
                params![
                    item.id, item.slug, item.title, kind, status.unwrap_or("active"),
                    item.parent_id, item.role, item.drive_folder_id,
                    repos_json.as_deref().unwrap_or("[]"), item.obsidian_path,
                    item.review_cadence_days.unwrap_or(14), item.last_activity_at,
                    start_date, target_date, color, now_iso,
                ],
            )
            .map_err(map_constraint)?;
            (item.id.to_string(), true)
        }
        Some(ExistingPara {
            deleted_at: Some(_),
            ..
        }) => {
            return Err(AppError::Conflict("para item is deleted".to_string()));
        }
        Some(ExistingPara {
            id: existing_id,
            deleted_at: None,
            start_date: existing_start,
            target_date: existing_target,
            color: existing_color,
        }) => {
            let (start_date, target_date) = resolve_period(
                item.start_date,
                item.target_date,
                existing_start.as_deref(),
                existing_target.as_deref(),
            )?;
            let color = item.color.unwrap_or(existing_color.as_deref());
            tx.execute(
                "UPDATE para_items SET slug = ?2, title = ?3, type = ?4,
                    status = COALESCE(?5, status), parent_id = COALESCE(?6, parent_id),
                    role = COALESCE(?7, role), drive_folder_id = COALESCE(?8, drive_folder_id),
                    github_repos_json = COALESCE(?9, github_repos_json),
                    obsidian_path = COALESCE(?10, obsidian_path),
                    review_cadence_days = COALESCE(?11, review_cadence_days),
                    last_activity_at = COALESCE(?12, last_activity_at),
                    start_date = ?13, target_date = ?14, color = ?15, updated_at = ?16
                 WHERE id = ?1 AND deleted_at IS NULL",
                params![
                    existing_id,
                    item.slug,
                    item.title,
                    kind,
                    status,
                    item.parent_id,
                    item.role,
                    item.drive_folder_id,
                    repos_json,
                    item.obsidian_path,
                    item.review_cadence_days,
                    item.last_activity_at,
                    start_date,
                    target_date,
                    color,
                    now_iso,
                ],
            )
            .map_err(map_constraint)?;
            (existing_id, false)
        }
    };
    let saved = tx.query_row(
        &format!("SELECT {PARA_COLS} FROM {PARA_FROM} WHERE p.id = ?1"),
        params![target_id],
        map_row,
    )?;
    tx.commit()?;
    Ok((saved, created))
}

pub fn archive(conn: &Connection, id: &str, now_iso: &str) -> Result<usize, AppError> {
    let mut stmt = conn.prepare_cached(
        "UPDATE para_items SET original_type = COALESCE(original_type, type),
                type = 'archive', status = 'archived', updated_at = ?1
         WHERE id = ?2 AND deleted_at IS NULL",
    )?;
    Ok(stmt.execute(params![now_iso, id])?)
}

pub fn mark_reviewed(conn: &Connection, id: &str, now_iso: &str) -> Result<usize, AppError> {
    let mut stmt = conn.prepare_cached(
        "UPDATE para_items SET last_reviewed_at = ?1, updated_at = ?1
         WHERE id = ?2 AND deleted_at IS NULL",
    )?;
    Ok(stmt.execute(params![now_iso, id])?)
}
