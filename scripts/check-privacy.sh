#!/usr/bin/env bash
set -euo pipefail

# Public-repo privacy, secret, and commit-identity guard.
# Contains only generic patterns — personal strings belong in the gitignored
# `.privacy-denylist` file (one extended regex per non-empty, non-comment line).

FAIL=0
MODE="${1:-all}"
RANGE="${2:-}"

# An unreadable range must fail, not scan nothing and pass.
if [[ -n "$RANGE" ]] && ! git rev-list --max-count=1 "$RANGE" -- >/dev/null 2>&1; then
  echo "FAIL [range]: cannot read commit range: $RANGE"
  exit 1
fi

SELF_EXCLUDES=(':!scripts/check-privacy.sh' ':!.github/workflows/ci.yml')

# 1. Commit author/committer email check (must use GitHub noreply unless overridden).
if [[ "${ALLOW_NON_NOREPLY:-0}" != "1" ]]; then
  CHECK_REVS=()
  if [[ -n "$RANGE" ]]; then
    CHECK_REVS=("$RANGE")
  elif git rev-parse --verify --quiet '@{u}' >/dev/null 2>&1; then
    CHECK_REVS=('@{u}..HEAD')
  else
    CHECK_REVS=('-n' '1' 'HEAD')
  fi

  if git rev-parse --verify --quiet HEAD >/dev/null 2>&1; then
    while IFS= read -r line; do
      [[ -z "$line" ]] && continue
      sha="${line%% *}"
      rest="${line#* }"
      ae="${rest%% *}"
      ce="${rest#* }"
      if [[ "$ae" != *@users.noreply.github.com ]]; then
        echo "FAIL [author-email]: commit $sha uses non-noreply author email: $ae"
        FAIL=1
      fi
      # GitHub commits merges made on its side as noreply@github.com.
      if [[ "$ce" != *@users.noreply.github.com && "$ce" != "noreply@github.com" ]]; then
        echo "FAIL [committer-email]: commit $sha uses non-noreply committer email: $ce"
        FAIL=1
      fi
    done < <(git log --format='%h %ae %ce' "${CHECK_REVS[@]}" 2>/dev/null || true)
  fi
fi

# 2. Generic secret & personal-data patterns in tracked files.
scan_pattern() {
  local label="$1"
  local pattern="$2"
  local exclude="${3:-}"
  local hits
  hits="$(git grep -nE "$pattern" -- . "${SELF_EXCLUDES[@]}" 2>/dev/null || true)"
  if [[ -n "$exclude" && -n "$hits" ]]; then
    hits="$(printf '%s\n' "$hits" | grep -vE "$exclude" || true)"
  fi
  if [[ -n "$hits" ]]; then
    echo "FAIL [$label]:"
    # File and line only: the match itself must not end up in a public CI log.
    printf '%s\n' "$hits" | cut -d: -f1,2 | head -n 20
    FAIL=1
  fi
}

scan_pattern "secret-token" 'AIza[0-9A-Za-z_-]{35}|ghp_[0-9A-Za-z]{36}|github_pat_[0-9A-Za-z_]{20,}|AKIA[0-9A-Z]{16}|ev_[0-9a-f]{32,}|-----BEGIN [A-Z ]*PRIVATE KEY-----'
scan_pattern "personal-email" '[A-Za-z0-9._%+-]+@(gmail|googlemail|outlook|hotmail|icloud|yahoo)\.com'
scan_pattern "tailscale-ip" '\b100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.[0-9]{1,3}\.[0-9]{1,3}\b' '100\.64\.0\.0/10|ModelsTest\.kt:.*100\.(64\.0\.10|127\.255\.254)'

# The age backup private key, by content and by file name. Only file names are
# printed: a matching line is the key itself, and CI logs are public.
AGE_KEY_PATTERN='AGE-SECRET-KEY-(PQ-)?1[0-9A-Z]{20,}'
KEY_FILE_PATTERN='(^|/)([^/]*backup[-_]key[^/]*\.txt|[^/]*\.agekey|age[-_](key|identity)[^/]*)$'

