# Pull-Based Server Deploy (`everything-server`)

`everything-server` is deployed by a timer on the server host that pulls the
latest GitHub release. GitHub never holds an SSH key or any VPS secret, and no
inbound connection to the server host is required.

## Files

- `ops/deploy/update.sh` — the updater run on the host (root)
- `ops/deploy/install.sh` — idempotent one-time installer (root)
- `ops/deploy/test-update.sh` — end-to-end tests against a local fake release
  server, stubbed `systemctl`, and fake health endpoint
- `ops/systemd/everything-server.service` — runs `/opt/everything/current/everything-server`
- `ops/systemd/everything-update.service` / `.timer` — pull check every 5 minutes
- `ops/systemd/everything-backup.service` / `.timer` — daily local SQLite backup

## Install on the host

On the server host (Ubuntu 24.04 aarch64), from a checkout of this repository:

```bash
sudo bash ops/deploy/install.sh
```

`install.sh` is idempotent. It creates the `everything` system user, directories
(`/var/lib/everything` and `/var/backups/everything`, owned by `everything`,
mode `0700`), installs units into `/etc/systemd/system`, installs scripts into
`/usr/local/lib/everything/`, enables the timers, and runs the first update.

After it finishes, run the command it prints once (the installer does not run
it):

```bash
tailscale serve --bg --https=8443 http://127.0.0.1:8788
```

## What auto-deploy does

Every 5 minutes `everything-update.timer` runs `update.sh` as root:

1. Takes an exclusive `flock` (a concurrent run skips cleanly).
2. Reads the latest published release from the GitHub API
   (`/repos/fromsukong/everything/releases/latest`).
3. Accepts only tags matching `server-<n>` that are not drafts, are newer than
   the installed release number, and are not listed in `/opt/everything/bad-tags`.
4. Downloads `everything-server` and `SHA256SUMS.txt` into a temporary
   directory and verifies the SHA-256 checksum.
5. Installs into `/opt/everything/releases/<tag>/`.
6. Stops `everything-server` (devices retry from their outbox meanwhile).
7. If `/var/lib/everything/everything.db` exists, snapshots it into
   `/var/backups/everything/predeploy-<time>-<tag>.db` with Python's `sqlite3`
   backup API.
8. Atomically switches `/opt/everything/current` to the new release.
9. Starts `everything-server` and polls `http://127.0.0.1:8788/health` for up
   to 30 seconds.

A database path that is a symlink is never deployed over. Rollback does not follow
a symlink either: it renames the restored file over the database name.

If anything fails between the stop and the switch, the running release is started
again. If the new release fails to start or to answer `/health`, the updater
stops it, switches the symlink back, restores the pre-deploy snapshot (removing
`-wal` and `-shm` first), starts the previous release, appends the failed tag to
`/opt/everything/bad-tags`, and exits non-zero. A checksum mismatch marks the tag
bad without touching the service. A release whose assets are not there yet is
tried again on the next run.

Retention: the newest 5 `server-*` release directories, the newest 14
pre-deploy snapshots (`predeploy-*.db`) and, separately, the newest 14 daily
backups (`everything-*.db`). Off-site encrypted Drive upload (keep 30) is
built; it is active only after `ops/backup-setup.sh` has been run on the server
— see [../backup-runbook.md](../backup-runbook.md).

Changes to `ops/` are not auto-deployed: run `install.sh` again to pick them up.

### Environment overrides

All paths and external inputs can be overridden for tests:

| Variable | Default |
| :--- | :--- |
| `EVERYTHING_REPO` | `fromsukong/everything` |
| `EVERYTHING_API_BASE` | `https://api.github.com` |
| `EVERYTHING_RELEASES_DIR` | `/opt/everything/releases` |
| `EVERYTHING_CURRENT_LINK` | `/opt/everything/current` |
| `EVERYTHING_BAD_TAGS_FILE` | `/opt/everything/bad-tags` |
| `EVERYTHING_DB_PATH` | `/var/lib/everything/everything.db` |
| `EVERYTHING_BACKUP_DIR` | `/var/backups/everything` |
| `EVERYTHING_DEPLOY_LOCK_FILE` | `/run/lock/everything-update.lock` |
| `EVERYTHING_HEALTH_URL` | `http://127.0.0.1:8788/health` |
| `EVERYTHING_HEALTH_TIMEOUT` | `30` |
| `EVERYTHING_SYSTEMCTL` | `systemctl` |
| `EVERYTHING_SERVICE_NAME` | `everything-server` |

## Manual rollback

List installed releases:

```bash
ls -1 /opt/everything/releases
```

Roll back by hand (service stopped while restoring the database):

```bash
sudo systemctl stop everything-server

# Point the current symlink back to the previous release tag.
sudo ln -s /opt/everything/releases/server-<previous> /opt/everything/current.manual
sudo mv -Tf /opt/everything/current.manual /opt/everything/current

# Restore the matching pre-update database snapshot, if needed.
sudo rm -f /var/lib/everything/everything.db-wal /var/lib/everything/everything.db-shm
sudo cp /var/backups/everything/predeploy-<timestamp>-server-<n>.db \
  /var/lib/everything/everything.db
sudo chown everything:everything /var/lib/everything/everything.db
sudo chmod 0600 /var/lib/everything/everything.db

sudo systemctl start everything-server
curl -fsS http://127.0.0.1:8788/health
```

The auto-updater would redeploy a newer release on its next run. To pin the
rollback, either record the unwanted tag in `/opt/everything/bad-tags` (one tag
per line):

```bash
echo server-<unwanted> | sudo tee -a /opt/everything/bad-tags
```

or pause the timer while you investigate:

```bash
sudo systemctl disable --now everything-update.timer
```

## Issue a token as the service user

Run the server binary as the `everything` service user against its database:

```bash
sudo -u everything \
  env EVERYTHING_DB_PATH=/var/lib/everything/everything.db \
  /opt/everything/current/everything-server issue-token <label> <scopes>
```

Replace `<label>` with a device/agent name and `<scopes>` with a comma-separated
scope list (for example `read:para,read:calendar,read:tasks`). The command
prints the token once; only its SHA-256 hash is stored in SQLite.

## Test

```bash
bash ops/deploy/test-update.sh
bash ops/test-backup.sh
shellcheck ops/deploy/update.sh ops/deploy/install.sh ops/deploy/test-update.sh ops/everything-backup.sh ops/backup-setup.sh ops/test-backup.sh
```
