//! Whole passes against fixture profiles in a temp dir and a loopback fake server.

use super::collect::{Dirs, Report, run_pass};
use super::state::Sample;
use chrono::{DateTime, Utc};
use everything_client::{ClientConfig, EverythingClient};
use rusqlite::{Connection, params};
use serde_json::{Value, json};
use std::error::Error;
use std::fs;
use std::io::{BufRead, BufReader, Read, Write};
use std::net::TcpListener;
use std::path::PathBuf;
use std::sync::mpsc::{Receiver, channel};
use std::time::Duration;
use uuid::Uuid;

type TestResult = Result<(), Box<dyn Error>>;

const WEBKIT_OFFSET_US: i64 = 11_644_473_600_000_000;
const DAY_US: i64 = 86_400_000_000;
const CHROME_DB: &str = ".config/google-chrome/Default/History";
const FIREFOX_DB: &str = "snap/firefox/common/.mozilla/firefox/abc.default/places.sqlite";

struct Fixture {
    root: PathBuf,
}

impl Fixture {
    fn new() -> Result<Self, Box<dyn Error>> {
        let root = std::env::temp_dir().join(format!("ev-activity-test-{}", Uuid::new_v4()));
        fs::create_dir_all(root.join("home"))?;
        Ok(Self { root })
    }

    fn dirs(&self) -> Dirs {
        Dirs {
            home: self.root.join("home"),
            config_home: self.root.join("home/.config"),
            state: self.root.join("state"),
            machine_id: Some("fixture-machine".to_string()),
        }
    }

    fn database(&self, relative: &str, schema: &str) -> Result<Connection, Box<dyn Error>> {
        let path = self.root.join("home").join(relative);
        if let Some(parent) = path.parent() {
            fs::create_dir_all(parent)?;
        }
        let conn = Connection::open(path)?;
        conn.execute_batch(schema)?;
        Ok(conn)
    }

    fn chrome(&self) -> Result<Connection, Box<dyn Error>> {
        self.database(
            CHROME_DB,
            "CREATE TABLE urls (id INTEGER PRIMARY KEY, url TEXT, title TEXT, hidden INTEGER);
             CREATE TABLE visits (id INTEGER PRIMARY KEY, url INTEGER, visit_time INTEGER);",
        )
    }
}

impl Drop for Fixture {
    fn drop(&mut self) {
        let _ = fs::remove_dir_all(&self.root);
    }
}

fn now() -> DateTime<Utc> {
    DateTime::from_timestamp(1_800_000_000, 0).unwrap_or_default()
}

fn chrome_visit(
    conn: &Connection,
    id: i64,
    url: &str,
    title: &str,
    age_us: i64,
    hidden: bool,
) -> rusqlite::Result<()> {
    conn.execute(
        "INSERT INTO urls VALUES (?1, ?2, ?3, ?4)",
        params![id, url, title, hidden],
    )?;
    let time = now().timestamp_micros() - age_us + WEBKIT_OFFSET_US;
    conn.execute("INSERT INTO visits VALUES (?1, ?1, ?2)", params![id, time])?;
    Ok(())
}

/// Answers one request per reply and hands each request body back.
fn server(replies: Vec<(u16, Value)>) -> Result<(String, Receiver<Value>), Box<dyn Error>> {
    let listener = TcpListener::bind("127.0.0.1:0")?;
    let url = format!("http://{}", listener.local_addr()?);
    let (send, receive) = channel();
    std::thread::spawn(move || -> std::io::Result<()> {
        for (status, reply) in replies {
            let (stream, _) = listener.accept()?;
            let mut reader = BufReader::new(stream);
            let mut length = 0;
            loop {
                let mut line = String::new();
                reader.read_line(&mut line)?;
                if line.trim().is_empty() {
                    break;
                }
                if let Some((name, value)) = line.split_once(':')
                    && name.eq_ignore_ascii_case("content-length")
                {
                    length = value.trim().parse().unwrap_or(0);
                }
            }
            let mut body = vec![0; length];
            reader.read_exact(&mut body)?;
            let _ = send.send(serde_json::from_slice(&body)?);
            let text = reply.to_string();
            write!(
                reader.get_mut(),
                "HTTP/1.1 {status} X\r\nContent-Type: application/json\r\n\
                 Content-Length: {}\r\nConnection: close\r\n\r\n{text}",
                text.len()
            )?;
        }
        Ok(())
    });
    Ok((url, receive))
}

