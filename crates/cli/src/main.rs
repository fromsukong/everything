mod commands;
mod issues;

use clap::{Parser, Subcommand, ValueEnum};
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

#[derive(Debug, Clone, Copy, ValueEnum)]
enum AddTaskStatus {
    Inbox,
    Todo,
    Doing,
}

impl AddTaskStatus {
    fn as_str(self) -> &'static str {
        match self {
            Self::Inbox => "inbox",
            Self::Todo => "todo",
            Self::Doing => "doing",
        }
    }
}

#[derive(Debug, Clone, Copy, ValueEnum)]
enum ParaKindArg {
    Project,
    Area,
    Resource,
    Archive,
}

impl ParaKindArg {
    fn as_str(self) -> &'static str {
        match self {
            Self::Project => "project",
            Self::Area => "area",
            Self::Resource => "resource",
            Self::Archive => "archive",
        }
    }
}

#[derive(Debug, Clone, Copy, ValueEnum)]
enum IssueStateArg {
    All,
    Open,
    Closed,
}

impl IssueStateArg {
    fn as_str(self) -> &'static str {
        match self {
            Self::All => "all",
            Self::Open => "open",
            Self::Closed => "closed",
        }
    }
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
    /// Manage CLI server URL and bearer token config.
    Config {
        #[command(subcommand)]
        action: ConfigCommands,
    },
    /// Show today's summary in Asia/Bangkok time.
    Today,
    /// Add a task.
    Add {
        /// Task title.
        title: String,
        /// Task priority (1 = highest, 4 = lowest).
        #[arg(long, default_value_t = 3, value_parser = clap::value_parser!(i64).range(1..=4))]
        priority: i64,
        /// Initial task status.
        #[arg(long, value_enum)]
        status: Option<AddTaskStatus>,
        /// Link to a PARA item ID.
        #[arg(long)]
        para: Option<String>,
        /// Due date (YYYY-MM-DD).
        #[arg(long)]
        due: Option<String>,
        /// Optional task notes.
        #[arg(long)]
        notes: Option<String>,
    },
    /// List tasks.
    Tasks {
        /// Filter by status (repeatable or comma-separated).
        #[arg(long, value_delimiter = ',')]
        status: Vec<String>,
        /// Filter by PARA item ID.
        #[arg(long)]
        para: Option<String>,
        /// Maximum number of tasks to return (1..=200).
        #[arg(long, default_value_t = 50, value_parser = clap::value_parser!(u32).range(1..=200))]
        limit: u32,
    },
    /// Mark a task as done.
    Done {
        /// Task ID.
        id: String,
        /// Expected revision (auto-fetched if omitted).
        #[arg(long)]
        rev: Option<i64>,
    },
    /// Reopen a completed task.
    Reopen {
        /// Task ID.
        id: String,
        /// Expected revision (auto-fetched if omitted).
        #[arg(long)]
        rev: Option<i64>,
    },
    /// Manage PARA items.
    Para {
        #[command(subcommand)]
        action: ParaCommands,
    },
    /// Log or list sleep nights.
    Sleep {
        #[command(subcommand)]
        action: SleepCommands,
    },
    /// Log or list body weight entries.
    Weight {
        #[command(subcommand)]
        action: WeightCommands,
    },
    /// Sync GitHub Issues into everything tasks.
    Issues {
        #[command(subcommand)]
        action: IssuesCommands,
    },
}

#[derive(Debug, Subcommand)]
enum ConfigCommands {
    /// Save the server base URL.
    SetUrl { url: String },
    /// Save the bearer token (prefer --stdin to keep tokens out of shell history).
    SetToken {
        /// Bearer token value.
        #[arg(required_unless_present = "stdin", conflicts_with = "stdin")]
        token: Option<String>,
        /// Read bearer token from stdin.
        #[arg(long)]
        stdin: bool,
    },
    /// Display current config with the token redacted.
    Show,
}

#[derive(Debug, Subcommand)]
enum ParaCommands {
    /// List PARA items.
    List,
    /// Create or update a PARA item.
    Add {
        #[arg(long)]
        slug: String,
        #[arg(long)]
        title: String,
        #[arg(long = "type", value_enum)]
        kind: ParaKindArg,
        /// Linked GitHub repository (owner/name); repeatable.
        #[arg(long = "repo")]
        repos: Vec<String>,
    },
    /// Mark a PARA item as reviewed.
    Review { id: String },
    /// Archive a PARA item.
    Archive { id: String },
}

