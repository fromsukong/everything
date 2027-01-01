pub const SCHEMA_V3: &str = r#"
ALTER TABLE tasks ADD COLUMN external_source TEXT;
ALTER TABLE tasks ADD COLUMN external_id TEXT;
ALTER TABLE tasks ADD COLUMN external_url TEXT;
CREATE UNIQUE INDEX IF NOT EXISTS idx_tasks_external
  ON tasks (external_source, external_id)
  WHERE external_source IS NOT NULL AND external_id IS NOT NULL AND deleted_at IS NULL;
"#;
