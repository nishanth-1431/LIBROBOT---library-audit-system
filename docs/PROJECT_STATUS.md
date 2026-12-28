# Libro-Bot — Project Status (end to end)
Last updated: 2026-12-28 12:31 IST
Current branch: librobot2.0
Last prompt completed: Phase 1 Complete (Tasks 1.1–1.9 coded, hardened, and documented; 41/41 unit tests VERIFIED)
Next prompt to run: Host Docker verification (`.\mvnw.cmd clean test`, 60 tests total) before tagging `phase-1-verified` / deciding on Phase 2

## 1. Overall progress

- [x] **Phase 0: Preparation** — VERIFIED
  - [x] Create monorepo skeleton (`core-platform/`, `vision-service/`, `landing/`, `legacy/backend/`, `legacy/data/`) — VERIFIED
  - [x] Write ADRs (`docs/adr/0001-spring-boot-core-python-vision.md` and `docs/adr/0002-mysql.md`) — VERIFIED
  - [x] Read legacy `app.py` fully, produce `docs/legacy-behaviour.md` — VERIFIED
  - [x] Capture ~30 sample books and edge-case test fixtures in `samples/fixtures/audit_fixtures.json` — VERIFIED
  - [x] Remove hard-coded demo credentials from tracked files; `git grep` clean — VERIFIED
  - [x] Fix `Start_Libro_Bot.bat` and `setup.bat` to reference `legacy/backend/` — VERIFIED
- [x] **Phase 1: Spring Boot core, parity without vision** — IMPLEMENTED BUT NOT VERIFIED *(all 9 tasks coded, 41/41 unit tests VERIFIED; 19 Testcontainers integration tests pending host Docker run)*
  - [x] 1.1 Generate project (WebMVC, Validation, Data JPA, MySQL 8, Flyway, Actuator, OpenAPI) — IMPLEMENTED BUT NOT VERIFIED (compile VERIFIED; runtime `/actuator/health` and Swagger UI pending host MySQL)
  - [x] 1.2 Flyway migrations for core tables (`books`, `shelves`, `audit_sessions`, `scan_events`, `import_jobs`) & JPA entities — IMPLEMENTED BUT NOT VERIFIED (Testcontainers run pending host Docker)
  - [x] 1.3 Inventory module: Book CRUD, bulk delete, search/pagination, RFC 7807 problem details — IMPLEMENTED BUT NOT VERIFIED (`BookServiceTest` 8/8 VERIFIED; `BookControllerIntegrationTest` 10 tests pending host Docker)
  - [x] 1.4 Shelves (`GET/PUT /api/v1/shelves` department-to-shelf map) — IMPLEMENTED BUT NOT VERIFIED (`ShelfServiceTest` 3/3 VERIFIED; `ShelfControllerIntegrationTest` 2 tests pending host Docker)
  - [x] 1.5 Import/export with Apache POI & Commons CSV: auto-matching, deduplication, backup, undo — IMPLEMENTED BUT NOT VERIFIED (`BookImportExportServiceTest` 6/6 VERIFIED; integration tests pending host Docker)
  - [x] 1.6 Audit classification service (tests first from `docs/legacy-behaviour.md` & `samples/fixtures/audit_fixtures.json`) — VERIFIED (`ClassificationServiceTest` 10/10 passing, pure Java, ADR 0003 D1–D4)
  - [x] 1.7 Audit module: audit sessions and scan-event ingestion — IMPLEMENTED BUT NOT VERIFIED (`AuditServiceTest` 10/10 VERIFIED; `AuditControllerIntegrationTest` 5 tests pending host Docker)
  - [x] 1.8 Reports module: Word audit report (`.docx`) matching legacy structure — IMPLEMENTED BUT NOT VERIFIED (`WordReportGeneratorTest` 2/2 VERIFIED; `ReportAndStatsIntegrationTest` 1 test pending host Docker)
  - [x] 1.9 Stats endpoint for Overview page, Problem Details polish, OpenAPI docs — IMPLEMENTED BUT NOT VERIFIED (`StatsServiceTest` 2/2 VERIFIED; `docs/api-contract.md` added; E2E test pending host Docker)
