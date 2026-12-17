# MiniCBS — Development Progress

## Project Status

- Project: Mini Core Banking System
- Current Phase: Phase 1 — Project Foundation
- Overall Status: Phase 1 complete.
- Last Updated: 2026-12-17

## Phase Overview

| Phase | Description | Status |
|---|---|---|
| Phase 1 | Project Foundation | Complete |
| Phase 2 | Customer and Account Management | Not Started |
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
- Liquibase is configured through `db/changelog/db.changelog-master.yaml`. The master changelog currently contains no changesets, so no banking schema was created in this phase.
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
## Phase 2 — Customer and Account Management

Status: Not Started.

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

- No business modules have been implemented yet.
- Liquibase created its database history table; no business tables or schema changesets have been created.
- Foundation startup and health endpoint have been verified.
- All phases require explicit developer approval before proceeding.
