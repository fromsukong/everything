#!/usr/bin/env bash
# Daily local SQLite backup for `everything`.
# Uses Python's sqlite3 backup API for a consistent snapshot (safe with WAL),
# keeps the newest BACKUP_RETENTION snapshots, and makes no off-server copy.
set -euo pipefail

DB_PATH="${EVERYTHING_DB_PATH:-/var/lib/everything/everything.db}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/everything}"
BACKUP_RETENTION="${BACKUP_RETENTION:-14}"

if [[ ! -f "$DB_PATH" ]]; then
  echo "ERROR: database not found: $DB_PATH" >&2
  exit 1
fi

mkdir -p "$BACKUP_DIR"
umask 0077

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="$BACKUP_DIR/everything-${STAMP}.db"

python3 -I - "$DB_PATH" "$OUT" <<'PY'
import sqlite3
import sys

src = sqlite3.connect(sys.argv[1])
dst = sqlite3.connect(sys.argv[2])
try:
    with dst:
        src.backup(dst)
finally:
    dst.close()
    src.close()
PY

mapfile -t backups < <(
  find "$BACKUP_DIR" -maxdepth 1 -type f -name 'everything-*.db' -printf '%T@ %p\n' \
    | sort -rn \
    | cut -d' ' -f2-
)
if (( ${#backups[@]} > BACKUP_RETENTION )); then
  for old in "${backups[@]:BACKUP_RETENTION}"; do
    rm -f -- "$old"
  done
fi

echo "Backup created: ${OUT}"
