# `apps/desktop` — Tauri 2 Linux Shell

Wraps **`apps/web/build`** (Svelte 5 SPA) in a lean native Linux WebKitGTK window (`~40–70 MB` idle RAM) and communicates with `everythingd` over `$XDG_DATA_HOME/everything/daemon.sock` (typically `~/.local/share/everything/daemon.sock`).

Included in the root `Cargo.toml` workspace `members` (single `Cargo.lock`, single `target/`), but excluded from **`default-members`** so plain `cargo test` and `cargo clippy` stay fast without WebKitGTK dev headers.

## One-time Ubuntu Dev Dependencies

```bash
sudo apt install libwebkit2gtk-4.1-dev libgtk-3-dev libayatana-appindicator3-dev librsvg2-dev libssl-dev
```

## Build & Check

```bash
bun run build
cargo check -p everything-desktop
```

## Sync & Wayland Notes

- **Server-authoritative writes:** Connects live to `everything-server` over Tailscale HTTPS (`tailscale serve`). Any local cache is strictly a **read-only last snapshot** for instant startup / offline viewing — never a multi-master write cache.
- **Wayland/NVIDIA flicker workaround:**

```bash
WEBKIT_DISABLE_DMABUF_RENDERER=1 ./everything-desktop
```

## Panic-Free Guard

`scripts/check-arch.sh` enforces zero `unwrap()`, `expect()`, `panic!()`, `todo!()`, or `unimplemented!()` inside `apps/desktop/src-tauri/src` alongside `crates/*/src`.
