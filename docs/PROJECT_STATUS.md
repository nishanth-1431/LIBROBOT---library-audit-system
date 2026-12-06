# Libro-Bot — Project Status (end to end)
Last updated: 2026-12-06 14:00 IST
Current branch: librobot2.0
Last prompt completed: Verification & Cleanup Round (fixing Boot 4 build/test issues and aligning status/open questions)
Next prompt to run: Prompt 1.4 — Shelves GET/PUT Endpoints (after Nishanth answers Open Questions and runs Docker tests)

## 1. Overall progress

- [x] **Phase 0: Preparation** — VERIFIED
  - [x] Create monorepo skeleton (`core-platform/`, `vision-service/`, `landing/`, `legacy/backend/`, `legacy/data/`) — VERIFIED
  - [x] Write ADRs (`docs/adr/0001-spring-boot-core-python-vision.md` and `docs/adr/0002-mysql.md`) — VERIFIED
  - [x] Read legacy `app.py` fully, produce `docs/legacy-behaviour.md` — VERIFIED
  - [x] Capture ~30 sample books and edge-case test fixtures in `samples/fixtures/audit_fixtures.json` — VERIFIED
  - [x] Remove hard-coded demo credentials from tracked files; `git grep` clean — VERIFIED
  - [x] Fix `Start_Libro_Bot.bat` and `setup.bat` to reference `legacy/backend/` — VERIFIED
- [ ] **Phase 1: Spring Boot core, parity without vision** — IN PROGRESS
  - [x] 1.1 Generate project (WebMVC, Validation, Data JPA, MySQL 8, Flyway, Actuator, OpenAPI) — IMPLEMENTED BUT NOT VERIFIED (compile VERIFIED; runtime `/actuator/health` and Swagger UI pending host MySQL)
  - [x] 1.2 Flyway migrations for core tables (`books`, `shelves`, `audit_sessions`, `scan_events`, `import_jobs`) & JPA entities — IMPLEMENTED BUT NOT VERIFIED (Testcontainers run pending host Docker)
  - [x] 1.3 Inventory module: Book CRUD, bulk delete, search/pagination, RFC 7807 problem details — IMPLEMENTED BUT NOT VERIFIED (`BookServiceTest` 8/8 VERIFIED; `BookControllerIntegrationTest` pending host Docker)
  - [ ] 1.4 Shelves (`GET/PUT /api/v1/shelves` department-to-shelf map) — NOT STARTED
  - [x] 1.5 Import/export with Apache POI & Commons CSV: auto-matching, deduplication, backup, undo — IMPLEMENTED BUT NOT VERIFIED (`BookImportExportServiceTest` 4/4 VERIFIED; integration tests pending host Docker)
  - [ ] 1.6 Audit classification service (tests first from `docs/legacy-behaviour.md` & `samples/fixtures/audit_fixtures.json`) — PLANNED
  - [ ] 1.7 Audit module: audit sessions and scan-event ingestion — PLANNED
  - [ ] 1.8 Reports module: Word audit report (`.docx`) matching legacy structure — PLANNED
  - [ ] 1.9 Stats endpoint for Overview page, Problem Details polish, OpenAPI docs — PLANNED
- [ ] **Phase 2: Python vision service** — PLANNED
- [ ] **Phase 3: Frontend migration and integration** — PLANNED
- [ ] **Phase 4: Hardening and the "kill test"** — PLANNED *(MVP cut line)*
- [ ] **Phase 5: Circulation and vision fallbacks** — PLANNED
- [ ] **Phase 6: Authentication and roles** — PLANNED
- [ ] **Phase 7: Multi-tenancy** — PLANNED
- [ ] **Phase 8: SaaS layer** — PLANNED
- [ ] **Phase 9: Production readiness** — PLANNED

## 2. Git state

- Working branch: `librobot2.0` (`16496afc2c4176aa6158875a31c9085c49fc8a55` prior to this status commit), pushed to origin: pending status commit push
- Protected hashes (confirmed unchanged via `git rev-parse`):
  - `origin/main` (original baseline): `d57f3f70e8b15d0ecfcbf51600f6ee4a8525b6a7`
  - `origin/main` (current): `506341250c27f6e72dddf7ac090128df280acd62` *(includes README documentation commits pushed by Nishanth directly to `main` on Nov 3–10; untouched in this round)*
  - `origin/backup/pre-migration-20261101`: `b80f00561967e0a99430c82f53d4b7f83d410e6f` (unchanged: **yes**)
  - tag `v2.0-flask-final`: `b0f03d18329d0ca77695f104236b74156a3e5475` (unchanged: **yes**)
  - tag `phase-0-verified`: `b2c0a1766801eb324ac0fe0eda140bb1a38e91aa` (unchanged: **yes**)
