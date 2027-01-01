use crate::db;
use crate::error::AppError;
use crate::middleware::auth::{issue_token, parse_scopes_csv};
pub use crate::middleware::token_grant::grant_scopes;
use chrono::Utc;
use rusqlite::{Connection, params};
use serde::Serialize;
use serde_json::json;
use std::path::Path;

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct TokenInfo {
    pub id: String,
    pub label: String,
    pub scopes: Vec<String>,
    pub bound_device_id: Option<String>,
    pub expires_at: Option<String>,
    pub last_used_at: Option<String>,
    pub revoked_at: Option<String>,
    pub created_at: String,
}

#[derive(Debug, Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct RevokeResult {
    pub id: String,
    pub label: String,
    pub revoked_at: String,
    pub already_revoked: bool,
}

pub fn list_tokens(conn: &Connection) -> Result<Vec<TokenInfo>, AppError> {
    let mut stmt = conn.prepare(
        "SELECT id, label, scopes_json, bound_device_id, expires_at,
                last_used_at, revoked_at, created_at
         FROM api_tokens
         ORDER BY created_at DESC, id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, Option<String>>(3)?,
            r.get::<_, Option<String>>(4)?,
            r.get::<_, Option<String>>(5)?,
            r.get::<_, Option<String>>(6)?,
            r.get::<_, String>(7)?,
        ))
    })?;
    let mut tokens = Vec::new();
    for row in rows {
        let (
            id,
            label,
            scopes_json,
            bound_device_id,
            expires_at,
            last_used_at,
            revoked_at,
            created_at,
        ) = row?;
        let scopes: Vec<String> = serde_json::from_str(&scopes_json)
            .map_err(|e| AppError::Internal(format!("invalid scopes_json for token {id}: {e}")))?;
        tokens.push(TokenInfo {
            id,
            label,
            scopes,
            bound_device_id,
            expires_at,
            last_used_at,
            revoked_at,
            created_at,
        });
    }
    Ok(tokens)
}

pub fn revoke_token(conn: &mut Connection, target: &str) -> Result<RevokeResult, AppError> {
    let needle = target.trim();
    if needle.is_empty() {
        return Err(AppError::BadRequest(
            "token name or id is required".to_string(),
        ));
    }
    let tx = conn.transaction()?;
    let by_id: Vec<(String, String, Option<String>)> = {
        let mut stmt = tx.prepare("SELECT id, label, revoked_at FROM api_tokens WHERE id = ?1")?;
        stmt.query_map(params![needle], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?
            .collect::<Result<Vec<_>, _>>()?
    };
    let matches = if !by_id.is_empty() {
        by_id
    } else {
        let mut stmt = tx.prepare(
            "SELECT id, label, revoked_at FROM api_tokens WHERE label = ?1 ORDER BY created_at DESC",
        )?;
        stmt.query_map(params![needle], |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)))?
            .collect::<Result<Vec<_>, _>>()?
    };
    if matches.is_empty() {
        return Err(AppError::NotFound(format!("token not found: {needle}")));
    }
    let active: Vec<&(String, String, Option<String>)> = matches
        .iter()
        .filter(|(_, _, revoked_at)| revoked_at.is_none())
        .collect();
    let result = match active.as_slice() {
        [(id, label, _)] => {
            let now_iso = Utc::now().to_rfc3339();
            tx.execute(
                "UPDATE api_tokens SET revoked_at = ?1 WHERE id = ?2",
                params![now_iso, id],
            )?;
            RevokeResult {
                id: id.clone(),
                label: label.clone(),
                revoked_at: now_iso,
                already_revoked: false,
            }
        }
        [] => {
            let (id, label, revoked_at) = &matches[0];
            RevokeResult {
                id: id.clone(),
                label: label.clone(),
                revoked_at: revoked_at.clone().unwrap_or_default(),
                already_revoked: true,
            }
        }
        many => {
            let ids: Vec<&str> = many.iter().map(|(id, _, _)| id.as_str()).collect();
            return Err(AppError::Conflict(format!(
                "multiple active tokens match label '{needle}'; specify id: {}",
                ids.join(", ")
            )));
        }
    };
    tx.commit()?;
    Ok(result)
}

pub fn run_cli(
    db_path: &Path,
    cmd: &str,
    args: &[String],
) -> Result<(), Box<dyn std::error::Error>> {
    match cmd {
        "issue-token" => {
            let [label, scopes_raw, rest @ ..] = args else {
                return Err(
                    "usage: everything-server issue-token <label> <scopes> [device_id]".into(),
                );
            };
            let scopes = parse_scopes_csv(scopes_raw).map_err(|e| e.public_message())?;
            let conn = db::open_sqlite(db_path)?;
            let dev = rest.first().map(String::as_str);
            let (id, raw) =
                issue_token(&conn, label, &scopes, dev, None).map_err(|e| e.public_message())?;
            db::checkpoint_wal(&conn)?;
            println!("{}", json!({ "id": id, "token": raw }));
            Ok(())
        }
        "list-tokens" => {
            if !args.is_empty() {
                return Err("usage: everything-server list-tokens".into());
            }
            let conn = db::open_sqlite(db_path)?;
            let tokens = list_tokens(&conn).map_err(|e| e.public_message())?;
            println!(
                "{}",
                serde_json::to_string_pretty(&json!({ "tokens": tokens }))?
            );
            Ok(())
        }
        "grant-scope" => {
            let [target, scopes_raw] = args else {
                return Err("usage: everything-server grant-scope <name-or-id> <scopes>".into());
            };
            let scopes = parse_scopes_csv(scopes_raw).map_err(|e| e.public_message())?;
            let mut conn = db::open_sqlite(db_path)?;
            let info = grant_scopes(&mut conn, target, &scopes).map_err(|e| e.public_message())?;
            db::checkpoint_wal(&conn)?;
            println!("{}", serde_json::to_string(&info)?);
            Ok(())
        }
        "revoke-token" => {
            let [target] = args else {
                return Err("usage: everything-server revoke-token <name-or-id>".into());
            };
            let mut conn = db::open_sqlite(db_path)?;
            let res = revoke_token(&mut conn, target).map_err(|e| e.public_message())?;
            db::checkpoint_wal(&conn)?;
            println!("{}", serde_json::to_string(&res)?);
            Ok(())
        }
        _ => Err(format!("unknown token command: {cmd}").into()),
    }
}
