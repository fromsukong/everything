//! Bitkub's public market ticker (no key), as documented in
//! `github.com/bitkub/bitkub-official-api-docs`, `rest-v3.md`.

use crate::features::money::prices::PriceSource;
use everything_domain::parse_price;
use serde_json::Value;
use std::collections::HashMap;
use std::time::Duration;

/// Asked without `sym`, so the request is the same whatever is owned.
const TICKER_URL: &str = "https://api.bitkub.com/api/v3/market/ticker";
const HTTP_TIMEOUT: Duration = Duration::from_secs(4);

#[derive(Debug)]
pub struct BitkubTicker {
    agent: ureq::Agent,
}

impl BitkubTicker {
    pub fn new() -> Self {
        let agent = ureq::AgentBuilder::new()
            .timeout(HTTP_TIMEOUT)
            .redirects(0)
            .build();
        Self { agent }
    }
}

impl Default for BitkubTicker {
    fn default() -> Self {
        Self::new()
    }
}

impl PriceSource for BitkubTicker {
    fn thb_prices(&self) -> Result<HashMap<String, i128>, String> {
        let response = self.agent.get(TICKER_URL).call().map_err(|err| match err {
            ureq::Error::Status(code, _) => format!("ticker returned HTTP {code}"),
            ureq::Error::Transport(transport) => transport.kind().to_string(),
        })?;
        let body = response
            .into_string()
            .map_err(|_| "ticker body was unreadable".to_string())?;
        parse_ticker(&body)
    }
}

/// Reads `[{"symbol":"BTC_THB","last":"..."}, ...]`, keeping THB markets with a usable price.
pub fn parse_ticker(body: &str) -> Result<HashMap<String, i128>, String> {
    let rows: Vec<Value> =
        serde_json::from_str(body).map_err(|_| "unexpected ticker response".to_string())?;
    let prices: HashMap<String, i128> = rows
        .iter()
        .filter_map(|row| {
            let asset = row.get("symbol")?.as_str()?.strip_suffix("_THB")?;
            let price = parse_price(row.get("last")?.as_str()?)?;
            Some((asset.to_string(), price))
        })
        .collect();
    if prices.is_empty() {
        return Err("ticker held no THB prices".to_string());
    }
    Ok(prices)
}
