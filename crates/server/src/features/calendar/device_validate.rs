use crate::error::AppError;
use crate::features::calendar::device_dto::{
    ColorInput, DeviceCalendarInput, ValidatedCalendar, WindowBounds,
};
use crate::middleware::auth::sha256_hex;
use chrono::{Duration, FixedOffset, NaiveDate, NaiveTime, TimeZone, Utc};
use std::collections::HashSet;

pub const MAX_WINDOW_DAYS: i64 = 120;
pub const MAX_CALENDARS: usize = 300;
const MAX_DEVICE_ID_CHARS: usize = 128;
const MAX_CAL_NAME_CHARS: usize = 200;
const MAX_OWNER_CHARS: usize = 320;
const MAX_ACCOUNT_TYPE_CHARS: usize = 128;
const MAX_SPACE_ID_CHARS: usize = 128;
const OWNER_KEY_LEN: usize = 16;

pub(super) fn bkk_offset() -> Result<FixedOffset, AppError> {
    FixedOffset::east_opt(7 * 3600).ok_or_else(|| AppError::Internal("invalid offset".to_string()))
}

pub fn validate_device_id(raw: &str) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let count = trimmed.chars().count();
    if count == 0 || count > MAX_DEVICE_ID_CHARS || trimmed.chars().any(char::is_control) {
        return Err(AppError::BadRequest(format!(
            "deviceId must be 1..={MAX_DEVICE_ID_CHARS} non-control characters"
        )));
    }
    Ok(trimmed.to_string())
}

pub fn parse_window(from_raw: &str, to_raw: &str) -> Result<WindowBounds, AppError> {
    let from = parse_date(from_raw, "from")?;
    let to = parse_date(to_raw, "to")?;
    if to < from {
        return Err(AppError::BadRequest(
            "to must be on or after from".to_string(),
        ));
    }
    if (to - from).num_days() > MAX_WINDOW_DAYS {
        return Err(AppError::BadRequest(format!(
            "date window must be at most {MAX_WINDOW_DAYS} days"
        )));
    }
    let to_next = to
        .checked_add_signed(Duration::days(1))
        .ok_or_else(|| AppError::BadRequest("to date out of range".to_string()))?;
    let bkk = bkk_offset()?;
    let bkk_start_ms = bkk
        .from_local_datetime(&from.and_time(NaiveTime::MIN))
        .single()
        .ok_or_else(|| AppError::BadRequest("from date out of range".to_string()))?
        .timestamp_millis();
    let bkk_end_ms = bkk
        .from_local_datetime(&to_next.and_time(NaiveTime::MIN))
        .single()
        .ok_or_else(|| AppError::BadRequest("to date out of range".to_string()))?
        .timestamp_millis();
    let utc_start_ms = Utc
        .from_utc_datetime(&from.and_time(NaiveTime::MIN))
        .timestamp_millis();
    let utc_end_ms = Utc
        .from_utc_datetime(&to_next.and_time(NaiveTime::MIN))
        .timestamp_millis();
    Ok(WindowBounds {
        from: from.format("%Y-%m-%d").to_string(),
        to: to.format("%Y-%m-%d").to_string(),
        bkk_start_ms,
        bkk_end_ms,
        utc_start_ms,
        utc_end_ms,
    })
}

fn parse_date(raw: &str, field: &str) -> Result<NaiveDate, AppError> {
    let trimmed = raw.trim();
    if trimmed.len() != 10 {
        return Err(AppError::BadRequest(format!("{field} must be YYYY-MM-DD")));
    }
    NaiveDate::parse_from_str(trimmed, "%Y-%m-%d")
        .map_err(|_| AppError::BadRequest(format!("{field} must be YYYY-MM-DD")))
}

pub(super) fn validate_text(
    raw: &str,
    field: &str,
    min: usize,
    max: usize,
) -> Result<String, AppError> {
    let trimmed = raw.trim();
    let count = trimmed.chars().count();
    if count < min || count > max || trimmed.contains('\0') {
        return Err(AppError::BadRequest(format!(
            "{field} must be {min}..={max} characters without NUL bytes"
        )));
    }
    Ok(trimmed.to_string())
}

fn normalize_color(input: ColorInput) -> Result<String, AppError> {
    match input {
        ColorInput::Int(value) => {
            let rgb = (value as u64) & 0x00FF_FFFF;
            Ok(format!("#{rgb:06X}"))
        }
        ColorInput::Hex(raw) => {
            let hex = raw.trim().trim_start_matches('#');
            let rgb = match hex.len() {
                6 => hex,
                8 => &hex[2..],
                _ => return Err(AppError::BadRequest("invalid color value".to_string())),
            };
            if !rgb.bytes().all(|b| b.is_ascii_hexdigit()) {
                return Err(AppError::BadRequest("invalid color value".to_string()));
            }
            Ok(format!("#{}", rgb.to_ascii_uppercase()))
        }
    }
}

pub fn owner_key(owner_account: &str) -> String {
    let normalized = owner_account.trim().to_ascii_lowercase();
    let digest = sha256_hex(&normalized);
    digest.chars().take(OWNER_KEY_LEN).collect()
}

pub fn validate_calendars(
    raw: Vec<DeviceCalendarInput>,
) -> Result<(Vec<ValidatedCalendar>, HashSet<i64>), AppError> {
    if raw.len() > MAX_CALENDARS {
        return Err(AppError::BadRequest(format!(
            "calendars must contain at most {MAX_CALENDARS} entries"
        )));
    }
    let mut seen = HashSet::with_capacity(raw.len());
    let mut out = Vec::with_capacity(raw.len());
    for item in raw {
        if item.calendar_id < 0 || !seen.insert(item.calendar_id) {
            return Err(AppError::BadRequest(
                "calendarId must be non-negative and unique".to_string(),
            ));
        }
        let name = validate_text(&item.name, "calendar.name", 1, MAX_CAL_NAME_CHARS)?;
        let owner = validate_text(&item.owner_account, "ownerAccount", 0, MAX_OWNER_CHARS)?;
        let account_type =
            validate_text(&item.account_type, "accountType", 0, MAX_ACCOUNT_TYPE_CHARS)?;
        let space_id = item
            .space_id
            .map(|s| s.trim().to_string())
            .filter(|s| !s.is_empty())
            .map(|s| {
                if s.chars().count() > MAX_SPACE_ID_CHARS || s.chars().any(char::is_control) {
                    return Err(AppError::BadRequest(format!(
                        "spaceId must be at most {MAX_SPACE_ID_CHARS} non-control characters"
                    )));
                }
                Ok(s)
            })
            .transpose()?;
        let color_hex = normalize_color(item.color)?;
        out.push(ValidatedCalendar {
            calendar_id: item.calendar_id,
            name,
            color_hex,
            access_level: item.access_level,
            owner_key: owner_key(&owner),
            account_type,
            space_id,
            is_key: item.is_key,
        });
    }
    Ok((out, seen))
}
