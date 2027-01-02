// Reuses the existing `contacts` table from schema v1 (`display_name` -> name, `notes` -> note)
// so existing `interactions(contact_id)` references stay intact without a duplicate table.
pub const SCHEMA_V14: &str = r#"
CREATE TABLE IF NOT EXISTS contacts (
  id TEXT PRIMARY KEY,
  display_name TEXT NOT NULL,
  handle TEXT,
  email TEXT,
  phone TEXT,
  org TEXT,
  para_item_id TEXT,
  notes TEXT,
  deleted_at TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL
);

CREATE TABLE IF NOT EXISTS money_owes (
  id TEXT PRIMARY KEY,
  contact_id TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('they_owe', 'i_owe', 'they_paid', 'i_paid')),
  amount_satang INTEGER NOT NULL CHECK (amount_satang > 0),
  tx_id TEXT,
  occurred_on TEXT NOT NULL,
  note TEXT,
  space TEXT,
  created_at TEXT NOT NULL,
  updated_at TEXT NOT NULL,
  deleted_at TEXT
);

CREATE INDEX IF NOT EXISTS idx_money_owes_contact
  ON money_owes (contact_id)
  WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_money_owes_tx
  ON money_owes (tx_id)
  WHERE deleted_at IS NULL AND tx_id IS NOT NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 14 {
        super::schema_v4::apply_step(conn, SCHEMA_V14, 14)?;
    }
    Ok(())
}
