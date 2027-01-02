use crate::error::AppError;
use crate::features::health::service::{LogSleepInput, LogWeightInput};
use crate::features::para::service::UpsertParaInput;
use crate::features::tasks::service::PatchTaskInput;
use crate::features::{health, para, tasks, today};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use everything_domain::{ParaStatus, ParaType, TaskStatus, TokenScope};
use serde::de::DeserializeOwned;
use serde_json::{Value, json};

fn map_app(err: AppError) -> (i64, String) {
    (0, err.public_message())
}

fn opt_str(args: &Value, key: &str) -> Option<String> {
    args.get(key).and_then(Value::as_str).map(ToOwned::to_owned)
}

fn req_str(args: &Value, key: &str) -> Result<String, (i64, String)> {
    opt_str(args, key).ok_or_else(|| (-32602, format!("Invalid params: {key} is required")))
}

fn opt_enum<T: DeserializeOwned>(args: &Value, key: &str) -> Result<Option<T>, (i64, String)> {
    match args.get(key) {
        None | Some(Value::Null) => Ok(None),
        Some(v) => serde_json::from_value(v.clone())
            .map(Some)
            .map_err(|_| (-32602, format!("Invalid params: invalid {key}"))),
    }
}

fn opt_nullable_str(args: &Value, key: &str) -> Result<Option<Option<String>>, (i64, String)> {
    match args.get(key) {
        None => Ok(None),
        Some(Value::Null) => Ok(Some(None)),
        Some(Value::String(s)) => Ok(Some(Some(s.clone()))),
        Some(_) => Err((
            -32602,
            format!("Invalid params: {key} must be string or null"),
        )),
    }
}

fn opt_nullable_i64(args: &Value, key: &str) -> Result<Option<Option<i64>>, (i64, String)> {
    match args.get(key) {
        None => Ok(None),
        Some(Value::Null) => Ok(Some(None)),
        Some(Value::Number(n)) => n.as_i64().map(|v| Some(Some(v))).ok_or_else(|| {
            (
                -32602,
                format!("Invalid params: {key} must be integer or null"),
            )
        }),
        Some(_) => Err((
            -32602,
            format!("Invalid params: {key} must be integer or null"),
        )),
    }
}

pub async fn run_extra_tool(
    state: &AppState,
    token: &VerifiedToken,
    name: &str,
    args: Value,
) -> Result<Value, (i64, String)> {
    match name {
        "today_summary" => {
            let summary = today::service::build_today(state, token)
                .await
                .map_err(map_app)?;
            serde_json::to_value(summary)
                .map_err(|err| (0, format!("serialize today summary failed: {err}")))
        }
        "task_update" => {
            token
                .require_scope(TokenScope::WriteTasks, "write:tasks")
                .map_err(map_app)?;
            let id = req_str(&args, "id")?;
            let expected_rev =
                args.get("expectedRev")
                    .and_then(Value::as_i64)
                    .ok_or_else(|| {
                        (
                            -32602,
                            "Invalid params: expectedRev is required".to_string(),
                        )
                    })?;
            let input = PatchTaskInput {
                expected_rev,
                title: opt_str(&args, "title"),
                notes: opt_nullable_str(&args, "notes")?,
                status: opt_enum::<TaskStatus>(&args, "status")?,
                priority: args.get("priority").and_then(Value::as_i64),
                estimate_minutes: opt_nullable_i64(&args, "estimateMinutes")?,
                para_item_id: opt_nullable_str(&args, "paraItemId")?,
                due_date: opt_nullable_str(&args, "dueDate")?,
                planned_date: None,
                planned_time: None,
                notify: None,
                repeat: None,
            };
            tasks::service::patch_task(state, &id, input)
                .await
                .map(|v| json!(v))
                .map_err(map_app)
        }
        "para_upsert" => {
            token
                .require_scope(TokenScope::WritePara, "write:para")
                .map_err(map_app)?;
            let slug = req_str(&args, "slug")?;
            let title = req_str(&args, "title")?;
            let kind = opt_enum::<ParaType>(&args, "type")?
                .ok_or_else(|| (-32602, "Invalid params: type is required".to_string()))?;
            let github_repos = match args.get("githubRepos") {
                None | Some(Value::Null) => None,
                Some(v) => Some(
                    serde_json::from_value::<Vec<String>>(v.clone())
                        .map_err(|_| (-32602, "Invalid params: invalid githubRepos".to_string()))?,
                ),
            };
            let (item, created) = para::service::upsert_item(
                state,
                UpsertParaInput {
                    id: opt_str(&args, "id"),
                    slug,
                    title,
                    r#type: kind,
                    status: opt_enum::<ParaStatus>(&args, "status")?,
                    parent_id: opt_str(&args, "parentId"),
                    role: opt_str(&args, "role"),
                    drive_folder_id: opt_str(&args, "driveFolderId"),
                    github_repos,
                    obsidian_path: opt_str(&args, "obsidianPath"),
                    review_cadence_days: args.get("reviewCadenceDays").and_then(Value::as_i64),
                    last_activity_at: opt_str(&args, "lastActivityAt"),
                    start_date: opt_nullable_str(&args, "startDate")?,
                    target_date: opt_nullable_str(&args, "targetDate")?,
                    color: None,
                },
            )
            .await
            .map_err(map_app)?;
            Ok(json!({ "item": item, "created": created }))
        }
        "health_sleep_log" => {
            let start_iso = req_str(&args, "startIso")?;
            let end_iso = req_str(&args, "endIso")?;
            let (sleep_night, created) = health::service::log_sleep(
                state,
                token,
                LogSleepInput {
                    device_id: opt_str(&args, "deviceId"),
                    external_id: opt_str(&args, "externalId"),
                    start_iso,
                    end_iso,
                    awake_minutes: args.get("awakeMinutes").and_then(Value::as_i64),
                    deep_minutes: args.get("deepMinutes").and_then(Value::as_i64),
                    rem_minutes: args.get("remMinutes").and_then(Value::as_i64),
                    source: opt_str(&args, "source"),
                },
            )
            .await
            .map_err(map_app)?;
            Ok(json!({ "sleepNight": sleep_night, "created": created }))
        }
        "health_weight_log" => {
            let value_num = args
                .get("valueNum")
                .or_else(|| args.get("weightKg"))
                .and_then(Value::as_f64)
                .ok_or_else(|| (-32602, "Invalid params: valueNum is required".to_string()))?;
            let (metric, created) = health::service::log_weight(
                state,
                token,
                LogWeightInput {
                    device_id: opt_str(&args, "deviceId"),
                    external_id: opt_str(&args, "externalId"),
                    value_num,
                    unit: opt_str(&args, "unit"),
                    measured_at: opt_str(&args, "measuredAt"),
                    source: opt_str(&args, "source"),
                },
            )
            .await
            .map_err(map_app)?;
            Ok(json!({ "metric": metric, "created": created }))
        }
        _ => Err((0, format!("unknown tool: {name}"))),
    }
}
