#!/usr/bin/env bash
# Daily SQLite backup for `everything`.
# Uses Python's sqlite3 backup API for a consistent snapshot (safe with WAL)
# and keeps the newest BACKUP_RETENTION local snapshots.
# When AGE_RECIPIENT and RCLONE_CONFIG are both set, compresses with zstd,
# encrypts with age (public recipient only) into a private temp file, uploads
# only the .age archive via rclone, verifies remote size, and prunes older
# remote archives to the newest REMOTE_BACKUP_RETENTION files.
set -euo pipefail

DB_PATH="${EVERYTHING_DB_PATH:-/var/lib/everything/everything.db}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/everything}"
BACKUP_RETENTION="${BACKUP_RETENTION:-14}"
AGE_RECIPIENT="${AGE_RECIPIENT:-}"
RCLONE_CONFIG="${RCLONE_CONFIG:-}"
RCLONE_REMOTE="${RCLONE_REMOTE:-everything-drive}"
REMOTE_BACKUP_RETENTION="${REMOTE_BACKUP_RETENTION:-30}"

if [[ ! -f "$DB_PATH" ]]; then
  echo "ERROR: database not found: $DB_PATH" >&2
  exit 1
fi

mkdir -p "$BACKUP_DIR"
umask 0077

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
OUT="$BACKUP_DIR/everything-${STAMP}.db"

# Written under a name retention never counts, so a full disk leaves no half snapshot.
PARTIAL="${OUT}.partial"
STAGE_DIR=""
cleanup() {
  rm -f -- "$PARTIAL" "${PARTIAL}-journal"
  if [[ -n "$STAGE_DIR" ]]; then
    rm -rf -- "$STAGE_DIR"
  fi
}
trap cleanup EXIT
# Left behind if an earlier run was killed before it could clean up.
find "$BACKUP_DIR" -maxdepth 1 -type f -name 'everything-*.db.partial*' -mmin +60 -delete

python3 -I - "$DB_PATH" "$PARTIAL" <<'PY'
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
mv -f -- "$PARTIAL" "$OUT"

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

# Refuse a malformed recipient immediately (never echo its value).
if [[ -n "$AGE_RECIPIENT" && ! "$AGE_RECIPIENT" =~ ^age1[0-9a-z]+$ ]]; then
  echo "ERROR: AGE_RECIPIENT must start with age1 (value not printed)." >&2
  exit 1
fi

if [[ -z "$AGE_RECIPIENT" && -z "$RCLONE_CONFIG" ]]; then
  echo "Off-site backup not configured; skipping remote upload."
  exit 0
fi

if [[ -z "$AGE_RECIPIENT" || -z "$RCLONE_CONFIG" ]]; then
  echo "ERROR: off-site backup requires both AGE_RECIPIENT and RCLONE_CONFIG." >&2
  exit 1
fi

if [[ ! -r "$RCLONE_CONFIG" ]]; then
  echo "ERROR: RCLONE_CONFIG is not readable: $RCLONE_CONFIG" >&2
  exit 1
fi

for cmd in zstd age rclone stat; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: required command not found for off-site backup: $cmd" >&2
    exit 1
  fi
done

STAGE_DIR="$(mktemp -d)"

# rclone saves a refreshed token into its config. The systemd credential is
# read-only, which logs an ERROR on every run, so rclone gets a private copy.
install -m 0600 -- "$RCLONE_CONFIG" "$STAGE_DIR/rclone.conf"
RCLONE_CONFIG="$STAGE_DIR/rclone.conf"

ARCHIVE_NAME="everything-${STAMP}.db.zst.age"
ARCHIVE_PATH="${STAGE_DIR}/${ARCHIVE_NAME}"

zstd -q -c -- "$OUT" | age -r "$AGE_RECIPIENT" -o "$ARCHIVE_PATH"
if [[ ! -s "$ARCHIVE_PATH" ]]; then
  echo "ERROR: encrypted archive was not created or is empty." >&2
  exit 1
fi

LOCAL_SIZE="$(stat -c%s -- "$ARCHIVE_PATH")"

rclone copyto --config "$RCLONE_CONFIG" "$ARCHIVE_PATH" "${RCLONE_REMOTE}:${ARCHIVE_NAME}"

REMOTE_JSON="$(rclone lsjson --config "$RCLONE_CONFIG" --files-only "${RCLONE_REMOTE}:${ARCHIVE_NAME}")"
printf '%s' "$REMOTE_JSON" | python3 -I -c '
import json
import sys

name = sys.argv[1]
expected = int(sys.argv[2])
try:
    entries = json.load(sys.stdin)
except json.JSONDecodeError as exc:
    raise SystemExit(f"ERROR: invalid JSON from rclone lsjson: {exc}")

if not isinstance(entries, list):
    raise SystemExit("ERROR: unexpected JSON shape from rclone lsjson")

matched = any(
    isinstance(e, dict)
    and e.get("Name") == name
    and not e.get("IsDir", False)
    and type(e.get("Size")) is int
    and e.get("Size") == expected
    for e in entries
)
if not matched:
    raise SystemExit(f"ERROR: remote verification failed for {name} (expected {expected} bytes)")
' "$ARCHIVE_NAME" "$LOCAL_SIZE"

echo "Off-site backup uploaded and verified: ${RCLONE_REMOTE}:${ARCHIVE_NAME} (${LOCAL_SIZE} bytes)"

# Remote retention: keep the newest REMOTE_BACKUP_RETENTION matching files.
# Never purge/sync/delete a directory, never touch unrelated files, and treat
# retention errors as warnings so a verified upload still succeeds.
if LIST_JSON="$(rclone lsjson --config "$RCLONE_CONFIG" --files-only "${RCLONE_REMOTE}:")"; then
  if OLD_LIST="$(printf '%s' "$LIST_JSON" | python3 -I -c '
import fnmatch
import json
import sys

keep = int(sys.argv[1])
if keep < 0:
    raise SystemExit(1)
entries = json.load(sys.stdin)
if not isinstance(entries, list):
    raise SystemExit(1)

names = sorted(
    {
        e["Name"]
        for e in entries
        if isinstance(e, dict)
        and not e.get("IsDir", False)
        and isinstance(e.get("Name"), str)
        and "/" not in e["Name"]
        and fnmatch.fnmatchcase(e["Name"], "everything-*.db.zst.age")
    },
    reverse=True,
)
for name in names[keep:]:
    print(name)
' "$REMOTE_BACKUP_RETENTION")"; then
    while IFS= read -r old_name; do
      [[ -z "$old_name" ]] && continue
      if ! rclone deletefile --config "$RCLONE_CONFIG" "${RCLONE_REMOTE}:${old_name}"; then
        echo "WARNING: failed to prune old remote backup: ${old_name}" >&2
      fi
    done <<<"$OLD_LIST"
  else
    echo "WARNING: failed to parse remote backup listing; skipping retention." >&2
  fi
else
  echo "WARNING: failed to list remote backups; skipping retention." >&2
fi
