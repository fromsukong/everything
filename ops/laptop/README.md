# Laptop activity collector

`ev activity collect` uploads two things from an Ubuntu GNOME laptop to your own server:

- **State:** `active`, `idle` (no input for 5 minutes) or `locked`, when it changes, and
  `active` again every 15 minutes while you keep using the laptop.
- **Web history:** Chrome, Chromium, Brave and Firefox (native, snap and flatpak). The first
  run takes the last 7 days. Only `http`/`https` addresses are kept, without query string,
  fragment or userinfo. Secrets that sit in the *path* of an address (reset or share links)
  are not removed. Private windows never reach browser history.

## Install

Run as your own user, from the repository root. The token needs the `write:activity` scope.

```bash
cargo build --release -p everything-cli
install -Dm755 target/release/ev ~/.local/bin/ev
ev config set-url https://your-server.example
ev config set-token --stdin

mkdir -p -m 700 ~/.local/state/everything
ev activity collect        # first pass; prints the device id and counts
install -Dm644 -t ~/.config/systemd/user ops/laptop/everything-activity.{service,timer}
systemctl --user daemon-reload
systemctl --user enable --now everything-activity.timer
```

If the token is bound to a device, bind it to the id the first pass prints.

## Operate

- Logs (counts only, never addresses or titles): `journalctl --user -u everything-activity`
- Stop: `systemctl --user disable --now everything-activity.timer`
- State lives in `~/.local/state/everything/activity/` (files 0600). `queue.jsonl` holds
  anything not yet accepted and is emptied only after the server answers 2xx;
  `rejected.jsonl` keeps events the server refused. The unit allows writing only there, so
  adjust `ReadWritePaths=` if you set `XDG_STATE_HOME`.

## Sandbox

On a default Ubuntu install (`kernel.apparmor_restrict_unprivileged_userns=1`) a user unit
cannot create a mount namespace, so systemd silently skips `ProtectSystem=`, `ProtectHome=`,
`ReadWritePaths=`, `InaccessiblePaths=`, `PrivateTmp=` and the `Protect*` options. The
collector can then reach whatever your user can. `NoNewPrivileges=` and the system-call,
address-family and namespace filters do apply. Do not lift the AppArmor restriction for this.

## Limits

- The timer samples state every 5 minutes, so shorter locks can be missed.
  `ev activity collect --watch` samples every 30 seconds.
- Suspend and shutdown produce no event. The timeline stops counting an `active` session
  30 minutes after its last report or page visit.
