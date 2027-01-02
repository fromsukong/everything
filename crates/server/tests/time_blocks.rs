use everything_domain::TokenScope;
use everything_server::app;
use everything_server::db::{self, seed};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

#[test]
fn v7_migration_from_v6_keeps_existing_rows_and_is_idempotent()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE plan_blocks (
            id TEXT PRIMARY KEY,
            title TEXT NOT NULL,
            task_id TEXT,
            para_item_id TEXT,
            start_iso TEXT NOT NULL,
            end_iso TEXT NOT NULL,
            google_event_id TEXT,
            rev INTEGER NOT NULL DEFAULT 0 CHECK (rev >= 0),
            deleted_at TEXT,
            updated_at TEXT NOT NULL,
            CHECK (end_iso > start_iso)
         );
         INSERT INTO plan_blocks (id, title, start_iso, end_iso, rev, updated_at)
         VALUES (
            'blk-v6', 'Existing v6 block',
            '2027-01-05T09:00:00+07:00', '2027-01-05T10:30:00+07:00',
            2, '2027-01-05T00:00:00Z'
         );
         CREATE TABLE money_statements (
            id TEXT PRIMARY KEY, sha256 TEXT NOT NULL UNIQUE, filename TEXT NOT NULL,
            source_package TEXT, page_count INTEGER NOT NULL CHECK (page_count >= 1),
            text TEXT NOT NULL, received_at TEXT NOT NULL, deleted_at TEXT
         );
         PRAGMA user_version = 6;",
    )?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;

    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 23);

    let (title, start_iso, end_iso, repeat_rule, rev): (
        String,
        String,
        String,
        Option<String>,
        i64,
    ) = conn.query_row(
        "SELECT title, start_iso, end_iso, repeat_rule, rev FROM plan_blocks WHERE id = 'blk-v6'",
        [],
        |r| Ok((r.get(0)?, r.get(1)?, r.get(2)?, r.get(3)?, r.get(4)?)),
    )?;
    assert_eq!(title, "Existing v6 block");
    assert_eq!(start_iso, "2027-01-05T09:00:00+07:00");
    assert_eq!(end_iso, "2027-01-05T10:30:00+07:00");
    assert_eq!(repeat_rule, None);
    assert_eq!(rev, 2);

    let skips_table: String = conn.query_row(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'plan_block_skips'",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(skips_table, "plan_block_skips");

    // CHECK constraint rejects invalid repeat_rule values.
    let bad = conn.execute(
        "INSERT INTO plan_blocks (id, title, start_iso, end_iso, repeat_rule, rev, updated_at)
         VALUES ('blk-bad', 'Bad', '2027-01-06T09:00:00+07:00', '2027-01-06T10:00:00+07:00', 'monthly', 0, '2027-01-06T00:00:00Z')",
        [],
    );
    assert!(bad.is_err());
    Ok(())
}

