use chrono::{Duration, SecondsFormat, Utc};
use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db;
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[test]
fn v4_migration_copies_legacy_sleep_nights_and_preserves_old_table()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE tasks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, notes TEXT, status TEXT NOT NULL,
            priority INTEGER NOT NULL, estimate_minutes INTEGER, para_item_id TEXT,
            due_date TEXT, rev INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL,
            completed_at TEXT, deleted_at TEXT, updated_at TEXT NOT NULL,
            external_source TEXT, external_id TEXT, external_url TEXT
         );
         CREATE TABLE sleep_nights (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, sleep_date TEXT NOT NULL,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, duration_minutes INTEGER NOT NULL,
            deep_minutes INTEGER, rem_minutes INTEGER, source TEXT NOT NULL, updated_at TEXT NOT NULL
         );
         CREATE TABLE body_metrics (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, metric TEXT NOT NULL,
            value_num REAL NOT NULL, unit TEXT NOT NULL, measured_at TEXT NOT NULL, source TEXT NOT NULL
         );
         INSERT INTO sleep_nights VALUES (
            'leg-1', 'manual', '2026-12-20', '2026-12-19T16:00:00Z', '2026-12-20T00:00:00Z',
            480, 90, 100, 'manual', '2026-12-20T00:05:00Z'
         );
         CREATE TABLE plan_blocks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, task_id TEXT, para_item_id TEXT,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, google_event_id TEXT,
            rev INTEGER NOT NULL DEFAULT 0, deleted_at TEXT, updated_at TEXT NOT NULL,
            CHECK (end_iso > start_iso)
         );
         PRAGMA user_version = 3;",
    )?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 22);

    let (ext_id, awake): (String, i64) = conn.query_row(
        "SELECT external_id, awake_minutes FROM sleep_sessions WHERE id = 'leg-1'",
        [],
        |r| Ok((r.get(0)?, r.get(1)?)),
    )?;
    assert_eq!(ext_id, "legacy:leg-1");
    assert_eq!(awake, 0);

    // Old table must still exist intact.
    let old_count: i64 = conn.query_row("SELECT COUNT(*) FROM sleep_nights", [], |r| r.get(0))?;
    assert_eq!(old_count, 1);
    Ok(())
}

