//! Drains the queue in contract-sized batches; anything unacknowledged stays queued.

use crate::activity::store::Store;
use everything_client::{ApiError, EverythingClient, activity_batch_len};
use serde::Serialize;
use std::collections::HashSet;
use std::io;

#[derive(Debug, Default, Serialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct Uploaded {
    pub(crate) accepted: u64,
    pub(crate) duplicates: u64,
    pub(crate) rejected: usize,
    /// Events still queued after this pass.
    pub(crate) pending: usize,
    pub(crate) upload_error: Option<String>,
}

/// Server and transport messages can quote the request, so only the kind is reported.
fn describe(err: &ApiError) -> String {
    match err {
        ApiError::Http { status, .. } => format!("server answered HTTP {status}"),
        ApiError::Transport(_) => "server unreachable".to_string(),
        ApiError::Config(err) => err.to_string(),
        ApiError::Json(_) | ApiError::Io(_) | ApiError::UnexpectedResponse(_) => {
            "unexpected server response".to_string()
        }
    }
}

pub(crate) fn upload(
    store: &Store,
    device_id: &str,
    client: impl FnOnce() -> Result<EverythingClient, String>,
) -> io::Result<Uploaded> {
    let events = store.queued()?;
    let mut out = Uploaded {
        pending: events.len(),
        ..Uploaded::default()
    };
    if events.is_empty() {
        return Ok(out);
    }
    let client = match client() {
        Ok(client) => client,
        Err(err) => {
            out.upload_error = Some(err);
            return Ok(out);
        }
    };
    let mut rest = events.as_slice();
    while !rest.is_empty() {
        let len = activity_batch_len(device_id, rest)?;
        let (batch, later) = rest.split_at(len);
        match client.post_activity_batch(device_id, batch) {
            Ok(result) => {
                let refused: HashSet<_> = result.rejected_ids.into_iter().collect();
                let kept: Vec<_> = batch
                    .iter()
                    .filter(|event| refused.contains(&event.id))
                    .cloned()
                    .collect();
                store.keep_rejected(&kept)?;
                out.accepted += result.accepted;
                out.duplicates += result.duplicates;
                out.rejected += kept.len();
                rest = later;
            }
            Err(err) => {
                out.upload_error = Some(describe(&err));
                break;
            }
        }
    }
    if rest.len() < events.len() {
        store.replace_queue(rest)?;
    }
    out.pending = rest.len();
    Ok(out)
}
