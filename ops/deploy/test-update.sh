#!/usr/bin/env bash
# End-to-end tests for ops/deploy/update.sh against a local fake GitHub release
# server, a stubbed systemctl, and a fake health endpoint.
set -euo pipefail

TEST_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
UPDATE_SH="$TEST_DIR/update.sh"

WORK="$(mktemp -d)"
SERVER_ROOT="$WORK/server"
PORT_FILE="$WORK/port"
STUB_DIR="$WORK/stub"
mkdir -p "$SERVER_ROOT/assets" "$STUB_DIR"

SERVER_PID=""
cleanup() {
  if [[ -n "$SERVER_PID" ]]; then
    kill "$SERVER_PID" >/dev/null 2>&1 || true
    wait "$SERVER_PID" >/dev/null 2>&1 || true
  fi
  rm -rf -- "$WORK"
}
trap cleanup EXIT

cat >"$STUB_DIR/systemctl" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
printf '%s\n' "$*" >>"${SYSTEMCTL_LOG:?}"
cmd="${1:-}"
if [[ "$cmd" == "start" ]]; then
  if [[ -n "${SIMULATE_FAIL_TAG:-}" && -L "${EVERYTHING_CURRENT_LINK:-}" ]]; then
    current="$(basename "$(readlink "$EVERYTHING_CURRENT_LINK")")"
    if [[ "$current" == "$SIMULATE_FAIL_TAG" ]]; then
      python3 -I - "${EVERYTHING_DB_PATH:?}" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    with conn:
        conn.execute("UPDATE meta SET value = 'new' WHERE key = 'marker'")
finally:
    conn.close()
PY
      : >"${EVERYTHING_DB_PATH}-wal"
      : >"${EVERYTHING_DB_PATH}-shm"
      # A compromised service repoints a file that root is about to restore.
      if [[ -n "${SIMULATE_DB_LINK:-}" ]]; then
        ln -sfn "$SIMULATE_DB_LINK" "$EVERYTHING_DB_PATH"
      fi
      if [[ -n "${SIMULATE_SNAPSHOT_LINK:-}" ]]; then
        for snapshot in "${EVERYTHING_BACKUP_DIR:?}"/predeploy-*.db; do
          ln -sfn "$SIMULATE_SNAPSHOT_LINK" "$snapshot"
        done
      fi
    fi
  fi
fi
exit 0
STUB
chmod 0755 "$STUB_DIR/systemctl"

python3 -I - "$SERVER_ROOT" "$PORT_FILE" <<'PY' &
import http.server
import pathlib
import sys

root = pathlib.Path(sys.argv[1])
port_file = pathlib.Path(sys.argv[2])


class Handler(http.server.BaseHTTPRequestHandler):
    def send_body(self, status, body, content_type):
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        path = self.path.split("?", 1)[0]
        if path == "/health":
            if (root / "health_fail").exists():
                self.send_body(503, b"unhealthy", "text/plain")
            else:
                self.send_body(200, b'{"ok":true}', "application/json")
            return
        if path.startswith("/repos/") and path.endswith("/releases/latest"):
            release = root / "release.json"
            if not release.exists():
                self.send_error(404)
                return
            self.send_body(200, release.read_bytes(), "application/json")
            return
        if path.startswith("/assets/"):
            asset = root / "assets" / path[len("/assets/"):]
            if not asset.is_file():
                self.send_error(404)
                return
            self.send_body(200, asset.read_bytes(), "application/octet-stream")
            return
        self.send_error(404)

    def log_message(self, fmt, *args):
        pass


server = http.server.ThreadingHTTPServer(("127.0.0.1", 0), Handler)
port_file.write_text(str(server.server_address[1]), encoding="utf-8")
server.serve_forever()
PY
SERVER_PID=$!

for _ in {1..100}; do
  if [[ -s "$PORT_FILE" ]]; then
    break
  fi
  sleep 0.1
done
if [[ ! -s "$PORT_FILE" ]]; then
  echo "FAIL: fake release server did not start" >&2
  exit 1
fi
PORT="$(cat "$PORT_FILE")"
BASE="http://127.0.0.1:${PORT}"