#[tokio::test]
async fn sleep_sessions_upsert_derive_delete_and_future_guard()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = db::open_in_memory()?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "phone",
                &[TokenScope::ReadHealth, TokenScope::IngestDevice],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Reject timestamps > 10 minutes in the future.
    let far_future =
        (Utc::now() + Duration::minutes(15)).to_rfc3339_opts(SecondsFormat::Secs, true);
    let past = (Utc::now() - Duration::hours(8)).to_rfc3339_opts(SecondsFormat::Secs, true);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok),
        Some(&json!({ "deviceId": "pixel", "startIso": past, "endIso": far_future })),
    )
    .await?;
    assert_eq!(st, 400);

    // Default externalId is manual:<startIso>.
    let (st, s1) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "startIso": "2026-12-28T16:00:00Z",
            "endIso": "2026-12-29T00:00:00Z",
            "awakeMinutes": 20,
            "source": "health_connect"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(s1["sleepNight"]["durationMinutes"], 460);
    assert_eq!(s1["sleepNight"]["napMinutes"], 0);

    // Re-post with same startIso in +00:00 normalizes to same default externalId -> 200.
    let (st, s1_dup) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "startIso": "2026-12-28T16:00:00+00:00",
            "endIso": "2026-12-29T00:00:00Z",
            "awakeMinutes": 10
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(s1_dup["sleepNight"]["id"], s1["sleepNight"]["id"]);
    assert_eq!(s1_dup["sleepNight"]["durationMinutes"], 470);

    // Add afternoon nap on same BKK day.
    let (st, nap_res) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "nap-1",
            "startIso": "2026-12-29T07:00:00Z",
            "endIso": "2026-12-29T07:45:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(nap_res["sleepNight"]["napMinutes"], 45);
    assert_eq!(nap_res["sleepNight"]["durationMinutes"], 515);

    // Device binding enforced on DELETE.
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/sleep?deviceId=other&externalId=nap-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 403);

    // DELETE nap returns 204, second DELETE returns 204, missing DELETE returns 204.
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/sleep?deviceId=pixel&externalId=nap-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/sleep?deviceId=pixel&externalId=nap-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/sleep?deviceId=pixel&externalId=never-existed",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);

    let (st, list_after_del) =
        http_json(&base, "GET", "/v1/health/sleep", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(list_after_del["sleepNights"][0]["napMinutes"], 0);
    assert_eq!(list_after_del["sleepNights"][0]["durationMinutes"], 470);

    // Re-post deleted externalId clears deleted_at -> 200 and nap returns.
    let (st, restored) = http_json(
        &base,
        "POST",
        "/v1/health/sleep",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "nap-1",
            "startIso": "2026-12-29T07:00:00Z",
            "endIso": "2026-12-29T07:30:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(restored["sleepNight"]["napMinutes"], 30);
    assert_eq!(restored["sleepNight"]["durationMinutes"], 500);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn weight_validation_external_id_upsert_and_delete() -> Result<(), Box<dyn std::error::Error>>
{
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "scale",
                &[TokenScope::ReadHealth, TokenScope::WriteHealth],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Reject unit != kg, value < 20 or > 400, and future > 10m.
    let far_future =
        (Utc::now() + Duration::minutes(15)).to_rfc3339_opts(SecondsFormat::Secs, true);
    for bad in [
        json!({ "valueNum": 70.0, "unit": "lb" }),
        json!({ "valueNum": 19.9 }),
        json!({ "valueNum": 400.1 }),
        json!({ "valueNum": 70.0, "measuredAt": far_future }),
    ] {
        let (st, _) = http_json(&base, "POST", "/v1/health/weight", Some(&tok), Some(&bad)).await?;
        assert_eq!(st, 400, "expected 400 for {bad}");
    }

    // Boundary values 20, 400, and +5m skew are accepted; upsert on (deviceId, externalId).
    let near_future =
        (Utc::now() + Duration::minutes(5)).to_rfc3339_opts(SecondsFormat::Secs, true);
    for ok_case in [
        json!({ "valueNum": 20.0, "measuredAt": "2026-12-27T01:00:00Z" }),
        json!({ "valueNum": 400.0, "measuredAt": near_future }),
    ] {
        let (st, _) = http_json(
            &base,
            "POST",
            "/v1/health/weight",
            Some(&tok),
            Some(&ok_case),
        )
        .await?;
        assert_eq!(st, 201, "expected 201 for {ok_case}");
    }
    let (st, w1) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "hc-w-1",
            "valueNum": 72.5,
            "unit": "kg",
            "measuredAt": "2026-12-28T01:00:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let id1 = w1["metric"]["id"].as_str().ok_or("missing id")?.to_string();

    // Update same externalId with a different measuredAt -> 200, same id.
    let (st, w1_upd) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "hc-w-1",
            "valueNum": 72.0,
            "measuredAt": "2026-12-28T02:00:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(w1_upd["metric"]["id"], id1);
    assert_eq!(w1_upd["metric"]["valueNum"], 72.0);

    // DELETE soft-deletes; reads ignore deleted; re-DELETE is 204; re-POST resurrects.
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/weight?deviceId=pixel&externalId=hc-w-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, list_after_del) =
        http_json(&base, "GET", "/v1/health/weight", Some(&tok), None).await?;
    assert_eq!(st, 200);
    let ids_after_del: Vec<&str> = list_after_del["weightHistory"]
        .as_array()
        .ok_or("not array")?
        .iter()
        .filter_map(|v| v["id"].as_str())
        .collect();
    assert_eq!(ids_after_del.len(), 2);
    assert!(!ids_after_del.contains(&id1.as_str()));
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/weight?deviceId=pixel&externalId=hc-w-1",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, w_resurrected) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&json!({
            "deviceId": "pixel",
            "externalId": "hc-w-1",
            "valueNum": 71.9,
            "measuredAt": "2026-12-28T02:00:00Z"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(w_resurrected["metric"]["id"], id1);
    let (st, list_back) = http_json(&base, "GET", "/v1/health/weight", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        list_back["weightHistory"]
            .as_array()
            .ok_or("not array")?
            .len(),
        3
    );

    handle.abort();
    Ok(())
}

#[test]
fn v13_migration_keeps_rows_and_frees_the_timestamp_for_replacements()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE sleep_nights (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, sleep_date TEXT NOT NULL,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, duration_minutes INTEGER NOT NULL,
            deep_minutes INTEGER, rem_minutes INTEGER, source TEXT NOT NULL, updated_at TEXT NOT NULL
         );
         CREATE TABLE body_metrics (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, metric TEXT NOT NULL,
            value_num REAL NOT NULL, unit TEXT NOT NULL, measured_at TEXT NOT NULL,
            source TEXT NOT NULL, external_id TEXT, deleted_at TEXT,
            UNIQUE (device_id, metric, measured_at)
         );
         CREATE INDEX idx_body_metrics_metric_time ON body_metrics (metric, measured_at);
         CREATE UNIQUE INDEX idx_body_metrics_device_external
            ON body_metrics (device_id, external_id) WHERE external_id IS NOT NULL;
         INSERT INTO sleep_nights VALUES (
            'n-1', 'manual', '2026-12-20', '2026-12-19T16:00:00Z', '2026-12-20T00:00:00Z',
            480, 90, 100, 'manual', '2026-12-20T00:05:00Z'
         );
         INSERT INTO body_metrics VALUES
            ('w-legacy', 'dev', 'weight_kg', 61.0, 'kg', '2026-12-01T00:00:00.000Z', 'manual', NULL, NULL),
            ('w-live', 'dev', 'weight_kg', 62.0, 'kg', '2026-12-02T00:00:00.000Z', 'health_connect', 'hc-1', NULL),
            ('w-gone', 'dev', 'weight_kg', 63.0, 'kg', '2026-12-03T00:00:00.000Z', 'health_connect', 'hc-2', '2026-12-04T00:00:00Z');
         PRAGMA user_version = 10;",
    )?;
    let dump = |c: &Connection| -> Result<Vec<String>, rusqlite::Error> {
        let mut stmt = c.prepare(
            "SELECT quote(id) || quote(device_id) || quote(metric) || quote(value_num) || quote(unit)
                || quote(measured_at) || quote(source) || quote(external_id) || quote(deleted_at)
             FROM body_metrics ORDER BY id",
        )?;
        stmt.query_map([], |r| r.get(0))?.collect()
    };
    let before = dump(&conn)?;

    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;

    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 22);
    assert_eq!(dump(&conn)?, before);
    let nights: i64 = conn.query_row("SELECT COUNT(*) FROM sleep_nights", [], |r| r.get(0))?;
    assert_eq!(nights, 1);

    let insert = |id: &str, at: &str, ext: Option<&str>| {
        conn.execute(
            "INSERT INTO body_metrics (id, device_id, metric, value_num, unit, measured_at, source, external_id)
             VALUES (?1, 'dev', 'weight_kg', 64.0, 'kg', ?2, 'x', ?3)",
            rusqlite::params![id, at, ext],
        )
    };
    // A new Health Connect record may share a timestamp with another one.
    insert("w-new", "2026-12-02T00:00:00.000Z", Some("hc-3"))?;
    // (deviceId, externalId) stays unique, and so does a live entry without externalId.
    assert!(insert("w-dup-ext", "2026-12-09T00:00:00.000Z", Some("hc-1")).is_err());
    assert!(insert("w-dup-time", "2026-12-01T00:00:00.000Z", None).is_err());
    Ok(())
}

