use crate::commands::{connect, emit_error, print_json};
use chrono::NaiveDate;
use clap::{Args, Subcommand, ValueEnum};
use everything_domain::{Goal, GoalMeasure, GoalMetricValue, GoalPace, HabitProgress};
use serde_json::{Map, Value, json};
use std::process::ExitCode;
use uuid::Uuid;

#[derive(Debug, Subcommand)]
pub(crate) enum GoalsCommands {
    /// List goals and their live progress.
    List,
    /// Create a goal.
    Add(Box<AddGoalArgs>),
    /// Change an existing goal to a career milestone, keeping title, dates, and steps.
    Update(UpdateGoalArgs),
}

#[derive(Debug, Args)]
pub(crate) struct UpdateGoalArgs {
    /// Goal ID to update.
    id: String,
    /// Mark the goal as a career milestone measure.
    #[arg(long)]
    career: bool,
    /// Optional career role ID (default: any active role).
    #[arg(long, requires = "career")]
    role_id: Option<String>,
}

#[derive(Debug, Args)]
pub(crate) struct AddGoalArgs {
    /// Goal title.
    #[arg(long)]
    title: String,
    /// Optional PARA area ID.
    #[arg(long)]
    area: Option<String>,
    /// Optional target date (YYYY-MM-DD).
    #[arg(long)]
    by: Option<String>,
    /// Optional start date (YYYY-MM-DD; defaults to today in Asia/Bangkok).
    #[arg(long)]
    start: Option<String>,
    /// Optional note.
    #[arg(long)]
    note: Option<String>,
    /// Weight target in kg.
    #[arg(long, conflicts_with_all = ["save_baht", "spend_limit_baht", "habit"])]
    weight_kg: Option<f64>,
    /// Savings target in baht.
    #[arg(long, conflicts_with_all = ["weight_kg", "spend_limit_baht", "habit"])]
    save_baht: Option<f64>,
    /// Monthly spending limit in baht.
    #[arg(long, conflicts_with_all = ["weight_kg", "save_baht", "habit"])]
    spend_limit_baht: Option<f64>,
    /// Space for --spend-limit-baht (default: all).
    #[arg(long, default_value = "all")]
    space: String,
    /// Linked habit ID.
    #[arg(long, conflicts_with_all = ["weight_kg", "save_baht", "spend_limit_baht", "career"])]
    habit: Option<String>,
    /// Career milestone: achieved once a role ends on or after the goal start date.
    #[arg(long, conflicts_with_all = ["weight_kg", "save_baht", "spend_limit_baht", "habit"])]
    career: bool,
    /// Optional career role ID for --career (defaults to any active role).
    #[arg(long, requires = "career")]
    role_id: Option<String>,
    /// Milestone step title, optionally with `@YYYY-MM-DD` due date (repeatable).
    #[arg(long = "step")]
    steps: Vec<String>,
    /// Optional explicit goal ID (defaults to a new UUID).
    #[arg(long)]
    id: Option<String>,
}

#[derive(Debug, Clone, Copy, ValueEnum)]
pub(crate) enum HabitKindArg {
    Nfc,
    Workout,
    Sleep,
    Steps,
}

#[derive(Debug, Subcommand)]
pub(crate) enum HabitsCommands {
    /// List habits and their progress.
    List {
        /// Number of days to include.
        #[arg(long)]
        days: Option<u32>,
    },
    /// Create a habit.
    Add(AddHabitArgs),
}

