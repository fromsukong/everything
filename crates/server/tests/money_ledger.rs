use everything_domain::{
    MoneyAccountSummary, MoneyMonthSummary, MoneyPayeeSummary, MoneySummary, MoneyTransactionView,
    TokenScope,
};
use everything_server::app;
use everything_server::db;
use everything_server::features::money::ledger_service;
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use serde_json::{Value, json};
use sha2::{Digest, Sha256};
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

fn sha256_hex(s: &str) -> String {
    let mut h = Sha256::new();
    h.update(s.as_bytes());
    hex::encode(h.finalize())
}

fn stmt_july() -> String {
    // Opening 1,000.00
    // 10-07 +200.00 income (salary)        -> 1,200.00
    // 12-07 -100.00 card (no counterparty) -> 1,100.00
    // 13-07  +40.00 reversal (Error Corr)  -> 1,140.00
    // 15-07  -80.00 payment PAYEE ONE      -> 1,060.00
    // 16-07  -70.00 payment PAYEE TWO      ->   990.00
    // 17-07  -60.00 payment PAYEE THREE    ->   930.00
    // 18-07  -50.00 payment PAYEE FOUR     ->   880.00
    // 19-07  -30.00 payment PAYEE FIVE     ->   850.00
    // 20-07  -20.00 payment PAYEE SIX      ->   830.00
    // 21-07  -50.00 own_out                ->   780.00
    // 22-07  +20.00 own_in                 ->   800.00
    // Withdrawals: 8 items, 100+80+70+60+50+30+20+50 = 460.00
    // Deposits:    3 items, 200+40+20 = 260.00
    // Ending: 1000 + 260 - 460 = 800.00
    // Invariant: opening(100000) + income(20000) - spend(41000-4000=37000) + ownNet(-3000) = 80000
    "\
PAGE/OF 1/1
Account MR. SAMPLE PERSON Reference Code 00000000000000000000
1 Example Road Account Number 123-4-56789-0
Period 01/07/2026 - 31/07/2026
1/1(0000) Ending Balance 800.00
Total Withdrawal 8 Items 460.00
Total Deposit 3 Items 260.00
01-07-26 Beginning Balance 1,000.00
10-07-26 09:00 Automatic Deposit 200.00 1,200.00 Automatic Transfer From EXAMPLE BANK X9999 EXAMPLE EMPLOYER+
12-07-26 10:00 Debit Card Spending 100.00 1,100.00 EDC/E-Commerce Ref Code EDC001
13-07-26 11:00 Error Correction 40.00 1,140.00 EDC/E-Commerce Ref Code EDC001
15-07-26 12:00 Payment 80.00 1,060.00 K PLUS Paid for Ref A1 PAYEE ONE
16-07-26 12:00 Payment 70.00 990.00 K PLUS Paid for Ref A2 PAYEE TWO
17-07-26 12:00 Payment 60.00 930.00 K PLUS Paid for Ref A3 PAYEE THREE
18-07-26 12:00 Payment 50.00 880.00 K PLUS Paid for Ref A4 PAYEE FOUR
19-07-26 12:00 Payment 30.00 850.00 K PLUS Paid for Ref A5 PAYEE FIVE
20-07-26 12:00 Payment 20.00 830.00 K PLUS Paid for Ref A6 PAYEE SIX
21-07-26 13:00 Transfer Withdrawal 50.00 780.00 K PLUS To X1111 MR. SAMPLE PERSON+
22-07-26 14:00 Transfer Deposit 20.00 800.00 K PLUS From X1111 MR. SAMPLE PERSON+
Issued by K PLUS
KBPDF-FM000-CA_SA-V.0-00-00
"
    .to_string()
}

fn stmt_august_overlapping_with_identical_rows() -> String {
    // Includes 22-07-26 row (overlapping!) plus identical tuples at 02-08-26 12:01.
    // Opening: 780.00
    // 22-07 +20.00 own_in  -> 800.00 (overlaps July!)
    // 02-08 -50.00 payment -> 750.00
    // 02-08 +50.00 income  -> 800.00
    // 02-08 -50.00 payment -> 750.00 (identical tuple #2!)
    // 02-08 +50.00 income  -> 800.00 (identical tuple #2!)
    // Withdrawals: 2 items 100.00; Deposits: 3 items 120.00; Ending: 800.00
    "\
PAGE/OF 1/1
Account MR. SAMPLE PERSON Reference Code 00000000000000000000
1 Example Road Account Number 123-4-56789-0
Period 22/07/2026 - 31/08/2026
1/1(0000) Ending Balance 800.00
Total Withdrawal 2 Items 100.00
Total Deposit 3 Items 120.00
22-07-26 Beginning Balance 780.00
22-07-26 14:00 Transfer Deposit 20.00 800.00 K PLUS From X1111 MR. SAMPLE PERSON+
02-08-26 12:01 Payment 50.00 750.00 K PLUS Paid for Ref B1 EXAMPLE TRADING
02-08-26 12:01 Transfer Deposit 50.00 800.00 K PLUS From X2222 MS. OTHER NAME+
02-08-26 12:01 Payment 50.00 750.00 K PLUS Paid for Ref B1 EXAMPLE TRADING
02-08-26 12:01 Transfer Deposit 50.00 800.00 K PLUS From X2222 MS. OTHER NAME+
Issued by K PLUS
KBPDF-FM000-CA_SA-V.0-00-00
"
    .to_string()
}