#[tokio::test]
async fn weight_replaced_at_the_same_time_is_not_lost() -> Result<(), Box<dyn std::error::Error>> {
    let (base, tok, handle) = weight_server().await?;
    let post = |ext: &str, kg: f64| {
        json!({
            "deviceId": "pixel", "externalId": ext, "valueNum": kg,
            "measuredAt": "2026-12-28T01:00:00Z"
        })
    };

    // Health Connect edits arrive as a new record first and the deletion of the old one after.
    for (ext, kg) in [("hc-a", 72.0), ("hc-b", 71.0)] {
        let (st, _) = http_json(
            &base,
            "POST",
            "/v1/health/weight",
            Some(&tok),
            Some(&post(ext, kg)),
        )
        .await?;
        assert_eq!(st, 201, "expected 201 for {ext}");
    }
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/weight?deviceId=pixel&externalId=hc-a",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    // A soft-deleted entry must not block the same timestamp either.
    let (st, _) = http_json(
        &base,
        "DELETE",
        "/v1/health/weight?deviceId=pixel&externalId=hc-b",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 204);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&post("hc-c", 70.0)),
    )
    .await?;
    assert_eq!(st, 201);

    let (_, list) = http_json(&base, "GET", "/v1/health/weight", Some(&tok), None).await?;
    let history = list["weightHistory"].as_array().ok_or("not array")?;
    assert_eq!(history.len(), 1);
    assert_eq!(history[0]["valueNum"], 70.0);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn weight_without_external_id_is_updated_in_place_and_deleted_by_id()
