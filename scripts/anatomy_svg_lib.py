#!/usr/bin/env python3
"""Shared anatomical SVG renderer backed by vulovix/body-muscles (Apache 2.0).

Loads normalized absolute M/L/C/Z paths from docs/dictionaries/body_muscles_paths.json
(89 front + back anatomical regions) so both the Strength & Anatomy and Yoga Anatomy
dictionaries render crisp, medically proportioned body maps in SvgFrameRenderer.kt.
"""

from __future__ import annotations

import json
import re
from pathlib import Path
from typing import Any

PATHS_FILE = Path(__file__).resolve().parent.parent / "docs/dictionaries/body_muscles_paths.json"

BG_FILL = "#F7F4EE"
BG_STROKE = "#DDD6C8"
BASE_FILL = "#E6DFD2"
BASE_STROKE = "#8F8678"
PRIMARY_FILL = "#D94B3D"
PRIMARY_STROKE = "#96241B"
SECONDARY_FILL = "#E09F3E"
SECONDARY_STROKE = "#9E6816"
STRETCH_FILL = "#2B7A78"
STRETCH_STROKE = "#174B49"
LABEL_INK = "#5C5549"

# Maps semantic muscle/joint keys to exact vulovix/body-muscles region IDs.
REGION_MAP: dict[str, list[str]] = {
    "chest": ["chest-upper-left", "chest-lower-left", "chest-upper-right", "chest-lower-right"],
    "pectoralis_minor": ["chest-upper-left", "chest-upper-right"],
    "serratus": ["serratus-anterior-left", "serratus-anterior-right"],
    "deltoid": [
        "shoulder-front-left", "shoulder-side-left", "shoulder-front-right", "shoulder-side-right",
        "deltoid-rear-left", "deltoid-rear-right",
    ],
    "anterior_deltoid": ["shoulder-front-left", "shoulder-front-right"],
    "lateral_deltoid": ["shoulder-side-left", "shoulder-side-right"],
    "rear_deltoid": ["deltoid-rear-left", "deltoid-rear-right"],
    "rotator_cuff": ["deltoid-rear-left", "deltoid-rear-right", "traps-mid-left", "traps-mid-right"],
    "biceps": ["biceps-left", "biceps-right"],
    "brachialis": ["biceps-left", "biceps-right", "elbow-left", "elbow-right"],
    "forearm": [
        "forearm-left", "forearm-right",
        "forearm-flexors-left", "forearm-extensors-left",
        "forearm-flexors-right", "forearm-extensors-right",
    ],
    "triceps": [
        "triceps-long-left", "triceps-lateral-left",
        "triceps-long-right", "triceps-lateral-right",
    ],
    "traps": [
        "traps-upper-left", "traps-mid-left", "traps-lower-left",
        "traps-upper-right", "traps-mid-right", "traps-lower-right",
    ],
    "neck": ["neck-left", "neck-right", "nape"],
    "rhomboids": ["traps-mid-left", "traps-mid-right", "lats-upper-left", "lats-upper-right"],
    "lats": [
        "lats-upper-left", "lats-mid-left", "lats-lower-left",
        "lats-upper-right", "lats-mid-right", "lats-lower-right",
    ],
    "erector_spinae": [
        "spine", "lower-back-erectors-left", "lower-back-erectors-right",
        "lower-back-ql-left", "lower-back-ql-right",
    ],
    "abs": ["abs-upper-left", "abs-lower-left", "abs-upper-right", "abs-lower-right"],
    "obliques": ["obliques-left", "obliques-right"],
    "transverse_abs": [
        "abs-upper-left", "abs-lower-left", "abs-upper-right", "abs-lower-right",
        "obliques-left", "obliques-right",
    ],
    "glutes": ["gluteus-maximus-left", "gluteus-maximus-right"],
    "gluteus_medius": ["gluteus-medius-left", "gluteus-medius-right"],
    "hip_flexors": ["hip-flexor-left", "hip-flexor-right"],
    "quads": ["quads-left", "quads-right"],
    "vastus_medialis": ["quads-left", "quads-right", "knee-left", "knee-right"],
    "vastus_lateralis": ["quads-left", "quads-right"],
    "adductors": ["adductors-left", "adductors-right"],
    "hamstrings": [
        "hamstrings-medial-left", "hamstrings-lateral-left",
        "hamstrings-medial-right", "hamstrings-lateral-right",
    ],
    "calves": [
        "calves-gastroc-medial-left", "calves-gastroc-lateral-left",
        "calves-gastroc-medial-right", "calves-gastroc-lateral-right",
    ],
    "soleus": ["calves-soleus-left", "calves-soleus-right"],
    "tibialis_anterior": ["tibialis-anterior-left", "tibialis-anterior-right"],
    # Joints & skeletal landmarks
    "joint_shoulder": [
        "shoulder-front-left", "shoulder-side-left", "shoulder-front-right", "shoulder-side-right",
        "deltoid-rear-left", "deltoid-rear-right",
    ],
    "scapula": ["traps-mid-left", "traps-mid-right", "lats-upper-left", "lats-upper-right"],
    "joint_elbow": ["elbow-left", "elbow-right"],
    "joint_wrist": ["hand-left", "hand-right", "hand-back-left", "hand-back-right"],
    "joint_spine": ["spine", "lower-back-erectors-left", "lower-back-erectors-right"],
    "joint_hip": ["hip-flexor-left", "hip-flexor-right", "gluteus-medius-left", "gluteus-medius-right"],
    "joint_knee": ["knee-left", "knee-right", "knee-back-left", "knee-back-right"],
    "joint_ankle": ["foot-left", "foot-right", "foot-back-left", "foot-back-right"],
    "head_brain": ["head", "face", "head-back"],
}

