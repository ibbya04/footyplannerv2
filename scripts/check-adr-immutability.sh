#!/usr/bin/env bash
set -euo pipefail

# Enforces ADR immutability: once a numbered ADR in docs/adr/ is Accepted in HEAD,
# its body cannot be modified or deleted (only its Status line may change, e.g. to
# "Superseded by NNNN").
#
# Usage:
#   scripts/check-adr-immutability.sh          # checks working tree vs HEAD (Gradle)
#   scripts/check-adr-immutability.sh --staged # checks git index vs HEAD (pre-commit)

MODE="working"
if [[ "${1:-}" == "--staged" ]]; then
  MODE="staged"
fi

REPO_ROOT="$(git rev-parse --show-toplevel)"
cd "$REPO_ROOT"

if ! git rev-parse --verify HEAD >/dev/null 2>&1; then
  exit 0
fi

if [[ "$MODE" == "staged" ]]; then
  CHANGED_FILES="$(git diff --cached --name-only --diff-filter=MD -- 'docs/adr/[0-9][0-9][0-9][0-9]-*.md')"
else
  CHANGED_FILES="$(git diff --name-only --diff-filter=MD HEAD -- 'docs/adr/[0-9][0-9][0-9][0-9]-*.md')"
fi

if [[ -z "$CHANGED_FILES" ]]; then
  exit 0
fi

STATUS_REGEX='^- (\*\*)?Status:(\*\*)?[[:space:]]'
ACCEPTED_REGEX='^- (\*\*)?Status:(\*\*)?[[:space:]]+Accepted([[:space:]]|$)'

FAILED=0

while IFS= read -r file; do
  [[ -z "$file" ]] && continue

  head_content="$(git show "HEAD:$file")"
  if ! printf '%s\n' "$head_content" | grep -Eq "$ACCEPTED_REGEX"; then
    continue
  fi

  if [[ "$MODE" == "staged" ]]; then
    if ! git cat-file -e ":$file" 2>/dev/null; then
      echo "ERROR: Accepted ADR '$file' cannot be deleted. Supersede it with a new ADR instead." >&2
      FAILED=1
      continue
    fi
    new_content="$(git show ":$file")"
  else
    if [[ ! -f "$file" ]]; then
      echo "ERROR: Accepted ADR '$file' cannot be deleted. Supersede it with a new ADR instead." >&2
      FAILED=1
      continue
    fi
    new_content="$(cat "$file")"
  fi

  head_body="$(printf '%s\n' "$head_content" | grep -Ev "$STATUS_REGEX" || true)"
  new_body="$(printf '%s\n' "$new_content" | grep -Ev "$STATUS_REGEX" || true)"

  if [[ "$head_body" != "$new_body" ]]; then
    echo "ERROR: Accepted ADR '$file' is immutable. Only its Status line may change (e.g. 'Superseded by NNNN'); create a new ADR for changes." >&2
    FAILED=1
  fi
done <<< "$CHANGED_FILES"

exit "$FAILED"
