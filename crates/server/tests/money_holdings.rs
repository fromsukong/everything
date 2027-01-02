//! Holdings API. Every price comes from a fake source: these tests never reach the network.

use everything_domain::{TokenScope, parse_price};
use everything_server::app;
use everything_server::db;
use everything_server::features::money::bitkub::parse_ticker;
use everything_server::features::money::prices::{PriceBook, PriceSource};
use everything_server::middleware::auth::issue_token;
use everything_server::state::AppState;
use rusqlite::Connection;
use serde_json::{Value, json};
use std::collections::HashMap;
use std::sync::atomic::{AtomicUsize, Ordering};
use std::sync::mpsc::{Receiver, Sender, channel};
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::io::{AsyncReadExt, AsyncWriteExt};
use tokio::net::{TcpListener, TcpStream};

type TestResult = Result<(), Box<dyn std::error::Error>>;

/// `None` means the market is down.
#[derive(Clone, Default)]
struct FakeMarket {
    btc: Arc<Mutex<Option<&'static str>>>,
    calls: Arc<AtomicUsize>,
}

impl FakeMarket {
    fn set(&self, btc: Option<&'static str>) {
        if let Ok(mut slot) = self.btc.lock() {
            *slot = btc;
        }
    }

    fn calls(&self) -> usize {
        self.calls.load(Ordering::SeqCst)
    }
}

impl PriceSource for FakeMarket {
    fn thb_prices(&self) -> Result<HashMap<String, i128>, String> {
        self.calls.fetch_add(1, Ordering::SeqCst);
        let last = self.btc.lock().map_err(|_| "poisoned".to_string())?;
        let price = last.and_then(parse_price).ok_or("down")?;
        Ok(HashMap::from([("BTC".to_string(), price)]))
    }
}

struct Server {
    addr: String,
    state: AppState,
    owner: String,
    handle: tokio::task::JoinHandle<()>,
}

impl Drop for Server {
    fn drop(&mut self) {
        self.handle.abort();
    }
}

async fn start(prices: PriceBook) -> Result<Server, Box<dyn std::error::Error>> {
    let state = AppState::new(db::open_in_memory()?).with_price_book(prices);
    let owner = token(&state, &[TokenScope::ReadMoney, TokenScope::WriteMoney]).await?;
    let listener = TcpListener::bind("127.0.0.1:0").await?;
    let addr = listener.local_addr()?.to_string();
    let router = app::build_router(state.clone());
    let handle = tokio::spawn(async move {
        let _ = axum::serve(listener, router).await;
    });
    Ok(Server {
        addr,
        state,
        owner,
        handle,
    })
}

async fn token(
    state: &AppState,
    scopes: &'static [TokenScope],
) -> Result<String, Box<dyn std::error::Error>> {
    let (_, raw) = state
        .write(move |c| issue_token(c, "test", scopes, None, None))
        .await?;
    Ok(raw)
}

async fn send(
    addr: &str,
    method: &str,
    path: &str,
    token: Option<&str>,
    payload: &str,
) -> Result<(u16, String), Box<dyn std::error::Error>> {
    let mut stream = TcpStream::connect(addr).await?;
    let mut req = format!(
        "{method} {path} HTTP/1.1\r\nHost: {addr}\r\nConnection: close\r\nContent-Length: {}\r\n",
        payload.len()
    );
    if let Some(tok) = token {
        req.push_str(&format!("Authorization: Bearer {tok}\r\n"));
    }
    req.push_str("Content-Type: application/json\r\n\r\n");
    req.push_str(payload);
    stream.write_all(req.as_bytes()).await?;
    let mut resp = Vec::new();
    stream.read_to_end(&mut resp).await?;
    let text = String::from_utf8(resp)?;
    let (head, body) = text.split_once("\r\n\r\n").ok_or("invalid http response")?;
    let status = head.split_whitespace().nth(1).ok_or("missing status")?;
    Ok((status.parse()?, body.to_string()))
}

