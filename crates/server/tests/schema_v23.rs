//! Migration test from schema v22 to v23 preserving profile rows.

use everything_server::db::{self, schema_v23};
use rusqlite::Connection;

type TestResult = Result<(), Box<dyn std::error::Error>>;

#[test]
fn migrates_from_v22_adding_purpose_column_idempotently() -> TestResult {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE profile (
           id INTEGER PRIMARY KEY CHECK (id = 1),
           birth_date TEXT,
           name TEXT,
           phone TEXT,
           email TEXT,
           location TEXT,
           updated_at TEXT NOT NULL
         );
         INSERT INTO profile (id, birth_date, name, updated_at)
           VALUES (1, '1995-05-20', 'Sample Owner', '2027-01-01T00:00:00Z');
         PRAGMA user_version = 22;",
    )?;

    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 23);

    let (birth_date, name, purpose): (Option<String>, Option<String>, Option<String>) = conn
        .query_row(
            "SELECT birth_date, name, purpose FROM profile WHERE id = 1",
            [],
            |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?)),
        )?;
    assert_eq!(birth_date.as_deref(), Some("1995-05-20"));
    assert_eq!(name.as_deref(), Some("Sample Owner"));
    assert_eq!(purpose, None);

    conn.execute(
        "UPDATE profile SET purpose = 'Stay curious\nHelp others' WHERE id = 1",
        [],
    )?;
    db::migrations::apply(&conn)?;
    schema_v23::apply_if_needed(&conn, 22)?;
    let saved: Option<String> =
        conn.query_row("SELECT purpose FROM profile WHERE id = 1", [], |r| r.get(0))?;
    assert_eq!(saved.as_deref(), Some("Stay curious\nHelp others"));
    Ok(())
}