LAST_STATUS=0
LAST_OUTPUT=""
SIMULATE_FAIL_TAG=""
SIMULATE_DB_LINK=""
SIMULATE_SNAPSHOT_LINK=""
FILE_SIZE_LIMIT="unlimited"

fail() {
  printf 'FAIL: %s\n' "$*" >&2
  exit 1
}

assert_status() {
  local expected="$1"
  local message="$2"
  if [[ "$LAST_STATUS" -ne "$expected" ]]; then
    printf '%s\n' "$LAST_OUTPUT" >&2
    fail "$message: exit status $LAST_STATUS (expected $expected)"
  fi
}

assert_eq() {
  local expected="$1"
  local actual="$2"
  local message="$3"
  if [[ "$expected" != "$actual" ]]; then
    fail "$message: expected '$expected', got '$actual'"
  fi
}

assert_has_line() {
  local file="$1"
  local line="$2"
  local message="$3"
  if [[ ! -f "$file" ]] || ! grep -Fxq -- "$line" "$file"; then
    fail "$message: missing line '$line' in $file"
  fi
}

assert_not_has_line() {
  local file="$1"
  local line="$2"
  local message="$3"
  if [[ -f "$file" ]] && grep -Fxq -- "$line" "$file"; then
    fail "$message: unexpected line '$line' in $file"
  fi
}

new_case() {
  local name="$1"
  CASE_DIR="$WORK/$name"
  mkdir -p "$CASE_DIR"
  RELEASES_DIR="$CASE_DIR/releases"
  CURRENT_LINK="$CASE_DIR/current"
  BAD_TAGS_FILE="$CASE_DIR/bad-tags"
  DB_PATH="$CASE_DIR/everything.db"
  BACKUP_DIR="$CASE_DIR/backups"
  LOCK_FILE="$CASE_DIR/update.lock"
  SYSTEMCTL_LOG="$CASE_DIR/systemctl.log"
  mkdir -p "$RELEASES_DIR" "$BACKUP_DIR"
}

reset_health() {
  rm -f -- "$SERVER_ROOT/health_fail"
}

set_release() {
  local tag="$1"
  local draft="${2:-false}"
  local binary_content="${3:-server binary}"
  local sums_content="${4:-auto}"
  printf '%s\n' "$binary_content" >"$SERVER_ROOT/assets/everything-server"
  if [[ "$sums_content" == "auto" ]]; then
    local hash
    hash="$(sha256sum "$SERVER_ROOT/assets/everything-server" | cut -d' ' -f1)"
    printf '%s  everything-server\n' "$hash" >"$SERVER_ROOT/assets/SHA256SUMS.txt"
  else
    printf '%s\n' "$sums_content" >"$SERVER_ROOT/assets/SHA256SUMS.txt"
  fi
  local draft_json="false"
  if [[ "$draft" == "true" ]]; then
    draft_json="true"
  fi
  cat >"$SERVER_ROOT/release.json" <<JSON
{
  "tag_name": "${tag}",
  "draft": ${draft_json},
  "prerelease": false,
  "assets": [
    {"name": "everything-server", "browser_download_url": "${BASE}/assets/everything-server"},
    {"name": "SHA256SUMS.txt", "browser_download_url": "${BASE}/assets/SHA256SUMS.txt"}
  ]
}
JSON
}

run_update() {
  set +e
  # shellcheck disable=SC2016  # $1 and $2 are for the inner shell
  LAST_OUTPUT="$(env \
    EVERYTHING_API_BASE="$BASE" \
    EVERYTHING_REPO="test/repo" \
    EVERYTHING_RELEASES_DIR="$RELEASES_DIR" \
    EVERYTHING_CURRENT_LINK="$CURRENT_LINK" \
    EVERYTHING_BAD_TAGS_FILE="$BAD_TAGS_FILE" \
    EVERYTHING_DB_PATH="$DB_PATH" \
    EVERYTHING_BACKUP_DIR="$BACKUP_DIR" \
    EVERYTHING_DEPLOY_LOCK_FILE="$LOCK_FILE" \
    EVERYTHING_HEALTH_URL="$BASE/health" \
    EVERYTHING_HEALTH_TIMEOUT="1" \
    EVERYTHING_SYSTEMCTL="$STUB_DIR/systemctl" \
    EVERYTHING_SERVICE_NAME="everything-server" \
    SYSTEMCTL_LOG="$SYSTEMCTL_LOG" \
    SIMULATE_FAIL_TAG="$SIMULATE_FAIL_TAG" \
    SIMULATE_DB_LINK="$SIMULATE_DB_LINK" \
    SIMULATE_SNAPSHOT_LINK="$SIMULATE_SNAPSHOT_LINK" \
    bash -c 'ulimit -f "$1" && exec bash "$2"' limited "$FILE_SIZE_LIMIT" "$UPDATE_SH" 2>&1)"
  LAST_STATUS=$?
  set -e
  printf '%s\n' "$LAST_OUTPUT" >"$CASE_DIR/last-update.log"
}

