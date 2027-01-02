//! Browser profile discovery and read-only history queries on a private copy.

use rusqlite::types::ValueRef;
use rusqlite::{Connection, OpenFlags, Row, params};
use std::collections::BTreeSet;
use std::ffi::OsString;
use std::fs;
use std::io;
use std::path::{Path, PathBuf};
use std::time::UNIX_EPOCH;

/// Chromium counts microseconds from 1601-01-01; this is 1970-01-01 on that clock.
const WEBKIT_EPOCH_OFFSET_US: i64 = 11_644_473_600_000_000;
const COPY_ATTEMPTS: usize = 3;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub(crate) enum Engine {
    Chromium,
    Firefox,
}

#[derive(Debug)]
pub(crate) struct Profile {
    pub(crate) browser: &'static str,
    pub(crate) engine: Engine,
    pub(crate) db: PathBuf,
}

pub(crate) struct Visit {
    pub(crate) id: i64,
    /// Microseconds since the Unix epoch.
    pub(crate) time_us: i64,
    pub(crate) url: String,
    pub(crate) title: String,
}

/// Finds native, snap and flatpak profiles under the given home.
pub(crate) fn discover(home: &Path, config_home: &Path) -> Vec<Profile> {
    use Engine::{Chromium, Firefox};
    let roots: [(&str, Engine, PathBuf); 13] = [
        ("chrome", Chromium, config_home.join("google-chrome")),
        ("chromium", Chromium, config_home.join("chromium")),
        (
            "brave",
            Chromium,
            config_home.join("BraveSoftware/Brave-Browser"),
        ),
        (
            "chromium",
            Chromium,
            home.join("snap/chromium/common/chromium"),
        ),
        (
            "brave",
            Chromium,
            home.join("snap/brave/current/.config/BraveSoftware/Brave-Browser"),
        ),
        (
            "chrome",
            Chromium,
            home.join(".var/app/com.google.Chrome/config/google-chrome"),
        ),
        (
            "chromium",
            Chromium,
            home.join(".var/app/org.chromium.Chromium/config/chromium"),
        ),
        (
            "brave",
            Chromium,
            home.join(".var/app/com.brave.Browser/config/BraveSoftware/Brave-Browser"),
        ),
        ("firefox", Firefox, home.join(".mozilla/firefox")),
        ("firefox", Firefox, config_home.join("mozilla/firefox")),
        (
            "firefox",
            Firefox,
            home.join("snap/firefox/common/.mozilla/firefox"),
        ),
        (
            "firefox",
            Firefox,
            home.join(".var/app/org.mozilla.firefox/.mozilla/firefox"),
        ),
        (
            "firefox",
            Firefox,
            home.join(".var/app/org.mozilla.firefox/config/mozilla/firefox"),
        ),
    ];
    let mut seen = BTreeSet::new();
    let mut profiles = Vec::new();
    for (browser, engine, root) in roots {
        let file = match engine {
            Chromium => "History",
            Firefox => "places.sqlite",
        };
        let Ok(entries) = fs::read_dir(&root) else {
            continue;
        };
        let mut dbs: Vec<PathBuf> = entries
            .filter_map(Result::ok)
            .map(|entry| entry.path().join(file))
            .filter(|db| db.is_file())
            .collect();
        dbs.sort();
        for db in dbs {
            if seen.insert(fs::canonicalize(&db).unwrap_or_else(|_| db.clone())) {
                profiles.push(Profile {
                    browser,
                    engine,
                    db,
                });
            }
        }
    }
    profiles
}

fn sibling(db: &Path, suffix: &str) -> PathBuf {
    let mut name = OsString::from(db.as_os_str());
    name.push(suffix);
    PathBuf::from(name)
}

