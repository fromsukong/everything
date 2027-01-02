#!/usr/bin/env bash
# Tests for ops/everything-backup.sh using stub `age` and `rclone` executables
# on PATH (no network, no root).
set -euo pipefail

TEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BACKUP_SH="$TEST_DIR/everything-backup.sh"

WORK="$(mktemp -d)"
cleanup() {
  rm -rf -- "$WORK"
}
trap cleanup EXIT

STUB_DIR="$WORK/stub"
mkdir -p "$STUB_DIR"

cat >"$STUB_DIR/age" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >>"${AGE_LOG:?}"
if [[ "${AGE_FAIL:-0}" == "1" ]]; then
  echo "stub age: simulated failure" >&2
  exit 1
fi
recipient=""
out=""
while (( $# > 0 )); do
  case "$1" in
    -r)
      recipient="${2:-}"
      shift 2
      ;;
    -o)
      out="${2:-}"
      shift 2
      ;;
    *)
      shift
      ;;
  esac
done
if [[ -z "$recipient" || -z "$out" ]]; then
  echo "stub age: missing -r or -o" >&2
  exit 2
fi
if [[ "${AGE_EMPTY:-0}" == "1" ]]; then
  : >"$out"
  exit 0
fi
printf 'STUB-AGE:%s\n' "$recipient" >"$out"
cat >>"$out"
STUB
chmod 0755 "$STUB_DIR/age"

cat >"$STUB_DIR/rclone" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >>"${RCLONE_LOG:?}"

cmd="${1:-}"
shift || true

config=""
files_only=0
args=()
while (( $# > 0 )); do
  case "$1" in
    --config)
      config="${2:-}"
      shift 2
      ;;
    --files-only)
      files_only=1
      shift
      ;;
    *)
      args+=("$1")
      shift
      ;;
  esac
done

if [[ -z "$config" ]]; then
  echo "stub rclone: missing --config" >&2
  exit 2
fi

store="${REMOTE_STORE:?}"
mkdir -p "$store"

case "$cmd" in
  copyto)
    if [[ "${RCLONE_COPY_FAIL:-0}" == "1" ]]; then
      echo "stub rclone: simulated copyto failure" >&2
      exit 1
    fi
    src="${args[0]:-}"
    dst="${args[1]:-}"
    name="${dst#*:}"
    cp -- "$src" "$store/$name"
    ;;
  lsjson)
    if [[ "${RCLONE_LIST_FAIL:-0}" == "1" ]]; then
      echo "stub rclone: simulated lsjson failure" >&2
      exit 1
    fi
    target="${args[0]:-}"
    name="${target#*:}"
    if [[ -n "$name" ]]; then
      if [[ "${RCLONE_BAD_SIZE:-0}" == "1" ]]; then
        printf '[{"Path":"%s","Name":"%s","Size":1,"IsDir":false}]\n' "$name" "$name"
      elif [[ -f "$store/$name" ]]; then
        size="$(stat -c%s -- "$store/$name")"
        printf '[{"Path":"%s","Name":"%s","Size":%s,"IsDir":false}]\n' "$name" "$name" "$size"
      else
        printf '[]\n'
      fi
    else
      python3 -I - "$store" "$files_only" <<'PY'
import json
import os
import sys

store = sys.argv[1]
files_only = sys.argv[2] == "1"
out = []
for entry in sorted(os.listdir(store)):
    full = os.path.join(store, entry)
    is_dir = os.path.isdir(full)
    if files_only and is_dir:
        continue
    size = 0 if is_dir else os.path.getsize(full)
    out.append({"Path": entry, "Name": entry, "Size": size, "IsDir": is_dir})
print(json.dumps(out))
PY
    fi
    ;;
  deletefile)
    if [[ "${RCLONE_DELETE_FAIL:-0}" == "1" ]]; then
      echo "stub rclone: simulated deletefile failure" >&2
      exit 1
    fi
    target="${args[0]:-}"
    name="${target#*:}"
    rm -f -- "$store/$name"
    ;;
  *)
    echo "stub rclone: unsupported command: $cmd" >&2
    exit 2
    ;;
esac
STUB
chmod 0755 "$STUB_DIR/rclone"

# Invented test key (not a real age public or private key).
FAKE_RECIPIENT="age1qqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqqtest0"
FAKE_PRIVATE="AGE-SECRET-KEY-TESTNOTREAL0000000000000000000000000000000000000000"

LAST_STATUS=0
LAST_OUTPUT=""

fail() {
  printf 'FAIL: %s\n' "$*" >&2
  exit 1
}

assert_status() {
  local expected="$1"
  local msg="$2"
  if [[ "$LAST_STATUS" -ne "$expected" ]]; then
    printf '%s\n' "$LAST_OUTPUT" >&2
    fail "$msg: exit status $LAST_STATUS (expected $expected)"
  fi
}

assert_nonzero() {
  local msg="$1"
  if [[ "$LAST_STATUS" -eq 0 ]]; then
    printf '%s\n' "$LAST_OUTPUT" >&2
    fail "$msg: expected non-zero exit status"
  fi
}

