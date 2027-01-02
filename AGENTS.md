# AGENTS.md

Workspace instructions for `fromsukong/everything` — a single-user personal life operating system.

## Architecture At a Glance

- **Primary server (`crates/server`):** Pure **Rust (`axum` + bundled SQLite WAL)** hosted on **`<oracle-vps>`** (`aarch64`, 24/7, **Tailscale-only**). Binds `127.0.0.1:8788` behind **`tailscale serve`** (zero public inbound ports; isolates API from co-located Docker containers on bridge networks).
- **Strict modular monolith:** `main.rs` & `app.rs` stay ≤ 80 lines; server core modules (`state.rs`, `error.rs`, `db/*.rs`, `middleware/*.rs`) stay ≤ 220 lines; each feature under `crates/server/src/features/<name>/` strictly splits `routes.rs` (HTTP only, zero SQL) → `service.rs` (rules, zero SQL, no DB locks) → `repo.rs` (SQLite only), each ≤ 200 lines. Enforced automatically by `scripts/check-arch.sh`.
- **API style:** Pure **Resource REST (`/v1/...`)** with explicit verb actions (`POST /v1/tasks/:id/complete`, `POST /v1/para/:id/archive`). `/mcp` is a thin adapter calling the exact same `service` layer. External agent hosts (e.g., `MausBot`) stay decoupled and integrate exclusively via `/mcp`.
- **Shared Rust domain (`crates/domain`):** Pure zero-I/O models and `0 PARA` Drive allowlist + secret denylist — shared by `server`, `client`, and `cli`.
- **Single UI codebase (`apps/web`):** **Svelte 5 (SvelteKit `adapter-static`, `ssr = false`)** SPA reused by **Tauri 2** (`apps/desktop`, primary Linux desktop) and static hosting fallback. Writes are **server-authoritative** (optional read-only last snapshot UX for instant boot/offline viewing, never stale multi-master writes).
- **CLI & shared client (`crates/cli`, `crates/client`):** `everything-client` (shared HTTP client + config loader) and `ev` CLI (`--json` everywhere).
- **Native Android (`apps/android`):** Kotlin + Jetpack Compose + Room outbox + WorkManager. Never use Tauri for Android. Prefer Android **Digital Wellbeing** for wind-down nudges rather than reimplementing lockouts.
- **Root `Cargo.toml` uses `default-members`:** One `Cargo.lock`, one `target/`. Plain `cargo test` and `cargo clippy` skip Tauri; run `cargo check -p everything-desktop` explicitly for desktop builds.
- **v1 focus cutline:** Ship **tasks + PARA + `sleep_nights` / `body_metrics` REST** (`Asia/Bangkok` `+07:00` day bucketing and `sleep_night`), **`ev` CLI**, **real Svelte 5 / Tauri UI**, and a **1-screen Android Health Connect app** first. CRM, social scheduling, Part 2 public-site migrations, and full finance ledger (reuse `traj` CLI or defer) are deferred cleanly; email rules stay in native Gmail filters XML.
- **Money scope:** Capture of bank app notifications (`money_notifications`) and extracted bank statement text (`money_statements`) is in scope — capture first, then parsing and reconciliation from real captured text. Still no double-entry ledger (reuse `traj` CLI or defer).
- **Activity capture:** Activity capture (location, app usage, screen, notifications) from the owner's phone, stored only on the private server, never logged, not exposed through MCP until designed.
- **Ops (`ops/`):** Hardened systemd units (`everything-server`, pull-based `everything-update` timer every 5 minutes, daily local `everything-backup` keeping 14), `ops/deploy/` install/update/rollback scripts and tests, tag-based default-deny Tailscale ACL example, and backup/restore runbook.

## Commands

```bash
bun install
bun run arch:check         # file-length, layer-boundary, and panic-free guards
bun run privacy:check      # secret, email, Tailscale IP, noreply-email, and .privacy-denylist guard (scripts/check-privacy.sh)
git config core.hooksPath .githooks  # enable .githooks/pre-push (runs scripts/check-privacy.sh on pushed ranges)
cargo test                 # runs domain, client, cli, server (skips Tauri)
cargo clippy --all-targets -- -D warnings
cargo check -p everything-desktop
```

## Non-Negotiable Rules

1. **Strict linting:** Never use `unwrap()`, `expect()`, `panic!()`, `todo!()`, `unimplemented!()`, or `unsafe` in production Rust code (including `apps/desktop/src-tauri/src`). Keep `routes.rs` and `service.rs` free of SQL / `rusqlite` and keep `crates/domain` pure.
2. **Drive `0 PARA` boundary:** Never fetch, index, or return Drive files outside `0 PARA` (root folder ID supplied via **`PARA_DRIVE_ROOT_ID`** env var, never hardcoded in public code). Indexing uses `drive.readonly` (metadata only); backups use a **separate `drive.file` token** targeting `0 PARA/1 Project/Everything/backups`. Always enforce the secret denylist (`*.jks`, `*.keystore`, `*.key`, `*.pem`, `*recovery*`, `credentials*`, `Password/`).
3. **Idempotency & atomicity:** Every write a device may retry is idempotent on a client-supplied id, inside one SQLite transaction.
4. **Never lose data:** Soft-deletes (`deleted_at`), versioned migrations, encrypted nightly backups (`VACUUM INTO` + `zstd` + `age` public recipient only) to `0 PARA/1 Project/Everything/backups`. Keep 2 offline copies of the private `age` key; never store it on `<oracle-vps>`. **Built:** local snapshots (`ops/everything-backup.sh`, keep 14) and off-site encrypted Drive upload (keep 30) are implemented; off-site is active only after `ops/backup-setup.sh` has been run on the server (see `ops/backup-runbook.md`).
5. **Email safety:** Gmail integration and agents are **read + label only** (never auto-send or auto-delete). Baseline filtering uses native Gmail filters XML export.
6. **Public/private isolation:** Private SQLite DB must never mix with public `<personal-brand>` sites or D1 databases.
7. **Google Calendar vs Tasks:** External/actual calendar events now reach the server from the phone's calendar database (`POST /v1/calendar/device-sync`, scoped with `write:calendar`, read via `GET /v1/calendar/device-events` with `read:calendar`); the server does not poll Google. `everything` owns `tasks` and `plan_blocks`; Google Tasks is never a backend.
8. **Secrets:** Never commit tokens, OAuth secrets, `.env`, keys, or keystores. Scoped bearer tokens stored as SHA-256 hashes only; deploy secrets via `systemd-creds` (`LoadCredentialEncrypted=`).
9. **Tailscale-only boundary:** Never expose `/v1/*` or `/mcp` publicly. Bind `everything-server` to `127.0.0.1:8788` behind `tailscale serve` with tag-based default-deny ACLs and key expiry disabled on the tagged node. Public surfaces receive outbound HMAC-signed webhooks only.
10. **GitHub Issues as task source:** For any PARA project that has a GitHub repository (including `fromsukong/everything`), GitHub Issues are mirrored/linked as tasks (`external_source = "github"`, `external_id = "owner/repo#N"`, `external_url`), but apps show them only inside their PARA project, never in the Tasks or Today lists. Use `ev issues sync` rather than maintaining duplicate manual task lists.
11. **Money capture privacy:** Real bank notifications and bank statements are never committed (including tests and fixtures), never logged (no titles, text, or filenames in logs), never echoed in error responses, and never exposed via MCP tools until explicitly designed.