-> Result<(), Box<dyn std::error::Error>> {
    let (base, tok, handle) = weight_server().await?;
    let at = "2026-12-28T01:00:00Z";
    let typed = |kg: f64| json!({ "deviceId": "pixel", "valueNum": kg, "measuredAt": at });

    let (st, first) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&typed(72.0)),
    )
    .await?;
    assert_eq!(st, 201);
    let id = first["metric"]["id"]
        .as_str()
        .ok_or("missing id")?
        .to_string();
    let synced =
        json!({ "deviceId": "pixel", "externalId": "hc-a", "valueNum": 73.0, "measuredAt": at });
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&synced),
    )
    .await?;
    assert_eq!(st, 201);
    // A retry without externalId still updates the entry that has none.
    let (st, again) = http_json(
        &base,
        "POST",
        "/v1/health/weight",
        Some(&tok),
        Some(&typed(72.5)),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(again["metric"]["id"].as_str(), Some(id.as_str()));

    for (query, expected) in [
        ("deviceId=pixel".to_string(), 400),
        (format!("deviceId=pixel&externalId=hc-a&id={id}"), 400),
        (format!("deviceId=other&id={id}"), 204),
    ] {
        let path = format!("/v1/health/weight?{query}");
        let (st, _) = http_json(&base, "DELETE", &path, Some(&tok), None).await?;
        assert_eq!(st, expected, "{query}");
    }
    let (_, list) = http_json(&base, "GET", "/v1/health/weight", Some(&tok), None).await?;
    assert_eq!(
        list["weightHistory"].as_array().ok_or("not array")?.len(),
        2
    );

    let path = format!("/v1/health/weight?deviceId=pixel&id={id}");
    let (st, _) = http_json(&base, "DELETE", &path, Some(&tok), None).await?;
    assert_eq!(st, 204);
    let (_, list) = http_json(&base, "GET", "/v1/health/weight", Some(&tok), None).await?;
    let history = list["weightHistory"].as_array().ok_or("not array")?;
    assert_eq!(history.len(), 1);
    assert_eq!(history[0]["valueNum"], 73.0);

    handle.abort();
    Ok(())
}

async fn weight_server()
-> Result<(String, String, tokio::task::JoinHandle<()>), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "scale",
                &[TokenScope::ReadHealth, TokenScope::WriteHealth],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;
    Ok((base, tok, handle))
}

async fn spawn_server(
    state: AppState,
) -> Result<(String, tokio::task::JoinHandle<()>), Box<dyn std::error::Error>> {
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?;
    let router = app::build_router(state);
    let handle = tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok((format!("{addr}"), handle))
}

async fn http_json(
    addr: &str,
    method: &str,
    path: &str,
    token: Option<&str>,
    body: Option<&Value>,
) -> Result<(u16, Value), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let payload = body.map(ToString::to_string).unwrap_or_default();
    let bytes = payload.as_bytes();
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        bytes.len()
    );
    if body.is_some() {
        req.push_str("Content-Type: application/json\r\n");
    }
    if let Some(tok) = token {
        req.push_str(&format!("Authorization: Bearer {tok}\r\n"));
    }
    req.push_str("\r\n");
    stream.write_all(req.as_bytes()).await?;
    stream.write_all(bytes).await?;

    let mut resp = Vec::new();
    stream.read_to_end(&mut resp).await?;
    let text = String::from_utf8(resp)?;
    let (_, rest) = text.split_once("\r\n\r\n").ok_or("invalid http response")?;
    let status: u16 = text
        .lines()
        .next()
        .ok_or("missing status line")?
        .split_whitespace()
        .nth(1)
        .ok_or("missing status code")?
        .parse()?;
    let parsed: Value = if rest.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(rest)?
    };
    Ok((status, parsed))
}
