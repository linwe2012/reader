#!/usr/bin/env bash
set -euo pipefail

# Strict guardrail for Reader's semantic material schema (QuietMaterial.kt).
# Fails if any raw ModalBottomSheet(, AlertDialog(, DropdownMenu(,
# quietGlassContainerColor(, or Dialog( appears outside core/ui
# (unless immediately preceded by `// material-schema-ignore:`).

REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$REPO_ROOT"

python3 - <<'PY'
import pathlib, re, subprocess, sys

patterns = [
    ("ModalBottomSheet", re.compile(r"\bModalBottomSheet\s*\(")),
    ("AlertDialog", re.compile(r"\bAlertDialog\s*\(")),
    ("DropdownMenu", re.compile(r"\bDropdownMenu\s*\(")),
    ("quietGlassContainerColor", re.compile(r"\bquietGlassContainerColor\s*\(")),
    ("Dialog", re.compile(r"(?<!QuietModal)(?<!QuietAlert)\bDialog\s*\(")),
]

out = subprocess.check_output(
    ["git", "ls-files", "app/src/main/*.kt", "feature/*.kt"],
    text=True,
)
files = [
    f for f in out.splitlines()
    if f.endswith(".kt") and "/generated/" not in f and "core/ui/" not in f
]

# Also handle recursive feature/ kotlin files explicitly
out2 = subprocess.check_output(
    ["git", "ls-files", "--", "app/src/main", "feature"],
    text=True,
)
files = sorted({
    f for f in out2.splitlines()
    if f.endswith(".kt") and "/src/main/" in f and "/generated/" not in f and "/core/ui/" not in f
})

violations = []
for f in files:
    lines = pathlib.Path(f).read_text(encoding="utf-8").splitlines()
    for i, line in enumerate(lines):
        stripped = line.strip()
        if stripped.startswith("//") or stripped.startswith("*") or stripped.startswith("import "):
            continue
        prev = lines[i - 1].strip() if i > 0 else ""
        if "material-schema-ignore:" in line or "material-schema-ignore:" in prev:
            continue
        for name, rx in patterns:
            if rx.search(line):
                violations.append(f"{f}:{i+1}: raw {name}( — use QuietMaterialRole / QuietModal* / QuietAlertDialog / QuietPopupMenu")

if violations:
    print("ERROR: Semantic material schema violations found:", file=sys.stderr)
    for v in violations:
        print(" ", v, file=sys.stderr)
    sys.exit(1)

print(f"Material schema check passed across {len(files)} Kotlin files (0 violations).")
PY
