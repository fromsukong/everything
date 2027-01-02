pub const SCHEMA_V18: &str = r#"
CREATE TABLE IF NOT EXISTS career_roles (
  id TEXT PRIMARY KEY,
  company TEXT NOT NULL,
  title TEXT NOT NULL,
  start_date TEXT NOT NULL,
  end_date TEXT,
  notes TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_career_roles_start
  ON career_roles (start_date DESC, id ASC)
  WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS career_pay (
  id TEXT PRIMARY KEY,
  role_id TEXT NOT NULL REFERENCES career_roles(id),
  effective_date TEXT NOT NULL,
  monthly_satang INTEGER NOT NULL CHECK (monthly_satang > 0),
  bonus_satang INTEGER CHECK (bonus_satang IS NULL OR bonus_satang > 0),
  note TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_career_pay_role
  ON career_pay (role_id, effective_date ASC, id ASC)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 18 {
        super::schema_v4::apply_step(conn, SCHEMA_V18, 18)?;
    }
    Ok(())
}
