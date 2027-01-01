# ADR 0002 — Tauri 2 + Svelte 5 (Desktop/Web), Pure Rust Daemon, Native Kotlin (Android)

- **Status:** Accepted (2027-01-01)

## Context
Linux desktop (GNOME Wayland) and Android are the **primary** apps; browser access is secondary. Pure Rust GUIs lack turnkey dashboard/calendar/chart ergonomics or out-of-the-box Thai text shaping. Meanwhile, prior Tauri Android measurements showed ~25 min cold builds / ~5 min rebuilds and still required Kotlin for native OS sensors.

## Decision
- **`apps/web`**: **Svelte 5** (SvelteKit `adapter-static`, `ssr = false`) — small bundle, fine-grained reactivity, single UI codebase shared by desktop and browser fallback.
- **`apps/desktop`**: **Tauri 2** (Linux desktop *only*) wrapping `apps/web/build`. Listed inside root `Cargo.toml` **`members`** (single `Cargo.lock`, single `target/`), and excluded from **`default-members`** so plain `cargo test` and `cargo clippy` skip WebKitGTK. Verify explicitly with `cargo check -p everything-desktop`.
- **`crates/cli` (`ev`)**: **Pure Rust** single static binary (`--json` everywhere).
- **`apps/android`**: **Native Kotlin + Jetpack Compose** + Room outbox + WorkManager for Health Connect (sleep/weight) and widgets. Use Android **Digital Wellbeing** for wind-down nudges rather than building custom lockouts.

## Consequences
- Fast dashboard iteration with full Thai typography and one shared UI.
- Single `Cargo.lock` across server, client, CLI, and desktop without slowing headless CI.
- Android gets fast Gradle builds and native OS sensor access.
