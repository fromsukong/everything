use crate::error::AppError;
use serde_json::Value;
use std::collections::HashSet;

pub const MAX_ID_CHARS: usize = 128;
pub const MAX_NAME_CHARS: usize = 120;
pub const MAX_MAPS_URL_CHARS: usize = 2000;
pub const MAX_NOTE_CHARS: usize = 2000;
pub const MAX_RESIDENTS: usize = 30;

pub fn validate_id(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    if s.is_empty()
        || s.len() > MAX_ID_CHARS
        || s.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest(
            "id must be 1..=128 non-whitespace characters".to_string(),
        ));
    }
    Ok(s.to_string())
}

pub fn validate_name(raw: &str) -> Result<String, AppError> {
    let s = raw.trim();
    let count = s.chars().count();
    if count == 0 || count > MAX_NAME_CHARS || s.chars().any(char::is_control) {
        return Err(AppError::BadRequest(
            "name must be 1..=120 non-control characters".to_string(),
        ));
    }
    Ok(s.to_string())
}

pub fn validate_maps_url_patch(
    raw: Option<Option<String>>,
) -> Result<Option<Option<String>>, AppError> {
    let Some(opt) = raw else {
        return Ok(None);
    };
    let Some(text) = opt else {
        return Ok(Some(None));
    };
    let s = text.trim();
    if s.is_empty() {
        return Ok(Some(None));
    }
    if s.chars().count() > MAX_MAPS_URL_CHARS
        || s.chars().any(|c| c.is_control() || c.is_whitespace())
    {
        return Err(AppError::BadRequest(
            "mapsUrl must be an http(s) URL up to 2000 characters".to_string(),
        ));
    }
    let rest = s
        .strip_prefix("https://")
        .or_else(|| s.strip_prefix("http://"))
        .ok_or_else(|| {
            AppError::BadRequest("mapsUrl must start with http:// or https://".to_string())
        })?;
    let host = rest.split(['/', '?', '#']).next().unwrap_or("");
    if host.is_empty() {
        return Err(AppError::BadRequest(
            "mapsUrl must include a host".to_string(),
        ));
    }
    Ok(Some(Some(s.to_string())))
}

pub fn validate_coord_patch(
    raw: Option<Option<Value>>,
    field: &'static str,
    min: f64,
    max: f64,
) -> Result<Option<Option<f64>>, AppError> {
    let Some(opt) = raw else {
        return Ok(None);
    };
    let Some(val) = opt else {
        return Ok(Some(None));
    };
    match val {
        Value::Null => Ok(Some(None)),
        Value::String(s) if s.trim().is_empty() => Ok(Some(None)),
        Value::Number(n) => {
            let v = n
                .as_f64()
                .ok_or_else(|| AppError::BadRequest(format!("{field} must be a valid number")))?;
            if !v.is_finite() || v < min || v > max {
                return Err(AppError::BadRequest(format!(
                    "{field} must be between {min} and {max}"
                )));
            }
            Ok(Some(Some(v)))
        }
        _ => Err(AppError::BadRequest(format!(
            "{field} must be a number between {min} and {max}, or null"
        ))),
    }
}

pub fn validate_note_patch(
    raw: Option<Option<String>>,
) -> Result<Option<Option<String>>, AppError> {
    let Some(opt) = raw else {
        return Ok(None);
    };
    let Some(text) = opt else {
        return Ok(Some(None));
    };
    let s = text.trim();
    if s.is_empty() {
        return Ok(Some(None));
    }
    if s.chars().count() > MAX_NOTE_CHARS
        || s.chars()
            .any(|c| c.is_control() && !matches!(c, '\n' | '\r'))
    {
        return Err(AppError::BadRequest(
            "note must be at most 2000 characters".to_string(),
        ));
    }
    Ok(Some(Some(s.to_string())))
}

pub fn validate_contact_ids_patch(
    raw: Option<Option<Vec<String>>>,
) -> Result<Option<Vec<String>>, AppError> {
    let Some(opt) = raw else {
        return Ok(None);
    };
    let Some(ids) = opt else {
        return Ok(Some(Vec::new()));
    };
    if ids.len() > MAX_RESIDENTS {
        return Err(AppError::BadRequest(format!(
            "contactIds must contain at most {MAX_RESIDENTS} entries"
        )));
    }
    let mut seen = HashSet::with_capacity(ids.len());
    let mut out = Vec::with_capacity(ids.len());
    for raw_id in ids {
        let s = raw_id.trim();
        let count = s.chars().count();
        if count == 0 || count > 200 || s.chars().any(char::is_control) {
            return Err(AppError::BadRequest("contactId is invalid".to_string()));
        }
        if seen.insert(s.to_string()) {
            out.push(s.to_string());
        }
    }
    Ok(Some(out))
}