fn stmt_broken_kplus() -> String {
    stmt_july().replace("Ending Balance 800.00", "Ending Balance 999.00")
}

#[test]
fn debug_impls_redact_new_money_structs() {
    let acc = MoneyAccountSummary {
        account_tail: "7890".to_string(),
        balance_satang: 123_456,
        period_start: "2026-07-01".to_string(),
        period_end: "2026-08-31".to_string(),
    };
    let payee = MoneyPayeeSummary {
        name: "SECRET_PAYEE".to_string(),
        count: 2,
        spend_satang: 98_765,
    };
    let month = MoneyMonthSummary {
        month: "2026-07".to_string(),
        income_satang: 20_000,
        spend_satang: 37_000,
        own_net_satang: -3_000,
        transaction_count: 11,
        top_payees: vec![payee.clone()],
    };
    let tx = MoneyTransactionView {
        id: "tx-1".to_string(),
        occurred_at: "2026-07-15T12:00:00+07:00".to_string(),
        amount_satang: -8_000,
        balance_satang: 106_000,
        description: "Payment".to_string(),
        counterparty: Some("SECRET_CP".to_string()),
        kind: "payment".to_string(),
        account_tail: "7890".to_string(),
    };
    let summary = MoneySummary {
        notification_count: 0,
        statement_count: 1,
        last_notification_at: None,
        last_statement_at: None,
        unparsed_statement_count: 0,
        accounts: vec![acc.clone()],
        months: vec![month.clone()],
    };
    for rendered in [
        format!("{acc:?}"),
        format!("{payee:?}"),
        format!("{month:?}"),
        format!("{tx:?}"),
        format!("{summary:?}"),
    ] {
        for secret in [
            "SECRET_", "123456", "98765", "20000", "37000", "-3000", "-8000", "106000",
        ] {
            assert!(!rendered.contains(secret), "leaked {secret} in {rendered}");
        }
    }
}