#[derive(Debug, Args)]
pub(crate) struct AddHabitArgs {
    /// Habit name.
    #[arg(long)]
    name: String,
    /// How the habit is measured.
    #[arg(long, value_enum)]
    kind: HabitKindArg,
    /// Target days per week (1..=7).
    #[arg(long, default_value_t = 7, value_parser = clap::value_parser!(u8).range(1..=7))]
    per_week: u8,
    /// NFC tag ID (repeatable, for --kind nfc).
    #[arg(long = "tag")]
    tags: Vec<String>,
    /// Minimum workout minutes (for --kind workout).
    #[arg(long)]
    min_minutes: Option<i64>,
    /// Minimum sleep hours (for --kind sleep).
    #[arg(long)]
    min_hours: Option<f64>,
    /// Optional bedtime cutoff in HH:MM 24-hour format (for --kind sleep).
    #[arg(long)]
    bed_before: Option<String>,
    /// Minimum steps per day (for --kind steps).
    #[arg(long)]
    min_steps: Option<i64>,
    /// Optional explicit habit ID (defaults to a new UUID).
    #[arg(long)]
    id: Option<String>,
}

fn baht_to_satang(baht: f64) -> Result<i64, &'static str> {
    if !baht.is_finite() || baht <= 0.0 {
        return Err("baht amount must be a positive number");
    }
    let satang = (baht * 100.0).round();
    if !satang.is_finite() || satang <= 0.0 || satang > 1e13 {
        return Err("baht amount is out of range");
    }
    Ok(satang as i64)
}

fn fmt_val(v: GoalMetricValue) -> String {
    match v {
        GoalMetricValue::Int(i) => i.to_string(),
        GoalMetricValue::Float(f) => format!("{f:.1}"),
    }
}

fn fmt_pace(p: GoalPace) -> &'static str {
    match p {
        GoalPace::OnTrack => "on track",
        GoalPace::Behind => "behind",
        GoalPace::Over => "over",
        GoalPace::NoData => "no data",
    }
}

fn print_goal(g: &Goal) {
    let pct = g
        .progress
        .percent
        .map(|p| format!("{p}%"))
        .unwrap_or_else(|| "—".to_string());
    let detail = match &g.measure {
        GoalMeasure::Weight { target_kg } => match g.progress.current {
            Some(c) => format!("{} kg -> {target_kg:.1} kg", fmt_val(c)),
            None => format!("target {target_kg:.1} kg"),
        },
        GoalMeasure::Save { target_satang } => {
            let cur = match g.progress.current {
                Some(GoalMetricValue::Int(i)) => format!("฿{:.0}", i as f64 / 100.0),
                _ => "no data".to_string(),
            };
            format!("{cur} / ฿{:.0}", *target_satang as f64 / 100.0)
        }
        GoalMeasure::Spend {
            limit_satang,
            space,
        } => {
            let cur = match g.progress.current {
                Some(GoalMetricValue::Int(i)) => format!("฿{:.0}", i as f64 / 100.0),
                _ => "฿0".to_string(),
            };
            format!("{cur} / ฿{:.0} ({space})", *limit_satang as f64 / 100.0)
        }
        GoalMeasure::Habit { .. } => {
            let done = g.progress.week_done.unwrap_or(0);
            let target = g.progress.per_week.unwrap_or(0);
            format!("{done}/{target} this week")
        }
        GoalMeasure::None => {
            let done = g.steps.iter().filter(|s| s.done).count();
            format!("{done}/{} steps", g.steps.len())
        }
        GoalMeasure::Career { role_id } => match role_id {
            Some(role) => format!("career role {role}"),
            None => "career milestone".to_string(),
        },
    };
    let by = g
        .target_date
        .as_deref()
        .map(|d| format!(" · by {d}"))
        .unwrap_or_default();
    println!(
        "{} [{}] {} ({pct}, {}){by}  id={}",
        g.title,
        g.status.as_str(),
        detail,
        fmt_pace(g.progress.pace),
        g.id
    );
    for s in &g.steps {
        let mark = if s.done { "x" } else { " " };
        let due = s
            .due_date
            .as_deref()
            .map(|d| format!(" (due {d})"))
            .unwrap_or_default();
        println!("  [{mark}] {}{due}", s.title);
    }
}

