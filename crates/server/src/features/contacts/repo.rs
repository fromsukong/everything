use crate::error::AppError;
use everything_domain::Contact;
use rusqlite::{Connection, OptionalExtension, Row, params};
use std::fmt;

#[derive(Clone, PartialEq, Eq)]
pub struct ContactRecord {
    pub id: String,
    pub name: String,
    pub note: Option<String>,
    pub relationship: Option<String>,
    pub how_met: Option<String>,
    pub first_met_on: Option<String>,
    pub birthday: Option<String>,
    pub photo_updated_at: Option<String>,
}

impl fmt::Debug for ContactRecord {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ContactRecord")
            .field("id", &self.id)
            .field("name", &"<redacted>")
            .field("note", &self.note.as_ref().map(|_| "<redacted>"))
            .field("has_photo", &self.photo_updated_at.is_some())
            .finish_non_exhaustive()
    }
}

const RECORD_SELECT: &str = "SELECT c.id, c.display_name, c.notes, c.relationship, \
    c.how_met, c.first_met_on, c.birthday, p.updated_at \
    FROM contacts c \
    LEFT JOIN contact_photos p ON p.contact_id = c.id AND p.deleted_at IS NULL";

fn map_record(r: &Row<'_>) -> Result<ContactRecord, rusqlite::Error> {
    Ok(ContactRecord {
        id: r.get(0)?,
        name: r.get(1)?,
        note: r.get(2)?,
        relationship: r.get(3)?,
        how_met: r.get(4)?,
        first_met_on: r.get(5)?,
        birthday: r.get(6)?,
        photo_updated_at: r.get(7)?,
    })
}

pub fn list_active_contacts(conn: &Connection) -> Result<Vec<Contact>, AppError> {
    let mut stmt = conn.prepare_cached(
        "SELECT id, display_name, notes FROM contacts
         WHERE deleted_at IS NULL
         ORDER BY LOWER(display_name) ASC, id ASC",
    )?;
    let rows = stmt.query_map([], |r| {
        Ok(Contact {
            id: r.get(0)?,
            name: r.get(1)?,
            note: r.get(2)?,
        })
    })?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn list_contact_records(conn: &Connection) -> Result<Vec<ContactRecord>, AppError> {
    let sql = format!(
        "{RECORD_SELECT} WHERE c.deleted_at IS NULL \
         ORDER BY LOWER(c.display_name) ASC, c.id ASC"
    );
    let mut stmt = conn.prepare_cached(&sql)?;
    let rows = stmt.query_map([], map_record)?;
    rows.collect::<Result<Vec<_>, _>>().map_err(AppError::from)
}

pub fn contact_exists(conn: &Connection, id: &str) -> Result<bool, AppError> {
    let found: Option<i64> = conn
        .query_row(
            "SELECT 1 FROM contacts WHERE id = ?1 AND deleted_at IS NULL LIMIT 1",
            params![id],
            |r| r.get(0),
        )
        .optional()?;
    Ok(found.is_some())
}

pub fn load_contact_any(conn: &Connection, id: &str) -> Result<Option<ContactRecord>, AppError> {
    let sql = format!("{RECORD_SELECT} WHERE c.id = ?1 LIMIT 1");
    conn.query_row(&sql, params![id], map_record)
        .optional()
        .map_err(AppError::from)
}

pub fn load_active_contact_record(
    conn: &Connection,
    id: &str,
) -> Result<Option<ContactRecord>, AppError> {
    let sql = format!("{RECORD_SELECT} WHERE c.id = ?1 AND c.deleted_at IS NULL LIMIT 1");
    conn.query_row(&sql, params![id], map_record)
        .optional()
        .map_err(AppError::from)
}

pub fn upsert_contact_record(
    conn: &Connection,
    record: &ContactRecord,
    now_iso: &str,
) -> Result<(), AppError> {
    conn.execute(
        "INSERT INTO contacts (
           id, display_name, notes, relationship, how_met, first_met_on, birthday,
           created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, ?3, ?4, ?5, ?6, ?7, ?8, ?8, NULL)
         ON CONFLICT (id) DO UPDATE SET
           display_name = excluded.display_name,
           notes = excluded.notes,
           relationship = excluded.relationship,
           how_met = excluded.how_met,
           first_met_on = excluded.first_met_on,
           birthday = excluded.birthday,
           updated_at = excluded.updated_at,
           deleted_at = NULL",
        params![
            record.id,
            record.name,
            record.note,
            record.relationship,
            record.how_met,
            record.first_met_on,
            record.birthday,
            now_iso,
        ],
    )?;
    Ok(())
}

pub fn soft_delete_contact(conn: &Connection, id: &str, now_iso: &str) -> Result<bool, AppError> {
    let changed = conn.execute(
        "UPDATE contacts SET deleted_at = ?2, updated_at = ?2
         WHERE id = ?1 AND deleted_at IS NULL",
        params![id, now_iso],
    )?;
    Ok(changed > 0)
}
