#!/usr/bin/env python3
"""Build an offline Medical & Prescriptions dictionary (.jsonl.gz) for Reader.

Combines two public-domain / open US government biomedical sources:
  1. NLM MeSH (Medical Subject Headings) XML descriptors:
     anatomy/organs, diseases, organisms, drugs/chemicals, procedures,
     psychiatry, and physiological processes, plus entry-term synonyms.
  2. openFDA Drug Labeling bulk JSON partitions:
     prescription medications deduplicated by generic name, with brand-name
     aliases, pharmacologic class, routes, indications, boxed warnings, and
     key safety notes.

Output format: gzipped UTF-8 JSON Lines (`CatalogSourceFormat.READER_JSONL_GZ`),
where each line is:
  {
    "word": "Atorvastatin",
    "pos": "Rx · HMG-CoA Reductase Inhibitor",
    "reading": "Brands: Lipitor · Route: Oral",
    "definition": "...",
    "aliases": ["Lipitor", "atorvastatin calcium"]
  }

Uses only the Python 3 standard library.
"""

from __future__ import annotations

import argparse
import gzip
import io
import json
import os
import re
import sys
import tempfile
import urllib.error
import urllib.request
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Dict, Iterable, List, Optional, Sequence, Set, Tuple

DEFAULT_MESH_URLS: Tuple[str, ...] = (
    "https://nlmpubs.nlm.nih.gov/projects/mesh/MESH_FILES/xmlmesh/desc2026.xml",
    "https://nlmpubs.nlm.nih.gov/projects/mesh/MESH_FILES/xmlmesh/desc2025.xml",
)
DEFAULT_FDA_INDEX_URL = "https://api.fda.gov/download.json"
USER_AGENT = "ReaderMedicalDictionaryBuilder/1.0 (+https://github.com/linwe2012/reader)"

# Keep clinically relevant MeSH tree roots (skip geographic/library/humanities noise).
MESH_TREE_LABELS: Dict[str, str] = {
    "A": "Anatomy",
    "B": "Organism",
    "C": "Disease",
    "D": "Drug & Chemical",
    "E": "Procedure & Diagnostics",
    "F": "Psychiatry & Psychology",
    "G": "Physiology & Biology",
}
MESH_TREE_PRIORITY: Tuple[str, ...] = ("C", "A", "D", "E", "F", "B", "G")

MAX_ALIASES_PER_ENTRY = 16
MAX_BRANDS_IN_READING = 5
MAX_INDICATION_CHARS = 480
MAX_WARNING_CHARS = 260
MAX_ADVERSE_CHARS = 180

_WS_RE = re.compile(r"\s+")
_LEADING_SECTION_RE = re.compile(
    r"^(?:\d+(?:\.\d+)?\s*)?"
    r"(?:INDICATIONS\s+AND\s+USAGE|BOXED\s+WARNING|WARNING:\s*|"
    r"WARNINGS\s+AND\s+PRECAUTIONS|WARNINGS\s+AND\s+CAUTIONS|WARNINGS|"
    r"ADVERSE\s+REACTIONS)\s*[:\-–—]?\s*",
    re.IGNORECASE,
)
_BRACKET_TAG_RE = re.compile(r"\s*\[(?:EPC|MoA|PE|CS|Chemical/Ingredient)\]\s*$", re.IGNORECASE)
_SALT_SUFFIX_RE = re.compile(
    r"\s+(?:HYDROCHLORIDE|HCL|SODIUM|POTASSIUM|CALCIUM|MAGNESIUM|SULFATE|PHOSPHATE|"
    r"ACETATE|TARTRATE|MALEATE|MESYLATE|BESYLATE|FUMARATE|CITRATE|SUCCINATE|"
    r"DISODIUM|MONOHYDRATE|DIHYDRATE|TRIHYDRATE|ANHYDROUS|TROMETHAMINE|"
    r"PROPIONATE|VALERATE|DIPROPIONATE|FUROATE|NITRATE|BROMIDE|CHLORIDE|"
    r"GLUCONATE|LACTATE|OXALATE|BENZOATE|TOSYLATE|ESYLATE|PAMOATE)\b",
    re.IGNORECASE,
)


