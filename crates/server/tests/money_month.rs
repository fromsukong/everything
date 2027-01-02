use everything_domain::{KPLUS_PACKAGE, MAKE_PACKAGE, TokenScope};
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
    // Opening 5,000.00
    // 02-01 -1,000.00 Payment KBank Card   -> 4,000.00
    // 03-01   -250.00 Payment EXAMPLE SHOP -> 3,750.00
    // 04-01   -500.00 Transfer Withdrawal  -> 3,250.00
    // Withdrawals: 3 Items 1,750.00; Deposits: 0 Items 0.00; Ending: 3,250.00
    "\
PAGE/OF 1/1
Account MR. SAMPLE PERSON Reference Code 00000000000000000000
1 Example Road Account Number 123-4-56789-0
Period 01/01/2027 - 15/01/2027
1/1(0000) Ending Balance 3,250.00
Total Withdrawal 3 Items 1,750.00
Total Deposit 0 Items 0.00
01-01-27 Beginning Balance 5,000.00
02-01-27 09:00 Payment 1,000.00 4,000.00 K PLUS Paid for Ref A1 KBank Card
03-01-27 12:00 Payment 250.00 3,750.00 K PLUS Paid for Ref A2 EXAMPLE SHOP
04-01-27 14:00 Transfer Withdrawal 500.00 3,250.00 K PLUS To X1111 MR. SAMPLE PERSON+
Issued by K PLUS
KBPDF-FM000-CA_SA-V.0-00-00
"
    .to_string()
}

#[test]
fn v10_migration_applies_from_v8_and_v9() -> Result<(), Box<dyn std::error::Error>> {
    for start_ver in [8, 9] {
        let conn = Connection::open_in_memory()?;
        conn.execute_batch(&format!("PRAGMA user_version = {start_ver};"))?;
        db::migrations::apply(&conn)?;
        db::migrations::apply(&conn)?;
        let ver: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
        assert_eq!(ver, 19);
        let count: i64 = conn.query_row(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'table'
             AND name IN ('money_budgets', 'money_payee_rules', 'money_tx_overrides')",
            [],
            |r| r.get(0),
        )?;
        assert_eq!(count, 3);
    }
    Ok(())
}

