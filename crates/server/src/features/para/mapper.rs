use crate::error::AppError;
use everything_domain::{ParaItem, ParaStatus, ParaType};
use rusqlite::types::Type;
use rusqlite::{ErrorCode, Row};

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

pub(super) fn type_str(t: ParaType) -> &'static str {
    match t {
        ParaType::Project => "project",
        ParaType::Area => "area",
        ParaType::Resource => "resource",
        ParaType::Archive => "archive",
    }
}

pub(super) fn status_str(s: ParaStatus) -> &'static str {
    match s {
        ParaStatus::Active => "active",
        ParaStatus::Paused => "paused",
        ParaStatus::Done => "done",
        ParaStatus::Archived => "archived",
    }
}

pub(super) fn map_row(r: &Row<'_>) -> Result<ParaItem, rusqlite::Error> {
    let repos_json: String = r.get(9)?;
    let github_repos: Vec<String> = serde_json::from_str(&repos_json)
        .map_err(|err| rusqlite::Error::FromSqlConversionFailure(9, Type::Text, Box::new(err)))?;
    let original_type = match r.get::<_, Option<String>>(4)?.as_deref() {
        Some(raw) => Some(parse_type(raw, 4)?),
        None => None,
    };
    let image_updated_at: Option<String> = r.get(19)?;
    let has_image = image_updated_at.is_some();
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
        start_date: r.get(14)?,
        target_date: r.get(15)?,
        created_at: r.get(16)?,
        updated_at: r.get(17)?,
        color: r.get(18)?,
        has_image,
        image_updated_at,
    })
}

pub(super) fn resolve_period<'a>(
    start_patch: Option<Option<&'a str>>,
    target_patch: Option<Option<&'a str>>,
    existing_start: Option<&'a str>,
    existing_target: Option<&'a str>,
) -> Result<(Option<&'a str>, Option<&'a str>), AppError> {
    let start = match start_patch {
        None => existing_start,
        Some(v) => v,
    };
    let target = match target_patch {
        None => existing_target,
        Some(v) => v,
    };
    if let (Some(s), Some(t)) = (start, target)
        && t < s
    {
        return Err(AppError::BadRequest(
            "targetDate must be on or after startDate".to_string(),
        ));
    }
    Ok((start, target))
}

pub(super) fn map_constraint(err: rusqlite::Error) -> AppError {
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
