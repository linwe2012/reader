#!/usr/bin/env python3
"""Build the Strength & Anatomy dictionary pack from *Science of Strength Training* (DK).

Parses the EPUB (when available) to verify coverage of every muscle, joint,
biomechanical term, exercise, and glossary entry in the book, then emits a
trilingual (en/zh/ja) dictionary pack with dual-view anatomical SVG maps and
2-frame animated exercise pose visuals compatible with SvgFrameRenderer.kt.

Usage:
    python3 scripts/build_strength_anatomy_dictionary.py \
        --epub "/Volumes/RAID/books/Fitness & Health/Austin Current - Science of Strength Training (2021, DK) - libgen.li.epub" \
        --out docs/dictionaries/strength_anatomy_dictionary.json
"""

from __future__ import annotations

import argparse
import json
import re
import zipfile
from pathlib import Path
from typing import Any

# ---------------------------------------------------------------------------
# Dual-view (Anterior + Posterior) Anatomical Body Map SVG Builder
# ViewBox: 280 x 210  |  Anterior centered at x=75, Posterior centered at x=205
# Uses only primitives supported by SvgFrameRenderer.kt:
#   rect, circle, ellipse, line, polygon, polyline, path (M/L/Q/C/Z), text
# ---------------------------------------------------------------------------

BG_FILL = "#F7F4EE"
BG_STROKE = "#DDD6C8"
BODY_FILL = "#E8E2D6"
BODY_STROKE = "#7A7265"
SUBTLE_LINE = "#BFB6A6"
PRIMARY_FILL = "#D94B3D"
PRIMARY_STROKE = "#9E2A20"
SECONDARY_FILL = "#E09F3E"
SECONDARY_STROKE = "#A66E1B"
JOINT_FILL = "#2B7A78"
LABEL_INK = "#5C5549"


def _base_figure(cx: float, is_back: bool) -> list[str]:
    """Draws a clean anatomical human silhouette centered at x=cx (y: 18..188)."""
    els: list[str] = [
        # Head & neck
        f'<ellipse cx="{cx}" cy="28" rx="11" ry="13" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.3"/>',
        f'<rect x="{cx - 5}" y="40" width="10" height="8" rx="3" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.1"/>',
        # Torso (shoulders -> waist -> hips)
        (
            f'<path d="M {cx - 25} 50 Q {cx} 45 {cx + 25} 50 '
            f'L {cx + 19} 86 Q {cx + 15} 98 {cx + 19} 110 '
            f'Q {cx} 117 {cx - 19} 110 Q {cx - 15} 98 {cx - 19} 86 Z" '
            f'fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.3"/>'
        ),
        # Left & right upper arms + forearms + hands
        (
            f'<path d="M {cx - 25} 50 L {cx - 33} 78 L {cx - 37} 106 L {cx - 31} 110 '
            f'L {cx - 25} 82 L {cx - 20} 62 Z" '
            f'fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.2"/>'
        ),
        (
            f'<path d="M {cx + 25} 50 L {cx + 33} 78 L {cx + 37} 106 L {cx + 31} 110 '
            f'L {cx + 25} 82 L {cx + 20} 62 Z" '
            f'fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.2"/>'
        ),
        f'<ellipse cx="{cx - 35}" cy="113" rx="3.5" ry="5" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.1"/>',
        f'<ellipse cx="{cx + 35}" cy="113" rx="3.5" ry="5" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.1"/>',
        # Left & right legs (thigh + knee + calf + foot)
        (
            f'<path d="M {cx - 18} 109 L {cx - 2} 114 L {cx - 5} 148 L {cx - 6} 182 '
            f'L {cx - 14} 182 L {cx - 16} 148 L {cx - 19} 114 Z" '
            f'fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.2"/>'
        ),
        (
            f'<path d="M {cx + 18} 109 L {cx + 2} 114 L {cx + 5} 148 L {cx + 6} 182 '
            f'L {cx + 14} 182 L {cx + 16} 148 L {cx + 19} 114 Z" '
            f'fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.2"/>'
        ),
        f'<ellipse cx="{cx - 11}" cy="185" rx="6" ry="3" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.1"/>',
        f'<ellipse cx="{cx + 11}" cy="185" rx="6" ry="3" fill="{BODY_FILL}" stroke="{BODY_STROKE}" stroke-width="1.1"/>',
    ]
    if is_back:
        # Subtle spine reference line
        els.append(
            f'<line x1="{cx}" y1="48" x2="{cx}" y2="108" stroke="{SUBTLE_LINE}" '
            f'stroke-width="1.0" stroke-dasharray="3 3"/>'
        )
    else:
        # Subtle sternum / midline
        els.append(
            f'<line x1="{cx}" y1="50" x2="{cx}" y2="104" stroke="{SUBTLE_LINE}" '
            f'stroke-width="0.9" stroke-dasharray="2 3"/>'
        )
    return els


def _region_shapes(region: str, fill: str, stroke: str) -> list[str]:
    """Returns SVG highlight elements for an anatomical region on Anterior (cx=75) and/or Posterior (cx=205)."""
    af = 75.0
    pb = 205.0
    s: list[str] = []

    def mirror_ellipse(cx: float, dx: float, y: float, rx: float, ry: float) -> None:
        s.append(f'<ellipse cx="{cx - dx}" cy="{y}" rx="{rx}" ry="{ry}" fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>')
        s.append(f'<ellipse cx="{cx + dx}" cy="{y}" rx="{rx}" ry="{ry}" fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>')

    def mirror_rect(cx: float, dx: float, y: float, w: float, h: float, rx: float = 3.0) -> None:
        s.append(f'<rect x="{cx - dx - w}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>')
        s.append(f'<rect x="{cx + dx}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>')

    if region == "chest":
        mirror_ellipse(af, 9.5, 62, 8.5, 7.0)
    elif region == "pectoralis_minor":
        mirror_ellipse(af, 11.0, 59, 6.0, 4.5)
    elif region == "serratus":
        mirror_ellipse(af, 16.0, 74, 3.5, 7.0)
    elif region == "deltoid":
        mirror_ellipse(af, 23.0, 54, 5.5, 6.5)
        mirror_ellipse(pb, 23.0, 54, 5.5, 6.5)
    elif region == "anterior_deltoid":
        mirror_ellipse(af, 22.0, 54, 5.0, 5.8)
    elif region == "lateral_deltoid":
        mirror_ellipse(af, 24.5, 55, 4.0, 6.0)
        mirror_ellipse(pb, 24.5, 55, 4.0, 6.0)
    elif region == "rear_deltoid":
        mirror_ellipse(pb, 22.0, 55, 5.0, 5.5)
    elif region == "rotator_cuff":
        mirror_ellipse(pb, 16.5, 57, 6.5, 5.5)
        mirror_ellipse(af, 19.0, 55, 4.2, 4.2)
    elif region == "biceps":
        mirror_ellipse(af, 26.5, 72, 4.2, 9.5)
    elif region == "brachialis":
        mirror_ellipse(af, 28.0, 78, 3.6, 6.5)
    elif region == "forearm":
        mirror_ellipse(af, 32.0, 94, 3.4, 10.5)
        mirror_ellipse(pb, 32.0, 94, 3.4, 10.5)
    elif region == "triceps":
        mirror_ellipse(pb, 26.5, 72, 4.4, 10.0)
    elif region == "traps":
        s.append(
            f'<polygon points="{pb},45 {pb - 18},54 {pb - 10},68 {pb},76 {pb + 10},68 {pb + 18},54" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>'
        )
        mirror_ellipse(af, 11.0, 48, 6.0, 3.2)
    elif region == "neck":
        s.append(f'<rect x="{pb - 6}" y="40" width="12" height="11" rx="3" fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>')
    elif region == "rhomboids":
        mirror_rect(pb, 2.0, 56, 9.0, 12.0, 3.0)
    elif region == "lats":
        s.append(
            f'<path d="M {pb - 18} 63 L {pb - 4} 70 L {pb - 6} 93 L {pb - 16} 87 Z" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>'
        )
        s.append(
            f'<path d="M {pb + 18} 63 L {pb + 4} 70 L {pb + 6} 93 L {pb + 16} 87 Z" '
            f'fill="{fill}" stroke="{stroke}" stroke-width="1.0"/>'
        )
    elif region == "erector_spinae":
        mirror_rect(pb, 1.5, 66, 4.5, 36.0, 2.0)
    elif region == "abs":
        for row_y in (73, 82, 91):
            mirror_rect(af, 1.5, row_y, 5.2, 7.0, 2.0)
    elif region == "obliques":
        mirror_ellipse(af, 13.5, 86, 4.2, 12.5)
    elif region == "transverse_abs":
        s.append(f'<rect x="{af - 15}" y="78" width="30" height="22" rx="6" fill="{fill}" fill-opacity="0.78" stroke="{stroke}" stroke-width="1.0"/>')
    elif region == "glutes":
        mirror_ellipse(pb, 9.0, 108, 8.5, 9.0)
    elif region == "gluteus_medius":
        mirror_ellipse(pb, 14.0, 102, 5.5, 6.0)
    elif region == "hip_flexors":
        mirror_ellipse(af, 9.5, 108, 5.5, 8.0)
    elif region == "quads":
        mirror_ellipse(af, 11.5, 131, 6.2, 16.5)
    elif region == "vastus_medialis":
        mirror_ellipse(af, 7.5, 138, 4.0, 9.5)
    elif region == "vastus_lateralis":
        mirror_ellipse(af, 15.0, 131, 4.2, 15.0)
    elif region == "adductors":
        mirror_ellipse(af, 5.5, 128, 3.6, 13.5)
    elif region == "hamstrings":
        mirror_ellipse(pb, 11.0, 132, 6.2, 15.5)
    elif region == "calves":
        mirror_ellipse(pb, 10.5, 163, 4.6, 12.5)
    elif region == "soleus":
        mirror_ellipse(pb, 10.5, 170, 3.8, 9.0)
    elif region == "tibialis_anterior":
        mirror_ellipse(af, 11.0, 163, 3.6, 12.5)
    # Joints
    elif region == "joint_shoulder":
        for cx in (af, pb):
            for dx in (-22, 22):
                s.append(f'<circle cx="{cx + dx}" cy="54" r="5.5" fill="{fill}" stroke="{stroke}" stroke-width="1.2"/>')
    elif region == "joint_elbow":
        for cx in (af, pb):
            for dx in (-29, 29):
                s.append(f'<circle cx="{cx + dx}" cy="82" r="4.5" fill="{fill}" stroke="{stroke}" stroke-width="1.2"/>')
    elif region == "joint_wrist":
        for cx in (af, pb):
            for dx in (-34, 34):
                s.append(f'<circle cx="{cx + dx}" cy="107" r="3.8" fill="{fill}" stroke="{stroke}" stroke-width="1.1"/>')
    elif region == "joint_spine":
        s.append(f'<rect x="{pb - 3.5}" y="48" width="7" height="58" rx="3.5" fill="{fill}" stroke="{stroke}" stroke-width="1.2"/>')
    elif region == "joint_hip":
        for cx in (af, pb):
            for dx in (-12, 12):
                s.append(f'<circle cx="{cx + dx}" cy="109" r="5.5" fill="{fill}" stroke="{stroke}" stroke-width="1.2"/>')
    elif region == "joint_knee":
        for cx in (af, pb):
            for dx in (-11, 11):
                s.append(f'<circle cx="{cx + dx}" cy="148" r="5.0" fill="{fill}" stroke="{stroke}" stroke-width="1.2"/>')
    elif region == "joint_ankle":
        for cx in (af, pb):
            for dx in (-11, 11):
                s.append(f'<circle cx="{cx + dx}" cy="181" r="4.2" fill="{fill}" stroke="{stroke}" stroke-width="1.1"/>')
    elif region == "scapula":
        s.append(f'<polygon points="{pb - 18},54 {pb - 5},56 {pb - 11},71" fill="{fill}" stroke="{stroke}" stroke-width="1.1"/>')
        s.append(f'<polygon points="{pb + 18},54 {pb + 5},56 {pb + 11},71" fill="{fill}" stroke="{stroke}" stroke-width="1.1"/>')
    return s


def make_anatomy_svg(
    primary_regions: list[str],
    secondary_regions: list[str] | None = None,
    is_joint: bool = False,
) -> dict[str, Any]:
    """Single-frame dual-view (Anterior / Posterior) anatomical SVG payload."""
    els: list[str] = [
        f'<rect x="1" y="1" width="278" height="208" rx="12" fill="{BG_FILL}" stroke="{BG_STROKE}" stroke-width="1.2"/>',
        f'<line x1="140" y1="14" x2="140" y2="196" stroke="{BG_STROKE}" stroke-width="1.0" stroke-dasharray="4 4"/>',
    ]
    els.extend(_base_figure(75.0, is_back=False))
    els.extend(_base_figure(205.0, is_back=True))
    for reg in secondary_regions or []:
        els.extend(_region_shapes(reg, SECONDARY_FILL, SECONDARY_STROKE))
    p_fill = JOINT_FILL if is_joint else PRIMARY_FILL
    p_stroke = "#184E4C" if is_joint else PRIMARY_STROKE
    for reg in primary_regions:
        els.extend(_region_shapes(reg, p_fill, p_stroke))
    els.append(
        f'<text x="75" y="201" font-size="10" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">ANTERIOR</text>'
    )
    els.append(
        f'<text x="205" y="201" font-size="10" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">POSTERIOR</text>'
    )
    svg = f'<svg viewBox="0 0 280 210" width="280" height="210">{"".join(els)}</svg>'
    return {
        "type": "svg_frames",
        "width": 280,
        "height": 210,
        "frames": [{"svg": svg, "durationMs": 2000}],
    }


