# Backup & Restore Runbook (`everything`)

Target host: `<oracle-vps>` (`aarch64`, Tailscale-only `tag:everything` node).

## Current state

Local daily snapshots and off-site encrypted upload are both implemented in
`ops/everything-backup.sh`. **Off-site upload is active only after
`ops/backup-setup.sh` has been run on the server.** Until then, only local
snapshots exist under `/var/backups/everything/` and the script prints one line
saying off-site backup is not configured and exits 0.

## What runs

- `everything-backup.timer` runs `everything-backup.service` daily at
  `03:30 Asia/Bangkok` (with up to 15 minutes of randomized delay).
- `everything-backup.sh` snapshots `/var/lib/everything/everything.db` with
  Python's `sqlite3` backup API (consistent with WAL; never copies a raw `.db`
  without `-wal`) into `/var/backups/everything/everything-<UTC timestamp>.db`.
- Local retention keeps the newest **14** daily `everything-*.db` snapshots and,
  separately, `ops/deploy/update.sh` keeps the newest **14** `predeploy-*.db`
  snapshots in `/var/backups/everything/` (mode `0700`, owned by `everything`).
- When configured via `ops/backup-setup.sh` (`AGE_RECIPIENT` and
  `RCLONE_CONFIG` loaded by drop-in
  `/etc/systemd/system/everything-backup.service.d/offsite.conf`), the script:
  1. Compresses the snapshot with `zstd` and encrypts it with
     `age -r "$AGE_RECIPIENT"` into a private temp file named
     `everything-<UTC timestamp>.db.zst.age`.
  2. Uploads only that `.age` file with `rclone copyto` to
     `everything-drive:<name>`.
  3. Verifies the remote file exists with the exact same byte size.
  4. Deletes the temp file (via trap, on both success and failure).
  5. Keeps the newest **30** remote files matching `everything-*.db.zst.age`,
     removing older ones one by one with `rclone deletefile` (never touches
     unrelated files; a retention error warns without failing the run).
- The rclone config is encrypted at rest with `systemd-creds` under
  `/etc/everything/credstore/rclone-config.cred` and loaded via
  `LoadCredentialEncrypted=`. Only the public `age1...` recipient lives on the
  server (in `/etc/everything/backup.env`).

Scripts are installed into `/usr/local/lib/everything/` by
`ops/deploy/install.sh`; see [deploy/README.md](deploy/README.md).

## Set up off-site encrypted backups (one-time)

### 1. Create the `age` key pair on your own computer

Do **not** generate or store the private key on `<oracle-vps>`.

```bash
age-keygen -o everything-backup-key.txt
```

- Copy only the `public key: age1...` line to give to the server in step 3.
- Keep **two offline copies** of `everything-backup-key.txt` (for example,
  password manager attachment + encrypted USB / offline drive). Losing this file
  makes every remote backup permanently unreadable.

### 2. Create the Google Drive remote (`drive.file` scope)

On your own computer, open an SSH session with port `53682` forwarded for
rclone's headless OAuth callback:

```bash
ssh -L 53682:127.0.0.1:53682 <user>@<oracle-vps>
```

On the server, install `rclone` (if missing) and configure a dedicated remote
named `everything-drive` in a temporary file:

```bash
sudo apt-get update && sudo apt-get install -y rclone
rclone config --config /tmp/everything-rclone.conf
```

Follow the prompts:

- `n` — new remote
- name: `everything-drive`
- storage: `drive` (Google Drive)
- `client_id` / `client_secret`: leave blank for rclone defaults, or use your
  own Google Cloud OAuth desktop app client with consent screen status set to
  **"In production"** (avoids 7-day refresh-token expiry).
- `scope`: select **`drive.file`** (access to files created by rclone only)
- `root_folder_id`: leave blank for now
- `use_auto_config`: `y` — open the printed `http://127.0.0.1:53682/...` URL on
  your computer to complete sign-in through the SSH tunnel
- save and quit (`q`)

Restrict permissions immediately:

```bash
chmod 0600 /tmp/everything-rclone.conf
```