@dataclass
class DictionaryRecord:
    word: str
    pos: str = ""
    reading: str = ""
    definition: str = ""
    aliases: List[str] = field(default_factory=list)


@dataclass
class FdaDrugAggregate:
    generic_display: str
    brands: Dict[str, int] = field(default_factory=dict)
    pharm_classes: List[str] = field(default_factory=list)
    routes: List[str] = field(default_factory=list)
    indications: str = ""
    boxed_warning: str = ""
    warnings: str = ""
    adverse: str = ""
    is_prescription: bool = False
    label_count: int = 0


def normalize_ws(text: str) -> str:
    return _WS_RE.sub(" ", text).strip()


def normalize_key(text: str) -> str:
    return normalize_ws(text).lower()


def strip_salt_suffix(name: str) -> str:
    cleaned = _SALT_SUFFIX_RE.sub("", name)
    return normalize_ws(cleaned)


def smart_title_case(text: str) -> str:
    """Convert ALL-CAPS FDA names to readable Title Case while preserving acronyms."""
    cleaned = normalize_ws(text)
    if not cleaned:
        return ""
    if not cleaned.isupper():
        return cleaned
    lower_words = {"and", "or", "with", "in", "of", "for", "to", "the", "a", "an"}
    tokens = cleaned.split(" ")
    out: List[str] = []
    for idx, tok in enumerate(tokens):
        if len(tok) <= 3 and tok.isalpha() and tok in {"HCL", "IV", "IM", "XR", "ER", "SR", "CR", "DR", "XL", "LA", "IR", "ODT", "USP", "BP", "PM", "AM", "DM", "B12", "D3"}:
            out.append(tok)
        elif idx > 0 and tok.lower() in lower_words:
            out.append(tok.lower())
        elif "-" in tok:
            out.append("-".join(part.capitalize() if part else "" for part in tok.split("-")))
        elif "/" in tok:
            out.append("/".join(part.capitalize() if part else "" for part in tok.split("/")))
        else:
            out.append(tok.capitalize())
    return " ".join(out)


def uninvert_mesh_term(term: str) -> Optional[str]:
    """Convert MeSH inverted headings like 'Infarction, Myocardial' -> 'Myocardial Infarction'."""
    if "," not in term:
        return None
    parts = [p.strip() for p in term.split(",")]
    if len(parts) != 2 or not parts[0] or not parts[1]:
        return None
    # Skip chemical/numbered inversions like 'Vitamin B 12, ...' or very long fragments.
    if len(parts[1]) > 45 or any(ch in parts[1] for ch in ("(", ")", ";")):
        return None
    return normalize_ws(f"{parts[1]} {parts[0]}")


def truncate_clean(text: str, max_chars: int) -> str:
    cleaned = normalize_ws(text)
    if len(cleaned) <= max_chars:
        return cleaned
    window = cleaned[: max_chars + 1]
    # Prefer cutting at a sentence boundary in the latter half of the window.
    min_cut = max_chars // 2
    for sep in (". ", "; ", "! ", "? "):
        idx = window.rfind(sep)
        if idx >= min_cut:
            return window[: idx + 1].strip()
    idx = window.rfind(" ")
    if idx >= min_cut:
        return window[:idx].rstrip(" ,;:-") + "…"
    return cleaned[: max_chars - 1].rstrip() + "…"


def clean_fda_section(values: object, max_chars: int) -> str:
    if not isinstance(values, list) or not values:
        return ""
    joined = " ".join(str(v) for v in values if isinstance(v, str) and v.strip())
    cleaned = normalize_ws(joined)
    if not cleaned:
        return ""
    # Strip repeated FDA section header prefixes (sometimes duplicated at start).
    for _ in range(2):
        updated = _LEADING_SECTION_RE.sub("", cleaned).strip()
        if updated == cleaned:
            break
        cleaned = updated
    return truncate_clean(cleaned, max_chars)


