use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db;
use everything_server::middleware::auth::issue_token;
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

async fn seed_contact(
    addr: std::net::SocketAddr,
    tok: &str,
    id: &str,
    name: &str,
) -> Result<(), Box<dyn std::error::Error>> {
    let (s, r) = send_http(
        addr,
        "PUT",
        &format!("/v1/contacts/{id}"),
        Some(tok),
        Some(&json!({ "name": name }).to_string()),
    )
    .await?;
    assert_eq!(s, 200, "seed contact failed: {r}");
    Ok(())
}

async fn seed_calendars(
    addr: std::net::SocketAddr,
    tok: &str,
    events: Value,
) -> Result<(), Box<dyn std::error::Error>> {
    let body = json!({
        "deviceId": "pixel",
        "from": "2027-01-01",
        "to": "2027-01-31",
        "calendars": [
            {
                "calendarId": 1,
                "name": "Work",
                "color": "#3B82E0",
                "accessLevel": 700,
                "ownerAccount": "owner@example.invalid",
                "accountType": "com.google",
                "isKey": true
            },
            {
                "calendarId": 2,
                "name": "Holidays",
                "color": "#2F9E6A",
                "accessLevel": 200,
                "ownerAccount": "holidays@example.invalid",
                "accountType": "com.google",
                "isKey": true
            }
        ],
        "events": events
    });
    let (s, r) = send_http(
        addr,
        "POST",
        "/v1/calendar/device-sync",
        Some(tok),
        Some(&body.to_string()),
    )
    .await?;
    assert_eq!(s, 200, "seed calendars failed: {r}");
    Ok(())
}

#[test]
fn v16_migration_creates_people_and_request_tables() -> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 20);
    let tables: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE 'calendar_event_%' ORDER BY name",
        )?;
        stmt.query_map([], |r| r.get(0))?
            .collect::<Result<Vec<_>, _>>()?
    };
    assert_eq!(
        tables,
        vec![
            "calendar_event_people",
            "calendar_event_requests",
            "calendar_events"
        ]
    );
    Ok(())
}