fn ok_reply() -> (u16, Value) {
    (
        200,
        json!({"accepted": 1, "duplicates": 0, "rejectedIds": []}),
    )
}

fn pass(fixture: &Fixture, sample: Option<Sample>, url: &str) -> std::io::Result<Report> {
    run_pass(&fixture.dirs(), sample, now(), || {
        Ok(EverythingClient::new(ClientConfig {
            base_url: url.to_string(),
            token: "test-token".to_string(),
        }))
    })
}

fn events(body: &Value) -> Vec<Value> {
    body["events"].as_array().cloned().unwrap_or_default()
}

fn next_body(receive: &Receiver<Value>) -> Result<Value, Box<dyn Error>> {
    Ok(receive.recv_timeout(Duration::from_secs(5))?)
}

const ACTIVE: Sample = Sample {
    idle_ms: 10,
    locked: false,
};

#[test]
fn collects_cleans_uploads_and_then_only_sends_what_is_new() -> TestResult {
    let fixture = Fixture::new()?;
    let chrome = fixture.chrome()?;
    chrome_visit(
        &chrome,
        1,
        "https://u:p@example.com/old",
        "Old",
        8 * DAY_US,
        false,
    )?;
    chrome_visit(
        &chrome,
        2,
        "https://u:p@example.com/a?k=v#f",
        "Page",
        DAY_US,
        false,
    )?;
    chrome_visit(&chrome, 3, "chrome://settings/", "Settings", DAY_US, false)?;
    chrome_visit(&chrome, 4, "https://example.com/frame", "Ad", DAY_US, true)?;

    // Left open in WAL mode so the rows exist only in the -wal file.
    let firefox = fixture.database(
        FIREFOX_DB,
        "PRAGMA journal_mode = WAL; PRAGMA wal_autocheckpoint = 0;
         CREATE TABLE moz_places (id INTEGER PRIMARY KEY, url TEXT, title TEXT, hidden INTEGER);
         CREATE TABLE moz_historyvisits
             (id INTEGER PRIMARY KEY, place_id INTEGER, visit_date INTEGER);",
    )?;
    firefox.execute(
        "INSERT INTO moz_places VALUES (1, 'http://example.org/ff?s=1', NULL, 0)",
        [],
    )?;
    firefox.execute(
        "INSERT INTO moz_historyvisits VALUES (1, 1, ?1)",
        [now().timestamp_micros() - 1_000_000],
    )?;

    let (url, receive) = server(vec![ok_reply(), ok_reply()])?;
    let report = pass(&fixture, Some(ACTIVE), &url)?;
    assert!(report.state_changed && report.unreadable.is_empty());
    assert_eq!((report.web_new, report.uploaded.pending), (2, 0));

    let body = next_body(&receive)?;
    assert_eq!(body["deviceId"], report.device_id.as_str());
    let sent = events(&body);
    assert_eq!(sent.len(), 3);
    assert_eq!(sent[0]["kind"], "laptop");
    assert_eq!(sent[0]["data"], json!({"state": "active"}));
    assert_eq!(
        sent[1]["data"],
        json!({"url": "https://example.com/a", "title": "Page", "browser": "chrome"})
    );
    assert_eq!(
        sent[2]["data"],
        json!({"url": "http://example.org/ff", "title": "", "browser": "firefox"})
    );
    assert_eq!(sent[1]["occurredAt"], "2027-01-14T15:00:00+07:00");

    // Nothing changed: no request at all.
    let quiet = pass(&fixture, Some(ACTIVE), &url)?;
    assert!(!quiet.state_changed);
    assert_eq!(quiet.web_new, 0);

    chrome_visit(&chrome, 5, "https://example.com/new", "New", 0, false)?;
    assert_eq!(pass(&fixture, Some(ACTIVE), &url)?.web_new, 1);
    let sent = events(&next_body(&receive)?);
    assert_eq!(sent.len(), 1);
    assert_eq!(sent[0]["data"]["url"], "https://example.com/new");
    Ok(())
}

