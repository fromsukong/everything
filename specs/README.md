# Formal Specifications (`specs/`)

Critical stateful protocols live here as **Quint** (`.qnt`) specifications backed by TLA+/Apalache.

## How Spec ↔ Code Sync Works

1. Model a small state machine (e.g., `ingest_queue.qnt`).
2. Generate MBT ITF JSON traces using Quint (`bun run spec:gen`):
   ```bash
   quint run specs/ingest_queue.qnt \
     --invariants noDuplicates logMatchesSet \
     --n-traces=10 --max-steps=20 --seed=42 --max-samples=10000 \
     --mbt --out-itf=specs/traces/ingest_queue_{seq}.itf.json --verbosity=1
   ```
3. Replay every trace step inside **`cargo test`** (`crates/server/tests/ingest_conformance.rs`) against the **real Rust production state machine** (`crates/domain`).
   - If the Rust code diverges from the spec, CI fails on the exact step number.
   - If the spec changes without regenerating traces or updating the code, CI fails too.

## Running Quint Locally (optional — committed traces replay in `cargo test` without it!)

```bash
bun run spec:check
# or without a global install:
bunx --yes @informalsystems/quint typecheck specs/ingest_queue.qnt
bunx --yes @informalsystems/quint run specs/ingest_queue.qnt \
  --invariants noDuplicates logMatchesSet --max-samples=10000 --max-steps=20 --verbosity=1
```

On-demand CI execution is also available via `workflow_dispatch` on the `spec-check` job in `.github/workflows/ci.yml`.
