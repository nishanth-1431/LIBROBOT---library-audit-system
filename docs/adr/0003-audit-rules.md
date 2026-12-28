# ADR 0003: Audit Classification Rules & Session Scope (Decisions D1–D4)

- **Status:** Accepted
- **Date:** 2026-12-06
- **Deciders:** Nishanth (Author), Reviewer, AI Engineering Assistant
- **Technical Context:** Phase 1 Task 6 — Porting legacy Flask `build_status()` / `vision_worker()` audit logic into Spring Boot Core (`ClassificationService`)

---

## 1. Context and Problem Statement

Inspection of `legacy/backend/app.py` (`build_status()` lines 259–311, `vision_worker()` lines 314–380, and `handle_target_shelf()` lines 452–463) revealed four edge-case behaviors and ambiguities that directly affect `ClassificationService`, `ScanEvent` persistence, and characterization tests:

1. **No target shelf (`target_shelf` is `None` / blank):** `build_status()` never marks a registered book as `misplaced` when `target_shelf` is unset.
2. **Unknown barcode (not in catalog):** `build_status()` appends uncataloged barcodes to `misplaced` (`"Unknown Book"`), while `vision_worker()` labels `scan_records` and WebSocket `new_scan` events as `"unknown"`.
3. **Duplicate scans in a session:** `vision_worker()` keeps an in-memory `scanned_books = set()` and skips repeat detections of the same barcode until `/reset_session`.
4. **Target shelf mutability mid-session:** `app.py` allowed `POST /api/target_shelf` to mutate the global `target_shelf` without resetting `scanned_books`, causing retroactive list recomputation across inconsistent shelves.

---

## 2. Decisions (D1–D4)

- **D1 — No Target Shelf (`target_shelf == null`):** Keep legacy `build_status()` behavior exactly.
  - A scanned cataloged book is classified as `AVAILABLE`.
  - No cataloged book can be classified as `MISPLACED` (no reference shelf exists).
  - Every unscanned cataloged book across the catalog is classified as `SAFELY_ISSUED` if its status (trimmed, case-insensitive) equals `"issued"`, and `MISSING` otherwise.

- **D2 — Unknown Barcode (Not in Catalog):** Preserve both legacy semantics cleanly across event storage and summary views.
  - When a scan event arrives for an uncataloged barcode, the `ScanEvent` is stored with `AuditClassification.UNKNOWN`.
  - In audit summary lists (`/summary`, `/misplaced`) and `.docx` reports, it is surfaced under the `"misplaced"` bucket with `name = "Unknown Book"`, `author = "Unknown"`, `shelf = "Unknown"`, and `foundOnShelf = targetShelf != null ? targetShelf : "Unknown"`.

- **D3 — Duplicate Scans & Idempotency:**
  - Within an audit session, the first scan of a barcode counts; subsequent scans of the same barcode in that session change nothing.
  - At the ingestion boundary, `scan_events.event_id` (`CHAR(36)`) is unique so network retries from the vision service are idempotent.

- **D4 — Fixed Session Scope & Dynamic Recomputation:**
  - An audit session's `target_shelf` is fixed at session creation time (`null` or blank means whole-library mode). Auditing a different shelf requires starting a new session.
  - Resetting a session (`POST /api/v1/audit-sessions/{id}/reset`) deletes all `scan_events` belonging to that session while keeping the session active and its `target_shelf` fixed (parity with legacy `/reset_session`).
  - Closing a session (`POST /api/v1/audit-sessions/{id}/close`) marks it `CLOSED` with `ended_at` populated; closed sessions reject any new scan events with `409 Conflict`.
  - Audit summary lists (`available`, `missing`, `safely_issued`, `misplaced`) are always pure-recomputed from the session's deduplicated set of scanned barcodes plus the current catalog and fixed `target_shelf`, matching legacy `build_status()`.

---

## 3. Consequences and Invariants

- **Pure Domain Logic:** `ClassificationService` will be implemented as a framework-free plain Java class with zero Spring or JPA dependencies, operating purely on `(catalog, targetShelf, scannedBarcodes)`.
- **Enum Alignment:** `AuditClassification` includes `AVAILABLE`, `MISSING`, `MISPLACED`, `SAFELY_ISSUED`, and `UNKNOWN`.
- **Single-Barcode Classification Helper:** Determining the per-scan `AuditClassification` for a single barcode (used for `ScanEvent` persistence in Task 1.7) returns:
  - `UNKNOWN` if not in catalog (D2),
  - `MISPLACED` if in catalog and `targetShelf != null` and `!targetShelf.equals(book.shelfCode)` (D1/D4),
  - `AVAILABLE` otherwise (in catalog and either `targetShelf == null` or `targetShelf.equals(book.shelfCode)`).
