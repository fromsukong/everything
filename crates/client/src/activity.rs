//! Wire types and request sizing for `POST /v1/activity/batch`.
//!
//! Events carry browsing history, so `Debug` never prints their data.

use serde::{Deserialize, Serialize};
use std::fmt;

pub const ACTIVITY_MAX_BATCH_EVENTS: usize = 500;
pub const ACTIVITY_MAX_BATCH_BYTES: usize = 600_000;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum LaptopState {
    Active,
    Idle,
    Locked,
}

#[derive(Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(tag = "kind", content = "data", rename_all = "lowercase")]
pub enum ActivityPayload {
    Laptop {
        state: LaptopState,
    },
    Web {
        url: String,
        title: String,
        browser: String,
    },
}

impl fmt::Debug for ActivityPayload {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        match self {
            Self::Laptop { state } => f.debug_struct("Laptop").field("state", state).finish(),
            Self::Web { .. } => f.debug_struct("Web").finish_non_exhaustive(),
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ActivityEvent {
    pub id: String,
    /// RFC3339 in `Asia/Bangkok` (`+07:00`).
    pub occurred_at: String,
    #[serde(flatten)]
    pub payload: ActivityPayload,
}

#[derive(Debug, Clone, PartialEq, Eq, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct ActivityBatchResult {
    pub accepted: u64,
    pub duplicates: u64,
    #[serde(default)]
    pub rejected_ids: Vec<String>,
}

#[derive(Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct ActivityBatch<'a> {
    pub(crate) device_id: &'a str,
    pub(crate) events: &'a [ActivityEvent],
}

/// How many leading events fit in one request; at least one when `events` is not empty.
pub fn activity_batch_len(
    device_id: &str,
    events: &[ActivityEvent],
) -> Result<usize, serde_json::Error> {
    let mut bytes = serde_json::to_vec(&ActivityBatch {
        device_id,
        events: &[],
    })?
    .len();
    let mut count = 0;
    for event in events.iter().take(ACTIVITY_MAX_BATCH_EVENTS) {
        let comma = usize::from(count > 0);
        let size = serde_json::to_vec(event)?.len() + comma;
        if count > 0 && bytes + size > ACTIVITY_MAX_BATCH_BYTES {
            break;
        }
        bytes += size;
        count += 1;
    }
    Ok(count)
}

#[cfg(test)]
mod tests {
    use super::*;

    fn web_event(id: usize, url_len: usize) -> ActivityEvent {
        ActivityEvent {
            id: format!("id-{id}"),
            occurred_at: "2027-01-02T11:00:00+07:00".to_string(),
            payload: ActivityPayload::Web {
                url: format!("https://example.com/{}", "a".repeat(url_len)),
                title: "Example".to_string(),
                browser: "firefox".to_string(),
            },
        }
    }

    fn body_len(events: &[ActivityEvent]) -> Result<usize, serde_json::Error> {
        let value = serde_json::to_value(ActivityBatch {
            device_id: "laptop-test",
            events,
        })?;
        Ok(serde_json::to_vec(&value)?.len())
    }

    #[test]
    fn serializes_the_contract_shape_and_redacts_debug() -> Result<(), serde_json::Error> {
        let event = web_event(1, 3);
        let value = serde_json::to_value(&event)?;
        assert_eq!(value["kind"], "web");
        assert_eq!(value["occurredAt"], "2027-01-02T11:00:00+07:00");
        assert_eq!(value["data"]["url"], "https://example.com/aaa");
        assert_eq!(serde_json::from_value::<ActivityEvent>(value)?, event);
        let debug = format!("{event:?}");
        assert!(!debug.contains("example.com") && !debug.contains("Example"));
        Ok(())
    }

    #[test]
    fn batches_respect_event_and_byte_limits() -> Result<(), serde_json::Error> {
        let small: Vec<_> = (0..700).map(|i| web_event(i, 10)).collect();
        assert_eq!(activity_batch_len("laptop-test", &small)?, 500);

        let large: Vec<_> = (0..500).map(|i| web_event(i, 2_000)).collect();
        let len = activity_batch_len("laptop-test", &large)?;
        assert!(len > 0 && len < 500);
        assert!(body_len(&large[..len])? <= ACTIVITY_MAX_BATCH_BYTES);
        assert!(body_len(&large[..=len])? > ACTIVITY_MAX_BATCH_BYTES);

        assert_eq!(activity_batch_len("laptop-test", &[])?, 0);
        Ok(())
    }
}