#[tokio::test]
async fn money_month_budgets_rules_overrides_and_scopes() -> Result<(), Box<dyn std::error::Error>>
{
    let state = AppState::new(db::open_in_memory()?);
    state
        .write(|c| {
            c.execute(
                "INSERT INTO para_items (
                    id, slug, title, type, status, review_cadence_days, created_at, updated_at
                 ) VALUES ('proj-demo', 'proj-demo', 'Demo Project', 'project', 'active', 14,
                           '2027-01-01T00:00:00Z', '2027-01-01T00:00:00Z')",
                [],
            )?;
            Ok(())
        })
        .await?;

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
    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=personal",
        Some(&tok_tasks),
        None,
    )
    .await?;
    assert_eq!(st, 403);
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/budgets/personal",
        Some(&tok_read),
        Some(&json!({ "amountSatang": 100000 })),
    )
    .await?;
    assert_eq!(st, 403);

    // Upload statement (period_end = 2027-01-15)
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

    // Upload alerts: 1 K PLUS before cutoff (ignored), 1 K PLUS after cutoff, 1 MAKE before cutoff, 1 advert
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/notifications",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "items": [
                {
                    "externalId": "k-old",
                    "package": KPLUS_PACKAGE,
                    "postedAt": "2027-01-10T03:00:00Z",
                    "title": "Withdrawal",
                    "text": "Account No. xxx-x-x6789-x Amount 999.00 Baht Date 10 Jan 27 10:00 AM"
                },
                {
                    "externalId": "k-new",
                    "package": KPLUS_PACKAGE,
                    "postedAt": "2027-01-20T04:00:00Z",
                    "title": "Withdrawal",
                    "text": "Account No. xxx-x-x6789-x Amount 120.00 Baht Date 20 Jan 27 11:00 AM"
                },
                {
                    "externalId": "m-1",
                    "package": MAKE_PACKAGE,
                    "postedAt": "2027-01-05T05:00:00Z",
                    "title": "💸 คุณโอน ฿80.00",
                    "text": "ให้ EXAMPLE CAFE; \"coffee\""
                },
                {
                    "externalId": "k-ad",
                    "package": KPLUS_PACKAGE,
                    "postedAt": "2027-01-21T04:00:00Z",
                    "title": "eDocument",
                    "text": "Your eDocument is ready"
                }
            ]
        })),
    )
    .await?;
    assert_eq!(st, 200);

    // Verify month endpoint before budget/rules
    let (st, view) = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=personal",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let raw = view.to_string();
    assert!(!raw.contains("123-4-56789-0"));
    assert!(!raw.contains("Paid for Ref"));
    assert_eq!(view["budgetSatang"], Value::Null);
    assert_eq!(view["leftSatang"], Value::Null);
    // spend: 250 (stmt) + 120 (k-new) + 80 (m-1) = 450.00
    assert_eq!(view["spentSatang"], 45_000);
    assert_eq!(view["debtPaidSatang"], 100_000);
    assert_eq!(view["ownTransferSatang"], 50_000);
    assert_eq!(view["provisionalSatang"], 20_000);
    assert_eq!(view["statementThrough"], "2027-01-15");
    assert_eq!(view["history"].as_array().map(Vec::len), Some(6));

    // Set personal and project budgets; reject "all", negative, and unknown project
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/budgets/personal",
        Some(&tok_rw),
        Some(&json!({ "amountSatang": 100_000 })),
    )
    .await?;
    assert_eq!(st, 200);
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/budgets/proj-demo",
        Some(&tok_rw),
        Some(&json!({ "amountSatang": 50_000 })),
    )
    .await?;
    assert_eq!(st, 200);
    for (sp, amt) in [("all", 1000), ("missing", 1000), ("personal", -5)] {
        let (st, _) = http_json(
            &base,
            "PUT",
            &format!("/v1/money/budgets/{sp}"),
            Some(&tok_rw),
            Some(&json!({ "amountSatang": amt })),
        )
        .await?;
        assert_eq!(st, 400);
    }

    // Rule assigns EXAMPLE CAFE to proj-demo as spend; error never echoes payee
    let (st, err_raw) = http_raw(
        &base,
        "PUT",
        "/v1/money/rules",
        Some(&tok_rw),
        &json!({ "payee": "SECRET_PAYEE_NAME", "treatment": "invalid" }).to_string(),
    )
    .await?;
    assert_eq!(st, 400);
    assert!(!err_raw.contains("SECRET_PAYEE_NAME"));

    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/rules",
        Some(&tok_rw),
        Some(&json!({
            "payee": "  example   cafe ",
            "space": "proj-demo",
            "treatment": "spend"
        })),
    )
    .await?;
    assert_eq!(st, 200);

    // Override beats rule: move the MAKE tx back to personal and mark not_spending
    let proj_view = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=proj-demo",
        Some(&tok_read),
        None,
    )
    .await?
    .1;
    assert_eq!(proj_view["spentSatang"], 8_000);
    assert_eq!(proj_view["leftSatang"], 42_000);
    let make_tx_id = proj_view["transactions"][0]["id"]
        .as_str()
        .ok_or("missing make tx id")?
        .to_string();

    let (st, _) = http_json(
        &base,
        "PUT",
        &format!("/v1/money/transactions/{make_tx_id}"),
        Some(&tok_rw),
        Some(&json!({ "space": "personal", "treatment": "not_spending" })),
    )
    .await?;
    assert_eq!(st, 200);

    // Missing tx returns 404
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/transactions/does-not-exist",
        Some(&tok_rw),
        Some(&json!({ "treatment": "spend" })),
    )
    .await?;
    assert_eq!(st, 404);

    // space=all sums both budgets and only remaining spend (250 + 120 = 370.00)
    let (st, all_view) = http_json(
        &base,
        "GET",
        "/v1/money/month?month=2027-01&space=all",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(all_view["budgetSatang"], 150_000);
    assert_eq!(all_view["spentSatang"], 37_000);
    assert_eq!(all_view["leftSatang"], 113_000);

    // Setting budget to 0 removes it
    let (st, cleared) = http_json(
        &base,
        "PUT",
        "/v1/money/budgets/proj-demo",
        Some(&tok_rw),
        Some(&json!({ "amountSatang": 0 })),
    )
    .await?;
    assert_eq!(st, 200);
    assert_eq!(cleared["budgetSatang"], Value::Null);

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn payee_rules_are_refused_for_names_many_rows_share()
-> Result<(), Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?);
    let (_, token) = state
        .write(|c| issue_token(c, "phone", &[TokenScope::WriteMoney], Some("pixel"), None))
        .await?;
    let (base, handle) = spawn_server(state.clone()).await?;

    let mut replies = Vec::new();
    for payee in ["Deposit", "  WITHDRAWAL ", "card"] {
        let body = json!({ "payee": payee, "space": "personal", "treatment": "debt" }).to_string();
        let (st, reply) = http_raw(&base, "PUT", "/v1/money/rules", Some(&token), &body).await?;
        assert_eq!(st, 400);
        assert!(!reply.to_lowercase().contains(&payee.trim().to_lowercase()));
        replies.push(reply);
    }
    // One fixed reply, so nothing from the request can be echoed.
    replies.dedup();
    assert_eq!(replies.len(), 1);
    let saved: i64 = state
        .read(|c| Ok(c.query_row("SELECT COUNT(*) FROM money_payee_rules", [], |r| r.get(0))?))
        .await?;
    assert_eq!(saved, 0);

    // A payee whose name only contains one of those words is still a payee.
    let (st, _) = http_json(
        &base,
        "PUT",
        "/v1/money/rules",
        Some(&token),
        Some(&json!({ "payee": "EXAMPLE CARD SHOP", "treatment": "spend" })),
    )
    .await?;
    assert_eq!(st, 200);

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
