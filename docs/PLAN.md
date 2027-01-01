# Everything — Architecture & Setup Plan (v4 — Active)

> Single-user personal life operating system for one owner across desktop, Android, CLI, `<homeserver>`, and external agents (via `/mcp`).
>
> Priority order: **Stability & Usability first**, fast iteration second.

Status: **Active (2027-01-01) — Architecture updated by ADR 0005 (Rust `axum` + SQLite WAL on `<oracle-vps>`).**

---

## 1. Tech Stack

| Surface | Role | Stack |
| :--- | :--- | :--- |
| **`crates/server`** | **Core Server** (24/7 single SoT, `/v1/*` REST + `/mcp`) | Pure **Rust (`axum` + bundled SQLite WAL)** on **`<oracle-vps>`** (`aarch64`), bound to **`127.0.0.1:8788` behind `tailscale serve`** |
| **`crates/webhook-gateway`** | **Inbound Webhook DMZ** (optional, isolated) | Separate unprivileged Rust process (`webhook-gw`, **`127.0.0.1:8789`**, `IPAddressDeny=any` / `IPAddressAllow=127.0.0.1`, own dedupe DB, zero access to `everything.db`, `ingest:webhook` scope) |
| **`crates/domain`** | Shared pure domain | Zero-I/O Rust models, `0 PARA` Drive allowlist + secret denylist, `SpanAggregator`, Quint state machine |
| **`apps/web`** | **Shared Dashboard UI** (SPA `adapter-static`, `ssr = false`) | **Svelte 5** (Runes) + SvelteKit — single `build/` reused by Tauri desktop & static fallback |
| **`apps/desktop`** | **PRIMARY** Linux desktop app | **Tauri 2** (WebKitGTK) wrapping `apps/web/build`; member of root `Cargo.toml`, excluded from `default-members` |
| **`crates/daemon` (`everythingd`)** | **PRIMARY** Linux background engine | **Pure Rust** (`systemd --user`): collectors, write outbox, Unix socket (`daemon.sock`) for GNOME topbar / future Waybar |
| **`crates/cli` (`ev`)** | **PRIMARY** script/agent/human CLI | **Pure Rust** single static binary (`--json` everywhere) |
| **`crates/client`** | Shared Rust client library | HTTP client + Unix socket client shared by `daemon`, `cli`, and `desktop` |
| **`apps/android`** | **PRIMARY** mobile app + sensors | **Native Kotlin + Jetpack Compose** + Room outbox + WorkManager (Health Connect for sleep/weight) |
| **`packages/api-contract`** | TypeScript contract mirror | **Zod** schemas mirroring `crates/domain` (canonical SoT) & MCP tool names |
| **`specs/`** | Formal verification | **Quint** (`.qnt`) generating MBT ITF JSON traces replayed directly in **`cargo test`** (`crates/server/tests/ingest_conformance.rs`) |
| **`ops/`** | Deployment & DR | Hardened systemd units, tag-based default-deny Tailscale ACL example, `everything-backup.sh`, restore runbook |

See `docs/adr/` for decision rationale (`0001` is superseded by `0005`).

---

## 2. Data, Security & Operational Boundaries

- **Tailscale-only server:** `everything-server` listens strictly on **`127.0.0.1:8788`** behind **`tailscale serve`** (zero public inbound ports; prevents co-located Docker containers on bridge networks from reaching the API directly). Tag-based default-deny ACL (`ops/tailscale-acl.example.json`) allows only owner/agent-host tags to `:443`, with **key expiry disabled** on the `tag:everything` node.
- **Inbound webhook DMZ:** Third-party callbacks (only if strictly required) hit `crates/webhook-gateway` (`127.0.0.1:8789`, separate user `webhook-gw`), which verifies HMAC signatures and forwards sanitized events using an `ingest:webhook`-scoped token only. Public sites receive **outbound** HMAC-signed webhooks.
- **Google Drive (`0 PARA`):** Indexing uses **`drive.readonly`** + hard app-side ancestor allowlist rooted at **`PARA_DRIVE_ROOT_ID`** (env var, never hardcoded in public code). Built-in secret denylist skips `*.jks`, `*.keystore`, `*.key`, `*.pem`, `*recovery*`, `credentials*`, and `Password/` folders. Metadata only.
- **Google Drive backups:** Uses a **separate `drive.file` OAuth token** restricted to uploading encrypted archives (`.db.zst.age`) to **`0 PARA/2 Area/Everything/backups`**.
- **Google OAuth status:** Set consent screen to **"In production"** so refresh tokens do not expire every 7 days.
- **Google Calendar:** External / actual events (`Work`, `Personal`, `Family`, `Holidays`, `Detailed Hour`, `Time Block`), pulled incrementally via a **2-minute `syncToken` poll** inside Tailscale (zero public webhook needed). Optional one-way push of committed `plan_blocks` into `Time Block` only.
- **Google Tasks:** **Not a backend.** `everything` SQLite is the source of truth for `tasks` and `plan_blocks`.
- **Two calendar views:**
  - **Macro (default):** `Work` (collapsible banner), `Personal`, `Family`, `Holidays`, plus milestones and `plan_blocks`. Hides `Detailed Hour`.
  - **Micro:** overlays `Detailed Hour` + actual device/health telemetry.