current_target() {
  if [[ -L "$CURRENT_LINK" ]]; then
    readlink "$CURRENT_LINK"
  fi
}

init_db() {
  local path="$1"
  local marker="$2"
  python3 -I - "$path" "$marker" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    with conn:
        conn.execute("CREATE TABLE IF NOT EXISTS meta (key TEXT PRIMARY KEY, value TEXT NOT NULL)")
        conn.execute(
            "INSERT OR REPLACE INTO meta (key, value) VALUES ('marker', ?)",
            (sys.argv[2],),
        )
finally:
    conn.close()
PY
}

read_marker() {
  local path="$1"
  python3 -I - "$path" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    row = conn.execute("SELECT value FROM meta WHERE key = 'marker'").fetchone()
finally:
    conn.close()
print(row[0] if row else "")
PY
}

count_files() {
  local dir="$1"
  local pattern="$2"
  find "$dir" -maxdepth 1 -type f -name "$pattern" | wc -l | tr -d ' '
}

assert_bad_tag() {
  local tag="$1"
  if [[ ! -f "$BAD_TAGS_FILE" ]] || ! grep -Fxq -- "$tag" "$BAD_TAGS_FILE"; then
    fail "tag $tag was not recorded in $BAD_TAGS_FILE"
  fi
}

assert_not_bad_tag() {
  local tag="$1"
  if [[ -f "$BAD_TAGS_FILE" ]] && grep -Fxq -- "$tag" "$BAD_TAGS_FILE"; then
    fail "tag $tag should not be recorded in $BAD_TAGS_FILE"
  fi
}

echo "case: first install"
new_case "first-install"
reset_health
set_release "server-10" "false" "server-10 binary"
run_update
assert_status 0 "first install"
assert_eq "$RELEASES_DIR/server-10" "$(current_target)" "first install switches current symlink"
if [[ ! -x "$RELEASES_DIR/server-10/everything-server" ]]; then
  fail "first install did not install an executable binary"
fi
assert_has_line "$SYSTEMCTL_LOG" "start everything-server" "first install starts the service"
assert_eq "0" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "first install without a DB creates no backup"

echo "case: upgrade"
new_case "upgrade"
for n in {1..11}; do
  mkdir -p "$RELEASES_DIR/server-${n}"
done
ln -s "$RELEASES_DIR/server-11" "$CURRENT_LINK"
init_db "$DB_PATH" "old"
for n in {1..14}; do
  old_backup="$(printf '%s/everything-old%02d.db' "$BACKUP_DIR" "$n")"
  : >"$old_backup"
  touch -d "@$((1735689600 + n))" "$old_backup"
  old_snapshot="$(printf '%s/predeploy-old%02d.db' "$BACKUP_DIR" "$n")"
  : >"$old_snapshot"
  touch -d "@$((1735689600 + n))" "$old_snapshot"
done
reset_health
set_release "server-12" "false" "server-12 binary"
SIMULATE_FAIL_TAG=""
run_update
assert_status 0 "upgrade"
assert_eq "$RELEASES_DIR/server-12" "$(current_target)" "upgrade switches current symlink"
assert_eq "old" "$(read_marker "$DB_PATH")" "upgrade preserves database contents"
assert_eq "stop everything-server
start everything-server" "$(cat "$SYSTEMCTL_LOG")" "upgrade stops the service, then starts the new release"
if [[ ! -x "$RELEASES_DIR/server-12/everything-server" ]]; then
  fail "upgrade did not install the new executable binary"