#[tokio::test]
async fn event_people_crud_moved_one_off_and_repeating_isolation()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_id, tok) = state
        .write(|c| {
            issue_token(
                c,
                "owner",
                &[
                    TokenScope::ReadCalendar,
                    TokenScope::WriteCalendar,
                    TokenScope::ReadMoney,
                    TokenScope::WriteMoney,
                ],
                None,
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state.clone()).await?;

    seed_contact(addr, &tok, "c-alex", "Alex Rivera").await?;
    seed_contact(addr, &tok, "c-sam", "Sam Chen").await?;

    let t1_start = epoch_ms("2027-01-05T02:00:00Z"); // 09:00 +07
    let t1_end = epoch_ms("2027-01-05T03:00:00Z");
    let t2_start = epoch_ms("2027-01-06T04:00:00Z"); // 11:00 +07 (moved one-off)
    let t2_end = epoch_ms("2027-01-06T05:00:00Z");
    let rep1_start = epoch_ms("2027-01-07T02:00:00Z");
    let rep1_end = epoch_ms("2027-01-07T03:00:00Z");
    let rep2_start = epoch_ms("2027-01-08T02:00:00Z");
    let rep2_end = epoch_ms("2027-01-08T03:00:00Z");
    let allday_start = epoch_ms("2027-01-10T00:00:00Z");
    let allday_end = epoch_ms("2027-01-11T00:00:00Z");

    seed_calendars(
        addr,
        &tok,
        json!([
            { "calendarId": 1, "eventId": 10, "begin": t1_start, "end": t1_end, "title": "Coffee", "allDay": false },
            { "calendarId": 1, "eventId": 20, "begin": rep1_start, "end": rep1_end, "title": "Standup", "allDay": false },
            { "calendarId": 1, "eventId": 20, "begin": rep2_start, "end": rep2_end, "title": "Standup", "allDay": false },
            { "calendarId": 1, "eventId": 30, "begin": allday_start, "end": allday_end, "title": "Summit", "allDay": true }
        ]),
    )
    .await?;

    // Initially empty people arrays are always present.
    let (sg, rg) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-31",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(sg, 200);
    let vg: Value = serde_json::from_str(&rg)?;
    for ev in vg["events"].as_array().ok_or("events")? {
        assert_eq!(ev["people"], json!([]));
    }

    // Tag one-off event 10 with Alex & Sam (and duplicate Alex -> deduped).
    let (sp, rp) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:1",
                "eventId": 10,
                "startIso": "2027-01-05T09:00:00+07:00",
                "contactIds": ["c-sam", "c-alex", "c-alex"]
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(sp, 200, "put people failed: {rp}");
    let vp: Value = serde_json::from_str(&rp)?;
    assert_eq!(
        vp["people"],
        json!([
            { "contactId": "c-alex", "name": "Alex Rivera" },
            { "contactId": "c-sam", "name": "Sam Chen" }
        ])
    );

    // Tag all-day event 30 using its returned +07:00 startIso (resolves to UTC begin_ms).
    let (sa, ra) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:1",
                "eventId": 30,
                "startIso": "2027-01-10T00:00:00+07:00",
                "contactIds": ["c-alex"]
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(sa, 200, "all-day tag failed: {ra}");

    // Tag only the first instance of repeating event 20.
    let (sr, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:1",
                "eventId": 20,
                "startIso": "2027-01-07T09:00:00+07:00",
                "contactIds": ["c-sam"]
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(sr, 200);

    // Move one-off event 10 from t1 to t2 (now still only ONE live instance).
    seed_calendars(
        addr,
        &tok,
        json!([
            { "calendarId": 1, "eventId": 10, "begin": t2_start, "end": t2_end, "title": "Coffee", "allDay": false },
            { "calendarId": 1, "eventId": 20, "begin": rep1_start, "end": rep1_end, "title": "Standup", "allDay": false },
            { "calendarId": 1, "eventId": 20, "begin": rep2_start, "end": rep2_end, "title": "Standup", "allDay": false },
            { "calendarId": 1, "eventId": 30, "begin": allday_start, "end": allday_end, "title": "Summit", "allDay": true }
        ]),
    )
    .await?;

    let (_, rg2) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-31",
        Some(&tok),
        None,
    )
    .await?;
    let vg2: Value = serde_json::from_str(&rg2)?;
    let evs = vg2["events"].as_array().ok_or("events")?;
    let coffee = evs.iter().find(|e| e["eventId"] == 10).ok_or("coffee")?;
    assert_eq!(coffee["people"].as_array().map(Vec::len), Some(2));
    let summit = evs.iter().find(|e| e["eventId"] == 30).ok_or("summit")?;
    assert_eq!(summit["people"].as_array().map(Vec::len), Some(1));
    let rep1 = evs
        .iter()
        .find(|e| e["eventId"] == 20 && e["startIso"] == "2027-01-07T09:00:00+07:00")
        .ok_or("rep1")?;
    let rep2 = evs
        .iter()
        .find(|e| e["eventId"] == 20 && e["startIso"] == "2027-01-08T09:00:00+07:00")
        .ok_or("rep2")?;
    assert_eq!(rep1["people"].as_array().map(Vec::len), Some(1));
    assert_eq!(rep2["people"], json!([]));

    // Clearing tags on the moved one-off event must NOT resurrect old tags from t1.
    let (sc, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:1",
                "eventId": 10,
                "startIso": "2027-01-06T11:00:00+07:00",
                "contactIds": []
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(sc, 200);
    let (_, rg3) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-31",
        Some(&tok),
        None,
    )
    .await?;
    let vg3: Value = serde_json::from_str(&rg3)?;
    let coffee3 = vg3["events"]
        .as_array()
        .ok_or("events")?
        .iter()
        .find(|e| e["eventId"] == 10)
        .ok_or("coffee3")?;
    assert_eq!(coffee3["people"], json!([]));
    Ok(())
}

#[tokio::test]
async fn event_requests_lifecycle_idempotency_and_tagging() -> Result<(), Box<dyn std::error::Error>>
{
    let state = AppState::new(db::open_in_memory()?);
    let (_id, tok) = state
        .write(|c| {
            issue_token(
                c,
                "desktop",
                &[
                    TokenScope::ReadCalendar,
                    TokenScope::WriteCalendar,
                    TokenScope::WriteMoney,
                ],
                None,
                None,
            )
        })
        .await?;
    let (_pid, phone_tok) = state
        .write(|c| {
            issue_token(
                c,
                "phone",
                &[TokenScope::ReadCalendar, TokenScope::WriteCalendar],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let addr = spawn_test_server(state.clone()).await?;

    seed_contact(addr, &tok, "c-pat", "Pat Lin").await?;
    seed_calendars(addr, &phone_tok, json!([])).await?;

    // Reject read-only calendar (access_level < 500) and unknown calendar.
    let (s_ro, r_ro) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-ro",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:2",
                "title": "SECRET_TITLE_RO",
                "date": "2027-01-12",
                "startTime": "14:00",
                "durationMinutes": 60,
                "repeat": "once",
                "contactIds": []
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(s_ro, 400);
    assert!(!r_ro.contains("SECRET_TITLE_RO"));
    assert!(!r_ro.contains("Holidays"));

    let (s_unk, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-unk",
        Some(&tok),
        Some(
            &json!({
                "calendarKey": "pixel:99",
                "title": "Nope",
                "date": "2027-01-12",
                "startTime": "14:00",
                "durationMinutes": 60,
                "repeat": null,
                "contactIds": []
            })
            .to_string(),
        ),
    )
    .await?;
    assert_eq!(s_unk, 400);

    // Create a pending request with a contact.
    let req_body = json!({
        "calendarKey": "pixel:1",
        "title": "Lunch Catchup",
        "date": "2027-01-12",
        "startTime": "12:30",
        "durationMinutes": 90,
        "repeat": "once",
        "contactIds": ["c-pat"]
    })
    .to_string();
    let (s1, r1) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-1",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(s1, 200, "create req failed: {r1}");
    let v1: Value = serde_json::from_str(&r1)?;
    assert_eq!(v1["request"]["status"], "pending");
    assert_eq!(v1["request"]["contactIds"], json!(["c-pat"]));

    // Replay PUT with same id -> idempotent.
    let (s1b, r1b) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-1",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(s1b, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&r1b)?["request"]["id"],
        "req-1"
    );

    // Phone lists pending requests for its deviceId.
    let (sl, rl) = send_http(
        addr,
        "GET",
        "/v1/calendar/event-requests?status=pending&deviceId=pixel",
        Some(&phone_tok),
        None,
    )
    .await?;
    assert_eq!(sl, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&rl)?["requests"]
            .as_array()
            .map(Vec::len),
        Some(1)
    );

    // Phone reports created -> tags event 555 with c-pat.
    let (sres, rres) = send_http(
        addr,
        "POST",
        "/v1/calendar/event-requests/req-1/result",
        Some(&phone_tok),
        Some(&json!({ "status": "created", "eventId": 555 }).to_string()),
    )
    .await?;
    assert_eq!(sres, 200, "result failed: {rres}");
    assert_eq!(
        serde_json::from_str::<Value>(&rres)?["request"]["status"],
        "created"
    );

    // Replaying PUT on a non-pending request never reopens it.
    let (s_reopen, r_reopen) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-1",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(s_reopen, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&r_reopen)?["request"]["status"],
        "created"
    );

    // Phone uploads the newly inserted event 555 -> Pat Lin is already attached.
    let ev_begin = epoch_ms("2027-01-12T05:30:00Z"); // 12:30 +07
    let ev_end = epoch_ms("2027-01-12T07:00:00Z");
    seed_calendars(
        addr,
        &phone_tok,
        json!([
            { "calendarId": 1, "eventId": 555, "begin": ev_begin, "end": ev_end, "title": "Lunch Catchup", "allDay": false }
        ]),
    )
    .await?;
    let (_, rg) = send_http(
        addr,
        "GET",
        "/v1/calendar/device-events?from=2027-01-01&to=2027-01-31",
        Some(&tok),
        None,
    )
    .await?;
    let vg: Value = serde_json::from_str(&rg)?;
    assert_eq!(
        vg["events"][0]["people"],
        json!([{ "contactId": "c-pat", "name": "Pat Lin" }])
    );

    // Create req-2 and cancel it; DELETE on created req-1 -> 409.
    let (s2, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-2",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(s2, 200);
    let (sd, rd) = send_http(
        addr,
        "DELETE",
        "/v1/calendar/event-requests/req-2",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(sd, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&rd)?["request"]["status"],
        "cancelled"
    );
    let (sd2, _) = send_http(
        addr,
        "DELETE",
        "/v1/calendar/event-requests/req-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(sd2, 409);

    // Replaying PUT on cancelled req-2 never reopens it.
    let (_, r2_again) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-2",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(
        serde_json::from_str::<Value>(&r2_again)?["request"]["status"],
        "cancelled"
    );

    // Create req-3 and mark failed.
    let (s3, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/req-3",
        Some(&tok),
        Some(&req_body),
    )
    .await?;
    assert_eq!(s3, 200);
    let (sf, rf) = send_http(
        addr,
        "POST",
        "/v1/calendar/event-requests/req-3/result",
        Some(&phone_tok),
        Some(&json!({ "status": "failed" }).to_string()),
    )
    .await?;
    assert_eq!(sf, 200);
    assert_eq!(
        serde_json::from_str::<Value>(&rf)?["request"]["status"],
        "failed"
    );

    // MCP must not expose event requests or event people.
    let (sm, rm) = send_http(
        addr,
        "POST",
        "/mcp",
        Some(&tok),
        Some(r#"{"jsonrpc":"2.0","id":1,"method":"tools/list"}"#),
    )
    .await?;
    assert_eq!(sm, 200);
    assert!(!rm.contains("event_request"));
    assert!(!rm.contains("event-request"));
    assert!(!rm.contains("event_people"));
    assert!(!rm.contains("event-people"));
    Ok(())
}

#[tokio::test]
async fn event_people_and_requests_enforce_scopes_and_privacy()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_r, read_tok) = state
        .write(|c| issue_token(c, "ro", &[TokenScope::ReadCalendar], Some("pixel"), None))
        .await?;
    let (_w, write_tok) = state
        .write(|c| issue_token(c, "wo", &[TokenScope::WriteCalendar], Some("pixel"), None))
        .await?;
    let addr = spawn_test_server(state.clone()).await?;

    // read-only token refused on all writes (403).
    let (s, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-people",
        Some(&read_tok),
        Some(r#"{"calendarKey":"pixel:1","eventId":1,"startIso":"2027-01-05T09:00:00+07:00","contactIds":[]}"#),
    )
    .await?;
    assert_eq!(s, 403);
    let (s, _) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/r1",
        Some(&read_tok),
        Some(r#"{"calendarKey":"pixel:1","title":"X","date":"2027-01-05","startTime":"09:00","durationMinutes":30,"contactIds":[]}"#),
    )
    .await?;
    assert_eq!(s, 403);
    let (s, _) = send_http(
        addr,
        "DELETE",
        "/v1/calendar/event-requests/r1",
        Some(&read_tok),
        None,
    )
    .await?;
    assert_eq!(s, 403);
    let (s, _) = send_http(
        addr,
        "POST",
        "/v1/calendar/event-requests/r1/result",
        Some(&read_tok),
        Some(r#"{"status":"failed"}"#),
    )
    .await?;
    assert_eq!(s, 403);

    // write-only token refused on GET (403).
    let (s, _) = send_http(
        addr,
        "GET",
        "/v1/calendar/event-requests?status=pending&deviceId=pixel",
        Some(&write_tok),
        None,
    )
    .await?;
    assert_eq!(s, 403);

    // Bound-device mismatch on GET -> 403.
    let (s, _) = send_http(
        addr,
        "GET",
        "/v1/calendar/event-requests?status=pending&deviceId=other-phone",
        Some(&read_tok),
        None,
    )
    .await?;
    assert_eq!(s, 403);

    // Invalid JSON never echoes titles or names.
    let (s, r) = send_http(
        addr,
        "PUT",
        "/v1/calendar/event-requests/bad",
        Some(&write_tok),
        Some(r#"{"title":"PRIVATE_EVENT_TITLE","name":"PRIVATE_NAME","bad":"#),
    )
    .await?;
    assert_eq!(s, 400);
    assert!(!r.contains("PRIVATE_EVENT_TITLE"));
    assert!(!r.contains("PRIVATE_NAME"));
    Ok(())
}