#[test]
fn re_reading_history_repeats_the_same_ids() -> TestResult {
    let fixture = Fixture::new()?;
    chrome_visit(
        &fixture.chrome()?,
        1,
        "https://example.com/",
        "A",
        DAY_US,
        false,
    )?;
    let (url, receive) = server(vec![ok_reply(), ok_reply()])?;
    pass(&fixture, None, &url)?;
    let first = next_body(&receive)?;
    fs::remove_file(fixture.root.join("state/cursor.json"))?;
    pass(&fixture, None, &url)?;
    assert_eq!(first, next_body(&receive)?);
    Ok(())
}

#[test]
fn errors_keep_the_queue_until_a_2xx() -> TestResult {
    let fixture = Fixture::new()?;
    chrome_visit(
        &fixture.chrome()?,
        1,
        "https://example.com/",
        "A",
        DAY_US,
        false,
    )?;
    let (url, receive) = server(vec![
        (404, json!({"error": "https://example.com/echo"})),
        (403, json!({"error": "missing scope"})),
        (200, json!({"unrelated": true})),
        ok_reply(),
    ])?;
    let expected = [
        Some("server answered HTTP 404"),
        Some("server answered HTTP 403"),
        Some("unexpected server response"),
        None,
    ];
    let mut bodies = Vec::new();
    for error in expected {
        let report = pass(&fixture, None, &url)?;
        assert_eq!(report.uploaded.upload_error.as_deref(), error);
        assert_eq!(report.uploaded.pending, usize::from(error.is_some()));
        bodies.push(next_body(&receive)?);
    }
    assert!(bodies.windows(2).all(|pair| pair[0] == pair[1]));
    assert_eq!(
        fs::metadata(fixture.root.join("state/queue.jsonl"))?.len(),
        0
    );
    Ok(())
}

#[test]
fn queue_is_private_and_kept_when_not_configured() -> TestResult {
    let fixture = Fixture::new()?;
    let report = run_pass(&fixture.dirs(), Some(ACTIVE), now(), || {
        Err("not configured".to_string())
    })?;
    assert_eq!(report.uploaded.pending, 1);
    assert_eq!(
        report.uploaded.upload_error.as_deref(),
        Some("not configured")
    );
    #[cfg(unix)]
    {
        use std::os::unix::fs::PermissionsExt;
        let mode = |name: &str| -> std::io::Result<u32> {
            Ok(fs::metadata(fixture.root.join(name))?.permissions().mode() & 0o777)
        };
        assert_eq!(mode("state")?, 0o700);
        assert_eq!(mode("state/queue.jsonl")?, 0o600);
        assert_eq!(mode("state/cursor.json")?, 0o600);
    }
    assert!(!fixture.root.join("state/scratch").exists());
    Ok(())
}

#[test]
fn rejected_events_are_set_aside_and_a_broken_profile_is_retried() -> TestResult {
    let fixture = Fixture::new()?;
    let broken = fixture.root.join("home").join(CHROME_DB);
    if let Some(parent) = broken.parent() {
        fs::create_dir_all(parent)?;
    }
    fs::write(&broken, "not a database")?;

    // The first reply refuses the id the queue is about to send.
    let offline = run_pass(
        &fixture.dirs(),
        Some(ACTIVE),
        now(),
        || Err("x".to_string()),
    )?;
    assert_eq!(offline.unreadable, vec!["chrome"]);
    let queued: Value =
        serde_json::from_str(&fs::read_to_string(fixture.root.join("state/queue.jsonl"))?)?;
    let (url, _receive) = server(vec![(
        200,
        json!({"accepted": 0, "duplicates": 0, "rejectedIds": [queued["id"]]}),
    )])?;
    let report = pass(&fixture, Some(ACTIVE), &url)?;
    assert_eq!((report.uploaded.rejected, report.uploaded.pending), (1, 0));
    assert_eq!(report.unreadable, vec!["chrome"]);
    let rejected = fs::read_to_string(fixture.root.join("state/rejected.jsonl"))?;
    assert_eq!(rejected.lines().count(), 1);
    Ok(())
}
