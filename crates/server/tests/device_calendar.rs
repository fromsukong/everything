use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db;
use everything_server::features::calendar::device_dto::{DeviceCalendarInput, DeviceEventInput};
use everything_server::middleware::auth::issue_token;
use everything_server::middleware::tokens::grant_scopes;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

async fn spawn_test_server(
    state: AppState,
) -> Result<std::net::SocketAddr, Box<dyn std::error::Error>> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    tokio::spawn(async move {
        let _ = axum::serve(listener, app::build_router(state)).await;
    });
    Ok(addr)
}

async fn send_http(
    addr: std::net::SocketAddr,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&str>,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.unwrap_or("");
    let auth_header = token
        .map(|t| format!("Authorization: Bearer {t}\r\n"))
        .unwrap_or_default();
    let content_headers = if body.is_some() {
        format!(
            "Content-Type: application/json\r\nContent-Length: {}\r\n",
            payload.len()
        )
    } else {
        "Content-Length: 0\r\n".to_string()
    };
    let req = format!(
        "{method} {path} HTTP/1.1\r\nHost: 127.0.0.1\r\nConnection: close\r\n{auth_header}{content_headers}\r\n{payload}"
    );
    stream.write_all(req.as_bytes()).await?;
    let mut raw = Vec::new();
    stream.read_to_end(&mut raw).await?;
    let text = String::from_utf8(raw)?;
    let (head, resp_body) = text.split_once("\r\n\r\n").ok_or("invalid HTTP response")?;
    let status: u16 = head
        .lines()
        .next()
        .and_then(|line| line.split_whitespace().nth(1))
        .ok_or("missing status code")?
        .parse()?;
    Ok((status, resp_body.to_string()))
}

fn epoch_ms(iso: &str) -> i64 {
    chrono::DateTime::parse_from_rfc3339(iso)
        .map(|dt| dt.timestamp_millis())
        .unwrap_or(0)
}

#[test]
fn v9_migration_creates_device_calendar_tables_and_leaves_legacy_intact()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE calendar_layers (
           calendar_id TEXT PRIMARY KEY, summary TEXT NOT NULL, layer TEXT NOT NULL,
           collapsible_banner INTEGER NOT NULL DEFAULT 0, push_enabled INTEGER NOT NULL DEFAULT 0,
           updated_at TEXT NOT NULL
         );
         CREATE TABLE calendar_events (
           id TEXT PRIMARY KEY, calendar_id TEXT NOT NULL, title TEXT NOT NULL,
           start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, all_day INTEGER NOT NULL DEFAULT 0,
           source TEXT NOT NULL, para_item_id TEXT, remote_etag TEXT,
           deleted_at TEXT, updated_at TEXT NOT NULL
         );
         INSERT INTO calendar_layers VALUES ('legacy', 'Legacy', 'macro', 0, 0, '2026-12-01T00:00:00Z');
         PRAGMA user_version = 8;",
    )?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 14);
    let legacy_count: i64 =
        conn.query_row("SELECT COUNT(*) FROM calendar_layers", [], |r| r.get(0))?;
    assert_eq!(legacy_count, 1);
    let tables: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE 'device_cal%' ORDER BY name",
        )?;
        stmt.query_map([], |r| r.get(0))?
            .collect::<Result<Vec<_>, _>>()?
    };
    assert_eq!(tables, vec!["device_calendar_events", "device_calendars"]);
    Ok(())
}

#[test]
fn debug_redacts_sensitive_calendar_fields() -> Result<(), Box<dyn std::error::Error>> {
    let cal: DeviceCalendarInput = serde_json::from_value(json!({
        "calendarId": 1,
        "name": "SECRET_CAL_NAME",
        "color": "#3b6fe0",
        "accessLevel": 700,
        "ownerAccount": "secret-owner@example.invalid",
        "accountType": "secret.type",
        "spaceId": "proj-a",
        "isKey": true
    }))?;
    let ev: DeviceEventInput = serde_json::from_value(json!({
        "calendarId": 1,
        "eventId": 10,
        "begin": 1000,
        "end": 2000,
        "title": "SECRET_EVENT_TITLE",
        "allDay": false
    }))?;
    assert!(!format!("{cal:?}").contains("SECRET_"));
    assert!(!format!("{cal:?}").contains("secret-owner"));
    assert!(!format!("{ev:?}").contains("SECRET_"));
    Ok(())
}