- Phase tags created: `phase-0-complete`, `phase-0-verified`
- Open `task/*` branches: none

## 3. System as it exists right now

The repository is a **monorepo**:
- `core-platform/` — Spring Boot 4.1.2 application (Java 17 LTS, modular WebMVC, Springdoc 3.0.0, `spring-boot-starter-flyway`, `spring-boot-testcontainers`, `spring-boot-starter-webmvc-test`, Apache POI 5.3.0, Commons CSV 1.14.1, `commons-io` 2.20.0, Flyway `V1`–`V6`, JPA entities, Book CRUD & Import/Export APIs).
- `vision-service/` — FastAPI edge vision service skeleton (README present, implementation in Phase 2).
- `landing/` — SaaS marketing site skeleton (README present, implementation in Phase 8).
- `legacy/backend/` — Original Flask backend preserved read-only for behavior parity.
- `legacy/data/` — Original sample database and shelf mapping.
- `frontend/` — React 18 + Vite frontend.
- `docker-compose.yml` — Root orchestration for `mysql:8.0` with healthcheck and named volume.

### Services and ports
| Service | Tech | Port | How to start | Status |
|:---|:---|:---|:---|:---|
| Core Platform | Spring Boot 4.1.2 + Java 17 | `8080` | `cd core-platform; .\mvnw.cmd spring-boot:run` | IMPLEMENTED BUT NOT VERIFIED |
| Database | MySQL 8.0 (Docker) | `3306` | `docker compose up -d` | IMPLEMENTED BUT NOT VERIFIED |
| Legacy Backend | Python Flask + Socket.IO + Eventlet | `5000` | `cd legacy/backend; venv\Scripts\python.exe app.py` | VERIFIED |
| Frontend | React 18 + Vite | `3000` | `cd frontend; npm run dev` | VERIFIED |

## 4. Core platform (Spring Boot)

- **Framework:** Spring Boot 4.1.2 (Spring Framework 7, Jakarta EE 11)
- **Language Target:** Java 17 LTS (`17.0.17` installed)
- **Build Tool:** Apache Maven with committed Maven wrapper (`mvnw`, `mvnw.cmd`, `.mvn/`)
- **Modules & Classes:**
  - `common`: `TenantContext` (`default-tenant`), `GlobalExceptionHandler` (RFC 7807 `ProblemDetail`), `ResourceNotFoundException`, `DuplicateResourceException`
  - `iam`: `Tenant` (`tenants`)
  - `inventory`: `Book`, `BookStatus`, `Shelf`, `ImportJob`, `ImportJobStatus`, `BookRepository`, `ShelfRepository`, `ImportJobRepository`, `BookSpecifications`, `BookMapper`, `BookService`, `BookImportExportService`, `BookController`, DTO records in `com.librobot.inventory.dto`
  - `audit`: `AuditSession`, `AuditSessionStatus`, `ScanEvent`, `AuditClassification`
  - `reports`, `circulation`, `billing`, `realtime`: package skeletons (`package-info.java`)
- **API Endpoints Implemented (all `IMPLEMENTED BUT NOT VERIFIED` pending Docker integration test run):**
  - `GET /api/v1/books` — Search/filter/paginate books
  - `GET /api/v1/books/{barcode}` — Get book by exact barcode
  - `POST /api/v1/books` — Create book (409 Conflict on duplicate barcode)
  - `PUT /api/v1/books/{barcode}` — Update book
  - `DELETE /api/v1/books/{barcode}` — Delete book
  - `POST /api/v1/books/bulk-delete` — Atomic bulk delete
  - `POST /api/v1/books/import` — Multipart Excel/CSV import
  - `POST /api/v1/books/import/undo` — Undo import via snapshot
  - `GET /api/v1/books/import/jobs` — List import jobs
  - `GET /api/v1/books/export` — Stream `.xlsx` or `.csv` catalog
  - `GET /actuator/health`, `GET /swagger-ui.html` (Spring Boot Actuator / Springdoc)
