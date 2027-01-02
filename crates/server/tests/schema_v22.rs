//! Migration test from schema v21 to v22 with existing rows preserved.

use everything_server::db::{self, schema_v22};
use rusqlite::Connection;

type TestResult = Result<(), Box<dyn std::error::Error>>;

#[test]
fn migrates_from_v21_preserving_existing_rows_and_is_idempotent() -> TestResult {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "PRAGMA foreign_keys = ON;
         CREATE TABLE contacts (
           id TEXT PRIMARY KEY,
           display_name TEXT NOT NULL,
           note TEXT,
           created_at TEXT NOT NULL,
           updated_at TEXT NOT NULL,
           deleted_at TEXT
         );
         CREATE TABLE para_items (
           id TEXT PRIMARY KEY,
           slug TEXT NOT NULL UNIQUE,
           title TEXT NOT NULL,
           type TEXT NOT NULL,
           original_type TEXT,
           status TEXT NOT NULL,
           parent_id TEXT,
           role TEXT,
           drive_folder_id TEXT,
           github_repos_json TEXT NOT NULL DEFAULT '[]',
           obsidian_path TEXT,
           review_cadence_days INTEGER NOT NULL DEFAULT 14,
           last_activity_at TEXT,
           last_reviewed_at TEXT,
           start_date TEXT,
           target_date TEXT,
           created_at TEXT NOT NULL,
           deleted_at TEXT,
           updated_at TEXT NOT NULL
         );
         CREATE TABLE plan_blocks (
           id TEXT PRIMARY KEY,
           title TEXT NOT NULL,
           task_id TEXT,
           para_item_id TEXT,
           start_iso TEXT NOT NULL,
           end_iso TEXT NOT NULL,
           repeat_rule TEXT,
           rev INTEGER NOT NULL DEFAULT 0,
           deleted_at TEXT,
           updated_at TEXT NOT NULL
         );
         CREATE TABLE profile (
           id INTEGER PRIMARY KEY CHECK (id = 1),
           birth_date TEXT,
           updated_at TEXT NOT NULL
         );
         INSERT INTO contacts (id, display_name, created_at, updated_at)
           VALUES ('c-1', 'Sample Friend', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z');
         INSERT INTO para_items (id, slug, title, type, status, created_at, updated_at)
           VALUES ('p-1', 'sample', 'Sample Project', 'project', 'active', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z');
         INSERT INTO plan_blocks (id, title, start_iso, end_iso, repeat_rule, rev, updated_at)
           VALUES ('b-1', 'Morning Focus', '2027-01-01T09:00:00+07:00', '2027-01-01T10:00:00+07:00', 'daily', 1, '2027-01-01T00:00:00Z');
         INSERT INTO profile (id, birth_date, updated_at)
           VALUES (1, '1995-05-20', '2027-01-01T00:00:00Z');
         PRAGMA user_version = 21;",
    )?;

    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 22);

    // Existing rows are preserved with NULL new columns.
    let (title, repeat_until, place_id): (String, Option<String>, Option<String>) = conn
        .query_row(
            "SELECT title, repeat_until, place_id FROM plan_blocks WHERE id = 'b-1'",
            [],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
        )?;
    assert_eq!(title, "Morning Focus");
    assert_eq!(repeat_until, None);
    assert_eq!(place_id, None);

    let (para_title, color): (String, Option<String>) = conn.query_row(
        "SELECT title, color FROM para_items WHERE id = 'p-1'",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    assert_eq!(para_title, "Sample Project");
    assert_eq!(color, None);

    let profile: [Option<String>; 5] = conn.query_row(
        "SELECT birth_date, name, phone, email, location FROM profile WHERE id = 1",
        [],
        |r| Ok([r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?, r.get(4)?]),
    )?;
    assert_eq!(profile[0].as_deref(), Some("1995-05-20"));
    assert_eq!(&profile[1..], &[None, None, None, None]);

    // Re-running migrations and forcing v22 step is idempotent.
    db::migrations::apply(&conn)?;
    schema_v22::apply_if_needed(&conn, 21)?;

    // All new tables accept rows under foreign keys.
    conn.execute(
        "INSERT INTO routines (id, title, color, days_json, start_time, end_time, created_at, updated_at)
         VALUES ('r-1', 'Deep Work', '#112233', '[1,2,3]', '09:00', '12:00', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z')",
        [],
    )?;
    conn.execute(
        "INSERT INTO places (id, name, maps_url, lat, lng, note, created_at, updated_at)
         VALUES ('pl-1', 'North Park', 'https://maps.example.test/p', 10.5, 100.5, 'Bench', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z')",
        [],
    )?;
    conn.execute(
        "INSERT INTO place_residents (place_id, contact_id, created_at, updated_at)
         VALUES ('pl-1', 'c-1', '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z')",
        [],
    )?;
    conn.execute(
        "INSERT INTO para_images (para_item_id, mime, bytes, updated_at)
         VALUES ('p-1', 'image/png', X'89504E470D0A1A0A', '2027-01-01T00:00:00Z')",
        [],
    )?;
    conn.execute(
        "INSERT INTO profile_photo (id, mime, bytes, updated_at)
         VALUES (1, 'image/jpeg', X'FFD8FF', '2027-01-01T00:00:00Z')",
        [],
    )?;
    Ok(())
}

#[test]
fn v22_handles_partial_columns_safely() -> TestResult {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE plan_blocks (id TEXT PRIMARY KEY, repeat_until TEXT);
         CREATE TABLE profile (id INTEGER PRIMARY KEY CHECK (id = 1), name TEXT);
         PRAGMA user_version = 21;",
    )?;
    schema_v22::apply_if_needed(&conn, 21)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 22);
    conn.execute(
        "INSERT INTO plan_blocks (id, repeat_until, place_id) VALUES ('b-2', '2027-02-01', NULL)",
        [],
    )?;
    conn.execute(
        "INSERT INTO profile (id, name, phone, email, location) VALUES (1, 'A', 'B', 'C', 'D')",
        [],
    )?;
    Ok(())
}
