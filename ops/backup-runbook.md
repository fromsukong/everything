# Backup & Restore Runbook (`everything`)

Target host: `<oracle-vps>` (`aarch64`, Tailscale-only `tag:everything` node).

## Current state: local backups only, no off-server copy

There is **no off-server copy yet**. Backups are only on the server host under
`/var/backups/everything/`. If the host's disk is lost, the backups are lost
with it. Off-site encrypted upload is future work and is not implemented.

## What runs today

- `everything-backup.timer` runs `everything-backup.service` daily at
  `03:30 Asia/Bangkok` (with up to 15 minutes of randomized delay).
- `everything-backup.sh` snapshots `/var/lib/everything/everything.db` with
  Python's `sqlite3` backup API (consistent with WAL; never copies a raw `.db`
  without `-wal`) into `/var/backups/everything/everything-<UTC timestamp>.db`.
- The updater (`ops/deploy/update.sh`) also writes a pre-deploy snapshot
  `predeploy-<timestamp>-server-<n>.db` before switching releases and
  restoring on failure.
- Retention keeps the newest **14** daily `everything-*.db` snapshots and,
  separately, the newest **14** `predeploy-*.db` snapshots in
  `/var/backups/everything/` (mode `0700`, owned by `everything`).
- Backups are unencrypted local files protected by file permissions only.

Both scripts are installed into `/usr/local/lib/everything/` by
`ops/deploy/install.sh`; see [deploy/README.md](deploy/README.md).

## Verification checklist

```bash
systemctl list-timers everything-backup.timer everything-update.timer
journalctl -u everything-backup.service -n 30
ls -lh /var/backups/everything/
```

You should see the timer scheduled, a recent `Backup created:` line, and a
non-zero newest `everything-*.db` file.

## Restore procedure

Run on the server host as root with the service stopped:

```bash
sudo systemctl stop everything-server

# 1. Optionally verify the snapshot's SQLite integrity first.
python3 -I - /var/backups/everything/<snapshot>.db <<'PY'
import sqlite3
import sys

conn = sqlite3.connect(sys.argv[1])
try:
    print(conn.execute("PRAGMA integrity_check").fetchone()[0])
finally:
    conn.close()
PY

# 2. Remove stale WAL/SHM files and move the current database aside.
sudo rm -f /var/lib/everything/everything.db-wal /var/lib/everything/everything.db-shm
sudo mv /var/lib/everything/everything.db /var/lib/everything/everything.db.before-restore

# 3. Install the verified backup with the service user's ownership and mode.
sudo install -m 0600 -o everything -g everything \
  /var/backups/everything/<snapshot>.db /var/lib/everything/everything.db

# 4. Start the service and verify health.
sudo systemctl start everything-server
curl -fsS http://127.0.0.1:8788/health
```

## Off-site copies (not yet implemented)

When off-site backups are added later, they must be encrypted before leaving
the host (for example `age` using a public recipient only) and uploaded with a
separate `drive.file` token to `0 PARA/2 Area/Everything/backups`. Never store
a private encryption key on `<oracle-vps>`. Until that work lands, do not
assume any off-server copy exists.