#[tokio::test]
async fn device_calendar_replace_soft_delete_idempotency_and_all_day()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_id, tok) = state
        .write(|c| {
            issue_token(
                c,
                "phone-cal",
                &[TokenScope::WriteCalendar, TokenScope::ReadCalendar],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state.clone()).await?;

    let timed_begin = epoch_ms("2027-01-05T02:00:00Z"); // 09:00 +07:00
    let timed_end = epoch_ms("2027-01-05T03:30:00Z"); // 10:30 +07:00
    let all_day_begin = epoch_ms("2027-01-06T00:00:00Z");
    let all_day_end = epoch_ms("2027-01-08T00:00:00Z"); // 2-day all-day event (exclusive end Jan 8)
    let outside_begin = epoch_ms("2027-01-25T02:00:00Z");
    let outside_end = epoch_ms("2027-01-25T03:00:00Z");

    // First sync covering Jan 20..30 so an outside event exists.
    let outside_body = json!({
        "deviceId": "pixel",
        "from": "2027-01-20",
        "to": "2027-01-30",
        "calendars": [
            {
                "calendarId": 1,
                "name": "Project A",
                "color": -12877088, // 0xFF3B82E0 -> #3B82E0
                "accessLevel": 700,
                "ownerAccount": "person-a@example.invalid",
                "accountType": "com.google",
                "spaceId": "proj-a",
                "isKey": true
            }
        ],
        "events": [
            {
                "calendarId": 1,
                "eventId": 999,
                "begin": outside_begin,
                "end": outside_end,
                "title": "Later Event",
                "allDay": false
            }
        ]
    });
    let (status, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&tok),
        Some(&outside_body.to_string()),
    )
    .await?;
    assert_eq!(status, 200);

    // Sync Jan 1..10 with two calendars (one with ARGB int, one with hex string) + timed + all-day events.
    let body1 = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [
            {
                "calendarId": 1,
                "name": "Project A",
                "color": 0xFF3B82E0_u32 as i32,
                "accessLevel": 700,
                "ownerAccount": "person-a@example.invalid",
                "accountType": "com.google",
                "spaceId": "proj-a",
                "isKey": true
            },
            {
                "calendarId": 2,
                "name": "Personal",
                "color": "#2f9e6a",
                "accessLevel": 500,
                "ownerAccount": "person-a@example.invalid",
                "accountType": "com.google",
                "isKey": false
            }
        ],
        "events": [
            {
                "calendarId": 1,
                "eventId": 100,
                "begin": timed_begin,
                "end": timed_end,
                "title": "Standup",
                "allDay": false
            },
            {
                "calendarId": 2,
                "eventId": 200,
                "begin": all_day_begin,
                "end": all_day_end,
                "title": "Offsite",
                "allDay": true
            }
        ]
    });
    let (s1, r1) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&tok),
        Some(&body1.to_string()),
    )
    .await?;
    assert_eq!(s1, 200, "resp: {r1}");
    let v1: Value = serde_json::from_str(&r1)?;
    assert_eq!(v1["calendars"], 2);
    assert_eq!(v1["events"], 2);
    assert_eq!(v1["deletedEvents"], 0);

    // Replay identically -> idempotent, zero deletions, stable updated_at.
    let updated_before: Vec<String> = state
        .read(|c| {
            let mut stmt = c.prepare(
                "SELECT updated_at FROM device_calendar_events WHERE device_id = 'pixel' ORDER BY event_id",
            )?;
            let rows = stmt.query_map([], |r| r.get(0))?;
            Ok(rows.collect::<Result<Vec<_>, _>>()?)
        })
        .await?;
    let (s_rep, r_rep) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&tok),
        Some(&body1.to_string()),
    )
    .await?;
    assert_eq!(s_rep, 200);
    let v_rep: Value = serde_json::from_str(&r_rep)?;
    assert_eq!(v_rep["deletedCalendars"], 0);
    assert_eq!(v_rep["deletedEvents"], 0);
    let updated_after: Vec<String> = state
        .read(|c| {
            let mut stmt = c.prepare(
                "SELECT updated_at FROM device_calendar_events WHERE device_id = 'pixel' ORDER BY event_id",
            )?;
            let rows = stmt.query_map([], |r| r.get(0))?;
            Ok(rows.collect::<Result<Vec<_>, _>>()?)
        })
        .await?;
    assert_eq!(updated_before, updated_after);

    // GET Jan 1..30 returns both calendars without ownerAccount, timed in +07:00, all-day with UTC dates, and outside event.
    let (sg, rg) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-30",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(sg, 200);
    assert!(!rg.contains("person-a@example.invalid"));
    assert!(!rg.contains("ownerAccount"));
    assert!(!rg.contains("accountType"));
    let vg: Value = serde_json::from_str(&rg)?;
    let cals = vg["calendars"].as_array().ok_or("calendars array")?;
    assert_eq!(cals.len(), 2);
    let personal = cals
        .iter()
        .find(|c| c["key"] == "pixel:2")
        .ok_or("personal cal")?;
    assert_eq!(personal["color"], "#2F9E6A");
    assert!(personal["spaceId"].is_null());
    assert_eq!(personal["isKey"], false);
    let proj_a = cals
        .iter()
        .find(|c| c["key"] == "pixel:1")
        .ok_or("proj-a cal")?;
    assert_eq!(proj_a["color"], "#3B82E0");
    assert_eq!(proj_a["spaceId"], "proj-a");
    assert_eq!(proj_a["isKey"], true);
    assert_eq!(proj_a["ownerKey"], personal["ownerKey"]);
    assert_eq!(proj_a["ownerKey"].as_str().map(str::len), Some(16));

    let evs = vg["events"].as_array().ok_or("events array")?;
    assert_eq!(evs.len(), 3);
    let timed = evs.iter().find(|e| e["eventId"] == 100).ok_or("timed")?;
    assert_eq!(timed["calendarKey"], "pixel:1");
    assert_eq!(timed["startIso"], "2027-01-05T09:00:00+07:00");
    assert_eq!(timed["endIso"], "2027-01-05T10:30:00+07:00");
    assert!(timed.get("startDate").is_none());
    assert!(timed.get("endDate").is_none());

    let allday = evs.iter().find(|e| e["eventId"] == 200).ok_or("allday")?;
    assert_eq!(allday["allDay"], true);
    assert_eq!(allday["startDate"], "2027-01-06");
    assert_eq!(allday["endDate"], "2027-01-08");
    assert_eq!(allday["startIso"], "2027-01-06T00:00:00+07:00");
    assert_eq!(allday["endIso"], "2027-01-08T00:00:00+07:00");

    // Replace Jan 1..10 removing event 200 and calendar 2; event 999 outside window stays alive.
    let body2 = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [
            {
                "calendarId": 1,
                "name": "Project A",
                "color": "#3B82E0",
                "accessLevel": 700,
                "ownerAccount": "person-a@example.invalid",
                "accountType": "com.google",
                "spaceId": "proj-a",
                "isKey": true
            }
        ],
        "events": [
            {
                "calendarId": 1,
                "eventId": 100,
                "begin": timed_begin,
                "end": timed_end,
                "title": "Standup Updated",
                "allDay": false
            }
        ]
    });
    let (s2, r2) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&tok),
        Some(&body2.to_string()),
    )
    .await?;
    assert_eq!(s2, 200);
    let v2: Value = serde_json::from_str(&r2)?;
    assert_eq!(v2["deletedCalendars"], 1);
    assert_eq!(v2["deletedEvents"], 1);

    let (sg2, rg2) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-30",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(sg2, 200);
    let vg2: Value = serde_json::from_str(&rg2)?;
    assert_eq!(vg2["calendars"].as_array().map(Vec::len), Some(1));
    let evs2 = vg2["events"].as_array().ok_or("events2")?;
    assert_eq!(evs2.len(), 2);
    assert_eq!(evs2[0]["title"], "Standup Updated");
    assert_eq!(evs2[1]["eventId"], 999);

    // Event 200 is soft-deleted (still present in SQLite with deleted_at set).
    let soft_deleted: i64 = state
        .read(|c| {
            Ok(c.query_row(
                "SELECT COUNT(*) FROM device_calendar_events WHERE event_id = 200 AND deleted_at IS NOT NULL",
                [],
                |r| r.get(0),
            )?)
        })
        .await?;
    assert_eq!(soft_deleted, 1);

    // MCP must not expose device calendar tables/tools.
    let (sm, rm) = send_http(
        addr,
        "POST",
        "/mcp",
        Some(&tok),
        Some(r#"{"jsonrpc":"2.0","id":1,"method":"tools/list"}"#),
    )
    .await?;
    assert_eq!(sm, 200);
    assert!(!rm.contains("device_"));
    assert!(!rm.contains("device-events"));
    assert!(!rm.contains("device-sync"));
    Ok(())
}

