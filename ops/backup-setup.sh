#!/usr/bin/env bash
# Idempotent setup for off-site encrypted backups of `everything`.
# Run as root on the server host. Stores only the age public recipient in
# /etc/everything/backup.env, encrypts the rclone config via systemd-creds into
# /etc/everything/credstore/, enables the systemd drop-in, reloads systemd, and
# runs everything-backup.service once to verify upload.
set -euo pipefail

usage() {
  cat <<'EOF'
Usage: backup-setup.sh --age-recipient <age1...> --rclone-config <file> [--remove-source]

Options:
  --age-recipient <key>   age public recipient key (starts with age1).
  --rclone-config <file>  Readable rclone config defining remote [everything-drive].
  --remove-source         Delete the plaintext rclone config after a successful test run.
  -h, --help              Show this help message.
EOF
}

if (( EUID != 0 )); then
  echo "ERROR: run backup-setup.sh as root" >&2
  exit 1
fi

umask 0077

SYSTEMCTL="${EVERYTHING_SYSTEMCTL:-systemctl}"
ETC_DIR="/etc/everything"
CREDSTORE_DIR="${ETC_DIR}/credstore"
ENV_FILE="${ETC_DIR}/backup.env"
CRED_NAME="rclone-config"
CRED_FILE="${CREDSTORE_DIR}/${CRED_NAME}.cred"
DROPIN_DIR="/etc/systemd/system/everything-backup.service.d"
DROPIN_FILE="${DROPIN_DIR}/offsite.conf"
REMOTE_NAME="everything-drive"

AGE_RECIPIENT=""
RCLONE_CONFIG_SRC=""
REMOVE_SOURCE=0

while (( $# > 0 )); do
  case "$1" in
    --age-recipient)
      if (( $# < 2 )); then
        echo "ERROR: --age-recipient requires a value" >&2
        exit 1
      fi
      AGE_RECIPIENT="$2"
      shift 2
      ;;
    --rclone-config)
      if (( $# < 2 )); then
        echo "ERROR: --rclone-config requires a value" >&2
        exit 1
      fi
      RCLONE_CONFIG_SRC="$2"
      shift 2
      ;;
    --remove-source)
      REMOVE_SOURCE=1
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      echo "ERROR: unknown argument: $1" >&2
      usage >&2
      exit 1
      ;;
  esac
done

if [[ -z "$AGE_RECIPIENT" || -z "$RCLONE_CONFIG_SRC" ]]; then
  echo "ERROR: --age-recipient and --rclone-config are required" >&2
  usage >&2
  exit 1
fi

# Never echo the supplied recipient value on validation failure.
if [[ ! "$AGE_RECIPIENT" =~ ^age1[0-9a-z]{58,}$ ]]; then
  echo "ERROR: --age-recipient must be an age1 public recipient key (value not printed)" >&2
  exit 1
fi

if [[ ! -f "$RCLONE_CONFIG_SRC" || ! -r "$RCLONE_CONFIG_SRC" || ! -s "$RCLONE_CONFIG_SRC" ]]; then
  echo "ERROR: --rclone-config must point to a readable non-empty file: $RCLONE_CONFIG_SRC" >&2
  exit 1
fi

# Check the remote header exists without printing any config contents.
if ! grep -Eq "^[[:space:]]*\\[${REMOTE_NAME}\\][[:space:]]*$" -- "$RCLONE_CONFIG_SRC"; then
  echo "ERROR: rclone config does not define remote [${REMOTE_NAME}]" >&2
  exit 1
fi

for cmd in systemd-creds zstd rclone python3; do
  if ! command -v "$cmd" >/dev/null 2>&1; then
    echo "ERROR: required command not found: $cmd" >&2
    exit 1
  fi
done

if ! command -v age >/dev/null 2>&1; then
  echo "Installing age via apt-get..."
  DEBIAN_FRONTEND=noninteractive apt-get update
  DEBIAN_FRONTEND=noninteractive apt-get install -y age
fi

ENV_TMP=""
CRED_TMP=""
DROPIN_TMP=""
cleanup() {
  if [[ -n "$ENV_TMP" ]]; then
    rm -f -- "$ENV_TMP"
  fi
  if [[ -n "$CRED_TMP" ]]; then
    rm -f -- "$CRED_TMP"
  fi
  if [[ -n "$DROPIN_TMP" ]]; then
    rm -f -- "$DROPIN_TMP"
  fi
}
trap cleanup EXIT

install -d -m 0700 -o root -g root "$ETC_DIR" "$CREDSTORE_DIR"
install -d -m 0755 -o root -g root "$DROPIN_DIR"

ENV_TMP="$(mktemp "${ETC_DIR}/.backup.env.XXXXXX")"
printf 'AGE_RECIPIENT=%s\n' "$AGE_RECIPIENT" >"$ENV_TMP"
chown root:root "$ENV_TMP"
chmod 0600 "$ENV_TMP"
mv -f -- "$ENV_TMP" "$ENV_FILE"
ENV_TMP=""

CRED_TMP="$(mktemp "${CREDSTORE_DIR}/.${CRED_NAME}.cred.XXXXXX")"
systemd-creds encrypt --name="$CRED_NAME" "$RCLONE_CONFIG_SRC" "$CRED_TMP"
chown root:root "$CRED_TMP"
chmod 0600 "$CRED_TMP"
mv -f -- "$CRED_TMP" "$CRED_FILE"
CRED_TMP=""

DROPIN_TMP="$(mktemp "${DROPIN_DIR}/.offsite.conf.XXXXXX")"
cat >"$DROPIN_TMP" <<EOF
[Unit]
Wants=network-online.target
After=network-online.target

[Service]
EnvironmentFile=${ENV_FILE}
LoadCredentialEncrypted=${CRED_NAME}:${CRED_FILE}
Environment=RCLONE_CONFIG=%d/${CRED_NAME}
EOF
chown root:root "$DROPIN_TMP"
chmod 0644 "$DROPIN_TMP"
mv -f -- "$DROPIN_TMP" "$DROPIN_FILE"
DROPIN_TMP=""

"$SYSTEMCTL" daemon-reload

echo "Running everything-backup.service once to verify off-site upload..."
if "$SYSTEMCTL" start everything-backup.service; then
  echo "Off-site backup setup complete: test upload succeeded."
else
  echo "ERROR: everything-backup.service failed. Check: journalctl -u everything-backup.service -n 30" >&2
  echo "NOTE: plaintext rclone config was NOT deleted: $RCLONE_CONFIG_SRC" >&2
  exit 1
fi

if (( REMOVE_SOURCE == 1 )); then
  rm -f -- "$RCLONE_CONFIG_SRC"
  echo "Removed plaintext rclone config: $RCLONE_CONFIG_SRC"
else
  echo "IMPORTANT: delete the plaintext rclone config file now:"
  echo "  rm -f -- \"$RCLONE_CONFIG_SRC\""
fi