#[tokio::test]
async fn upload_parses_dedups_overlaps_summarizes_and_enforces_scopes()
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

    // Token without read:money gets 403.
    for path in ["/v1/money/summary", "/v1/money/transactions"] {
        let (st, _) = http_json(&base, "GET", path, Some(&tok_tasks), None).await?;
        assert_eq!(st, 403);
    }
    let (st, _) = http_json(&base, "POST", "/v1/money/reparse", Some(&tok_read), None).await?;
    assert_eq!(st, 403);

    // Upload valid July statement -> 201 and parsed.
    let july = stmt_july();
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&july),
            "filename": "july.pdf",
            "pageCount": 1,
            "text": july
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Re-upload identical statement -> 200, no duplicate transactions.
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&july),
            "filename": "july-copy.pdf",
            "pageCount": 1,
            "text": july
        })),
    )
    .await?;
    assert_eq!(st, 200);

    // Upload overlapping August statement -> 201, overlaps deduped, identical intra-statement kept.
    let aug = stmt_august_overlapping_with_identical_rows();
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&aug),
            "filename": "aug.pdf",
            "pageCount": 1,
            "text": aug
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Upload broken K PLUS -> STILL 201, parse_status='failed'.
    let broken = stmt_broken_kplus();
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(&broken),
            "filename": "broken.pdf",
            "pageCount": 1,
            "text": broken
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Upload non-K PLUS text -> 201, parse_status='unsupported'.
    let other = "SOME OTHER BANK\n2026-08-01 DEPOSIT 10.00";
    let (st, _) = http_json(
        &base,
        "POST",
        "/v1/money/statements",
        Some(&tok_rw),
        Some(&json!({
            "deviceId": "pixel",
            "sha256": sha256_hex(other),
            "filename": "other.pdf",
            "pageCount": 1,
            "text": other
        })),
    )
    .await?;
    assert_eq!(st, 201);

    // Check summary (months newest first, invariant, topPayees, accountTail only).
    let (st, summary_raw) = http_json(
        &base,
        "GET",
        "/v1/money/summary?months=24",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let summary_text = summary_raw.to_string();
    assert!(!summary_text.contains("123-4-56789-0"));
    assert_eq!(summary_raw["statementCount"], 4);
    assert_eq!(summary_raw["unparsedStatementCount"], 2);
    assert_eq!(summary_raw["accounts"][0]["accountTail"], "7890");
    assert_eq!(summary_raw["accounts"][0]["balanceSatang"], 80_000);
    assert_eq!(summary_raw["accounts"][0]["periodStart"], "2026-07-01");
    assert_eq!(summary_raw["accounts"][0]["periodEnd"], "2026-08-31");

    let months = summary_raw["months"].as_array().ok_or("missing months")?;
    assert_eq!(months.len(), 2);
    // Newest first: August then July.
    assert_eq!(months[0]["month"], "2026-08");
    assert_eq!(months[0]["incomeSatang"], 10_000);
    assert_eq!(months[0]["spendSatang"], 10_000);
    assert_eq!(months[0]["ownNetSatang"], 0);
    assert_eq!(months[0]["transactionCount"], 4);

    assert_eq!(months[1]["month"], "2026-07");
    let jul_income = months[1]["incomeSatang"].as_i64().ok_or("income")?;
    let jul_spend = months[1]["spendSatang"].as_i64().ok_or("spend")?;
    let jul_own = months[1]["ownNetSatang"].as_i64().ok_or("own")?;
    assert_eq!(jul_income, 20_000);
    assert_eq!(jul_spend, 37_000);
    assert_eq!(jul_own, -3_000);
    assert_eq!(months[1]["transactionCount"], 11);
    // Invariant: opening + income - spend + ownNet == closing
    assert_eq!(100_000 + jul_income - jul_spend + jul_own, 80_000);

    let top = months[1]["topPayees"].as_array().ok_or("topPayees")?;
    assert_eq!(top.len(), 5);
    assert_eq!(top[0]["name"], "PAYEE ONE");
    assert_eq!(top[0]["spendSatang"], 8_000);
    assert_eq!(top[1]["name"], "PAYEE TWO");
    assert_eq!(top[2]["name"], "Card");
    assert_eq!(top[2]["spendSatang"], 6_000); // 100.00 - 40.00 reversal
    assert_eq!(top[2]["count"], 1);
    assert_eq!(top[3]["name"], "PAYEE THREE");
    assert_eq!(top[4]["name"], "PAYEE FOUR");

    // Check transactions endpoint & date filtering & no full account / details.
    let (st, tx_res) = http_json(
        &base,
        "GET",
        "/v1/money/transactions?from=2026-07-01&to=2026-08-31&limit=100",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 200);
    let tx_raw = tx_res.to_string();
    assert!(!tx_raw.contains("123-4-56789-0"));
    assert!(!tx_raw.contains("Paid for Ref"));
    let txs = tx_res["transactions"].as_array().ok_or("tx array")?;
    assert_eq!(txs.len(), 15); // 11 July + 4 August (1 overlap deduped!)
    assert_eq!(txs[0]["accountTail"], "7890");
    assert!(txs[0]["occurredAt"].as_str() >= txs[14]["occurredAt"].as_str());

    let (st, _) = http_json(
        &base,
        "GET",
        "/v1/money/transactions?from=2026-08-01&to=2026-07-01",
        Some(&tok_read),
        None,
    )
    .await?;
    assert_eq!(st, 400);

    // Reparse runs every non-'parsed' statement (failed + unsupported).
    let (st, rep) = http_json(&base, "POST", "/v1/money/reparse", Some(&tok_rw), None).await?;
    assert_eq!(st, 200);
    assert_eq!(rep, json!({ "parsed": 0, "failed": 1, "unsupported": 1 }));

    handle.abort();
    Ok(())
}

#[tokio::test]
async fn startup_backfill_parses_null_status_statements() -> Result<(), Box<dyn std::error::Error>>
{
    let state = AppState::new(db::open_in_memory()?);
    let july = stmt_july();
    let sha = sha256_hex(&july);
    state
        .write(move |c| {
            c.execute(
                "INSERT INTO money_statements (
                    id, sha256, filename, source_package, page_count, text, received_at, parse_status
                 ) VALUES ('s-legacy', ?1, 'legacy.pdf', NULL, 1, ?2, '2026-07-31T00:00:00Z', NULL)",
                rusqlite::params![sha, july],
            )?;
            Ok(())
        })
        .await?;

    let res = ledger_service::backfill_unparsed(&state).await?;
    assert_eq!(res.parsed, 1);
    assert_eq!(res.failed, 0);
    assert_eq!(res.unsupported, 0);

    let tx_count: i64 = state
        .read(|c| Ok(c.query_row("SELECT COUNT(*) FROM money_transactions", [], |r| r.get(0))?))
        .await?;
    assert_eq!(tx_count, 11);

    let second = ledger_service::backfill_unparsed(&state).await?;
    assert_eq!(second.parsed, 0);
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
    let parsed: Value = if rest.trim().is_empty() {
        Value::Null
    } else {
        serde_json::from_str(rest)?
    };
    Ok((status, parsed))
}
