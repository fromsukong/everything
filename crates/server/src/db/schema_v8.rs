pub const SCHEMA_V8: &str = r#"
ALTER TABLE money_statements ADD COLUMN parse_status TEXT CHECK (parse_status IS NULL OR parse_status IN ('parsed', 'failed', 'unsupported'));
ALTER TABLE money_statements ADD COLUMN account TEXT;
ALTER TABLE money_statements ADD COLUMN period_start TEXT;
ALTER TABLE money_statements ADD COLUMN period_end TEXT;
ALTER TABLE money_statements ADD COLUMN closing_satang INTEGER;

CREATE TABLE IF NOT EXISTS money_transactions (
  id TEXT PRIMARY KEY,
  account TEXT NOT NULL,
  occurred_at TEXT NOT NULL,
  amount_satang INTEGER NOT NULL,
  balance_satang INTEGER NOT NULL,
  occurrence INTEGER NOT NULL CHECK (occurrence >= 0),
  description TEXT NOT NULL,
  counterparty TEXT,
  details TEXT NOT NULL,
  kind TEXT NOT NULL CHECK (kind IN ('own_in', 'own_out', 'reversal', 'card', 'payment', 'direct_debit', 'transfer_out', 'other_out', 'income')),
  statement_id TEXT NOT NULL REFERENCES money_statements (id),
  deleted_at TEXT,
  UNIQUE (account, occurred_at, amount_satang, balance_satang, occurrence)
);

CREATE INDEX IF NOT EXISTS idx_money_transactions_occurred
  ON money_transactions (occurred_at DESC, id ASC)
  WHERE deleted_at IS NULL;

CREATE INDEX IF NOT EXISTS idx_money_transactions_statement
  ON money_transactions (statement_id)
  WHERE deleted_at IS NULL;
"#;

pub fn apply_if_needed(conn: &rusqlite::Connection, current: i64) -> Result<(), rusqlite::Error> {
    if current < 8 {
        super::schema_v4::apply_step(conn, SCHEMA_V8, 8)?;
    }
    Ok(())
}