- **Time zone & sleep bucketing:** All daily rollups bucket in **`Asia/Bangkok` (`+07:00`)**; overnight sleep uses a canonical **`sleep_night`** key so sleep sessions never split across midnight UTC.
- **Server-authoritative sync:** Clients never maintain competing multi-master write caches. Offline writes queue in a durable outbox with `idempotency_key`; local UI cache is strictly a **read-only last snapshot** for instant boot/offline viewing.
- **Gmail:** Baseline rules live in **native Gmail filters XML**. Any future agent integration is strictly **read + label only** (never send/delete).
- **Phone wind-down:** Handled by Android **Digital Wellbeing** rather than custom lockout logic.
- **Auth & secrets:** Scoped SHA-256-hashed bearer tokens for devices and external agent hosts (e.g., `MausBot` on `<homeserver>` via `/mcp`). Production secrets provisioned via `systemd-creds` (`LoadCredentialEncrypted=`).
- **Backups:** Nightly `VACUUM INTO` (never raw `.db` without `-wal`) + `zstd` + **`age` public recipient only**. **Litestream v0.5 removed `age` support**, so encrypt separately before uploading off-host. Keep **2 offline copies** of the private `age` key. See `ops/backup-runbook.md`.

---

## 3. Performance Mitigations

| Bottleneck | Mitigation |
| :--- | :--- |
| **Chatty telemetry writes** | `everythingd` and Android aggregate activity locally into spans/batches (`idempotency_key`) and flush periodically inside a single atomic SQLite transaction (`INSERT OR IGNORE` + rollup update). |
| **Large binary blobs in SQLite** | Store binary attachments outside SQLite on encrypted host disk / object storage; SQLite stores metadata, path/key, and SHA-256 hash. |
| **Dashboard boot latency** | Pre-aggregated `telemetry_daily_rollup` tables (bucketed in `Asia/Bangkok` `+07:00`) + optional read-only last snapshot UX on desktop/mobile. |
| **Google API latency & quotas** | Serve from SQLite cache only; 2-min `syncToken` poll (~720 calls/day vs quota) and top-down BFS `0 PARA` folder cache. |
| **Tauri WebKitGTK overhead** | Svelte 5 runes, virtualized lists, GNOME topbar driven by `daemon.sock` instead of waking WebView. |
| **Android battery & Doze** | WorkManager periodic batched sync (15–60 min) + Health Connect incremental change tokens + Room outbox. |
| **Build times in CI & locally** | Root `Cargo.toml` `default-members` skips Tauri; `release-arm64.yml` compiles natively on `ubuntu-24.04-arm`. |

---

## 4. Generic PARA Seed Structure (Example)

- **Projects (`project`):** `Brand Site`, `Client Work`, `Side Project`, `Everything`
- **Areas (`area`):** `Health & Sleep`, `Work`, `Finance & Tax`, `Relationships`, `Housing & Admin`
- **Resources (`resource`):** Templates, Reference Docs, Email Filters XML
- **Archive (`archive`):** Completed or retired initiatives

---

## 5. v1 Focus Cutline & Phased Roadmap

### v1 Cutline (Ship First)
- **In scope for v1:** **Tasks + PARA + Sleep/Weight** (`Asia/Bangkok` `+07:00`, `sleep_night`), Calendar Macro/Micro `syncToken` poll, `everythingd` + `ev` CLI, `/mcp` for external agent hosts (`MausBot`), hardened Tailscale-only deploy + nightly `age`-encrypted backups.
- **Explicitly deferred post-v1:** CRM module, social scheduling module, Part 2 public-site migrations, notification-listener / slip-OCR finance ledger (reuse **`traj`** CLI or defer), and automated Gmail labeling beyond native Gmail filters XML.

### Phases
- **Phase 0 (done):** Workspace, ADRs, `AGENTS.md`, `crates/domain`, `crates/server`, `crates/webhook-gateway` boundary, Quint specs + `cargo test` MBT replay, `apps/web` Svelte 5 shell, `apps/desktop` Tauri 2 config, `ops/` hardening templates, CI & ARM64 release workflow.
- **Phase 1 (v1 backend & CLI):** Live `<oracle-vps>` Tailscale-only deploy (`127.0.0.1:8788` + `tailscale serve`), Google OAuth (`"In production"`), Calendar 2-min `syncToken` poll, PARA/Tasks CRUD, sleep/weight rollups, nightly backup timer to `0 PARA/2 Area/Everything/backups`, `everythingd` + `ev` CLI wired live.
- **Phase 2 (v1 UI):** Today dashboard, Macro/Micro Calendar, PARA Hub + staleness review, Tasks, GNOME topbar extension reading `daemon.sock`, Tauri Linux packaging.
- **Phase 3 (v1 mobile):** Android Kotlin/Compose app (Room outbox + read-only snapshot, WorkManager sync, Health Connect sleep/weight with `sleep_night`); Digital Wellbeing for wind-down.
- **Post-v1 (optional):** Finance integration (reuse `traj` or defer), Linux window/git/AI telemetry collectors, CRM / social modules, isolated public-site migrations.
