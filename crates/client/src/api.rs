use crate::activity::{ActivityBatch, ActivityBatchResult, ActivityEvent};
use crate::config::{ClientConfig, ConfigError, load_config, validate_base_url};
use everything_domain::{
    BodyMetric, CareerPay, CareerRole, CareerView, ExternalTaskUpsert, Goal, HabitProgress,
    HealthSummary, ParaItem, ProfileView, SleepNight, Task,
};
use serde::de::DeserializeOwned;
use serde_json::{Map, Value, json};
use std::fmt;
use std::time::Duration;

const HTTP_TIMEOUT: Duration = Duration::from_secs(10);
const MAX_ERROR_BODY_CHARS: usize = 240;

#[derive(Debug, thiserror::Error)]
pub enum ApiError {
    #[error(transparent)]
    Config(#[from] ConfigError),
    #[error("HTTP {status}: {message}")]
    Http { status: u16, message: String },
    #[error("request failed: {0}")]
    Transport(String),
    #[error("invalid JSON response: {0}")]
    Json(#[from] serde_json::Error),
    #[error("response I/O error: {0}")]
    Io(#[from] std::io::Error),
    #[error("unexpected response shape: {0}")]
    UnexpectedResponse(String),
}

#[derive(Clone)]
pub struct EverythingClient {
    agent: ureq::Agent,
    config: ClientConfig,
}

impl fmt::Debug for EverythingClient {
    fn fmt(&self, f: &mut fmt::Formatter<'_>) -> fmt::Result {
        f.debug_struct("EverythingClient")
            .field("config", &self.config)
            .finish_non_exhaustive()
    }
}

impl EverythingClient {
    pub fn new(config: ClientConfig) -> Self {
        let agent = ureq::AgentBuilder::new().timeout(HTTP_TIMEOUT).build();
        Self { agent, config }
    }

    pub fn from_config() -> Result<Self, ApiError> {
        Ok(Self::new(load_config()?))
    }

    pub fn config(&self) -> &ClientConfig {
        &self.config
    }

    pub fn health(&self) -> Result<Value, ApiError> {
        self.get_value("/health", &[], false)
    }

    pub fn today(&self) -> Result<Value, ApiError> {
        self.get_value("/v1/today", &[], true)
    }

    pub fn list_tasks(
        &self,
        status: Option<&str>,
        para_item_id: Option<&str>,
        limit: u32,
    ) -> Result<Vec<Task>, ApiError> {
        let limit_str = limit.clamp(1, 200).to_string();
        let mut query = vec![("limit", limit_str.as_str())];
        if let Some(status) = status.filter(|s| !s.trim().is_empty()) {
            query.push(("status", status));
        }
        if let Some(para_id) = para_item_id.filter(|s| !s.trim().is_empty()) {
            query.push(("paraItemId", para_id));
        }
        let val = self.get_value("/v1/tasks", &query, true)?;
        decode_required_field(val, "tasks")
    }

    pub fn get_task(&self, id: &str) -> Result<Task, ApiError> {
        let path = format!("/v1/tasks/{}", encode_path_segment(id));
        let val = self.get_value(&path, &[], true)?;
        decode_required_field(val, "task")
    }

    #[allow(clippy::too_many_arguments)]
    pub fn create_task(
        &self,
        title: &str,
        status: Option<&str>,
        priority: i64,
        para_item_id: Option<&str>,
        due_date: Option<&str>,
        notes: Option<&str>,
        external_source: Option<&str>,
        external_id: Option<&str>,
        external_url: Option<&str>,
    ) -> Result<Task, ApiError> {
        let mut body = Map::new();
        body.insert("title".to_string(), json!(title));
        body.insert("priority".to_string(), json!(priority));
        insert_opt_str(&mut body, "status", status);
        insert_opt_str(&mut body, "paraItemId", para_item_id);
        insert_opt_str(&mut body, "dueDate", due_date);
        insert_opt_str(&mut body, "notes", notes);
        insert_opt_str(&mut body, "externalSource", external_source);
        insert_opt_str(&mut body, "externalId", external_id);
        insert_opt_str(&mut body, "externalUrl", external_url);
        let val = self.post_value("/v1/tasks", &Value::Object(body), true)?;
        decode_required_field(val, "task")
    }

    pub fn complete_task(&self, id: &str, expected_rev: i64) -> Result<Value, ApiError> {
        let path = format!("/v1/tasks/{}/complete", encode_path_segment(id));
        self.post_value(&path, &json!({ "expectedRev": expected_rev }), true)
    }

    pub fn reopen_task(&self, id: &str, expected_rev: i64) -> Result<Value, ApiError> {
        let path = format!("/v1/tasks/{}/reopen", encode_path_segment(id));
        self.post_value(&path, &json!({ "expectedRev": expected_rev }), true)
    }

    pub fn sync_external_tasks(&self, tasks: &[ExternalTaskUpsert]) -> Result<Value, ApiError> {
        let body = json!({ "tasks": tasks });
        self.post_value("/v1/tasks/sync-external", &body, true)
    }

    pub fn list_para(&self) -> Result<Vec<ParaItem>, ApiError> {
        let val = self.get_value("/v1/para", &[], true)?;
        decode_required_field(val, "items")
    }

    pub fn upsert_para(&self, body: &Value) -> Result<ParaItem, ApiError> {
        let val = self.post_value("/v1/para", body, true)?;
        decode_required_field(val, "item")
    }

    pub fn review_para(&self, id: &str) -> Result<Value, ApiError> {
        let path = format!("/v1/para/{}/review", encode_path_segment(id));
        self.post_value(&path, &json!({}), true)
    }

    pub fn archive_para(&self, id: &str) -> Result<Value, ApiError> {
        let path = format!("/v1/para/{}/archive", encode_path_segment(id));
        self.post_value(&path, &json!({}), true)
    }

    pub fn health_summary(&self) -> Result<HealthSummary, ApiError> {
        let val = self.get_value("/v1/health/summary", &[], true)?;
        decode_wrapped_or_root(val, &["summary", "health"])
    }

    pub fn log_sleep(
        &self,
        device_id: &str,
        start_iso: &str,
        end_iso: &str,
        source: &str,
    ) -> Result<SleepNight, ApiError> {
        let body = json!({
            "deviceId": device_id,
            "startIso": start_iso,
            "endIso": end_iso,
            "source": source,
        });
        let val = self.post_value("/v1/health/sleep", &body, true)?;
        decode_wrapped_or_root(val, &["sleep", "sleepNight"])
    }

    pub fn log_weight(
        &self,
        device_id: &str,
        value_num: f64,
        measured_at: &str,
        source: &str,
    ) -> Result<BodyMetric, ApiError> {
        let body = json!({
            "deviceId": device_id,
            "metric": "weight",
            "valueNum": value_num,
            "unit": "kg",
            "measuredAt": measured_at,
            "source": source,
        });
        let val = self.post_value("/v1/health/weight", &body, true)?;
        decode_wrapped_or_root(val, &["metric", "weight", "bodyMetric"])
    }

    /// Uploads one batch; size it with [`crate::activity_batch_len`].
    pub fn post_activity_batch(
        &self,
        device_id: &str,
        events: &[ActivityEvent],
    ) -> Result<ActivityBatchResult, ApiError> {
        let body = serde_json::to_value(ActivityBatch { device_id, events })?;
        let val = self.post_value("/v1/activity/batch", &body, true)?;
        Ok(serde_json::from_value(val)?)
    }

    pub fn list_goals(&self) -> Result<Vec<Goal>, ApiError> {
        let val = self.get_value("/v1/goals", &[], true)?;
        decode_required_field(val, "goals")
    }

    pub fn put_goal(&self, id: &str, body: &Value) -> Result<Goal, ApiError> {
        let path = format!("/v1/goals/{}", encode_path_segment(id));
        let val = self.put_value(&path, body, true)?;
        decode_required_field(val, "goal")
    }

    pub fn list_habits(&self, days: Option<u32>) -> Result<Vec<HabitProgress>, ApiError> {
        let days_str = days.map(|d| d.to_string());
        let mut query = Vec::new();
        if let Some(d) = days_str.as_deref() {
            query.push(("days", d));
        }
        let val = self.get_value("/v1/habits", &query, true)?;
        decode_required_field(val, "habits")
    }

    pub fn put_habit(&self, id: &str, body: &Value) -> Result<HabitProgress, ApiError> {
        let path = format!("/v1/habits/{}", encode_path_segment(id));
        let val = self.put_value(&path, body, true)?;
        decode_required_field(val, "habit")
    }

    pub fn get_career(&self) -> Result<CareerView, ApiError> {
        let val = self.get_value("/v1/career", &[], true)?;
        Ok(serde_json::from_value(val)?)
    }

    pub fn put_career_role(&self, id: &str, body: &Value) -> Result<CareerRole, ApiError> {
        let path = format!("/v1/career/roles/{}", encode_path_segment(id));
        let val = self.put_value(&path, body, true)?;
        decode_required_field(val, "role")
    }

    pub fn delete_career_role(&self, id: &str) -> Result<(), ApiError> {
        let path = format!("/v1/career/roles/{}", encode_path_segment(id));
        self.delete_value(&path, true)?;
        Ok(())
    }

    pub fn put_career_pay(
        &self,
        role_id: &str,
        id: &str,
        body: &Value,
    ) -> Result<CareerPay, ApiError> {
        let path = format!(
            "/v1/career/roles/{}/pay/{}",
            encode_path_segment(role_id),
            encode_path_segment(id)
        );
        let val = self.put_value(&path, body, true)?;
        decode_required_field(val, "pay")
    }

    pub fn delete_career_pay(&self, role_id: &str, id: &str) -> Result<(), ApiError> {
        let path = format!(
            "/v1/career/roles/{}/pay/{}",
            encode_path_segment(role_id),
            encode_path_segment(id)
        );
        self.delete_value(&path, true)?;
        Ok(())
    }

    pub fn get_profile(&self) -> Result<ProfileView, ApiError> {
        let val = self.get_value("/v1/profile", &[], true)?;
        Ok(serde_json::from_value(val)?)
    }

    pub fn set_birth_date(&self, birth_date: Option<&str>) -> Result<ProfileView, ApiError> {
        let val = self.put_value("/v1/profile", &json!({ "birthDate": birth_date }), true)?;
        Ok(serde_json::from_value(val)?)
    }

    fn url(&self, path: &str) -> Result<String, ApiError> {
        let base = validate_base_url(&self.config.base_url)?;
        Ok(format!("{base}{path}"))
    }

    fn apply_headers(&self, req: ureq::Request, auth: bool) -> ureq::Request {
        let req = req.set("Accept", "application/json");
        if auth {
            req.set("Authorization", &format!("Bearer {}", self.config.token))
        } else {
            req
        }
    }

    fn get_value(&self, path: &str, query: &[(&str, &str)], auth: bool) -> Result<Value, ApiError> {
        let mut req = self.apply_headers(self.agent.get(&self.url(path)?), auth);
        for (key, value) in query {
            req = req.query(key, value);
        }
        decode_response(req.call())
    }

    fn post_value(&self, path: &str, body: &Value, auth: bool) -> Result<Value, ApiError> {
        let req = self.apply_headers(self.agent.post(&self.url(path)?), auth);
        decode_response(req.send_json(body))
    }

    fn put_value(&self, path: &str, body: &Value, auth: bool) -> Result<Value, ApiError> {
        let req = self.apply_headers(self.agent.put(&self.url(path)?), auth);
        decode_response(req.send_json(body))
    }

    fn delete_value(&self, path: &str, auth: bool) -> Result<Value, ApiError> {
        let req = self.apply_headers(self.agent.delete(&self.url(path)?), auth);
        decode_response(req.call())
    }
}

fn insert_opt_str(map: &mut Map<String, Value>, key: &str, value: Option<&str>) {
    if let Some(val) = value {
        map.insert(key.to_string(), json!(val));
    }
}

fn decode_required_field<T: DeserializeOwned>(value: Value, field: &str) -> Result<T, ApiError> {
    let Value::Object(mut map) = value else {
        return Err(ApiError::UnexpectedResponse(format!(
            "expected JSON object containing `{field}`"
        )));
    };
    let inner = map
        .remove(field)
        .ok_or_else(|| ApiError::UnexpectedResponse(format!("missing `{field}` field")))?;
    Ok(serde_json::from_value(inner)?)
}

fn decode_wrapped_or_root<T: DeserializeOwned>(value: Value, keys: &[&str]) -> Result<T, ApiError> {
    if let Value::Object(mut map) = value {
        if let Some(inner) = keys.iter().find_map(|key| map.remove(*key)) {
            return Ok(serde_json::from_value(inner)?);
        }
        return Ok(serde_json::from_value(Value::Object(map))?);
    }
    Ok(serde_json::from_value(value)?)
}

fn decode_response(result: Result<ureq::Response, ureq::Error>) -> Result<Value, ApiError> {
    match result {
        Ok(resp) => {
            let text = resp.into_string()?;
            if text.trim().is_empty() {
                return Ok(Value::Null);
            }
            Ok(serde_json::from_str(&text)?)
        }
        Err(ureq::Error::Status(status, resp)) => {
            let text = resp.into_string().unwrap_or_default();
            Err(ApiError::Http {
                status,
                message: extract_error_message(&text, status),
            })
        }
        Err(ureq::Error::Transport(err)) => Err(ApiError::Transport(err.to_string())),
    }
}

fn extract_error_message(body: &str, status: u16) -> String {
    if let Ok(Value::Object(map)) = serde_json::from_str::<Value>(body)
        && let Some(msg) = map.get("error").and_then(Value::as_str)
    {
        return msg.to_string();
    }
    let trimmed = body.trim();
    if trimmed.is_empty() {
        format!("request failed with status {status}")
    } else {
        trimmed.chars().take(MAX_ERROR_BODY_CHARS).collect()
    }
}

fn encode_path_segment(segment: &str) -> String {
    let mut out = String::with_capacity(segment.len());
    for byte in segment.bytes() {
        if byte.is_ascii_alphanumeric() || matches!(byte, b'-' | b'_' | b'.' | b'~') {
            out.push(char::from(byte));
        } else {
            out.push_str(&format!("%{byte:02X}"));
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn encodes_reserved_path_characters() {
        assert_eq!(encode_path_segment("abc-123_4.5~6"), "abc-123_4.5~6");
        assert_eq!(encode_path_segment("a/b?c#d e"), "a%2Fb%3Fc%23d%20e");
    }

    #[test]
    fn extracts_json_error_or_fallback_message() {
        assert_eq!(
            extract_error_message(r#"{"error":"revision mismatch"}"#, 409),
            "revision mismatch"
        );
        assert_eq!(extract_error_message("  bad gateway  ", 502), "bad gateway");
        assert_eq!(
            extract_error_message("", 500),
            "request failed with status 500"
        );
    }
}
