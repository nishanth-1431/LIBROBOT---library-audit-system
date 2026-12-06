"""
Differential verification harness comparing:
1) Verbatim legacy build_status() copied from legacy/backend/app.py (lines 259-311)
2) Expected classifications in samples/fixtures/audit_fixtures.json
3) Live Java ClassificationService output via JavaClassificationRunner.java

Do NOT import legacy/backend/app.py because module import initializes Flask,
OpenCV camera threads, and SocketIO background greenlets.
"""

from __future__ import annotations

import json
import subprocess
import sys
import tempfile
import threading
from pathlib import Path

# ── Minimal globals required by verbatim build_status() ──────────────────────
# Source: legacy/backend/app.py lines 85-88 and 183
target_shelf = None        # The shelf currently being audited
scanned_books = set()
lock = threading.Lock()
books_db = {}


# ── Verbatim copy of build_status() ──────────────────────────────────────────
# Source: legacy/backend/app.py lines 259-311 (copied verbatim; do not edit logic)
def build_status():
    """Compute available / missing / safely_issued / misplaced from current scan state."""
    available     = []
    missing_books = []
    safely_issued = []
    misplaced     = []

    with lock:
        current_scanned = list(scanned_books)

    for barcode, book_info in books_db.items():
        is_scanned  = barcode in current_scanned
        book_shelf  = book_info.get('shelf', 'A1')
        book_status = book_info.get('status', 'Available')

        if is_scanned:
            if target_shelf and book_shelf != target_shelf:
                book_copy = dict(book_info)
                book_copy['found_on_shelf'] = target_shelf
                misplaced.append(book_copy)
            else:
                available.append(book_info)
        else:
            if target_shelf:
                if book_shelf == target_shelf:
                    if book_status.strip().lower() == 'issued':
                        safely_issued.append(book_info)
                    else:
                        missing_books.append(book_info)
            else:
                if book_status.strip().lower() == 'issued':
                    safely_issued.append(book_info)
                else:
                    missing_books.append(book_info)

    for scanned_barcode in current_scanned:
        if scanned_barcode not in books_db:
            misplaced.append({
                "barcode": scanned_barcode,
                "name": "Unknown Book",
                "author": "Unknown",
                "department": "Unknown",
                "shelf": "Unknown",
                "found_on_shelf": target_shelf or "Unknown"
            })

    return {
        "available":       available,
        "missing":         missing_books,
        "safely_issued":   safely_issued,
        "misplaced":       misplaced,
        "target_shelf":    target_shelf,
    }


def load_books_db_from_fixture(catalog: list[dict]) -> dict:
    """
    Build books_db matching legacy/backend/app.py load_books_db() (lines 163-173):
    dict keyed by stripped barcode with barcode, name, author, department, status, shelf.
    """
    books = {}
    for row in catalog:
        barcode = str(row["barcode"]).strip()
        books[barcode] = {
            "barcode":    barcode,
            "name":       str(row["name"]).strip(),
            "author":     str(row["author"]).strip(),
            "department": str(row["department"]).strip(),
            "status":     str(row["status"]).strip(),
            "shelf":      str(row["shelf"]).strip(),
        }
    return books


def normalize_target_shelf_legacy_route(raw_target):
    """Matches POST /api/target_shelf in legacy/backend/app.py lines 457-458."""
    if raw_target is None:
        return None
    val = str(raw_target).strip()
    return val if val else None


def escape_tsv(val: str) -> str:
    return val.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")


def run_java_classification(repo_root: Path, fixtures: dict) -> dict:
    audit_dir = repo_root / "core-platform" / "src" / "main" / "java" / "com" / "librobot" / "audit"
    runner_java = repo_root / "tools" / "legacy-check" / "JavaClassificationRunner.java"
    java_sources = [
        audit_dir / "AuditClassification.java",
        audit_dir / "CatalogBook.java",
        audit_dir / "MisplacedBookItem.java",
        audit_dir / "ClassificationResult.java",
        audit_dir / "ClassificationService.java",
        runner_java,
    ]

    with tempfile.TemporaryDirectory() as tmpdir:
        tmp = Path(tmpdir)
        classes_dir = tmp / "classes"
        classes_dir.mkdir()

        compile_cmd = [
            "javac",
            "--release",
            "17",
            "-d",
            str(classes_dir),
            *[str(p) for p in java_sources],
        ]
        subprocess.run(compile_cmd, check=True, capture_output=True, text=True)

        tsv_lines = []
        for row in fixtures["sample_books_catalog"]:
            tsv_lines.append("\t".join([
                "BOOK",
                escape_tsv(row["barcode"]),
                escape_tsv(row["name"]),
                escape_tsv(row["author"]),
                escape_tsv(row["department"]),
                escape_tsv(row["status"]),
                escape_tsv(row["shelf"]),
            ]))
        for sc in fixtures["test_scenarios"]:
            raw_target = sc["input"]["target_shelf"]
            target_str = "<NULL>" if raw_target is None else escape_tsv(str(raw_target))
            scanned_str = ",".join(escape_tsv(str(b)) for b in sc["input"]["scanned_events"])
            tsv_lines.append("\t".join([
                "SCENARIO",
                escape_tsv(sc["scenario_id"]),
                target_str,
                scanned_str,
            ]))

        tsv_path = tmp / "scenarios.tsv"
        tsv_path.write_text("\n".join(tsv_lines), encoding="utf-8")

        run_cmd = ["java", "-cp", str(classes_dir), "JavaClassificationRunner", str(tsv_path)]
        proc = subprocess.run(run_cmd, check=True, capture_output=True, text=True)
        return json.loads(proc.stdout)