def dedupe_aliases(word: str, candidates: Iterable[str], limit: int = MAX_ALIASES_PER_ENTRY) -> List[str]:
    seen: Set[str] = {normalize_key(word)}
    result: List[str] = []
    for raw in candidates:
        cleaned = normalize_ws(raw)
        if not cleaned or len(cleaned) < 2 or len(cleaned) > 90:
            continue
        key = normalize_key(cleaned)
        if key in seen:
            continue
        seen.add(key)
        result.append(cleaned)
        if len(result) >= limit:
            break
    return result


def pick_mesh_category(tree_numbers: Sequence[str]) -> Tuple[str, List[str]]:
    roots: List[str] = []
    for tn in tree_numbers:
        if tn and tn[0] in MESH_TREE_LABELS and tn[0] not in roots:
            roots.append(tn[0])
    if not roots:
        return "", []
    primary_root = next((r for r in MESH_TREE_PRIORITY if r in roots), roots[0])
    labels = [MESH_TREE_LABELS[r] for r in MESH_TREE_PRIORITY if r in roots]
    return MESH_TREE_LABELS[primary_root], labels


def parse_mesh_xml_stream(stream: io.BufferedIOBase) -> Dict[str, DictionaryRecord]:
    """Stream-parse NLM MeSH descriptor XML into normalized_key -> DictionaryRecord."""
    records: Dict[str, DictionaryRecord] = {}
    context = ET.iterparse(stream, events=("end",))
    for _event, elem in context:
        if elem.tag != "DescriptorRecord":
            continue

        name_el = elem.find("./DescriptorName/String")
        raw_word = normalize_ws(name_el.text) if name_el is not None and name_el.text else ""
        if not raw_word:
            elem.clear()
            continue

        tree_numbers = [
            tn.text.strip()
            for tn in elem.findall("./TreeNumberList/TreeNumber")
            if tn.text and tn.text.strip()
        ]
        primary_pos, all_labels = pick_mesh_category(tree_numbers)
        if not primary_pos:
            elem.clear()
            continue

        scope_note = ""
        preferred_concept = elem.find("./ConceptList/Concept[@PreferredConceptYN='Y']/ScopeNote")
        if preferred_concept is not None and preferred_concept.text:
            scope_note = normalize_ws(preferred_concept.text)
        if not scope_note:
            any_scope = elem.find("./ConceptList/Concept/ScopeNote")
            if any_scope is not None and any_scope.text:
                scope_note = normalize_ws(any_scope.text)

        if not scope_note:
            elem.clear()
            continue

        # Collect synonyms / entry terms.
        alias_candidates: List[str] = []
        natural_head = uninvert_mesh_term(raw_word)
        display_word = natural_head if natural_head else raw_word
        if natural_head:
            alias_candidates.append(raw_word)

        for term_el in elem.findall("./ConceptList/Concept/TermList/Term/String"):
            if term_el.text:
                term_text = normalize_ws(term_el.text)
                if term_text:
                    alias_candidates.append(term_text)
                    uninv = uninvert_mesh_term(term_text)
                    if uninv:
                        alias_candidates.append(uninv)

        aliases = dedupe_aliases(display_word, alias_candidates)
        reading = "MeSH · " + " / ".join(all_labels[:2])
        key = normalize_key(display_word)
        if key not in records:
            records[key] = DictionaryRecord(
                word=display_word,
                pos=primary_pos,
                reading=reading,
                definition=truncate_clean(scope_note, 650),
                aliases=aliases,
            )
        elem.clear()

    return records