fn parse_step_arg(raw: &str) -> (String, Option<String>) {
    if let Some((title, suffix)) = raw.rsplit_once('@')
        && !title.trim().is_empty()
        && suffix.len() == 10
        && NaiveDate::parse_from_str(suffix, "%Y-%m-%d").is_ok()
    {
        return (title.trim().to_string(), Some(suffix.to_string()));
    }
    (raw.to_string(), None)
}

fn print_habit(h: &HabitProgress) {
    println!(
        "{} [{}] {}/{} this week · streak {} {:?}  id={}",
        h.name,
        h.kind.as_str(),
        h.week_done,
        h.per_week,
        h.streak,
        h.streak_unit,
        h.id
    );
}

pub(crate) fn cmd_goals(json_mode: bool, action: GoalsCommands) -> ExitCode {
    let client = match connect(json_mode) {
        Ok(c) => c,
        Err(code) => return code,
    };
    match action {
        GoalsCommands::List => match client.list_goals() {
            Ok(goals) => {
                if json_mode {
                    print_json(&json!({ "goals": goals }))
                } else {
                    if goals.is_empty() {
                        println!("No goals.");
                    }
                    for g in &goals {
                        print_goal(g);
                    }
                    ExitCode::SUCCESS
                }
            }
            Err(err) => emit_error(json_mode, err),
        },
        GoalsCommands::Update(args) => {
            if !args.career {
                return emit_error(json_mode, "--career is required");
            }
            let goals = match client.list_goals() {
                Ok(goals) => goals,
                Err(err) => return emit_error(json_mode, err),
            };
            let Some(goal) = goals.into_iter().find(|g| g.id == args.id) else {
                return emit_error(json_mode, "goal not found");
            };
            let measure = match args.role_id {
                Some(role) => json!({ "kind": "career", "roleId": role }),
                None => json!({ "kind": "career" }),
            };
            let body = json!({
                "title": goal.title,
                "note": goal.note,
                "areaId": goal.area_id,
                "startDate": goal.start_date,
                "targetDate": goal.target_date,
                "measure": measure,
                "steps": goal.steps,
            });
            match client.put_goal(&args.id, &body) {
                Ok(goal) => {
                    if json_mode {
                        print_json(&json!({ "goal": goal }))
                    } else {
                        print_goal(&goal);
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => emit_error(json_mode, err),
            }
        }
        GoalsCommands::Add(args) => {
            let args = *args;
            let measure = if args.career {
                match args.role_id {
                    Some(role) => json!({ "kind": "career", "roleId": role }),
                    None => json!({ "kind": "career" }),
                }
            } else if let Some(kg) = args.weight_kg {
                json!({ "kind": "weight", "targetKg": kg })
            } else if let Some(baht) = args.save_baht {
                match baht_to_satang(baht) {
                    Ok(s) => json!({ "kind": "save", "targetSatang": s }),
                    Err(msg) => return emit_error(json_mode, msg),
                }
            } else if let Some(baht) = args.spend_limit_baht {
                match baht_to_satang(baht) {
                    Ok(s) => json!({ "kind": "spend", "limitSatang": s, "space": args.space }),
                    Err(msg) => return emit_error(json_mode, msg),
                }
            } else if let Some(habit_id) = args.habit {
                json!({ "kind": "habit", "habitId": habit_id })
            } else {
                json!({ "kind": "none" })
            };
            let steps: Vec<Value> = args
                .steps
                .into_iter()
                .map(|raw| {
                    let (title, due_date) = parse_step_arg(&raw);
                    let mut step =
                        json!({ "id": Uuid::new_v4().to_string(), "title": title, "done": false });
                    if let Some(due) = due_date {
                        step["dueDate"] = json!(due);
                    }
                    step
                })
                .collect();
            let mut body = Map::new();
            body.insert("title".to_string(), json!(args.title));
            body.insert("measure".to_string(), measure);
            body.insert("steps".to_string(), Value::Array(steps));
            if let Some(area) = args.area {
                body.insert("areaId".to_string(), json!(area));
            }
            if let Some(start) = args.start {
                body.insert("startDate".to_string(), json!(start));
            }
            if let Some(by) = args.by {
                body.insert("targetDate".to_string(), json!(by));
            }
            if let Some(note) = args.note {
                body.insert("note".to_string(), json!(note));
            }
            let id = args.id.unwrap_or_else(|| Uuid::new_v4().to_string());
            match client.put_goal(&id, &Value::Object(body)) {
                Ok(goal) => {
                    if json_mode {
                        print_json(&json!({ "goal": goal }))
                    } else {
                        print_goal(&goal);
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => emit_error(json_mode, err),
            }
        }
    }
}

pub(crate) fn cmd_habits(json_mode: bool, action: HabitsCommands) -> ExitCode {
    let client = match connect(json_mode) {
        Ok(c) => c,
        Err(code) => return code,
    };
    match action {
        HabitsCommands::List { days } => match client.list_habits(days) {
            Ok(habits) => {
                if json_mode {
                    print_json(&json!({ "habits": habits }))
                } else {
                    if habits.is_empty() {
                        println!("No habits.");
                    }
                    for h in &habits {
                        print_habit(h);
                    }
                    ExitCode::SUCCESS
                }
            }
            Err(err) => emit_error(json_mode, err),
        },
        HabitsCommands::Add(args) => {
            let (kind, params) = match args.kind {
                HabitKindArg::Nfc => ("nfc", json!({ "tagIds": args.tags })),
                HabitKindArg::Workout => match args.min_minutes {
                    Some(m) => ("workout", json!({ "minMinutes": m })),
                    None => return emit_error(json_mode, "--min-minutes is required for workout"),
                },
                HabitKindArg::Sleep => match args.min_hours {
                    Some(h) => (
                        "sleep",
                        json!({ "minHours": h, "bedBefore": args.bed_before }),
                    ),
                    None => return emit_error(json_mode, "--min-hours is required for sleep"),
                },
                HabitKindArg::Steps => match args.min_steps {
                    Some(s) => ("steps", json!({ "minSteps": s })),
                    None => return emit_error(json_mode, "--min-steps is required for steps"),
                },
            };
            let id = args.id.unwrap_or_else(|| Uuid::new_v4().to_string());
            let body = json!({
                "name": args.name,
                "kind": kind,
                "params": params,
                "perWeek": args.per_week,
            });
            match client.put_habit(&id, &body) {
                Ok(habit) => {
                    if json_mode {
                        print_json(&json!({ "habit": habit }))
                    } else {
                        print_habit(&habit);
                        ExitCode::SUCCESS
                    }
                }
                Err(err) => emit_error(json_mode, err),
            }
        }
    }
}

#[cfg(test)]
mod tests {
    use super::parse_step_arg;

    #[test]
    fn parses_step_due_date_after_last_at_only_when_valid_date() {
        assert_eq!(
            parse_step_arg("Ship v1@2027-05-15"),
            ("Ship v1".to_string(), Some("2027-05-15".to_string()))
        );
        assert_eq!(
            parse_step_arg("Draft@v2@2027-05-15"),
            ("Draft@v2".to_string(), Some("2027-05-15".to_string()))
        );
        assert_eq!(
            parse_step_arg("Email alice@example.com"),
            ("Email alice@example.com".to_string(), None)
        );
        assert_eq!(
            parse_step_arg("Meet@2027-02-30"),
            ("Meet@2027-02-30".to_string(), None)
        );
        assert_eq!(
            parse_step_arg("Meet@2027-5-1"),
            ("Meet@2027-5-1".to_string(), None)
        );
        assert_eq!(
            parse_step_arg("@2027-05-15"),
            ("@2027-05-15".to_string(), None)
        );
        assert_eq!(
            parse_step_arg("Plain step"),
            ("Plain step".to_string(), None)
        );
    }
}
