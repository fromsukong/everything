use serde::{Deserialize, Serialize};
use std::collections::VecDeque;

const DEFAULT_MAX_BUFFERED_SPANS: usize = 1024;

#[derive(Debug, Clone, Serialize, Deserialize, PartialEq, Eq)]
#[serde(rename_all = "camelCase")]
pub struct ActivitySpan {
    pub idempotency_key: String,
    pub device_id: String,
    pub app: String,
    pub started_at_unix: u64,
    pub duration_sec: u64,
}

#[derive(Debug)]
pub struct SpanAggregator {
    device_id: String,
    current_app: Option<String>,
    started_at_unix: u64,
    last_tick_unix: u64,
    max_span_sec: u64,
    max_buffered: usize,
    dropped_count: u64,
    flushed: VecDeque<ActivitySpan>,
}

fn sanitize_key_segment(raw: &str) -> String {
    let cleaned: String = raw
        .chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || matches!(c, '-' | '_' | '.') {
                c
            } else {
                '_'
            }
        })
        .collect();
    if cleaned.is_empty() {
        "unknown".to_string()
    } else {
        cleaned
    }
}

impl SpanAggregator {
    pub fn new(device_id: impl Into<String>, max_span_sec: u64) -> Self {
        Self {
            device_id: device_id.into(),
            current_app: None,
            started_at_unix: 0,
            last_tick_unix: 0,
            max_span_sec: max_span_sec.max(15),
            max_buffered: DEFAULT_MAX_BUFFERED_SPANS,
            dropped_count: 0,
            flushed: VecDeque::new(),
        }
    }

    pub fn with_max_buffered(mut self, max_buffered: usize) -> Self {
        self.max_buffered = max_buffered.max(1);
        self
    }

    pub fn dropped_count(&self) -> u64 {
        self.dropped_count
    }

    pub fn record_tick(
        &mut self,
        now_unix: u64,
        active_app: Option<&str>,
        _poll_interval_sec: u64,
    ) {
        if now_unix < self.last_tick_unix {
            return;
        }
        let app = active_app.map(str::trim).filter(|s| !s.is_empty());
        let Some(app) = app else {
            self.close_current(now_unix);
            self.last_tick_unix = now_unix;
            return;
        };
        match self.current_app.as_deref() {
            Some(existing) if existing == app => {
                self.last_tick_unix = now_unix;
                if self.last_tick_unix.saturating_sub(self.started_at_unix) >= self.max_span_sec {
                    self.close_current(now_unix);
                    self.current_app = Some(app.to_string());
                    self.started_at_unix = now_unix;
                    self.last_tick_unix = now_unix;
                }
            }
            _ => {
                self.close_current(now_unix);
                self.current_app = Some(app.to_string());
                self.started_at_unix = now_unix;
                self.last_tick_unix = now_unix;
            }
        }
    }

    pub fn close_current(&mut self, end_unix: u64) {
        let effective_end = end_unix.max(self.last_tick_unix);
        if let Some(app) = self.current_app.take() {
            let duration_sec = effective_end.saturating_sub(self.started_at_unix);
            if duration_sec > 0 {
                let idempotency_key = format!(
                    "linux:{}:{}:{}:{}",
                    sanitize_key_segment(&self.device_id),
                    sanitize_key_segment(&app),
                    self.started_at_unix,
                    duration_sec
                );
                self.push_span(ActivitySpan {
                    idempotency_key,
                    device_id: self.device_id.clone(),
                    app,
                    started_at_unix: self.started_at_unix,
                    duration_sec,
                });
            }
        }
        self.last_tick_unix = effective_end;
    }

    fn push_span(&mut self, span: ActivitySpan) {
        if self.flushed.len() >= self.max_buffered {
            let excess = self.flushed.len() - self.max_buffered + 1;
            self.flushed.drain(..excess);
            self.dropped_count = self
                .dropped_count
                .saturating_add(u64::try_from(excess).unwrap_or(u64::MAX));
        }
        self.flushed.push_back(span);
    }

    pub fn drain_batch(&mut self, max_items: usize) -> Vec<ActivitySpan> {
        let count = max_items.min(self.flushed.len());
        self.flushed.drain(..count).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn ignores_empty_app_and_backward_clock_skew() {
        let mut agg = SpanAggregator::new("dev-1", 60);
        agg.record_tick(100, Some("   "), 10);
        agg.record_tick(110, Some(""), 10);
        agg.record_tick(120, Some("editor"), 10);
        agg.record_tick(115, Some("browser"), 10); // backward skew ignored
        agg.record_tick(105, None, 10); // backward skew ignored
        agg.record_tick(140, Some("  "), 10); // closes editor at 140
        agg.close_current(160);

        let batch = agg.drain_batch(10);
        assert_eq!(batch.len(), 1);
        assert_eq!(batch[0].app, "editor");
        assert_eq!(batch[0].started_at_unix, 120);
        assert_eq!(batch[0].duration_sec, 20);
    }

    #[test]
    fn splits_without_projecting_into_future_and_sanitizes_key() {
        let mut agg = SpanAggregator::new("dev:1", 30);
        agg.record_tick(1000, Some("My App/v2:beta-1.0"), 15);
        agg.record_tick(1030, Some("My App/v2:beta-1.0"), 15);
        agg.record_tick(1045, Some("My App/v2:beta-1.0"), 15);
        agg.close_current(1045);

        let batch = agg.drain_batch(10);
        assert_eq!(batch.len(), 2);
        assert_eq!(batch[0].started_at_unix, 1000);
        assert_eq!(batch[0].duration_sec, 30);
        assert_eq!(
            batch[0].idempotency_key,
            "linux:dev_1:My_App_v2_beta-1.0:1000:30"
        );
        assert_eq!(batch[1].started_at_unix, 1030);
        assert_eq!(batch[1].duration_sec, 15);
    }

    #[test]
    fn caps_buffer_and_tracks_dropped_count() {
        let mut agg = SpanAggregator::new("dev-1", 60).with_max_buffered(2);
        agg.record_tick(10, Some("a"), 10);
        agg.record_tick(20, Some("b"), 10);
        agg.record_tick(30, Some("c"), 10);
        agg.close_current(40);

        assert_eq!(agg.dropped_count(), 1);
        let batch = agg.drain_batch(10);
        assert_eq!(batch.len(), 2);
        assert_eq!(batch[0].app, "b");
        assert_eq!(batch[1].app, "c");
    }
}