assert_eq() {
  local expected="$1"
  local actual="$2"
  local msg="$3"
  if [[ "$expected" != "$actual" ]]; then
    fail "$msg: expected '$expected', got '$actual'"
  fi
}

init_db() {
  local path="$1"
  python3 -I - "$path" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    with conn:
        conn.execute("CREATE TABLE notes (id INTEGER PRIMARY KEY, body TEXT NOT NULL)")
        conn.execute("INSERT INTO notes (body) VALUES ('hello backup')")
finally:
    conn.close()
PY
}

new_case() {
  local name="$1"
  CASE_DIR="$WORK/$name"
  DB_PATH="$CASE_DIR/everything.db"
  BACKUP_DIR="$CASE_DIR/backups"
  REMOTE_STORE="$CASE_DIR/remote"
  STAGE_TMP="$CASE_DIR/tmp"
  RCLONE_CONF="$CASE_DIR/rclone.conf"
  AGE_LOG="$CASE_DIR/age.log"
  RCLONE_LOG="$CASE_DIR/rclone.log"
  mkdir -p "$CASE_DIR" "$BACKUP_DIR" "$REMOTE_STORE" "$STAGE_TMP"
  init_db "$DB_PATH"
  cat >"$RCLONE_CONF" <<'CONF'
[everything-drive]
type = drive
scope = drive.file
token = {"access_token":"fake-token-not-real"}
CONF
  chmod 0600 "$RCLONE_CONF"
}

run_backup() {
  set +e
  LAST_OUTPUT="$(env \
    PATH="$STUB_DIR:$PATH" \
    TMPDIR="$STAGE_TMP" \
    EVERYTHING_DB_PATH="$DB_PATH" \
    BACKUP_DIR="$BACKUP_DIR" \
    REMOTE_STORE="$REMOTE_STORE" \
    AGE_LOG="$AGE_LOG" \
    RCLONE_LOG="$RCLONE_LOG" \
    "$@" \
    bash "$BACKUP_SH" 2>&1)"
  LAST_STATUS=$?
  set -e
}

count_files() {
  local dir="$1"
  local pattern="$2"
  find "$dir" -maxdepth 1 -type f -name "$pattern" | wc -l | tr -d ' '
}

echo "case: not configured"
new_case "not-configured"
run_backup env -u AGE_RECIPIENT -u RCLONE_CONFIG
assert_status 0 "not configured"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot created"
if ! grep -qi "not configured" <<<"$LAST_OUTPUT"; then
  printf '%s\n' "$LAST_OUTPUT" >&2
  fail "not configured must report that off-site is not configured"
fi
if [[ -f "$AGE_LOG" || -f "$RCLONE_LOG" ]]; then
  fail "not configured must not invoke age or rclone"
fi

echo "case: success uploads only .age file and cleans temp dir"
new_case "success"
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF"
assert_status 0 "success"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot created"
assert_eq "1" "$(count_files "$REMOTE_STORE" 'everything-*.db.zst.age')" "encrypted archive uploaded"
assert_eq "1" "$(find "$REMOTE_STORE" -maxdepth 1 -type f | wc -l | tr -d ' ')" "only one remote file uploaded"
assert_eq "0" "$(find "$STAGE_TMP" -mindepth 1 | wc -l | tr -d ' ')" "temp staging directory cleaned"
if ! grep -q '^copyto .*\.db\.zst\.age everything-drive:everything-.*\.db\.zst\.age$' "$RCLONE_LOG"; then
  cat "$RCLONE_LOG" >&2
  fail "rclone copyto must only upload a .db.zst.age archive"
fi

echo "case: age failure uploads nothing, cleans temp dir, keeps local snapshot, exits non-zero"
new_case "age-fail"
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF" AGE_FAIL=1
assert_nonzero "age failure"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot kept on age failure"
assert_eq "0" "$(find "$REMOTE_STORE" -mindepth 1 | wc -l | tr -d ' ')" "nothing uploaded on age failure"
assert_eq "0" "$(find "$STAGE_TMP" -mindepth 1 | wc -l | tr -d ' ')" "temp dir cleaned on age failure"
if [[ -f "$RCLONE_LOG" ]]; then
  fail "rclone must not be invoked when age fails"
fi

echo "case: upload failure keeps local snapshot, cleans temp dir, exits non-zero"
new_case "upload-fail"
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF" RCLONE_COPY_FAIL=1
assert_nonzero "upload failure"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot kept on upload failure"
assert_eq "0" "$(find "$REMOTE_STORE" -mindepth 1 | wc -l | tr -d ' ')" "no remote file on upload failure"
assert_eq "0" "$(find "$STAGE_TMP" -mindepth 1 | wc -l | tr -d ' ')" "temp dir cleaned on upload failure"

