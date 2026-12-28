# Libro-Bot 3.0 — Core Platform API Contract (Phase 1)

- **Base URL (local dev):** `http://localhost:8080`
- **Interactive Docs (Swagger UI):** `http://localhost:8080/swagger-ui.html`
- **OpenAPI JSON:** `http://localhost:8080/api-docs`
- **Error Format:** RFC 7807 Problem Details (`application/problem+json`) with `type`, `title`, `status`, `detail`, and `timestamp` (never stack traces).
- **Scan Event JSON Schema:** [`docs/scan-event.schema.json`](./scan-event.schema.json)

---

## 1. Inventory — Books (`/api/v1/books`)

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `GET` | `/api/v1/books` | Search/filter (`query`, `department`, `shelfCode`, `status`), paginate & sort | `200` |
| `GET` | `/api/v1/books/{barcode}` | Fetch a single book by exact (`utf8mb4_bin`) barcode | `200`, `404` |
| `POST` | `/api/v1/books` | Create book (`barcode`, `title`, optional `author`, `department`, `status`, `shelfCode`) | `201`, `400`, `409` |
| `PUT` | `/api/v1/books/{barcode}` | Update book attributes | `200`, `400`, `404` |
| `DELETE` | `/api/v1/books/{barcode}` | Delete a single book | `204`, `404` |
| `POST` | `/api/v1/books/bulk-delete` | Atomic batch deletion (`{ "barcodes": [...] }`) | `200`, `400` |
| `POST` | `/api/v1/books/import` | Multipart upload (`.xlsx`, `.xls`, `.csv`, max `10MB`) with fuzzy auto-match, deduplication, and backup snapshot | `200`, `400`, `413` |
| `POST` | `/api/v1/books/import/undo` | Undo latest import or `?jobId=<id>` from backup snapshot | `200`, `404`, `409` |
| `GET` | `/api/v1/books/import/jobs` | List import job history | `200` |
| `GET` | `/api/v1/books/export?format=xlsx\|csv` | Stream catalog (`.xlsx` or formula-sanitized `.csv`) | `200` |

## 2. Inventory — Shelves (`/api/v1/shelves`)

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `GET` | `/api/v1/shelves` | Return `shelfMap` (dept → code), `shelvesInUse`, and full `shelves` list | `200` |
| `PUT` | `/api/v1/shelves` | Atomically replace department-to-shelf map (`{ "shelfMap": { "Computer Science": "C1" } }`); unique shelf codes enforced | `200`, `400` |

## 3. Audit Sessions (`/api/v1/audit-sessions`)

Per [`docs/adr/0003-audit-rules.md`](./adr/0003-audit-rules.md) (Decisions D1–D4), `targetShelf` is fixed at creation (`null`/blank = whole-library mode).

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `POST` | `/api/v1/audit-sessions` | Create audit session (optional `targetShelf`, `startedBy`, `cameraSource`) | `201`, `400` |
| `GET` | `/api/v1/audit-sessions/{id}` | Session status and event/unique-barcode counts | `200`, `404` |
| `POST` | `/api/v1/audit-sessions/{id}/reset` | Clear all scan events for this session (keeps fixed `targetShelf`) | `200`, `404`, `409` |
| `POST` | `/api/v1/audit-sessions/{id}/close` | Mark session `CLOSED` (rejects future scans with `409`) | `200`, `404` |
| `GET` | `/api/v1/audit-sessions/{id}/summary` | Recomputed `available`, `missing`, `safelyIssued`, and `misplaced` (includes unknown barcodes per D2) | `200`, `404` |
| `GET` | `/api/v1/audit-sessions/{id}/found` | List `available` books | `200`, `404` |
| `GET` | `/api/v1/audit-sessions/{id}/missing` | List `missing` books | `200`, `404` |
| `GET` | `/api/v1/audit-sessions/{id}/misplaced` | List `misplaced` + uncataloged (`Unknown Book`) items | `200`, `404` |
| `GET` | `/api/v1/audit-sessions/{id}/report.docx` | Download formatted Word audit report matching legacy structure | `200`, `404` |

## 4. Internal Scan Ingestion (`/api/v1/internal/scan-events`)

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `POST` | `/api/v1/internal/scan-events` | Idempotent event ingestion (validates against `scan-event.schema.json`). Returns `duplicateEvent`, `newBarcode`, `duplicateBarcode`. **Unauthenticated until Phase 7 (`X-Agent-Key`).** | `202`, `400`, `404`, `409` |

## 5. Overview Stats & Ops

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `GET` | `/api/v1/stats/overview` | Catalog KPIs, department/shelf distributions, session counts, and critical flags from latest session | `200` |
| `GET` | `/actuator/health` | Service and MySQL readiness/health status | `200`, `503` |
| `GET` | `/actuator/info` | Service metadata | `200` |

## 6. Vision Service (`vision-service/`, FastAPI — Phase 2)

- **Base URL (local dev):** `http://127.0.0.1:8000`
- **Role:** Perception only (`FrameSource`, OpenCV + PyZbar, MJPEG, bounded SQLite FIFO buffer + publisher). Never accesses MySQL or audit rules.

| Method | Path | Purpose | Status Codes |
|:---|:---|:---|:---|
| `GET` | `/health` | Liveness, `cameraState`, `cameraConnected`, `activeSessionId`, publisher stats; `status` is `UP`, `DEGRADED` (buffered events waiting), or `CAMERA_DISCONNECTED` | `200` |
| `GET` | `/video_feed` | MJPEG stream (`multipart/x-mixed-replace; boundary=frame`) with bounding boxes | `200` |
| `POST` | `/camera/control` | `{ "action": "START" \| "PAUSE" \| "STOP", "index"?, "width"?, "height"? }` | `200`, `422` |
| `POST` | `/v1/decode` | Multipart image upload (max `10MB`) → `{ "barcodes": [...], "ocr": null, "colorHint": null }` | `200`, `400`, `413`, `503` |
| `GET` | `/session` | Read currently bound audit `sessionId` (or `null`) | `200` |
| `POST` | `/session` | Set or clear active audit `sessionId` (resets debounce window on change) | `200` |

## 7. Planned (Phase 3+ / Out of Phase 1–2 Scope)
- WebSocket STOMP topics (`/topic/audit/{sessionId}/scans`, `/topic/audit/{sessionId}/status`, `/topic/system/vision-status`) — Phase 3
- Circulation (`/api/v1/circulation/*`) — Phase 5
- Authentication & MFA (`/api/v1/auth/*`) — Phase 6
- Per-tenant `X-Agent-Key` authentication for `/api/v1/internal/scan-events` — Phase 7