_CACHE: dict[str, Any] | None = None
_COORD_RE = re.compile(r"([MLC])\s+([-+]?\d+(?:\.\d+)?)\s+([-+]?\d+(?:\.\d+)?)")


def _load_paths() -> dict[str, Any]:
    global _CACHE
    if _CACHE is None:
        _CACHE = json.loads(PATHS_FILE.read_text(encoding="utf-8"))
    return _CACHE


def _expand_ids(regions: list[str] | None) -> set[str]:
    out: set[str] = set()
    for r in regions or []:
        out.update(REGION_MAP.get(r, [r]))
    return out


def make_body_map_svg(
    primary_regions: list[str],
    secondary_regions: list[str] | None = None,
    secondary_is_stretch: bool = False,
    is_joint: bool = False,
    footer_left: str = "ANTERIOR",
    footer_right: str = "POSTERIOR",
) -> dict[str, Any]:
    """Renders a dual Anterior + Posterior 89-region anatomical SVG from vulovix/body-muscles."""
    data = _load_paths()
    p_ids = _expand_ids(primary_regions)
    s_ids = _expand_ids(secondary_regions) - p_ids

    p_fill, p_stroke = (STRETCH_FILL, STRETCH_STROKE) if is_joint else (PRIMARY_FILL, PRIMARY_STROKE)
    s_fill, s_stroke = (STRETCH_FILL, STRETCH_STROKE) if secondary_is_stretch else (SECONDARY_FILL, SECONDARY_STROKE)

    els: list[str] = [
        f'<rect x="1" y="1" width="186" height="210" rx="10" fill="{BG_FILL}" stroke="{BG_STROKE}" stroke-width="1.0"/>',
        f'<line x1="94" y1="12" x2="94" y2="196" stroke="{BG_STROKE}" stroke-width="0.9" stroke-dasharray="3 3"/>',
    ]

    for item in data["front"] + data["back"]:
        mid = item["id"]
        if mid in p_ids:
            fill, stroke, sw = p_fill, p_stroke, "0.65"
        elif mid in s_ids:
            fill, stroke, sw = s_fill, s_stroke, "0.55"
        else:
            fill, stroke, sw = BASE_FILL, BASE_STROKE, "0.45"
        els.append(f'<path d="{item["d"]}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"/>')

    els.append(
        f'<text x="51" y="205" font-size="8.5" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{footer_left}</text>'
    )
    els.append(
        f'<text x="137" y="205" font-size="8.5" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{footer_right}</text>'
    )
    svg = f'<svg viewBox="0 0 188 212" width="188" height="212">{"".join(els)}</svg>'
    return {
        "type": "svg_frames",
        "width": 188,
        "height": 212,
        "frames": [{"svg": svg, "durationMs": 2000}],
    }


def _shift_path_x(d: str, dx: float) -> str:
    """Shifts all X coordinates in an absolute M/L/C/Z path by dx."""
    tokens = d.split()
    out: list[str] = []
    i = 0
    while i < len(tokens):
        tok = tokens[i]
        if tok in ("M", "L"):
            out.append(tok)
            out.append(f"{float(tokens[i + 1]) + dx:.1f}")
            out.append(tokens[i + 2])
            i += 3
        elif tok == "C":
            out.append("C")
            for k in range(3):
                out.append(f"{float(tokens[i + 1 + k * 2]) + dx:.1f}")
                out.append(tokens[i + 2 + k * 2])
            i += 7
        else:
            out.append(tok)
            i += 1
    return " ".join(out)


def render_single_view_paths(
    primary_regions: list[str],
    secondary_regions: list[str] | None,
    use_back: bool,
    target_center_x: float = 212.0,
    secondary_is_stretch: bool = False,
) -> list[str]:
    """Renders either the front or back body-muscles view shifted to target_center_x (inside a 280x210 SVG)."""
    data = _load_paths()
    p_ids = _expand_ids(primary_regions)
    s_ids = _expand_ids(secondary_regions) - p_ids
    s_fill, s_stroke = (STRETCH_FILL, STRETCH_STROKE) if secondary_is_stretch else (SECONDARY_FILL, SECONDARY_STROKE)

    items = data["back"] if use_back else data["front"]
    orig_cx = data["backCenterX"] if use_back else data["frontCenterX"]
    dx = target_center_x - orig_cx

    els: list[str] = []
    for item in items:
        mid = item["id"]
        if mid in p_ids:
            fill, stroke, sw = PRIMARY_FILL, PRIMARY_STROKE, "0.65"
        elif mid in s_ids:
            fill, stroke, sw = s_fill, s_stroke, "0.55"
        else:
            fill, stroke, sw = BASE_FILL, BASE_STROKE, "0.45"
        shifted_d = _shift_path_x(item["d"], dx)
        els.append(f'<path d="{shifted_d}" fill="{fill}" stroke="{stroke}" stroke-width="{sw}"/>')
    return els