#[tokio::test]
async fn device_calendar_auth_limits_and_error_privacy() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (read_id, read_tok) = state
        .write(|c| {
            issue_token(
                c,
                "reader",
                &[TokenScope::ReadCalendar],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let (_write_id, write_tok) = state
        .write(|c| {
            issue_token(
                c,
                "writer",
                &[TokenScope::WriteCalendar],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state.clone()).await?;

    let valid_body = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [],
        "events": []
    });

    // read-only cannot sync -> 403.
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&read_tok),
        Some(&valid_body.to_string()),
    )
    .await?;
    assert_eq!(s, 403);

    // write-only cannot read -> 403.
    let (s, _) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-10",
        Some(&write_tok),
        None,
    )
    .await?;
    assert_eq!(s, 403);

    // grant-scope adds write:calendar cleanly.
    state
        .write(move |c| grant_scopes(c, &read_id, &[TokenScope::WriteCalendar]))
        .await?;
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&read_tok),
        Some(&valid_body.to_string()),
    )
    .await?;
    assert_eq!(s, 200);

    // Bound-device mismatch -> 403.
    let wrong_dev = json!({
        "deviceId": "other-phone",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [],
        "events": []
    });
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(&wrong_dev.to_string()),
    )
    .await?;
    assert_eq!(s, 403);

    // Window > 120 days -> 400.
    let wide = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-05-10",
        "calendars": [],
        "events": []
    });
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(&wide.to_string()),
    )
    .await?;
    assert_eq!(s, 400);

    // > 300 calendars -> 400.
    let too_many_cals: Vec<Value> = (0..301)
        .map(|i| {
            json!({
                "calendarId": i,
                "name": "Cal",
                "color": "#112233",
                "accessLevel": 700,
                "ownerAccount": "",
                "accountType": "local",
                "isKey": false
            })
        })
        .collect();
    let cals_body = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": too_many_cals,
        "events": []
    });
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(&cals_body.to_string()),
    )
    .await?;
    assert_eq!(s, 400);

    // > 10_000 events -> 400.
    let too_many_events: Vec<Value> = (0..10_001)
        .map(|i| {
            json!({
                "calendarId": 1,
                "eventId": i,
                "begin": 1_767_225_600_000_i64 + i,
                "end": 1_767_225_601_000_i64 + i,
                "title": "E",
                "allDay": false
            })
        })
        .collect();
    let events_body = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [{
            "calendarId": 1, "name": "Cal", "color": "#112233",
            "accessLevel": 700, "ownerAccount": "", "accountType": "local", "isKey": false
        }],
        "events": too_many_events
    });
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(&events_body.to_string()),
    )
    .await?;
    assert_eq!(s, 400);

    // Invalid JSON or validation error must never echo titles/names/accounts.
    let (s, r) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(r#"{"deviceId":"pixel","title":"SECRET_LEAK","ownerAccount":"leak@example.invalid","bad":"#),
    )
    .await?;
    assert_eq!(s, 400);
    assert!(!r.contains("SECRET_LEAK"));
    assert!(!r.contains("leak@example.invalid"));

    let unknown_cal = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [],
        "events": [{
            "calendarId": 77,
            "eventId": 1,
            "begin": 1_767_225_600_000_i64,
            "end": 1_767_229_200_000_i64,
            "title": "SECRET_TITLE_ECHO",
            "allDay": false
        }]
    });
    let (s, r) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(&write_tok),
        Some(&unknown_cal.to_string()),
    )
    .await?;
    assert_eq!(s, 400);
    assert!(!r.contains("SECRET_TITLE_ECHO"));
    Ok(())
}

