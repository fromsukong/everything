#!/usr/bin/env bash
# Idempotent one-time installer for pull-based deployment of everything-server.
# Run as root from a checkout of this repository on the target host.
set -euo pipefail

if (( EUID != 0 )); then
  echo "ERROR: run install.sh as root" >&2
  exit 1
fi

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
SYSTEMCTL="${EVERYTHING_SYSTEMCTL:-systemctl}"

# System user and group.
if ! getent group everything >/dev/null; then
  groupadd --system everything
fi
if ! id -u everything >/dev/null 2>&1; then
  useradd --system --gid everything --home-dir /var/lib/everything \
    --shell /usr/sbin/nologin --no-create-home everything
fi

# Directories.
install -d -m 0755 -o root -g root /opt/everything /opt/everything/releases
install -d -m 0700 -o everything -g everything /var/lib/everything
install -d -m 0700 -o everything -g everything /var/backups/everything
install -d -m 0755 -o root -g root /usr/local/lib/everything

# Scripts.
install -m 0755 -o root -g root "$REPO_ROOT/ops/deploy/update.sh" \
  /usr/local/lib/everything/update.sh
install -m 0755 -o root -g root "$REPO_ROOT/ops/everything-backup.sh" \
  /usr/local/lib/everything/everything-backup.sh
install -m 0755 -o root -g root "$REPO_ROOT/ops/backup-setup.sh" \
  /usr/local/lib/everything/backup-setup.sh

# Systemd units.
install -m 0644 -o root -g root "$REPO_ROOT/ops/systemd/everything-server.service" \
  /etc/systemd/system/everything-server.service
install -m 0644 -o root -g root "$REPO_ROOT/ops/systemd/everything-update.service" \
  /etc/systemd/system/everything-update.service
install -m 0644 -o root -g root "$REPO_ROOT/ops/systemd/everything-update.timer" \
  /etc/systemd/system/everything-update.timer
install -m 0644 -o root -g root "$REPO_ROOT/ops/systemd/everything-backup.service" \
  /etc/systemd/system/everything-backup.service
install -m 0644 -o root -g root "$REPO_ROOT/ops/systemd/everything-backup.timer" \
  /etc/systemd/system/everything-backup.timer

"$SYSTEMCTL" daemon-reload
"$SYSTEMCTL" enable everything-server.service
"$SYSTEMCTL" enable --now everything-update.timer everything-backup.timer

# Run the first update now.
/usr/local/lib/everything/update.sh

echo
echo "Installation complete."
echo "Run this once (not executed by install.sh) to expose the API on your tailnet:"
echo "  tailscale serve --bg --https=8443 http://127.0.0.1:8788"
