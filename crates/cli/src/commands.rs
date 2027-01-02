use chrono::{DateTime, NaiveDate, Utc};
use everything_client::{
    EverythingClient, default_config_path, load_partial_config, redact_token, save_config_token,
    save_config_url,
};
use everything_domain::{
    ParaItem, ParaStatus, ParaType, Task, TaskStatus, parse_hex_color, parse_iso_date,
};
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
    let tasks = if statuses.is_empty() {
        client.list_tasks(None, para_item_id, limit)
    } else {
        let joined = statuses.join(",");
        client.list_tasks(Some(joined.as_str()), para_item_id, limit)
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
    client
        .get_task(id)
        .map(|t| t.rev)
        .map_err(|err| format!("failed to look up task `{id}`: {err}"))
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

fn format_para_period(start: Option<&str>, target: Option<&str>) -> String {
    match (start, target) {
        (Some(s), Some(t)) => format!(" period={s}..{t}"),
        (Some(s), None) => format!(" period={s}.."),
        (None, Some(t)) => format!(" period=..{t}"),
        (None, None) => String::new(),
    }
}

fn format_para_line(item: &ParaItem) -> String {
    let repos = if item.github_repos.is_empty() {
        String::new()
    } else {
        format!(" repos={}", item.github_repos.join(","))
    };
    let period = format_para_period(item.start_date.as_deref(), item.target_date.as_deref());
    format!(
        "[{}/{}] {} ({}){repos}{period}  id={}",
        para_type_label(item.r#type),
        para_status_label(item.status),
        item.title,
        item.slug,
        item.id
    )
}

#[allow(clippy::too_many_arguments)]
fn build_para_upsert_body(
    slug: &str,
    title: &str,
    kind: &str,
    repos: &[String],
    start: Option<&str>,
    target: Option<&str>,
    clear_period: bool,
    color: Option<&str>,
    clear_color: bool,
) -> Result<Value, String> {
    if clear_period && (start.is_some() || target.is_some()) {
        return Err("--clear-period cannot be combined with --start or --target".to_string());
    }
    if clear_color && color.is_some() {
        return Err("--clear-color cannot be combined with --color".to_string());
    }
    let mut body = json!({
        "slug": slug,
        "title": title,
        "type": kind,
    });
    let Some(obj) = body.as_object_mut() else {
        return Err("failed to build PARA request body".to_string());
    };
    if !repos.is_empty() {
        obj.insert("githubRepos".to_string(), json!(repos));
    }
    if clear_period {
        obj.insert("startDate".to_string(), Value::Null);
        obj.insert("targetDate".to_string(), Value::Null);
    } else {
        let parsed_start = start
            .map(|raw| parse_iso_date(raw).map_err(|msg| format!("invalid --start: {msg}")))
            .transpose()?
            .map(|d| d.format("%Y-%m-%d").to_string());
        let parsed_target = target
            .map(|raw| parse_iso_date(raw).map_err(|msg| format!("invalid --target: {msg}")))
            .transpose()?
            .map(|d| d.format("%Y-%m-%d").to_string());
        if let (Some(s), Some(t)) = (parsed_start.as_deref(), parsed_target.as_deref())
            && t < s
        {
            return Err("--target must be on or after --start".to_string());
        }
        if let Some(s) = parsed_start {
            obj.insert("startDate".to_string(), json!(s));
        }
        if let Some(t) = parsed_target {
            obj.insert("targetDate".to_string(), json!(t));
        }
    }
    if clear_color {
        obj.insert("color".to_string(), Value::Null);
    } else if let Some(raw_color) = color {
        let normalized =
            parse_hex_color(raw_color).map_err(|msg| format!("invalid --color: {msg}"))?;
        obj.insert("color".to_string(), json!(normalized));
    }
    Ok(body)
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

#[allow(clippy::too_many_arguments)]
pub(crate) fn cmd_para_add(
    json_mode: bool,
    slug: &str,
    title: &str,
    kind: &str,
    repos: &[String],
    start: Option<&str>,
    target: Option<&str>,
    clear_period: bool,
    color: Option<&str>,
    clear_color: bool,
) -> ExitCode {
    let body = match build_para_upsert_body(
        slug,
        title,
        kind,
        repos,
        start,
        target,
        clear_period,
        color,
        clear_color,
    ) {
        Ok(val) => val,
        Err(err) => return emit_error(json_mode, err),
    };
    let Ok(client) = connect(json_mode) else {
        return ExitCode::FAILURE;
    };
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

#[cfg(test)]
mod tests {
    use super::*;

    fn sample_para(start: Option<&str>, target: Option<&str>) -> ParaItem {
        ParaItem {
            id: "proj-demo".to_string(),
            slug: "demo".to_string(),
            title: "Demo".to_string(),
            r#type: ParaType::Project,
            status: ParaStatus::Active,
            parent_id: None,
            role: None,
            drive_folder_id: None,
            github_repos: vec![],
            obsidian_path: None,
            review_cadence_days: 7,
            last_activity_at: None,
            original_type: None,
            last_reviewed_at: None,
            start_date: start.map(str::to_string),
            target_date: target.map(str::to_string),
            created_at: None,
            updated_at: "2027-01-01T00:00:00Z".to_string(),
            color: None,
            has_image: false,
            image_updated_at: None,
        }
    }

    #[test]
    fn format_para_line_shows_period_only_when_set() {
        assert_eq!(
            format_para_line(&sample_para(None, None)),
            "[project/active] Demo (demo)  id=proj-demo"
        );
        assert_eq!(
            format_para_line(&sample_para(Some("2027-01-01"), Some("2027-03-31"))),
            "[project/active] Demo (demo) period=2027-01-01..2027-03-31  id=proj-demo"
        );
        assert_eq!(
            format_para_line(&sample_para(Some("2027-01-01"), None)),
            "[project/active] Demo (demo) period=2027-01-01..  id=proj-demo"
        );
        assert_eq!(
            format_para_line(&sample_para(None, Some("2027-03-31"))),
            "[project/active] Demo (demo) period=..2027-03-31  id=proj-demo"
        );
    }

    #[test]
    fn build_para_upsert_body_handles_set_keep_clear_and_validation() -> Result<(), String> {
        let kept = build_para_upsert_body(
            "demo",
            "Demo",
            "project",
            &[],
            None,
            None,
            false,
            None,
            false,
        )?;
        assert!(kept.get("startDate").is_none());
        assert!(kept.get("targetDate").is_none());
        assert!(kept.get("color").is_none());

        let set_both = build_para_upsert_body(
            "demo",
            "Demo",
            "project",
            &[],
            Some("2027-01-01"),
            Some("2027-02-01"),
            false,
            Some("#1a2b3c"),
            false,
        )?;
        assert_eq!(set_both["startDate"], "2027-01-01");
        assert_eq!(set_both["targetDate"], "2027-02-01");
        assert_eq!(set_both["color"], "#1A2B3C");

        let set_one = build_para_upsert_body(
            "demo",
            "Demo",
            "project",
            &[],
            Some("2027-01-01"),
            None,
            false,
            None,
            false,
        )?;
        assert_eq!(set_one["startDate"], "2027-01-01");
        assert!(set_one.get("targetDate").is_none());

        let cleared =
            build_para_upsert_body("demo", "Demo", "project", &[], None, None, true, None, true)?;
        assert!(cleared["startDate"].is_null());
        assert!(cleared["targetDate"].is_null());
        assert!(cleared["color"].is_null());
        assert!(
            cleared
                .as_object()
                .is_some_and(|m| m.contains_key("startDate"))
        );
        assert!(
            cleared
                .as_object()
                .is_some_and(|m| m.contains_key("targetDate"))
        );
        assert!(cleared.as_object().is_some_and(|m| m.contains_key("color")));

        assert!(
            build_para_upsert_body(
                "demo",
                "Demo",
                "project",
                &[],
                Some("bad"),
                None,
                false,
                None,
                false
            )
            .is_err()
        );
        assert!(
            build_para_upsert_body(
                "demo",
                "Demo",
                "project",
                &[],
                Some("2027-03-01"),
                Some("2027-02-01"),
                false,
                None,
                false
            )
            .is_err()
        );
        assert!(
            build_para_upsert_body(
                "demo",
                "Demo",
                "project",
                &[],
                Some("2027-01-01"),
                None,
                true,
                None,
                false
            )
            .is_err()
        );
        assert!(
            build_para_upsert_body(
                "demo",
                "Demo",
                "project",
                &[],
                None,
                None,
                false,
                Some("red"),
                false
            )
            .is_err()
        );
        assert!(
            build_para_upsert_body(
                "demo",
                "Demo",
                "project",
                &[],
                None,
                None,
                false,
                Some("#112233"),
                true
            )
            .is_err()
        );
        Ok(())
    }
}
