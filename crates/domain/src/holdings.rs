//! What is owned, valued in satang with integer arithmetic only (never floats).

use serde::{Deserialize, Serialize};
use std::collections::HashMap;
use std::fmt;

/// The quote currency: one unit is one baht, so it needs no market price.
pub const THB: &str = "THB";

const MAX_INTEGER_DIGITS: usize = 18;
const QUANTITY_FRACTION_DIGITS: usize = 8;
const PRICE_FRACTION_DIGITS: usize = 12;
const QUANTITY_SCALE: i128 = 100_000_000;
const PRICE_SCALE: i128 = 1_000_000_000_000;
const PRICE_UNITS_PER_SATANG: i128 = PRICE_SCALE / 100;

/// A balance the owner typed in.
#[derive(Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct Holding {
    pub id: String,
    pub asset: String,
    pub quantity: String,
    pub place: String,
    pub as_of: String,
}

impl fmt::Debug for Holding {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Holding")
            .field("id", &self.id)
            .field("asset", &self.asset)
            .field("quantity", &"<redacted>")
            .field("place", &"<redacted>")
            .field("as_of", &self.as_of)
            .finish()
    }
}

/// The price of one unit of an asset, in 1e-12 THB, and when it was read.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PriceQuote {
    pub price: i128,
    pub as_of: String,
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct HoldingValue {
    #[serde(flatten)]
    pub holding: Holding,
    pub value_satang: Option<i64>,
    pub price_as_of: Option<String>,
}

impl fmt::Debug for HoldingValue {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HoldingValue")
            .field("holding", &self.holding)
            .field("value_satang", &"<redacted>")
            .field("price_as_of", &self.price_as_of)
            .finish()
    }
}

#[derive(Clone, Serialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct HoldingsView {
    pub holdings: Vec<HoldingValue>,
    /// Sum of the holdings that have a value.
    pub total_satang: i64,
    pub unpriced: i64,
}

impl fmt::Debug for HoldingsView {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("HoldingsView")
            .field("holdings", &self.holdings.len())
            .field("total_satang", &"<redacted>")
            .field("unpriced", &self.unpriced)
            .finish()
    }
}

/// Splits `123.45` into digit runs. No sign, exponent, or separators.
fn split_decimal(raw: &str) -> Option<(&str, &str)> {
    let (int, frac) = match raw.split_once('.') {
        Some((_, "")) => return None,
        Some(parts) => parts,
        None => (raw, ""),
    };
    let digits = |s: &str| s.bytes().all(|b| b.is_ascii_digit());
    let valid = !int.is_empty() && int.len() <= MAX_INTEGER_DIGITS && digits(int) && digits(frac);
    valid.then_some((int, frac))
}

/// Reads the digits as an integer with exactly `places` fraction digits.
fn scaled(int: &str, frac: &str, places: usize) -> Option<i128> {
    let padded = frac.bytes().chain(std::iter::repeat(b'0')).take(places);
    int.bytes().chain(padded).try_fold(0i128, |acc, b| {
        acc.checked_mul(10)?.checked_add(i128::from(b - b'0'))
    })
}

/// An owned quantity (at most 18 integer and 8 fraction digits, not negative) in 1e-8 units.
pub fn parse_quantity(raw: &str) -> Option<i128> {
    let (int, frac) = split_decimal(raw)?;
    if frac.len() > QUANTITY_FRACTION_DIGITS {
        return None;
    }
    scaled(int, frac, QUANTITY_FRACTION_DIGITS)
}

/// The shortest decimal string of a parsed quantity.
pub fn format_quantity(quantity: i128) -> String {
    let int = quantity / QUANTITY_SCALE;
    let frac = format!("{:08}", quantity % QUANTITY_SCALE);
    match frac.trim_end_matches('0') {
        "" => int.to_string(),
        frac => format!("{int}.{frac}"),
    }
}

/// A market price in 1e-12 THB. Finer digits are dropped, and zero counts as no price.
pub fn parse_price(raw: &str) -> Option<i128> {
    let (int, frac) = split_decimal(raw)?;
    scaled(int, frac, PRICE_FRACTION_DIGITS).filter(|price| *price > 0)
}

/// `quantity x price` in satang, rounded down. `None` when it does not fit.
pub fn value_satang(quantity: i128, price: i128) -> Option<i64> {
    let whole = (quantity / QUANTITY_SCALE).checked_mul(price)?;
    let part = (quantity % QUANTITY_SCALE).checked_mul(price)? / QUANTITY_SCALE;
    i64::try_from(whole.checked_add(part)? / PRICE_UNITS_PER_SATANG).ok()
}

/// Values each holding with the quotes on hand; one without a quote stays unpriced.
pub fn value_holdings(
    holdings: Vec<Holding>,
    quotes: &HashMap<String, PriceQuote>,
) -> HoldingsView {
    let mut total_satang = 0i64;
    let mut unpriced = 0i64;
    let holdings = holdings
        .into_iter()
        .map(|holding| {
            let (price, price_as_of) = if holding.asset == THB {
                (Some(PRICE_SCALE), None)
            } else {
                let quote = quotes.get(&holding.asset);
                (quote.map(|q| q.price), quote.map(|q| q.as_of.clone()))
            };
            let value = parse_quantity(&holding.quantity)
                .zip(price)
                .and_then(|(quantity, price)| value_satang(quantity, price));
            match value {
                Some(satang) => total_satang = total_satang.saturating_add(satang),
                None => unpriced += 1,
            }
            HoldingValue {
                holding,
                value_satang: value,
                price_as_of,
            }
        })
        .collect();
    HoldingsView {
        holdings,
        total_satang,
        unpriced,
    }
}