impl Server {
    async fn put(&self, id: &str, body: Value) -> Result<(u16, Value), Box<dyn std::error::Error>> {
        let path = format!("/v1/money/holdings/{id}");
        let (status, raw) = send(
            &self.addr,
            "PUT",
            &path,
            Some(&self.owner),
            &body.to_string(),
        )
        .await?;
        Ok((status, serde_json::from_str(&raw)?))
    }

    async fn list(&self) -> Result<Value, Box<dyn std::error::Error>> {
        let (status, raw) = send(
            &self.addr,
            "GET",
            "/v1/money/holdings",
            Some(&self.owner),
            "",
        )
        .await?;
        assert_eq!(status, 200);
        Ok(serde_json::from_str(&raw)?)
    }

    async fn remove(&self, id: &str) -> Result<u16, Box<dyn std::error::Error>> {
        let path = format!("/v1/money/holdings/{id}/remove");
        Ok(send(&self.addr, "POST", &path, Some(&self.owner), "")
            .await?
            .0)
    }

    async fn stored(
        &self,
        id: &'static str,
    ) -> Result<(String, Option<String>), Box<dyn std::error::Error>> {
        let row = self
            .state
            .read(move |c| {
                Ok(c.query_row(
                    "SELECT updated_at, deleted_at FROM holdings WHERE id = ?1",
                    [id],
                    |r| Ok((r.get(0)?, r.get(1)?)),
                )?)
            })
            .await?;
        Ok(row)
    }
}

fn body(asset: &str, quantity: &str, place: &str) -> Value {
    json!({ "asset": asset, "quantity": quantity, "place": place, "asOf": "2027-01-02" })
}

#[test]
fn v12_migration_applies_from_v10() -> TestResult {
    let conn = Connection::open_in_memory()?;
    conn.execute_batch("PRAGMA user_version = 10;")?;
    db::migrations::apply(&conn)?;
    db::migrations::apply(&conn)?;
    let version: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    assert_eq!(version, 22);
    let columns: i64 = conn.query_row(
        "SELECT COUNT(*) FROM pragma_table_info('holdings')",
        [],
        |r| r.get(0),
    )?;
    assert_eq!(columns, 7);
    Ok(())
}

#[tokio::test]
async fn put_list_and_remove_are_idempotent() -> TestResult {
    let market = FakeMarket::default();
    let server = start(PriceBook::new(Arc::new(market.clone()))).await?;
    assert_eq!(
        server.list().await?,
        json!({ "holdings": [], "totalSatang": 0, "unpriced": 0 })
    );

    let (status, saved) = server
        .put("h-1", body("thb", "001500.50", "  Sample bank "))
        .await?;
    assert_eq!(status, 200);
    assert_eq!(
        saved["holding"],
        json!({
            "id": "h-1", "asset": "THB", "quantity": "1500.5",
            "place": "Sample bank", "asOf": "2027-01-02"
        })
    );
    let first = server.stored("h-1").await?;
    tokio::time::sleep(Duration::from_millis(5)).await;
    server
        .put("h-1", body("THB", "1500.5", "Sample bank"))
        .await?;
    assert_eq!(server.stored("h-1").await?, first);

    let view = server.list().await?;
    assert_eq!(view["holdings"].as_array().map(Vec::len), Some(1));
    assert_eq!(view["holdings"][0]["valueSatang"], 150_050);
    assert_eq!(view["holdings"][0]["priceAsOf"], Value::Null);
    assert_eq!(view["totalSatang"], 150_050);
    // Baht needs no market price, so nothing leaves the server for it.
    assert_eq!(market.calls(), 0);

    assert_eq!(server.remove("h-1").await?, 200);
    assert_eq!(server.remove("h-1").await?, 200);
    assert_eq!(server.remove("never-stored").await?, 404);
    assert_eq!(server.list().await?["holdings"], json!([]));
    assert!(server.stored("h-1").await?.1.is_some(), "soft delete");

    server
        .put("h-1", body("THB", "1500.5", "Sample bank"))
        .await?;
    assert_eq!(server.list().await?["totalSatang"], 150_050);
    assert_eq!(server.stored("h-1").await?.1, None);
    Ok(())
}

