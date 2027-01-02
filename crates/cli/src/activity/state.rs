//! Laptop active / idle / locked, read from the GNOME session bus through `gdbus`.

use everything_client::LaptopState;
use serde::{Deserialize, Serialize};
use std::process::Command;

const IDLE_AFTER_MS: i64 = 5 * 60 * 1_000;
/// While the laptop is in use, say so again this often. A suspended laptop reports nothing,
/// so without this the server cannot tell an open session from one that stopped.
const ACTIVE_HEARTBEAT_MS: i64 = 15 * 60 * 1_000;

#[derive(Debug, Clone, Copy)]
pub(crate) struct Sample {
    pub(crate) idle_ms: i64,
    pub(crate) locked: bool,
}

/// The last laptop event that was queued.
#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub(crate) struct LaptopCursor {
    pub(crate) state: LaptopState,
    pub(crate) occurred_ms: i64,
}

/// `None` when there is no GNOME session to ask.
pub(crate) fn sample_gnome() -> Option<Sample> {
    let idle = call(
        "org.gnome.Mutter.IdleMonitor",
        "/org/gnome/Mutter/IdleMonitor/Core",
        "org.gnome.Mutter.IdleMonitor.GetIdletime",
    )?;
    let locked = call(
        "org.gnome.ScreenSaver",
        "/org/gnome/ScreenSaver",
        "org.gnome.ScreenSaver.GetActive",
    )?;
    Some(Sample {
        idle_ms: parse_idle_ms(&idle)?,
        locked: parse_bool(&locked)?,
    })
}

fn call(dest: &str, object: &str, method: &str) -> Option<String> {
    let output = Command::new("gdbus")
        .args(["call", "--session", "--timeout", "5", "--dest", dest])
        .args(["--object-path", object, "--method", method])
        .output()
        .ok()?;
    if !output.status.success() {
        return None;
    }
    String::from_utf8(output.stdout).ok()
}

/// Parses `(uint64 1234,)`.
fn parse_idle_ms(reply: &str) -> Option<i64> {
    let value = reply.trim().strip_prefix("(uint64 ")?.strip_suffix(",)")?;
    value.parse().ok()
}

/// Parses `(true,)`.
fn parse_bool(reply: &str) -> Option<bool> {
    match reply.trim() {
        "(true,)" => Some(true),
        "(false,)" => Some(false),
        _ => None,
    }
}

/// The event to record when `sample` differs from the previous state, or when an active
/// session is due a heartbeat, else `None`.
///
/// Idle and heartbeats are dated at the last input, but never before the previous event.
pub(crate) fn transition(
    previous: Option<LaptopCursor>,
    sample: Sample,
    now_ms: i64,
) -> Option<LaptopCursor> {
    let state = if sample.locked {
        LaptopState::Locked
    } else if sample.idle_ms >= IDLE_AFTER_MS {
        LaptopState::Idle
    } else {
        LaptopState::Active
    };
    let unchanged = previous.filter(|p| p.state == state);
    if let Some(p) = unchanged
        && (state != LaptopState::Active
            || now_ms.saturating_sub(p.occurred_ms) < ACTIVE_HEARTBEAT_MS)
    {
        return None;
    }
    let mut occurred_ms = now_ms;
    if state == LaptopState::Idle || unchanged.is_some() {
        occurred_ms = now_ms.saturating_sub(sample.idle_ms);
        if let Some(p) = previous {
            occurred_ms = occurred_ms.max(p.occurred_ms.saturating_add(1_000));
        }
        occurred_ms = occurred_ms.min(now_ms);
    }
    Some(LaptopCursor { state, occurred_ms })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn sample(idle_ms: i64, locked: bool) -> Sample {
        Sample { idle_ms, locked }
    }

    #[test]
    fn parses_gdbus_replies() {
        assert_eq!(parse_idle_ms("(uint64 50382,)\n"), Some(50_382));
        assert_eq!(parse_idle_ms("(true,)"), None);
        assert_eq!(parse_bool("(true,)\n"), Some(true));
        assert_eq!(parse_bool("(false,)"), Some(false));
        assert_eq!(parse_bool("Error"), None);
    }

    #[test]
    fn emits_only_on_change_and_dates_idle_at_last_input() {
        let now = 10_000_000;
        let first = transition(None, sample(1_000, false), now);
        assert_eq!(
            first,
            Some(LaptopCursor {
                state: LaptopState::Active,
                occurred_ms: now
            })
        );
        assert_eq!(transition(first, sample(299_999, false), now + 1), None);

        let later = now + 600_000;
        let idle = transition(first, sample(400_000, false), later);
        assert_eq!(
            idle,
            Some(LaptopCursor {
                state: LaptopState::Idle,
                occurred_ms: later - 400_000
            })
        );
        let locked = transition(idle, sample(500_000, true), later + 100_000);
        assert_eq!(locked.map(|c| c.state), Some(LaptopState::Locked));
        assert_eq!(locked.map(|c| c.occurred_ms), Some(later + 100_000));
    }

    #[test]
    fn an_active_session_reports_again_every_quarter_hour() {
        let first = transition(None, sample(1_000, false), 10_000_000);
        let due = 10_000_000 + ACTIVE_HEARTBEAT_MS;
        assert_eq!(transition(first, sample(2_000, false), due - 1), None);
        assert_eq!(
            transition(first, sample(2_000, false), due),
            Some(LaptopCursor {
                state: LaptopState::Active,
                occurred_ms: due - 2_000
            })
        );
        // Only an active session has a heartbeat.
        let locked = transition(first, sample(0, true), due);
        assert_eq!(
            transition(locked, sample(0, true), due + ACTIVE_HEARTBEAT_MS),
            None
        );
    }

    #[test]
    fn idle_never_predates_the_previous_event() {
        let previous = Some(LaptopCursor {
            state: LaptopState::Active,
            occurred_ms: 900_000,
        });
        let idle = transition(previous, sample(800_000, false), 1_000_000);
        assert_eq!(idle.map(|c| c.occurred_ms), Some(901_000));
    }
}
