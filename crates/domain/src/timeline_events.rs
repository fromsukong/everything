//! The parts of each activity event the timeline reads, parsed from its payload.

use serde_json::Value;
use std::fmt;

const MAX_LABEL_CHARS: usize = 40;
const MAX_DOMAIN_CHARS: usize = 80;

#[derive(Clone, Copy)]
pub struct Fix {
    pub lat: f64,
    pub lon: f64,
    pub accuracy_m: Option<f64>,
    pub speed_mps: Option<f64>,
}

/// The parts of an event the timeline reads. Private data: `Debug` shows none of it.
#[derive(Clone)]
pub enum Signal {
    Location(Fix),
    App {
        package: String,
        label: String,
        foreground: bool,
    },
    Screen {
        on: bool,
    },
    Laptop {
        active: bool,
    },
    Web {
        domain: String,
    },
}

#[derive(Clone)]
pub struct ActivityRecord {
    pub device_id: String,
    pub at_ms: i64,
    pub signal: Signal,
}

impl fmt::Debug for Fix {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Fix").finish_non_exhaustive()
    }
}

impl fmt::Debug for Signal {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("Signal").finish_non_exhaustive()
    }
}

impl fmt::Debug for ActivityRecord {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("ActivityRecord")
            .field("at_ms", &self.at_ms)
            .finish_non_exhaustive()
    }
}

fn text<'a>(data: &'a Value, key: &str) -> Option<&'a str> {
    let value = data.get(key)?.as_str()?.trim();
    (!value.is_empty()).then_some(value)
}

/// The host of an http(s) address without `www.`, port or userinfo.
pub fn web_domain(url: &str) -> Option<String> {
    let rest = url
        .strip_prefix("https://")
        .or_else(|| url.strip_prefix("http://"))?;
    let authority = rest.split(['/', '?', '#']).next()?;
    let host = authority.rsplit('@').next()?;
    let host = match host.strip_prefix('[') {
        Some(v6) => v6.split(']').next()?,
        None => host.split(':').next()?,
    };
    let host = host.to_ascii_lowercase();
    let host = host.strip_prefix("www.").unwrap_or(&host);
    let valid = !host.is_empty() && !host.chars().any(|c| c.is_control() || c.is_whitespace());
    valid.then(|| host.chars().take(MAX_DOMAIN_CHARS).collect())
}

impl Signal {
    /// `None` for malformed data and for kinds the timeline never reads, which
    /// includes `notification`.
    pub fn from_data(kind: &str, data: &Value) -> Option<Self> {
        match kind {
            "location" => Some(Self::Location(Fix {
                lat: data.get("lat")?.as_f64()?,
                lon: data.get("lon")?.as_f64()?,
                accuracy_m: data.get("accuracyM").and_then(Value::as_f64),
                speed_mps: data.get("speedMps").and_then(Value::as_f64),
            })),
            "app" => {
                let package = text(data, "package")?;
                let label = text(data, "label").unwrap_or(package);
                let foreground = match text(data, "event")? {
                    "foreground" => true,
                    "background" => false,
                    _ => return None,
                };
                Some(Self::App {
                    package: package.to_string(),
                    label: label.chars().take(MAX_LABEL_CHARS).collect(),
                    foreground,
                })
            }
            "screen" => match text(data, "state")? {
                "on" | "unlocked" => Some(Self::Screen { on: true }),
                "off" => Some(Self::Screen { on: false }),
                _ => None,
            },
            "laptop" => match text(data, "state")? {
                "active" => Some(Self::Laptop { active: true }),
                "idle" | "locked" => Some(Self::Laptop { active: false }),
                _ => None,
            },
            "web" => Some(Self::Web {
                domain: web_domain(text(data, "url")?)?,
            }),
            _ => None,
        }
    }

    /// At the same instant, whatever closes an interval is applied first.
    pub(crate) fn order(&self) -> u8 {
        match self {
            Self::App {
                foreground: false, ..
            }
            | Self::Screen { on: false }
            | Self::Laptop { active: false } => 0,
            Self::App { .. } => 2,
            _ => 1,
        }
    }
}
