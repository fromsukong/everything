# `crates/server` — Everything Rust Backend (`axum` + SQLite WAL)

Primary server hosted on **`<oracle-vps>`** (`aarch64`, **Tailscale-only**). Binds loopback **`127.0.0.1:8788`** behind **`tailscale serve`** — zero public inbound ports, and unreachable from co-located Docker bridge containers.

## Layer Rules (enforced by `scripts/check-arch.sh`)

- `src/main.rs` & `src/app.rs` — ≤ 80 lines, wiring only (zero SQL, no `rusqlite`)
- `src/state.rs`, `src/error.rs`, `src/db/*.rs`, `src/middleware/*.rs` — ≤ 220 lines
- `src/features/<name>/routes.rs` — HTTP parsing, auth/scope checks, JSON responses (zero SQL, no `rusqlite`, never imports `repo`)
- `src/features/<name>/service.rs` — business rules, validation, error mapping (zero SQL, no `rusqlite`, no direct DB locks)
- `src/features/<name>/repo.rs` — SQLite queries & atomic transactions only
- Every feature file ≤ 200 lines. Zero `unwrap()`, `expect()`, `panic!()`, `todo!()`, `unimplemented!()`, or `unsafe`.

## Endpoints (`/v1` Resource REST + `/mcp`)

- `GET /health`
- `GET /v1/para`, `POST /v1/para/{id}/archive`
- `GET /v1/calendar/layers`, `GET /v1/calendar/events?view=macro|micro&limit=200`
- `GET /v1/tasks`, `POST /v1/tasks`, `POST /v1/tasks/{id}/complete` (`expectedRev` → `409` on conflict)
- `POST /v1/ingest/events` (atomic SQLite tx: `INSERT OR IGNORE` + `telemetry_daily_rollup`)
- `POST /mcp` (thin JSON-RPC adapter over the same feature services; external agent hosts such as `MausBot` integrate here)

## Operational Conventions

- **Day bucketing & sleep:** Use **`Asia/Bangkok` (`+07:00`)** local day boundaries and a canonical **`sleep_night`** key so overnight sleep never splits across midnight UTC.
- **Google OAuth:** Set OAuth consent screen to **"In production"** (prevents 7-day refresh-token expiry). Poll Calendar via 2-min `syncToken` inside Tailscale; Drive root ID is supplied via `PARA_DRIVE_ROOT_ID` (`drive.readonly`, metadata only).
- **Tailscale:** Node key expiry disabled (`tag:everything`), access restricted by `ops/tailscale-acl.example.json`.
- **DMZ isolation:** External inbound webhooks (if ever needed) terminate at `crates/webhook-gateway` (`127.0.0.1:8789`, separate `webhook-gw` user, `ingest:webhook` scope) rather than exposing `crates/server`.
- **Backups:** Nightly `VACUUM INTO` + `zstd` + `age` (public recipient only) via `ops/systemd/everything-backup.{service,timer}`, uploaded with a separate `drive.file` token to **`0 PARA/2 Area/Everything/backups`**. See `ops/backup-runbook.md`.

## Planned Modules (v1 Cutline & Deferred)

- **v1 focus:** `features/google` (Calendar 2-min `syncToken` poll + `0 PARA` top-down BFS), sleep/weight rollups, and `features/backup` wiring.
- **Deferred post-v1:** `features/crm`, `features/social`, and personal finance ledger (reuse `traj` CLI or defer).
