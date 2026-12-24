#!/usr/bin/env python3
"""Validate a custom dictionary pack (.json or .yaml) and compile it to .json.gz.

Usage:
    python3 scripts/pack_dictionary.py docs/dictionaries/go_dictionary.json \
        feature/reader/src/main/res/raw/go_dictionary.json.gz
"""

from __future__ import annotations

import gzip
import json
import sys
from pathlib import Path
from typing import Any

VALID_MARKERS = {"liberty", "danger", "forbidden_ko", "triangle", "circle"}
ORTHO = ((-1, 0), (1, 0), (0, -1), (0, 1))


def load_source(path: Path) -> dict[str, Any]:
    text = path.read_text(encoding="utf-8")
    if path.suffix.lower() in {".yaml", ".yml"}:
        try:
            import yaml  # type: ignore
        except ImportError as exc:
            raise SystemExit("PyYAML is required for .yaml/.yml input (pip install pyyaml)") from exc
        data = yaml.safe_load(text)
    else:
        data = json.loads(text)
    if not isinstance(data, dict):
        raise SystemExit(f"Expected top-level object in {path}")
    return data


def neighbors(size: int, pt: tuple[int, int]) -> list[tuple[int, int]]:
    x, y = pt
    return [(x + dx, y + dy) for dx, dy in ORTHO if 0 <= x + dx < size and 0 <= y + dy < size]


def group_and_libs(
    size: int,
    board: dict[tuple[int, int], str],
    start: tuple[int, int],
) -> tuple[set[tuple[int, int]], set[tuple[int, int]]]:
    color = board[start]
    seen = {start}
    libs: set[tuple[int, int]] = set()
    stack = [start]
    while stack:
        cur = stack.pop()
        for nb in neighbors(size, cur):
            occ = board.get(nb)
            if occ is None:
                libs.add(nb)
            elif occ == color and nb not in seen:
                seen.add(nb)
                stack.append(nb)
    return seen, libs


def validate_go_board(entry_id: str, visual: dict[str, Any]) -> None:
    size = visual["boardSize"]
    if not isinstance(size, int) or size < 3 or size > 19:
        raise ValueError(f"{entry_id}: invalid boardSize {size}")
    board: dict[tuple[int, int], str] = {}
    for color, key in (("B", "initialBlack"), ("W", "initialWhite")):
        for coord in visual.get(key, []):
            pt = (int(coord[0]), int(coord[1]))
            if not (0 <= pt[0] < size and 0 <= pt[1] < size):
                raise ValueError(f"{entry_id}: {color} stone {pt} out of bounds")
            if pt in board:
                raise ValueError(f"{entry_id}: duplicate/overlapping stone at {pt}")
            board[pt] = color
    for pt in list(board):
        _, libs = group_and_libs(size, board, pt)
        if not libs:
            raise ValueError(f"{entry_id}: initial group at {pt} has zero liberties")

    for marker in visual.get("initialMarkers", []):
        validate_marker(entry_id, size, marker)

    for idx, step in enumerate(visual.get("steps", []), start=1):
        color = step["color"]
        if color not in {"B", "W"}:
            raise ValueError(f"{entry_id} step {idx}: invalid color {color}")
        pt = (int(step["x"]), int(step["y"]))
        if not (0 <= pt[0] < size and 0 <= pt[1] < size):
            raise ValueError(f"{entry_id} step {idx}: point {pt} out of bounds")
        if pt in board:
            raise ValueError(f"{entry_id} step {idx}: intersection {pt} occupied")
        board[pt] = color
        opp = "W" if color == "B" else "B"
        captured: set[tuple[int, int]] = set()
        for nb in neighbors(size, pt):
            if board.get(nb) == opp:
                grp, libs = group_and_libs(size, board, nb)
                if not libs:
                    captured |= grp
        for stone in captured:
            del board[stone]
        _, self_libs = group_and_libs(size, board, pt)
        if not self_libs:
            raise ValueError(f"{entry_id} step {idx}: illegal suicide move {color}@{pt}")
        for marker in step.get("markers", []):
            validate_marker(entry_id, size, marker)


def validate_marker(entry_id: str, size: int, marker: dict[str, Any]) -> None:
    mtype = marker["type"]
    if mtype not in VALID_MARKERS:
        raise ValueError(f"{entry_id}: invalid marker type {mtype}")
    x, y = int(marker["x"]), int(marker["y"])
    if not (0 <= x < size and 0 <= y < size):
        raise ValueError(f"{entry_id}: marker {(x, y)} out of bounds")


def validate_pack(pack: dict[str, Any]) -> tuple[int, int]:
    if pack.get("schemaVersion") != 1:
        raise ValueError(f"Unsupported schemaVersion: {pack.get('schemaVersion')}")
    seen_ids: set[str] = set()
    seen_aliases: dict[str, str] = {}
    go_count = 0
    for entry in pack.get("entries", []):
        eid = entry["id"]
        if eid in seen_ids:
            raise ValueError(f"Duplicate entry id: {eid}")
        seen_ids.add(eid)
        for alias in entry.get("aliases", []):
            key = alias.strip().lower()
            if key in seen_aliases and seen_aliases[key] != eid:
                raise ValueError(f"Duplicate alias '{alias}' in {seen_aliases[key]} and {eid}")
            seen_aliases[key] = eid
        visual = entry.get("visual") or {"type": "none"}
        vtype = visual.get("type", "none")
        if vtype == "go_board":
            validate_go_board(eid, visual)
            go_count += 1
        elif vtype == "svg_frames":
            if not visual.get("frames"):
                raise ValueError(f"{eid}: svg_frames must contain at least 1 frame")
        elif vtype != "none":
            raise ValueError(f"{eid}: unknown visual type '{vtype}'")
    return len(seen_ids), go_count


def main() -> None:
    if len(sys.argv) != 3:
        raise SystemExit("Usage: pack_dictionary.py <input.json|yaml> <output.json.gz>")
    src = Path(sys.argv[1])
    dst = Path(sys.argv[2])
    pack = load_source(src)
    entry_count, go_count = validate_pack(pack)
    compact = json.dumps(pack, ensure_ascii=False, separators=(",", ":")).encode("utf-8")
    dst.parent.mkdir(parents=True, exist_ok=True)
    with dst.open("wb") as raw_out:
        with gzip.GzipFile(filename="", mode="wb", fileobj=raw_out, mtime=0) as gz:
            gz.write(compact)
    gz_size = dst.stat().st_size
    ratio = (gz_size / len(compact) * 100) if compact else 0.0
    print(
        f"OK: {entry_count} entries ({go_count} go_board) -> {dst} "
        f"({len(compact)} B raw JSON -> {gz_size} B gzip, {ratio:.1f}%)"
    )


if __name__ == "__main__":
    main()
