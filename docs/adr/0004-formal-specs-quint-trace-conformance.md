# ADR 0004 — Formal Specs via Quint MBT Trace Conformance in `cargo test`

- **Status:** Retired — `specs/`, `domain/ingest.rs`, and `crates/server/tests/ingest_conformance.rs` were removed with the unused telemetry ingest pipeline. Kept for historical context.

## Context
The owner wants practical formal verification without slowing down delivery or letting TLA+/Quint specs drift away from production code.

## Decision
- Model small, high-risk state machines in **`specs/*.qnt`** using **Quint** (TS-like syntax backed by TLA+/Apalache theory).
- Keep specs and code in sync via **MBT ITF JSON trace replay**: generate and commit traces from Quint (`bun run spec:gen`, using `--mbt --out-itf=specs/traces/ingest_queue_{seq}.itf.json`) and replay every step inside **`cargo test`** (`crates/server/tests/ingest_conformance.rs`) against the real Rust state machine in **`crates/domain`**.
- Run **`bun run spec:check`** (Quint typecheck + 10,000 samples) locally or via `workflow_dispatch` CI when modifying specs.

## Consequences
- CI fails immediately in `cargo test` if either the committed spec trace or the Rust transition logic diverges.
- Zero extra language runtime is required to run conformance checks in daily `cargo test` or PR CI.
