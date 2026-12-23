#!/usr/bin/env bash
set -euo pipefail

# Enforces Flyway migration immutability: once a versioned migration (V*.sql)
# is committed in HEAD, it cannot be modified, renamed, or deleted (doing so
# breaks Flyway checksum validation on existing databases). Add a new V{N+1}__.sql
# migration instead.
#
# Usage:
#   scripts/check-flyway-immutability.sh          # checks working tree vs HEAD (Gradle)
#   scripts/check-flyway-immutability.sh --staged # checks git index vs HEAD (pre-commit)

MODE="working"
if [[ "${1:-}" == "--staged" ]]; then
  MODE="staged"
fi

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

if ! git rev-parse --verify HEAD >/dev/null 2>&1; then
  exit 0
fi

PATTERN="backend/src/main/resources/db/migration/V*.sql"

if [[ "$MODE" == "staged" ]]; then
  CHANGED_FILES="$(git diff --cached --name-only --diff-filter=MDR -- "$PATTERN")"
else
  CHANGED_FILES="$(git diff --name-only --diff-filter=MDR HEAD -- "$PATTERN")"
fi

if [[ -z "$CHANGED_FILES" ]]; then
  exit 0
fi

while IFS= read -r file; do
  [[ -z "$file" ]] && continue
  echo "ERROR: Committed Flyway migration '$file' is immutable and cannot be modified, renamed, or deleted. Add a new versioned migration instead." >&2
done <<< "$CHANGED_FILES"

exit 1
