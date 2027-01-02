//! Activity events used to estimate phone-based sleep nights.

use crate::timeline_events::Fix;
use serde_json::Value;
use std::fmt;

#[derive(Clone)]
pub enum SleepSignal {
    Screen { on: bool },
    App { package: String, foreground: bool },
    Laptop { active: bool },
    Web,
    Nfc,
    Location(Fix),
}

impl fmt::Debug for SleepSignal {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SleepSignal").finish_non_exhaustive()
    }
}

/// One activity record considered for phone-estimated sleep. `Debug` redacts payload data.
#[derive(Clone)]
pub struct SleepEvent {
    pub device_id: String,
    pub at_ms: i64,
    pub signal: SleepSignal,
}

impl fmt::Debug for SleepEvent {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("SleepEvent")
            .field("at_ms", &self.at_ms)
            .finish_non_exhaustive()
    }
}

impl SleepSignal {
    pub fn from_data(kind: &str, data: &Value) -> Option<Self> {
        match kind {
            "screen" => match data.get("state")?.as_str()?.trim() {
                "on" | "unlocked" => Some(Self::Screen { on: true }),
                "off" => Some(Self::Screen { on: false }),
                _ => None,
            },
            "app" => {
                let package = data.get("package")?.as_str()?.trim();
                if package.is_empty() {
                    return None;
                }
                let foreground = match data.get("event")?.as_str()?.trim() {
                    "foreground" => true,
                    "background" => false,
                    _ => return None,
                };
                Some(Self::App {
                    package: package.to_string(),
                    foreground,
                })
            }
            "laptop" => match data.get("state")?.as_str()?.trim() {
                "active" => Some(Self::Laptop { active: true }),
                "idle" | "locked" => Some(Self::Laptop { active: false }),
                _ => None,
            },
            "web" => data.get("url").and_then(Value::as_str).map(|_| Self::Web),
            "nfc" => data
                .get("tagId")
                .and_then(Value::as_str)
                .and_then(|s| (!s.trim().is_empty()).then_some(Self::Nfc)),
            "location" => Some(Self::Location(Fix {
                lat: data.get("lat")?.as_f64()?,
                lon: data.get("lon")?.as_f64()?,
                accuracy_m: data.get("accuracyM").and_then(Value::as_f64),
                speed_mps: data.get("speedMps").and_then(Value::as_f64),
            })),
            _ => None,
        }
    }

    /// Location fixes keep arriving without usage access, so they cannot bound a night.
    pub(crate) fn is_phone_use(&self) -> bool {
        matches!(self, Self::Screen { .. } | Self::App { .. } | Self::Nfc)
    }

    pub(crate) fn order(&self) -> u8 {
        match self {
            Self::App {
                foreground: false, ..
            }
            | Self::Screen { on: false }
            | Self::Laptop { active: false } => 0,
            Self::App { .. } | Self::Screen { on: true } => 2,
            _ => 1,
        }
    }
}
