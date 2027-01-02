use crate::error::AppError;
use crate::features::profile::validate::ValidatedProfileInput;
use rusqlite::{Connection, OptionalExtension, TransactionBehavior, params};
use std::fmt;

#[derive(Default)]
pub struct ProfileRecord {
    pub birth_date: Option<String>,
    pub name: Option<String>,
    pub phone: Option<String>,
    pub email: Option<String>,
    pub location: Option<String>,
    pub purpose: Option<String>,
    pub photo_updated_at: Option<String>,
}

impl fmt::Debug for ProfileRecord {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ProfileRecord")
            .field(
                "birth_date",
                &self.birth_date.as_ref().map(|_| "<redacted>"),
            )
            .field("name", &self.name.as_ref().map(|_| "<redacted>"))
            .field("phone", &self.phone.as_ref().map(|_| "<redacted>"))
            .field("email", &self.email.as_ref().map(|_| "<redacted>"))
            .field("location", &self.location.as_ref().map(|_| "<redacted>"))
            .field("purpose", &self.purpose.as_ref().map(|_| "<redacted>"))
            .field("photo_updated_at", &self.photo_updated_at)
            .finish()
    }
}

fn load_photo_updated_at(conn: &Connection) -> Result<Option<String>, AppError> {
    conn.query_row(
        "SELECT updated_at FROM profile_photo WHERE id = 1 AND deleted_at IS NULL LIMIT 1",
        [],
        |r| r.get(0),
    )
    .optional()
    .map_err(AppError::from)
}

fn load_profile_row(conn: &Connection) -> Result<ProfileRecord, AppError> {
    let row = conn
        .query_row(
            "SELECT birth_date, name, phone, email, location, purpose FROM profile WHERE id = 1",
            [],
            |r| {
                Ok(ProfileRecord {
                    birth_date: r.get(0)?,
                    name: r.get(1)?,
                    phone: r.get(2)?,
                    email: r.get(3)?,
                    location: r.get(4)?,
                    purpose: r.get(5)?,
                    photo_updated_at: None,
                })
            },
        )
        .optional()?;
    let mut rec = row.unwrap_or_default();
    rec.photo_updated_at = load_photo_updated_at(conn)?;
    Ok(rec)
}

pub fn get_profile(conn: &Connection) -> Result<ProfileRecord, AppError> {
    load_profile_row(conn)
}

pub fn upsert_profile(
    conn: &mut Connection,
    input: &ValidatedProfileInput,
    now_iso: &str,
) -> Result<ProfileRecord, AppError> {
    let tx = conn.transaction_with_behavior(TransactionBehavior::Immediate)?;
    let existing = load_profile_row(&tx)?;
    let merged = ProfileRecord {
        birth_date: input.birth_date.clone().unwrap_or(existing.birth_date),
        name: input.name.clone().unwrap_or(existing.name),
        phone: input.phone.clone().unwrap_or(existing.phone),
        email: input.email.clone().unwrap_or(existing.email),
        location: input.location.clone().unwrap_or(existing.location),
        purpose: input.purpose.clone().unwrap_or(existing.purpose),
        photo_updated_at: existing.photo_updated_at,
    };
    tx.execute(
        "INSERT INTO profile (id, birth_date, name, phone, email, location, purpose, updated_at)
         VALUES (1, ?1, ?2, ?3, ?4, ?5, ?6, ?7)
         ON CONFLICT(id) DO UPDATE SET
           birth_date = excluded.birth_date,
           name = excluded.name,
           phone = excluded.phone,
           email = excluded.email,
           location = excluded.location,
           purpose = excluded.purpose,
           updated_at = excluded.updated_at",
        params![
            merged.birth_date,
            merged.name,
            merged.phone,
            merged.email,
            merged.location,
            merged.purpose,
            now_iso,
        ],
    )?;
    tx.commit()?;
    Ok(merged)
}