#[tokio::test]
async fn device_events_report_when_the_phone_last_sent() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_id, tok) = state
        .write(|c| {
            issue_token(
                c,
                "phone-cal",
                &[TokenScope::WriteCalendar, TokenScope::ReadCalendar],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state.clone()).await?;
    let read = "/v1/calendar/device-events?from=2027-01-01&to=2027-01-10";
    let last_synced = |body: String| -> Result<Value, Box<dyn std::error::Error>> {
        Ok(serde_json::from_str::<Value>(&body)?["lastSyncedAt"].clone())
    };

    let (status, body) = send_http(addr, "GET", read, Some(&tok), None).await?;
    assert_eq!(status, 200);
    assert!(last_synced(body)?.is_null());

    let sync = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [{
            "calendarId": 1, "name": "Cal", "color": "#112233",
            "accessLevel": 700, "ownerAccount": "", "accountType": "local", "isKey": true
        }],
        "events": []
    })
    .to_string();
    let path = "/v1/calendar/device-sync";
    let (status, _) = send_http(addr, "POST", path, Some(&tok), Some(&sync)).await?;
    assert_eq!(status, 200);

    // An unchanged replay is still the phone sending its calendars.
    state
        .write(|c| {
            c.execute(
                "UPDATE device_calendars SET updated_at = '2020-01-01T00:00:00.000Z'",
                [],
            )?;
            Ok(())
        })
        .await?;
    let (_, body) = send_http(addr, "GET", read, Some(&tok), None).await?;
    assert_eq!(last_synced(body)?, "2020-01-01T07:00:00+07:00");

    let before = chrono::Utc::now().timestamp();
    let (status, _) = send_http(addr, "POST", path, Some(&tok), Some(&sync)).await?;
    assert_eq!(status, 200);
    let (_, body) = send_http(addr, "GET", read, Some(&tok), None).await?;
    let at = last_synced(body)?;
    let at = at.as_str().ok_or("lastSyncedAt after a replay")?;
    assert!(at.ends_with("+07:00"));
    assert!(chrono::DateTime::parse_from_rfc3339(at)?.timestamp() >= before);

    // A calendar the phone no longer sends does not count.
    let none = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-10",
        "calendars": [],
        "events": []
    })
    .to_string();
    let (status, _) = send_http(addr, "POST", path, Some(&tok), Some(&none)).await?;
    assert_eq!(status, 200);
    let (_, body) = send_http(addr, "GET", read, Some(&tok), None).await?;
    assert!(last_synced(body)?.is_null());
    Ok(())
}