- **WebSocket Topics Implemented:** None (`PLANNED`)
- **Flyway Migrations Applied (in `db/migration/`, MySQL verification pending Docker):**
  - `V1__baseline.sql`: `tenants` table + `default-tenant` seed (`id = 'default-tenant'`, `slug = 'srec-central'`)
  - `V2__create_shelves_table.sql`: `shelves` table with `(tenant_id, code)` unique constraint
  - `V3__create_books_table.sql`: `books` table with `utf8mb4_bin` exact barcode collation and `(tenant_id, barcode)` unique constraint
  - `V4__create_audit_sessions_table.sql`: `audit_sessions` table (`CHAR(36)` id)
  - `V5__create_scan_events_table.sql`: `scan_events` table (`CHAR(36)` unique `event_id`, `utf8mb4_bin` barcode, index `(session_id, barcode)`)
  - `V6__create_import_jobs_table.sql`: `import_jobs` table (`CHAR(36)` id, `backup_ref`)

## 5. Vision service (Python)

Scaffolding created (`vision-service/README.md`). Scheduled for Phase 2. (`PLANNED`)

## 6. Frontend

All pages currently talk to legacy Flask backend at `http://127.0.0.1:5000`. Frontend migration to Spring Boot occurs in Phase 3. (`PLANNED`)

## 7. Data

- **Database:** MySQL 8.0 schema managed via Flyway (`V1` to `V6`), single default tenant seeded in `V1` (`id = 'default-tenant'`, `slug = 'srec-central'`).
- **Reference Catalog:** `samples/fixtures/audit_fixtures.json` (30 books catalog, 5 scenarios).
- **Legacy Sample:** `legacy/data/books_database_sample.xlsx` and `legacy/data/shelf_map.json`.

## 8. Tests and quality

- `BookServiceTest` (8 unit tests): **VERIFIED** (`Tests run: 8, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-06 via `.\mvnw.cmd clean test "-Dtest=BookServiceTest,BookImportExportServiceTest"`).
- `BookImportExportServiceTest` (4 unit tests): **VERIFIED** (`Tests run: 4, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-06 after aligning `commons-io` to `2.20.0`).
- `SchemaValidationTest`: **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- `BookControllerIntegrationTest`: **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- Characterization fixtures (`samples/fixtures/audit_fixtures.json`):
  - `SCENARIO_1_PERFECT_SHELF_AUDIT` — Documented from legacy behavior
  - `SCENARIO_2_SHELF_AUDIT_WITH_MISPLACED_AND_MISSING` — Documented from legacy behavior
  - `SCENARIO_3_UNCATALOGED_BARCODE` — **PENDING DECISION** (Section 13 Q2: `misplaced` vs `unknown`)
  - `SCENARIO_4_DUPLICATE_SCAN_IDEMPOTENCY` — **PENDING DECISION** (Section 13 Q3: ignore repeats in session vs re-evaluate if shelf changes)
  - `SCENARIO_5_NO_TARGET_SHELF_WHOLE_LIBRARY` — **PENDING DECISION** (Section 13 Q1 & Q5: free-form whole-library mode vs shelf-required mode)
- Coverage & performance: **not measured**.

## 9. Resilience scenarios

| Scenario | Implemented | Tested | Result |
|:---|:---|:---|:---|
| Vision service down | PLANNED (Phase 4) | — | — |
| Camera disconnected | Partial (backoff in Flask) | NOT TESTED | — |
| Core down | PLANNED (Phase 4) | — | — |
| Core slow | PLANNED (Phase 4) | — | — |
| Duplicate event delivery | Unique `event_id` in V5 (`IMPLEMENTED BUT NOT VERIFIED`) | NOT TESTED | — |
| Database down | PLANNED (Phase 4) | — | — |
| Bad Excel import | Backup snapshot ref in V6 (`IMPLEMENTED BUT NOT VERIFIED`) | Unit test mocked (`undo` untested in unit suite; integration test pending Docker) | — |

## 10. Security checklist

| Item | Status | Notes |
|:---|:---|:---|
| No secrets in tracked files | VERIFIED | `.env.local` & `.env` gitignored; `.env.example` & `frontend/.env.example` hold placeholders only; `git ls-files` clean |
| Passwords hashed | PLANNED | Handled in Phase 6 |
| Demo credentials in code | VERIFIED | Hardcoded `admin123` eliminated |
| Open-in-view disabled | VERIFIED | Explicitly set `spring.jpa.open-in-view: false` in `application.yml` |
| CORS restricted | PLANNED | Phase 1 / Phase 6 Spring Security config |

## 11. Known issues, shortcuts and risks

