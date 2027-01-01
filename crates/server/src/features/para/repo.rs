use crate::error::AppError;
use everything_domain::{ParaItem, ParaStatus, ParaType};
use rusqlite::types::Type;
use rusqlite::{Connection, ErrorCode, OptionalExtension, Row, params};

fn invalid_enum(col: usize, label: &str, raw: String) -> rusqlite::Error {
    let err = std::io::Error::new(
        std::io::ErrorKind::InvalidData,
        format!("invalid {label}: {raw}"),
    );
    rusqlite::Error::FromSqlConversionFailure(col, Type::Text, Box::new(err))
}

fn parse_type(raw: &str, col: usize) -> Result<ParaType, rusqlite::Error> {
    match raw {
        "project" => Ok(ParaType::Project),
        "area" => Ok(ParaType::Area),
        "resource" => Ok(ParaType::Resource),
        "archive" => Ok(ParaType::Archive),
        other => Err(invalid_enum(col, "para type", other.to_string())),
    }
}

fn parse_status(raw: &str, col: usize) -> Result<ParaStatus, rusqlite::Error> {
    match raw {
        "active" => Ok(ParaStatus::Active),
        "paused" => Ok(ParaStatus::Paused),
        "done" => Ok(ParaStatus::Done),
        "archived" => Ok(ParaStatus::Archived),
        other => Err(invalid_enum(col, "para status", other.to_string())),
    }
}

fn type_str(t: ParaType) -> &'static str {
    match t {
        ParaType::Project => "project",
        ParaType::Area => "area",
        ParaType::Resource => "resource",
        ParaType::Archive => "archive",
    }
}

fn status_str(s: ParaStatus) -> &'static str {
    match s {
        ParaStatus::Active => "active",
        ParaStatus::Paused => "paused",
        ParaStatus::Done => "done",
        ParaStatus::Archived => "archived",
    }
}

fn map_row(r: &Row<'_>) -> Result<ParaItem, rusqlite::Error> {
    let repos_json: String = r.get(9)?;
    let github_repos: Vec<String> = serde_json::from_str(&repos_json)
        .map_err(|err| rusqlite::Error::FromSqlConversionFailure(9, Type::Text, Box::new(err)))?;
    let original_type = match r.get::<_, Option<String>>(4)?.as_deref() {
        Some(raw) => Some(parse_type(raw, 4)?),
        None => None,
    };
    Ok(ParaItem {
        id: r.get(0)?,
        slug: r.get(1)?,
        title: r.get(2)?,
        r#type: parse_type(&r.get::<_, String>(3)?, 3)?,
        original_type,
        status: parse_status(&r.get::<_, String>(5)?, 5)?,
        parent_id: r.get(6)?,
        role: r.get(7)?,
        drive_folder_id: r.get(8)?,
        github_repos,
        obsidian_path: r.get(10)?,
        review_cadence_days: r.get(11)?,
        last_activity_at: r.get(12)?,
        last_reviewed_at: r.get(13)?,
        created_at: r.get(14)?,
        updated_at: r.get(15)?,
    })
}

fn map_constraint(err: rusqlite::Error) -> AppError {
    if let rusqlite::Error::SqliteFailure(sqlite_err, _) = &err
        && sqlite_err.code == ErrorCode::ConstraintViolation
    {
        return match sqlite_err.extended_code {
            rusqlite::ffi::SQLITE_CONSTRAINT_FOREIGNKEY => {
                AppError::BadRequest("referenced parentId does not exist".to_string())
            }
            _ => AppError::Conflict("para item constraint conflict".to_string()),
        };
    }
    AppError::Db(err)
}

pub fn list(conn: &Connection, limit: i64) -> Result<Vec<ParaItem>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, slug, title, type, original_type, status, parent_id, role, drive_folder_id,
                github_repos_json, obsidian_path, review_cadence_days, last_activity_at,
                last_reviewed_at, created_at, updated_at
         FROM para_items WHERE deleted_at IS NULL ORDER BY type, title LIMIT ?1",
    )?;
    let rows = stmt.query_map(params![limit], map_row)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn upsert(
    conn: &mut Connection,
    item: &ParaItem,
    now_iso: &str,
) -> Result<(ParaItem, bool), AppError> {
    let repos_json = serde_json::to_string(&item.github_repos)
        .map_err(|err| AppError::Internal(format!("serialize github_repos failed: {err}")))?;
    let tx = conn.transaction()?;
    let existing: Option<Option<String>> = tx
        .query_row(
            "SELECT deleted_at FROM para_items WHERE id = ?1",
            params![item.id],
            |r| r.get(0),
        )
        .optional()?;
    let kind = type_str(item.r#type);
    let status = status_str(item.status);
    let created =
        match existing {
            None => {
                tx.execute(
                "INSERT INTO para_items (id, slug, title, type, original_type, status, parent_id,
                    role, drive_folder_id, github_repos_json, obsidian_path, review_cadence_days,
                    last_activity_at, last_reviewed_at, created_at, updated_at)
                 VALUES (?1, ?2, ?3, ?4, NULL, ?5, ?6, ?7, ?8, ?9, ?10, ?11, ?12, NULL, ?13, ?13)",
                params![
                    item.id, item.slug, item.title, kind, status, item.parent_id, item.role,
                    item.drive_folder_id, repos_json, item.obsidian_path, item.review_cadence_days,
                    item.last_activity_at, now_iso,
                ],
            )
            .map_err(map_constraint)?;
                true
            }
            Some(Some(_)) => return Err(AppError::Conflict("para item is deleted".to_string())),
            Some(None) => {
                tx.execute(
                    "UPDATE para_items SET slug = ?2, title = ?3, type = ?4, status = ?5,
                    parent_id = ?6, role = ?7, drive_folder_id = ?8, github_repos_json = ?9,
                    obsidian_path = ?10, review_cadence_days = ?11, last_activity_at = ?12,
                    updated_at = ?13
                 WHERE id = ?1 AND deleted_at IS NULL",
                    params![
                        item.id,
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
                        now_iso,
                    ],
                )
                .map_err(map_constraint)?;
                false
            }
        };
    let saved = tx.query_row(
        "SELECT id, slug, title, type, original_type, status, parent_id, role, drive_folder_id,
                github_repos_json, obsidian_path, review_cadence_days, last_activity_at,
                last_reviewed_at, created_at, updated_at
         FROM para_items WHERE id = ?1",
        params![item.id],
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