echo "case: remote size mismatch fails non-zero and cleans temp dir"
new_case "size-mismatch"
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF" RCLONE_BAD_SIZE=1
assert_nonzero "size mismatch"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot kept on size mismatch"
assert_eq "0" "$(find "$STAGE_TMP" -mindepth 1 | wc -l | tr -d ' ')" "temp dir cleaned on size mismatch"

echo "case: remote retention keeps 30 and ignores unrelated files"
new_case "retention"
for i in $(seq -w 1 34); do
  printf 'old-%s\n' "$i" >"$REMOTE_STORE/everything-20250101T0000${i}Z.db.zst.age"
done
printf 'keep me\n' >"$REMOTE_STORE/unrelated-notes.txt"
printf 'keep me too\n' >"$REMOTE_STORE/everything-manual.db"
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF"
assert_status 0 "retention"
assert_eq "30" "$(count_files "$REMOTE_STORE" 'everything-*.db.zst.age')" "remote retention keeps newest 30"
if [[ ! -f "$REMOTE_STORE/unrelated-notes.txt" || ! -f "$REMOTE_STORE/everything-manual.db" ]]; then
  fail "remote retention must never delete unrelated files"
fi
for i in 01 02 03 04 05; do
  if [[ -e "$REMOTE_STORE/everything-20250101T0000${i}Z.db.zst.age" ]]; then
    fail "expected old archive 20250101T0000${i}Z to be pruned"
  fi
done
if [[ ! -f "$REMOTE_STORE/everything-20250101T000006Z.db.zst.age" ]]; then
  fail "expected archive 20250101T000006Z to be kept"
fi
if grep -qE '^(purge|sync|delete|rmdir|rmdirs) ' "$RCLONE_LOG"; then
  cat "$RCLONE_LOG" >&2
  fail "remote retention must remove files one by one with deletefile only"
fi

echo "case: retention failure warns but still exits 0"
new_case "retention-fail"
for i in $(seq -w 1 31); do
  printf 'old-%s\n' "$i" >"$REMOTE_STORE/everything-20250101T0000${i}Z.db.zst.age"
done
run_backup AGE_RECIPIENT="$FAKE_RECIPIENT" RCLONE_CONFIG="$RCLONE_CONF" RCLONE_DELETE_FAIL=1
assert_status 0 "retention failure warns only"
if ! grep -qi "WARNING:" <<<"$LAST_OUTPUT"; then
  printf '%s\n' "$LAST_OUTPUT" >&2
  fail "retention failure must print a warning"
fi

echo "case: non-age1 recipient is refused without being printed"
new_case "bad-recipient"
run_backup AGE_RECIPIENT="$FAKE_PRIVATE" RCLONE_CONFIG="$RCLONE_CONF"
assert_nonzero "non-age1 recipient"
if grep -qF "$FAKE_PRIVATE" <<<"$LAST_OUTPUT"; then
  fail "non-age1 recipient value must never be printed"
fi
if [[ -f "$AGE_LOG" || -f "$RCLONE_LOG" ]]; then
  fail "non-age1 recipient must not invoke age or rclone"
fi
assert_eq "1" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "local snapshot kept on bad recipient"

echo "case: partial configuration fails non-zero"
new_case "partial-config"
run_backup env -u RCLONE_CONFIG AGE_RECIPIENT="$FAKE_RECIPIENT"
assert_nonzero "only AGE_RECIPIENT set"
run_backup env -u AGE_RECIPIENT RCLONE_CONFIG="$RCLONE_CONF"
assert_nonzero "only RCLONE_CONFIG set"
assert_eq "0" "$(find "$REMOTE_STORE" -mindepth 1 | wc -l | tr -d ' ')" "partial config uploads nothing"

echo "case: a snapshot that runs out of space leaves nothing that retention counts"
new_case "disk-full"
python3 -I - "$DB_PATH" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    with conn:
        conn.execute("INSERT INTO notes (body) VALUES (hex(zeroblob(524288)))")
finally:
    conn.close()
PY
for i in $(seq -w 1 14); do
  printf 'good-%s\n' "$i" >"$BACKUP_DIR/everything-20250101T0000${i}Z.db"
done
# A file size limit stands in for a full disk: the snapshot stops partway.
run_backup bash -c 'ulimit -f 64 && exec "$@"' limited env -u AGE_RECIPIENT -u RCLONE_CONFIG
assert_nonzero "full disk"
assert_eq "14" "$(find "$BACKUP_DIR" -mindepth 1 | wc -l | tr -d ' ')" "no partial file is left behind"
assert_eq "14" "$(grep -l '^good-' "$BACKUP_DIR"/everything-*.db | wc -l | tr -d ' ')" "good snapshots are kept"

echo "case: units that share the state directory keep it private"
for unit in "$TEST_DIR"/systemd/*.service; do
  if grep -q '^StateDirectory=' "$unit" && ! grep -qx 'StateDirectoryMode=0700' "$unit"; then
    fail "$(basename "$unit") sets StateDirectory without StateDirectoryMode=0700"
  fi
done

echo "All ops/test-backup.sh cases passed."
