use crate::error::AppError;
use crate::state::AppState;
use axum::extract::{Request, State};
use axum::http::HeaderMap;
use axum::middleware::Next;
use axum::response::Response;
use chrono::{DateTime, Duration, Utc};
use everything_domain::TokenScope;
use rusqlite::{Connection, params};
use serde_json::Value;
use sha2::{Digest, Sha256};
use std::collections::HashSet;
use subtle::ConstantTimeEq;
use uuid::Uuid;

const MIN_BEARER_LEN: usize = 32;
const LAST_USED_TOUCH_INTERVAL_SECS: i64 = 60;

#[derive(Debug, Clone)]
pub struct VerifiedToken {
    pub id: String,
    pub label: String,
    pub bound_device_id: Option<String>,
    scopes: HashSet<TokenScope>,
}

impl VerifiedToken {
    pub fn has_scope(&self, required: TokenScope) -> bool {
        self.scopes.contains(&TokenScope::Admin) || self.scopes.contains(&required)
    }

    pub fn require_scope(&self, required: TokenScope, name: &'static str) -> Result<(), AppError> {
        if self.has_scope(required) {
            Ok(())
        } else {
            Err(AppError::Forbidden(name))
        }
    }

    pub fn require_bound_device(&self, device_id: &str) -> Result<(), AppError> {
        if let Some(bound) = self.bound_device_id.as_deref()
            && bound.as_bytes().ct_eq(device_id.as_bytes()).unwrap_u8() != 1
        {
            return Err(AppError::Forbidden("device binding mismatch"));
        }
        Ok(())
    }
}

pub fn sha256_hex(input: &str) -> String {
    let mut hasher = Sha256::new();
    hasher.update(input.as_bytes());
    hex::encode(hasher.finalize())
}

pub fn extract_bearer(headers: &HeaderMap) -> Option<&str> {
    let raw = headers.get("authorization")?.to_str().ok()?.trim();
    let prefix = raw.get(..7)?;
    if !prefix.eq_ignore_ascii_case("bearer ") {
        return None;
    }
    let token = raw.get(7..)?.trim();
    if token.len() < MIN_BEARER_LEN || token.chars().any(char::is_whitespace) {
        return None;
    }
    Some(token)
}

pub fn parse_scopes_csv(raw: &str) -> Result<Vec<TokenScope>, AppError> {
    let mut scopes = Vec::new();
    for part in raw.split(',').map(str::trim).filter(|s| !s.is_empty()) {
        let scope: TokenScope = serde_json::from_value(Value::String(part.to_string()))
            .map_err(|_| AppError::BadRequest(format!("unknown token scope: {part}")))?;
        scopes.push(scope);
    }
    if scopes.is_empty() {
        return Err(AppError::BadRequest(
            "at least one scope is required".to_string(),
        ));
    }
    Ok(scopes)
}

pub fn issue_token(
    conn: &Connection,
    label: &str,
    scopes: &[TokenScope],
    bound_device_id: Option<&str>,
    expires_at: Option<&str>,
) -> Result<(String, String), AppError> {
    let label = label.trim();
    if label.is_empty() {
        return Err(AppError::BadRequest("token label is required".to_string()));
    }
    if scopes.is_empty() {
        return Err(AppError::BadRequest(
            "at least one scope is required".to_string(),
        ));
    }
    if let Some(exp) = expires_at {
        DateTime::parse_from_rfc3339(exp)
            .map_err(|_| AppError::BadRequest("expiresAt must be valid RFC3339".to_string()))?;
    }
    let bound = bound_device_id.map(str::trim).filter(|s| !s.is_empty());
    let mut random_bytes = [0u8; 32];
    random_bytes[..16].copy_from_slice(Uuid::new_v4().as_bytes());
    random_bytes[16..].copy_from_slice(Uuid::new_v4().as_bytes());
    let raw_token = format!("ev_{}", hex::encode(random_bytes));
    let id = Uuid::new_v4().to_string();
    let scopes_json = serde_json::to_string(scopes)
        .map_err(|err| AppError::Internal(format!("serialize scopes failed: {err}")))?;
    let now_iso = Utc::now().to_rfc3339();
    conn.execute(
        "INSERT INTO api_tokens (id, label, token_sha256, scopes_json, bound_device_id, expires_at, created_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7)",
        params![id, label, sha256_hex(&raw_token), scopes_json, bound, expires_at, now_iso],
    )?;
    Ok((id, raw_token))
}

