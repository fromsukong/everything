# ADR 0005 — Self-Hosted Rust (`axum` + SQLite WAL) on `<oracle-vps>` (Tailscale-Only) + Pure REST `/v1`

- **Status:** Accepted (2027-01-01) — supersedes [ADR 0001](0001-server-heavy-bun-cloudflare.md)

## Context
Direct Tailscale WireGuard access to an always-on ARM64 VPS (`<oracle-vps>`, 2 vCPU, ~11 GiB RAM, ample local SSD) offers low steady-state RTT without Cloudflare Workers Free's 10 ms CPU cap or D1 write-batching constraints. At the same time, binding services to `0.0.0.0` or raw bridge interfaces exposes private APIs to co-located Docker containers and widens the attack surface.

## Decision
- **Host & network boundary:** Run **`crates/server`** (`axum` + bundled SQLite WAL) on **`<oracle-vps>`** bound strictly to **`127.0.0.1:8788`** behind **`tailscale serve`** (zero public inbound ports; prevents co-located Docker containers from reaching port `8788`). Enforce a tag-based default-deny Tailscale ACL (`ops/tailscale-acl.example.json`) with **key expiry disabled** on the `tag:everything` node.
- **Webhook DMZ:** Isolate any future inbound third-party webhook endpoint in **`crates/webhook-gateway`** (`127.0.0.1:8789`, separate `webhook-gw` user, `IPAddressDeny=any` / `IPAddressAllow=127.0.0.1`, own dedupe DB, zero access to `everything.db`, `ingest:webhook` token scope only). Public surfaces receive outbound HMAC-signed webhooks.
- **Pure Resource REST (`/v1/...`):** Use explicit verb actions (`POST /v1/tasks/:id/complete`, `POST /v1/para/:id/archive`); `/mcp` stays a thin adapter over the exact same `service` layer. Keep external agent hosts (`MausBot`) decoupled via `/mcp`.
- **Strict modular monolith:** Enforce `scripts/check-arch.sh` (entrypoints ≤ 80 lines, core modules ≤ 220 lines, feature files ≤ 200 lines, zero SQL/`rusqlite` in `routes.rs`/`service.rs`, pure `crates/domain`, isolated `webhook-gateway`, zero panic-prone calls across `crates/*/src` and `apps/desktop/src-tauri/src`) and workspace clippy lints (`unsafe_code = forbid`).
- **Workspace layout:** Root `Cargo.toml` uses **`default-members`** (one `Cargo.lock`, one `target/`) so plain `cargo test` and `cargo clippy` skip Tauri. Release ARM64 binaries build natively on `ubuntu-24.04-arm` (`.github/workflows/release-arm64.yml`).
- **Google integrations & time semantics:** Poll Google Calendar every 2 minutes via `syncToken` inside Tailscale; set Google OAuth consent screen to **"In production"** (avoids 7-day token expiry). Bucket daily rollups in **`Asia/Bangkok` (`+07:00`)** using a canonical **`sleep_night`** key.
- **Client cache model:** Writes are **server-authoritative** with durable offline outboxes; optional local caches are strictly **read-only last snapshots** for fast boot/offline UX.
- **Encrypted backups:** Run nightly `VACUUM INTO` + `zstd` + **`age` public recipient only** (`ops/systemd/everything-backup.{service,timer}`). Note **Litestream v0.5 removed `age` support**, so encrypt separately before upload. Upload via a separate **`drive.file`** token to **`0 PARA/2 Area/Everything/backups`**; keep **2 offline private `age` keys**.
- **v1 focus cutline:** Ship **tasks + PARA + sleep/weight** first. Defer CRM, social scheduling, and isolated public-site migrations cleanly; keep Gmail filtering in native Gmail filters XML; rely on Android **Digital Wellbeing** for wind-down; reuse **`traj`** CLI or defer personal finance ledger.