/// Size and mtime of the database and its WAL; unchanged means nothing new to read.
pub(crate) fn stamp(db: &Path) -> String {
    let part = |path: &Path| {
        fs::metadata(path)
            .ok()
            .and_then(|meta| {
                let modified = meta.modified().ok()?.duration_since(UNIX_EPOCH).ok()?;
                Some(format!("{}:{}", meta.len(), modified.as_nanos()))
            })
            .unwrap_or_default()
    };
    format!("{}/{}", part(db), part(&sibling(db, "-wal")))
}

/// Copies the database (and WAL) into `scratch`, retrying while the browser is writing.
///
/// The rollback journal is left behind on purpose: Chromium keeps a write transaction
/// open, and a copied journal would stop a read-only open until it is rolled back.
pub(crate) fn copy_snapshot(db: &Path, scratch: &Path) -> io::Result<PathBuf> {
    let copy = scratch.join("history.sqlite");
    let (wal, wal_copy) = (sibling(db, "-wal"), sibling(&copy, "-wal"));
    for _ in 0..COPY_ATTEMPTS {
        for stale in [&copy, &wal_copy, &sibling(&copy, "-shm")] {
            match fs::remove_file(stale) {
                Err(err) if err.kind() != io::ErrorKind::NotFound => return Err(err),
                _ => {}
            }
        }
        let before = stamp(db);
        fs::copy(db, &copy)?;
        match fs::copy(&wal, &wal_copy) {
            Err(err) if err.kind() != io::ErrorKind::NotFound => return Err(err),
            _ => {}
        }
        if stamp(db) == before {
            return Ok(copy);
        }
    }
    Err(io::Error::other("database kept changing while copying"))
}

fn text(row: &Row<'_>, index: usize) -> rusqlite::Result<String> {
    Ok(match row.get_ref(index)? {
        ValueRef::Text(bytes) => String::from_utf8_lossy(bytes).into_owned(),
        _ => String::new(),
    })
}

/// Visits since `floor_us` that are newer than the cursor, plus the table's highest visit id.
///
/// Matching on id or time catches both back-dated synced rows and reused ids.
pub(crate) fn read_visits(
    copy: &Path,
    engine: Engine,
    floor_us: i64,
    last_id: i64,
    last_us: i64,
) -> rusqlite::Result<(Vec<Visit>, i64)> {
    let flags = OpenFlags::SQLITE_OPEN_READ_ONLY | OpenFlags::SQLITE_OPEN_NO_MUTEX;
    let conn = Connection::open_with_flags(copy, flags)?;
    let (sql, max_sql, offset) = match engine {
        Engine::Chromium => (
            "SELECT v.id, v.visit_time, u.url, u.title FROM visits v JOIN urls u ON u.id = v.url
             WHERE u.hidden = 0 AND v.visit_time >= ?1 AND (v.id > ?2 OR v.visit_time > ?3)
             ORDER BY v.visit_time, v.id",
            "SELECT COALESCE(MAX(id), 0) FROM visits",
            WEBKIT_EPOCH_OFFSET_US,
        ),
        Engine::Firefox => (
            "SELECT v.id, v.visit_date, p.url, p.title
             FROM moz_historyvisits v JOIN moz_places p ON p.id = v.place_id
             WHERE p.hidden = 0 AND v.visit_date >= ?1 AND (v.id > ?2 OR v.visit_date > ?3)
             ORDER BY v.visit_date, v.id",
            "SELECT COALESCE(MAX(id), 0) FROM moz_historyvisits",
            0,
        ),
    };
    let mut statement = conn.prepare(sql)?;
    let bounds = params![
        floor_us.saturating_add(offset),
        last_id,
        last_us.saturating_add(offset)
    ];
    let visits = statement
        .query_map(bounds, |row| {
            Ok(Visit {
                id: row.get(0)?,
                time_us: row.get::<_, i64>(1)?.saturating_sub(offset),
                url: text(row, 2)?,
                title: text(row, 3)?,
            })
        })?
        .collect::<rusqlite::Result<Vec<_>>>()?;
    let max_id = conn.query_row(max_sql, [], |row| row.get(0))?;
    Ok((visits, max_id))
}