def ingest_fda_label_record(
    item: dict,
    aggregates: Dict[str, FdaDrugAggregate],
) -> None:
    openfda = item.get("openfda")
    if not isinstance(openfda, dict):
        return

    product_types = [str(v).upper() for v in openfda.get("product_type", []) if isinstance(v, str)]
    is_rx = any("PRESCRIPTION" in pt for pt in product_types)
    is_otc = any("OTC" in pt for pt in product_types)
    # Focus on prescription medications (and keep well-labeled OTC drugs only if they also have EPC class).
    epc_raw = [
        _BRACKET_TAG_RE.sub("", normalize_ws(str(v)))
        for v in openfda.get("pharm_class_epc", [])
        if isinstance(v, str) and normalize_ws(str(v))
    ]
    if not is_rx and not (is_otc and epc_raw):
        return

    generics = [
        normalize_ws(str(v))
        for v in openfda.get("generic_name", [])
        if isinstance(v, str) and normalize_ws(str(v))
    ]
    brands = [
        normalize_ws(str(v))
        for v in openfda.get("brand_name", [])
        if isinstance(v, str) and normalize_ws(str(v))
    ]
    if not generics:
        return

    primary_generic = generics[0]
    # Skip overly long multi-ingredient IV/homeopathic lists (>80 chars).
    if len(primary_generic) > 80:
        return

    base_generic = strip_salt_suffix(primary_generic) or primary_generic
    key = normalize_key(base_generic)
    if len(key) < 3:
        return

    agg = aggregates.get(key)
    if agg is None:
        agg = FdaDrugAggregate(generic_display=smart_title_case(base_generic))
        aggregates[key] = agg

    agg.label_count += 1
    if is_rx:
        agg.is_prescription = True

    # Track full generic salt variant as an alias via brands dict with low priority if different.
    if normalize_key(primary_generic) != key:
        salt_display = smart_title_case(primary_generic)
        agg.brands[salt_display] = agg.brands.get(salt_display, 0) + 1

    for brand in brands[:4]:
        if len(brand) > 60:
            continue
        b_display = smart_title_case(brand)
        if normalize_key(b_display) != key:
            agg.brands[b_display] = agg.brands.get(b_display, 0) + 2

    for cls in epc_raw:
        if cls and cls not in agg.pharm_classes and len(agg.pharm_classes) < 3:
            agg.pharm_classes.append(cls)

    for route in openfda.get("route", []):
        if isinstance(route, str):
            r_clean = smart_title_case(route)
            if r_clean and r_clean not in agg.routes and len(agg.routes) < 3:
                agg.routes.append(r_clean)

    indications = clean_fda_section(item.get("indications_and_usage"), MAX_INDICATION_CHARS)
    if len(indications) > len(agg.indications):
        agg.indications = indications

    boxed = clean_fda_section(item.get("boxed_warning"), MAX_WARNING_CHARS)
    if len(boxed) > len(agg.boxed_warning):
        agg.boxed_warning = boxed

    warnings = clean_fda_section(
        item.get("warnings_and_cautions") or item.get("warnings"),
        MAX_WARNING_CHARS,
    )
    if len(warnings) > len(agg.warnings):
        agg.warnings = warnings

    adverse = clean_fda_section(item.get("adverse_reactions"), MAX_ADVERSE_CHARS)
    if len(adverse) > len(agg.adverse):
        agg.adverse = adverse


def build_fda_records(aggregates: Dict[str, FdaDrugAggregate]) -> Dict[str, DictionaryRecord]:
    records: Dict[str, DictionaryRecord] = {}
    for key, agg in aggregates.items():
        if not agg.indications and not agg.pharm_classes:
            continue

        rx_tag = "Rx" if agg.is_prescription else "OTC"
        if agg.pharm_classes:
            pos = f"{rx_tag} · {agg.pharm_classes[0]}"
        else:
            pos = f"{rx_tag} · Medication"

        sorted_brands = [
            name for name, _score in sorted(agg.brands.items(), key=lambda kv: (-kv[1], kv[0]))
        ]
        reading_parts: List[str] = []
        if sorted_brands:
            reading_parts.append("Brands: " + ", ".join(sorted_brands[:MAX_BRANDS_IN_READING]))
        if agg.routes:
            reading_parts.append("Route: " + ", ".join(agg.routes))
        reading = " · ".join(reading_parts)

        def_parts: List[str] = []
        if len(agg.pharm_classes) > 1:
            def_parts.append("Class: " + "; ".join(agg.pharm_classes))
        if agg.indications:
            def_parts.append(f"Indications: {agg.indications}")
        if agg.boxed_warning:
            def_parts.append(f"Boxed Warning: {agg.boxed_warning}")
        elif agg.warnings:
            def_parts.append(f"Warnings: {agg.warnings}")
        if agg.adverse and len(def_parts) < 3:
            def_parts.append(f"Adverse Reactions: {agg.adverse}")

        definition = "\n".join(def_parts).strip()
        if not definition:
            continue

        aliases = dedupe_aliases(agg.generic_display, sorted_brands)
        records[key] = DictionaryRecord(
            word=agg.generic_display,
            pos=pos,
            reading=reading,
            definition=definition,
            aliases=aliases,
        )
    return records


