//! Schema v21 migration tests from a minimal v20 database with existing rows.

use everything_server::db;
use rusqlite::{Connection, params};
use std::error::Error;

type TestResult<T = ()> = Result<T, Box<dyn Error>>;

#[derive(Debug, PartialEq, Eq)]
struct ContactRow {
    display_name: String,
    handle: Option<String>,
    email: Option<String>,
    phone: Option<String>,
    org: Option<String>,
    notes: Option<String>,
    deleted_at: Option<String>,
    created_at: String,
    updated_at: String,
    relationship: Option<String>,
    how_met: Option<String>,
    first_met_on: Option<String>,
    birthday: Option<String>,
}

#[derive(Debug, PartialEq, Eq)]
struct GoalRow {
    id: String,
    title: String,
    note: Option<String>,
    area_id: Option<String>,
    start_date: String,
    target_date: Option<String>,
    measure_kind: String,
    measure_params: String,
    steps: String,
    status: String,
    created_at: String,
    updated_at: String,
    deleted_at: Option<String>,
}

fn read_contact(conn: &Connection, id: &str) -> TestResult<ContactRow> {
    Ok(conn.query_row(
        "SELECT display_name, handle, email, phone, org, notes, deleted_at, created_at, updated_at,
                relationship, how_met, first_met_on, birthday
         FROM contacts WHERE id = ?1",
        [id],
        |r| {
            Ok(ContactRow {
                display_name: r.get(0)?,
                handle: r.get(1)?,
                email: r.get(2)?,
                phone: r.get(3)?,
                org: r.get(4)?,
                notes: r.get(5)?,
                deleted_at: r.get(6)?,
                created_at: r.get(7)?,
                updated_at: r.get(8)?,
                relationship: r.get(9)?,
                how_met: r.get(10)?,
                first_met_on: r.get(11)?,
                birthday: r.get(12)?,
            })
        },
    )?)
}

fn read_goal(conn: &Connection, id: &str) -> TestResult<GoalRow> {
    Ok(conn.query_row(
        "SELECT id, title, note, area_id, start_date, target_date, measure_kind,
                measure_params, steps, status, created_at, updated_at, deleted_at
         FROM goals WHERE id = ?1",
        [id],
        |r| {
            Ok(GoalRow {
                id: r.get(0)?,
                title: r.get(1)?,
                note: r.get(2)?,
                area_id: r.get(3)?,
                start_date: r.get(4)?,
                target_date: r.get(5)?,
                measure_kind: r.get(6)?,
                measure_params: r.get(7)?,
                steps: r.get(8)?,
                status: r.get(9)?,
                created_at: r.get(10)?,
                updated_at: r.get(11)?,
                deleted_at: r.get(12)?,
            })
        },
    )?)
}

fn build_v20() -> TestResult<Connection> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "PRAGMA foreign_keys = ON;

         CREATE TABLE contacts (
           id TEXT PRIMARY KEY,
           display_name TEXT NOT NULL,
           handle TEXT,
           email TEXT,
           phone TEXT,
           org TEXT,
           para_item_id TEXT,
           notes TEXT,
           deleted_at TEXT,
           created_at TEXT NOT NULL,
           updated_at TEXT NOT NULL
         );

         CREATE TABLE plan_blocks (id TEXT PRIMARY KEY);

         CREATE TABLE goals (
           id TEXT PRIMARY KEY,
           title TEXT NOT NULL,
           note TEXT,
           area_id TEXT,
           start_date TEXT NOT NULL,
           target_date TEXT,
           measure_kind TEXT NOT NULL CHECK (measure_kind IN ('none', 'weight', 'save', 'spend', 'habit')),
           measure_params TEXT NOT NULL,
           steps TEXT NOT NULL,
           status TEXT NOT NULL CHECK (status IN ('active', 'done', 'dropped')),
           created_at TEXT NOT NULL,
           updated_at TEXT NOT NULL,
           deleted_at TEXT
         );

         CREATE INDEX idx_goals_active
           ON goals (status, created_at, id)
           WHERE deleted_at IS NULL;

         PRAGMA user_version = 20;",
    )?;
    conn.execute(
        "INSERT INTO contacts (id, display_name, handle, email, phone, org, para_item_id,
            notes, deleted_at, created_at, updated_at)
         VALUES (?1, ?2, ?3, ?4, ?5, ?6, NULL, ?7, NULL, ?8, ?9)",
        params![
            "c-keep",
            "Keep Person",
            "@keep",
            "keep@example.invalid",
            "000-000-0000",
            "Example Org",
            "old note",
            "2026-01-01T00:00:00Z",
            "2026-01-02T00:00:00Z",
        ],
    )?;
    conn.execute(
        "INSERT INTO contacts (id, display_name, handle, email, phone, org, para_item_id,
            notes, deleted_at, created_at, updated_at)
         VALUES (?1, ?2, NULL, NULL, NULL, NULL, NULL, NULL, NULL, ?3, ?4)",
        params![
            "c-two",
            "Second Person",
            "2026-01-03T00:00:00Z",
            "2026-01-03T00:00:00Z",
        ],
    )?;
    conn.execute(
        "INSERT INTO goals (
            id, title, note, area_id, start_date, target_date, measure_kind,
            measure_params, steps, status, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, ?3, NULL, ?4, ?5, ?6, ?7, ?8, ?9, ?10, ?11, NULL)",
        params![
            "g-one",
            "First goal",
            "note one",
            "2026-01-01",
            "2026-03-01",
            "weight",
            "{\"targetKg\":70.0}",
            "[{\"id\":\"s1\",\"title\":\"Step\",\"done\":true}]",
            "active",
            "2026-01-01T00:00:00Z",
            "2026-01-02T00:00:00Z",
        ],
    )?;
    conn.execute(
        "INSERT INTO goals (
            id, title, note, area_id, start_date, target_date, measure_kind,
            measure_params, steps, status, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, NULL, ?3, ?4, NULL, ?5, ?6, ?7, ?8, ?9, ?10, ?11)",
        params![
            "g-deleted",
            "Deleted goal",
            "area-x",
            "2026-02-01",
            "save",
            "{\"targetSatang\":40000}",
            "[]",
            "dropped",
            "2026-02-01T00:00:00Z",
            "2026-02-02T00:00:00Z",
            "2026-02-03T00:00:00Z",
        ],
    )?;
    Ok(conn)
}

