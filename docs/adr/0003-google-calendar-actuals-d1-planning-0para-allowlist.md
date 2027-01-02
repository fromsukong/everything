# ADR 0003 — Google Calendar as Actuals, SQLite for Planning, `0 PARA`-Only Drive Allowlist

- **Status:** Accepted (2027-01-01) — updated from D1 to SQLite per ADR 0005

## Context
Google Calendar already holds real external events (`Work`, `Personal`, `Family`, `Holidays`), while `Detailed Hour` floods default views. Google Tasks lacks priorities, durations, PARA links, tags, and time-blocking. Google Drive OAuth has no scope restricted to one arbitrary existing folder ID.

## Decision
- **Google Calendar** = external/actual events, pulled incrementally via a **2-minute `syncToken` poll** inside Tailscale (zero public webhook URL needed). `everything` plans `plan_blocks` around them (optional one-way push to dedicated `Time Block` calendar only).
- **Macro view** hides `Detailed Hour` by default; **Micro view** overlays `Detailed Hour` + actual device/health telemetry.
- **SQLite (`crates/server`)** = source of truth for `para_items`, `tasks`, and `plan_blocks`. **Google Tasks is never a backend.**
- **Google Drive indexing** uses **`drive.readonly`** plus a **hard server-side `0 PARA` ancestor allowlist** whose root folder ID is loaded from the **`PARA_DRIVE_ROOT_ID`** environment variable (never hardcoded in public source) and a **secret filename/folder denylist** (`*.jks`, `*.keystore`, `*.key`, `*.pem`, `*recovery*`, `credentials*`, `Password/`). Metadata only.
- **Google Drive backups** use a **separate `drive.file` OAuth token** restricted to uploading encrypted `.db.zst.age` archives to **`0 PARA/1 Project/Everything/backups`**.
- **OAuth lifecycle:** Set Google OAuth consent screen to **"In production"** so refresh tokens do not expire every 7 days.

## Consequences
- Zero risk of Google Tasks schema limits constraining workflows.
- Impossible to miss important calendar events in Macro view.
- Files outside `0 PARA` and secret filenames inside `0 PARA` are never indexed or exposed to agents.
- Backup upload permissions remain strictly isolated from read-only Drive indexing, and no private folder ID is leaked in the public repository.