fn verify_token_in_db(
    conn: &Connection,
    raw: &str,
    now: DateTime<Utc>,
) -> Result<(VerifiedToken, bool), AppError> {
    let hash = sha256_hex(raw);
    let mut stmt = conn.prepare_cached(
        "SELECT id, label, token_sha256, scopes_json, bound_device_id, expires_at, last_used_at
         FROM api_tokens
         WHERE token_sha256 = ?1 AND revoked_at IS NULL
         LIMIT 1",
    )?;
    let row = stmt.query_row([&hash], |r| {
        Ok((
            r.get::<_, String>(0)?,
            r.get::<_, String>(1)?,
            r.get::<_, String>(2)?,
            r.get::<_, String>(3)?,
            r.get::<_, Option<String>>(4)?,
            r.get::<_, Option<String>>(5)?,
            r.get::<_, Option<String>>(6)?,
        ))
    });
    let (id, label, stored_hash, scopes_json, bound_device_id, expires_at, last_used_at) = match row
    {
        Ok(values) => values,
        Err(rusqlite::Error::QueryReturnedNoRows) => return Err(AppError::Unauthorized),
        Err(err) => return Err(AppError::Db(err)),
    };
    if stored_hash.as_bytes().ct_eq(hash.as_bytes()).unwrap_u8() != 1 {
        return Err(AppError::Unauthorized);
    }
    if let Some(exp) = expires_at.as_deref() {
        let Ok(exp_dt) = DateTime::parse_from_rfc3339(exp) else {
            eprintln!("token {id} has invalid expires_at timestamp");
            return Err(AppError::Unauthorized);
        };
        if exp_dt.with_timezone(&Utc) <= now {
            return Err(AppError::Unauthorized);
        }
    }
    let parsed: Vec<TokenScope> = serde_json::from_str(&scopes_json)
        .map_err(|err| AppError::Internal(format!("invalid scopes_json for token {id}: {err}")))?;
    let should_touch = match last_used_at
        .as_deref()
        .and_then(|s| DateTime::parse_from_rfc3339(s).ok())
    {
        Some(prev) => {
            now.signed_duration_since(prev.with_timezone(&Utc))
                >= Duration::seconds(LAST_USED_TOUCH_INTERVAL_SECS)
        }
        None => true,
    };
    Ok((
        VerifiedToken {
            id,
            label,
            bound_device_id,
            scopes: parsed.into_iter().collect(),
        },
        should_touch,
    ))
}

fn touch_last_used(conn: &Connection, token_id: &str, now_iso: &str) -> Result<(), AppError> {
    let mut stmt = conn.prepare_cached("UPDATE api_tokens SET last_used_at = ?1 WHERE id = ?2")?;
    stmt.execute(params![now_iso, token_id])?;
    Ok(())
}

pub async fn require_auth(
    State(state): State<AppState>,
    mut req: Request,
    next: Next,
) -> Result<Response, AppError> {
    let raw = extract_bearer(req.headers())
        .ok_or(AppError::Unauthorized)?
        .to_string();
    let now = Utc::now();
    let (token, should_touch) = state
        .read(move |conn| verify_token_in_db(conn, &raw, now))
        .await?;
    if should_touch {
        let token_id = token.id.clone();
        let now_iso = now.to_rfc3339();
        if let Err(err) = state
            .write(move |conn| touch_last_used(conn, &token_id, &now_iso))
            .await
        {
            eprintln!(
                "failed to update token last_used_at: {}",
                err.public_message()
            );
        }
    }
    req.extensions_mut().insert(token);
    Ok(next.run(req).await)
}