#[test]
fn v21_migration_preserves_rows_and_adds_constraints() -> TestResult {
    let conn = build_v20()?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 23);

    // Existing contacts survive with new nullable columns.
    let contact = read_contact(&conn, "c-keep")?;
    assert_eq!(
        contact,
        ContactRow {
            display_name: "Keep Person".to_string(),
            handle: Some("@keep".to_string()),
            email: Some("keep@example.invalid".to_string()),
            phone: Some("000-000-0000".to_string()),
            org: Some("Example Org".to_string()),
            notes: Some("old note".to_string()),
            deleted_at: None,
            created_at: "2026-01-01T00:00:00Z".to_string(),
            updated_at: "2026-01-02T00:00:00Z".to_string(),
            relationship: None,
            how_met: None,
            first_met_on: None,
            birthday: None,
        }
    );

    // Existing goals survive the table rebuild; the partial index is recreated.
    let g_one = read_goal(&conn, "g-one")?;
    assert_eq!(
        g_one,
        GoalRow {
            id: "g-one".to_string(),
            title: "First goal".to_string(),
            note: Some("note one".to_string()),
            area_id: None,
            start_date: "2026-01-01".to_string(),
            target_date: Some("2026-03-01".to_string()),
            measure_kind: "weight".to_string(),
            measure_params: "{\"targetKg\":70.0}".to_string(),
            steps: "[{\"id\":\"s1\",\"title\":\"Step\",\"done\":true}]".to_string(),
            status: "active".to_string(),
            created_at: "2026-01-01T00:00:00Z".to_string(),
            updated_at: "2026-01-02T00:00:00Z".to_string(),
            deleted_at: None,
        }
    );
    let g_deleted = read_goal(&conn, "g-deleted")?;
    assert_eq!(g_deleted.measure_kind, "save");
    assert_eq!(g_deleted.status, "dropped");
    assert_eq!(
        g_deleted.deleted_at.as_deref(),
        Some("2026-02-03T00:00:00Z")
    );
    let goal_count: i64 = conn.query_row("SELECT COUNT(*) FROM goals;", [], |r| r.get(0))?;
    assert_eq!(goal_count, 2);

    let index_sql: String = conn.query_row(
        "SELECT sql FROM sqlite_master WHERE type = 'index' AND name = 'idx_goals_active'",
        [],
        |r| r.get(0),
    )?;
    assert!(index_sql.contains("ON goals"));
    assert!(index_sql.contains("deleted_at IS NULL"));
    let people_index: i64 = conn.query_row(
        "SELECT COUNT(*) FROM sqlite_master
         WHERE type = 'index' AND name = 'idx_plan_block_people_contact'",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(people_index, 1);

    // Career measure is allowed by the rebuilt CHECK; unknown kinds are rejected.
    conn.execute(
        "INSERT INTO goals (
            id, title, note, area_id, start_date, target_date, measure_kind,
            measure_params, steps, status, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, NULL, NULL, ?3, NULL, 'career', ?4, '[]', 'active', ?5, ?6, NULL)",
        params![
            "g-career",
            "Career goal",
            "2026-01-01",
            "{\"roleId\":\"r-one\"}",
            "2026-01-04T00:00:00Z",
            "2026-01-04T00:00:00Z",
        ],
    )?;
    let bad_measure = conn.execute(
        "INSERT INTO goals (
            id, title, note, area_id, start_date, target_date, measure_kind,
            measure_params, steps, status, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, NULL, NULL, ?3, NULL, 'bogus', '{}', '[]', 'active', ?4, ?5, NULL)",
        params![
            "g-bad-kind",
            "Bad goal",
            "2026-01-01",
            "2026-01-04T00:00:00Z",
            "2026-01-04T00:00:00Z",
        ],
    );
    assert!(bad_measure.is_err());
    let bad_status = conn.execute(
        "INSERT INTO goals (
            id, title, note, area_id, start_date, target_date, measure_kind,
            measure_params, steps, status, created_at, updated_at, deleted_at
         ) VALUES (?1, ?2, NULL, NULL, ?3, NULL, 'none', '{}', '[]', 'bogus', ?4, ?5, NULL)",
        params![
            "g-bad-status",
            "Bad goal",
            "2026-01-01",
            "2026-01-04T00:00:00Z",
            "2026-01-04T00:00:00Z",
        ],
    );
    assert!(bad_status.is_err());

    // contact_photos constraints: mime CHECK, single-column primary key, contact FK.
    conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/jpeg', ?2, ?3, NULL)",
        params![
            "c-keep",
            vec![0xFFu8, 0xD8, 0xFF, 0xE0],
            "2026-01-05T00:00:00Z"
        ],
    )?;
    conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/webp', ?2, ?3, NULL)",
        params![
            "c-two",
            vec![b'R', b'I', b'F', b'F'],
            "2026-01-05T00:00:00Z"
        ],
    )?;
    let bad_mime = conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/gif', ?2, ?3, NULL)",
        params!["c-other", vec![1u8, 2, 3], "2026-01-05T00:00:00Z"],
    );
    assert!(bad_mime.is_err());
    let dup_photo = conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/png', ?2, ?3, NULL)",
        params![
            "c-keep",
            vec![0x89u8, 0x50, 0x4E, 0x47],
            "2026-01-05T00:00:00Z"
        ],
    );
    assert!(dup_photo.is_err());
    let photo_fk = conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/png', ?2, ?3, NULL)",
        params![
            "no-such-contact",
            vec![0x89u8, 0x50, 0x4E, 0x47],
            "2026-01-05T00:00:00Z"
        ],
    );
    assert!(photo_fk.is_err());
    let bad_bytes = conn.execute(
        "INSERT INTO contact_photos (contact_id, mime, bytes, updated_at, deleted_at)
         VALUES (?1, 'image/png', NULL, ?2, NULL)",
        params!["c-keep", "2026-01-05T00:00:00Z"],
    );
    assert!(bad_bytes.is_err());

    // plan_block_people constraints: composite primary key and both FKs.
    conn.execute("INSERT INTO plan_blocks (id) VALUES (?1)", ["b-one"])?;
    conn.execute(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)",
        params![
            "b-one",
            "c-keep",
            "2026-01-05T00:00:00Z",
            "2026-01-05T00:00:00Z"
        ],
    )?;
    conn.execute(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)",
        params![
            "b-one",
            "c-two",
            "2026-01-05T00:00:00Z",
            "2026-01-05T00:00:00Z"
        ],
    )?;
    let dup_people = conn.execute(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)",
        params![
            "b-one",
            "c-keep",
            "2026-01-05T00:00:00Z",
            "2026-01-05T00:00:00Z"
        ],
    );
    assert!(dup_people.is_err());
    let block_fk = conn.execute(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)",
        params![
            "no-such-block",
            "c-keep",
            "2026-01-05T00:00:00Z",
            "2026-01-05T00:00:00Z"
        ],
    );
    assert!(block_fk.is_err());
    let people_contact_fk = conn.execute(
        "INSERT INTO plan_block_people (block_id, contact_id, created_at, updated_at, deleted_at)
         VALUES (?1, ?2, ?3, ?4, NULL)",
        params![
            "b-one",
            "no-such-contact",
            "2026-01-05T00:00:00Z",
            "2026-01-05T00:00:00Z"
        ],
    );
    assert!(people_contact_fk.is_err());

    // Re-applying the v21 step is safe and preserves all rows, including career goals.
    db::schema_v21::apply_if_needed(&conn, 20)?;
    let version_after: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version_after, 21);
    assert_eq!(read_contact(&conn, "c-keep")?, contact);
    assert_eq!(read_goal(&conn, "g-one")?, g_one);
    assert_eq!(read_goal(&conn, "g-deleted")?, g_deleted);
    let career = read_goal(&conn, "g-career")?;
    assert_eq!(career.measure_kind, "career");
    assert_eq!(career.measure_params, "{\"roleId\":\"r-one\"}");
    let photos: i64 = conn.query_row("SELECT COUNT(*) FROM contact_photos;", [], |r| r.get(0))?;
    assert_eq!(photos, 2);
    let people: i64 =
        conn.query_row("SELECT COUNT(*) FROM plan_block_people;", [], |r| r.get(0))?;
    assert_eq!(people, 2);
    let goals_after: i64 = conn.query_row("SELECT COUNT(*) FROM goals;", [], |r| r.get(0))?;
    assert_eq!(goals_after, 3);
    Ok(())
}
