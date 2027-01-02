use everything_domain::{MoneyNotification, MoneyStatement, MoneyStatementMeta, TokenScope};
use everything_server::app;
use everything_server::db;
use everything_server::error::AppError;
use everything_server::middleware::auth::issue_token;
use everything_server::middleware::tokens::{grant_scopes, revoke_token};
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

const SAMPLE_SHA: &str = "abcdef0123456789abcdef0123456789abcdef0123456789abcdef0123456789";

#[test]
fn v5_migration_from_v4_creates_money_tables_and_preserves_existing_data()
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
         CREATE TABLE sleep_sessions (
            id TEXT PRIMARY KEY, device_id TEXT NOT NULL, external_id TEXT NOT NULL,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, awake_minutes INTEGER NOT NULL DEFAULT 0,
            deep_minutes INTEGER, rem_minutes INTEGER, source TEXT NOT NULL,
            updated_at TEXT NOT NULL, deleted_at TEXT
         );
         INSERT INTO tasks (id, title, status, priority, rev, created_at, updated_at)
         VALUES ('t-prev', 'Existing task', 'todo', 3, 0, '2026-12-20T00:00:00Z', '2026-12-20T00:00:00Z');
         CREATE TABLE plan_blocks (
            id TEXT PRIMARY KEY, title TEXT NOT NULL, task_id TEXT, para_item_id TEXT,
            start_iso TEXT NOT NULL, end_iso TEXT NOT NULL, google_event_id TEXT,
            rev INTEGER NOT NULL DEFAULT 0, deleted_at TEXT, updated_at TEXT NOT NULL,
            CHECK (end_iso > start_iso)
         );
         PRAGMA user_version = 4;",
    )?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 14);
    let task_count: i64 = conn.query_row("SELECT COUNT(*) FROM tasks", [], |r| r.get(0))?;
    assert_eq!(task_count, 1);

    let tables: Vec<String> = {
        let mut stmt = conn.prepare(
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name LIKE 'money_%' ORDER BY name",
        )?;
        stmt.query_map([], |r| r.get(0))?
            .collect::<Result<Vec<_>, _>>()?
    };
    assert_eq!(
        tables,
        vec![
            "money_budgets",
            "money_notifications",
            "money_owes",
            "money_payee_rules",
            "money_statements",
            "money_transactions",
            "money_tx_overrides",
        ]
    );
    Ok(())
}

#[test]
fn debug_impls_redact_sensitive_money_fields() {
    let notif = MoneyNotification {
        id: "n-1".to_string(),
        device_id: "pixel".to_string(),
        external_id: "ext-1".to_string(),
        package: "com.example.bank".to_string(),
        posted_at: "2026-12-30T01:00:00.000Z".to_string(),
        title: "SECRET_TITLE_TOKEN".to_string(),
        text: "SECRET_BODY_TOKEN".to_string(),
        received_at: "2026-12-30T01:00:01.000Z".to_string(),
    };
    let meta = MoneyStatementMeta {
        id: "s-1".to_string(),
        sha256: SAMPLE_SHA.to_string(),
        filename: "SECRET_FILENAME_TOKEN.pdf".to_string(),
        source_package: Some("com.example.bank".to_string()),
        page_count: 2,
        received_at: "2026-12-30T01:00:01.000Z".to_string(),
    };
    let full = MoneyStatement {
        id: "s-1".to_string(),
        sha256: SAMPLE_SHA.to_string(),
        filename: "SECRET_FILENAME_TOKEN.pdf".to_string(),
        source_package: None,
        page_count: 2,
        received_at: "2026-12-30T01:00:01.000Z".to_string(),
        text: "SECRET_STATEMENT_TEXT".to_string(),
    };
    for rendered in [
        format!("{notif:?}"),
        format!("{meta:?}"),
        format!("{full:?}"),
    ] {
        assert!(!rendered.contains("SECRET_"));
    }
}