fi
assert_eq "5" "$(find "$RELEASES_DIR" -mindepth 1 -maxdepth 1 -type d -name 'server-*' | wc -l | tr -d ' ')" \
  "upgrade keeps at most 5 releases"
if [[ -e "$RELEASES_DIR/server-7" || ! -d "$RELEASES_DIR/server-8" ]]; then
  fail "upgrade kept the wrong releases"
fi
assert_eq "14" "$(count_files "$BACKUP_DIR" 'everything-*.db')" "deploys never prune the daily backups"
assert_eq "14" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "upgrade keeps at most 14 pre-deploy snapshots"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'predeploy-*-server-12.db')" "upgrade saved a pre-upgrade backup"

echo "case: same version does nothing"
new_case "same-version"
mkdir -p "$RELEASES_DIR/server-20"
ln -s "$RELEASES_DIR/server-20" "$CURRENT_LINK"
init_db "$DB_PATH" "keep"
reset_health
set_release "server-20" "false" "server-20 binary"
SIMULATE_FAIL_TAG=""
run_update
assert_status 0 "same version"
assert_eq "$RELEASES_DIR/server-20" "$(current_target)" "same version leaves symlink unchanged"
assert_eq "keep" "$(read_marker "$DB_PATH")" "same version leaves database unchanged"
if [[ -f "$SYSTEMCTL_LOG" ]]; then
  fail "same version must not call systemctl"
fi
assert_eq "0" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "same version creates no backup"

echo "case: bad checksum is rejected"
new_case "bad-checksum"
mkdir -p "$RELEASES_DIR/server-30"
ln -s "$RELEASES_DIR/server-30" "$CURRENT_LINK"
init_db "$DB_PATH" "keep"
reset_health
zero_hash="$(printf '%064d' 0)"
set_release "server-31" "false" "server-31 binary" "${zero_hash}  everything-server"
SIMULATE_FAIL_TAG=""
run_update
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "bad checksum should be rejected with a non-zero exit"
fi
assert_eq "$RELEASES_DIR/server-30" "$(current_target)" "bad checksum leaves symlink unchanged"
assert_eq "keep" "$(read_marker "$DB_PATH")" "bad checksum leaves database unchanged"
if [[ -e "$RELEASES_DIR/server-31" ]]; then
  fail "bad checksum must not install the release"
fi
if [[ -f "$SYSTEMCTL_LOG" ]]; then
  fail "bad checksum must not touch the service"
fi
assert_bad_tag "server-31"
assert_eq "0" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "bad checksum creates no backup"

echo "case: failed health rolls back, restores database, and marks tag bad"
new_case "failed-health"
mkdir -p "$RELEASES_DIR/server-40"
ln -s "$RELEASES_DIR/server-40" "$CURRENT_LINK"
init_db "$DB_PATH" "old"
reset_health
touch "$SERVER_ROOT/health_fail"
set_release "server-41" "false" "server-41 binary"
SIMULATE_FAIL_TAG="server-41"
run_update
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "failed health should return a non-zero exit"
fi
assert_eq "$RELEASES_DIR/server-40" "$(current_target)" "failed health switches symlink back"
assert_eq "old" "$(read_marker "$DB_PATH")" "failed health restores the database backup"
if [[ -e "${DB_PATH}-wal" || -e "${DB_PATH}-shm" ]]; then
  fail "failed health restore must remove -wal and -shm"
fi
assert_bad_tag "server-41"
assert_eq "stop everything-server
start everything-server
stop everything-server
start everything-server" "$(cat "$SYSTEMCTL_LOG")" "failed health stops, restores, and starts the previous release"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "failed health keeps the pre-update backup"

