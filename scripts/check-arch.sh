#!/usr/bin/env bash
set -euo pipefail

# Strict architecture & layer-boundary checks for `fromsukong/everything`.
FAIL=0

check_max_lines() {
  local file="$1"
  local max="$2"
  local lines
  lines=$(wc -l < "$file")
  if (( lines > max )); then
    echo "FAIL [line-limit]: $file has $lines lines (max $max)"
    FAIL=1
  fi
}

check_forbidden() {
  local file="$1"
  local pattern="$2"
  local reason="$3"
  if grep -nE "$pattern" "$file" >/dev/null 2>&1; then
    echo "FAIL [boundary]: $file matches '$pattern' — $reason"
    grep -nE "$pattern" "$file" | head -n 5
    FAIL=1
  fi
}

check_forbidden_ci() {
  local file="$1"
  local pattern="$2"
  local reason="$3"
  if grep -inE "$pattern" "$file" >/dev/null 2>&1; then
    echo "FAIL [boundary]: $file matches (ci) '$pattern' — $reason"
    grep -inE "$pattern" "$file" | head -n 5
    FAIL=1
  fi
}

SQL_PATTERN='select |insert |update |delete |\.execute\(|\.prepare\('
PRIVATE_TABLES_PATTERN='\b(para_items|calendar_events|plan_blocks|tasks|ingest_events|telemetry_daily_rollup|api_tokens|health_sleep|bank_transactions|email_threads|crm_contacts)\b'

# 1. Server entrypoints stay thin (<= 80 lines) and SQL-free.
for f in crates/server/src/main.rs crates/server/src/app.rs; do
  check_max_lines "$f" 80
  check_forbidden_ci "$f" "$SQL_PATTERN" "no SQL outside repo.rs"
  check_forbidden "$f" 'rusqlite' "entrypoints must not touch rusqlite directly"
done

# 2. Server core modules stay compact (<= 220 lines).
for f in crates/server/src/state.rs crates/server/src/error.rs; do
  [[ -f "$f" ]] && check_max_lines "$f" 220
done
for dir in crates/server/src/db crates/server/src/middleware; do
  if [[ -d "$dir" ]]; then
    while IFS= read -r f; do
      check_max_lines "$f" 220
    done < <(find "$dir" -name '*.rs' | sort)
  fi
done

# 3. Feature modules stay small (<= 200 lines) and respect routes -> service -> repo layers.
while IFS= read -r f; do
  check_max_lines "$f" 200
  case "$f" in
    */routes.rs)
      check_forbidden_ci "$f" "$SQL_PATTERN" "routes.rs must not contain SQL"
      check_forbidden "$f" 'rusqlite' "routes.rs must not import or use rusqlite"
      check_forbidden "$f" '::repo|repo::' "routes.rs must call service.rs, not repo.rs"
      ;;
    */service.rs)
      check_forbidden_ci "$f" "$SQL_PATTERN" "service.rs must delegate SQL to repo.rs"
      check_forbidden "$f" 'rusqlite' "service.rs must not import or use rusqlite"
      check_forbidden "$f" '\.db\.lock|writer\.lock|reader\.lock' "service.rs must not lock DB directly"
      ;;
  esac
done < <(find crates/server/src/features -name '*.rs' | sort)

# 4. Webhook gateway DMZ stays tiny and isolated from private server internals & tables.
if [[ -d crates/webhook-gateway/src ]]; then
  while IFS= read -r f; do
    case "$f" in
      */main.rs|*/app.rs) check_max_lines "$f" 80 ;;
      *) check_max_lines "$f" 200 ;;
    esac
    check_forbidden "$f" 'everything_server' "webhook-gateway must not depend on everything_server"
    check_forbidden_ci "$f" "$PRIVATE_TABLES_PATTERN" "webhook-gateway must not reference private DB tables"
  done < <(find crates/webhook-gateway/src -name '*.rs' | sort)
fi

# 5. Domain crate stays pure (no I/O, clock, HTTP, or database crates).
while IFS= read -r f; do
  check_max_lines "$f" 320
  check_forbidden "$f" 'std::fs|std::net|std::env|std::io|std::process|SystemTime|rusqlite|axum|tokio|reqwest|sqlx' "crates/domain must remain pure"
done < <(find crates/domain/src -name '*.rs' | sort)

# 6. Zero unwrap/expect/panic macros in production Rust sources (including Tauri desktop).
SCAN_DIRS=()
for d in crates/*/src apps/desktop/src-tauri/src; do
  [[ -d "$d" ]] && SCAN_DIRS+=("$d")
done
if (( ${#SCAN_DIRS[@]} > 0 )); then
  while IFS= read -r f; do
    check_forbidden "$f" '\.unwrap\(|\.expect\(|panic!\(|todo!\(|unimplemented!\(' "no panic-prone calls in production src"
  done < <(find "${SCAN_DIRS[@]}" -name '*.rs' | sort)
fi

if (( FAIL != 0 )); then
  echo "Architecture checks FAILED."
  exit 1
fi
echo "Architecture checks passed."