#[tokio::test]
async fn grant_scope_adds_scopes_deduplicates_and_enforces_guards()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_id, tok) = state
        .write(|c| issue_token(c, "phone", &[TokenScope::ReadTasks], Some("pixel"), None))
        .await?;
    let (id_dup1, _) = state
        .write(|c| issue_token(c, "dup", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (_id_dup2, _) = state
        .write(|c| issue_token(c, "dup", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (id_revoked, _) = state
        .write(|c| issue_token(c, "gone", &[TokenScope::ReadTasks], None, None))
        .await?;
    state.write(|c| revoke_token(c, "gone")).await?;

    let (base, handle) = spawn_server(state.clone()).await?;
    let (st, _) = http_json(&base, "GET", "/v1/money/summary", Some(&tok), None).await?;
    assert_eq!(st, 403);

    // Grant by label adds new scopes and deduplicates repeats.
    let updated = state
        .write(|c| {
            grant_scopes(
                c,
                "phone",
                &[
                    TokenScope::ReadTasks,
                    TokenScope::ReadMoney,
                    TokenScope::WriteMoney,
                    TokenScope::ReadMoney,
                ],
            )
        })
        .await?;
    assert_eq!(
        updated.scopes,
        vec!["read:tasks", "read:money", "write:money"]
    );
    let (st, _) = http_json(&base, "GET", "/v1/money/summary", Some(&tok), None).await?;
    assert_eq!(st, 200);

    // Ambiguous label, missing target, and revoked token are refused.
    assert!(matches!(
        state
            .write(|c| grant_scopes(c, "dup", &[TokenScope::ReadMoney]))
            .await,
        Err(AppError::Conflict(_))
    ));
    let id_dup1_copy = id_dup1.clone();
    let updated_dup = state
        .write(move |c| grant_scopes(c, &id_dup1_copy, &[TokenScope::ReadMoney]))
        .await?;
    assert_eq!(updated_dup.id, id_dup1);
    assert!(matches!(
        state
            .write(|c| grant_scopes(c, "missing", &[TokenScope::ReadMoney]))
            .await,
        Err(AppError::NotFound(_))
    ));
    assert!(matches!(
        state
            .write(move |c| grant_scopes(c, &id_revoked, &[TokenScope::ReadMoney]))
            .await,
        Err(AppError::Conflict(_))
    ));
    handle.abort();
    Ok(())
}

#[tokio::test]
async fn notifications_idempotency_filters_scopes_binding_and_limits()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok_write) = state
        .write(|c| issue_token(c, "p-w", &[TokenScope::WriteMoney], Some("pixel"), None))
        .await?;
    let (_, tok_read) = state
        .write(|c| issue_token(c, "p-r", &[TokenScope::ReadMoney], None, None))
        .await?;
    let (_, tok_health) = state
        .write(|c| {
            issue_token(
                c,
                "h",
                &[TokenScope::IngestDevice, TokenScope::WriteHealth],
                None,
                None,
            )
        })
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    // Unauthenticated & wrong scopes refused.
    let (st, _) = http_json(&base, "GET", "/v1/money/summary", None, None).await?;
    assert_eq!(st, 401);
    let (st, empty_sum) =
        http_json(&base, "GET", "/v1/money/summary", Some(&tok_read), None).await?;
    assert_eq!(st, 200);
    assert_eq!(
        empty_sum,
        json!({
            "notificationCount": 0,
            "statementCount": 0,
            "lastNotificationAt": null,
            "lastStatementAt": null,
            "unparsedStatementCount": 0,
            "accounts": [],
            "months": []
        })
    );
    let sample_batch = json!({
        "deviceId": "pixel",
        "items": [
            {
                "externalId": "n-1",
                "package": "com.example.bank",
                "postedAt": "2026-12-30T08:00:00+07:00",
                "title": "แจ้งเตือนตัวอย่าง",
                "text": "ได้รับเงิน 100.00 บาท\nบัญชีตัวอย่าง"
            },
            {
                "externalId": "n-2",
                "package": "com.example.bank",
                "postedAt": "2026-12-30T02:00:00Z",
                "title": "Sample payment",
                "text": "Paid 50.00 THB"
            },
            {
                "externalId": "n-1",
                "package": "com.example.bank",
                "postedAt": "2026-12-30T01:00:00Z",
                "title": "Duplicate inside batch",
                "text": "Ignored"
            }
        ]
    });
    for bad_tok in [&tok_read, &tok_health] {
        let (st, _) = http_json(
            &base,
            "POST",
            "/v1/money/notifications",
            Some(bad_tok),
            Some(&sample_batch),
        )
        .await?;
        assert_eq!(st, 403);
    }
    for bad_tok in [&tok_write, &tok_health] {
        let (st, _) =
            http_json(&base, "GET", "/v1/money/notifications", Some(bad_tok), None).await?;
        assert_eq!(st, 403);
    }

    // Device binding enforced.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        Some(&json!({
            "deviceId": "other-phone",
            "items": [{
                "externalId": "x", "package": "com.example.bank",
                "postedAt": "2026-12-30T01:00:00Z", "title": "t", "text": "b"
            }]
        })),
    )
    .await?;
    assert_eq!(st, 403);

    // Intra-batch duplicate + idempotent replay.
    let (st, res1) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(res1, json!({ "accepted": 2, "duplicates": 1 }));
    let (st, res2) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        Some(&sample_batch),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(res2, json!({ "accepted": 0, "duplicates": 3 }));

    // Thai multi-byte chars are counted by character, not UTF-8 byte length.
    let (st, thai_ok) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        Some(&json!({
            "deviceId": "pixel",
            "items": [{
                "externalId": "n-thai",
                "package": "com.example.bank",
                "postedAt": "2026-12-30T03:00:00Z",
                "title": "ก".repeat(500),
                "text": "ข".repeat(4000)
            }]
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(thai_ok, json!({ "accepted": 1, "duplicates": 0 }));

    // List with since & limit, plus invalid since -> 400.
    let (st, filtered) = http_json(
        &base,
        "GET",
        "/v1/money/notifications?since=2026-12-30T02:00:00Z&limit=999",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(filtered["notifications"].as_array().map(Vec::len), Some(2));
    let (st, blank_since) = http_json(
        &base,
        "GET",
        "/v1/money/notifications?since=&limit=1",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(
        blank_since["notifications"].as_array().map(Vec::len),
        Some(1)
    );
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/money/notifications?since=not-a-date",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 400);

    // Limits & privacy: errors never echo title/text. Also verify batch atomicity.
    let too_many: Vec<Value> = (0..101)
        .map(|i| {
            json!({
                "externalId": format!("m-{i}"), "package": "com.example.bank",
                "postedAt": "2026-12-30T01:00:00Z", "title": "t", "text": "b"
            })
        })
        .collect();
    for bad in [
        json!({ "deviceId": "pixel", "items": [] }),
        json!({ "deviceId": "pixel", "items": too_many }),
        json!({ "deviceId": "pixel", "items": [{
            "externalId": "new-atomic", "package": "com.example.bank",
            "postedAt": "2026-12-30T01:00:00Z", "title": "ok", "text": "ok"
        }, {
            "externalId": "bad-title", "package": "com.example.bank",
            "postedAt": "2026-12-30T01:00:00Z",
            "title": format!("LEAK_TITLE_{}", "a".repeat(500)), "text": "ok"
        }]}),
        json!({ "deviceId": "pixel", "items": [{
            "externalId": "bad-text", "package": "com.example.bank",
            "postedAt": "2026-12-30T01:00:00Z", "title": "ok",
            "text": format!("LEAK_TEXT_{}", "b".repeat(4000))
        }]}),
        json!({ "deviceId": "pixel", "items": [{
            "externalId": "e".repeat(201), "package": "com.example.bank",
            "postedAt": "2026-12-30T01:00:00Z", "title": "ok", "text": "ok"
        }]}),
        json!({ "deviceId": "pixel", "items": [{
            "externalId": "bad-pkg", "package": "p".repeat(201),
            "postedAt": "2026-12-30T01:00:00Z", "title": "ok", "text": "ok"
        }]}),
    ] {
        let (st, raw) = http_raw(
            &base,
            "POST",
            "/v1/money/notifications",
            Some(&tok_write),
            &bad.to_string(),
        )
        .await?;
        assert_eq!(st, 400);
        assert!(!raw.contains("LEAK_"));
    }

    // Confirm atomic rejection did not insert "new-atomic".
    let (st, all_after) = http_json(
        &base,
        "GET",
        "/v1/money/notifications",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(all_after["notifications"].as_array().map(Vec::len), Some(3));

    // Malformed JSON does not echo content.
    let (st, raw) = http_raw(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        r#"{"deviceId":"pixel","title":"LEAK_RAW_JSON",}"#,
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!raw.contains("LEAK_"));

    // Notification route keeps the global 1 MiB body limit.
    let oversized_notif = json!({
        "deviceId": "pixel",
        "items": [{
            "externalId": "big", "package": "com.example.bank",
            "postedAt": "2026-12-30T01:00:00Z", "title": "t", "text": "x".repeat(1_200_000)
        }]
    });
    let (st, _) = http_raw(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_write),
        &oversized_notif.to_string(),
    )
    .await?;
    assert_eq!(st, 413);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn statements_dedup_large_body_limits_binding_and_no_mcp_tools()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, tok_rw) = state
        .write(|c| {
            issue_token(
                c,
                "phone",
                &[TokenScope::ReadMoney, TokenScope::WriteMoney],
                Some("pixel"),
                None,
            )
        })
        .await?;
    let (_, tok_admin) = state
        .write(|c| issue_token(c, "admin", &[TokenScope::Admin], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    // Device binding enforced.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "wrong-device", "sha256": SAMPLE_SHA,
            "filename": "s.pdf", "pageCount": 1, "text": "hello"
        })),
    )
    .await?;
    assert_eq!(st, 403);

    // Create returns 201 with metadata only (no text).
    let (st, created) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": SAMPLE_SHA,
            "filename": "sample-2026-12.pdf",
            "sourcePackage": "com.example.bank",
            "pageCount": 4,
            "text": "SAMPLE STATEMENT LINE 1"
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert!(created["statement"].get("text").is_none());
    let stmt_id = created["statement"]["id"]
        .as_str()
        .ok_or("missing id")?
        .to_string();

    // Duplicate sha256 (even uppercase hex) returns 200 with existing metadata.
    let (st, dup) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": SAMPLE_SHA.to_ascii_uppercase(),
            "filename": "renamed.pdf",
            "pageCount": 9,
            "text": "DIFFERENT TEXT IGNORED"
        })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(dup["statement"]["id"], stmt_id);
    assert_eq!(dup["statement"]["filename"], "sample-2026-12.pdf");

    // Large statement (> 1 MiB, multi-byte Thai text up to 800k chars) succeeds.
    let big_sha = "1111111111111111111111111111111111111111111111111111111111111111";
    let (st, big_res) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": big_sha,
            "filename": "large-sample.pdf",
            "pageCount": 120,
            "text": "ก".repeat(800_000)
        })),
    )
    .await?;
    assert_eq!(st, 201);
    assert!(big_res["statement"].get("text").is_none());

    // List returns metadata only; detail returns full text; unknown returns 404.
    let (st, list_res) =
        http_json(&base, "GET", "/v1/money/statements", Some(&tok_rw), None).await?;
    assert_eq!(st, 200);
    let items = list_res["statements"].as_array().ok_or("not array")?;
    assert_eq!(items.len(), 2);
    assert!(items.iter().all(|item| item.get("text").is_none()));

    let (st, detail) = http_json(
        &base,
        "GET",
        &format!("/v1/money/statements/{stmt_id}"),
        Some(&tok_rw),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(detail["statement"]["text"], "SAMPLE STATEMENT LINE 1");

    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/money/statements/does-not-exist",
        Some(&tok_rw),
        None,
    )
    .await?;
    assert_eq!(st, 404);

    // Summary reflects both statements and excludes soft-deleted ones.
    let (st, sum1) = http_json(&base, "GET", "/v1/money/summary", Some(&tok_rw), None).await?;
    assert_eq!(st, 200);
    assert_eq!(sum1["statementCount"], 2);
    assert!(sum1["lastStatementAt"].is_string());

    // Soft-deleted statements are hidden from list, detail, and summary.
    let del_id = stmt_id.clone();
    state
        .write(move |c| {
            c.execute(
                "UPDATE money_statements SET deleted_at = '2026-12-31T00:00:00Z' WHERE id = ?1",
                [del_id],
            )?;
            Ok(())
        })
        .await?;
    let (st, _) = http_json(
        &base,
        "GET",
        &format!("/v1/money/statements/{stmt_id}"),
        Some(&tok_rw),
        None,
    )
    .await?;
    assert_eq!(st, 404);
    let (st, sum_after_del) =
        http_json(&base, "GET", "/v1/money/summary", Some(&tok_rw), None).await?;
    assert_eq!(st, 200);
    assert_eq!(sum_after_del["statementCount"], 1);

    // Validation errors never echo filename or text.
    for bad in [
        json!({ "deviceId": "pixel", "sha256": "abc", "filename": "LEAK_FN.pdf", "pageCount": 1, "text": "ok" }),
        json!({ "deviceId": "pixel", "sha256": "2".repeat(64), "filename": format!("LEAK_FN_{}", "f".repeat(255)), "pageCount": 1, "text": "ok" }),
        json!({ "deviceId": "pixel", "sha256": "2".repeat(64), "filename": "ok.pdf", "pageCount": 0, "text": "LEAK_TEXT" }),
        json!({ "deviceId": "pixel", "sha256": "2".repeat(64), "filename": "ok.pdf", "pageCount": 10001, "text": "ok" }),
        json!({ "deviceId": "pixel", "sha256": "2".repeat(64), "filename": "ok.pdf", "pageCount": 1, "text": format!("LEAK_BIG_{}", "a".repeat(800_000)) }),
    ] {
        let (st, raw) = http_raw(
            &base,
            "POST",
            "/v1/money/statements",
            Some(&tok_rw),
            &bad.to_string(),
        )
        .await?;
        assert_eq!(st, 400);
        assert!(!raw.contains("LEAK_"));
    }

    // No money MCP tools exposed.
    let (st, tools) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_admin),
        Some(&json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;
    assert_eq!(st, 200);
    let names: Vec<&str> = tools["result"]["tools"]
        .as_array()
        .ok_or("missing tools")?
        .iter()
        .filter_map(|t| t["name"].as_str())
        .collect();
    assert!(names.iter().all(|name| !name.contains("money")));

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
    let payload = body.map(ToString::to_string).unwrap_or_default();
    let (status, rest) = http_raw(addr, method, path, token, &payload).await?;
    let parsed: Value = if rest.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(&rest)?
    };
    Ok((status, parsed))
}

async fn http_raw(
    addr: &str,
    method: &str,
    path: &str,
    token: Option<&str>,
    payload: &str,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let bytes = payload.as_bytes();
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        bytes.len()
    );
    if !payload.is_empty() {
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
    Ok((status, rest.to_string()))
}
