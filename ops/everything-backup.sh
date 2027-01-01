#!/usr/bin/env bash
set -euo pipefail

# Consistent encrypted SQLite backup for `everything`.
# Never copies raw .db without -wal; always uses `VACUUM INTO`, then `zstd` + `age` (public recipient only).

EVERYTHING_DB_PATH="${EVERYTHING_DB_PATH:-/var/lib/everything/everything.db}"
BACKUP_DIR="${BACKUP_DIR:-/var/backups/everything}"
BACKUP_RETENTION_DAYS="${BACKUP_RETENTION_DAYS:-30}"
AGE_RECIPIENT_FILE="${AGE_RECIPIENT_FILE:-${CREDENTIALS_DIRECTORY:+${CREDENTIALS_DIRECTORY}/age-recipient}}"

if [[ -z "${AGE_RECIPIENT_FILE}" || ! -r "${AGE_RECIPIENT_FILE}" ]]; then
  echo "ERROR: readable age public recipient file required (AGE_RECIPIENT_FILE)" >&2
  exit 1
fi

mkdir -p "${BACKUP_DIR}"
umask 0077

STAMP="$(date -u +%Y%m%dT%H%M%SZ)"
SNAP="$(mktemp "${BACKUP_DIR}/.snap-XXXXXX.db")"
OUT="${BACKUP_DIR}/everything-${STAMP}.db.zst.age"
trap 'rm -f "${SNAP}"' EXIT

sqlite3 "${EVERYTHING_DB_PATH}" "VACUUM INTO '${SNAP}';"
zstd -q -T0 -c "${SNAP}" | age -R "${AGE_RECIPIENT_FILE}" -o "${OUT}"
find "${BACKUP_DIR}" -name 'everything-*.db.zst.age' -mtime "+${BACKUP_RETENTION_DAYS}" -delete

echo "Backup created: ${OUT}"
