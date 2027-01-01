use clap::{Parser, Subcommand};
use everything_client::{DaemonStatus, default_socket_path, query_daemon_status};
use std::process::ExitCode;

#[derive(Debug, Parser)]
#[command(name = "ev", version, about = "CLI for the everything personal OS")]
struct Cli {
    /// Emit structured JSON for scripts and agents.
    #[arg(long, global = true)]
    json: bool,

    #[command(subcommand)]
    command: Commands,
}

#[derive(Debug, Subcommand)]
enum Commands {
    /// Show live daemon status (used by GNOME topbar / Waybar / agents).
    Status {
        /// Emit a compact single-line summary for topbar widgets.
        #[arg(long)]
        oneline: bool,
    },
    /// Print the daemon Unix socket path.
    SocketPath,
}

fn format_oneline(status: &DaemonStatus) -> String {
    if !status.online {
        return "offline".to_string();
    }
    let mut parts = Vec::new();
    if let Some(block) = &status.active_block {
        match status.active_block_minutes {
            Some(mins) => parts.push(format!("{block} {mins}m")),
            None => parts.push(block.clone()),
        }
    }
    parts.push(format!("{} due", status.due_tasks_count));
    if let Some(sleep_min) = status.sleep_last_night_minutes {
        parts.push(format!("{}h{:02}m", sleep_min / 60, sleep_min % 60));
    }
    if status.pending_outbox > 0 {
        parts.push(format!("{} pending", status.pending_outbox));
    }
    parts.join(" | ")
}

fn main() -> ExitCode {
    let cli = Cli::parse();

    match cli.command {
        Commands::SocketPath => {
            let socket = match default_socket_path() {
                Ok(path) => path,
                Err(err) => {
                    if cli.json {
                        println!("{}", serde_json::json!({ "error": err.to_string() }));
                    } else {
                        eprintln!("failed to determine socket path: {err}");
                    }
                    return ExitCode::FAILURE;
                }
            };
            if cli.json {
                println!(
                    "{}",
                    serde_json::json!({ "socketPath": socket.to_string_lossy() })
                );
            } else {
                println!("{}", socket.display());
            }
            ExitCode::SUCCESS
        }
        Commands::Status { oneline } => {
            let socket = match default_socket_path() {
                Ok(path) => path,
                Err(err) => {
                    if cli.json {
                        println!(
                            "{}",
                            serde_json::json!({ "online": false, "error": err.to_string() })
                        );
                    } else if oneline {
                        println!("offline");
                    } else {
                        eprintln!("everythingd not reachable: {err}");
                    }
                    return ExitCode::FAILURE;
                }
            };
            match query_daemon_status(&socket) {
                Ok(status) => {
                    if cli.json {
                        match serde_json::to_string_pretty(&status) {
                            Ok(json) => {
                                println!("{json}");
                                ExitCode::SUCCESS
                            }
                            Err(err) => {
                                eprintln!("failed to serialize daemon status: {err}");
                                ExitCode::FAILURE
                            }
                        }
                    } else if oneline {
                        println!("{}", format_oneline(&status));
                        ExitCode::SUCCESS
                    } else {
                        println!(
                            "online={} pending={} due={} sleep_min={:?} block={:?}",
                            status.online,
                            status.pending_outbox,
                            status.due_tasks_count,
                            status.sleep_last_night_minutes,
                            status.active_block
                        );
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => {
                    if cli.json {
                        println!(
                            "{}",
                            serde_json::json!({ "online": false, "error": err.to_string() })
                        );
                    } else if oneline {
                        println!("offline");
                    } else {
                        eprintln!("everythingd not reachable: {err}");
                    }
                    ExitCode::FAILURE
                }
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn format_oneline_matches_compact_status() {
        let online = DaemonStatus {
            online: true,
            last_synced_at: None,
            pending_outbox: 0,
            active_block: Some("twin.band".into()),
            active_block_minutes: Some(42),
            sleep_last_night_minutes: Some(429),
            due_tasks_count: 3,
        };
        assert_eq!(format_oneline(&online), "twin.band 42m | 3 due | 7h09m");
        assert_eq!(format_oneline(&DaemonStatus::idle()), "offline");

        let pending = DaemonStatus {
            online: true,
            last_synced_at: None,
            pending_outbox: 4,
            active_block: None,
            active_block_minutes: None,
            sleep_last_night_minutes: None,
            due_tasks_count: 2,
        };
        assert_eq!(format_oneline(&pending), "2 due | 4 pending");
    }
}
