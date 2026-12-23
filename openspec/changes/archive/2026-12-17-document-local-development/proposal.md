# Proposal

## Why

MiniCBS has the required local configuration in its files, but a new developer must piece together setup and startup steps from configuration and a progress log. The generated `HELP.md` also points to Spring Boot 4.0.10 and describes Maven POM overrides that are not present, so a concise guide and targeted corrections will make local onboarding more reliable.

## What Changes

- Add `docs/LOCAL_DEVELOPMENT.md` covering prerequisites, safe `.env` setup, PostgreSQL Compose lifecycle and persistence, direct Spring Boot environment handling, Windows PowerShell startup/shutdown, the available endpoints, JSP resolution, and the external Tomcat version previously recorded as verified.
- Correct outdated Spring Boot documentation links and remove or replace the inaccurate Maven parent override section in `HELP.md`; retain the file and its useful general references.
- Rename the completed Phase 1 checklist heading in `docs/PROGRESS.md` so it no longer reads like outstanding work.
- Keep the change documentation-only. Do not modify Java code, Maven dependencies, application/database configuration, or runtime behavior.

## Capabilities

### New Capabilities
- `local-development-guide`: Documents accurate local setup, startup, endpoint behavior, JSP rendering, and the scope of previously recorded external deployment verification for MiniCBS developers.

### Modified Capabilities
- None.

## Impact

- Documentation: `docs/LOCAL_DEVELOPMENT.md` (new), `HELP.md`, and `docs/PROGRESS.md`.
- OpenSpec: one documentation-focused capability spec for the guide's required content.
- No application code, API contract, dependency, database schema, or runtime configuration changes.
- No credentials will be copied into documentation. Previously recorded tests and Tomcat deployment results will be labeled as historical verification, not rerun results.
