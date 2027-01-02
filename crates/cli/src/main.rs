mod activity;
mod career;
mod commands;
mod goals;
mod issues;
mod profile;

use clap::{Parser, Subcommand, ValueEnum};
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
    /// Record this laptop's activity and browsing history.
    Activity {
        #[command(subcommand)]
        action: ActivityCommands,
    },
    /// Track goals and live progress.
    Goals {
        #[command(subcommand)]
        action: goals::GoalsCommands,
    },
    /// Track measured habits.
    Habits {
        #[command(subcommand)]
        action: goals::HabitsCommands,
    },
    /// Track work history and salary.
    Career {
        #[command(subcommand)]
        action: career::CareerCommands,
    },
    /// View or update profile and personal year quarters.
    Profile {
        #[command(subcommand)]
        action: profile::ProfileCommands,
    },
}

#[derive(Debug, Subcommand)]
enum ActivityCommands {
    /// Queue new state changes and web visits, then upload them.
    Collect {
        /// Run a single pass (the default).
        #[arg(long, conflicts_with = "watch")]
        once: bool,
        /// Keep sampling every 30 seconds.
        #[arg(long)]
        watch: bool,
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
        /// Optional period start date (YYYY-MM-DD).
        #[arg(long, conflicts_with = "clear_period")]
        start: Option<String>,
        /// Optional period target date (YYYY-MM-DD).
        #[arg(long, conflicts_with = "clear_period")]
        target: Option<String>,
        /// Clear both start and target dates.
        #[arg(long)]
        clear_period: bool,
        /// Optional colour (#RRGGBB).
        #[arg(long, conflicts_with = "clear_color")]
        color: Option<String>,
        /// Clear colour.
        #[arg(long)]
        clear_color: bool,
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
    /// Sync the repository owner's GitHub Issues from --repo or all active PARA repos using `gh`.
    ///
    /// Only issues opened by the account that owns the repository are imported, because
    /// agents read task text. Issues opened by anyone else are skipped, and tasks imported
    /// from them earlier stop updating (delete them by hand). An organization cannot open
    /// issues, so nothing is imported from an organization's repository.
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
        #[arg(long, default_value_t = 1000, value_parser = clap::value_parser!(u32).range(1..=1000))]
        limit: u32,
    },
}

fn main() -> ExitCode {
    let cli = Cli::parse();
    let json = cli.json;

    match cli.command {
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
                start,
                target,
                clear_period,
                color,
                clear_color,
            } => commands::cmd_para_add(
                json,
                &slug,
                &title,
                kind.as_str(),
                &repos,
                start.as_deref(),
                target.as_deref(),
                clear_period,
                color.as_deref(),
                clear_color,
            ),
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
        Commands::Activity { action } => match action {
            ActivityCommands::Collect { once: _, watch } => {
                activity::cmd_activity_collect(json, watch)
            }
        },
        Commands::Goals { action } => goals::cmd_goals(json, action),
        Commands::Habits { action } => goals::cmd_habits(json, action),
        Commands::Career { action } => career::cmd_career(json, action),
        Commands::Profile { action } => profile::cmd_profile(json, action),
    }
}
