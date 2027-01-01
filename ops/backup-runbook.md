# Backup & Restore Runbook (`everything`)

Target host: `<oracle-vps>` (`aarch64`, Tailscale-only `tag:everything` node).

## Principles

1. **Never copy a raw `.db` file without `-wal`.** Copying SQLite files while WAL writes are active produces corrupt or incomplete backups. Always snapshot via SQLite `VACUUM INTO '<temp-file>'`.
2. **Encrypt before leaving the host.** Compress with `zstd`, then encrypt with **`age` using the public recipient key only** (`backup-recipient.pub`). The server **never** holds a private `age` key.
3. **Litestream v0.5 notice:** Litestream v0.5 removed built-in `age` encryption support. If you add continuous Litestream replication later, encrypt separately before uploading off-host (do not assume Litestream encrypts backups natively).
4. **Separate backup OAuth token:** Upload `.db.zst.age` archives using a dedicated Google OAuth token restricted to the **`drive.file`** scope (can only see files it created), targeting **`0 PARA/2 Area/Everything/backups`** (folder ID supplied via env var, never hardcoded in git). Keep the indexing token (`drive.readonly`) completely separate.
5. **Two offline private keys:** Keep **2 offline copies** of the private `age` identity key (e.g., encrypted password manager + offline hardware/paper recovery backup). Never commit keys, never store them on `<oracle-vps>`, and never put them inside Drive `0 PARA`.

## Operational Prerequisites

- **Tailscale node key expiry:** Disable key expiry on the `tag:everything` node (tagged nodes do not expire by default) and enforce the tag-based default-deny ACL from `ops/tailscale-acl.example.json`.
- **Google OAuth consent screen:** Switch the OAuth app status to **"In production"** so refresh tokens do not expire every 7 days.
- **Systemd credentials:** Provision secrets via `systemd-creds encrypt` into `/etc/credstore.encrypted/` for `LoadCredentialEncrypted=`.

## Enabling Nightly Backups

```bash
# Install recipient public key (NOT the private key)
sudo install -d -m 0750 -o root -g everything /etc/everything
sudo install -m 0640 -o root -g everything backup-recipient.pub /etc/everything/backup-recipient.pub

# Install backup script, unit files, and enable timer
sudo install -m 0750 -o root -g everything ops/everything-backup.sh /usr/local/libexec/everything-backup.sh
sudo cp ops/systemd/everything-backup.service ops/systemd/everything-backup.timer /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now everything-backup.timer
```

Attach your off-host uploader step (using the separate `drive.file` token for `0 PARA/2 Area/Everything/backups`) as an `ExecStartPost=` drop-in override once OAuth credentials are provisioned.

## Restore Procedure (and Quarterly Drill)

Run quarterly into a temporary directory on a trusted machine holding one offline private key:

```bash
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT

# 1. Decrypt and decompress
age -d -i /path/to/offline-age-key.txt /path/to/everything-YYYYMMDDTHHMMSSZ.db.zst.age \
  | zstd -d -o "$WORK/restore.db"

# 2. Verify SQLite integrity and row counts
sqlite3 "$WORK/restore.db" "PRAGMA integrity_check;"
sqlite3 "$WORK/restore.db" "SELECT 'para_items', count(*) FROM para_items UNION ALL SELECT 'tasks', count(*) FROM tasks UNION ALL SELECT 'ingest_events', count(*) FROM ingest_events;"
```

To restore onto `<oracle-vps>`:
1. Stop `everything-server` (`sudo systemctl stop everything-server`).
2. Move the existing DB files (`everything.db`, `-wal`, `-shm`) aside as a timestamped safety copy.
3. Install the verified `restore.db` as `/var/lib/everything/everything.db` (`0600`, owner `everything:everything`).
4. Start `everything-server` and verify `GET http://127.0.0.1:8788/health`.

## Routine Verification Checklist

- `systemctl list-timers everything-backup.timer` shows a recent run and next scheduled time (`03:30 Asia/Bangkok`).
- `journalctl -u everything-backup.service -n 30` shows `Backup created:` with no errors.
- Latest `.db.zst.age` artifact exists in `0 PARA/2 Area/Everything/backups` and is non-zero in size.