#[derive(Debug, Subcommand)]
enum SleepCommands {
    /// Log a sleep session.
    Log {
        /// Sleep start timestamp (RFC3339).
        #[arg(long)]
        start: String,
        /// Wake-up timestamp (RFC3339).
        #[arg(long)]
        end: String,
        /// Device identifier.
        #[arg(long, default_value = "cli")]
        device: String,
    },
    /// List recent sleep nights.
    List,
}

#[derive(Debug, Subcommand)]
enum WeightCommands {
    /// Log a body weight measurement in kg.
    Log {
        /// Weight in kilograms.
        kg: f64,
        /// Measurement timestamp (RFC3339; defaults to now).
        #[arg(long)]
        at: Option<String>,
        /// Device identifier.
        #[arg(long, default_value = "cli")]
        device: String,
    },
    /// List recent weight measurements.
    List,
}

#[derive(Debug, Subcommand)]
enum IssuesCommands {
    /// Sync GitHub Issues from --repo or all active PARA repos using `gh`.
    Sync {
        /// GitHub repository in owner/name format.
        #[arg(long)]
        repo: Option<String>,
        /// Link synced issues to a PARA item ID.
        #[arg(long)]
        para: Option<String>,
        /// Issue state filter.
        #[arg(long, value_enum, default_value_t = IssueStateArg::All)]
        state: IssueStateArg,
        /// Maximum issues to fetch per repository.
        #[arg(long, default_value_t = 100, value_parser = clap::value_parser!(u32).range(1..=1000))]
        limit: u32,
    },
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

fn cmd_socket_path(json_mode: bool) -> ExitCode {
    let socket = match default_socket_path() {
        Ok(path) => path,
        Err(err) => {
            if json_mode {
                println!("{}", serde_json::json!({ "error": err.to_string() }));
            } else {
                eprintln!("failed to determine socket path: {err}");
            }
            return ExitCode::FAILURE;
        }
    };
    if json_mode {
        println!(
            "{}",
            serde_json::json!({ "socketPath": socket.to_string_lossy() })
        );
    } else {
        println!("{}", socket.display());
    }
    ExitCode::SUCCESS
}

fn cmd_status(json_mode: bool, oneline: bool) -> ExitCode {
    let socket = match default_socket_path() {
        Ok(path) => path,
        Err(err) => {
            if json_mode {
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
            if json_mode {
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
            if json_mode {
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

fn main() -> ExitCode {
    let cli = Cli::parse();
    let json = cli.json;

    match cli.command {
        Commands::SocketPath => cmd_socket_path(json),
        Commands::Status { oneline } => cmd_status(json, oneline),
        Commands::Config { action } => match action {
            ConfigCommands::SetUrl { url } => commands::cmd_config_set_url(json, &url),
            ConfigCommands::SetToken { token, stdin } => {
                commands::cmd_config_set_token(json, token.as_deref(), stdin)
            }
            ConfigCommands::Show => commands::cmd_config_show(json),
        },
        Commands::Today => commands::cmd_today(json),
        Commands::Add {
            title,
            priority,
            status,
            para,
            due,
            notes,
        } => commands::cmd_add(
            json,
            &title,
            priority,
            status.map(AddTaskStatus::as_str),
            para.as_deref(),
            due.as_deref(),
            notes.as_deref(),
        ),
        Commands::Tasks {
            status,
            para,
            limit,
        } => commands::cmd_tasks(json, &status, para.as_deref(), limit),
        Commands::Done { id, rev } => commands::cmd_complete(json, &id, rev),
        Commands::Reopen { id, rev } => commands::cmd_reopen(json, &id, rev),
        Commands::Para { action } => match action {
            ParaCommands::List => commands::cmd_para_list(json),
            ParaCommands::Add {
                slug,
                title,
                kind,
                repos,
            } => commands::cmd_para_add(json, &slug, &title, kind.as_str(), &repos),
            ParaCommands::Review { id } => commands::cmd_para_review(json, &id),
            ParaCommands::Archive { id } => commands::cmd_para_archive(json, &id),
        },
        Commands::Sleep { action } => match action {
            SleepCommands::Log { start, end, device } => {
                commands::cmd_sleep_log(json, &start, &end, &device)
            }
            SleepCommands::List => commands::cmd_sleep_list(json),
        },
        Commands::Weight { action } => match action {
            WeightCommands::Log { kg, at, device } => {
                commands::cmd_weight_log(json, kg, at.as_deref(), &device)
            }
            WeightCommands::List => commands::cmd_weight_list(json),
        },
        Commands::Issues { action } => match action {
            IssuesCommands::Sync {
                repo,
                para,
                state,
                limit,
            } => issues::cmd_issues_sync(
                json,
                repo.as_deref(),
                para.as_deref(),
                state.as_str(),
                limit,
            ),
        },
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
