//! `ev activity collect`: laptop state and web history, queued locally and uploaded.

mod collect;
mod history;
mod sanitize;
mod state;
mod store;
mod upload;

#[cfg(test)]
mod tests;

use crate::commands::emit_error;
use chrono::Utc;
use collect::{Dirs, Report, run_pass};
use everything_client::{EverythingClient, LaptopState};
use std::process::ExitCode;
use std::time::Duration;

const WATCH_INTERVAL: Duration = Duration::from_secs(30);

fn state_label(state: Option<LaptopState>) -> &'static str {
    match state {
        Some(LaptopState::Active) => "active",
        Some(LaptopState::Idle) => "idle",
        Some(LaptopState::Locked) => "locked",
        None => "unavailable",
    }
}

fn print_report(json_mode: bool, report: &Report) {
    if json_mode {
        match serde_json::to_string(report) {
            Ok(line) => println!("{line}"),
            Err(err) => eprintln!("failed to serialize JSON output: {err}"),
        }
        return;
    }
    let sent = &report.uploaded;
    println!(
        "activity: device={} state={}{} web={} accepted={} duplicates={} rejected={} pending={}",
        report.device_id,
        state_label(report.state),
        if report.state_changed {
            " (changed)"
        } else {
            ""
        },
        report.web_new,
        sent.accepted,
        sent.duplicates,
        sent.rejected,
        sent.pending,
    );
    if !report.unreadable.is_empty() {
        eprintln!("unreadable history: {}", report.unreadable.join(", "));
    }
    if let Some(err) = &sent.upload_error {
        eprintln!("not uploaded, kept for the next run: {err}");
    }
}

fn worth_printing(report: &Report) -> bool {
    let sent = &report.uploaded;
    report.state_changed
        || report.web_new > 0
        || sent.accepted + sent.duplicates > 0
        || sent.upload_error.is_some()
}

/// One pass, or with `watch` one every 30 seconds until interrupted.
pub(crate) fn cmd_activity_collect(json_mode: bool, watch: bool) -> ExitCode {
    let dirs = match Dirs::from_env() {
        Ok(dirs) => dirs,
        Err(err) => return emit_error(json_mode, err),
    };
    loop {
        let client = || EverythingClient::from_config().map_err(|err| err.to_string());
        let code = match run_pass(&dirs, state::sample_gnome(), Utc::now(), client) {
            Ok(report) => {
                if !watch || worth_printing(&report) {
                    print_report(json_mode, &report);
                }
                if report.uploaded.upload_error.is_some() {
                    ExitCode::FAILURE
                } else {
                    ExitCode::SUCCESS
                }
            }
            Err(err) => emit_error(json_mode, format!("activity collection failed: {err}")),
        };
        if !watch {
            return code;
        }
        std::thread::sleep(WATCH_INTERVAL);
    }
}
