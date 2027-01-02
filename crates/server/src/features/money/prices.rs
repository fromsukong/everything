//! Last known THB prices, refreshed on demand. Never holds a database lock.

use chrono::{SecondsFormat, Utc};
use everything_domain::PriceQuote;
use std::collections::HashMap;
use std::fmt;
use std::sync::Arc;
use std::time::Duration;
use tokio::sync::Mutex;
use tokio::time::{Instant, timeout};

const FRESH_FOR: Duration = Duration::from_secs(300);
/// How long a failed refresh waits before the next try, so an outage stays cheap.
const RETRY_AFTER: Duration = Duration::from_secs(30);
/// Bounds a request even when the source's own timeout does not (DNS lookups).
const WAIT_LIMIT: Duration = Duration::from_secs(5);

/// Where THB prices come from. It blocks, so the book calls it off the async runtime.
pub trait PriceSource: Send + Sync {
    /// Every listed asset's price in 1e-12 THB, by asset code. It takes no argument,
    /// so nothing about what is owned can leave the server.
    fn thb_prices(&self) -> Result<HashMap<String, i128>, String>;
}

struct NoSource;

impl PriceSource for NoSource {
    fn thb_prices(&self) -> Result<HashMap<String, i128>, String> {
        Err("no price source".to_string())
    }
}

#[derive(Default)]
struct Cache {
    quotes: HashMap<String, PriceQuote>,
    due: Option<Instant>,
}

#[derive(Clone)]
pub struct PriceBook {
    source: Arc<dyn PriceSource>,
    cache: Arc<Mutex<Cache>>,
    fresh_for: Duration,
    retry_after: Duration,
}

impl fmt::Debug for PriceBook {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("PriceBook").finish_non_exhaustive()
    }
}

impl PriceBook {
    pub fn new(source: Arc<dyn PriceSource>) -> Self {
        Self {
            source,
            cache: Arc::default(),
            fresh_for: FRESH_FOR,
            retry_after: RETRY_AFTER,
        }
    }

    pub fn offline() -> Self {
        Self::new(Arc::new(NoSource))
    }

    pub fn with_timing(mut self, fresh_for: Duration, retry_after: Duration) -> Self {
        self.fresh_for = fresh_for;
        self.retry_after = retry_after;
        self
    }

    /// The last known quotes, refreshed first when due. A failed refresh keeps the old ones.
    pub async fn quotes(&self) -> HashMap<String, PriceQuote> {
        // Held across the fetch so that requests arriving together share one call.
        let mut cache = self.cache.lock().await;
        if cache.due.is_none_or(|due| Instant::now() >= due) {
            let wait = match self.fetch().await {
                Ok(prices) => {
                    let as_of = Utc::now().to_rfc3339_opts(SecondsFormat::Secs, true);
                    cache
                        .quotes
                        .extend(prices.into_iter().map(|(asset, price)| {
                            let as_of = as_of.clone();
                            (asset, PriceQuote { price, as_of })
                        }));
                    self.fresh_for
                }
                Err(reason) => {
                    eprintln!("price refresh failed: {reason}");
                    self.retry_after
                }
            };
            cache.due = Some(Instant::now() + wait);
        }
        cache.quotes.clone()
    }

    async fn fetch(&self) -> Result<HashMap<String, i128>, String> {
        let source = self.source.clone();
        let task = tokio::task::spawn_blocking(move || source.thb_prices());
        timeout(WAIT_LIMIT, task)
            .await
            .map_err(|_| "timed out".to_string())?
            .map_err(|_| "price task failed".to_string())?
    }
}