1. **Docker Unavailable in Sandbox:** `SchemaValidationTest`, `BookControllerIntegrationTest`, `docker compose up -d`, `/actuator/health`, and `/swagger-ui.html` are all **IMPLEMENTED BUT NOT VERIFIED** until Nishanth runs them in host PowerShell with Docker Desktop running.
2. **Testcontainers 2.x Deprecation Warning:** `SchemaValidationTest.java` and `BookControllerIntegrationTest.java` still import `org.testcontainers.containers.MySQLContainer<?>` (deprecated in Testcontainers 2.x bundled with Boot 4.1.2; relocated to `org.testcontainers.mysql.MySQLContainer`). Kept minimal during verification round; should be updated before adding more integration tests.
3. **Import File Validation & Export Sanitization Gaps (`BookImportExportService`):**
   - No explicit `spring.servlet.multipart.max-file-size` configured in `application.yml` and no explicit file size or extension allowlist check in `BookImportExportService.parseFile()` (anything not ending in `.csv` passes straight to `WorkbookFactory.create`).
   - `.xls`/`.xlsx`/`.csv` exports do not neutralize leading formula characters (`=`, `+`, `-`, `@`) against spreadsheet formula injection.
   - `BACKUP_DIR` (`data/backups`) uses relative local disk storage, and `undoImportJob` skips restoring an overwritten book if it was subsequently deleted.
4. **IDE Background Bytecode Compilation Clash:** The IDE Java language server can emit class version 65 (Java 21) `.class` files into `core-platform/target/`. Running `.\mvnw.cmd test` without `clean` can trigger `UnsupportedClassVersionError` on JDK 17 (`max class file version 61.0`); always run `.\mvnw.cmd clean test`.
5. **Inherited `JpaRepository` Methods Lack Automatic Tenant Filter:** Custom methods in `BookRepository`, `ShelfRepository`, `ImportJobRepository`, and `BookSpecifications` all filter by `tenantId`, but raw `JpaRepository` methods (`findAll()`, `findById()`, `deleteAll()`) do not enforce `tenant_id` automatically.
6. **Firebase Web API Key in Git History:** Nishanth must restrict the key in Google Cloud Console.

## 12. Decisions (ADRs)

1. `docs/adr/0001-spring-boot-core-python-vision.md` — Decoupled Spring Boot Core Platform and Python Vision Service.
2. `docs/adr/0002-mysql.md` — Relational persistence with MySQL 8.x and Flyway schema migrations.

## 13. Open questions for Nishanth

1. **No target shelf selected (`build_status()` behavior):**
   - In `legacy/backend/app.py:274-292`, when `target_shelf` is `None`/empty, every scanned cataloged book goes to `available` (`line 280`) and **can never be classified as `misplaced`**, even if physically on another shelf. Every unscanned cataloged book across the whole library is marked `safely_issued` or `missing` (`lines 288-292`).
   - **Question:** Should Core keep this legacy whole-library fallback when `targetShelf == null`, or require `targetShelf` on every audit session? *(Dependent fixture: `SCENARIO_5_NO_TARGET_SHELF_WHOLE_LIBRARY` — **PENDING DECISION**)*
2. **Unknown barcode classification (`AMBIGUOUS` between `build_status()` and `vision_worker()`):**
   - `build_status()` (`legacy/backend/app.py:294-303`) adds uncataloged barcodes to `misplaced` (`"name": "Unknown Book"`, `"shelf": "Unknown"`, `"found_on_shelf": target_shelf or "Unknown"`), whereas `vision_worker()` (`legacy/backend/app.py:356-364`) sets `status = "unknown"` in `scan_records` and the `new_scan` WebSocket event.
   - **Question:** In Core, should uncataloged barcodes be stored/classified under `MISPLACED` (as in `/status` and `.docx` reports) or as a distinct `UNKNOWN` enum value? *(Dependent fixture: `SCENARIO_3_UNCATALOGED_BARCODE` — **PENDING DECISION**)*
3. **Duplicate scans of the same barcode in one session:**
   - `legacy/backend/app.py:86,341-344` keeps `scanned_books = set()` and skips any barcode already in `scanned_books` (`if barcode_data not in scanned_books:`). Thus once scanned, a book is never re-evaluated during that session until `/reset_session`.
   - **Question:** When `vision-service` sends a new `scan_event` (distinct `event_id`) for a barcode already scanned in the same `audit_session`, should Core ignore it (legacy parity) or re-evaluate if `detected_shelf` changed? *(Dependent fixture: `SCENARIO_4_DUPLICATE_SCAN_IDEMPOTENCY` — **PENDING DECISION**)*
