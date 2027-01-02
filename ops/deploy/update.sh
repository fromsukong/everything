#!/usr/bin/env bash
# Pull-based deployment of everything-server.
#
# Reads the latest published GitHub release, accepts only tags matching
# server-<n> where n is newer than the installed release and not marked bad,
# verifies and installs the binary, snapshots the SQLite database, atomically
# switches the current symlink, restarts the service, and polls /health.
# On failure it switches back, restores the database snapshot, and records the
# tag as bad.
#
# All paths and external commands below can be overridden with environment
# variables for tests; see the defaults.
set -euo pipefail

REPO="${EVERYTHING_REPO:-fromsukong/everything}"
API_BASE="${EVERYTHING_API_BASE:-https://api.github.com}"
RELEASES_DIR="${EVERYTHING_RELEASES_DIR:-/opt/everything/releases}"
CURRENT_LINK="${EVERYTHING_CURRENT_LINK:-/opt/everything/current}"
BAD_TAGS_FILE="${EVERYTHING_BAD_TAGS_FILE:-/opt/everything/bad-tags}"
DB_PATH="${EVERYTHING_DB_PATH:-/var/lib/everything/everything.db}"
BACKUP_DIR="${EVERYTHING_BACKUP_DIR:-/var/backups/everything}"
LOCK_FILE="${EVERYTHING_DEPLOY_LOCK_FILE:-/run/lock/everything-update.lock}"
HEALTH_URL="${EVERYTHING_HEALTH_URL:-http://127.0.0.1:8788/health}"
HEALTH_TIMEOUT="${EVERYTHING_HEALTH_TIMEOUT:-30}"
SYSTEMCTL="${EVERYTHING_SYSTEMCTL:-systemctl}"
SERVICE_NAME="${EVERYTHING_SERVICE_NAME:-everything-server}"
RELEASE_RETENTION="${EVERYTHING_RELEASE_RETENTION:-5}"
BACKUP_RETENTION="${EVERYTHING_BACKUP_RETENTION:-14}"

API_BASE="${API_BASE%/}"

log() {
  printf '[everything-update] %s\n' "$*"
}

die() {
  printf '[everything-update] ERROR: %s\n' "$*" >&2
  exit 1
}

mark_bad() {
  local tag="$1"
  local dir
  dir="$(dirname "$BAD_TAGS_FILE")"
  mkdir -p "$dir"
  if ! grep -Fxq -- "$tag" "$BAD_TAGS_FILE" 2>/dev/null; then
    printf '%s\n' "$tag" >>"$BAD_TAGS_FILE"
  fi
}

