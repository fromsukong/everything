pub const SCHEMA_V10: &str = r#"
CREATE TABLE IF NOT EXISTS money_budgets (
  space TEXT PRIMARY KEY,
  amount_satang INTEGER NOT NULL CHECK (amount_satang > 0),
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS money_payee_rules (
  payee_norm TEXT PRIMARY KEY,
  space TEXT,
  treatment TEXT NOT NULL CHECK (treatment IN ('spend', 'debt', 'not_spending')),
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS money_tx_overrides (
  tx_id TEXT PRIMARY KEY,
  space TEXT,
  treatment TEXT CHECK (treatment IS NULL OR treatment IN ('spend', 'debt', 'not_spending')),
  updated_at TEXT NOT NULL
);
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 10 {
        super::schema_v4::apply_step(conn, SCHEMA_V10, 10)?;
    }
    Ok(())
}
