# ADR 0001 — Server-Heavy TypeScript on Cloudflare Workers + Bun

- **Status:** **Superseded by [ADR 0005](0005-oracle-rust-axum-sqlite.md) (2027-01-01)**

## Context
`everything` serves one user across Linux desktop, Android, CLI, and an external agent host (`MausBot` on `<homeserver>`). Clients must be fast and offline-safe while keeping business logic easy to change and formally check.

## Original Decision (Historical)
- Use **TypeScript + Hono + Cloudflare D1 (private, APAC) + R2 + Cron** on a Cloudflare account (`<cf-account-id>`).
- Centralize business rules (PARA, Calendar classification, task planning, idempotent ingest, canonical `/mcp`) on the server instead of duplicating them across Rust, Kotlin, and TS.
- Use **Bun** workspaces for fast installs, script execution, and tests.
- Keep public brand sites as isolated deploy targets with separate D1 bindings.

## Why Superseded
Cloudflare Workers Free's 10 ms CPU cap and D1 batching constraints added friction for a single-user 24/7 personal OS. See **[ADR 0005](0005-oracle-rust-axum-sqlite.md)** for the active self-hosted Rust (`axum` + SQLite WAL) architecture on `<oracle-vps>` (Tailscale-only).
