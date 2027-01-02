use everything_domain::{KPLUS_PACKAGE, TokenScope};
use everything_server::app;
use everything_server::db;
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

fn sha256_hex(s: &str) -> String {
    let mut h = Sha256::new();
    h.update(s.as_bytes());
    hex::encode(h.finalize())
}

fn sample_statement() -> String {
    "\
PAGE/OF 1/1
Account MR. SAMPLE PERSON Reference Code 00000000000000000000
1 Example Road Account Number 123-4-56789-0
Period 01/01/2027 - 15/01/2027
1/1(0000) Ending Balance 4,980.00
Total Withdrawal 1 Items 120.00
Total Deposit 1 Items 100.00
01-01-27 Beginning Balance 5,000.00
05-01-27 12:00 Payment 120.00 4,880.00 K PLUS Paid for Ref A1 NOODLE SHOP
06-01-27 13:00 Transfer Deposit 100.00 4,980.00 K PLUS From X1111 BROTHER EXAMPLE
Issued by K PLUS
KBPDF-FM000-CA_SA-V.0-00-00
"
    .to_string()
}

#[test]
fn v14_migration_is_idempotent_and_creates_tables() -> Result<(), Box<dyn std::error::Error>> {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch("PRAGMA user_version = 13;")?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(ver, 19);
    let count: i64 = conn.query_row(
        "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table' AND name IN ('contacts', 'money_owes')",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(count, 2);
    Ok(())
}

#[tokio::test]
async fn contacts_owes_crud_validation_idempotency_and_remap()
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
    let (_, tok_read) = state
        .write(|c| issue_token(c, "reader", &[TokenScope::ReadMoney], None, None))
        .await?;
    let (_, tok_tasks) = state
        .write(|c| issue_token(c, "tasks", &[TokenScope::ReadTasks], None, None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    // Scopes enforced
    assert_eq!(
        http_json(&base, "GET", "/v1/contacts", Some(&tok_tasks), None)
            .await?
            .0,
        403
    );
    assert_eq!(
        http_json(&base, "GET", "/v1/money/owes", Some(&tok_tasks), None)
            .await?
            .0,
        403
    );
    assert_eq!(
        http_json(
            &base,
            "PUT",
            "/v1/contacts/c-bro",
            Some(&tok_read),
            Some(&json!({ "name": "Brother" }))
        )
        .await?
        .0,
        403
    );

    // Not exposed over MCP
    let (_, mcp) = http_json(
        &base,
        "POST",
        "/mcp",
        Some(&tok_rw),
        Some(&json!({ "jsonrpc": "2.0", "id": 1, "method": "tools/list" })),
    )
    .await?;
    let mcp_text = mcp.to_string();
    assert!(!mcp_text.contains("contact"));
    assert!(!mcp_text.contains("owe"));

    // Idempotent PUT contact & rename
    let (st, c1) = http_json(
        &base,
        "PUT",
        "/v1/contacts/c-bro",
        Some(&tok_rw),
        Some(&json!({ "name": "Brother", "note": "family" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(c1["contact"]["balanceSatang"], 0);

    let (st, c1b) = http_json(
        &base,
        "PUT",
        "/v1/contacts/c-bro",
        Some(&tok_rw),
        Some(&json!({ "name": "Bro Example", "note": "family" })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(c1b["contact"]["name"], "Bro Example");

    // Validation errors never echo names or amounts
    let (st, err_raw) = http_raw(
        &base,
        "PUT",
        "/v1/contacts/c-bad",
        Some(&tok_rw),
        r#"{"name":"   "}"#,
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_raw.contains("Bro Example"));

    // Upload K PLUS alert first (120 baht out on Jan 5), attach split owe before statement arrives
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "items": [{
                "externalId": "k-lunch",
                "package": KPLUS_PACKAGE,
                "postedAt": "2027-01-05T05:00:00Z",
                "title": "Withdrawal",
                "text": "Account No. xxx-x-x6789-x Amount 120.00 Baht Date 5 Jan 27 12:00 PM"
            }]
        })),
    )
    .await?;
    assert_eq!(st, 200);

    let alert_month = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=personal",
        Some(&tok_read),
        None,
    )
    .await?
    .1;
    let alert_id = alert_month["transactions"][0]["id"]
        .as_str()
        .ok_or("missing alert id")?
        .to_string();
    assert!(alert_id.starts_with("notif:"));

    // Attach 60 baht share to the alert (idempotent PUT)
    let owe_body = json!({
        "contactId": "c-bro",
        "kind": "they_owe",
        "amountSatang": 6_000,
        "txId": alert_id,
        "occurredOn": "2027-01-05",
        "note": "half noodles"
    });
    assert_eq!(
        http_json(
            &base,
            "PUT",
            "/v1/money/owes/o-lunch",
            Some(&tok_rw),
            Some(&owe_body)
        )
        .await?
        .0,
        200
    );
    assert_eq!(
        http_json(
            &base,
            "PUT",
            "/v1/money/owes/o-lunch",
            Some(&tok_rw),
            Some(&owe_body)
        )
        .await?
        .0,
        200
    );

    // Override on alert too
    assert_eq!(
        http_json(
            &base,
            "PUT",
            &format!("/v1/money/transactions/{alert_id}"),
            Some(&tok_rw),
            Some(&json!({ "space": "personal", "treatment": "spend" }))
        )
        .await?
        .0,
        200
    );

    // Upload statement covering 01-15 Jan -> replaces notif:... with statement row id
    let stmt = sample_statement();
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&stmt),
            "filename": "jan.pdf",
            "pageCount": 1,
            "text": stmt
        })),
    )
    .await?;
    assert_eq!(st, 201);

    let month = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=personal",
        Some(&tok_read),
        None,
    )
    .await?
    .1;
    assert_eq!(month["spentSatang"], 6_000);
    assert_eq!(month["owedToMeSatang"], 6_000);
    assert_eq!(month["iOweSatang"], 0);
    let txs = month["transactions"].as_array().ok_or("missing txs")?;
    let stmt_out = txs
        .iter()
        .find(|t| t["amountSatang"] == -12_000)
        .ok_or("missing stmt out")?;
    let stmt_out_id = stmt_out["id"].as_str().ok_or("missing id")?;
    assert!(!stmt_out_id.starts_with("notif:"));
    assert_eq!(stmt_out["myAmountSatang"], -6_000);
    assert_eq!(stmt_out["owes"].as_array().map(Vec::len), Some(1));
    assert_eq!(stmt_out["owes"][0]["contactName"], "Bro Example");

    // Trying to add another 60.01 share directly on the statement row must fail (remapped owe counts!)
    let (st, err_raw) = http_raw(
        &base,
        "PUT",
        "/v1/money/owes/o-over",
        Some(&tok_rw),
        &json!({
            "contactId": "c-bro",
            "kind": "they_owe",
            "amountSatang": 6_001,
            "txId": stmt_out_id,
            "occurredOn": "2027-01-05"
        })
        .to_string(),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_raw.contains("6001"));

    // Mixing repayment onto a tx with share must fail
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/owes/o-mix",
        Some(&tok_rw),
        Some(&json!({
            "contactId": "c-bro",
            "kind": "i_paid",
            "amountSatang": 1_000,
            "txId": stmt_out_id,
            "occurredOn": "2027-01-05"
        })),
    )
    .await?;
    assert_eq!(st, 400);

    // Deleting contact with non-zero balance returns 409
    assert_eq!(
        http_json(&base, "DELETE", "/v1/contacts/c-bro", Some(&tok_rw), None)
            .await?
            .0,
        409
    );

    // Record they_paid on incoming 100 baht tx (60 paid back -> 40 income, balance 0)
    let stmt_in = txs
        .iter()
        .find(|t| t["amountSatang"] == 10_000)
        .ok_or("missing stmt in")?;
    let stmt_in_id = stmt_in["id"].as_str().ok_or("missing in id")?;
    assert_eq!(
        http_json(
            &base,
            "PUT",
            "/v1/money/owes/o-repay",
            Some(&tok_rw),
            Some(&json!({
                "contactId": "c-bro",
                "kind": "they_paid",
                "amountSatang": 6_000,
                "txId": stmt_in_id,
                "occurredOn": "2027-01-06"
            }))
        )
        .await?
        .0,
        200
    );

    let month_after = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=personal",
        Some(&tok_read),
        None,
    )
    .await?
    .1;
    assert_eq!(month_after["incomeSatang"], 4_000);
    assert_eq!(month_after["owedToMeSatang"], 0);
    assert_eq!(month_after["iOweSatang"], 0);

    // Filter owes by contactId
    let (_, owes_list) = http_json(
        &base,
        "GET",
        "/v1/money/owes?contactId=c-bro",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(owes_list["owes"].as_array().map(Vec::len), Some(2));

    // Deleting owe returns 204
    assert_eq!(
        http_json(
            &base,
            "DELETE",
            "/v1/money/owes/o-repay",
            Some(&tok_rw),
            None
        )
        .await?
        .0,
        204
    );
    // Balance is non-zero again, then delete o-lunch -> balance 0 -> delete contact succeeds
    assert_eq!(
        http_json(&base, "DELETE", "/v1/contacts/c-bro", Some(&tok_rw), None)
            .await?
            .0,
        409
    );
    assert_eq!(
        http_json(
            &base,
            "DELETE",
            "/v1/money/owes/o-lunch",
            Some(&tok_rw),
            None
        )
        .await?
        .0,
        204
    );
    assert_eq!(
        http_json(&base, "DELETE", "/v1/contacts/c-bro", Some(&tok_rw), None)
            .await?
            .0,
        204
    );
    // Contact no longer appears
    let (_, contacts_after) =
        http_json(&base, "GET", "/v1/contacts", Some(&tok_read), None).await?;
    assert_eq!(contacts_after["contacts"].as_array().map(Vec::len), Some(0));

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