- [ ] **Phase 2: Python vision service** — PLANNED *(Decision pending after clean Phase 1 showcase)*
- [ ] **Phase 3: Frontend migration and integration** — PLANNED *(Decision pending after clean Phase 1 showcase)*
- [ ] **Phase 4: Hardening and the "kill test"** — PLANNED *(MVP cut line; decision pending after clean Phase 1 showcase)*
- [ ] **Phase 5: Circulation and vision fallbacks** — PLANNED
- [ ] **Phase 6: Authentication and roles** — PLANNED
- [ ] **Phase 7: Multi-tenancy** — PLANNED
- [ ] **Phase 8: SaaS layer** — PLANNED
- [ ] **Phase 9: Production readiness** — PLANNED

## 2. Git state

- Working branch: `librobot2.0` (`cf3254f` prior to this status commit), pushed to origin: pending status commit push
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
  - `common`: `TenantContext` (`default-tenant`), `OpenApiConfig`, `GlobalExceptionHandler` (RFC 7807 `ProblemDetail` for 400/404/409/413/500), `ResourceNotFoundException`, `DuplicateResourceException`
  - `iam`: `Tenant` (`tenants`)
  - `inventory`: `Book`, `BookStatus`, `Shelf`, `ImportJob`, `ImportJobStatus`, `BookRepository`, `ShelfRepository`, `ImportJobRepository`, `BookSpecifications`, `BookMapper`, `BookService`, `BookImportExportService`, `BookController`, `ShelfService`, `ShelfController`, DTO records in `com.librobot.inventory.dto`
  - `audit`: `AuditSession`, `AuditSessionStatus`, `ScanEvent`, `AuditClassification` (includes `UNKNOWN`), `ClassificationService` (pure Java domain logic), `CatalogBook`, `ClassificationResult`, `MisplacedBookItem`, `AuditConfig`, `AuditSessionRepository`, `ScanEventRepository`, `ScanEventPersistenceService`, `AuditService`, `AuditSessionController`, `ScanEventController`, DTO records in `com.librobot.audit.dto`
  - `reports`: `WordReportGenerator` (pure Apache POI XWPF generator), `ReportService`, `ReportController`, `StatsService`, `StatsController`, `OverviewStatsResponse`
  - `circulation`, `billing`, `realtime`: package skeletons (`package-info.java`)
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
  - `POST /api/v1/audit-sessions` — Create audit session (`targetShelf` fixed at creation)
  - `GET /api/v1/audit-sessions/{id}` — Get audit session details
  - `POST /api/v1/audit-sessions/{id}/reset` — Reset active session (deletes scan events)
  - `POST /api/v1/audit-sessions/{id}/close` — Close session (`CLOSED`, rejects future scans)
  - `GET /api/v1/audit-sessions/{id}/summary` — Full classified audit summary
  - `GET /api/v1/audit-sessions/{id}/found` — List found (available) books
  - `GET /api/v1/audit-sessions/{id}/missing` — List missing books
  - `GET /api/v1/audit-sessions/{id}/misplaced` — List misplaced books (including unknown barcodes per D2)
  - `POST /api/v1/internal/scan-events` — Idempotent scan-event ingestion (`202 Accepted`; schema at `docs/scan-event.schema.json`; unauthenticated until Phase 7)
  - `GET /api/v1/shelves` — Department-to-shelf map and shelves in use
  - `PUT /api/v1/shelves` — Atomically replace department-to-shelf map
  - `GET /api/v1/audit-sessions/{id}/report.docx` — Download formatted Word audit report
  - `GET /api/v1/stats/overview` — Overview KPIs, department/shelf distributions, and critical flags
  - `GET /actuator/health`, `GET /swagger-ui.html`, `GET /api-docs` (Spring Boot Actuator / Springdoc; full contract in `docs/api-contract.md`)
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
- **Reference Catalog:** `samples/fixtures/audit_fixtures.json` (30 fake books across 3 departments and 3 shelves: `C1`, `F1`, `E1`; 9 characterization scenarios).
- **Legacy Sample:** `legacy/data/books_database_sample.xlsx` and `legacy/data/shelf_map.json`.

## 8. Tests and quality

