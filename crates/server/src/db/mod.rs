pub mod migrations;
pub mod schema_base;
pub mod schema_v10;
pub mod schema_v11;
pub mod schema_v12;
pub mod schema_v13;
pub mod schema_v14;
pub mod schema_v15;
mod schema_v16;
pub mod schema_v17;
pub mod schema_v18;
pub mod schema_v19;
pub mod schema_v20;
pub mod schema_v21;
pub mod schema_v22;
pub mod schema_v23;
pub mod schema_v3;
pub mod schema_v4;
pub mod schema_v5;
pub mod schema_v6;
pub mod schema_v7;
pub mod schema_v8;
pub mod schema_v9;
pub mod seed;

use rusqlite::{Connection, OpenFlags};
use std::fs;
use std::path::Path;

pub fn open_sqlite(path: &Path) -> Result<Connection, Box<dyn std::error::Error>> {
    if let Some(parent) = path.parent()
        && !parent.as_os_str().is_empty()
    {
        fs::create_dir_all(parent)?;
    }
    let conn = Connection::open(path)?;
    enforce_file_permissions(path)?;
    configure_writer(&conn)?;
    migrations::apply(&conn)?;
    Ok(conn)
}

/// Opens a dedicated writer connection and a read-only reader connection for WAL concurrency.
pub fn open_pool(path: &Path) -> Result<(Connection, Connection), Box<dyn std::error::Error>> {
    let writer = open_sqlite(path)?;
    let reader = Connection::open_with_flags(
        path,
        OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX,
    )?;
    configure_reader(&reader)?;
    Ok((writer, reader))
}

pub fn open_in_memory() -> Result<Connection, rusqlite::Error> {
    let conn = Connection::open_in_memory()?;
    configure_writer(&conn)?;
    migrations::apply(&conn)?;
    Ok(conn)
}

pub fn checkpoint_wal(conn: &Connection) -> Result<(), rusqlite::Error> {
    let (busy, _log, _checkpointed): (i64, i64, i64) =
        conn.query_row("PRAGMA wal_checkpoint(TRUNCATE);", [], |r| {
            Ok((r.get(0)?, r.get(1)?, r.get(2)?))
        })?;
    if busy != 0 {
        eprintln!("wal checkpoint completed with busy={busy}");
    }
    Ok(())
}

fn configure_writer(conn: &Connection) -> Result<(), rusqlite::Error> {
    conn.execute_batch(
        "PRAGMA journal_mode = WAL;
         PRAGMA synchronous = NORMAL;
         PRAGMA foreign_keys = ON;
         PRAGMA busy_timeout = 5000;
         PRAGMA wal_autocheckpoint = 1000;
         PRAGMA temp_store = MEMORY;
         PRAGMA cache_size = -8000;",
    )
}

fn configure_reader(conn: &Connection) -> Result<(), rusqlite::Error> {
    conn.execute_batch(
        "PRAGMA query_only = ON;
         PRAGMA foreign_keys = ON;
         PRAGMA busy_timeout = 5000;
         PRAGMA temp_store = MEMORY;
         PRAGMA cache_size = -8000;",
    )
}

#[cfg(unix)]
fn enforce_file_permissions(path: &Path) -> Result<(), Box<dyn std::error::Error>> {
    use std::os::unix::fs::PermissionsExt;
    fs::set_permissions(path, fs::Permissions::from_mode(0o600))?;
    Ok(())
}

#[cfg(not(unix))]
fn enforce_file_permissions(_path: &Path) -> Result<(), Box<dyn std::error::Error>> {
    Ok(())
}
