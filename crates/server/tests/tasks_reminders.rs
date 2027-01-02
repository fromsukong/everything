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
fn v6_migration_from_v5_keeps_existing_rows_and_is_idempotent()
-> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch(
        "CREATE TABLE tasks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, notes TEXT, status TEXT NOT NULL,
            priority INTEGER NOT NULL, estimate_minutes INTEGER, para_item_id TEXT,
            due_date TEXT, rev INTEGER NOT NULL DEFAULT 0, created_at TEXT NOT NULL,
            completed_at TEXT, deleted_at TEXT, updated_at TEXT NOT NULL,
            external_source TEXT, external_id TEXT, external_url TEXT,
            external_snapshot TEXT
         );
         INSERT INTO tasks (id, title, status, priority, rev, created_at, updated_at)
         VALUES ('t-v5', 'Existing v5 task', 'todo', 2, 3, '2026-12-20T00:00:00Z', '2026-12-20T00:00:00Z');
         CREATE TABLE plan_blocks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, task_id TEXT, para_item_id TEXT,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, google_event_id TEXT,
            rev INTEGER NOT NULL DEFAULT 0, deleted_at TEXT, updated_at TEXT NOT NULL,
            CHECK (end_iso > start_iso)
         );
         CREATE TABLE money_statements (
            id TEXT PRIMARY KEY, sha256 TEXT NOT NULL UNIQUE, filename TEXT NOT NULL,
            source_package TEXT, page_count INTEGER NOT NULL CHECK (page_count >= 1),
            text TEXT NOT NULL, received_at TEXT NOT NULL, deleted_at TEXT
         );
         PRAGMA user_version = 5;",
    )?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;

    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 14);

    let (title, notify, planned_date, planned_time, repeat_rule, anchor): (
        String,
        i64,
        Option<String>,
        Option<String>,
        Option<String>,
        Option<i64>,
    ) = conn.query_row(
        "SELECT title, notify, planned_date, planned_time, repeat_rule, repeat_anchor_day
         FROM tasks WHERE id = 't-v5'",
        [],
        |r| {
            Ok((
                r.get(0)?,
                r.get(1)?,
                r.get(2)?,
                r.get(3)?,
                r.get(4)?,
                r.get(5)?,
            ))
        },
    )?;
    assert_eq!(title, "Existing v5 task");
    assert_eq!(notify, 1);
    assert_eq!(planned_date, None);
    assert_eq!(planned_time, None);
    assert_eq!(repeat_rule, None);
    assert_eq!(anchor, None);

    let item_table: String = conn.query_row(
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name = 'task_items'",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(item_table, "task_items");
    Ok(())
}