#[tokio::test]
async fn crypto_uses_the_last_known_price_when_the_market_is_down() -> TestResult {
    let market = FakeMarket::default();
    let every_time =
        PriceBook::new(Arc::new(market.clone())).with_timing(Duration::ZERO, Duration::ZERO);
    let server = start(every_time).await?;
    server.put("h-1", body("THB", "100", "Sample bank")).await?;
    server
        .put("h-2", body("btc", "0.5", "Sample wallet"))
        .await?;
    server.put("h-3", body("XYZ", "7", "Sample drawer")).await?;

    // Never priced: the request still succeeds.
    let view = server.list().await?;
    assert_eq!(view["holdings"][0]["asset"], "BTC");
    assert_eq!(view["holdings"][0]["valueSatang"], Value::Null);
    assert_eq!(view["holdings"][0]["priceAsOf"], Value::Null);
    assert_eq!(view["totalSatang"], 10_000);
    assert_eq!(view["unpriced"], 2);

    market.set(Some("2000000.00"));
    let priced = server.list().await?;
    assert_eq!(priced["holdings"][0]["valueSatang"], 100_000_000);
    assert!(priced["holdings"][0]["priceAsOf"].is_string());
    assert_eq!(priced["totalSatang"], 100_010_000);
    assert_eq!(priced["unpriced"], 1);

    market.set(None);
    assert_eq!(server.list().await?, priced);
    assert_eq!(market.calls(), 3);
    Ok(())
}

#[tokio::test]
async fn prices_are_cached_and_failures_back_off() -> TestResult {
    let market = FakeMarket::default();
    market.set(Some("100"));
    let server = start(PriceBook::new(Arc::new(market.clone()))).await?;
    server.put("h-1", body("BTC", "1", "Sample wallet")).await?;
    server.list().await?;
    market.set(Some("999"));
    assert_eq!(server.list().await?["totalSatang"], 10_000);
    assert_eq!(market.calls(), 1);

    let down = FakeMarket::default();
    let hourly = PriceBook::new(Arc::new(down.clone()))
        .with_timing(Duration::ZERO, Duration::from_secs(3600));
    let server = start(hourly).await?;
    server.put("h-1", body("BTC", "1", "Sample wallet")).await?;
    server.list().await?;
    assert_eq!(server.list().await?["unpriced"], 1);
    assert_eq!(down.calls(), 1);
    Ok(())
}

/// Blocks inside the fetch until the test lets it go.
struct SlowMarket {
    entered: Mutex<Sender<()>>,
    release: Mutex<Receiver<()>>,
}

impl PriceSource for SlowMarket {
    fn thb_prices(&self) -> Result<HashMap<String, i128>, String> {
        let closed = |_| "closed".to_string();
        self.entered
            .lock()
            .map_err(|_| "poisoned")?
            .send(())
            .map_err(closed)?;
        let release = self.release.lock().map_err(|_| "poisoned")?;
        let _ = release.recv_timeout(Duration::from_secs(4));
        Err("down".to_string())
    }
}

#[tokio::test(flavor = "multi_thread")]
async fn no_database_lock_is_held_while_waiting_for_a_price() -> TestResult {
    let (entered_tx, entered_rx) = channel();
    let (release_tx, release_rx) = channel();
    let server = start(PriceBook::new(Arc::new(SlowMarket {
        entered: Mutex::new(entered_tx),
        release: Mutex::new(release_rx),
    })))
    .await?;
    server.put("h-1", body("BTC", "1", "Sample wallet")).await?;

    let (addr, owner) = (server.addr.clone(), server.owner.clone());
    let waiting = tokio::spawn(async move {
        send(&addr, "GET", "/v1/money/holdings", Some(&owner), "")
            .await
            .map(|(status, _)| status)
            .map_err(|err| err.to_string())
    });
    tokio::task::spawn_blocking(move || entered_rx.recv_timeout(Duration::from_secs(4))).await??;
    // The in-memory state has one connection for reads and writes: a held lock would stall this.
    let write = server.put("h-2", body("THB", "1", "Sample bank"));
    let (status, _) = tokio::time::timeout(Duration::from_secs(2), write).await??;
    assert_eq!(status, 200);
    assert!(!waiting.is_finished());
    release_tx.send(())?;
    assert_eq!(waiting.await??, 200);
    Ok(())
}