#[tokio::test]
async fn idempotent_create_validation_and_bkk_normalization()
-> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "planner",
                &[
                    TokenScope::ReadCalendar,
                    TokenScope::WritePlan,
                    TokenScope::WriteTasks,
                ],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    let (st, created_task) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({ "title": "Write report" })),
    )
    .await?;
    assert_eq!(st, 201);
    let task_id = created_task["task"]["id"]
        .as_str()
        .ok_or("missing task id")?
        .to_string();

    // Validation errors -> 400.
    for bad in [
        json!({
            "id": "b-bad-1", "title": "   ",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T10:00:00+07:00"
        }),
        json!({
            "id": "b-bad-2", "title": "x".repeat(201),
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T10:00:00+07:00"
        }),
        json!({
            "id": "b-bad-3", "title": "Equal bounds",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T09:00:00+07:00"
        }),
        json!({
            "id": "b-bad-4", "title": "Reversed bounds",
            "startIso": "2027-01-10T10:00:00+07:00", "endIso": "2027-01-10T09:00:00+07:00"
        }),
        json!({
            "id": "b-bad-5", "title": "Subsecond collision",
            "startIso": "2027-01-10T02:00:00.100Z", "endIso": "2027-01-10T02:00:00.900Z"
        }),
        json!({
            "id": "b-bad-6", "title": "Too long",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-11T09:00:01+07:00"
        }),
        json!({
            "id": "b-bad-7", "title": "Missing task", "taskId": "no-such-task",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T10:00:00+07:00"
        }),
        json!({
            "id": "b-bad-8", "title": "Missing para", "paraItemId": "no-such-para",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T10:00:00+07:00"
        }),
        json!({
            "id": " ", "title": "Empty id",
            "startIso": "2027-01-10T09:00:00+07:00", "endIso": "2027-01-10T10:00:00+07:00"
        }),
    ] {
        let (st, _) = http_json(&base, "POST", "/v1/blocks", Some(&tok), Some(&bad)).await?;
        assert_eq!(st, 400, "expected 400 for {bad}");
    }

    // Create with UTC and -05:00 inputs -> stored normalized to +07:00.
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok),
        Some(&json!({
            "id": "blk-focus-1",
            "title": " Deep work ",
            "taskId": task_id,
            "paraItemId": "proj-everything",
            "startIso": "2027-01-10T02:00:00Z",
            "endIso": "2027-01-09T23:30:00-05:00"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(created["block"]["id"], "blk-focus-1");
    assert_eq!(created["block"]["title"], "Deep work");
    assert_eq!(created["block"]["taskId"], task_id);
    assert_eq!(created["block"]["paraItemId"], "proj-everything");
    assert_eq!(created["block"]["startIso"], "2027-01-10T09:00:00+07:00");
    assert_eq!(created["block"]["endIso"], "2027-01-10T11:30:00+07:00");
    assert!(created["block"]["repeat"].is_null());
    assert_eq!(created["block"]["rev"], 0);

    // Replay returns 200 with stored block unchanged even after task soft-delete.
    state
        .write({
            let tid = task_id.clone();
            move |c| {
                c.execute(
                    "UPDATE tasks SET deleted_at = '2027-01-10T05:00:00Z' WHERE id = ?1",
                    [tid],
                )?;
                Ok(())
            }
        })
        .await?;
    let (st, replay) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok),
        Some(&json!({
            "id": "blk-focus-1",
            "title": "Ignored replay title",
            "startIso": "2027-01-11T09:00:00+07:00",
            "endIso": "2027-01-11T10:00:00+07:00",
            "repeat": "daily"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(replay["block"], created["block"]);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn patch_replay_double_option_and_remove() -> Result<(), Box<dyn std::error::Error>> {
    let mut conn = db::open_in_memory()?;
    seed::seed_defaults(&mut conn)?;
    let state = AppState::new(conn);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "planner",
                &[TokenScope::ReadCalendar, TokenScope::WritePlan],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    let (st, c) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok),
        Some(&json!({
            "id": "blk-patch",
            "title": "Standup",
            "paraItemId": "proj-everything",
            "startIso": "2027-01-10T09:00:00+07:00",
            "endIso": "2027-01-10T09:30:00+07:00",
            "repeat": "daily"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let initial_updated_at = c["block"]["updatedAt"].clone();

    // Equivalent UTC startIso changes nothing -> rev stays 0, updatedAt unchanged.
    let (st, noop) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-patch",
        Some(&tok),
        Some(&json!({ "title": "Standup", "startIso": "2027-01-10T02:00:00Z" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(noop["block"]["rev"], 0);
    assert_eq!(noop["block"]["updatedAt"], initial_updated_at);

    // Changing title bumps rev to 1; replaying same title leaves rev at 1.
    let (st, p1) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-patch",
        Some(&tok),
        Some(&json!({ "title": "Team Sync" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(p1["block"]["title"], "Team Sync");
    assert_eq!(p1["block"]["rev"], 1);
    let (st, p1_replay) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-patch",
        Some(&tok),
        Some(&json!({ "title": "Team Sync" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(p1_replay["block"]["rev"], 1);

    // Double-option clears nullable fields explicitly.
    let (st, cleared) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-patch",
        Some(&tok),
        Some(&json!({ "paraItemId": null, "repeat": null })),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(cleared["block"]["paraItemId"].is_null());
    assert!(cleared["block"]["repeat"].is_null());
    assert_eq!(cleared["block"]["rev"], 2);

    // Invalid patch bounds and unknown refs -> 400.
    for bad in [
        json!({ "endIso": "2027-01-10T08:00:00+07:00" }),
        json!({ "endIso": "2027-01-11T09:00:01+07:00" }),
        json!({ "taskId": "missing-task" }),
    ] {
        let (st, _) = http_json(
            &base,
            "PATCH",
            "/v1/blocks/blk-patch",
            Some(&tok),
            Some(&bad),
        )
        .await?;
        assert_eq!(st, 400, "expected 400 for {bad}");
    }

    // Soft remove is idempotent; rev bumps once.
    let (st, r1) = http_json(
        &base,
        "POST",
        "/v1/blocks/blk-patch/remove",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(r1["deleted"], true);
    assert_eq!(r1["rev"], 3);
    let (st, r2) = http_json(
        &base,
        "POST",
        "/v1/blocks/blk-patch/remove",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(r2["rev"], 3);

    let (st, listed) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-10&to=2027-01-10",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(listed["blocks"], json!([]));

    let (st, _) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-patch",
        Some(&tok),
        Some(&json!({ "title": "Nope" })),
    )
    .await?;
    assert_eq!(st, 404);
    let (st, _) = http_json(&base, "POST", "/v1/blocks/missing/remove", Some(&tok), None).await?;
    assert_eq!(st, 404);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn range_expansion_with_skip_and_bounds() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "planner",
                &[TokenScope::ReadCalendar, TokenScope::WritePlan],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Non-repeating overnight block starting Jan 7 23:00 -> Jan 8 01:00.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok),
        Some(&json!({
            "id": "blk-ov", "title": "Late release",
            "startIso": "2027-01-07T23:00:00+07:00",
            "endIso": "2027-01-08T01:00:00+07:00"
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Repeating weekdays block starting Fri 2027-01-08.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok),
        Some(&json!({
            "id": "blk-wd", "title": "Morning focus",
            "startIso": "2027-01-08T09:00:00+07:00",
            "endIso": "2027-01-08T10:30:00+07:00",
            "repeat": "weekdays"
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Skip on non-repeating block -> 400.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks/blk-ov/skip",
        Some(&tok),
        Some(&json!({ "date": "2027-01-07" })),
    )
    .await?;
    assert_eq!(st, 400);

    // Skip Mon 2027-01-11 twice (idempotent).
    for _ in 0..2 {
        let (st, sk) = http_json(
            &base,
            "POST",
            "/v1/blocks/blk-wd/skip",
            Some(&tok),
            Some(&json!({ "date": "2027-01-11" })),
        )
        .await?;
        assert_eq!(st, 200);
        assert_eq!(sk["skipped"], true);
        assert_eq!(sk["date"], "2027-01-11");
    }

    // Query Jan 8..Jan 12: overnight tail (date=Jan 7), Fri Jan 8, Tue Jan 12 (Sat/Sun excluded, Mon skipped).
    let (st, resp) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-08&to=2027-01-12",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let blocks = resp["blocks"].as_array().ok_or("missing blocks array")?;
    assert_eq!(blocks.len(), 3);
    assert_eq!(blocks[0]["id"], "blk-ov");
    assert_eq!(blocks[0]["date"], "2027-01-07");
    assert_eq!(blocks[0]["repeat"], Value::Null);
    assert_eq!(blocks[0]["taskId"], Value::Null);
    assert_eq!(blocks[0]["paraItemId"], Value::Null);
    assert_eq!(blocks[0]["seriesStartIso"], "2027-01-07T23:00:00+07:00");
    assert_eq!(blocks[1]["id"], "blk-wd");
    assert_eq!(blocks[1]["date"], "2027-01-08");
    assert_eq!(blocks[1]["repeat"], "weekdays");
    assert_eq!(blocks[1]["seriesStartIso"], "2027-01-08T09:00:00+07:00");
    assert_eq!(blocks[2]["id"], "blk-wd");
    assert_eq!(blocks[2]["date"], "2027-01-12");
    assert_eq!(blocks[2]["seriesStartIso"], "2027-01-08T09:00:00+07:00");

    // Range boundary checks: 62 inclusive days OK, 63 rejected, reversed rejected.
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-01&to=2027-03-03",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    for q in [
        "from=2027-01-01&to=2027-03-04",
        "from=2027-01-10&to=2027-01-09",
        "from=2027-02-29&to=2027-03-01",
    ] {
        let (st, _) = http_json(&base, "GET", &format!("/v1/blocks?{q}"), Some(&tok), None).await?;
        assert_eq!(st, 400, "expected 400 for {q}");
    }

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn scope_enforcement() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok_read) = state
        .write(|c| issue_token(c, "reader", &[TokenScope::ReadCalendar], None, None))
        .await?;
    let (_, tok_write) = state
        .write(|c| issue_token(c, "writer", &[TokenScope::WritePlan], None, None))
        .await?;
    let (_, tok_tasks) = state
        .write(|c| {
            issue_token(
                c,
                "tasks",
                &[TokenScope::ReadTasks, TokenScope::WriteTasks],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    let create_body = json!({
        "id": "blk-scope",
        "title": "Scoped",
        "startIso": "2027-01-10T09:00:00+07:00",
        "endIso": "2027-01-10T10:00:00+07:00",
        "repeat": "daily"
    });

    // Unauthenticated -> 401.
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-10&to=2027-01-10",
        None,
        None,
    )
    .await?;
    assert_eq!(st, 401);
    let (st, _) = http_json(&base, "POST", "/v1/blocks", None, Some(&create_body)).await?;
    assert_eq!(st, 401);

    // read:calendar can read, cannot write.
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-10&to=2027-01-10",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    for (method, path, body) in [
        ("POST", "/v1/blocks", Some(create_body.clone())),
        (
            "PATCH",
            "/v1/blocks/blk-scope",
            Some(json!({ "title": "No" })),
        ),
        (
            "POST",
            "/v1/blocks/blk-scope/skip",
            Some(json!({ "date": "2027-01-10" })),
        ),
        ("POST", "/v1/blocks/blk-scope/remove", None),
    ] {
        let (st, _) = http_json(&base, method, path, Some(&tok_read), body.as_ref()).await?;
        assert_eq!(st, 403, "expected 403 for read token on {method} {path}");
    }

    // write:plan cannot read, can write.
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-10&to=2027-01-10",
        Some(&tok_write),
        None,
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok_write),
        Some(&create_body),
    )
    .await?;
    assert_eq!(st, 201);
    let (st, _) = http_json(
        &base,
        "PATCH",
        "/v1/blocks/blk-scope",
        Some(&tok_write),
        Some(&json!({ "title": "Yes" })),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks/blk-scope/skip",
        Some(&tok_write),
        Some(&json!({ "date": "2027-01-10" })),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks/blk-scope/remove",
        Some(&tok_write),
        None,
    )
    .await?;
    assert_eq!(st, 200);

    // Unrelated scopes rejected everywhere.
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/blocks?from=2027-01-10&to=2027-01-10",
        Some(&tok_tasks),
        None,
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/blocks",
        Some(&tok_tasks),
        Some(&create_body),
    )
    .await?;
    assert_eq!(st, 403);

    handle.abort();
    Ok(())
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
