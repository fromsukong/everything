use crate::middleware::auth::VerifiedToken;
use everything_domain::TokenScope;
use serde_json::{Value, json};

fn tool_def(name: &str, description: &str, input_schema: Value) -> Value {
    json!({ "name": name, "description": description, "inputSchema": input_schema })
}

pub fn visible_tools(token: &VerifiedToken) -> Vec<Value> {
    let mut tools = Vec::new();
    if token.has_scope(TokenScope::ReadPara) {
        tools.push(tool_def(
            "para_list",
            "List active PARA items.",
            json!({
                "type": "object",
                "properties": { "limit": { "type": "integer", "minimum": 1, "maximum": 250 } },
                "additionalProperties": false
            }),
        ));
    }
    if token.has_scope(TokenScope::ReadCalendar) {
        tools.push(tool_def(
            "calendar_list",
            "List calendar events (macro/micro).",
            json!({
                "type": "object",
                "properties": {
                    "view": { "type": "string", "enum": ["macro", "micro"] },
                    "from": { "type": "string" },
                    "to": { "type": "string" },
                    "limit": { "type": "integer", "minimum": 1, "maximum": 500 }
                },
                "additionalProperties": false
            }),
        ));
    }
    if token.has_scope(TokenScope::ReadTasks) {
        tools.push(tool_def(
            "task_list",
            "List non-archived tasks ordered by priority and due date.",
            json!({
                "type": "object",
                "properties": { "limit": { "type": "integer", "minimum": 1, "maximum": 200 } },
                "additionalProperties": false
            }),
        ));
    }
    if token.has_scope(TokenScope::WriteTasks) {
        tools.push(tool_def(
            "task_create",
            "Create a new task in the inbox.",
            json!({
                "type": "object", "required": ["title"],
                "properties": {
                    "title": { "type": "string", "minLength": 1, "maxLength": 300 },
                    "notes": { "type": "string" },
                    "priority": { "type": "integer", "minimum": 1, "maximum": 4 },
                    "estimateMinutes": { "type": "integer", "minimum": 1 },
                    "paraItemId": { "type": "string" },
                    "dueDate": { "type": "string" }
                },
                "additionalProperties": false
            }),
        ));
    }
    if token.has_scope(TokenScope::IngestDevice) {
        tools.push(tool_def(
            "ingest_batch",
            "Ingest idempotent batched device telemetry.",
            json!({
                "type": "object", "required": ["events"],
                "properties": {
                    "events": {
                        "type": "array", "minItems": 1, "maxItems": 500,
                        "items": {
                            "type": "object",
                            "required": ["idempotencyKey", "deviceId", "kind", "occurredAt", "payload"],
                            "properties": {
                                "idempotencyKey": { "type": "string", "minLength": 8, "maxLength": 200 },
                                "deviceId": { "type": "string", "minLength": 1, "maxLength": 128 },
                                "kind": { "type": "string" },
                                "occurredAt": { "type": "string" },
                                "payload": { "type": "object" }
                            }
                        }
                    }
                },
                "additionalProperties": false
            }),
        ));
    }
    tools
}