def merge_records(
    mesh_records: Dict[str, DictionaryRecord],
    fda_records: Dict[str, DictionaryRecord],
) -> List[DictionaryRecord]:
    merged: Dict[str, DictionaryRecord] = dict(mesh_records)
    for key, fda in fda_records.items():
        existing = merged.get(key)
        if existing is None:
            merged[key] = fda
        else:
            # Enrich MeSH drug entry with FDA Rx class, brand names, and clinical indications.
            combined_pos = fda.pos if fda.pos else existing.pos
            combined_reading = fda.reading if fda.reading else existing.reading
            combined_def = f"{existing.definition}\n{fda.definition}".strip()
            combined_aliases = dedupe_aliases(
                existing.word,
                [*fda.aliases, *existing.aliases, fda.word],
            )
            merged[key] = DictionaryRecord(
                word=existing.word,
                pos=combined_pos,
                reading=combined_reading,
                definition=combined_def,
                aliases=combined_aliases,
            )

    return sorted(merged.values(), key=lambda r: (normalize_key(r.word), r.word))


def write_jsonl_gz(records: Sequence[DictionaryRecord], output_path: Path) -> int:
    output_path.parent.mkdir(parents=True, exist_ok=True)
    count = 0
    with gzip.open(output_path, "wt", encoding="utf-8", compresslevel=9) as gz:
        for rec in records:
            payload: Dict[str, object] = {
                "word": rec.word,
                "definition": rec.definition,
            }
            if rec.pos:
                payload["pos"] = rec.pos
            if rec.reading:
                payload["reading"] = rec.reading
            if rec.aliases:
                payload["aliases"] = rec.aliases
            gz.write(json.dumps(payload, ensure_ascii=False, separators=(",", ":")) + "\n")
            count += 1
    return count


def download_to_file(url: str, dest: Path, timeout: int = 120) -> None:
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=timeout) as resp, dest.open("wb") as out:
        while True:
            chunk = resp.read(1024 * 256)
            if not chunk:
                break
            out.write(chunk)


def fetch_mesh_records(mesh_urls: Sequence[str], tmp_dir: Path) -> Dict[str, DictionaryRecord]:
    last_err: Optional[Exception] = None
    for url in mesh_urls:
        mesh_file = tmp_dir / "mesh_desc.xml"
        try:
            print(f"[MeSH] Downloading {url} ...", flush=True)
            download_to_file(url, mesh_file, timeout=180)
            print(f"[MeSH] Parsing {mesh_file.stat().st_size / (1024 * 1024):.1f} MB XML ...", flush=True)
            with mesh_file.open("rb") as fh:
                records = parse_mesh_xml_stream(fh)
            print(f"[MeSH] Extracted {len(records):,} descriptors", flush=True)
            return records
        except (urllib.error.URLError, TimeoutError, OSError, ET.ParseError) as exc:
            print(f"[MeSH] Failed {url}: {exc}", file=sys.stderr, flush=True)
            last_err = exc
        finally:
            if mesh_file.exists():
                mesh_file.unlink()
    raise RuntimeError(f"Unable to download/parse MeSH XML from {mesh_urls}: {last_err}")


