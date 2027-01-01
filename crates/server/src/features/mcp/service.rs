use crate::error::AppError;
use crate::features::mcp::dispatch::run_extra_tool;
use crate::features::mcp::tools::visible_tools;
use crate::features::tasks::service::CreateTaskInput;
use crate::features::{calendar, ingest, para, tasks};
use crate::middleware::auth::VerifiedToken;
use crate::state::AppState;
use everything_domain::{CalendarView, IngestBatchRequest, TokenScope};
use serde_json::{Value, json};

#[derive(Debug)]
pub enum RpcOutcome {
    Notification,
    Response(Value),
}

pub async fn handle_rpc(state: &AppState, token: &VerifiedToken, body: &Value) -> RpcOutcome {
    let id = body.get("id").cloned().unwrap_or(Value::Null);
    let method = body.get("method").and_then(Value::as_str).unwrap_or("");
    match method {
        "initialize" => RpcOutcome::Response(json!({
            "jsonrpc": "2.0", "id": id,
            "result": {
                "protocolVersion": "2024-11-05",
                "capabilities": { "tools": {} },
                "serverInfo": { "name": "everything-mcp", "version": env!("CARGO_PKG_VERSION") }
            }
        })),
        "notifications/initialized" => RpcOutcome::Notification,
        "tools/list" => RpcOutcome::Response(json!({
            "jsonrpc": "2.0", "id": id, "result": { "tools": visible_tools(token) }
        })),
        "tools/call" => RpcOutcome::Response(dispatch_tool(state, token, &id, body).await),
        _ => RpcOutcome::Response(rpc_error(&id, -32601, "Unknown method")),
    }
}

fn rpc_error(id: &Value, code: i64, message: &str) -> Value {
    json!({ "jsonrpc": "2.0", "id": id, "error": { "code": code, "message": message } })
}

fn opt_str(args: &Value, key: &str) -> Option<String> {
    args.get(key).and_then(Value::as_str).map(ToOwned::to_owned)
}

async fn run_tool(
    state: &AppState,
    token: &VerifiedToken,
    name: &str,
    args: Value,
) -> Result<Value, (i64, String)> {
    let map_app = |err: AppError| (0, err.public_message());
    match name {
        "para_list" => {
            token
                .require_scope(TokenScope::ReadPara, "read:para")
                .map_err(map_app)?;
            let limit = args.get("limit").and_then(Value::as_i64).unwrap_or(100);
            para::service::list_items(state, limit)
                .await
                .map(|v| json!(v))
                .map_err(map_app)
        }
        "calendar_list" => {
            let view = match args.get("view") {
                None | Some(Value::Null) => CalendarView::Macro,
                Some(Value::String(s)) if s == "macro" => CalendarView::Macro,
                Some(Value::String(s)) if s == "micro" => CalendarView::Micro,
                Some(_) => {
                    return Err((
                        -32602,
                        "Invalid params: view must be 'macro' or 'micro'".to_string(),
                    ));
                }
            };
            token
                .require_scope(TokenScope::ReadCalendar, "read:calendar")
                .map_err(map_app)?;
            let limit = args.get("limit").and_then(Value::as_i64).unwrap_or(200);
            calendar::service::get_events(
                state,
                view,
                opt_str(&args, "from"),
                opt_str(&args, "to"),
                limit,
            )
            .await
            .map(|events| json!({ "view": view, "events": events }))
            .map_err(map_app)
        }
        "task_list" => {
            token
                .require_scope(TokenScope::ReadTasks, "read:tasks")
                .map_err(map_app)?;
            let limit = args.get("limit").and_then(Value::as_i64).unwrap_or(100);
            tasks::service::list_tasks(state, limit)
                .await
                .map(|v| json!(v))
                .map_err(map_app)
        }
        "task_create" => {
            token
                .require_scope(TokenScope::WriteTasks, "write:tasks")
                .map_err(map_app)?;
            let title = opt_str(&args, "title")
                .ok_or_else(|| (-32602, "Invalid params: title is required".to_string()))?;
            let input = CreateTaskInput {
                title,
                notes: opt_str(&args, "notes"),
                priority: args.get("priority").and_then(Value::as_i64).unwrap_or(3),
                estimate_minutes: args.get("estimateMinutes").and_then(Value::as_i64),
                para_item_id: opt_str(&args, "paraItemId"),
                due_date: opt_str(&args, "dueDate"),
            };
            tasks::service::create_task(state, input)
                .await
                .map(|v| json!(v))
                .map_err(map_app)
        }
        "ingest_batch" => {
            token
                .require_scope(TokenScope::IngestDevice, "ingest:device")
                .map_err(map_app)?;
            let req: IngestBatchRequest = serde_json::from_value(args).map_err(|_| {
                (
                    -32602,
                    "Invalid params: invalid ingest batch payload".to_string(),
                )
            })?;
            ingest::service::ingest_batch(state, token, &req)
                .await
                .map(|v| json!(v))
                .map_err(map_app)
        }
        _ => run_extra_tool(state, token, name, args).await,
    }
}

async fn dispatch_tool(state: &AppState, token: &VerifiedToken, id: &Value, body: &Value) -> Value {
    let name = body
        .pointer("/params/name")
        .and_then(Value::as_str)
        .unwrap_or("");
    let args = body
        .pointer("/params/arguments")
        .cloned()
        .unwrap_or_else(|| json!({}));
    match run_tool(state, token, name, args).await {
        Ok(value) => json!({
            "jsonrpc": "2.0", "id": id,
            "result": { "content": [{ "type": "text", "text": value.to_string() }] }
        }),
        Err((-32602, msg)) => rpc_error(id, -32602, &msg),
        Err((_, msg)) => json!({
            "jsonrpc": "2.0", "id": id,
            "result": { "content": [{ "type": "text", "text": msg }], "isError": true }
        }),
    }
}
