# MiniCBS — Development Progress

## Project Status

- Project: Mini Core Banking System
- Current Phase: Phase 2 — Customer and Account Management
- Overall Status: Customer profile slice implemented and tested; OpenSpec verification and review are pending.
- Last Updated: 2026-12-21

## Phase Overview

| Phase | Description | Status |
|---|---|---|
| Phase 1 | Project Foundation | Complete |
| Phase 2 | Customer and Account Management | In Progress — customer profile slice implemented; account work not started |
| Phase 3 | Financial Transaction Engine | Not Started |
| Phase 4 | Banking Operations | Not Started |
| Phase 5 | Testing and Final Review | Not Started |

## Phase 1 — Project Foundation

### Project Initialization
- [x] Create IntelliJ Spring Boot project.
- [x] Configure Java 17.
- [x] Configure Maven.
- [x] Configure Spring Boot 3.5.10.
- [x] Configure WAR packaging.
- [x] Add Spring Web dependency.
- [x] Add Spring Data JPA dependency.
- [x] Add PostgreSQL driver.
- [x] Add Validation dependency.
- [x] Add Lombok.
- [x] Add JSP and JSTL dependencies.
- [x] Add Spring Boot testing dependency.

### Completed Foundation Checklist
- [x] Configure PostgreSQL database through Docker Compose.
- [x] Configure application properties using environment variables for credentials.
- [x] Verify Maven tests against PostgreSQL.
- [x] Verify application startup.
- [x] Establish initial packages as features required them (`operations`, `exception`).
- [x] Configure Liquibase database migrations.
- [x] Implement global API exception handling.
- [x] Implement health endpoint.
- [x] Verify packaged WAR deployment and JSP rendering in embedded and external Tomcat.

### Known Issues

- No outstanding Phase 1 verification issues. `.env` contains local development credentials and is excluded from Git; `.env.example` contains placeholders.
- `DB_PASSWORD` is loaded automatically by Docker Compose from `.env`. Spring Boot itself reads process environment variables, so set `DB_PASSWORD` in the shell or IDE run configuration when launching the app directly.
- `/health` reports application process health only; it is not a dependency-aware readiness probe.

### Phase 1 Implementation Details