- `AuditServiceTest` (10 unit tests): **VERIFIED** (`Tests run: 10, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `ClassificationServiceTest` (10 characterization & D4 dynamic tests): **VERIFIED** (`Tests run: 10, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `BookServiceTest` (8 unit tests): **VERIFIED** (`Tests run: 8, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `BookImportExportServiceTest` (6 unit tests, including invalid file-type/empty rejection and CSV formula neutralization): **VERIFIED** (`Tests run: 6, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `ShelfServiceTest` (3 unit tests): **VERIFIED** (`Tests run: 3, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `StatsServiceTest` (2 unit tests): **VERIFIED** (`Tests run: 2, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- `WordReportGeneratorTest` (2 unit tests, parsing `.docx` back via POI): **VERIFIED** (`Tests run: 2, Failures: 0, Errors: 0, Skipped: 0` on 2026-12-28).
- Combined non-Docker unit suite: **41/41 VERIFIED** (`BUILD SUCCESS`).
- `SchemaValidationTest` (1 integration test): **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- `BookControllerIntegrationTest` (10 integration tests): **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- `ShelfControllerIntegrationTest` (2 integration tests): **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- `AuditControllerIntegrationTest` (5 integration tests): **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- `ReportAndStatsIntegrationTest` (1 full Phase 1 E2E integration test): **IMPLEMENTED BUT NOT VERIFIED** (requires host Docker).
- Full Maven suite total: **60 tests** (`41` unit VERIFIED + `19` Docker integration NOT VERIFIED).
- Characterization fixtures (`samples/fixtures/audit_fixtures.json`): All 9 scenarios (`SCENARIO_1` through `SCENARIO_9`) approved under ADR 0003 D1–D4 and **VERIFIED** against `ClassificationService`.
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
| Internal scan-event auth | **UNAUTHENTICATED** (known issue) | `/api/v1/internal/scan-events` has no auth yet; `X-Agent-Key` scheduled for Phase 7 |

## 11. Known issues, shortcuts and risks

1. **Docker Unavailable in Sandbox:** All 5 Testcontainers suites (`19` tests total: `SchemaValidationTest` 1, `BookControllerIntegrationTest` 10, `ShelfControllerIntegrationTest` 2, `AuditControllerIntegrationTest` 5, `ReportAndStatsIntegrationTest` 1), `docker compose up -d`, `/actuator/health`, and `/swagger-ui.html` are **IMPLEMENTED BUT NOT VERIFIED** until Nishanth runs them in host PowerShell with Docker Desktop running.
2. **Unauthenticated Internal Endpoint:** `POST /api/v1/internal/scan-events` has **no authentication yet**. Per-tenant `X-Agent-Key` API keys are planned for Phase 7 (`edge_agents`).
3. **Import Backup Storage (`BookImportExportService`):** Explicit 10MB upload limit, `.xlsx`/`.xls`/`.csv` allowlist, CSV formula neutralization, and deleted-book restoration on undo are now implemented (`3693bab`), but `BACKUP_DIR` (`data/backups`) still uses relative local disk storage (move to DB blob or object storage before cloud deployment).
4. **IDE Background Bytecode Compilation Clash:** The IDE Java language server can emit class version 65 (Java 21) `.class` files into `core-platform/target/`. Running `.\mvnw.cmd test` without `clean` can trigger `UnsupportedClassVersionError` on JDK 17 (`max class file version 61.0`); always run `.\mvnw.cmd clean test`.
5. **Inherited `JpaRepository` Methods Lack Automatic Tenant Filter:** Custom methods in `BookRepository`, `ShelfRepository`, `ImportJobRepository`, and `BookSpecifications` all filter by `tenantId`, but raw `JpaRepository` methods (`findAll()`, `findById()`, `deleteAll()`) do not enforce `tenant_id` automatically.
6. **Firebase Web API Key in Git History:** Nishanth must restrict the key in Google Cloud Console.
7. **Future Product Idea (Post-Parity):** A book marked `"Issued"` in DB yet physically scanned on a shelf currently classifies as `AVAILABLE` (matching legacy `build_status()` parity). In a later version (Phase 5+), surface this as a dedicated `"status mismatch"` / unreturned-checkin alert.

## 12. Decisions (ADRs)

1. `docs/adr/0001-spring-boot-core-python-vision.md` — Decoupled Spring Boot Core Platform and Python Vision Service.
2. `docs/adr/0002-mysql.md` — Relational persistence with MySQL 8.x and Flyway schema migrations.
3. `docs/adr/0003-audit-rules.md` — Audit classification rules & session scope (D1: legacy whole-library fallback when `target_shelf == null`; D2: `UNKNOWN` on `ScanEvent`, `"misplaced"` in summary/report lists; D3: first-scan-wins in session + unique `eventId`; D4: fixed session `target_shelf`, dynamically recomputed lists).

## 13. Open questions for Nishanth

None currently blocking Phase 1 (D1–D4 approved by Nishanth on 2026-12-06 and recorded in `docs/adr/0003-audit-rules.md`; reorder `1.6 -> 1.7 -> 1.4` approved; scope prioritized on a clean, fully tested Phase 1 before deciding on Phases 2–4).

## 14. Verification log

| Date | Command run | Result summary |
|:---|:---|:---|
| 2026-12-28 | `.\mvnw.cmd clean test "-Dtest=ShelfServiceTest,WordReportGeneratorTest,StatsServiceTest,AuditServiceTest,ClassificationServiceTest,BookServiceTest,BookImportExportServiceTest"` | VERIFIED: `Tests run: 41, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (all 69 main files and 12 test files compiled cleanly; 19 Testcontainers tests pending host Docker) |
| 2026-12-28 | `.\mvnw.cmd clean test-compile` (after `267e50a`) | VERIFIED: `BUILD SUCCESS`, zero deprecation warnings on Testcontainers tests |
| 2026-12-28 | `.\mvnw.cmd clean test "-Dtest=AuditServiceTest,ClassificationServiceTest,BookServiceTest,BookImportExportServiceTest"` | VERIFIED: `Tests run: 32, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` (integration tests compiled cleanly; runtime pending host Docker) |
| 2026-12-06 | `python tools/legacy-check/legacy_check.py` | VERIFIED: All 9 fixture scenarios (`SCENARIO_1`–`SCENARIO_9`) returned `MATCH` for both `legacy vs fixture` and `legacy vs Java` (`ClassificationService`) |
| 2026-12-06 | `.\mvnw.cmd clean test "-Dtest=BookServiceTest,BookImportExportServiceTest,ClassificationServiceTest"` | VERIFIED: `Tests run: 22, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` |
| 2026-12-06 | `.\mvnw.cmd clean test "-Dtest=ClassificationServiceTest"` (Step A, before impl) | FAILED as expected (TDD Red): `cannot find symbol: class ClassificationService, CatalogBook` |
| 2026-12-06 | `.\mvnw.cmd clean test "-Dtest=ClassificationServiceTest"` (Step C, after impl) | VERIFIED: `Tests run: 10, Failures: 0, Errors: 0, Skipped: 0`, `BUILD SUCCESS` |
| 2026-12-06 | `.\mvnw.cmd clean compile` | FAILED initially (`pom.xml` Testcontainers 2.x artifactIds). Fixed in `ebd9b1a`; re-run passed (`BUILD SUCCESS`) |
| 2026-12-06 | `.\mvnw.cmd clean test "-Dtest=BookServiceTest,BookImportExportServiceTest"` | FAILED initially: `@AutoConfigureMockMvc` Boot 3 package in `BookControllerIntegrationTest` (fixed in `d087546`) and `NoClassDefFoundError: UnsynchronizedBufferedReader` due to `commons-io` 2.16.1 vs 2.20.0 conflict (fixed in `16496af`). Re-run passed: `Tests run: 12, Failures: 0, Errors: 0, Skipped: 0` (`BookImportExportServiceTest`: 4/4, `BookServiceTest`: 8/8, `BUILD SUCCESS`) |
| 2026-12-06 | `git ls-files \| Select-String "env\|xlsx\|json"` | VERIFIED clean: only `.env.example`, `frontend/.env.example`, `package*.json`, sample xlsx/json fixtures |
| 2026-12-06 | `git grep -n -i "admin123"` | VERIFIED clean: no credentials in code (only status-doc note mention) |
| 2026-11-08 | `git tag -a phase-0-verified` | Tagged and pushed to origin (`b2c0a17`) |
| 2026-11-08 | `docker compose up -d` | FAILED: Docker Desktop daemon stopped on host (`NOT VERIFIED`) |
| 2026-11-08 | `.\mvnw.cmd test -Dtest=SchemaValidationTest` | `NOT VERIFIED` (pending host Docker startup by Nishanth) |

## Changelog (newest first)

- 2026-12-28 | Phase 1 Complete (Tasks 1.4, 1.8, 1.9 + Hardening): Implemented `GET/PUT /api/v1/shelves` (`328ee16`), `WordReportGenerator` + `GET /api/v1/audit-sessions/{id}/report.docx` (`2577f6a`), `GET /api/v1/stats/overview` + `OpenApiConfig` (`aad8345`), import validation / CSV formula escaping / extended RFC 7807 handlers (`3693bab`), and `docs/api-contract.md` + `ReportAndStatsIntegrationTest` (`cf3254f`). All 41 non-Docker unit tests pass (`BUILD SUCCESS`); 19 Docker integration tests await host run.
- 2026-12-28 | Prompt 1.7: Audit Sessions & Scan-Event Ingestion: Switched integration tests to Testcontainers 2.x `org.testcontainers.mysql.MySQLContainer` (`267e50a`), documented reset/close rules in ADR 0003 and added `docs/scan-event.schema.json` (`4070955`), added audit repositories/DTOs/`AuditConfig`/`IllegalStateException` 409 handler (`47b8d10`), implemented `ScanEventPersistenceService`, `AuditService`, `AuditSessionController`, and `ScanEventController` (`f20df34`), added `AuditServiceTest` (10/10 verified) and `AuditControllerIntegrationTest` (5 Docker tests, pending host run) (`e539d05`).
- 2026-12-06 | Legacy Differential Check: Added `tools/legacy-check/legacy_check.py` (verbatim `build_status()` from `legacy/backend/app.py:259-311`) and `JavaClassificationRunner.java`, verified `MATCH | MATCH` across all 9 scenarios (`legacy vs fixture` and `legacy vs Java`), and noted the post-parity `"status mismatch"` idea.
- 2026-12-06 | Prompt 1.6: Audit Classification Service (TDD & ADR 0003): Recorded decisions D1–D4 in `docs/adr/0003-audit-rules.md`, expanded `samples/fixtures/audit_fixtures.json` to 30 fake books across 3 shelves and 9 scenarios, wrote failing JUnit 5 characterization tests (`ClassificationServiceTest`) first, implemented pure framework-free `ClassificationService` (`CatalogBook`, `ClassificationResult`, `MisplacedBookItem`, `AuditClassification.UNKNOWN`), and verified 10/10 passing.
- 2026-12-06 | Verification & Cleanup | Fixed Boot 4 test starters (`testcontainers-junit-jupiter`, `testcontainers-mysql`, `spring-boot-starter-webmvc-test`) in `ebd9b1a`, updated `@AutoConfigureMockMvc` Boot 4 package in `d087546`, aligned `commons-io` to `2.20.0` in `16496af`, verified `BookServiceTest` (8/8) & `BookImportExportServiceTest` (4/4), aligned Phase 1 task numbering (`1.4` NOT STARTED, `1.5` IMPLEMENTED BUT NOT VERIFIED), and documented exact-quote Open Questions in `PROJECT_STATUS.md`.
- 2026-11-21 | Prompt 1.5 (logged previously as 1.4): Import/Export with Apache POI & Commons CSV: Implemented `BookImportExportService`, `ShelfRepository`, `ImportJobRepository`, endpoints in `BookController`, and tests.
- 2026-11-14 | Prompt 1.3: Inventory Module & Book REST Endpoints: Implemented `BookController`, `BookService`, `BookRepository`, `TenantContext`, DTOs, `BookMapper`, `BookSpecifications`, `GlobalExceptionHandler`, and tests.
- 2026-11-10 | Docs sync: Updated `core-platform/README.md` on `librobot2.0`, and clarified database/report formats in root `README.md` on `main` per Nishanth's request.
- 2026-11-08 | Prompt 1.2: Core Flyway Migrations & JPA Entities: Created Flyway migrations V2 through V6, JPA entity model, and `SchemaValidationTest.java`.
- 2026-11-08 | Quick fix: Upgraded to Spring Boot 4.1.2 with dedicated `spring-boot-starter-flyway` and Testcontainers starters.
- 2026-11-08 | Prompt 1.1 Corrections: Upgraded to Spring Boot 4.x, Java 17 baseline, documented merge commit c903bd9, and established honest verification reporting.
