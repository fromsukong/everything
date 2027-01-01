use std::collections::BTreeSet;
use thiserror::Error;

/// Pure state machine matching `specs/ingest_queue.qnt` for ITF trace replay tests.
#[derive(Debug, Clone, Default, PartialEq, Eq)]
pub struct IngestQueueState {
    pub pending: BTreeSet<String>,
    pub accepted: BTreeSet<String>,
    pub accepted_log: Vec<String>,
}

#[derive(Debug, Error, PartialEq, Eq)]
pub enum IngestStateError {
    #[error("idempotency key must not be empty")]
    EmptyKey,
    #[error("key '{0}' must be pending before upload transition")]
    KeyNotPending(String),
}

fn normalize_key(key: &str) -> Result<&str, IngestStateError> {
    let trimmed = key.trim();
    if trimmed.is_empty() {
        return Err(IngestStateError::EmptyKey);
    }
    Ok(trimmed)
}

pub fn apply_enqueue(
    state: &IngestQueueState,
    key: &str,
) -> Result<IngestQueueState, IngestStateError> {
    let key = normalize_key(key)?;
    let mut next = state.clone();
    next.pending.insert(key.to_string());
    Ok(next)
}

pub fn apply_upload_ok(
    state: &IngestQueueState,
    key: &str,
) -> Result<IngestQueueState, IngestStateError> {
    let key = normalize_key(key)?;
    if !state.pending.contains(key) {
        return Err(IngestStateError::KeyNotPending(key.to_string()));
    }
    let mut next = state.clone();
    next.pending.remove(key);
    if next.accepted.insert(key.to_string()) {
        next.accepted_log.push(key.to_string());
    }
    Ok(next)
}

pub fn apply_upload_timeout(
    state: &IngestQueueState,
    key: &str,
) -> Result<IngestQueueState, IngestStateError> {
    let key = normalize_key(key)?;
    if !state.pending.contains(key) {
        return Err(IngestStateError::KeyNotPending(key.to_string()));
    }
    let mut next = state.clone();
    if next.accepted.insert(key.to_string()) {
        next.accepted_log.push(key.to_string());
    }
    Ok(next)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn trims_keys_and_rejects_empty_keys() -> Result<(), IngestStateError> {
        let s0 = IngestQueueState::default();
        assert_eq!(apply_enqueue(&s0, ""), Err(IngestStateError::EmptyKey));
        assert_eq!(apply_enqueue(&s0, "   "), Err(IngestStateError::EmptyKey));
        assert_eq!(apply_upload_ok(&s0, "  "), Err(IngestStateError::EmptyKey));
        assert_eq!(
            apply_upload_timeout(&s0, "\t"),
            Err(IngestStateError::EmptyKey)
        );

        let s1 = apply_enqueue(&s0, "  k-1  ")?;
        assert!(s1.pending.contains("k-1"));
        let s2 = apply_upload_timeout(&s1, "k-1 ")?;
        assert!(s2.pending.contains("k-1"));
        assert!(s2.accepted.contains("k-1"));
        let s3 = apply_upload_ok(&s2, " k-1")?;
        assert!(s3.pending.is_empty());
        assert_eq!(s3.accepted_log, vec!["k-1".to_string()]);
        Ok(())
    }
}