- `compose.yaml` defines PostgreSQL 17 with a persistent named volume and readiness health check. `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, and `DB_PORT` are configurable through the environment; `DB_PASSWORD` is required by Compose.
- `application.yaml` reads `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` from the environment, defaults the URL and username for local development, enables Liquibase, and sets Hibernate schema handling to `validate`.
- Liquibase is configured through `db/changelog/db.changelog-master.yaml`. At Phase 1 completion it contained no feature changesets; the Phase 2 customer profile change now adds the first feature table.
- `/health` returns HTTP 200 with `{"status":"UP"}`. It reports application process health only; it is not a dependency-aware readiness probe.
- `ApiExceptionHandler` returns a generic RFC 9457-style problem response for unexpected REST exceptions and logs the exception server-side.
- No customer, account, transaction, or ledger functionality was added.

### Verification Results

- `docker compose --env-file .env config -q`: passed; Compose interpolated the local environment file without printing credential values.
- `.env` ignore check: passed; `.env.example` remains visible to Git.
- `docker compose up -d`: PostgreSQL started successfully using `.env` values.
- `mvnw.cmd -q verify`: passed on Java 17 with PostgreSQL 17; includes the context test and WAR packaging.
- Embedded Tomcat: `mvnw.cmd -q spring-boot:run` started successfully; `GET /` returned HTTP 200 and rendered the JSP content.
- External deployment: packaged WAR deployed to Apache Tomcat 10.1 on Java 17; `GET /` returned HTTP 200 and rendered the JSP content. The temporary Tomcat container was removed.
- `git diff --check`: passed with only Git line-ending notices for edited files.

## Phase 2 — Customer Profile Slice

Status: Implementation and task-level testing complete; independent OpenSpec verification and developer review are pending. Account management has not started.

### Implemented

- Added a customer profile entity and PostgreSQL Liquibase migration with optional middle name, free-text address, optional non-unique email/phone, `ACTIVE`/`INACTIVE` status, UTC timestamps, and JPA `@Version`.
- Added service, request/response DTOs, and REST endpoints: `POST /api/customers`, `GET /api/customers/{id}`, and `PUT /api/customers/{id}`. Registration assigns `ACTIVE`; a supplied registration `status` is rejected with 400. Status changes are supported through update.
- Added customer registration, details, and edit JSP pages under `WEB-INF/jsp/customers/`, using the same service as REST. Edit forms carry the version token and show conflict guidance.
- Normalized server-generated timestamps to PostgreSQL's microsecond storage precision so immediate responses match subsequent reads.

### Verification Results

- `mvnw.cmd -q verify` with local `.env` variables and PostgreSQL 17: passed. Surefire reports 24 tests, 0 failures, 0 errors, 0 skipped, across repository, service, REST, concurrency, JSP MVC, and application context tests. This run was executed during the customer profile implementation.
- Liquibase reported the customer changeset already applied; Hibernate initialized with `ddl-auto: validate` against PostgreSQL 17.10 during the full verification run.
- PostgreSQL-backed REST tests passed for registration and update responses, Location, timestamps/version, field and status validation, unknown IDs, stale-at-load conflict preservation, and an after-load concurrent update rejected by `@Version` with the winner's values preserved.
- Integration tests remove their generated customer records after each test; a PostgreSQL row-count check after the final suite confirmed the `customers` table was empty.
- JSP MVC tests passed for registration default/status control, profile details, status updates, validation feedback, redirects, and stale-version conflict feedback.
- Embedded Tomcat runtime check: `GET /customers/new` returned 200 and rendered the registration JSP; `/health` returned `UP`; a synthetic local profile was submitted through the form and the details and edit JSPs returned 200 with expected fields and controls. The temporary application process was stopped afterward.
- External Tomcat deployment of the customer pages was not tested in this slice. Phase 1's recorded external WAR verification covered the foundation home page only.
- `git diff --check`: passed; Git reported only line-ending normalization notices for edited text files. The final source diff was reviewed against the registration, retrieval, optimistic update, and JSP requirements.

### Scope Notes

- Customer endpoints and screens are unauthenticated educational functionality for synthetic local data. KYC, search/list, deletion, audit history, account relationships, and financial operations remain out of scope.
## Phase 2 — Customer and Account Management

### Account Management

Status: Complete; account persistence, service, REST, and JSP slices implemented and reviewed.

#### Implemented

- Added savings/current account types and ACTIVE/SUSPENDED lifecycle, mandatory customer relationship, immutable sequence-generated account number, zero `BigDecimal` balance, timestamps, and optimistic version.
- Added Liquibase account table and account-number sequence with customer foreign key, uniqueness, type/status and nonnegative-balance constraints, and rollback. Hibernate validates the migrated PostgreSQL schema.
- Added shared transactional account service and REST endpoints for account creation, retrieval, balance queries, and versioned activation/suspension. Account creation and reactivation require an ACTIVE customer under a customer-row lock.
- Added API validation that rejects client-supplied server-managed create fields and currency selection with HTTP 400. Account balances use one system-wide currency; multi-currency support remains out of scope.
- Added JSP account creation and details/status screens using the shared account service, with form validation and stale/customer-status conflict feedback. Added an account-opening link to the home page.

#### Verification Results

- `mvnw.cmd -q verify` with PostgreSQL 17: passed; 56 tests with 0 failures, 0 errors, 0 skipped. Liquibase applied the account migration and Hibernate initialized with `ddl-auto: validate`.
- Focused account suite, `.\mvnw.cmd -q '-Dtest=Account*Test' test`: passed, 25 tests with 0 failures, 0 errors, 0 skipped. Coverage includes REST status/Location and validation responses, both account types, unique account numbers, decimal balance scale, inactive and unknown customers, version conflicts, concurrent sequence allocation, and customer/account lifecycle locking.
- Focused JSP suite, `.\mvnw.cmd -q -Dtest=AccountPageControllerTest test`: passed, 7 tests with 0 failures, 0 errors, 0 skipped. Coverage includes form rendering and validation, valid account creation, inactive/unknown customer feedback, status changes, and stale/inactive-customer activation conflicts.
- Account migration, REST, JSP, customer-locking, optimistic concurrency, and existing customer behavior passed together in full verification.

## Phase 3 — Financial Transaction Engine

Status: Not Started.

## Phase 4 — Banking Operations

Status: Not Started.

## Phase 5 — Testing and Final Review

Status: Not Started.

## Technical Decisions

| Decision | Selected Approach |
|---|---|
| Architecture | Modular monolith |
| Backend | Spring Boot |
| Language | Java 17 |
| Build | Maven |
| Packaging | WAR |
| Database | PostgreSQL |
| Web interface | JSP / JSTL |
| Persistence | Spring Data JPA |
| Testing | JUnit 5 / Mockito |

## Development Notes

- Customer profile registration, retrieval, and update are implemented on the Phase 2 branch; account, transaction, and ledger modules remain unimplemented.
- Liquibase created the customer table through the Phase 2 changeset; Hibernate validates the migrated schema at startup.
- Foundation startup and health endpoint have been verified.
- All phases require explicit developer approval before proceeding.