def normalize_misplaced_entry(entry: dict) -> dict:
    return {
        "barcode": entry["barcode"],
        "name": entry.get("name"),
        "author": entry.get("author"),
        "shelf": entry.get("shelf"),
        "found_on_shelf": entry.get("found_on_shelf"),
    }


def compare_outputs(legacy_res: dict, fixture_exp: dict, java_res: dict) -> tuple[bool, bool, list[str]]:
    diffs: list[str] = []

    leg_avail = sorted(b["barcode"] for b in legacy_res["available"])
    leg_miss = sorted(b["barcode"] for b in legacy_res["missing"])
    leg_iss = sorted(b["barcode"] for b in legacy_res["safely_issued"])
    leg_misp = sorted(
        [normalize_misplaced_entry(m) for m in legacy_res["misplaced"]],
        key=lambda x: x["barcode"],
    )

    fix_avail = sorted(fixture_exp["available"])
    fix_miss = sorted(fixture_exp["missing"])
    fix_iss = sorted(fixture_exp["safely_issued"])
    fix_misp = sorted(
        [normalize_misplaced_entry(m) for m in fixture_exp["misplaced"]],
        key=lambda x: x["barcode"],
    )

    java_avail = sorted(java_res["available"])
    java_miss = sorted(java_res["missing"])
    java_iss = sorted(java_res["safely_issued"])
    java_misp = sorted(
        [normalize_misplaced_entry(m) for m in java_res["misplaced"]],
        key=lambda x: x["barcode"],
    )

    # Legacy vs Fixture
    fix_ok = True
    for label, l_val, f_val in [
        ("available", leg_avail, fix_avail),
        ("missing", leg_miss, fix_miss),
        ("safely_issued", leg_iss, fix_iss),
        ("misplaced", leg_misp, fix_misp),
    ]:
        if l_val != f_val:
            fix_ok = False
            diffs.append(f"legacy vs fixture [{label}]: legacy={l_val} != fixture={f_val}")

    # Legacy vs Java
    java_ok = True
    for label, l_val, j_val in [
        ("available", leg_avail, java_avail),
        ("missing", leg_miss, java_miss),
        ("safely_issued", leg_iss, java_iss),
        ("misplaced", leg_misp, java_misp),
    ]:
        if l_val != j_val:
            java_ok = False
            diffs.append(f"legacy vs Java [{label}]: legacy={l_val} != java={j_val}")

    if legacy_res["target_shelf"] != java_res["target_shelf"]:
        java_ok = False
        diffs.append(
            f"legacy vs Java [target_shelf]: legacy={legacy_res['target_shelf']!r} != java={java_res['target_shelf']!r}"
        )

    return fix_ok, java_ok, diffs


def main() -> int:
    global books_db, target_shelf, scanned_books

    repo_root = Path(__file__).resolve().parents[2]
    fixtures_path = repo_root / "samples" / "fixtures" / "audit_fixtures.json"
    fixtures = json.loads(fixtures_path.read_text(encoding="utf-8"))

    books_db = load_books_db_from_fixture(fixtures["sample_books_catalog"])
    java_outputs = run_java_classification(repo_root, fixtures)

    any_diff = False
    print("| scenario | legacy vs fixture | legacy vs Java | differences |")
    print("|:---|:---|:---|:---|")

    for scenario in fixtures["test_scenarios"]:
        scenario_id = scenario["scenario_id"]
        target_shelf = normalize_target_shelf_legacy_route(scenario["input"]["target_shelf"])
        with lock:
            scanned_books = set(str(b).strip() for b in scenario["input"]["scanned_events"])

        legacy_res = build_status()
        fixture_exp = scenario["expected_classification"]
        java_res = java_outputs[scenario_id]

        fix_ok, java_ok, diffs = compare_outputs(legacy_res, fixture_exp, java_res)
        if not (fix_ok and java_ok):
            any_diff = True

        diff_str = "; ".join(diffs) if diffs else "None"
        print(f"| {scenario_id} | {'MATCH' if fix_ok else 'DIFF'} | {'MATCH' if java_ok else 'DIFF'} | {diff_str} |")

    return 1 if any_diff else 0


if __name__ == "__main__":
    sys.exit(main())