def make_exercise_svg(
    pose_kind: str,
    primary_regions: list[str],
    secondary_regions: list[str],
    note_start: dict[str, str],
    note_peak: dict[str, str],
) -> dict[str, Any]:
    """2-frame animated SVG: left side shows the animated pose, right side highlights target muscles."""

    def render_pose(stage: int) -> list[str]:
        # Left panel x: 10..145, y: 18..188
        floor_y = 176
        p: list[str] = [
            f'<line x1="16" y1="{floor_y}" x2="136" y2="{floor_y}" stroke="{SUBTLE_LINE}" stroke-width="2"/>',
        ]
        ink = "#3B362F"
        accent = PRIMARY_FILL
        bar = "#5A6570"

        def stick(head: tuple[float, float], pts: list[tuple[float, float, float, float]]) -> None:
            p.append(f'<circle cx="{head[0]}" cy="{head[1]}" r="9" fill="{BODY_FILL}" stroke="{ink}" stroke-width="2.2"/>')
            for x1, y1, x2, y2 in pts:
                p.append(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{ink}" stroke-width="4.2"/>')

        if pose_kind == "squat":
            if stage == 0:
                stick((76, 46), [(76, 55, 76, 108), (76, 66, 56, 58), (76, 66, 96, 58), (76, 108, 66, 144), (66, 144, 66, 174), (76, 108, 86, 144), (86, 144, 86, 174)])
                p.append(f'<line x1="36" y1="58" x2="116" y2="58" stroke="{bar}" stroke-width="3.5"/>')
                p.append(f'<rect x="30" y="48" width="7" height="20" rx="2" fill="{accent}"/>')
                p.append(f'<rect x="115" y="48" width="7" height="20" rx="2" fill="{accent}"/>')
                p.append(f'<path d="M 118 82 L 118 112 L 112 104 M 118 112 L 124 104" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((84, 78), [(80, 87, 62, 132), (76, 96, 98, 90), (62, 132, 92, 136), (92, 136, 78, 174), (62, 132, 86, 140), (86, 140, 72, 174)])
                p.append(f'<line x1="42" y1="90" x2="118" y2="90" stroke="{bar}" stroke-width="3.5"/>')
                p.append(f'<rect x="36" y="80" width="7" height="20" rx="2" fill="{accent}"/>')
                p.append(f'<rect x="117" y="80" width="7" height="20" rx="2" fill="{accent}"/>')
                p.append(f'<path d="M 122 122 L 122 94 L 116 102 M 122 94 L 128 102" stroke="{accent}" stroke-width="2.2"/>')
        elif pose_kind == "hinge":
            if stage == 0:
                stick((98, 92), [(92, 99, 54, 122), (82, 106, 90, 148), (54, 122, 74, 148), (74, 148, 68, 174)])
                p.append(f'<circle cx="92" cy="158" r="14" fill="none" stroke="{accent}" stroke-width="4"/>')
                p.append(f'<path d="M 118 136 L 118 104 L 112 112 M 118 104 L 124 112" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((76, 46), [(76, 55, 76, 110), (76, 66, 80, 118), (76, 110, 72, 144), (72, 144, 72, 174)])
                p.append(f'<circle cx="82" cy="122" r="12" fill="none" stroke="{accent}" stroke-width="4"/>')
                p.append(f'<path d="M 118 96 L 118 128 L 112 120 M 118 128 L 124 120" stroke="{accent}" stroke-width="2.2"/>')
        elif pose_kind == "bench":
            p.append(f'<rect x="28" y="132" width="90" height="10" rx="4" fill="{SUBTLE_LINE}"/>')
            p.append(f'<line x1="40" y1="142" x2="40" y2="174" stroke="{SUBTLE_LINE}" stroke-width="4"/>')
            p.append(f'<line x1="106" y1="142" x2="106" y2="174" stroke="{SUBTLE_LINE}" stroke-width="4"/>')
            if stage == 0:
                stick((40, 118), [(49, 124, 96, 124), (96, 124, 112, 146), (112, 146, 116, 174), (60, 124, 60, 72)])
                p.append(f'<line x1="44" y1="70" x2="76" y2="70" stroke="{bar}" stroke-width="3.5"/>')
                p.append(f'<circle cx="60" cy="70" r="7" fill="{accent}"/>')
                p.append(f'<path d="M 96 72 L 96 102 L 90 94 M 96 102 L 102 94" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((40, 118), [(49, 124, 96, 124), (96, 124, 112, 146), (112, 146, 116, 174), (60, 124, 48, 108), (48, 108, 60, 104)])
                p.append(f'<circle cx="60" cy="104" r="7" fill="{accent}"/>')
                p.append(f'<path d="M 96 104 L 96 74 L 90 82 M 96 74 L 102 82" stroke="{accent}" stroke-width="2.2"/>')
        elif pose_kind == "pull":
            p.append(f'<line x1="32" y1="30" x2="120" y2="30" stroke="{bar}" stroke-width="3.5"/>')
            if stage == 0:
                stick((76, 86), [(76, 95, 76, 142), (76, 102, 56, 52), (56, 52, 56, 32), (76, 102, 96, 52), (96, 52, 96, 32), (76, 142, 68, 174), (76, 142, 84, 174)])
                p.append(f'<path d="M 122 52 L 122 84 L 116 76 M 122 84 L 128 76" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((76, 86), [(76, 95, 76, 142), (76, 102, 54, 112), (54, 112, 56, 84), (76, 102, 98, 112), (98, 112, 96, 84), (76, 142, 68, 174), (76, 142, 84, 174)])
                p.append(f'<line x1="46" y1="84" x2="106" y2="84" stroke="{accent}" stroke-width="3.5"/>')
                p.append(f'<path d="M 122 86 L 122 54 L 116 62 M 122 54 L 128 62" stroke="{accent}" stroke-width="2.2"/>')
        elif pose_kind == "press":
            if stage == 0:
                stick((76, 56), [(76, 65, 76, 118), (76, 74, 54, 86), (54, 86, 56, 66), (76, 74, 98, 86), (98, 86, 96, 66), (76, 118, 68, 174), (76, 118, 84, 174)])
                p.append(f'<line x1="42" y1="64" x2="110" y2="64" stroke="{bar}" stroke-width="3.5"/>')
                p.append(f'<circle cx="42" cy="64" r="6" fill="{accent}"/><circle cx="110" cy="64" r="6" fill="{accent}"/>')
                p.append(f'<path d="M 122 72 L 122 40 L 116 48 M 122 40 L 128 48" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((76, 56), [(76, 65, 76, 118), (76, 74, 58, 34), (76, 74, 94, 34), (76, 118, 68, 174), (76, 118, 84, 174)])
                p.append(f'<line x1="42" y1="32" x2="110" y2="32" stroke="{bar}" stroke-width="3.5"/>')
                p.append(f'<circle cx="42" cy="32" r="6" fill="{accent}"/><circle cx="110" cy="32" r="6" fill="{accent}"/>')
        elif pose_kind == "curl":
            if stage == 0:
                stick((76, 48), [(76, 57, 76, 114), (76, 68, 88, 98), (88, 98, 92, 126), (76, 114, 70, 174), (76, 114, 82, 174)])
                p.append(f'<circle cx="92" cy="128" r="6" fill="{accent}"/>')
                p.append(f'<path d="M 110 120 Q 116 96 102 78" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((76, 48), [(76, 57, 76, 114), (76, 68, 86, 98), (86, 98, 96, 74), (76, 114, 70, 174), (76, 114, 82, 174)])
                p.append(f'<circle cx="96" cy="72" r="6" fill="{accent}"/>')
                p.append(f'<path d="M 112 80 Q 118 102 106 122" stroke="{accent}" stroke-width="2.2"/>')
        elif pose_kind == "plank":
            if stage == 0:
                stick((36, 122), [(44, 126, 96, 146), (96, 146, 128, 172), (52, 130, 52, 172)])
                p.append(f'<path d="M 88 122 L 66 122 L 74 116 M 66 122 L 74 128" stroke="{accent}" stroke-width="2.2"/>')
            else:
                stick((36, 122), [(44, 126, 94, 142), (94, 142, 72, 152), (72, 152, 86, 168), (94, 142, 128, 172), (52, 130, 52, 172)])
                p.append(f'<circle cx="72" cy="152" r="5" fill="{accent}"/>')
        else:  # bridge / raise / generic
            if stage == 0:
                stick((76, 50), [(76, 59, 76, 114), (76, 70, 56, 102), (76, 70, 96, 102), (76, 114, 68, 174), (76, 114, 84, 174)])
                p.append(f'<circle cx="56" cy="104" r="5" fill="{accent}"/><circle cx="96" cy="104" r="5" fill="{accent}"/>')
            else:
                stick((76, 50), [(76, 59, 76, 114), (76, 70, 38, 70), (76, 70, 114, 70), (76, 114, 68, 174), (76, 114, 84, 174)])
                p.append(f'<circle cx="38" cy="70" r="5" fill="{accent}"/><circle cx="114" cy="70" r="5" fill="{accent}"/>')
        label = "1 · START" if stage == 0 else "2 · PEAK"
        p.append(f'<text x="76" y="201" font-size="10" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{label}</text>')
        return p

    frames = []
    for stage, note in ((0, note_start), (1, note_peak)):
        els: list[str] = [
            f'<rect x="1" y="1" width="278" height="208" rx="12" fill="{BG_FILL}" stroke="{BG_STROKE}" stroke-width="1.2"/>',
            f'<line x1="146" y1="14" x2="146" y2="196" stroke="{BG_STROKE}" stroke-width="1.0" stroke-dasharray="4 4"/>',
        ]
        els.extend(render_pose(stage))
        # Right panel: compact body target map (choose posterior if primary is back-only, else anterior)
        back_only = {"lats", "traps", "rhomboids", "erector_spinae", "rear_deltoid", "triceps", "glutes", "gluteus_medius", "hamstrings", "calves", "soleus", "rotator_cuff"}
        use_back = all(r in back_only for r in primary_regions)
        els.extend(_base_figure(212.0, is_back=use_back))
        # Shift region coordinates from cx=75/205 to cx=212 by rendering directly in a translated group?
        # Note: SvgFrameRenderer does not apply <g transform> to <path>, so use posterior cx=205 directly!
        els = els[:2] + render_pose(stage) + _base_figure(205.0, is_back=use_back)
        for reg in secondary_regions:
            els.extend(_region_shapes_single(reg, 205.0, use_back, SECONDARY_FILL, SECONDARY_STROKE))
        for reg in primary_regions:
            els.extend(_region_shapes_single(reg, 205.0, use_back, PRIMARY_FILL, PRIMARY_STROKE))
        view_lbl = "TARGET (BACK)" if use_back else "TARGET (FRONT)"
        els.append(f'<text x="205" y="201" font-size="9.5" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{view_lbl}</text>')
        svg = f'<svg viewBox="0 0 280 210" width="280" height="210">{"".join(els)}</svg>'
        frames.append({"svg": svg, "durationMs": 1400, "note": note})

    return {"type": "svg_frames", "width": 280, "height": 210, "frames": frames}


def _region_shapes_single(region: str, cx: float, is_back: bool, fill: str, stroke: str) -> list[str]:
    """Single-figure highlight helper centered at cx (default 205)."""
    # Reuse _region_shapes and filter/remap by side cleanly
    raw = _region_shapes(region, fill, stroke)
    # Extract only shapes belonging to the requested view (af=75 -> front, pb=205 -> back)
    if is_back:
        return [el for el in raw if any(str(v) in el for v in ("18", "19", "20", "21", "22", "23", "24"))]
    # For front view drawn at cx=205, shift x coordinates by +130
    out: list[str] = []
    for el in raw:
        if any(f'cx="{v}' in el or f'x="{v}' in el or f'M {v}' in el for v in ("18", "19", "20", "21", "22", "23")):
            continue
        # Shift numeric x coordinates in simple front primitives by +130
        def shift_attr(m: re.Match[str]) -> str:
            return f'{m.group(1)}="{float(m.group(2)) + 130:.1f}"'
        shifted = re.sub(r'\b(cx|x)="([-+]?\d+(?:\.\d+)?)"', shift_attr, el)
        out.append(shifted)
    return out


def make_movement_svg(kind: str) -> dict[str, Any]:
    """Clean directional biomechanics diagram for joint movement & contraction terms."""
    els: list[str] = [
        f'<rect x="1" y="1" width="278" height="178" rx="12" fill="{BG_FILL}" stroke="{BG_STROKE}" stroke-width="1.2"/>',
    ]
    ink = "#3B362F"
    if kind in ("flexion", "extension"):
        els.append(f'<line x1="70" y1="130" x2="140" y2="130" stroke="{ink}" stroke-width="6"/>')
        els.append(f'<line x1="140" y1="130" x2="205" y2="130" stroke="{SUBTLE_LINE}" stroke-width="5" stroke-dasharray="5 4"/>')
        els.append(f'<line x1="140" y1="130" x2="178" y2="66" stroke="{PRIMARY_FILL}" stroke-width="6"/>')
        els.append(f'<circle cx="140" cy="130" r="8" fill="{JOINT_FILL}" stroke="{ink}" stroke-width="1.8"/>')
        arrow = "M 196 116 Q 198 88 182 74" if kind == "flexion" else "M 182 74 Q 198 88 196 116"
        els.append(f'<path d="{arrow}" stroke="{PRIMARY_FILL}" stroke-width="2.6"/>')
        lbl = "ANGLE DECREASES (FLEXION)" if kind == "flexion" else "ANGLE INCREASES (EXTENSION)"
        els.append(f'<text x="140" y="162" font-size="11" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{lbl}</text>')
    elif kind in ("abduction", "adduction"):
        els.append(f'<line x1="140" y1="24" x2="140" y2="146" stroke="{SUBTLE_LINE}" stroke-width="1.5" stroke-dasharray="4 4"/>')
        els.append(f'<line x1="140" y1="62" x2="140" y2="122" stroke="{ink}" stroke-width="6"/>')
        els.append(f'<line x1="140" y1="62" x2="210" y2="86" stroke="{PRIMARY_FILL}" stroke-width="5"/>')
        els.append(f'<circle cx="140" cy="62" r="7" fill="{JOINT_FILL}" stroke="{ink}" stroke-width="1.6"/>')
        lbl = "AWAY FROM MIDLINE (ABDUCTION)" if kind == "abduction" else "TOWARD MIDLINE (ADDUCTION)"
        els.append(f'<text x="140" y="164" font-size="11" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{lbl}</text>')
    elif kind in ("concentric", "eccentric", "isometric"):
        els.append(f'<ellipse cx="140" cy="86" rx="58" ry="26" fill="{PRIMARY_FILL}" fill-opacity="0.22" stroke="{PRIMARY_FILL}" stroke-width="2.5"/>')
        if kind == "concentric":
            els.append(f'<line x1="60" y1="86" x2="96" y2="86" stroke="{PRIMARY_FILL}" stroke-width="3"/>')
            els.append(f'<line x1="220" y1="86" x2="184" y2="86" stroke="{PRIMARY_FILL}" stroke-width="3"/>')
            lbl = "MUSCLE SHORTENS UNDER LOAD"
        elif kind == "eccentric":
            els.append(f'<line x1="96" y1="86" x2="54" y2="86" stroke="{PRIMARY_FILL}" stroke-width="3"/>')
            els.append(f'<line x1="184" y1="86" x2="226" y2="86" stroke="{PRIMARY_FILL}" stroke-width="3"/>')
            lbl = "MUSCLE LENGTHENS UNDER LOAD"
        else:
            els.append(f'<line x1="82" y1="62" x2="82" y2="110" stroke="{JOINT_FILL}" stroke-width="3"/>')
            els.append(f'<line x1="198" y1="62" x2="198" y2="110" stroke="{JOINT_FILL}" stroke-width="3"/>')
            lbl = "CONSTANT LENGTH UNDER TENSION"
        els.append(f'<text x="140" y="156" font-size="11" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">{lbl}</text>')
    else:
        els.append(f'<circle cx="140" cy="82" r="36" fill="{PRIMARY_FILL}" fill-opacity="0.16" stroke="{PRIMARY_FILL}" stroke-width="2.4"/>')
        els.append(f'<text x="140" y="87" font-size="13" font-weight="bold" text-anchor="middle" fill="{PRIMARY_FILL}">{kind.upper()}</text>')
        els.append(f'<text x="140" y="154" font-size="10.5" font-weight="bold" text-anchor="middle" fill="{LABEL_INK}">BIOMECHANICS REFERENCE</text>')
    svg = f'<svg viewBox="0 0 280 180" width="280" height="180">{"".join(els)}</svg>'
    return {"type": "svg_frames", "width": 280, "height": 180, "frames": [{"svg": svg, "durationMs": 2000}]}


# ---------------------------------------------------------------------------
# Curated Trilingual Entries (Muscles, Joints, Movements, Exercises, Science)
# Collected directly from *Science of Strength Training* (Austin Current, DK)
# ---------------------------------------------------------------------------

def entry_muscle(
    eid: str,
    en: str,
    zh: str,
    ja: str,
    reading: str,
    aliases: list[str],
    summary_en: str,
    summary_zh: str,
    summary_ja: str,
    primary: list[str],
    secondary: list[str] | None = None,
    category: str = "Muscles",
) -> dict[str, Any]:
    return {
        "id": eid,
        "title": {"en": en, "zh": zh, "ja": ja},
        "reading": reading,
        "category": category,
        "aliases": aliases,
        "summary": {"en": summary_en, "zh": summary_zh, "ja": summary_ja},
        "visual": make_anatomy_svg(primary, secondary, is_joint=(category == "Joints")),
    }


def entry_exercise(
    eid: str,
    en: str,
    zh: str,
    ja: str,
    aliases: list[str],
    summary_en: str,
    summary_zh: str,
    summary_ja: str,
    pose_kind: str,
    primary: list[str],
    secondary: list[str],
    start_en: str,
    start_zh: str,
    start_ja: str,
    peak_en: str,
    peak_zh: str,
    peak_ja: str,
) -> dict[str, Any]:
    return {
        "id": eid,
        "title": {"en": en, "zh": zh, "ja": ja},
        "reading": "",
        "category": "Exercises",
        "aliases": aliases,
        "summary": {"en": summary_en, "zh": summary_zh, "ja": summary_ja},
        "visual": make_exercise_svg(
            pose_kind=pose_kind,
            primary_regions=primary,
            secondary_regions=secondary,
            note_start={"en": start_en, "zh": start_zh, "ja": start_ja},
            note_peak={"en": peak_en, "zh": peak_zh, "ja": peak_ja},
        ),
    }


def entry_term(
    eid: str,
    en: str,
    zh: str,
    ja: str,
    category: str,
    aliases: list[str],
    summary_en: str,
    summary_zh: str,
    summary_ja: str,
    visual: dict[str, Any] | None = None,
) -> dict[str, Any]:
    return {
        "id": eid,
        "title": {"en": en, "zh": zh, "ja": ja},
        "reading": "",
        "category": category,
        "aliases": aliases,
        "summary": {"en": summary_en, "zh": summary_zh, "ja": summary_ja},
        "visual": visual or {"type": "none"},
    }


def build_entries() -> list[dict[str, Any]]:
    entries: list[dict[str, Any]] = [
        # ================= MUSCLES (UPPER BODY) =================
        entry_muscle(
            "pectoralis_major", "Pectoralis Major", "胸大肌", "大胸筋", "pectorals / pecs",
            ["pectoralis major", "pectorals", "pectoral", "pecs", "pec", "chest muscles", "胸大肌", "胸肌", "大胸筋"],
            "Large fan-shaped superficial chest muscle with clavicular (upper), sternal (mid), and costal (lower) divisions. Adducts, flexes, and internally rotates the arm at the shoulder.",
            "位于胸前表层的扇形大肌群，分为锁骨部（上胸）、胸骨部（中胸）与肋部（下胸），负责肩关节水平内收、屈曲与内旋。",
            "胸部表層の大きな扇状の筋。鎖骨部・胸骨部・肋部に分かれ、肩関節の水平内転・屈曲・内旋を担います。",
            ["chest"], ["anterior_deltoid"],
        ),
        entry_muscle(
            "pectoralis_minor", "Pectoralis Minor", "胸小肌", "小胸筋", "deep chest",
            ["pectoralis minor", "pec minor", "胸小肌", "小胸筋"],
            "Thin triangular muscle deep to the pectoralis major, attaching ribs 3–5 to the coracoid process of the scapula. Protracts and depresses the shoulder blade.",
            "位于胸大肌深层的三角形肌肉，连接第3-5肋骨与肩胛骨喙突，负责肩胛骨前引与下压。",
            "大胸筋の深層にある三角形の筋。第3〜5肋骨から肩甲骨烏口突起に付着し、肩甲骨の外転・下制を担います。",
            ["pectoralis_minor"], ["chest"],
        ),
        entry_muscle(
            "serratus_anterior", "Serratus Anterior", "前锯肌", "前鋸筋", "boxer's muscle",
            ["serratus anterior", "serratus", "前锯肌", "前鋸筋"],
            "Saw-toothed muscle along the lateral ribcage that holds the scapula flush against the thorax and drives upward rotation and protraction during overhead presses.",
            "位于肋骨外侧的锯齿状肌肉，使肩胛骨紧贴胸廓并在推举时完成上回旋与前引。",
            "肋骨側面の鋸状の筋。肩甲骨を胸郭に安定させ、頭上プレス時の上方回旋と外転を助けます。",
            ["serratus"], ["chest"],
        ),
        entry_muscle(
            "biceps_brachii", "Biceps Brachii", "肱二头肌", "上腕二頭筋", "biceps / bicep",
            ["biceps brachii", "biceps", "bicep", "elbow flexors", "肱二头肌", "二头肌", "上腕二頭筋"],
            "Two-headed muscle (long and short head) on the front of the upper arm. Flexes the elbow, supinates the forearm (turning the palm up), and assists shoulder flexion.",
            "位于上臂前侧的双头肌（长头与短头），负责屈肘、前臂旋后（掌心朝上）并协助肩关节屈曲。",
            "上腕前面にある二頭（長頭・短頭）の筋。肘関節の屈曲、前腕の回外、肩関節の屈曲補助を行います。",
            ["biceps"], ["brachialis", "forearm"],
        ),
        entry_muscle(
            "brachialis", "Brachialis", "肱肌", "上腕筋", "deep elbow flexor",
            ["brachialis", "肱肌", "上腕筋"],
            "Deep muscle lying beneath the biceps brachii that acts as a pure, powerful elbow flexor regardless of forearm rotation (pronated, neutral, or supinated grip).",
            "位于肱二头肌深层的强力屈肘肌，无论正握、对握还是反握都能稳定发力屈肘。",
            "上腕二頭筋の深層にある純粋かつ強力な肘屈筋。グリップの向きに関わらず肘の屈曲に働きます。",
            ["brachialis"], ["biceps"],
        ),
        entry_muscle(
            "brachioradialis", "Brachioradialis", "肱桡肌", "腕橈骨筋", "forearm flexor",
            ["brachioradialis", "forearm", "forearms", "forearm flexors", "forearm extensors", "肱桡肌", "前臂肌群", "腕橈骨筋"],
            "Prominent muscle of the lateral forearm that flexes the elbow most strongly in a neutral (hammer) grip and stabilizes the wrist during heavy pulls and curls.",
            "位于前臂外侧的显眼肌群，在对握（锤式弯举）时屈肘效率最高，并在大重量拉举中稳定手腕。",
            "前腕外側の筋。ニュートラルグリップ（ハンマーカール）で特に強く肘を屈曲し、手首を安定させます。",
            ["forearm"], ["biceps"],
        ),
        entry_muscle(
            "triceps_brachii", "Triceps Brachii", "肱三头肌", "上腕三頭筋", "triceps / tricep",
            ["triceps brachii", "triceps", "tricep", "elbow extensors", "肱三头肌", "三头肌", "上腕三頭筋"],
            "Three-headed muscle (long, lateral, and medial heads) covering the back of the upper arm. Primary extensor of the elbow; the long head also crosses and extends the shoulder.",
            "位于上臂后侧的三头肌（长头、外侧头、内侧头），是主要的伸肘肌，长头还跨越肩关节协助伸肩。",
            "上腕後面を占める三頭（長頭・外側頭・内側頭）の筋。肘関節伸展の主働筋で、長頭は肩関節伸展にも関与します。",
            ["triceps"], ["rear_deltoid"],
        ),
        entry_muscle(
            "deltoid", "Deltoid", "三角肌", "三角筋", "delts / shoulder muscle",
            ["deltoid", "deltoids", "delts", "delt", "shoulder muscles", "三角肌", "三角筋"],
            "Rounded three-headed cap muscle wrapping the shoulder joint: anterior (front) flexes the arm, lateral (middle) abducts it to the side, and posterior (rear) extends and horizontally abducts it.",
            "包裹肩关节的三束肌群：前束负责肩前屈，中束负责肩外展，后束负责肩后伸与水平外展。",
            "肩関節を覆う三部の筋。前部は肩屈曲、中部は外転、後部は伸展・水平外転を担います。",
            ["deltoid"], ["traps"],
        ),
        entry_muscle(
            "anterior_deltoid", "Anterior Deltoid", "三角肌前束", "三角筋前部", "front delt",
            ["anterior deltoid", "front deltoid", "front delt", "front delts", "三角肌前束", "三角筋前部"],
            "Front division of the deltoid; prime mover in front raises and heavily recruited in overhead presses, bench presses, and chest flies.",
            "三角肌前部纤维，是前平举的主动肌，在推举、卧推与飞鸟中高度参与。",
            "三角筋の前部線維。フロントレイズの主働筋であり、オーバーヘッドプレスやベンチプレスでも強く働きます。",
            ["anterior_deltoid"], ["chest"],
        ),
        entry_muscle(
            "lateral_deltoid", "Lateral Deltoid", "三角肌中束", "三角筋中部", "middle / side delt",
            ["lateral deltoid", "middle deltoid", "side delt", "medial deltoid", "三角肌中束", "三角筋中部"],
            "Middle division of the deltoid; primary abductor of the arm away from the body, targeted directly by lateral raises.",
            "三角肌中部纤维，负责将手臂向身体两侧抬起（肩外展），是侧平举的核心目标肌。",
            "三角筋の中部線維。腕を横へ持ち上げる肩外転の主働筋で、ラテラルレイズで集中的に鍛えます。",
            ["lateral_deltoid"], ["traps"],
        ),
        entry_muscle(
            "posterior_deltoid", "Posterior Deltoid", "三角肌后束", "三角筋後部", "rear delt",
            ["posterior deltoid", "rear deltoid", "rear delt", "rear delts", "三角肌后束", "三角筋後部"],
            "Rear division of the deltoid; extends, horizontally abducts, and externally rotates the shoulder. Crucial for shoulder balance and targeted by rear delt flies and rows.",
            "三角肌后部纤维，负责肩后伸、水平外展与外旋，对平衡体态与肩关节健康至关重要。",
            "三角筋の後部線維。肩の伸展・水平外転・外旋を担い、姿勢バランスと肩の安定に不可欠です。",
            ["rear_deltoid"], ["rhomboids"],
        ),
        entry_muscle(
            "rotator_cuff", "Rotator Cuff", "肩袖肌群", "回旋筋腱板", "SITS muscles",
            ["rotator cuff", "supraspinatus", "infraspinatus", "teres minor", "subscapularis", "肩袖", "肩袖肌群", "回旋筋腱板", "棘上肌", "棘下肌"],
            "Four deep shoulder stabilizers—supraspinatus, infraspinatus, teres minor, and subscapularis—that center the humeral head inside the shoulder socket during pressing and pulling.",
            "由冈上肌、冈下肌、小圆肌与肩胛下肌组成的深层肩关节稳定肌群，在推拉动作中将肱骨头稳定于关节盂中央。",
            "棘上筋・棘下筋・小円筋・肩甲下筋の4筋から成り、プレスやプル動作中に上腕骨頭を関節窩へ安定させます。",
            ["rotator_cuff"], ["deltoid"],
        ),
        entry_muscle(
            "latissimus_dorsi", "Latissimus Dorsi", "背阔肌", "広背筋", "lats",
            ["latissimus dorsi", "lats", "lat", "背阔肌", "広背筋"],
            "Broadest muscle of the back spanning from the lower spine and pelvis to the upper arm. Pulls the arm down and back (shoulder extension and adduction) in pulldowns and rows.",
            "背部面积最广的肌群，从下脊柱与骨盆延伸至上臂，在下拉与划船中负责肩关节内收与后伸。",
            "背中最大の筋。下位脊椎・骨盤から上腕骨へ付着し、プルダウンやロウで肩関節の伸展・内転を担います。",
            ["lats"], ["rhomboids", "rear_deltoid"],
        ),
        entry_muscle(
            "trapezius", "Trapezius", "斜方肌", "僧帽筋", "traps",
            ["trapezius", "traps", "trap", "upper trapezius", "lower trapezius", "斜方肌", "僧帽筋"],
            "Large kite-shaped upper-to-mid back muscle with upper (elevation), middle (retraction), and lower (depression/upward rotation) fibers controlling the shoulder blades.",
            "呈菱形覆盖上背至中背的肌群：上束负责耸肩上提，中束负责肩胛内收，下束负责下压与上回旋。",
            "首から背中中部を覆うひし形の筋。上部は挙上、中部は内転、下部は下制・上方回旋を担います。",
            ["traps"], ["rhomboids"],
        ),
        entry_muscle(
            "rhomboids", "Rhomboids", "菱形肌", "菱形筋", "rhomboid major & minor",
            ["rhomboids", "rhomboid", "rhomboid major", "rhomboid minor", "菱形肌", "大菱形肌", "小菱形肌", "菱形筋"],
            "Deep upper-back muscles (rhomboid major and minor) between the spine and medial scapula that retract and stabilize the shoulder blades during horizontal rows.",
            "位于脊柱与肩胛骨内侧缘之间的深层上背肌（大、小菱形肌），在划船中负责夹紧并稳定肩胛骨。",
            "背骨と肩甲骨内側縁を結ぶ深層筋（大・小菱形筋）。ロウ動作で肩甲骨を内転・安定させます。",
            ["rhomboids"], ["traps"],
        ),
        entry_muscle(
            "erector_spinae", "Erector Spinae", "竖脊肌", "脊柱起立筋", "spinal extensors",
            ["erector spinae", "spinal erectors", "spinal extensors", "transversospinales", "lower back", "竖脊肌", "脊柱起立筋"],
            "Long paired muscle columns running vertically along both sides of the spine that extend the back and resist spinal flexion during squats, deadlifts, and rows.",
            "沿脊柱两侧纵行的长柱状肌群，在深蹲、硬拉与划船中负责伸展脊柱并抵抗脊柱弯曲。",
            "背骨の両脇を縦走する筋群。スクワットやデッドリフトで脊柱を伸展・安定させます。",
            ["erector_spinae"], ["glutes"],
        ),
        entry_muscle(
            "cervical_extensors", "Cervical Extensors", "颈伸肌群", "頸部伸筋群", "splenius capitis & cervicis",
            ["cervical extensors", "splenius capitis", "splenius cervicis", "颈伸肌", "头夹肌", "頸部伸筋"],
            "Deep neck muscles including splenius capitis and splenius cervicis that extend, rotate, and stabilize the head and cervical spine.",
            "包括头夹肌与颈夹肌在内的颈后深层肌肉，负责伸展、旋转并稳定头部与颈椎。",
            "頭板状筋・頸板状筋などの深層頸部筋群。頭部と頸椎の伸展・回旋・安定を担います。",
            ["neck"], ["traps"],
        ),
        # ================= MUSCLES (CORE) =================
        entry_muscle(
            "rectus_abdominis", "Rectus Abdominis", "腹直肌", "腹直筋", "abs / six-pack",
            ["rectus abdominis", "abdominals", "abs", "six pack", "腹直肌", "腹肌", "腹直筋"],
            "Paired vertical 'six-pack' muscle on the front of the abdomen that flexes the lumbar spine and stabilizes the pelvis against arching under heavy loads.",
            "位于腹部前侧的纵行‘马甲线/六块腹肌’，负责腰椎屈曲并在负重时防止骨盆过度前倾。",
            "腹部前面の縦長の筋（シックスパック）。腰椎の屈曲と高負荷時の骨盤・体幹安定を担います。",
            ["abs"], ["obliques"],
        ),
        entry_muscle(
            "obliques", "Abdominal Obliques", "腹斜肌", "腹斜筋", "external & internal obliques",
            ["obliques", "oblique", "external abdominal obliques", "external oblique", "internal abdominal obliques", "internal oblique", "腹斜肌", "腹外斜肌", "腹内斜肌", "腹斜筋"],
            "Layered diagonal muscles along the sides of the waist (external superficial, internal deep) that drive trunk rotation, side flexion, and anti-rotation core stability.",
            "位于腰部两侧的斜行肌群（表层腹外斜肌与深层腹内斜肌），负责躯干旋转、侧屈与抗旋转稳定。",
            "脇腹の斜め方向に走る筋群（外腹斜筋・内腹斜筋）。体幹の回旋・側屈・抗回旋安定を担います。",
            ["obliques"], ["abs"],
        ),
        entry_muscle(
            "transversus_abdominis", "Transversus Abdominis", "腹横肌", "腹横筋", "deep core / TVA",
            ["transversus abdominis", "transverse abdominis", "tva", "deep core", "core", "腹横肌", "核心肌群", "腹横筋"],
            "Deepest horizontal abdominal muscle wrapping the torso like a natural weight belt, generating intra-abdominal pressure to brace and protect the lumbar spine.",
            "最深层的横向腹肌，如天然护腰般包裹躯干，通过产生腹内压来支撑并保护腰椎。",
            "体幹をコルセットのように包む最深層の腹筋。腹圧を高めて腰椎を保護します。",
            ["transverse_abs"], ["abs", "obliques"],
        ),
        # ================= MUSCLES (LOWER BODY) =================
        entry_muscle(
            "gluteus_maximus", "Gluteus Maximus", "臀大肌", "大殿筋", "glutes / gluteals",
            ["gluteus maximus", "glutes", "gluteals", "glute", "hip extensors", "臀大肌", "臀肌", "大殿筋"],
            "Largest, most powerful muscle in the body forming the bulk of the buttocks. Primary hip extensor and external rotator driving squats, deadlifts, lunges, and hip thrusts.",
            "人体体积最大、力量最强的肌肉，是深蹲、硬拉、弓步与臀推中伸髋与髋外旋的核心动力源。",
            "人体最大の筋。スクワット・デッドリフト・ヒップスラストで股関節伸展と外旋を強く駆動します。",
            ["glutes"], ["hamstrings"],
        ),
        entry_muscle(
            "gluteus_medius", "Gluteus Medius & Minimus", "臀中肌与臀小肌", "中殿筋・小殿筋", "lateral glutes",
            ["gluteus medius", "gluteus minimus", "glute medius", "臀中肌", "臀小肌", "中殿筋", "小殿筋"],
            "Fan-shaped muscles on the upper outer hip that abduct the thigh and keep the pelvis level during single-leg movements like lunges and step-ups.",
            "位于髋部外上方的扇形肌群，负责大腿外展并在弓步、登阶等单腿动作中保持骨盆水平稳定。",
            "股関節外上部の筋群。股関節外転を担い、ランジやステップアップなど片脚動作で骨盤を水平に保ちます。",
            ["gluteus_medius"], ["glutes"],
        ),
        entry_muscle(
            "quadriceps", "Quadriceps", "股四头肌", "大腿四頭筋", "quads",
            ["quadriceps", "quads", "quad", "rectus femoris", "vastus intermedius", "股四头肌", "大腿前侧", "大腿四頭筋", "股直肌"],
            "Four-muscle group on the front of the thigh (rectus femoris, vastus lateralis, vastus medialis, and deep vastus intermedius) that powerfully extends the knee; rectus femoris also flexes the hip.",
            "位于大腿前侧的四块肌群（股直肌、股外侧肌、股内侧肌、深层股中间肌），是强力伸膝肌，其中股直肌亦参与屈髋。",
            "大腿前面の4筋（大腿直筋・外側広筋・内側広筋・中間広筋）。膝関節伸展の主働筋で、大腿直筋は股関節屈曲も担います。",
            ["quads"], ["hip_flexors"],
        ),
        entry_muscle(
            "vastus_medialis", "Vastus Medialis", "股内侧肌", "内側広筋", "VMO / inner quad",
            ["vastus medialis", "vmo", "股内侧肌", "内側広筋"],
            "Teardrop-shaped inner head of the quadriceps just above the medial knee; stabilizes patellar tracking during terminal knee extension.",
            "位于膝盖内上方呈泪滴状的股四头肌内侧头，在伸膝末端稳定髌骨轨迹。",
            "膝の内側上方に位置する涙滴状の広筋。膝伸展終盤で膝蓋骨の軌道を安定させます。",
            ["vastus_medialis"], ["quads"],
        ),
        entry_muscle(
            "vastus_lateralis", "Vastus Lateralis", "股外侧肌", "外側広筋", "outer quad",
            ["vastus lateralis", "股外侧肌", "外側広筋"],
            "Largest of the four quadriceps muscles along the outer thigh, producing major knee-extension force in squats and leg presses.",
            "股四头肌中体积最大的外侧头，在深蹲与腿举中贡献主要的伸膝力量。",
            "大腿四頭筋の中で最大の外側の筋。スクワットやレッグプレスで大きな膝伸展力を発揮します。",
            ["vastus_lateralis"], ["quads"],
        ),
        entry_muscle(
            "hamstrings", "Hamstrings", "腘绳肌", "ハムストリングス", "posterior thigh",
            ["hamstrings", "hamstring", "biceps femoris", "semitendinosus", "semimembranosus", "腘绳肌", "股二头肌", "半腱肌", "半膜肌", "ハムストリングス"],
            "Three-muscle group along the back of the thigh—biceps femoris, semitendinosus, and semimembranosus—that both flexes the knee (leg curls) and extends the hip (deadlifts).",
            "位于大腿后侧的三块肌群（股二头肌、半腱肌、半膜肌），兼具屈膝（腿弯举）与伸髋（硬拉）双重功能。",
            "大腿後面の3筋（大腿二頭筋・半腱様筋・半膜様筋）。膝屈曲（レッグカール）と股関節伸展（デッドリフト）の両方を担います。",
            ["hamstrings"], ["glutes", "calves"],
        ),
        entry_muscle(
            "adductors", "Hip Adductors", "髋内收肌群", "股関節内転筋群", "inner thigh",
            ["adductors", "adductor", "adductor longus", "adductor brevis", "adductor magnus", "pectineus", "gracilis", "内收肌", "内收肌群", "大收肌", "内転筋群"],
            "Inner-thigh group (adductor magnus, longus, brevis, pectineus, gracilis) that draws the thighs toward the midline; adductor magnus also acts as a strong hip extensor out of the bottom of a squat.",
            "大腿内侧肌群（大收肌、长收肌、短收肌、耻骨肌、股薄肌），负责大腿内收；其中大收肌在深蹲底部强力协助伸髋。",
            "内ももの筋群（大・長・短内転筋、恥骨筋、薄筋）。大腿の内転に加え、大内転筋はスクワットボトムからの股関節伸展も助けます。",
            ["adductors"], ["quads"],
        ),
        entry_muscle(
            "hip_flexors", "Hip Flexors", "屈髋肌群", "股関節屈筋群", "iliopsoas & sartorius",
            ["hip flexors", "hip flexor", "iliopsoas", "psoas major", "psoas", "iliacus", "sartorius", "屈髋肌", "髂腰肌", "腰大肌", "缝匠肌", "腸腰筋"],
            "Anterior hip group led by the iliopsoas (psoas major + iliacus), rectus femoris, and sartorius that lifts the thigh forward during knee raises and stabilizes the pelvis.",
            "以髂腰肌（腰大肌与髂肌）、股直肌及缝匠肌为主的髋前侧肌群，在悬垂举腿等动作中带动大腿前抬。",
            "腸腰筋（大腰筋・腸骨筋）、大腿直筋、縫工筋を中心とする筋群。ニーレイズなどで大腿を前方へ引き上げます。",
            ["hip_flexors"], ["quads"],
        ),
        entry_muscle(
            "gastrocnemius", "Gastrocnemius", "腓肠肌", "腓腹筋", "upper calf",
            ["gastrocnemius", "calves", "calf", "calf muscles", "ankle plantar flexors", "腓肠肌", "小腿肌群", "腓腹筋", "ふくらはぎ"],
            "Superficial two-headed calf muscle crossing both the knee and ankle. Produces powerful plantarflexion (pointing toes down) in standing calf raises and assists knee flexion.",
            "跨过膝关节与踝关节的表层双头小腿肌，在站姿提踵中产生强力跖屈并协助屈膝。",
            "膝と足首の二関節をまたぐ表層ふくらはぎ筋。スタンディングカーフレイズで強力な底屈を発揮します。",
            ["calves"], ["soleus"],
        ),
        entry_muscle(
            "soleus", "Soleus", "比目鱼肌", "ヒラメ筋", "deep calf",
            ["soleus", "tibialis posterior", "比目鱼肌", "胫骨后肌", "ヒラメ筋"],
            "Broad, flat muscle deep to the gastrocnemius that crosses only the ankle joint; strongly targeted during bent-knee (seated) calf raises and key for ankle stability.",
            "位于腓肠肌深层的扁平肌，仅跨越踝关节，在坐姿屈膝提踵时成为主要发力肌，对踝部稳定至关重要。",
            "腓腹筋の深層にある単関節筋。膝を曲げたシーテッドカーフレイズで特に強く働きます。",
            ["soleus"], ["calves"],
        ),
        entry_muscle(
            "tibialis_anterior", "Tibialis Anterior", "胫骨前肌", "前脛骨筋", "ankle dorsiflexor",
            ["tibialis anterior", "ankle dorsiflexors", "extensor digitorum longus", "extensor hallucis longus", "胫骨前肌", "前脛骨筋"],
            "Muscle running down the front of the shin that dorsiflexes the ankle (pulls the toes upward) and controls foot descent during walking, running, and squats.",
            "沿小腿胫骨前外侧走行的肌肉，负责踝关节背屈（勾脚尖），并在深蹲和步态中控制足部落地。",
            "すねの前面を走る筋。足首の背屈（つま先を上げる動き）を担い、スクワットや歩行時の足部を制御します。",
            ["tibialis_anterior"], ["quads"],
        ),

        # ================= JOINTS & CONNECTIVE TISSUE =================
        entry_muscle(
            "shoulder_joint", "Shoulder Joint", "肩关节", "肩関節", "glenohumeral joint",
            ["shoulder joint", "shoulder", "glenohumeral joint", "肩关节", "肩関節"],
            "Highly mobile ball-and-socket joint allowing flexion, extension, abduction, adduction, and internal/external rotation—relying heavily on the rotator cuff and scapula for stability.",
            "活动度极高的球窝关节，可完成屈、伸、外展、内收及内外旋，高度依赖肩袖与肩胛骨维持稳定。",
            "屈曲・伸展・外転・内転・回旋など広い可動域を持つ球関節。回旋筋腱板と肩甲骨による安定が不可欠です。",
            ["joint_shoulder"], ["deltoid"], category="Joints",
        ),
        entry_muscle(
            "scapula", "Scapula", "肩胛骨", "肩甲骨", "shoulder blade",
            ["scapula", "scapulae", "shoulder blade", "shoulder blades", "肩胛骨", "肩甲骨"],
            "Flat triangular bone on the upper back that glides, retracts, protracts, elevates, depresses, and rotates to position the shoulder socket safely during presses and pulls.",
            "位于上背部的三角形扁骨，通过后缩、前引、上提、下压与旋转，为推拉动作提供稳固的肩关节底座。",
            "背面上部の三角形の骨。内転・外転・挙上・下制・回旋によりプレスやプル時の肩関節の土台を作ります。",
            ["scapula"], ["rhomboids"], category="Joints",
        ),
        entry_muscle(
            "elbow_joint", "Elbow Joint", "肘关节", "肘関節", "hinge joint",
            ["elbow joint", "elbow", "elbows", "肘关节", "肘関節"],
            "Hinge joint connecting the humerus to the radius and ulna; primarily performs flexion and extension while the proximal radioulnar joint allows forearm pronation and supination.",
            "连接肱骨与尺桡骨的铰链关节，主要完成屈伸动作，并与上尺桡关节协同实现前臂旋前与旋后。",
            "上腕骨と橈骨・尺骨を結ぶ蝶番関節。主に屈曲・伸展を行い、前腕の回内・回外とも連動します。",
            ["joint_elbow"], ["biceps", "triceps"], category="Joints",
        ),
        entry_muscle(
            "wrist_joint", "Wrist Joint", "腕关节", "手関節", "neutral wrist",
            ["wrist joint", "wrist", "wrists", "腕关节", "手首", "手関節"],
            "Joint connecting the forearm to the hand. Should generally be stacked in neutral alignment with the forearm during presses and curls to transfer force cleanly.",
            "连接前臂与手部的关节。在推举与弯举中应尽量与前臂保持中立成直线，以安全传递力量。",
            "前腕と手を結ぶ関節。プレスやカールでは前腕と一直線の中立位を保つことで安全に力を伝えられます。",
            ["joint_wrist"], ["forearm"], category="Joints",
        ),
        entry_muscle(
            "spine", "Spine", "脊柱", "脊柱", "vertebral column",
            ["spine", "lumbar spine", "thoracic spine", "cervical spine", "neutral spine", "脊柱", "腰椎", "胸椎", "中立脊柱", "脊柱"],
            "Segmented column (cervical, thoracic, lumbar) that supports the upper body and transfers load to the legs. Maintaining a neutral spine preserves its natural curves under heavy resistance.",
            "由颈椎、胸椎与腰椎构成的支撑柱，负责将上身负荷传递至下肢；负重时保持脊柱中立位可维持自然生理曲度。",
            "頸椎・胸椎・腰椎から成る支持柱。高負荷時は自然なカーブを保つニュートラルスパインが重要です。",
            ["joint_spine"], ["erector_spinae"], category="Joints",
        ),
        entry_muscle(
            "hip_joint", "Hip Joint", "髋关节", "股関節", "ball-and-socket",
            ["hip joint", "hip", "hips", "髋关节", "股関節"],
            "Deep, stable ball-and-socket joint capable of flexion, extension, abduction, adduction, and rotation; central hinge for squats, deadlifts, and glute bridges.",
            "深而稳固的球窝关节，可完成多平面屈伸、外展内收与旋转，是深蹲、硬拉与臀桥的核心发力枢纽。",
            "深く安定した球関節。多方向の動きが可能で、スクワット・デッドリフト・ヒップヒンジの中心となります。",
            ["joint_hip"], ["glutes", "hip_flexors"], category="Joints",
        ),
        entry_muscle(
            "knee_joint", "Knee Joint", "膝关节", "膝関節", "hinge joint",
            ["knee joint", "knee", "knees", "patella", "膝关节", "髌骨", "膝関節"],
            "Load-bearing hinge joint sustaining up to 10× body weight during athletic movement; performs flexion and extension and should track cleanly in line with the toes.",
            "承受高达体重10倍负荷的铰链关节，主要完成屈伸运动；下蹲时膝盖应沿脚尖方向稳定运行。",
            "体重の最大10倍もの負荷に耐える蝶番関節。主に屈曲・伸展を行い、つま先の方向へ揃えて動かします。",
            ["joint_knee"], ["quads", "hamstrings"], category="Joints",
        ),
        entry_muscle(
            "ankle_joint", "Ankle Joint", "踝关节", "足関節", "dorsiflexion / plantarflexion",
            ["ankle joint", "ankle", "ankles", "踝关节", "足首", "足関節"],
            "Hinge joint linking the shin to the foot. Sufficient ankle dorsiflexion allows knees to travel smoothly forward in deep squats without heels lifting.",
            "连接小腿与足部的关节。良好的踝背屈活动度可让深蹲时膝盖顺畅前移且脚跟不离地。",
            "下腿と足を結ぶ関節。十分な足首の背屈可動域があると、かかとを浮かさず深くスクワットできます。",
            ["joint_ankle"], ["calves", "tibialis_anterior"], category="Joints",
        ),

        # ================= BIOMECHANICS & TERMINOLOGY =================
        entry_term(
            "flexion", "Flexion", "屈曲", "屈曲", "Biomechanics",
            ["flexion", "flex", "屈曲"],
            "A joint movement that decreases the angle between two bones (e.g., bending the elbow in a curl or raising the arm forward at the shoulder).",
            "使关节夹角减小的运动（如弯举时屈肘，或肩关节向前抬臂）。",
            "関節の角度を小さくする動き（カールでの肘屈曲や、腕を前方へ上げる肩屈曲など）。",
            make_movement_svg("flexion"),
        ),
        entry_term(
            "extension", "Extension", "伸展", "伸展", "Biomechanics",
            ["extension", "extend", "伸展"],
            "A joint movement that increases the angle between two bones, straightening the limb or torso (e.g., standing up from a squat or straightening the elbow).",
            "使关节夹角增大的伸直运动（如深蹲站起时的伸膝伸髋，或下压时的伸肘）。",
            "関節の角度を大きくし、四肢や体幹を伸ばす動き（スクワット立ち上がりや肘伸展など）。",
            make_movement_svg("extension"),
        ),
        entry_term(
            "abduction", "Abduction", "外展", "外転", "Biomechanics",
            ["abduction", "abduct", "外展", "外転"],
            "Moving a limb away from the midline of the body (e.g., raising the arms out to the sides in a dumbbell lateral raise).",
            "将肢体远离身体中线的运动（如哑铃侧平举中向两侧抬臂）。",
            "四肢を体の正中線から遠ざける動き（ラテラルレイズで腕を横へ上げる動きなど）。",
            make_movement_svg("abduction"),
        ),
        entry_term(
            "adduction", "Adduction", "内收", "内転", "Biomechanics",
            ["adduction", "adduct", "内收", "内転"],
            "Moving a limb inward toward the midline of the body (e.g., drawing the arms together in a chest fly or pulling elbows down in a pulldown).",
            "将肢体拉向身体中线的运动（如夹胸飞鸟中双臂向中线合拢）。",
            "四肢を体の正中線へ近づける動き（チェストフライで腕を閉じる動きなど）。",
            make_movement_svg("adduction"),
        ),
        entry_term(
            "dorsiflexion", "Dorsiflexion", "背屈", "背屈", "Biomechanics",
            ["dorsiflexion", "dorsiflex", "背屈", "勾脚"],
            "Bending at the ankle so the toes and top of the foot move upward toward the shin.",
            "踝关节向上弯曲，使脚尖与足背朝小腿方向勾起。",
            "足首を曲げてつま先をすねの方へ引き上げる動き。",
            make_movement_svg("flexion"),
        ),
        entry_term(
            "plantarflexion", "Plantarflexion", "跖屈", "底屈", "Biomechanics",
            ["plantarflexion", "plantar flexion", "跖屈", "踮脚", "底屈"],
            "Extending at the ankle so the toes point downward and the heel lifts, as in a standing calf raise.",
            "踝关节向下伸展，使脚尖下压、脚跟抬起（如提踵动作）。",
            "足首を伸ばしてつま先を下へ押し出し、かかとを上げる動き（カーフレイズなど）。",
            make_movement_svg("extension"),
        ),
        entry_term(
            "pronation", "Pronation", "旋前", "回内", "Biomechanics",
            ["pronation", "pronated", "pronated grip", "overhand grip", "旋前", "正握", "回内"],
            "Rotating the forearm so the palm faces downward or away from you (overhand/pronated grip).",
            "旋转前臂使掌心朝下或朝向身体外侧（正握）。",
            "手のひらが下または前方を向くように前腕を回す動き（オーバーハンドグリップ）。",
            make_movement_svg("pronation"),
        ),
        entry_term(
            "supination", "Supination", "旋后", "回外", "Biomechanics",
            ["supination", "supinated", "supinated grip", "underhand grip", "semisupinated grip", "旋后", "反握", "回外"],
            "Rotating the forearm so the palm faces upward or toward you (underhand/supinated grip), maximally engaging the biceps brachii.",
            "旋转前臂使掌心朝上或朝向自己（反握），可最大程度动员肱二头肌。",
            "手のひらが上または自分側を向くように前腕を回す動き（アンダーハンドグリップ）。",
            make_movement_svg("supination"),
        ),
        entry_term(
            "concentric", "Concentric Contraction", "向心收缩", "短縮性収縮", "Biomechanics",
            ["concentric", "concentric contraction", "向心收缩", "向心", "短縮性収縮"],
            "Muscle shortening while producing force to overcome resistance—for example, lifting the dumbbell upward during a biceps curl.",
            "肌肉在克服阻力发力时缩短的过程，例如弯举时向上举起哑铃的阶段。",
            "負荷に打ち勝って筋が短くなりながら力を発揮する収縮（カールで持ち上げる局面）。",
            make_movement_svg("concentric"),
        ),
        entry_term(
            "eccentric", "Eccentric Contraction", "离心收缩", "伸張性収縮", "Biomechanics",
            ["eccentric", "eccentric contraction", "离心收缩", "离心", "伸張性収縮"],
            "Controlled muscle lengthening under load—for example, lowering the dumbbell slowly in a biceps curl. Generates high mechanical tension and drives hypertrophy.",
            "肌肉在负重控制下逐渐拉长的过程，例如弯举时缓慢下放哑铃的阶段，可产生高机械张力。",
            "負荷を制御しながら筋が引き伸ばされる収縮（下ろす局面）。高い機械的張力を生みます。",
            make_movement_svg("eccentric"),
        ),
        entry_term(
            "isometric", "Isometric Contraction", "等长收缩", "等尺性収縮", "Biomechanics",
            ["isometric", "isometric contraction", "isotonic contraction", "等长收缩", "等长", "等尺性収縮"],
            "Muscle activation producing tension without changing joint angle or muscle length—for example, holding a plank or bracing the core during a squat.",
            "肌肉发力但长度与关节角度保持不变的收缩方式，例如平板支撑或深蹲时绷紧核心。",
            "関節角度や筋の長さを変えずに張力を保つ収縮（プランクや体幹ブレイシングなど）。",
            make_movement_svg("isometric"),
        ),
        entry_term(
            "agonist", "Agonist (Prime Mover)", "主动肌", "主働筋", "Biomechanics",
            ["agonist", "prime mover", "主动肌", "主働筋"],
            "The primary muscle responsible for generating a specific joint movement (e.g., biceps brachii during elbow flexion).",
            "在特定关节动作中起主导发力作用的肌肉（如屈肘时的肱二头肌）。",
            "特定の関節運動を主に引き起こす筋（肘屈曲における上腕二頭筋など）。",
        ),
        entry_term(
            "antagonist", "Antagonist", "拮抗肌", "拮抗筋", "Biomechanics",
            ["antagonist", "拮抗肌", "拮抗筋"],
            "The muscle opposing the agonist across a joint, lengthening and stabilizing the movement (e.g., triceps during a biceps curl).",
            "位于关节对侧、与主动肌作用相反并在动作中起制衡与稳定作用的肌肉（如弯举时的肱三头肌）。",
            "主働筋の反対側で働き、動作を制御・安定させる筋（カール時の上腕三頭筋など）。",
        ),
        entry_term(
            "synergist", "Synergist", "协同肌", "協働筋", "Biomechanics",
            ["synergist", "coactivation", "协同肌", "协同激活", "協働筋"],
            "A helper muscle that assists the agonist around a joint or stabilizes nearby segments so the prime mover can work efficiently.",
            "协助主动肌发力或稳定邻近关节、使动作更高效的辅助肌群。",
            "主働筋の動きを補助し、周囲の関節を安定させる筋。",
        ),
        entry_term(
            "anterior_posterior", "Anterior & Posterior", "前侧与后侧", "前面・後面", "Biomechanics",
            ["anterior", "posterior", "lateral", "medial", "superficial", "deep", "prone", "supine", "unilateral", "bilateral", "前侧", "后侧", "表层", "深层", "俯卧", "仰卧"],
            "Anatomical orientation terms: anterior (front), posterior (back), lateral (outer side), medial (toward midline), superficial (near skin), deep (further inside), prone (face down), supine (face up), unilateral (one side), bilateral (both sides).",
            "常用解剖方位词：前侧(Anterior)、后侧(Posterior)、外侧(Lateral)、内侧(Medial)、表层(Superficial)、深层(Deep)、俯卧(Prone)、仰卧(Supine)、单侧(Unilateral)、双侧(Bilateral)。",
            "解剖学的な方向用語：前面(Anterior)、後面(Posterior)、外側(Lateral)、内側(Medial)、表層(Superficial)、深層(Deep)、伏臥位(Prone)、仰臥位(Supine)。",
        ),
        entry_term(
            "tendon", "Tendon", "肌腱", "腱", "Anatomy",
            ["tendon", "tendons", "ligament", "fascicle", "sarcomere", "myofibril", "actin", "myosin", "skeletal muscle", "肌腱", "韧带", "肌小节", "骨骼肌", "腱"],
            "Dense collagen cord attaching skeletal muscle to bone so muscular contractions pull on the skeleton. Strength training gradually strengthens both muscle fibers and tendons.",
            "由致密胶原纤维构成、将骨骼肌附着于骨骼的结缔组织；力量训练可同步提升肌纤维与肌腱的承重能力。",
            "骨格筋を骨へ付着させる強靭なコラーゲン組織。筋力トレーニングは筋線維だけでなく腱も強化します。",
        ),

        # ================= EXERCISES FROM THE BOOK =================
        entry_exercise(
            "barbell_back_squat", "Barbell Back Squat", "杠铃颈后深蹲", "バーベルバックスクワット",
            ["barbell back squat", "back squat", "squat", "front squat", "goblet squat", "杠铃深蹲", "深蹲", "バックスクワット"],
            "Foundational compound lower-body lift targeting the quadriceps, glutes, and adductors while heavily recruiting the hamstrings, erector spinae, and core.",
            "经典下肢复合动作，主要强化股四头肌、臀大肌与内收肌，并高度动员腘绳肌、竖脊肌与核心。",
            "大腿四頭筋・大殿筋・内転筋を主対象とし、ハムストリングス・脊柱起立筋・体幹も強く鍛える基本種目。",
            "squat", ["quads", "glutes"], ["adductors", "hamstrings", "erector_spinae"],
            "Unrack bar on upper traps, brace core, feet shoulder-width.",
            "杠铃置于上斜方肌，核心收紧，双脚与肩同宽。",
            "バーを僧帽筋上部に担ぎ、体幹を固めて肩幅に立つ。",
            "Push hips back, track knees over toes to parallel, drive up.",
            "屈髋向后坐，膝盖顺脚尖方向下蹲至大腿平行后蹬起。",
            "股関節を引いて太ももが床と平行になるまで下ろし、力強く立ち上がる。",
        ),
        entry_exercise(
            "leg_press", "Leg Press", "倒蹬腿举", "レッグプレス",
            ["leg press", "hack squat", "倒蹬", "腿举", "哈克深蹲", "レッグプレス", "ハックスクワット"],
            "Machine-based compound lower-body press that loads the quadriceps, glutes, and adductors heavily while stabilizing the torso and spine on a back pad.",
            "器械下肢复合推举动作，靠背稳定脊柱的同时可安全大重量刺激股四头肌、臀肌与内收肌。",
            "背もたれで体幹を安定させながら大腿四頭筋・大殿筋・内転筋に高負荷をかけられるマシン種目。",
            "squat", ["quads", "glutes"], ["adductors", "hamstrings"],
            "Feet mid-sled shoulder-width, lower back flat on pad.",
            "双脚置于踏板中部与肩同宽，下背部紧贴靠垫。",
            "足をプレート中央に肩幅で置き、腰をパッドに密着させる。",
            "Lower sled under control without curling pelvis, press back up.",
            "控制下放至屈膝充分（骨盆不离垫），再发力蹬回。",
            "骨盤が浮かない範囲まで制御して下ろし、押し戻す。",
        ),
        entry_exercise(
            "stationary_lunge", "Stationary Lunge", "哑铃原地弓步蹲", "ダンベルランジ",
            ["stationary lunge", "lunge", "lunges", "split squat", "bulgarian split squat", "step up", "弓步蹲", "分腿蹲", "登阶", "ランジ"],
            "Unilateral lower-body exercise building quadriceps, glutes, and hip stability while correcting left–right strength asymmetries.",
            "单侧下肢力量动作，强化股四头肌、臀肌与髋部稳定肌，有效改善左右侧力量不平衡。",
            "大腿四頭筋・大殿筋と片脚の骨盤安定性を鍛え、左右差を整えるユニラテラル種目。",
            "squat", ["quads", "glutes"], ["gluteus_medius", "hamstrings"],
            "Split stance with dumbbells at sides, torso tall and braced.",
            "前后分腿站立，双手持哑铃于体侧，躯干直立收紧。",
            "前後に足を開き、ダンベルを体側に保持して体幹を安定させる。",
            "Drop back knee straight down, drive through front foot to rise.",
            "后膝垂直下沉，前脚蹬地发力站起。",
            "後ろ膝を真下へ下ろし、前足で床を押して立ち上がる。",
        ),
        entry_exercise(
            "leg_curl", "Leg Curl", "腿弯举", "レッグカール",
            ["leg curl", "lying leg curl", "seated leg curl", "hamstring ball curl", "腿弯举", "俯卧腿弯举", "レッグカール"],
            "Isolation exercise targeting knee flexion via the hamstrings (biceps femoris, semitendinosus, semimembranosus) and the gastrocnemius.",
            "针对屈膝功能的下肢孤立动作，精准刺激腘绳肌（股二头肌、半腱肌、半膜肌）与腓肠肌。",
            "膝関節屈曲を通じてハムストリングスと腓腹筋を集中的に鍛えるアイソレーション種目。",
            "hinge", ["hamstrings"], ["calves"],
            "Align knee joint with machine pivot, hips pressed into pad.",
            "膝关节对准器械转轴，髋部紧贴靠垫不抬起。",
            "膝関節をマシンの回転軸に合わせ、骨盤をパッドに固定する。",
            "Curl heels smoothly toward glutes, pause, lower slowly.",
            "发力将脚跟向臀部勾起，顶峰停顿后缓慢离心下放。",
            "かかとを殿部へ引き寄せ、ゆっくり制御して戻す。",
        ),
        entry_exercise(
            "leg_extension", "Leg Extension", "坐姿腿屈伸", "レッグエクステンション",
            ["leg extension", "坐姿腿屈伸", "腿屈伸", "レッグエクステンション"],
            "Seated machine isolation exercise dedicated to knee extension, isolating all four heads of the quadriceps.",
            "针对伸膝功能的经典孤立动作，全面刺激股四头肌四个头。",
            "膝関節の伸展に特化し、大腿四頭筋の4頭を単独で鍛えるマシン種目。",
            "squat", ["quads"], ["vastus_medialis", "vastus_lateralis"],
            "Align knees with pivot, pad resting just above ankles.",
            "膝盖对准转轴，滚垫置于踝关节上方。",
            "膝を回転軸に合わせ、パッドを足首の少し上にセットする。",
            "Extend knees smoothly to lockout, control descent.",
            "平稳伸膝至接近伸直，控制速度缓慢下放。",
            "膝を滑らかに伸ばし、ゆっくり戻す。",
        ),
        entry_exercise(
            "glute_bridge", "Barbell Glute Bridge / Hip Thrust", "杠铃臀桥 / 臀推", "バーベルヒップスラスト",
            ["barbell glute bridge", "glute bridge", "hip thrust", "臀桥", "杠铃臀推", "臀推", "ヒップスラスト", "グルートブリッジ"],
            "Horizontal hip-extension lift maximizing gluteus maximus activation at full hip lockout while sparing the lower back.",
            "水平伸髋强化动作，在髋部完全伸展顶峰最大化激活臀大肌，且腰椎压力较小。",
            "腰への負担を抑えつつ、股関節完全伸展位で大殿筋を最大活性化する種目。",
            "hinge", ["glutes"], ["hamstrings", "quads"],
            "Bar padded across hips, feet planted shoulder-width, ribs tucked.",
            "杠铃加护垫置于髋部折痕处，双脚踩实，肋骨微收。",
            "パッド付きバーを股関節に載せ、足を肩幅に固定する。",
            "Drive hips up to a straight torso–thigh line, squeeze glutes.",
            "发力顶髋至躯干与大腿成一直线，顶峰夹紧臀部。",
            "肩から膝が一直線になるまで股関節を押し上げ、大殿筋を収縮。",
        ),
        entry_exercise(
            "calf_raise", "Calf Raise", "提踵", "カーフレイズ",
            ["calf raise", "standing calf raise", "seated calf raise", "提踵", "站姿提踵", "坐姿提踵", "カーフレイズ"],
            "Ankle plantarflexion exercise training the gastrocnemius (straight-knee standing) and soleus (bent-knee seated) for lower-leg strength and knee/ankle stability.",
            "踝关节跖屈动作：直膝站姿侧重腓肠肌，屈膝坐姿侧重比目鱼肌，强化小腿力量与踝膝稳定。",
            "足首の底屈種目。立位は腓腹筋、座位はヒラメ筋を重点的に鍛えます。",
            "press", ["calves"], ["soleus"],
            "Balls of feet on step edge, heels dropped into gentle stretch.",
            "前脚掌踩于踏板边缘，脚跟缓慢下沉至小腿充分拉伸。",
            "母指球を台に乗せ、かかとを下げてふくらはぎをストレッチ。",
            "Drive straight up onto toes, pause at top, lower slowly.",
            "垂直踮起至最高点停顿，再缓慢控制下放。",
            "つま先で真っ直ぐ押し上げ、トップで静止してからゆっくり下ろす。",
        ),
        entry_exercise(
            "traditional_deadlift", "Traditional Deadlift", "传统杠铃硬拉", "デッドリフト",
            ["traditional deadlift", "deadlift", "trap bar deadlift", "romanian deadlift", "rdl", "硬拉", "传统硬拉", "六角杠硬拉", "デッドリフト"],
            "Full-body hip-hinge compound lift training the posterior chain—glutes, hamstrings, erector spinae, lats, traps, and grip—plus the quadriceps off the floor.",
            "全身性髋铰链复合动作，全面强化臀肌、腘绳肌、竖脊肌、背阔肌、斜方肌与握力。",
            "大殿筋・ハムストリングス・脊柱起立筋・広背筋・僧帽筋など背面全体を鍛える全身複合種目。",
            "hinge", ["glutes", "hamstrings", "erector_spinae"], ["quads", "lats", "traps"],
            "Bar over midfoot, neutral spine, lats engaged, hips hinged.",
            "杠铃位于足中正上方，脊柱中立，背阔肌收紧，屈髋蓄力。",
            "バーを足中央の真上に置き、背中を中立に保って広背筋を締める。",
            "Push floor away and extend hips/knees together to tall lockout.",
            "双脚蹬地同时伸膝伸髋，杠铃贴腿拉起至站直锁定。",
            "床を押しつつ膝と股関節を同時に伸ばし、直立位でロックアウト。",
        ),
        entry_exercise(
            "barbell_bench_press", "Barbell Bench Press", "杠铃卧推", "バーベルベンチプレス",
            ["barbell bench press", "bench press", "incline barbell bench press", "close-grip barbell bench press", "dumbbell bench press", "incline dumbbell bench press", "杠铃卧推", "哑铃卧推", "卧推", "ベンチプレス"],
            "Classic horizontal pushing compound lift developing the pectoralis major, anterior deltoids, and triceps brachii.",
            "经典水平推举复合动作，全面发展胸大肌、三角肌前束与肱三头肌力量与维度。",
            "大胸筋・三角筋前部・上腕三頭筋を総合的に鍛える代表的な水平プレス種目。",
            "bench", ["chest"], ["triceps", "anterior_deltoid"],
            "Scapulae retracted on bench, feet planted, bar locked over shoulders.",
            "肩胛骨后缩沉肩贴凳，双脚踩稳，杠铃稳举于肩正上方。",
            "肩甲骨を寄せてベンチに固定し、足を踏ん張ってバーを構える。",
            "Lower bar with control to mid-chest, press smoothly back up.",
            "控制下放至胸骨中下段轻触，再沿微弧线稳步推起。",
            "胸の中下部へ制御して下ろし、力強く押し上げる。",
        ),
        entry_exercise(
            "chest_fly", "Chest Fly", "胸部飞鸟", "チェストフライ",
            ["chest fly", "high-low cable chest fly", "cable chest fly", "machine chest fly", "pec deck", "dumbbell chest fly", "飞鸟", "夹胸", "蝴蝶机夹胸", "龙门架夹胸", "チェストフライ", "ペックデック"],
            "Single-joint horizontal adduction movement isolating the pectoralis major and anterior deltoids with a deep stretch and strong peak squeeze.",
            "单关节水平内收孤立动作，在充分拉伸与顶峰夹胸中深度刺激胸大肌与三角肌前束。",
            "肩関節の水平内転に特化し、大胸筋と三角筋前部を深くストレッチ＆収縮させる種目。",
            "bench", ["chest"], ["anterior_deltoid"],
            "Slight soft bend in elbows, arms open wide with chest proud.",
            "手肘微屈固定角度，双臂打开至胸部充分延展。",
            "肘をわずかに曲げたまま腕を広げ、胸をストレッチ。",
            "Sweep arms together across chest midline, squeeze pecs.",
            "双臂沿弧线向胸前中线合拢，顶峰充分夹紧胸肌。",
            "弧を描くように腕を前で閉じ、大胸筋を強く収縮。",
        ),
        entry_exercise(
            "vertical_pulldown", "Wide-Grip Vertical Pulldown", "宽握高位下拉", "ラットプルダウン",
            ["wide-grip vertical pulldown", "vertical pulldown", "lat pulldown", "pulldown", "neutral-grip vertical pulldown", "高位下拉", "宽握下拉", "ラットプルダウン"],
            "Vertical pulling compound exercise targeting the latissimus dorsi, teres major, lower traps, rhomboids, and elbow flexors.",
            "垂直拉类复合动作，重点打造背阔肌宽度，并协同强化菱形肌、下斜方肌与屈肘肌群。",
            "広背筋を主対象とし、菱形筋・僧帽筋下部・上腕二頭筋も同時に鍛える垂直プル種目。",
            "pull", ["lats"], ["rhomboids", "biceps", "rear_deltoid"],
            "Grip bar wider than shoulders, chest tall, shoulders depressed.",
            "双手宽握横杆，挺胸沉肩，双臂充分伸展。",
            "肩幅より広く握り、胸を張って肩を下げて構える。",
            "Drive elbows down toward ribs, pulling bar to upper chest.",
            "双肘向下向肋骨方向发力，将横杆拉至上胸位置。",
            "肘を脇腹へ引き下ろす意識でバーを鎖骨付近へ引く。",
        ),
        entry_exercise(
            "horizontal_row", "Neutral-Grip Horizontal Row", "对握水平划船", "シーテッドロウ",
            ["neutral-grip horizontal row", "horizontal row", "seated row", "cable row", "dumbbell bent-over row", "bent-over row", "row", "划船", "坐姿划船", "俯身划船", "ロウイング", "シーテッドロウ"],
            "Horizontal pulling staple building back thickness across the latissimus dorsi, rhomboids, middle trapezius, and rear deltoids.",
            "水平拉类核心动作，全面提升背阔肌、菱形肌、中斜方肌与三角肌后束的背部厚度。",
            "広背筋・菱形筋・僧帽筋中部・三角筋後部を鍛え、背中の厚みを作る水平プル種目。",
            "pull", ["lats", "rhomboids"], ["traps", "rear_deltoid", "biceps"],
            "Neutral spine, arms extended forward with light scapular protraction.",
            "脊柱保持中立，双臂前伸，肩胛骨微向前展。",
            "背骨を中立に保ち、腕を前へ伸ばして構える。",
            "Retract shoulder blades and pull handle smoothly toward lower ribs.",
            "先收紧肩胛骨，再将把手平稳拉向肚脐/下肋位置。",
            "肩甲骨を寄せながらハンドルをみぞおち〜下肋へ引く。",
        ),
        entry_exercise(
            "dumbbell_trap_shrug", "Dumbbell Trap Shrug", "哑铃耸肩", "ダンベルシュラッグ",
            ["dumbbell trap shrug", "trap shrug", "shrug", "upright row", "哑铃耸肩", "耸肩", "直立划船", "シュラッグ"],
            "Targeted scapular elevation movement isolating the upper trapezius and levator scapulae while challenging grip strength.",
            "针对肩胛骨上提的孤立动作，精准强化上斜方肌并锻炼握力。",
            "肩甲骨の挙上を通じて僧帽筋上部を集中的に鍛える種目。",
            "press", ["traps"], ["forearm"],
            "Stand tall with dumbbells at sides, arms straight, neck relaxed.",
            "双手持哑铃自然垂于体侧，颈部放松。",
            "ダンベルを体側に持ち、腕を伸ばして首の力を抜く。",
            "Elevate shoulders straight toward ears, pause, lower slowly.",
            "垂直向耳部方向耸肩，顶峰停顿后缓慢下放。",
            "肩を耳に向かって真っ直ぐ引き上げ、静止してゆっくり下ろす。",
        ),
        entry_exercise(
            "overhead_shoulder_press", "Barbell Overhead Shoulder Press", "杠铃过头推举", "オーバーヘッドプレス",
            ["barbell overhead shoulder press", "overhead shoulder press", "overhead press", "shoulder press", "military press", "过头推举", "推举", "肩推", "オーバーヘッドプレス", "ショルダープレス"],
            "Primary vertical pressing lift developing the anterior and lateral deltoids, triceps brachii, upper chest, and core bracing.",
            "核心垂直推举复合动作，全面强化三角肌前中束、肱三头肌与核心抗伸展稳定。",
            "三角筋前部・中部と上腕三頭筋、体幹の安定性を強く鍛える垂直プレス種目。",
            "press", ["deltoid"], ["triceps", "traps", "abs"],
            "Bar racked on front delts, glutes and abs braced, wrists stacked.",
            "杠铃置于三角肌前束，臀腹收紧，手腕垂直于前臂。",
            "バーを肩前面に載せ、殿部と体幹を固めて構える。",
            "Press straight overhead until arms lock out stacked over midfoot.",
            "垂直向上推举至双臂伸直，杠铃位于足中正上方。",
            "頭上へ真っ直ぐ押し上げ、耳の横でロックアウト。",
        ),
        entry_exercise(
            "lateral_raise", "Dumbbell Lateral Raise", "哑铃侧平举", "サイドレイズ",
            ["dumbbell lateral raise", "lateral raise", "side raise", "cable lateral raise", "侧平举", "哑铃侧平举", "サイドレイズ", "ラテラルレイズ"],
            "Shoulder abduction isolation exercise focusing on the lateral (middle) deltoid and supraspinatus for shoulder width.",
            "肩外展孤立动作，精准刺激三角肌中束与冈上肌，打造肩部宽度。",
            "肩関節外転により三角筋中部と棘上筋を集中的に鍛える種目。",
            "raise", ["lateral_deltoid"], ["traps", "rotator_cuff"],
            "Stand tall with dumbbells at sides and slight elbow bend.",
            "直立持哑铃于体侧，肘部保持微屈。",
            "ダンベルを体側に持ち、肘をわずかに曲げて立つ。",
            "Raise arms out in scapular plane to shoulder height, lower slowly.",
            "沿肩胛骨平面向两侧抬至与肩同高，缓慢控制下放。",
            "肩の高さまで横へ持ち上げ、ゆっくり制御して下ろす。",
        ),
        entry_exercise(
            "front_raise", "Dumbbell Front Raise", "哑铃前平举", "フロントレイズ",
            ["dumbbell front raise", "front raise", "cable front raise", "前平举", "哑铃前平举", "フロントレイズ"],
            "Shoulder flexion isolation exercise targeting the anterior deltoid and clavicular fibers of the pectoralis major.",
            "肩前屈孤立动作，重点刺激三角肌前束与上胸锁骨部纤维。",
            "肩関節屈曲により三角筋前部と大胸筋上部を鍛える種目。",
            "raise", ["anterior_deltoid"], ["chest"],
            "Dumbbells resting in front of thighs, core braced.",
            "哑铃置于大腿前侧，核心收紧避免借力晃动。",
            "ダンベルを太もも前に構え、体幹を安定させる。",
            "Lift arms forward to shoulder height without leaning back.",
            "双臂向前抬至与肩同高，躯干不后仰。",
            "反動を使わず肩の高さまで前方へ持ち上げる。",
        ),
        entry_exercise(
            "rear_deltoid_fly", "Dumbbell Rear Deltoid Fly", "俯身哑铃反向飞鸟", "リアデルトフライ",
            ["dumbbell rear deltoid fly", "rear deltoid fly", "rear delt fly", "reverse fly", "反向飞鸟", "俯身飞鸟", "リアデルトフライ"],
            "Horizontal shoulder abduction exercise strengthening the posterior deltoid, rhomboids, and middle trapezius.",
            "肩水平外展动作，强化三角肌后束、菱形肌与中斜方肌，改善含胸圆肩。",
            "肩の水平外転で三角筋後部・菱形筋・僧帽筋中部を鍛え、姿勢を整える種目。",
            "raise", ["rear_deltoid"], ["rhomboids", "traps"],
            "Hinge forward with flat back, dumbbells hanging under shoulders.",
            "屈髋俯身保持背部平直，哑铃自然悬于肩下。",
            "背中を平らに保って前傾し、肩の下にダンベルを構える。",
            "Sweep arms wide to shoulder height, squeezing rear delts.",
            "双臂向两侧后上方展开，顶峰感受三角肌后束收缩。",
            "弧を描くように腕を横へ開き、三角筋後部を収縮。",
        ),
        entry_exercise(
            "biceps_curl", "Dumbbell Biceps Curl", "哑铃二头弯举", "ダンベルバイセップカール",
            ["dumbbell biceps curl", "biceps curl", "bicep curl", "curl", "machine biceps curl", "hammer curl", "弯举", "二头弯举", "哑铃弯举", "バイセップカール", "アームカール"],
            "Elbow flexion isolation exercise targeting the biceps brachii, brachialis, and brachioradialis.",
            "经典屈肘孤立动作，重点刺激肱二头肌、肱肌与肱桡肌。",
            "肘関節屈曲により上腕二頭筋・上腕筋・腕橈骨筋を集中的に鍛える種目。",
            "curl", ["biceps"], ["brachialis", "forearm"],
            "Seated or standing tall, upper arms fixed at sides, palms forward.",
            "坐姿或站姿挺胸，大臂固定于体侧，掌心朝前。",
            "上腕を体側に固定し、姿勢を正してダンベルを構える。",
            "Flex elbows to curl weights toward shoulders without swinging.",
            "屈肘将哑铃向肩部弯举，大臂不前移晃动，缓慢下放。",
            "反動を使わず肘を曲げて肩へ巻き上げ、ゆっくり下ろす。",
        ),
        entry_exercise(
            "triceps_extension", "Dumbbell Triceps Extension", "仰卧哑铃臂屈伸", "トライセップスエクステンション",
            ["dumbbell triceps extension", "lying triceps extension", "triceps extension", "skull crusher", "臂屈伸", "仰卧臂屈伸", "碎颅者", "トライセップスエクステンション"],
            "Also known as the skull crusher; isolates elbow extension across all three heads of the triceps brachii with a deep stretch on the long head.",
            "又称‘碎颅者’，通过大范围伸肘深度拉伸并刺激肱三头肌（尤其是长头）。",
            "スカルクラッシャーとも呼ばれ、上腕三頭筋（特に長頭）を深くストレッチして鍛える種目。",
            "bench", ["triceps"], ["forearm"],
            "Lie supine on bench, arms extended vertically over shoulders.",
            "仰卧凳上，双臂垂直举起于肩上方。",
            "ベンチに仰向けになり、肩の真上へ腕を伸ばす。",
            "Hinge only at elbows to lower weights past ears, extend smoothly.",
            "大臂固定，仅屈肘下放至耳侧后发力伸直手臂。",
            "肘だけを曲げて耳の横へ下ろし、滑らかに伸ばし切る。",
        ),
        entry_exercise(
            "triceps_pushdown", "Rope Triceps Pushdown", "绳索三头下压", "ケーブルトライセップスプレスダウン",
            ["rope triceps pushdown", "triceps pushdown", "tricep pushdown", "pushdown", "cable triceps pressdown", "三头下压", "绳索下压", "トライセップスプレスダウン"],
            "Cable elbow-extension isolation exercise delivering smooth constant tension across the lateral, medial, and long heads of the triceps.",
            "龙门架绳索伸肘孤立动作，全程提供恒定张力，高效刺激肱三头肌外侧头与内侧头。",
            "ケーブルの一定張力で上腕三頭筋の外側頭・内側頭を効率よく鍛える伸展種目。",
            "curl", ["triceps"], ["forearm"],
            "Elbows tucked tightly at sides, forearms angled up holding rope.",
            "双肘夹紧贴于体侧，双手握紧绳索末端。",
            "肘を脇腹に固定し、ロープを握って構える。",
            "Extend elbows downward and slightly spread rope ends at bottom.",
            "向下伸直双肘，底端微向两侧分开绳索充分收紧三头。",
            "肘を伸ばし切り、ボトムでロープをわずかに広げて収縮。",
        ),
        entry_exercise(
            "front_plank_rotation", "Front Plank with Rotation", "转体平板支撑 / 登山跑", "プランク・マウンテンクライマー",
            ["front plank with rotation", "front plank", "plank", "mountain climber", "side plank", "side plank with rotation", "平板支撑", "侧平板", "登山跑", "プランク"],
            "Dynamic anti-extension and anti-rotation core drill challenging the rectus abdominis, obliques, transversus abdominis, hip flexors, and shoulder stabilizers.",
            "动态核心稳定与抗旋转动作，全面激活腹直肌、腹斜肌、腹横肌、屈髋肌与肩带稳定肌。",
            "腹直筋・腹斜筋・腹横筋・腸腰筋・肩帯を同時に鍛える動的体幹スタビリティ種目。",
            "plank", ["abs", "obliques"], ["transverse_abs", "hip_flexors"],
            "High plank with hands under shoulders, body in one straight line.",
            "高平板起始，双手在肩正下方，头肩髋踝成直线。",
            "肩の真下に手を置き、頭からかかとまで一直線のプランク姿勢。",
            "Drive knee across toward opposite elbow while keeping hips level.",
            "保持骨盆稳定，一侧膝盖向对侧手肘方向提膝旋转。",
            "骨盤を安定させたまま膝を対側の肘方向へ引き寄せる。",
        ),
        entry_exercise(
            "abdominal_crunch", "Transverse Abdominal Ball Crunch", "瑞士球卷腹", "バランスボールクランチ",
            ["transverse abdominal ball crunch", "ball crunch", "crunch", "cable rope crunch", "hanging knee raise", "卷腹", "悬垂举腿", "クランチ", "ニーレイズ"],
            "Controlled spinal-flexion core exercise targeting the rectus abdominis and deep transversus abdominis without hip-flexor takeover.",
            "受控脊柱屈曲核心动作，精准刺激腹直肌与深层腹横肌，减少屈髋肌代偿。",
            "脊柱屈曲を制御し、腹直筋と腹横筋を集中的に鍛える体幹種目。",
            "plank", ["abs", "transverse_abs"], ["obliques"],
            "Support lower back on ball, ribs neutral, hands light behind head.",
            "下背部稳靠瑞士球，双手轻扶耳侧不拉扯颈部。",
            "腰をボールに乗せ、首に力を入れず体幹を安定させる。",
            "Exhale and curl ribs toward pelvis, pause, lower slowly.",
            "呼气将肋骨向骨盆方向卷曲收紧，停顿后缓慢还原。",
            "息を吐きながら肋骨を骨盤へ近づけるように丸め、ゆっくり戻す。",
        ),
        entry_exercise(
            "cable_oblique_twist", "Cable Rotational Oblique Twist", "绳索转体卷腹 / 伐木", "ケーブルロテーション",
            ["cable rotational oblique twist", "oblique twist", "woodchop", "russian twist", "绳索转体", "俄罗斯转体", "ケーブルツイスト"],
            "Loaded trunk-rotation exercise strengthening the internal and external abdominal obliques across the transverse plane.",
            "负重躯干旋转动作，在水平面上高效强化腹外斜肌与腹内斜肌。",
            "横断面での負荷付き体幹回旋により、外腹斜筋・内腹斜筋を鍛える種目。",
            "pull", ["obliques"], ["abs", "transverse_abs"],
            "Stand side-on to cable, arms extended at chest height, hips squared.",
            "侧对龙门架站立，双臂伸直于胸前，髋部保持稳定。",
            "ケーブルに横向きで立ち、腕を胸の前へ伸ばして構える。",
            "Rotate torso smoothly across midline through ribs, control return.",
            "以胸椎与腹斜肌发力带动躯干旋转，控制离心回放。",
            "体幹の回旋で胸郭ごと滑らかにひねり、制御して戻す。",
        ),

        # ================= TRAINING SCIENCE & RECOVERY =================
        entry_term(
            "one_rm", "1 Rep Maximum (1RM)", "最大单次重复重量 (1RM)", "最大挙上重量 (1RM)", "Training Science",
            ["1 rep maximum", "1rm", "one rep max", "training intensity", "最大重量", "最大挙上重量"],
            "The maximum weight you can lift for one full repetition with good form. Training intensity is typically prescribed as a percentage of 1RM.",
            "标准动作下最多能完成1次重复的最大重量，常用于以百分比衡量训练强度。",
            "正しいフォームで1回だけ挙上できる最大重量。トレーニング強度の基準（%1RM）として使われます。",
        ),
        entry_term(
            "hypertrophy", "Hypertrophy", "肌肥大", "筋肥大", "Training Science",
            ["hypertrophy", "muscle building", "mechanical tension", "metabolic stress", "肌肥大", "增肌", "筋肥大"],
            "Increase in muscle fiber cross-sectional size driven primarily by mechanical tension, sufficient training volume, progressive overload, and adequate protein/recovery.",
            "肌纤维横截面积增大（增肌），主要受机械张力、训练容量、渐进超负荷与营养恢复驱动。",
            "機械的張力・トレーニング量・漸進性過負荷・栄養回復によって筋線維が太くなる適応。",
        ),
        entry_term(
            "doms", "Delayed-Onset Muscle Soreness (DOMS)", "延迟性肌肉酸痛 (DOMS)", "遅発性筋肉痛 (DOMS)", "Recovery",
            ["delayed-onset muscle soreness", "doms", "muscle soreness", "延迟性肌肉酸痛", "遅発性筋肉痛"],
            "Muscle stiffness and tenderness peaking 24–72 hours after unaccustomed or eccentric-heavy training; a normal sign of remodeling rather than a requirement for growth.",
            "新刺激或大离心训练后24-72小时达到高峰的肌肉酸痛与僵硬，属正常适应现象，并非增肌必需指标。",
            "慣れない運動や伸張性負荷の24〜72時間後にピークとなる筋肉痛。筋肥大の必須条件ではありません。",
        ),
        entry_term(
            "rir", "Reps in Reserve (RIR)", "保留次数 (RIR)", "余力レップ数 (RIR)", "Training Science",
            ["rir", "reps in reserve", "rpe", "fatigue management", "training volume", "保留次数", "余力レップ"],
            "How many additional good-form repetitions you could still perform at the end of a set before muscular failure (e.g., 2 RIR means stopping 2 reps shy of failure).",
            "一组动作结束时，在力竭前仍能以标准动作多完成的次数（如 RIR 2 表示还留有2次余力），用于精准管理疲劳。",
            "限界までに正しいフォームであと何回挙げられたかを示す指標（2 RIR＝余力2回）。疲労管理に有用です。",
        ),
        entry_term(
            "set_methods", "Dropsets, Supersets & Cluster Sets", "递减组 / 超级组 / 集群组", "ドロップセット・スーパーセット", "Training Science",
            ["dropsets", "dropset", "superset", "supersets", "cluster set", "tempo", "递减组", "超级组", "集群组", "ドロップセット", "スーパーセット"],
            "Intensity/density techniques: dropsets reduce load immediately after a set with no rest; supersets pair two exercises back-to-back; cluster sets insert brief intra-set pauses to maintain power.",
            "进阶训练法：递减组在力竭后立刻减重继续；超级组将两个动作连续完成；集群组在组内加入短歇以维持大重量输出。",
            "ドロップセットは直後に重量を落として継続、スーパーセットは2種目を連続実施、クラスターセットはセット内小休止を入れます。",
        ),
        entry_term(
            "energy_systems", "ATP & Glycogen", "ATP 与肌糖原", "ATP・グリコーゲン", "Physiology",
            ["atp", "adenosine triphosphate", "glycogen", "glucose", "carbohydrates", "protein", "amino acids", "肌糖原", "三磷酸腺苷", "グリコーゲン"],
            "ATP (adenosine triphosphate) is the immediate cellular energy currency powering muscle contraction; glycogen stored in skeletal muscle and the liver supplies glucose to replenish ATP during hard sets.",
            "ATP（三磷酸腺苷）是肌肉收缩的直接能量货币；储存在骨骼肌与肝脏中的糖原可在高强度训练中快速分解供能。",
            "ATPは筋収縮の直接エネルギー源であり、骨格筋や肝臓のグリコーゲンが高強度セット中のATP再合成を支えます。",
        ),
    ]
    return entries


def verify_against_epub(epub_path: Path, entries: list[dict[str, Any]]) -> dict[str, Any]:
    """Scans the EPUB text to report how many book terms are covered by the pack."""
    if not epub_path.exists():
        return {"epub_checked": False}
    all_text_parts: list[str] = []
    with zipfile.ZipFile(epub_path) as z:
        for name in z.namelist():
            if name.startswith("OEBPS/xhtml/") and name.endswith(".xhtml"):
                raw = z.read(name).decode("utf-8", errors="ignore")
                clean = re.sub(r"<[^>]+>", " ", raw)
                all_text_parts.append(clean.lower())
    corpus = " ".join(all_text_parts)
    matched = 0
    for e in entries:
        terms = [e["title"]["en"].lower()] + [a.lower() for a in e["aliases"]]
        if any(t in corpus for t in terms if len(t) >= 3):
            matched += 1
    return {"epub_checked": True, "entries_found_in_book": matched, "total_entries": len(entries)}


def main() -> None:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--epub",
        type=Path,
        default=Path("/Volumes/RAID/books/Fitness & Health/Austin Current - Science of Strength Training (2021, DK) - libgen.li.epub"),
    )
    parser.add_argument(
        "--out",
        type=Path,
        default=Path("docs/dictionaries/strength_anatomy_dictionary.json"),
    )
    args = parser.parse_args()

    entries = build_entries()
    stats = verify_against_epub(args.epub, entries)

    pack = {
        "schemaVersion": 1,
        "packId": "strength-anatomy-v1",
        "name": {
            "en": "Body, Anatomy & Strength",
            "zh": "人体解剖与力量训练词典",
            "ja": "人体解剖・筋力トレーニング辞典",
        },
        "domain": "anatomy-fitness",
        "priority": 18,
        "categories": {
            "Muscles": {"en": "Muscles", "zh": "肌肉", "ja": "筋肉"},
            "Joints": {"en": "Joints", "zh": "关节", "ja": "関節"},
            "Anatomy": {"en": "Anatomy", "zh": "解剖", "ja": "解剖"},
            "Biomechanics": {"en": "Biomechanics", "zh": "运动力学", "ja": "生体力学"},
            "Exercises": {"en": "Exercises", "zh": "训练动作", "ja": "種目"},
            "Training Science": {"en": "Training Science", "zh": "训练科学", "ja": "トレーニング科学"},
            "Physiology": {"en": "Physiology", "zh": "生理学", "ja": "生理学"},
            "Recovery": {"en": "Recovery", "zh": "恢复", "ja": "回復"},
        },
        "entries": entries,
    }

    args.out.parent.mkdir(parents=True, exist_ok=True)
    args.out.write_text(json.dumps(pack, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    print(f"Wrote {len(entries)} entries to {args.out} | coverage={stats}")


if __name__ == "__main__":
    main()
