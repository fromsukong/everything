use chrono::{DateTime, NaiveDate, Utc};
use everything_client::{
    EverythingClient, default_config_path, load_partial_config, redact_token, save_config_token,
    save_config_url,
};
use everything_domain::{ParaItem, ParaStatus, ParaType, Task, TaskStatus};
use serde_json::{Value, json};
use std::io::Read;
use std::process::ExitCode;

pub(crate) fn print_json(value: &Value) -> ExitCode {
    match serde_json::to_string_pretty(value) {
        Ok(encoded) => {
            println!("{encoded}");
            ExitCode::SUCCESS
        }
        Err(err) => {
            eprintln!("failed to serialize JSON output: {err}");
            ExitCode::FAILURE
        }
    }
}

pub(crate) fn emit_error(json_mode: bool, err: impl std::fmt::Display) -> ExitCode {
    if json_mode {
        println!("{}", json!({ "error": err.to_string() }));
    } else {
        eprintln!("error: {err}");
    }
    ExitCode::FAILURE
}

pub(crate) fn connect(json_mode: bool) -> Result<EverythingClient, ExitCode> {
    EverythingClient::from_config().map_err(|err| emit_error(json_mode, err))
}

pub(crate) fn cmd_config_set_url(json_mode: bool, url: &str) -> ExitCode {
    match save_config_url(url) {
        Ok(path) => {
            let normalized = url.trim().trim_end_matches('/');
            if json_mode {
                print_json(&json!({ "configPath": path.to_string_lossy(), "baseUrl": normalized }))
            } else {
                println!("saved base_url={normalized} to {}", path.display());
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_config_set_token(
    json_mode: bool,
    token_arg: Option<&str>,
    from_stdin: bool,
) -> ExitCode {
    let raw = if from_stdin {
        let mut buf = String::new();
        if let Err(err) = std::io::stdin().read_to_string(&mut buf) {
            return emit_error(json_mode, format!("failed to read token from stdin: {err}"));
        }
        buf
    } else if let Some(val) = token_arg {
        val.to_string()
    } else {
        return emit_error(json_mode, "provide <token> or --stdin");
    };
    let trimmed = raw.trim();
    match save_config_token(trimmed) {
        Ok(path) => {
            let redacted = redact_token(trimmed);
            if json_mode {
                print_json(&json!({ "configPath": path.to_string_lossy(), "token": redacted }))
            } else {
                println!("saved token={redacted} to {}", path.display());
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_config_show(json_mode: bool) -> ExitCode {
    let path = match default_config_path() {
        Ok(path) => path,
        Err(err) => return emit_error(json_mode, err),
    };
    let cfg = match load_partial_config() {
        Ok(cfg) => cfg,
        Err(err) => return emit_error(json_mode, err),
    };
    let token = cfg.token.as_deref().map(redact_token);
    if json_mode {
        print_json(&json!({
            "configPath": path.to_string_lossy(),
            "baseUrl": cfg.base_url,
            "token": token,
        }))
    } else {
        println!("config: {}", path.display());
        println!("base_url: {}", cfg.base_url.as_deref().unwrap_or("(unset)"));
        println!("token: {}", token.as_deref().unwrap_or("(unset)"));
        ExitCode::SUCCESS
    }
}

pub(crate) fn cmd_today(json_mode: bool) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let today = match client.today() {
        Ok(val) => val,
        Err(err) => return emit_error(json_mode, err),
    };
    if json_mode {
        return print_json(&today);
    }
    print_today_human(&today);
    ExitCode::SUCCESS
}

fn format_minutes_hm(minutes: i64) -> String {
    format!("{}h{:02}m", minutes / 60, (minutes % 60).abs())
}

fn task_issue_suffix_json(task: &Value) -> String {
    if task.get("externalSource").and_then(Value::as_str) == Some("github")
        && let Some(ext_id) = task.get("externalId").and_then(Value::as_str)
        && let Some((_, num)) = ext_id.rsplit_once('#')
        && !num.is_empty()
    {
        return format!(" #{num}");
    }
    if let Some(num) = task.get("githubIssue").and_then(Value::as_i64) {
        return format!(" #{num}");
    }
    String::new()
}

fn task_issue_suffix(task: &Task) -> String {
    if task.external_source.as_deref() == Some("github")
        && let Some(ext_id) = task.external_id.as_deref()
        && let Some((_, num)) = ext_id.rsplit_once('#')
        && !num.is_empty()
    {
        return format!(" #{num}");
    }
    String::new()
}

fn status_label(status: TaskStatus) -> &'static str {
    match status {
        TaskStatus::Inbox => "inbox",
        TaskStatus::Todo => "todo",
        TaskStatus::Doing => "doing",
        TaskStatus::Done => "done",
        TaskStatus::Archived => "archived",
    }
}

fn print_today_human(today: &Value) {
    let date = today
        .get("todayDateBkk")
        .and_then(Value::as_str)
        .unwrap_or("unknown");
    let inbox = today.get("inboxCount").and_then(Value::as_i64).unwrap_or(0);
    let open = today
        .get("openTaskCount")
        .and_then(Value::as_i64)
        .unwrap_or(0);
    let stale_para = today
        .get("staleParaCount")
        .and_then(Value::as_i64)
        .unwrap_or(0);
    let health = today.get("health");
    let target_min = health
        .and_then(|h| h.get("targetSleepMinutes"))
        .and_then(Value::as_i64)
        .unwrap_or(480);
    let sleep_str = health
        .and_then(|h| h.get("latestSleep"))
        .and_then(|s| s.get("durationMinutes"))
        .and_then(Value::as_i64)
        .map(format_minutes_hm)
        .unwrap_or_else(|| "none".to_string());
    let weight_str = health
        .and_then(|h| h.get("latestWeight"))
        .and_then(|w| {
            let val = w.get("valueNum")?.as_f64()?;
            let unit = w.get("unit").and_then(Value::as_str).unwrap_or("kg");
            Some(format!("{val:.1} {unit}"))
        })
        .unwrap_or_else(|| "none".to_string());

    println!("Today (BKK): {date}");
    println!("Sleep: {sleep_str} / {}", format_minutes_hm(target_min));
    println!("Weight: {weight_str}");
    println!("Tasks: {inbox} inbox | {open} open");
    println!("PARA: {stale_para} stale");
    if let Some(tasks) = today.get("topTasks").and_then(Value::as_array) {
        if tasks.is_empty() {
            println!("Top tasks: (none)");
        } else {
            println!("Top tasks:");
            for task in tasks {
                let title = task.get("title").and_then(Value::as_str).unwrap_or("");
                let status = task.get("status").and_then(Value::as_str).unwrap_or("todo");
                let priority = task.get("priority").and_then(Value::as_i64).unwrap_or(3);
                let id = task.get("id").and_then(Value::as_str).unwrap_or("");
                let rev = task.get("rev").and_then(Value::as_i64).unwrap_or(0);
                let suffix = task_issue_suffix_json(task);
                println!("  - [{status}] P{priority} {title}{suffix}  (id={id} rev={rev})");
            }
        }
    }
}

#[allow(clippy::too_many_arguments)]
pub(crate) fn cmd_add(
    json_mode: bool,
    title: &str,
    priority: i64,
    status: Option<&str>,
    para_item_id: Option<&str>,
    due_date: Option<&str>,
    notes: Option<&str>,
) -> ExitCode {
    if let Some(due) = due_date
        && NaiveDate::parse_from_str(due, "%Y-%m-%d").is_err()
    {
        return emit_error(json_mode, "due date must use YYYY-MM-DD format");
    }
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.create_task(
        title,
        status,
        priority,
        para_item_id,
        due_date,
        notes,
        None,
        None,
        None,
    ) {
        Ok(task) => {
            if json_mode {
                print_json(&json!({ "task": task }))
            } else {
                println!(
                    "created [{}] P{} {} (id={} rev={})",
                    status_label(task.status),
                    task.priority,
                    task.title,
                    task.id,
                    task.rev
                );
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_tasks(
    json_mode: bool,
    statuses: &[String],
    para_item_id: Option<&str>,
    limit: u32,
) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let tasks = if statuses.len() == 1 {
        client.list_tasks(Some(statuses[0].as_str()), para_item_id, limit)
    } else if statuses.is_empty() {
        client.list_tasks(None, para_item_id, limit)
    } else {
        let normalized: Vec<String> = statuses.iter().map(|s| s.to_ascii_lowercase()).collect();
        client.list_tasks(None, para_item_id, 200).map(|items| {
            items
                .into_iter()
                .filter(|t| normalized.iter().any(|s| s == status_label(t.status)))
                .take(usize::try_from(limit).unwrap_or(usize::MAX))
                .collect()
        })
    };
    match tasks {
        Ok(tasks) => {
            if json_mode {
                print_json(&json!({ "tasks": tasks }))
            } else if tasks.is_empty() {
                println!("(no tasks)");
                ExitCode::SUCCESS
            } else {
                for task in &tasks {
                    let due = task
                        .due_date
                        .as_deref()
                        .map(|d| format!(" due={d}"))
                        .unwrap_or_default();
                    let suffix = task_issue_suffix(task);
                    println!(
                        "[{}] P{} {}{}{}  (id={} rev={})",
                        status_label(task.status),
                        task.priority,
                        task.title,
                        suffix,
                        due,
                        task.id,
                        task.rev
                    );
                }
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

fn resolve_task_rev(
    client: &EverythingClient,
    id: &str,
    explicit_rev: Option<i64>,
) -> Result<i64, String> {
    if let Some(rev) = explicit_rev {
        return Ok(rev);
    }
    let tasks = client
        .list_tasks(None, None, 200)
        .map_err(|err| format!("failed to look up task rev: {err}"))?;
    tasks
        .into_iter()
        .find(|t| t.id == id)
        .map(|t| t.rev)
        .ok_or_else(|| format!("task `{id}` not found in recent 200 tasks; pass --rev <n>"))
}

pub(crate) fn cmd_complete(json_mode: bool, id: &str, rev: Option<i64>) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let expected_rev = match resolve_task_rev(&client, id, rev) {
        Ok(r) => r,
        Err(err) => return emit_error(json_mode, err),
    };
    match client.complete_task(id, expected_rev) {
        Ok(res) => {
            if json_mode {
                print_json(&res)
            } else {
                let next_rev = res
                    .get("rev")
                    .and_then(Value::as_i64)
                    .unwrap_or(expected_rev + 1);
                println!("completed {id} (rev={next_rev})");
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_reopen(json_mode: bool, id: &str, rev: Option<i64>) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let expected_rev = match resolve_task_rev(&client, id, rev) {
        Ok(r) => r,
        Err(err) => return emit_error(json_mode, err),
    };
    match client.reopen_task(id, expected_rev) {
        Ok(res) => {
            if json_mode {
                print_json(&res)
            } else {
                let next_rev = res
                    .get("rev")
                    .and_then(Value::as_i64)
                    .unwrap_or(expected_rev + 1);
                println!("reopened {id} (rev={next_rev})");
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

fn para_type_label(kind: ParaType) -> &'static str {
    match kind {
        ParaType::Project => "project",
        ParaType::Area => "area",
        ParaType::Resource => "resource",
        ParaType::Archive => "archive",
    }
}

fn para_status_label(status: ParaStatus) -> &'static str {
    match status {
        ParaStatus::Active => "active",
        ParaStatus::Paused => "paused",
        ParaStatus::Done => "done",
        ParaStatus::Archived => "archived",
    }
}

fn format_para_line(item: &ParaItem) -> String {
    let repos = if item.github_repos.is_empty() {
        String::new()
    } else {
        format!(" repos={}", item.github_repos.join(","))
    };
    format!(
        "[{}/{}] {} ({}){repos}  id={}",
        para_type_label(item.r#type),
        para_status_label(item.status),
        item.title,
        item.slug,
        item.id
    )
}

pub(crate) fn cmd_para_list(json_mode: bool) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.list_para() {
        Ok(items) => {
            if json_mode {
                print_json(&json!({ "items": items }))
            } else if items.is_empty() {
                println!("(no PARA items)");
                ExitCode::SUCCESS
            } else {
                for item in &items {
                    println!("{}", format_para_line(item));
                }
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_para_add(
    json_mode: bool,
    slug: &str,
    title: &str,
    kind: &str,
    repos: &[String],
) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    let body = json!({
        "slug": slug,
        "title": title,
        "type": kind,
        "githubRepos": repos,
    });
    match client.upsert_para(&body) {
        Ok(item) => {
            if json_mode {
                print_json(&json!({ "item": item }))
            } else {
                println!("saved PARA item: {} (id={})", item.title, item.id);
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_para_review(json_mode: bool, id: &str) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.review_para(id) {
        Ok(res) => {
            if json_mode {
                print_json(&res)
            } else {
                println!("reviewed PARA item {id}");
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_para_archive(json_mode: bool, id: &str) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.archive_para(id) {
        Ok(res) => {
            if json_mode {
                print_json(&res)
            } else {
                println!("archived PARA item {id}");
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_sleep_log(json_mode: bool, start: &str, end: &str, device: &str) -> ExitCode {
    let start_dt = match DateTime::parse_from_rfc3339(start.trim()) {
        Ok(dt) => dt,
        Err(err) => return emit_error(json_mode, format!("invalid --start RFC3339: {err}")),
    };
    let end_dt = match DateTime::parse_from_rfc3339(end.trim()) {
        Ok(dt) => dt,
        Err(err) => return emit_error(json_mode, format!("invalid --end RFC3339: {err}")),
    };
    if end_dt <= start_dt {
        return emit_error(json_mode, "--end must be after --start");
    }
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.log_sleep(device, start.trim(), end.trim(), "cli") {
        Ok(night) => {
            if json_mode {
                print_json(&json!({ "sleep": night }))
            } else {
                println!(
                    "logged sleep {}: {} ({} -> {})",
                    night.sleep_date,
                    format_minutes_hm(night.duration_minutes),
                    night.start_iso,
                    night.end_iso
                );
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_sleep_list(json_mode: bool) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.health_summary() {
        Ok(summary) => {
            if json_mode {
                print_json(&json!({
                    "targetSleepMinutes": summary.target_sleep_minutes,
                    "sleepNights": summary.sleep_nights,
                }))
            } else if summary.sleep_nights.is_empty() {
                println!("(no sleep nights)");
                ExitCode::SUCCESS
            } else {
                for night in &summary.sleep_nights {
                    println!(
                        "{}: {} / {}  ({} -> {}, source={})",
                        night.sleep_date,
                        format_minutes_hm(night.duration_minutes),
                        format_minutes_hm(summary.target_sleep_minutes),
                        night.start_iso,
                        night.end_iso,
                        night.source
                    );
                }
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_weight_log(json_mode: bool, kg: f64, at: Option<&str>, device: &str) -> ExitCode {
    if !kg.is_finite() || !(20.0..=400.0).contains(&kg) {
        return emit_error(json_mode, "weight kg must be a finite number in 20..=400");
    }
    let measured_at = match at {
        Some(raw) => {
            if let Err(err) = DateTime::parse_from_rfc3339(raw.trim()) {
                return emit_error(json_mode, format!("invalid --at RFC3339: {err}"));
            }
            raw.trim().to_string()
        }
        None => Utc::now().to_rfc3339(),
    };
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.log_weight(device, kg, &measured_at, "cli") {
        Ok(entry) => {
            if json_mode {
                print_json(&json!({ "weight": entry }))
            } else {
                println!(
                    "logged weight: {:.1} {} at {}",
                    entry.value_num, entry.unit, entry.measured_at
                );
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}

pub(crate) fn cmd_weight_list(json_mode: bool) -> ExitCode {
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
    match client.health_summary() {
        Ok(summary) => {
            if json_mode {
                print_json(&json!({ "weightHistory": summary.weight_history }))
            } else if summary.weight_history.is_empty() {
                println!("(no weight entries)");
                ExitCode::SUCCESS
            } else {
                for entry in &summary.weight_history {
                    println!(
                        "{}: {:.1} {} (source={})",
                        entry.measured_at, entry.value_num, entry.unit, entry.source
                    );
                }
                ExitCode::SUCCESS
            }
        }
        Err(err) => emit_error(json_mode, err),
    }
}