4. **Confirm `"safely_issued"` rule:**
   - `legacy/backend/app.py:281-292` classifies a registered book as `safely_issued` **only when** it is NOT scanned (`else:` on line 281), is in scope (`target_shelf` is unset OR `book_shelf == target_shelf`), and `book_status.strip().lower() == 'issued'`. If an `'Issued'` book IS physically scanned on a shelf, `lines 274-280` classify it as `available` or `misplaced` instead.
   - **Question:** Please confirm this exact rule for Prompt 1.6 tests.
5. **Audit session scope (`AMBIGUOUS` / Global Mutable State):**
   - `legacy/backend/app.py:85-90,452-463,702-710` uses global mutable `target_shelf = None` and `scanned_books = set()`, with no department-level audit filter and no automatic session reset when `POST /api/target_shelf` changes shelves.
   - **Question:** In Core (`audit_sessions`), is a session strictly bound to one immutable `target_shelf` (or optional `null` for whole-library), and never per-department? *(Dependent fixture: `SCENARIO_5_NO_TARGET_SHELF_WHOLE_LIBRARY` — **PENDING DECISION**)*

## 14. Verification log

| Date | Command run | Result summary |
|:---|:---|:---|
| 2026-12-06 | `.\mvnw.cmd clean compile` | FAILED initially: missing Testcontainers 2.x versions (`pom.xml` had Boot 3 artifactIds). Fixed in `ebd9b1a`; re-run passed (`BUILD SUCCESS`, 39 source files compiled, release 17) |
| 2026-12-06 | `.\mvnw.cmd clean test "-Dtest=BookServiceTest,BookImportExportServiceTest"` | FAILED initially: `@AutoConfigureMockMvc` Boot 3 package in `BookControllerIntegrationTest` (fixed in `d087546`) and `NoClassDefFoundError: UnsynchronizedBufferedReader` due to `commons-io` 2.16.1 vs 2.20.0 conflict (fixed in `16496af`). Re-run passed: `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0` (`BookImportExportServiceTest`: 4/4, `BookServiceTest`: 8/8, `BUILD SUCCESS`) |
| 2026-12-06 | `git ls-files \| Select-String "env\|xlsx\|json"` | VERIFIED clean: only `.env.example`, `frontend/.env.example`, `package*.json`, sample xlsx/json fixtures |
| 2026-12-06 | `git grep -n -i "admin123"` | VERIFIED clean: no credentials in code (only status-doc note mention) |
| 2026-11-08 | `git tag -a phase-0-verified` | Tagged and pushed to origin (`b2c0a17`) |
| 2026-11-08 | `docker compose up -d` | FAILED: Docker Desktop daemon stopped on host (`NOT VERIFIED`) |
| 2026-11-08 | `.\mvnw.cmd test -Dtest=SchemaValidationTest` | `NOT VERIFIED` (pending host Docker startup by Nishanth) |

## Changelog (newest first)

- 2026-12-06 | Verification & Cleanup | Fixed Boot 4 test starters (`testcontainers-junit-jupiter`, `testcontainers-mysql`, `spring-boot-starter-webmvc-test`) in `ebd9b1a`, updated `@AutoConfigureMockMvc` Boot 4 package in `d087546`, aligned `commons-io` to `2.20.0` in `16496af`, verified `BookServiceTest` (8/8) & `BookImportExportServiceTest` (4/4), aligned Phase 1 task numbering (`1.4` NOT STARTED, `1.5` IMPLEMENTED BUT NOT VERIFIED), and documented exact-quote Open Questions in `PROJECT_STATUS.md`.
- 2026-11-21 | Prompt 1.5 (logged previously as 1.4): Import/Export with Apache POI & Commons CSV: Implemented `BookImportExportService`, `ShelfRepository`, `ImportJobRepository`, endpoints in `BookController`, and tests.
- 2026-11-14 | Prompt 1.3: Inventory Module & Book REST Endpoints: Implemented `BookController`, `BookService`, `BookRepository`, `TenantContext`, DTOs, `BookMapper`, `BookSpecifications`, `GlobalExceptionHandler`, and tests.
- 2026-11-10 | Docs sync: Updated `core-platform/README.md` on `librobot2.0`, and clarified database/report formats in root `README.md` on `main` per Nishanth's request.
- 2026-11-08 | Prompt 1.2: Core Flyway Migrations & JPA Entities: Created Flyway migrations V2 through V6, JPA entity model, and `SchemaValidationTest.java`.
- 2026-11-08 | Quick fix: Upgraded to Spring Boot 4.1.2 with dedicated `spring-boot-starter-flyway` and Testcontainers starters.
- 2026-11-08 | Prompt 1.1 Corrections: Upgraded to Spring Boot 4.x, Java 17 baseline, documented merge commit c903bd9, and established honest verification reporting.
