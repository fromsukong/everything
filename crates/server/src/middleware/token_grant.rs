use crate::error::AppError;
use crate::middleware::tokens::TokenInfo;
use everything_domain::TokenScope;
use rusqlite::{Connection, params};

type TokenRow = (
    String,
    String,
    String,
    Option<String>,
    Option<String>,
    Option<String>,
    Option<String>,
    String,
);

const TOKEN_COLS: &str = "id, label, scopes_json, bound_device_id, expires_at, \
    last_used_at, revoked_at, created_at";

pub fn grant_scopes(
    conn: &mut Connection,
    target: &str,
    new_scopes: &[TokenScope],
) -> Result<TokenInfo, AppError> {
    let needle = target.trim();
    if needle.is_empty() {
        return Err(AppError::BadRequest(
            "token name or id is required".to_string(),
        ));
    }
    if new_scopes.is_empty() {
        return Err(AppError::BadRequest(
            "at least one scope is required".to_string(),
        ));
    }
    let tx = conn.transaction()?;
    let by_id = find_rows(&tx, "id", needle)?;
    let matches = if !by_id.is_empty() {
        by_id
    } else {
        find_rows(&tx, "label", needle)?
    };
    if matches.is_empty() {
        return Err(AppError::NotFound(format!("token not found: {needle}")));
    }
    let active: Vec<&TokenRow> = matches.iter().filter(|row| row.6.is_none()).collect();
    let row = match active.as_slice() {
        [single] => *single,
        [] => {
            return Err(AppError::Conflict(format!("token is revoked: {needle}")));
        }
        many => {
            let ids: Vec<&str> = many.iter().map(|r| r.0.as_str()).collect();
            return Err(AppError::Conflict(format!(
                "multiple active tokens match label '{needle}'; specify id: {}",
                ids.join(", ")
            )));
        }
    };
    let mut merged: Vec<TokenScope> = serde_json::from_str(&row.2)
        .map_err(|e| AppError::Internal(format!("invalid scopes_json for token {}: {e}", row.0)))?;
    for scope in new_scopes {
        if !merged.contains(scope) {
            merged.push(scope.clone());
        }
    }
    let scopes_json = serde_json::to_string(&merged)
        .map_err(|e| AppError::Internal(format!("serialize scopes failed: {e}")))?;
    tx.execute(
        "UPDATE api_tokens SET scopes_json = ?1 WHERE id = ?2",
        params![scopes_json, row.0],
    )?;
    let scopes: Vec<String> = serde_json::from_str(&scopes_json)
        .map_err(|e| AppError::Internal(format!("decode scopes failed: {e}")))?;
    let info = TokenInfo {
        id: row.0.clone(),
        label: row.1.clone(),
        scopes,
        bound_device_id: row.3.clone(),
        expires_at: row.4.clone(),
        last_used_at: row.5.clone(),
        revoked_at: row.6.clone(),
        created_at: row.7.clone(),
    };
    tx.commit()?;
    Ok(info)
}

fn find_rows(conn: &Connection, col: &str, needle: &str) -> Result<Vec<TokenRow>, AppError> {
    let sql =
        format!("SELECT {TOKEN_COLS} FROM api_tokens WHERE {col} = ?1 ORDER BY created_at DESC");
    let mut stmt = conn.prepare(&sql)?;
    let rows = stmt.query_map(params![needle], |r| {
        Ok((
            r.get(0)?,
            r.get(1)?,
            r.get(2)?,
            r.get(3)?,
            r.get(4)?,
            r.get(5)?,
            r.get(6)?,
            r.get(7)?,
        ))
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}