#[tokio::test]
async fn scopes_are_enforced() -> TestResult {
    let server = start(PriceBook::offline()).await?;
    let reader = token(&server.state, &[TokenScope::ReadMoney]).await?;
    let tasks = token(&server.state, &[TokenScope::ReadTasks]).await?;
    let payload = body("THB", "1", "Sample bank").to_string();
    let cases = [
        ("GET", "/v1/money/holdings", None, 401),
        ("GET", "/v1/money/holdings", Some(&tasks), 403),
        ("GET", "/v1/money/holdings", Some(&reader), 200),
        ("PUT", "/v1/money/holdings/h-1", Some(&reader), 403),
        ("POST", "/v1/money/holdings/h-1/remove", Some(&reader), 403),
    ];
    for (method, path, who, expected) in cases {
        let (status, _) = send(
            &server.addr,
            method,
            path,
            who.map(String::as_str),
            &payload,
        )
        .await?;
        assert_eq!(status, expected, "{method} {path}");
    }
    let (_, tools) = send(
        &server.addr,
        "POST",
        "/mcp",
        Some(&server.owner),
        r#"{"jsonrpc":"2.0","id":1,"method":"tools/list"}"#,
    )
    .await?;
    assert!(!tools.to_lowercase().contains("holding"));
    Ok(())
}

#[tokio::test]
async fn bad_input_is_rejected_without_echoing_it() -> TestResult {
    let server = start(PriceBook::offline()).await?;
    let good = body("THB", "1", "Sample bank");
    let with = |field: &str, value: Value| {
        let mut changed = good.clone();
        changed[field] = value;
        changed
    };
    for bad in [
        with("asset", json!("")),
        with("asset", json!("B T C")),
        with("asset", json!("ABCDEFGHIJKLMNOP")),
        with("quantity", json!("-424242")),
        with("quantity", json!("424242.123456789")),
        with("quantity", json!(424242)),
        with("quantity", json!("4,242")),
        with("place", json!("  ")),
        with("place", json!("SECRET_PLACE\n424242")),
        with("asOf", json!("2027-13-01")),
        with("asOf", json!("2027-1-2")),
    ] {
        let (status, error) = server.put("h-1", bad.clone()).await?;
        assert_eq!(status, 400, "{bad}");
        let text = error.to_string();
        assert!(!text.contains("424242") && !text.contains("4,242"));
        assert!(!text.contains("SECRET_PLACE"));
    }
    assert_eq!(server.list().await?["holdings"], json!([]));
    Ok(())
}

#[test]
fn ticker_rows_keep_thb_markets_with_a_price() -> TestResult {
    // The shape documented for GET /api/v3/market/ticker, with invented numbers.
    let prices = parse_ticker(
        r#"[
          {"symbol":"BTC_THB","last":"1234567.89","percent_change":"1"},
          {"symbol":"ABC_THB","last":"0.000001234567891"},
          {"symbol":"BTC_USDT","last":"55"},
          {"symbol":"OLD_THB","last":"0"},
          {"symbol":"NUM_THB","last":12.5},
          {"symbol":"BARE_THB"}
        ]"#,
    )?;
    assert_eq!(prices.len(), 2);
    assert_eq!(prices.get("BTC").copied(), parse_price("1234567.89"));
    assert_eq!(prices.get("ABC").copied(), parse_price("0.000001234567"));
    assert!(parse_ticker(r#"{"error":11}"#).is_err());
    assert!(parse_ticker("[]").is_err());
    Ok(())
}