def fetch_fda_records(
    index_url: str,
    tmp_dir: Path,
    max_partitions: int = 0,
) -> Dict[str, DictionaryRecord]:
    print(f"[openFDA] Fetching partition index {index_url} ...", flush=True)
    req = urllib.request.Request(index_url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(req, timeout=60) as resp:
        index_data = json.loads(resp.read().decode("utf-8"))

    partitions = (
        index_data.get("results", {})
        .get("drug", {})
        .get("label", {})
        .get("partitions", [])
    )
    if not partitions:
        raise RuntimeError("No drug.label.partitions found in openFDA download.json")

    if max_partitions > 0:
        partitions = partitions[:max_partitions]

    aggregates: Dict[str, FdaDrugAggregate] = {}
    total = len(partitions)
    for idx, part in enumerate(partitions, start=1):
        part_url = part.get("file")
        if not part_url:
            continue
        zip_path = tmp_dir / f"fda_part_{idx}.zip"
        try:
            print(f"[openFDA] Partition {idx}/{total}: downloading ...", flush=True)
            download_to_file(part_url, zip_path, timeout=180)
            with zipfile.ZipFile(zip_path, "r") as zf:
                json_names = [n for n in zf.namelist() if n.endswith(".json")]
                for name in json_names:
                    with zf.open(name) as fh:
                        payload = json.load(fh)
                    for item in payload.get("results", []):
                        if isinstance(item, dict):
                            ingest_fda_label_record(item, aggregates)
        finally:
            if zip_path.exists():
                zip_path.unlink()

    records = build_fda_records(aggregates)
    print(
        f"[openFDA] Aggregated {len(aggregates):,} unique generics -> {len(records):,} entries",
        flush=True,
    )
    return records


def run_self_test() -> None:
    sample_mesh = b"""<?xml version="1.0" encoding="UTF-8"?>
    <DescriptorRecordSet>
      <DescriptorRecord>
        <DescriptorName><String>Infarction, Myocardial</String></DescriptorName>
        <TreeNumberList><TreeNumber>C14.907.585.500</TreeNumber></TreeNumberList>
        <ConceptList>
          <Concept PreferredConceptYN="Y">
            <ScopeNote>NECROSIS of the MYOCARDIUM caused by an obstruction of the blood supply to the heart.</ScopeNote>
            <TermList>
              <Term><String>Heart Attack</String></Term>
              <Term><String>Cardiovascular Stroke</String></Term>
            </TermList>
          </Concept>
        </ConceptList>
      </DescriptorRecord>
      <DescriptorRecord>
        <DescriptorName><String>Atorvastatin</String></DescriptorName>
        <TreeNumberList><TreeNumber>D03.383.757</TreeNumber></TreeNumberList>
        <ConceptList>
          <Concept PreferredConceptYN="Y">
            <ScopeNote>A pyrrole and heptanoic acid derivative that inhibits HMG-CoA reductase.</ScopeNote>
            <TermList><Term><String>Atorvastatin Calcium</String></Term></TermList>
          </Concept>
        </ConceptList>
      </DescriptorRecord>
      <DescriptorRecord>
        <DescriptorName><String>France</String></DescriptorName>
        <TreeNumberList><TreeNumber>Z01.542.286</TreeNumber></TreeNumberList>
        <ConceptList>
          <Concept PreferredConceptYN="Y"><ScopeNote>A country in Western Europe.</ScopeNote></Concept>
        </ConceptList>
      </DescriptorRecord>
    </DescriptorRecordSet>
    """
    mesh = parse_mesh_xml_stream(io.BytesIO(sample_mesh))
    assert "myocardial infarction" in mesh, f"Expected uninverted key, got {list(mesh.keys())}"
    assert "france" not in mesh, "Geographic Z-tree entry should be filtered out"
    assert "Heart Attack" in mesh["myocardial infarction"].aliases

    sample_fda = [
        {
            "openfda": {
                "product_type": ["HUMAN PRESCRIPTION DRUG"],
                "generic_name": ["ATORVASTATIN CALCIUM"],
                "brand_name": ["LIPITOR"],
                "pharm_class_epc": ["HMG-CoA Reductase Inhibitor [EPC]"],
                "route": ["ORAL"],
            },
            "indications_and_usage": [
                "1 INDICATIONS AND USAGE LIPITOR is indicated to reduce the risk of myocardial infarction and stroke."
            ],
            "warnings_and_cautions": [
                "5 WARNINGS AND PRECAUTIONS Myopathy and rhabdomyolysis have been reported."
            ],
        },
        {
            "openfda": {
                "product_type": ["HUMAN PRESCRIPTION DRUG"],
                "generic_name": ["AMOXICILLIN"],
                "brand_name": ["AMOXIL"],
                "pharm_class_epc": ["Penicillin-class Antibacterial [EPC]"],
                "route": ["ORAL"],
            },
            "indications_and_usage": [
                "1 INDICATIONS AND USAGE Indicated for bacterial infections of the ear, nose, throat, and lower respiratory tract."
            ],
        },
    ]
    aggs: Dict[str, FdaDrugAggregate] = {}
    for row in sample_fda:
        ingest_fda_label_record(row, aggs)
    fda = build_fda_records(aggs)
    assert "atorvastatin" in fda
    assert "Lipitor" in fda["atorvastatin"].aliases
    assert "amoxicillin" in fda

    merged = merge_records(mesh, fda)
    assert len(merged) == 3, f"Expected 3 merged records, got {len(merged)}"
    atorva = next(r for r in merged if r.word == "Atorvastatin")
    assert "HMG-CoA Reductase Inhibitor" in atorva.pos
    assert "Lipitor" in atorva.aliases
    assert "Indications:" in atorva.definition
    assert "inhibits HMG-CoA reductase" in atorva.definition

    with tempfile.TemporaryDirectory() as td:
        out_path = Path(td) / "test.jsonl.gz"
        written = write_jsonl_gz(merged, out_path)
        assert written == 3
        with gzip.open(out_path, "rt", encoding="utf-8") as gz:
            rows = [json.loads(line) for line in gz if line.strip()]
        assert len(rows) == 3
        assert rows[0]["word"] == "Amoxicillin"
    print("Self-test passed (3 merged entries verified).")


def main(argv: Optional[Sequence[str]] = None) -> int:
    parser = argparse.ArgumentParser(description="Build Reader Medical & Prescriptions dictionary.")
    parser.add_argument(
        "--output",
        type=Path,
        default=Path("dist/medical_prescriptions_dictionary.jsonl.gz"),
        help="Destination .jsonl.gz path",
    )
    parser.add_argument("--mesh-url", action="append", dest="mesh_urls", help="Override MeSH XML URL(s)")
    parser.add_argument("--fda-index-url", default=DEFAULT_FDA_INDEX_URL, help="openFDA download.json URL")
    parser.add_argument("--max-fda-partitions", type=int, default=0, help="Limit FDA partitions (0 = all)")
    parser.add_argument("--skip-mesh", action="store_true", help="Skip MeSH download")
    parser.add_argument("--skip-fda", action="store_true", help="Skip openFDA download")
    parser.add_argument("--self-test", action="store_true", help="Run offline parser/merger self-test and exit")
    args = parser.parse_args(argv)

    if args.self_test:
        run_self_test()
        return 0

    with tempfile.TemporaryDirectory(prefix="reader-med-dict-") as td:
        tmp_dir = Path(td)
        mesh_records: Dict[str, DictionaryRecord] = {}
        fda_records: Dict[str, DictionaryRecord] = {}

        if not args.skip_mesh:
            mesh_urls = tuple(args.mesh_urls) if args.mesh_urls else DEFAULT_MESH_URLS
            mesh_records = fetch_mesh_records(mesh_urls, tmp_dir)

        if not args.skip_fda:
            fda_records = fetch_fda_records(
                args.fda_index_url,
                tmp_dir,
                max_partitions=args.max_fda_partitions,
            )

        merged = merge_records(mesh_records, fda_records)
        if not merged:
            raise RuntimeError("No dictionary entries were produced.")

        written = write_jsonl_gz(merged, args.output)
        size_mb = args.output.stat().st_size / (1024 * 1024)
        print(
            f"[Done] Wrote {written:,} entries to {args.output} ({size_mb:.2f} MB)",
            flush=True,
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