#[tokio::test]
async fn idempotent_create_with_items_and_validation() -> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok_write) = state
        .write(|c| {
            issue_token(
                c,
                "writer",
                &[TokenScope::ReadTasks, TokenScope::WriteTasks],
                None,
                None,
            )
        })
        .await?;
    let (_, tok_read) = state
        .write(|c| issue_token(c, "reader", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (base, handle) = spawn_server(state).await?;

    // Validation errors -> 400.
    for bad_body in [
        json!({ "title": "Bad date", "plannedDate": "2027-02-29" }),
        json!({ "title": "Bad time", "plannedTime": "25:00" }),
        json!({ "title": "Repeat no date", "repeat": "daily" }),
        json!({
            "title": "Empty item",
            "items": [{ "id": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1", "title": "   " }]
        }),
        json!({
            "title": "Long item",
            "items": [{ "id": "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2", "title": "x".repeat(201) }]
        }),
    ] {
        let (st, _) = http_json(
            &base,
            "POST",
            "/v1/tasks",
            Some(&tok_write),
            Some(&bad_body),
        )
        .await?;
        assert_eq!(st, 400, "expected 400 for {bad_body}");
    }

    // Scope enforcement: read-only token cannot write.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_read),
        Some(&json!({ "title": "Blocked" })),
    )
    .await?;
    assert_eq!(st, 403);

    // Atomic create with items + replay returns existing unchanged.
    let task_id = "10000000-0000-4000-8000-000000000001";
    let i1 = "10000000-0000-4000-8000-000000000011";
    let i2 = "10000000-0000-4000-8000-000000000012";
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_write),
        Some(&json!({
            "id": task_id,
            "title": "Groceries",
            "plannedDate": "2027-01-15",
            "plannedTime": "18:30",
            "notify": true,
            "items": [
                { "id": i1, "title": " Milk " },
                { "id": i2, "title": "Eggs" }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(created["task"]["plannedDate"], "2027-01-15");
    assert_eq!(created["task"]["plannedTime"], "18:30");
    assert_eq!(created["task"]["notify"], true);
    assert_eq!(created["task"]["items"].as_array().map(Vec::len), Some(2));
    assert_eq!(created["task"]["items"][0]["title"], "Milk");
    assert_eq!(created["task"]["items"][0]["done"], false);
    assert_eq!(created["task"]["items"][1]["title"], "Eggs");

    // Replay with changed title & items returns 200 and original task/items unchanged.
    let (st, replay) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_write),
        Some(&json!({
            "id": task_id,
            "title": "Different",
            "items": [{ "id": "10000000-0000-4000-8000-000000000099", "title": "Bread" }]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(replay["task"]["title"], "Groceries");
    assert_eq!(replay["task"]["items"].as_array().map(Vec::len), Some(2));

    // New task reusing an existing item id rolls back atomically with 409.
    let dup_task_id = "10000000-0000-4000-8000-000000000002";
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok_write),
        Some(&json!({
            "id": dup_task_id,
            "title": "Should rollback",
            "items": [{ "id": i1, "title": "Conflict" }]
        })),
    )
    .await?;
    assert_eq!(st, 409);
    let (st, _) = http_json(
        &base,
        "GET",
        &format!("/v1/tasks/{dup_task_id}"),
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 404);

    // List endpoint includes items ordered by position.
    let (st, listed) = http_json(&base, "GET", "/v1/tasks", Some(&tok_read), None).await?;
    assert_eq!(st, 200);
    assert_eq!(listed["tasks"][0]["items"][0]["id"], i1);
    assert_eq!(listed["tasks"][0]["items"][1]["id"], i2);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn item_set_done_replay_remove_suggestions_and_reschedule_replay()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| {
            issue_token(
                c,
                "dev",
                &[TokenScope::ReadTasks, TokenScope::WriteTasks],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state).await?;

    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({
            "title": "Shop",
            "plannedDate": "2027-01-10",
            "plannedTime": "09:00"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    let task_id = created["task"]["id"].as_str().ok_or("no id")?.to_string();

    // Add item + idempotent replay (does not bump rev).
    let item1 = "20000000-0000-4000-8000-000000000001";
    let (st, a1) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/items"),
        Some(&tok),
        Some(&json!({ "id": item1, "title": "milk" })),
    )
    .await?;
    assert_eq!(st, 201);
    assert_eq!(a1["task"]["rev"], 0);
    let (st, a2) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/items"),
        Some(&tok),
        Some(&json!({ "id": item1, "title": "ignored replay" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(a2["task"]["items"][0]["title"], "milk");
    assert_eq!(a2["task"]["rev"], 0);

    // Set done = true twice (set-state, never toggles; preserves doneAt; rev stays 0).
    let (st, d1) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}/items/{item1}"),
        Some(&tok),
        Some(&json!({ "done": true })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(d1["task"]["items"][0]["done"], true);
    let first_done_at = d1["task"]["items"][0]["doneAt"].clone();
    assert!(first_done_at.is_string());
    assert_eq!(d1["task"]["rev"], 0);

    let (st, d2) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}/items/{item1}"),
        Some(&tok),
        Some(&json!({ "done": true })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(d2["task"]["items"][0]["done"], true);
    assert_eq!(d2["task"]["items"][0]["doneAt"], first_done_at);

    // Explicitly uncheck.
    let (st, u1) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}/items/{item1}"),
        Some(&tok),
        Some(&json!({ "done": false, "title": "Milk" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(u1["task"]["items"][0]["done"], false);
    assert!(u1["task"]["items"][0]["doneAt"].is_null());
    assert_eq!(u1["task"]["items"][0]["title"], "Milk");

    // Add second task with "milk" so suggestion count is 2 > 1 for "Eggs".
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({
            "title": "Shop 2",
            "items": [
                { "id": "20000000-0000-4000-8000-000000000002", "title": "MILK" },
                { "id": "20000000-0000-4000-8000-000000000003", "title": "Eggs" }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 201);

    let (st, sugg) = http_json(
        &base,
        "GET",
        "/v1/tasks/item-suggestions?limit=10",
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(sugg["suggestions"][0]["count"], 2);
    assert_eq!(sugg["suggestions"][1]["title"], "Eggs");

    // Remove item twice (idempotent, soft delete, rev stays 0).
    let (st, rm1) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/items/{item1}/remove"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(rm1["task"]["items"], json!([]));
    assert_eq!(rm1["task"]["rev"], 0);
    let (st, rm2) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/items/{item1}/remove"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(rm2["task"]["items"], json!([]));

    // Reschedule without expectedRev + replay is idempotent (rev bumps only once).
    let (st, rs1) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/reschedule"),
        Some(&tok),
        Some(&json!({ "plannedDate": "2027-01-20", "plannedTime": "11:15" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(rs1["task"]["plannedDate"], "2027-01-20");
    assert_eq!(rs1["task"]["plannedTime"], "11:15");
    assert_eq!(rs1["task"]["rev"], 1);
    let (st, rs2) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/reschedule"),
        Some(&tok),
        Some(&json!({ "plannedDate": "2027-01-20", "plannedTime": "11:15" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(rs2["task"]["rev"], 1);

    // Clearing plannedTime via explicit null.
    let (st, rs3) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/reschedule"),
        Some(&tok),
        Some(&json!({ "plannedDate": "2027-01-20", "plannedTime": null })),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(rs3["task"]["plannedTime"].is_null());

    // PATCH double-option clearing & repeat-requires-plannedDate guard.
    let rev = rs3["task"]["rev"].as_i64().ok_or("no rev")?;
    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok),
        Some(&json!({ "expectedRev": rev, "repeat": "weekly", "plannedDate": null })),
    )
    .await?;
    assert_eq!(st, 400);

    let (st, patched) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok),
        Some(&json!({ "expectedRev": rev, "plannedDate": null, "repeat": null, "notify": false })),
    )
    .await?;
    assert_eq!(st, 200);
    assert!(patched["task"]["plannedDate"].is_null());
    assert!(patched["task"]["repeat"].is_null());
    assert_eq!(patched["task"]["notify"], false);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn repeating_task_complete_creates_exactly_one_next_task()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    let task_id = "30000000-0000-4000-8000-000000000001";
    let item_id = "30000000-0000-4000-8000-000000000011";
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/tasks",
        Some(&tok),
        Some(&json!({
            "id": task_id,
            "title": "Pay rent",
            "notes": "Bank transfer",
            "priority": 1,
            "plannedDate": "2099-01-31",
            "dueDate": "2099-02-02",
            "plannedTime": "10:00",
            "notify": true,
            "repeat": "monthly",
            "items": [{ "id": item_id, "title": "Save receipt" }]
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Check off checklist item before completing.
    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}/items/{item_id}"),
        Some(&tok),
        Some(&json!({ "done": true })),
    )
    .await?;
    assert_eq!(st, 200);

    // Complete task -> creates exactly one next task.
    let (st, c1) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let next_id = c1["nextTaskId"]
        .as_str()
        .ok_or("missing nextTaskId")?
        .to_string();
    assert_ne!(next_id, task_id);

    // Replay complete -> creates nothing new.
    let (st, c2) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{task_id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert!(c2.get("nextTaskId").is_none());

    let (st, all) = http_json(&base, "GET", "/v1/tasks?status=all", Some(&tok), None).await?;
    assert_eq!(st, 200);
    assert_eq!(all["tasks"].as_array().map(Vec::len), Some(2));

    let (st, next_resp) = http_json(
        &base,
        "GET",
        &format!("/v1/tasks/{next_id}"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let next = &next_resp["task"];
    assert_eq!(next["title"], "Pay rent");
    assert_eq!(next["notes"], "Bank transfer");
    assert_eq!(next["priority"], 1);
    assert_eq!(next["status"], "todo");
    assert_eq!(next["plannedDate"], "2099-02-28");
    assert_eq!(next["dueDate"], "2099-03-02");
    assert_eq!(next["plannedTime"], "10:00");
    assert_eq!(next["notify"], true);
    assert_eq!(next["repeat"], "monthly");
    assert_eq!(next["items"].as_array().map(Vec::len), Some(1));
    assert_eq!(next["items"][0]["title"], "Save receipt");
    assert_eq!(next["items"][0]["done"], false);
    assert_ne!(next["items"][0]["id"], item_id);

    // Complete Feb 28 occurrence -> Mar 31 (anchor day 31 preserved, no drift!).
    let (st, c3) = http_json(
        &base,
        "POST",
        &format!("/v1/tasks/{next_id}/complete"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let third_id = c3["nextTaskId"].as_str().ok_or("missing third id")?;
    let (st, third_resp) = http_json(
        &base,
        "GET",
        &format!("/v1/tasks/{third_id}"),
        Some(&tok),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(third_resp["task"]["plannedDate"], "2099-03-31");
    assert_eq!(third_resp["task"]["dueDate"], "2099-04-02");

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn repeating_task_marked_done_by_patch_also_continues()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok) = state
        .write(|c| issue_token(c, "dev", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    let task_id = "40000000-0000-4000-8000-000000000001";
    let body = json!({
        "id": task_id, "title": "Water plants",
        "plannedDate": "2099-01-01", "repeat": "daily"
    });
    let (st, _) = http_json(&base, "POST", "/v1/tasks", Some(&tok), Some(&body)).await?;
    assert_eq!(st, 201);

    let (st, _) = http_json(
        &base,
        "PATCH",
        &format!("/v1/tasks/{task_id}"),
        Some(&tok),
        Some(&json!({ "expectedRev": 0, "status": "done" })),
    )
    .await?;
    assert_eq!(st, 200);

    let (_, open) = http_json(&base, "GET", "/v1/tasks", Some(&tok), None).await?;
    assert_eq!(open["tasks"].as_array().map(Vec::len), Some(1));
    assert_eq!(open["tasks"][0]["plannedDate"], "2099-01-02");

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