AGE_HITS="$(git grep -lE "$AGE_KEY_PATTERN" -- . "${SELF_EXCLUDES[@]}" 2>/dev/null || true)"
if [[ -n "$AGE_HITS" ]]; then
  echo "FAIL [age-private-key]:"
  echo "$AGE_HITS"
  FAIL=1
fi
KEY_FILES="$(git ls-files | grep -iE "$KEY_FILE_PATTERN" || true)"
if [[ -n "$KEY_FILES" ]]; then
  echo "FAIL [key-file-name]:"
  echo "$KEY_FILES"
  FAIL=1
fi
if [[ "$MODE" == "push" && -n "$RANGE" ]]; then
  # grep -c reads all input; -q would close the pipe early and pipefail would hide the match.
  AGE_COUNT="$(git log -p --format='%B' "$RANGE" -- . "${SELF_EXCLUDES[@]}" 2>/dev/null | grep -cE "$AGE_KEY_PATTERN" || true)"
  if (( AGE_COUNT > 0 )); then
    echo "FAIL [age-private-key-history]: a private key appears in commits $RANGE"
    FAIL=1
  fi
  KEY_FILE_COUNT="$(git log --name-only --format= "$RANGE" 2>/dev/null | grep -ciE "$KEY_FILE_PATTERN" || true)"
  if (( KEY_FILE_COUNT > 0 )); then
    echo "FAIL [key-file-name-history]: a key file appears in commits $RANGE"
    FAIL=1
  fi
fi

# 3. Also scan unpushed/specified commit range patches + messages when pushing.
if [[ "$MODE" == "push" && -n "$RANGE" ]]; then
  DIFF_OUT="$(git log -p --format='%B' "$RANGE" -- . "${SELF_EXCLUDES[@]}" 2>/dev/null || true)"
  if [[ -n "$DIFF_OUT" ]]; then
    PUSH_PATTERN='AIza[0-9A-Za-z_-]{35}|ghp_[0-9A-Za-z]{36}|github_pat_[0-9A-Za-z_]{20,}|AKIA[0-9A-Z]{16}|ev_[0-9a-f]{32,}|-----BEGIN [A-Z ]*PRIVATE KEY-----|@(gmail|googlemail|outlook|hotmail|icloud|yahoo)\.com|\b100\.(6[4-9]|[7-9][0-9]|1[01][0-9]|12[0-7])\.[0-9]{1,3}\.[0-9]{1,3}\b'
    PUSH_HITS="$(printf '%s\n' "$DIFF_OUT" | grep -nE "$PUSH_PATTERN" | grep -vE '100\.64\.0\.0/10|100\.(64\.0\.10|127\.255\.254)' || true)"
    if [[ -n "$PUSH_HITS" ]]; then
      echo "FAIL [push-history]: sensitive pattern found in commits $RANGE"
      echo "Find them with: git log -p $RANGE (matches are not printed here)"
      FAIL=1
    fi
  fi
fi

# 4. Optional gitignored `.privacy-denylist` for owner-specific identifiers/hostnames.
if [[ -f ".privacy-denylist" ]]; then
  while IFS= read -r raw || [[ -n "$raw" ]]; do
    line="${raw%$'\r'}"
    [[ -z "$line" || "$line" == \#* ]] && continue
    scan_pattern "local-denylist" "$line"
    if [[ "$MODE" == "push" && -n "$RANGE" ]]; then
      LOCAL_HITS="$(git log -p --format='%B' "$RANGE" -- . "${SELF_EXCLUDES[@]}" 2>/dev/null | grep -nE "$line" || true)"
      if [[ -n "$LOCAL_HITS" ]]; then
        echo "FAIL [local-denylist-history]: pattern matched in commits $RANGE"
        FAIL=1
      fi
    fi
  done < ".privacy-denylist"
fi

# 5. Optional gitleaks check when installed locally.
if command -v gitleaks >/dev/null 2>&1; then
  if ! gitleaks git --no-banner --redact --log-opts="${RANGE:-HEAD}" >/dev/null 2>&1; then
    echo "FAIL [gitleaks]: run 'gitleaks git --redact' for details."
    FAIL=1
  fi
fi

if (( FAIL != 0 )); then
  echo "Privacy checks FAILED."
  exit 1
fi
echo "Privacy checks passed."