echo "case: marked-bad tag is skipped"
reset_health
SIMULATE_FAIL_TAG=""
calls_before="$(wc -l <"$SYSTEMCTL_LOG" | tr -d ' ')"
run_update
assert_status 0 "marked-bad tag skipped"
assert_eq "$RELEASES_DIR/server-40" "$(current_target)" "marked-bad tag leaves symlink unchanged"
calls_after="$(wc -l <"$SYSTEMCTL_LOG" | tr -d ' ')"
assert_eq "$calls_before" "$calls_after" "marked-bad tag must not call systemctl"
assert_eq "1" "$(count_files "$BACKUP_DIR" 'predeploy-*.db')" "marked-bad tag creates no backup"

echo "case: drafts and other tags are ignored"
new_case "ignore-drafts-and-other-tags"
mkdir -p "$RELEASES_DIR/server-50"
ln -s "$RELEASES_DIR/server-50" "$CURRENT_LINK"
init_db "$DB_PATH" "keep"
reset_health
set_release "server-51" "true" "server-51 binary"
SIMULATE_FAIL_TAG=""
run_update
assert_status 0 "draft release ignored"
assert_eq "$RELEASES_DIR/server-50" "$(current_target)" "draft release leaves symlink unchanged"
if [[ -e "$RELEASES_DIR/server-51" ]]; then
  fail "draft release must not be installed"
fi
if [[ -f "$SYSTEMCTL_LOG" ]]; then
  fail "draft release must not call systemctl"
fi
assert_not_bad_tag "server-51"

set_release "v9.9.9" "false" "v9 release binary"
run_update
assert_status 0 "other release tag ignored"
assert_eq "$RELEASES_DIR/server-50" "$(current_target)" "other release tag leaves symlink unchanged"
if [[ -e "$RELEASES_DIR/v9.9.9" ]]; then
  fail "other release tag must not be installed"
fi
if [[ -f "$SYSTEMCTL_LOG" ]]; then
  fail "other release tag must not call systemctl"
fi
assert_not_bad_tag "v9.9.9"

echo "case: a release without assets is retried, not marked bad"
new_case "missing-assets"
mkdir -p "$RELEASES_DIR/server-60"
ln -s "$RELEASES_DIR/server-60" "$CURRENT_LINK"
init_db "$DB_PATH" "keep"
reset_health
printf '%s\n' '{"tag_name": "server-61", "draft": false, "assets": []}' >"$SERVER_ROOT/release.json"
SIMULATE_FAIL_TAG=""
run_update
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "a release without assets should exit non-zero"
fi
assert_eq "$RELEASES_DIR/server-60" "$(current_target)" "missing assets leaves symlink unchanged"
if [[ -f "$SYSTEMCTL_LOG" ]]; then
  fail "missing assets must not touch the service"
fi
assert_not_bad_tag "server-61"

echo "case: a failed snapshot restarts the running release"
new_case "snapshot-fails"
mkdir -p "$RELEASES_DIR/server-70"
ln -s "$RELEASES_DIR/server-70" "$CURRENT_LINK"
printf 'not a database, and long enough to have a header to reject\n%.0s' {1..10} >"$DB_PATH"
reset_health
set_release "server-71" "false" "server-71 binary"
SIMULATE_FAIL_TAG=""
run_update
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "a failed snapshot should exit non-zero"
fi
assert_eq "$RELEASES_DIR/server-70" "$(current_target)" "failed snapshot leaves symlink unchanged"
assert_eq "stop everything-server
start everything-server" "$(cat "$SYSTEMCTL_LOG")" "failed snapshot restarts the running release"
assert_not_bad_tag "server-71"

echo "case: rollback never writes through a symlink at the database path"
new_case "database-link"
mkdir -p "$RELEASES_DIR/server-80"
ln -s "$RELEASES_DIR/server-80" "$CURRENT_LINK"
init_db "$DB_PATH" "old"
init_db "$CASE_DIR/victim.db" "victim"
victim_sum="$(sha256sum "$CASE_DIR/victim.db")"
touch "$SERVER_ROOT/health_fail"
set_release "server-81" "false" "server-81 binary"
SIMULATE_FAIL_TAG="server-81"
SIMULATE_DB_LINK="$CASE_DIR/victim.db"
run_update
SIMULATE_DB_LINK=""
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "failed health should return a non-zero exit"
fi
assert_eq "$victim_sum" "$(sha256sum "$CASE_DIR/victim.db")" "rollback leaves the link target alone"
if [[ -L "$DB_PATH" || ! -f "$DB_PATH" ]]; then
  fail "rollback must put a regular file at the database path"
