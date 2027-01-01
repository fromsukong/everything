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

## Quickstart (Local)

### 1. Enable the pre-push privacy hook (once per clone)

```bash
git config core.hooksPath .githooks
```

`.githooks/pre-push` runs `scripts/check-privacy.sh` on every pushed commit range (generic secret, personal-email, Tailscale-IP, and noreply-email checks). Add owner-specific identifiers or hostnames to the gitignored `.privacy-denylist` file (one extended regex per line).

### 2. Start `everything-server`, seed data, and issue a least-privilege token

```bash
mkdir -p data
export EVERYTHING_ALLOW_RELATIVE_DB=1
export EVERYTHING_DB_PATH=./data/everything.db

cargo run -p everything-server -- seed
cargo run -p everything-server -- issue-token local-cli read:para,read:calendar,read:tasks,write:tasks,read:health,write:health
cargo run -p everything-server
```

`issue-token` prints `{"id":"...","token":"ev_..."}` once and stores only its SHA-256 hash; adjust scopes only as needed and avoid `admin` for routine CLI use. The server listens on `http://127.0.0.1:8788`.

### 3. Configure and use `ev`

In a second terminal:

```bash
cargo install --path crates/cli   # or substitute: cargo run -p everything-cli --
ev config set-url http://127.0.0.1:8788
ev config set-token <ev_token>

ev today
ev add "Verify backup restore"
ev issues sync
```

For PARA projects backed by a GitHub repository (including `fromsukong/everything`), `ev issues sync` mirrors GitHub Issues as linked tasks (`external_source = "github"`, `external_id = "owner/repo#N"`, `external_url`).

### 4. Run the web UI or desktop shell

```bash
bun install
bun run dev:web                   # Svelte 5 SPA dev server (apps/web)
```

For the Tauri 2 Linux desktop shell (`apps/desktop`, see [apps/desktop/README.md](apps/desktop/README.md) for one-time WebKitGTK dev dependencies):

```bash
bun run build
cargo run -p everything-desktop
```

### 5. Checks

```bash
bun run check                     # arch:check + privacy:check + typecheck + bun test + web build + cargo test + clippy
cargo check -p everything-desktop
```

## Roadmap & Backlog

Live roadmap and backlog items are tracked in [GitHub Issues](https://github.com/fromsukong/everything/issues) (synced into `everything` via `ev issues sync`).

## CI & Releases

- `.github/workflows/ci.yml` — secret pattern scan, `cargo fmt --check`, `scripts/check-arch.sh`, `cargo test` (including Quint MBT trace replay), `cargo clippy --all-targets -- -D warnings`, plus web/contract checks.
- `.github/workflows/release-arm64.yml` — native `ubuntu-24.04-arm` build of `everything-server` and `webhook-gateway` (`--locked --release`) with `SHA256SUMS.txt` on `v*` tags.