Because `drive.file` can only see files and folders that rclone itself created,
create the `backups` folder with rclone, grab its folder ID, and pin
`root_folder_id` to it:

```bash
# Create the folder via rclone so drive.file owns it.
rclone mkdir --config /tmp/everything-rclone.conf everything-drive:backups

# Print the folder ID.
FOLDER_ID="$(rclone lsjson --config /tmp/everything-rclone.conf --dirs-only everything-drive: \
  | python3 -c 'import json,sys; print(next(x["ID"] for x in json.load(sys.stdin) if x["Name"]=="backups"))')"
echo "$FOLDER_ID"

# Pin root_folder_id to that folder (if prompted to refresh the token, answer n).
rclone config update --config /tmp/everything-rclone.conf \
  everything-drive root_folder_id "$FOLDER_ID"

# Sanity check: should succeed with empty output.
rclone lsf --config /tmp/everything-rclone.conf everything-drive:
```

Now open the Google Drive web UI and drag that newly created `backups` folder
into `0 PARA/1 Project/Everything/`. Moving a folder in Drive does not change its
folder ID, so rclone keeps writing to `0 PARA/1 Project/Everything/backups`.

### 3. Run the setup script on the server

```bash
sudo /usr/local/lib/everything/backup-setup.sh \
  --age-recipient age1... \
  --rclone-config /tmp/everything-rclone.conf \
  --remove-source
```

What this does (idempotent — safe to re-run to rotate the config or recipient):

- Validates the `age1...` public recipient (never echoes it on error) and checks
  that the rclone config contains `[everything-drive]` (never prints its
  contents).
- Installs `age` via `apt-get` if missing.
- Writes `AGE_RECIPIENT` to `/etc/everything/backup.env` (`0600`, `root:root`).
- Encrypts the rclone config with `systemd-creds` into
  `/etc/everything/credstore/rclone-config.cred` (`0600`, `root:root`).
- Writes `/etc/systemd/system/everything-backup.service.d/offsite.conf`.
- Runs `systemctl daemon-reload`, starts `everything-backup.service` once, and
  reports whether the upload succeeded.
- Deletes `/tmp/everything-rclone.conf` after the test run succeeds (if you
  omit `--remove-source`, delete it yourself immediately afterwards).

## Verification checklist

```bash
systemctl list-timers everything-backup.timer everything-update.timer
journalctl -u everything-backup.service -n 30
ls -lh /var/backups/everything/
```

When off-site backup is active, you should see both `Backup created:` and
`Off-site backup uploaded and verified:` lines in the journal, and a new
`everything-<timestamp>.db.zst.age` file under `0 PARA/1 Project/Everything/backups`
in Google Drive.

## Restore procedure (from local snapshot)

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

## Restore procedure (from Google Drive)

Decrypt on your own trusted computer so the private `age` key never touches
`<oracle-vps>`.

1. Download the desired `everything-<timestamp>.db.zst.age` from Google Drive
   (`0 PARA/1 Project/Everything/backups`), either from the web UI or via rclone:

   ```bash
   rclone ls --config <rclone.conf> everything-drive:
   rclone copyto --config <rclone.conf> \
     everything-drive:everything-<timestamp>.db.zst.age \
     ./everything-<timestamp>.db.zst.age
   ```

2. Decrypt and decompress:

   ```bash
   age -d -i everything-backup-key.txt everything-<timestamp>.db.zst.age \
     | zstd -d > everything.db
   ```

3. Verify SQLite integrity (must print `ok`):

   ```bash
   python3 -I - everything.db <<'PY'
   import sqlite3
   import sys

   conn = sqlite3.connect(sys.argv[1])
   try:
       print(conn.execute("PRAGMA integrity_check").fetchone()[0])
   finally:
       conn.close()
   PY
   ```

4. Copy `everything.db` to the server (for example to `/tmp/everything-restore.db`),
   run steps 2–4 of the local restore procedure above using
   `/tmp/everything-restore.db` as the source path, and remove the temporary
   copy afterwards.
