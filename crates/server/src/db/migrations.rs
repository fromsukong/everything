use rusqlite::Connection;

const SCHEMA_V1: &str = r#"
CREATE TABLE IF NOT EXISTS para_items (
  id TEXT PRIMARY KEY,
  slug TEXT NOT NULL UNIQUE,
  title TEXT NOT NULL,
  type TEXT NOT NULL CHECK (type IN ('project', 'area', 'resource', 'archive')),
  original_type TEXT CHECK (original_type IS NULL OR original_type IN ('project', 'area', 'resource', 'archive')),
  status TEXT NOT NULL CHECK (status IN ('active', 'paused', 'done', 'archived')),
  parent_id TEXT REFERENCES para_items (id),
  role TEXT,
  drive_folder_id TEXT,
  github_repos_json TEXT NOT NULL DEFAULT '[]',
  obsidian_path TEXT,
  review_cadence_days INTEGER NOT NULL DEFAULT 14 CHECK (review_cadence_days > 0),
  last_activity_at TEXT,
  last_reviewed_at TEXT,
  created_at TEXT NOT NULL,
  deleted_at TEXT,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS calendar_layers (
  calendar_id TEXT PRIMARY KEY,
  summary TEXT NOT NULL,
  layer TEXT NOT NULL CHECK (layer IN ('macro', 'micro')),
  collapsible_banner INTEGER NOT NULL DEFAULT 0 CHECK (collapsible_banner IN (0, 1)),
  push_enabled INTEGER NOT NULL DEFAULT 0 CHECK (push_enabled IN (0, 1)),
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS calendar_events (
  id TEXT PRIMARY KEY,
  calendar_id TEXT NOT NULL REFERENCES calendar_layers (calendar_id),
  title TEXT NOT NULL,
  start_iso TEXT NOT NULL,
  end_iso TEXT NOT NULL,
  all_day INTEGER NOT NULL DEFAULT 0 CHECK (all_day IN (0, 1)),
  source TEXT NOT NULL CHECK (source IN ('google', 'plan', 'actual_linux', 'actual_android', 'actual_health')),
  para_item_id TEXT REFERENCES para_items (id),
  remote_etag TEXT,
  deleted_at TEXT,
  updated_at TEXT NOT NULL,
  CHECK (end_iso > start_iso)
);

CREATE TABLE IF NOT EXISTS tasks (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  notes TEXT,
  status TEXT NOT NULL CHECK (status IN ('inbox', 'todo', 'doing', 'done', 'archived')),
  priority INTEGER NOT NULL DEFAULT 3 CHECK (priority BETWEEN 1 AND 4),
  estimate_minutes INTEGER CHECK (estimate_minutes IS NULL OR estimate_minutes > 0),
  para_item_id TEXT REFERENCES para_items (id),
  due_date TEXT,
  rev INTEGER NOT NULL DEFAULT 0 CHECK (rev >= 0),
  created_at TEXT NOT NULL,
  completed_at TEXT,
  deleted_at TEXT,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS plan_blocks (
  id TEXT PRIMARY KEY,
  title TEXT NOT NULL,
  task_id TEXT REFERENCES tasks (id),
  para_item_id TEXT REFERENCES para_items (id),
  start_iso TEXT NOT NULL,
  end_iso TEXT NOT NULL,
  google_event_id TEXT,
  rev INTEGER NOT NULL DEFAULT 0 CHECK (rev >= 0),
  deleted_at TEXT,
  updated_at TEXT NOT NULL,
  CHECK (end_iso > start_iso)
);

CREATE TABLE IF NOT EXISTS ingest_events (
  device_id TEXT NOT NULL,
  idempotency_key TEXT NOT NULL,
  kind TEXT NOT NULL,
  occurred_at TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  received_at TEXT NOT NULL,
  PRIMARY KEY (device_id, idempotency_key)
);

CREATE TABLE IF NOT EXISTS telemetry_daily_rollup (
  day TEXT NOT NULL,
  kind TEXT NOT NULL,
  metric TEXT NOT NULL,
  value_int INTEGER NOT NULL DEFAULT 0,
  samples INTEGER NOT NULL DEFAULT 0,
  updated_at TEXT NOT NULL,
  PRIMARY KEY (day, kind, metric)
);

CREATE TABLE IF NOT EXISTS api_tokens (
  id TEXT PRIMARY KEY,
  label TEXT NOT NULL,
  token_sha256 TEXT NOT NULL UNIQUE,
  scopes_json TEXT NOT NULL,
  bound_device_id TEXT,
  expires_at TEXT,
  last_used_at TEXT,
  revoked_at TEXT,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS sync_cursors (
  source TEXT PRIMARY KEY,
  cursor TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_calendar_events_start ON calendar_events (start_iso, calendar_id) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_calendar_events_cal_start ON calendar_events (calendar_id, start_iso) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_tasks_status_priority ON tasks (status, priority, due_date) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_ingest_kind_time ON ingest_events (kind, occurred_at);
"#;

const SCHEMA_V2: &str = r#"
CREATE TABLE IF NOT EXISTS sleep_nights (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  sleep_date TEXT NOT NULL,
  start_iso TEXT NOT NULL,
  end_iso TEXT NOT NULL,
  duration_minutes INTEGER NOT NULL CHECK (duration_minutes >= 0),
  deep_minutes INTEGER CHECK (deep_minutes IS NULL OR deep_minutes >= 0),
  rem_minutes INTEGER CHECK (rem_minutes IS NULL OR rem_minutes >= 0),
  source TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  CHECK (end_iso > start_iso),
  UNIQUE (device_id, sleep_date)
);

CREATE TABLE IF NOT EXISTS body_metrics (
  id TEXT PRIMARY KEY,
  device_id TEXT NOT NULL,
  metric TEXT NOT NULL,
  value_num REAL NOT NULL,
  unit TEXT NOT NULL,
  measured_at TEXT NOT NULL,
  source TEXT NOT NULL,
  UNIQUE (device_id, metric, measured_at)
);

CREATE TABLE IF NOT EXISTS contacts (
  id TEXT PRIMARY KEY,
  display_name TEXT NOT NULL,
  handle TEXT,
  email TEXT,
  phone TEXT,
  org TEXT,
  para_item_id TEXT REFERENCES para_items (id),
  notes TEXT,
  deleted_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS interactions (
  id TEXT PRIMARY KEY,
  contact_id TEXT NOT NULL REFERENCES contacts (id),
  channel TEXT NOT NULL,
  direction TEXT NOT NULL CHECK (direction IN ('inbound', 'outbound', 'internal')),
  summary TEXT NOT NULL,
  occurred_at TEXT NOT NULL,
  para_item_id TEXT REFERENCES para_items (id),
  deleted_at TEXT,
  created_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS webhook_deliveries (
  provider TEXT NOT NULL,
  delivery_id TEXT NOT NULL,
  body_sha256 TEXT NOT NULL,
  payload_json TEXT NOT NULL,
  received_at TEXT NOT NULL,
  processed_at TEXT,
  PRIMARY KEY (provider, delivery_id)
);

CREATE TABLE IF NOT EXISTS drive_folder_cache (
  node_id TEXT PRIMARY KEY,
  name TEXT NOT NULL,
  mime_type TEXT NOT NULL,
  parents_json TEXT NOT NULL DEFAULT '[]',
  drive_id TEXT,
  shortcut_target_id TEXT,
  trashed INTEGER NOT NULL DEFAULT 0 CHECK (trashed IN (0, 1)),
  synced_at TEXT NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_interactions_contact_time ON interactions (contact_id, occurred_at) WHERE deleted_at IS NULL;
CREATE INDEX IF NOT EXISTS idx_body_metrics_metric_time ON body_metrics (metric, measured_at);
CREATE INDEX IF NOT EXISTS idx_webhook_deliveries_received ON webhook_deliveries (received_at);
"#;

pub fn apply(conn: &Connection) -> Result<(), rusqlite::Error> {
    let current: i64 = conn.query_row("PRAGMA user_version;", [], |r| r.get(0))?;
    if current < 1 {
        super::schema_v4::apply_step(conn, SCHEMA_V1, 1)?;
    }
    if current < 2 {
        super::schema_v4::apply_step(conn, SCHEMA_V2, 2)?;
    }
    if current < 3 {
        super::schema_v4::apply_step(conn, super::schema_v3::SCHEMA_V3, 3)?;
    }
    super::schema_v4::apply_if_needed(conn, current)?;
    super::schema_v5::apply_if_needed(conn, current)?;
    super::schema_v6::apply_if_needed(conn, current)?;
    super::schema_v7::apply_if_needed(conn, current)?;
    super::schema_v8::apply_if_needed(conn, current)?;
    super::schema_v9::apply_if_needed(conn, current)?;
    super::schema_v10::apply_if_needed(conn, current)?;
    super::schema_v11::apply_if_needed(conn, current)
}
