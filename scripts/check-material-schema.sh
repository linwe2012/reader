#!/usr/bin/env bash
set -euo pipefail

# Foolproof guardrail for Reader's semantic material schema (QuietMaterial.kt).
# - Hard failure: raw ModalBottomSheet( anywhere outside core/ui.
# - Visibility report: remaining legacy raw Dialog( / AlertDialog( / DropdownMenu( /
#   quietGlassContainerColor( calls outside core/ui so future migrations finish cleanly.

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

ERRORS=0

if RAW_SHEETS="$(git grep -nE '\bModalBottomSheet\s*\(' -- app/src/main/ feature/ ':!core/ui/' 2>/dev/null)"; then
  echo "ERROR: Raw ModalBottomSheet( found outside core/ui — use QuietModalSheet(role = ...):" >&2
  echo "$RAW_SHEETS" >&2
  ERRORS=1
fi

for pattern in '\bDropdownMenu\s*\(' '\bquietGlassContainerColor\s*\(' '\bDialog\s*\(' '\bAlertDialog\s*\('; do
  COUNT="$(git grep -cE "$pattern" -- app/src/main/ feature/ 2>/dev/null | awk -F: '{s+=$2} END {print s+0}')"
  if [[ "$COUNT" -gt 0 ]]; then
    echo "NOTE: $COUNT legacy match(es) for $pattern outside core/ui (prefer QuietPopupMenu / QuietModalDialog)."
  fi
done

if [[ "$ERRORS" -ne 0 ]]; then
  exit 1
fi
echo "Material schema check passed (0 raw ModalBottomSheet calls outside core/ui)."
