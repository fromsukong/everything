# everything

Single-user personal life operating system — devices, server, and agents over Tailscale.

See [docs/PLAN.md](docs/PLAN.md), [AGENTS.md](AGENTS.md), [docs/adr/](docs/adr/), and [ops/backup-runbook.md](ops/backup-runbook.md).

## Layout

- `crates/domain` — Pure zero-I/O Rust domain models, `0 PARA` Drive allowlist + secret denylist, `SpanAggregator`, and Quint state machine
- `crates/server` — Primary Rust server (`axum` + bundled SQLite WAL), Tailscale-only (`127.0.0.1:8788` behind `tailscale serve`), `/v1/*` REST + `/mcp`
- `crates/webhook-gateway` — Isolated loopback DMZ (`127.0.0.1:8789`) validating external HMAC webhooks with zero access to `everything.db`
- `crates/client` — Shared Rust HTTP + Unix socket client
- `crates/daemon` — `everythingd` (Linux collectors, offline outbox, GNOME/Waybar status socket)
- `crates/cli` — `ev` CLI (`--json` everywhere)
- `apps/web` — Svelte 5 SPA (`adapter-static`, `ssr = false`), reused by desktop & browser fallback
- `apps/desktop` — Tauri 2 Linux desktop shell wrapping `apps/web/build` (workspace member excluded from `default-members`)
- `apps/android` — Native Kotlin + Jetpack Compose companion app (Health Connect, Room outbox, WorkManager)
- `packages/api-contract` — TypeScript/Zod schemas mirroring `crates/domain` & MCP tool names
- `specs/` — Quint formal specifications + MBT ITF conformance traces replayed in `cargo test`
- `ops/` — Hardened systemd templates, Tailscale ACL example, backup script, and restore runbook

## Quick Start

```bash
bun install
bun run check                    # arch:check + typecheck + bun test + web build + cargo test + clippy
cargo check -p everything-desktop
```

## CI & Releases

- `.github/workflows/ci.yml` — secret pattern scan, `cargo fmt --check`, `scripts/check-arch.sh`, `cargo test` (including Quint MBT trace replay), `cargo clippy --all-targets -- -D warnings`, plus web/contract checks.
- `.github/workflows/release-arm64.yml` — native `ubuntu-24.04-arm` build of `everything-server` and `webhook-gateway` (`--locked --release`) with `SHA256SUMS.txt` on `v*` tags.
