# everything

Single-user personal life operating system — devices, server, and agents over Tailscale.

See [docs/PLAN.md](docs/PLAN.md), [AGENTS.md](AGENTS.md), [docs/adr/](docs/adr/), and [ops/backup-runbook.md](ops/backup-runbook.md).

## Layout

- `crates/domain` — Pure zero-I/O Rust domain models and `0 PARA` Drive allowlist + secret denylist
- `crates/server` — Primary Rust server (`axum` + bundled SQLite WAL), Tailscale-only (`127.0.0.1:8788` behind `tailscale serve`), `/v1/*` REST + `/mcp`
- `crates/client` — Shared Rust HTTP client and config loader
- `crates/cli` — `ev` CLI (`--json` everywhere)
- `apps/web` — Svelte 5 SPA (`adapter-static`, `ssr = false`), reused by desktop & browser fallback
- `apps/desktop` — Tauri 2 Linux desktop shell wrapping `apps/web/build` (workspace member excluded from `default-members`)
- `apps/android` — Native Kotlin + Jetpack Compose companion app (Health Connect, Room outbox, WorkManager)
- `packages/api-contract` — TypeScript/Zod schemas mirroring `crates/domain` & MCP tool names
- `ops/` — Hardened systemd templates, Tailscale ACL example, pull-based deploy scripts (`ops/deploy/`), local backup script, and restore runbook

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

For PARA projects backed by a GitHub repository (including `fromsukong/everything`), `ev issues sync` mirrors GitHub Issues opened by the repository owner (never anyone else's) as linked tasks (`external_source = "github"`, `external_id = "owner/repo#N"`, `external_url`); apps show them only inside their PARA project, never in the Tasks or Today lists.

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

- `.github/workflows/ci.yml` — secret pattern scan, `cargo fmt --check`, `scripts/check-arch.sh`, `cargo test`, `cargo clippy --all-targets -- -D warnings`, plus web/contract, Android, and `ops/deploy` script tests. On push to `main`, the `release-server` job builds `everything-server` (`--locked --release`) natively on `ubuntu-24.04-arm` and publishes release `server-<run-number>` with `SHA256SUMS.txt`, keeping the newest 10.
- `ops/deploy/` — pull-based deployment: the server host checks GitHub every 5 minutes and installs newer `server-<n>` releases with checksum verification, SQLite backup, health polling, and automatic rollback. See [ops/deploy/README.md](ops/deploy/README.md).