fi
assert_eq "old" "$(read_marker "$DB_PATH")" "rollback restores the database beside the link target"
assert_eq "600" "$(stat -c %a "$DB_PATH")" "restored database is private"

echo "case: rollback never reads through a symlink at the snapshot path"
new_case "snapshot-link"
mkdir -p "$RELEASES_DIR/server-82"
ln -s "$RELEASES_DIR/server-82" "$CURRENT_LINK"
init_db "$DB_PATH" "old"
printf 'only root may read this\n' >"$CASE_DIR/secret"
set_release "server-83" "false" "server-83 binary"
SIMULATE_FAIL_TAG="server-83"
SIMULATE_SNAPSHOT_LINK="$CASE_DIR/secret"
run_update
SIMULATE_SNAPSHOT_LINK=""
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "failed health should return a non-zero exit"
fi
if grep -qa 'only root may read this' "$DB_PATH"; then
  fail "rollback copied a file through a symlink into the database"
fi
assert_eq "only root may read this" "$(cat "$CASE_DIR/secret")" "the link target is unchanged"
assert_bad_tag "server-83"

echo "case: a database path that is a symlink is not deployed over"
new_case "linked-database"
mkdir -p "$RELEASES_DIR/server-84"
ln -s "$RELEASES_DIR/server-84" "$CURRENT_LINK"
init_db "$CASE_DIR/elsewhere.db" "keep"
ln -s "$CASE_DIR/elsewhere.db" "$DB_PATH"
reset_health
set_release "server-85" "false" "server-85 binary"
SIMULATE_FAIL_TAG=""
run_update
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "a symlinked database path should exit non-zero"
fi
assert_eq "$RELEASES_DIR/server-84" "$(current_target)" "symlinked database leaves the release unchanged"
assert_eq "0" "$(count_files "$BACKUP_DIR" 'predeploy-*')" "nothing is copied through the link"
assert_eq "stop everything-server
start everything-server" "$(cat "$SYSTEMCTL_LOG")" "the running release is restarted"

echo "case: a snapshot that runs out of space leaves no partial file"
new_case "snapshot-disk-full"
mkdir -p "$RELEASES_DIR/server-90"
ln -s "$RELEASES_DIR/server-90" "$CURRENT_LINK"
init_db "$DB_PATH" "keep"
python3 -I - "$DB_PATH" <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    with conn:
        conn.execute("INSERT INTO meta (key, value) VALUES ('bulk', hex(zeroblob(524288)))")
finally:
    conn.close()
PY
reset_health
set_release "server-91" "false" "server-91 binary"
SIMULATE_FAIL_TAG=""
FILE_SIZE_LIMIT=128
run_update
FILE_SIZE_LIMIT="unlimited"
if [[ "$LAST_STATUS" -eq 0 ]]; then
  fail "a snapshot that cannot be written should exit non-zero"
fi
assert_eq "0" "$(find "$BACKUP_DIR" -mindepth 1 | wc -l | tr -d ' ')" "no partial snapshot is left behind"
assert_eq "$RELEASES_DIR/server-90" "$(current_target)" "full disk leaves symlink unchanged"

echo "case: the ACL example opens the port install.sh serves on"
serve_port="$(sed -n 's/.*tailscale serve --bg --https=\([0-9]*\).*/\1/p' "$TEST_DIR/install.sh")"
python3 -I - "$TEST_DIR/../tailscale-acl.example.json" "$serve_port" <<'PY' || fail "ACL example port differs from install.sh"
import json
import sys

with open(sys.argv[1], encoding="utf-8") as fh:
    acl = json.load(fh)
served = f"tag:everything:{sys.argv[2]}"
if not all(rule["dst"] == [served] for rule in acl["acls"]):
    raise SystemExit("an ACL rule opens another port")
for test in acl["tests"]:
    if served not in test.get("accept", []) + test.get("deny", []):
        raise SystemExit(f"ACL test for {test['src']} does not cover the served port")
PY

echo "All ops/deploy/test-update.sh cases passed."
