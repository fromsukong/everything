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
    if token.has_scope(TokenScope::WritePara) {
        tools.push(tool_def(
            "para_upsert",
            "Create or update a PARA item while preserving omitted metadata fields.",
            json!({
                "type": "object", "required": ["slug", "title", "type"],
                "properties": {
                    "id": { "type": "string" },
                    "slug": { "type": "string", "minLength": 1, "maxLength": 120 },
                    "title": { "type": "string", "minLength": 1, "maxLength": 200 },
                    "type": { "type": "string", "enum": ["project", "area", "resource", "archive"] },
                    "status": { "type": "string", "enum": ["active", "paused", "done", "archived"] },
                    "parentId": { "type": "string" },
                    "role": { "type": "string" },
                    "driveFolderId": { "type": "string" },
                    "githubRepos": { "type": "array", "items": { "type": "string" } },
                    "obsidianPath": { "type": "string" },
                    "reviewCadenceDays": { "type": "integer", "minimum": 1, "maximum": 3650 },
                    "lastActivityAt": { "type": "string" }
                },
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
        tools.push(tool_def(
            "today_summary",
            "Return today's Asia/Bangkok summary with scope-gated PARA and health fields.",
            json!({ "type": "object", "properties": {}, "additionalProperties": false }),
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
        tools.push(tool_def(
            "task_update",
            "Patch an existing task with optimistic concurrency (expectedRev).",
            json!({
                "type": "object", "required": ["id", "expectedRev"],
                "properties": {
                    "id": { "type": "string" },
                    "expectedRev": { "type": "integer", "minimum": 0 },
                    "title": { "type": "string", "minLength": 1, "maxLength": 300 },
                    "notes": { "type": ["string", "null"] },
                    "status": { "type": "string", "enum": ["inbox", "todo", "doing", "done", "archived"] },
                    "priority": { "type": "integer", "minimum": 1, "maximum": 4 },
                    "estimateMinutes": { "type": ["integer", "null"], "minimum": 1 },
                    "paraItemId": { "type": ["string", "null"] },
                    "dueDate": { "type": ["string", "null"] }
                },
                "additionalProperties": false
            }),
        ));
    }
    if token.has_scope(TokenScope::WriteHealth) || token.has_scope(TokenScope::IngestDevice) {
        tools.push(tool_def(
            "health_sleep_log",
            "Log or replace a sleep night bucketed by Asia/Bangkok wake date.",
            json!({
                "type": "object", "required": ["startIso", "endIso"],
                "properties": {
                    "deviceId": { "type": "string", "minLength": 1, "maxLength": 128 },
                    "startIso": { "type": "string" },
                    "endIso": { "type": "string" },
                    "deepMinutes": { "type": "integer", "minimum": 0 },
                    "remMinutes": { "type": "integer", "minimum": 0 },
                    "source": { "type": "string", "minLength": 1, "maxLength": 64 }
                },
                "additionalProperties": false
            }),
        ));
        tools.push(tool_def(
            "health_weight_log",
            "Log or replace a body weight measurement (kg).",
            json!({
                "type": "object", "required": ["valueNum"],
                "properties": {
                    "deviceId": { "type": "string", "minLength": 1, "maxLength": 128 },
                    "valueNum": { "type": "number", "exclusiveMinimum": 0, "maximum": 500 },
                    "unit": { "type": "string", "minLength": 1, "maxLength": 16 },
                    "measuredAt": { "type": "string" },
                    "source": { "type": "string", "minLength": 1, "maxLength": 64 }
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