prune_releases() {
  local releases=()
  local old
  if [[ ! -d "$RELEASES_DIR" ]]; then
    return 0
  fi
  mapfile -t releases < <(
    find "$RELEASES_DIR" -mindepth 1 -maxdepth 1 -type d -name 'server-*' -printf '%f\n' \
      | grep -E '^server-[1-9][0-9]*$' \
      | sort -t- -k2,2nr
  )
  if (( ${#releases[@]} > RELEASE_RETENTION )); then
    for old in "${releases[@]:RELEASE_RETENTION}"; do
      rm -rf -- "${RELEASES_DIR:?}/${old}"
    done
  fi
}

prune_backups() {
  local backups=()
  local old
  if [[ ! -d "$BACKUP_DIR" ]]; then
    return 0
  fi
  mapfile -t backups < <(
    find "$BACKUP_DIR" -maxdepth 1 -type f -name 'predeploy-*.db' -printf '%T@ %p\n' \
      | sort -rn \
      | cut -d' ' -f2-
  )
  if (( ${#backups[@]} > BACKUP_RETENTION )); then
    for old in "${backups[@]:BACKUP_RETENTION}"; do
      rm -f -- "$old"
    done
  fi
}

# Root restores into a directory the service user owns, so it must not follow a link there:
# O_NOFOLLOW for the snapshot, a new file for the copy, and a rename over the database name.
restore_database() {
  python3 -I - "$1" "$2" <<'PY'
import os
import shutil
import sys
import tempfile

source, target = sys.argv[1:3]
parent = os.path.dirname(os.path.abspath(target))
owner = os.stat(parent)
with os.fdopen(os.open(source, os.O_RDONLY | os.O_NOFOLLOW), "rb") as src:
    fd, temp = tempfile.mkstemp(prefix=".restore-", dir=parent)
    try:
        with os.fdopen(fd, "wb") as dst:
            shutil.copyfileobj(src, dst)
            dst.flush()
            os.fchown(dst.fileno(), owner.st_uid, owner.st_gid)
            os.fsync(dst.fileno())
        os.replace(temp, target)
    finally:
        if os.path.lexists(temp):
            os.unlink(temp)
PY
}

# Serialize updates. A concurrent timer run simply exits cleanly.
mkdir -p "$(dirname "$LOCK_FILE")"
exec 9>"$LOCK_FILE"
if ! flock -n 9; then
  log "another update is already running; skipping"
  exit 0
fi

tmp="$(mktemp -d)"
prev_target=""
service_stopped=0
db_partial=""
# shellcheck disable=SC2317,SC2329  # run by the EXIT trap
cleanup() {
  # A failure between stopping the service and switching releases must not leave it down.
  if (( service_stopped == 1 )) && [[ -n "$prev_target" ]]; then
    "$SYSTEMCTL" start "$SERVICE_NAME" || log "warning: failed to restart ${SERVICE_NAME}"
  fi
  if [[ -n "$db_partial" ]]; then
    rm -f -- "$db_partial" "${db_partial}-journal"
  fi
  rm -rf -- "$tmp"
}
trap cleanup EXIT

mkdir -p "$tmp/download"

release_json="$tmp/release.json"
if ! curl -fsSL --connect-timeout 10 --retry 2 \
  "${API_BASE}/repos/${REPO}/releases/latest" -o "$release_json"; then
  die "failed to fetch the latest release from ${API_BASE}/repos/${REPO}/releases/latest"
fi

python3 -I - "$release_json" >"$tmp/meta" <<'PY'
import json
import sys

with open(sys.argv[1], encoding="utf-8") as fh:
    release = json.load(fh)
if not isinstance(release, dict):
    raise SystemExit("release metadata is not a JSON object")
assets = {}
for asset in release.get("assets") or []:
    if isinstance(asset, dict):
        name = asset.get("name")
        url = asset.get("browser_download_url")
        if isinstance(name, str) and isinstance(url, str):
            assets[name] = url
tag = release.get("tag_name")
print(tag if isinstance(tag, str) else "")
print("1" if release.get("draft") is True else "0")
print(assets.get("everything-server", ""))
print(assets.get("SHA256SUMS.txt", ""))
PY

mapfile -t meta <"$tmp/meta"
tag="${meta[0]:-}"
draft="${meta[1]:-}"
binary_url="${meta[2]:-}"
sums_url="${meta[3]:-}"

if [[ "$draft" == "1" ]]; then
  log "latest release is a draft; nothing to do"
  exit 0
fi

if [[ "$tag" =~ ^server-([1-9][0-9]*)$ ]]; then
  release_num="${BASH_REMATCH[1]}"
else
  log "latest release tag '${tag}' is not server-<n>; nothing to do"
  exit 0
fi

installed_num=0
if [[ -L "$CURRENT_LINK" ]]; then
  prev_target="$(readlink "$CURRENT_LINK")"
  prev_base="$(basename "$prev_target")"
  if [[ "$prev_base" =~ ^server-([1-9][0-9]*)$ ]]; then
    installed_num="${BASH_REMATCH[1]}"
  fi
fi

if (( release_num <= installed_num )); then
  log "installed release is server-${installed_num}; latest is ${tag}; nothing to do"
  exit 0
fi

if [[ -f "$BAD_TAGS_FILE" ]] && grep -Fxq -- "$tag" "$BAD_TAGS_FILE"; then
  log "release ${tag} is marked bad; skipping"
  exit 0
fi

if [[ -z "$binary_url" || -z "$sums_url" ]]; then
  die "release ${tag} is missing the everything-server or SHA256SUMS.txt asset"
fi

log "downloading ${tag}"
if ! curl -fsSL --connect-timeout 10 --retry 2 "$binary_url" -o "$tmp/download/everything-server"; then
  die "failed to download everything-server for ${tag}"
fi
if ! curl -fsSL --connect-timeout 10 --retry 2 "$sums_url" -o "$tmp/download/SHA256SUMS.txt"; then
  die "failed to download SHA256SUMS.txt for ${tag}"
fi

if ! grep -Eq '^[0-9a-f]{64} [ *]everything-server$' "$tmp/download/SHA256SUMS.txt"; then
  mark_bad "$tag"
  die "SHA256SUMS.txt for ${tag} has no checksum for everything-server"
fi
if ! (cd "$tmp/download" && sha256sum --strict -c SHA256SUMS.txt >/dev/null); then
  mark_bad "$tag"
  die "checksum verification failed for ${tag}"
fi

log "installing ${tag} into ${RELEASES_DIR}/${tag}"
release_dir="${RELEASES_DIR}/${tag}"
mkdir -p "$release_dir"
install -m 0755 "$tmp/download/everything-server" "$release_dir/everything-server"
install -m 0644 "$tmp/download/SHA256SUMS.txt" "$release_dir/SHA256SUMS.txt"

# Stop before the snapshot, so a rollback cannot drop a write made after it.
# Devices retry from their outbox while the server is down for these seconds.
if ! "$SYSTEMCTL" stop "$SERVICE_NAME"; then
  die "failed to stop ${SERVICE_NAME}; nothing was changed"
fi
service_stopped=1

stamp="$(date -u +%Y%m%dT%H%M%SZ)"
db_existed=0
db_backup=""
if [[ -L "$DB_PATH" ]]; then
  die "${DB_PATH} is a symlink; refusing to deploy"
fi
if [[ -f "$DB_PATH" ]]; then
  db_existed=1
  db_backup="$BACKUP_DIR/predeploy-${stamp}-${tag}.db"
  mkdir -p "$BACKUP_DIR"
  find "$BACKUP_DIR" -maxdepth 1 -type f -name 'predeploy-*.partial*' -delete
  # Copied under a name retention never counts, and renamed only once it is complete.
  db_partial="$(mktemp "$BACKUP_DIR/predeploy-XXXXXX.partial")"
  if ! python3 -I - "$DB_PATH" "$db_partial" <<'PY'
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
  then
    die "failed to back up ${DB_PATH}"
  fi
  chmod 0600 "$db_partial"
  if ! mv -fT -- "$db_partial" "$db_backup"; then
    die "failed to save ${db_backup}"
  fi
  db_partial=""
  prune_backups
fi

mkdir -p "$(dirname "$CURRENT_LINK")"
new_link="${CURRENT_LINK}.new.$$"
rm -f -- "$new_link"
ln -s "$release_dir" "$new_link"
if ! mv -Tf -- "$new_link" "$CURRENT_LINK"; then
  rm -f -- "$new_link"
  die "failed to switch ${CURRENT_LINK} to ${tag}"
fi

service_stopped=0
log "starting ${SERVICE_NAME} on ${tag}"
healthy=0
if ! "$SYSTEMCTL" start "$SERVICE_NAME"; then
  log "service start failed for ${tag}"
else
  deadline=$(($(date +%s) + HEALTH_TIMEOUT))
  while true; do
    if curl -fsS --max-time 2 "$HEALTH_URL" >/dev/null 2>&1; then
      healthy=1
      break
    fi
    if (($(date +%s) >= deadline)); then
      break
    fi
    sleep 0.5
  done
  if (( healthy == 0 )); then
    log "health check ${HEALTH_URL} failed for ${tag}"
  fi
fi

if (( healthy == 1 )); then
  prune_releases
  log "deployed ${tag}"
  exit 0
fi

# Roll back: switch the symlink back, stop the service, restore the database
# snapshot (dropping stale WAL/SHM files), restart the previous release, and
# record the failed tag so the timer does not retry it every 5 minutes.
log "rolling back ${tag}" >&2
if ! "$SYSTEMCTL" stop "$SERVICE_NAME"; then
  log "warning: systemctl stop ${SERVICE_NAME} failed during rollback"
fi

if [[ -n "$prev_target" ]]; then
  if ! {
    rm -f -- "$new_link"
    ln -s "$prev_target" "$new_link"
    mv -Tf -- "$new_link" "$CURRENT_LINK"
  }; then
    log "warning: failed to restore ${CURRENT_LINK} to ${prev_target}"
  fi
else
  rm -f -- "$CURRENT_LINK"
fi

rm -f -- "${DB_PATH}-wal" "${DB_PATH}-shm"
if [[ -n "$db_backup" && -f "$db_backup" ]]; then
  if [[ -L "$DB_PATH" ]]; then
    log "error: ${DB_PATH} became a symlink; replacing the link, leaving its target alone"
  fi
  if ! restore_database "$db_backup" "$DB_PATH"; then
    log "error: failed to restore ${DB_PATH} from ${db_backup}"
  fi
elif (( db_existed == 0 )); then
  rm -f -- "$DB_PATH"
fi

mark_bad "$tag"

if [[ -n "$prev_target" ]]; then
  if ! "$SYSTEMCTL" start "$SERVICE_NAME"; then
    log "warning: failed to start the previous release after rollback"
  fi
fi

die "deployment of ${tag} failed; rolled back and marked ${tag} bad"
