# Design

## Context

See `proposal.md` for motivation and `specs/local-development-guide/spec.md` for documentation requirements. The implementation changes documentation only. Current source of truth includes `compose.yaml`, `.env.example`, `.gitignore`, `application.yaml`, `pom.xml`, the two operation controllers, `ServletInitializer`, and the JSP under `src/main/webapp/WEB-INF/jsp/`. The progress log contains the recorded embedded and external deployment verification; that record is historical evidence, not a verification run for this change.

## Goals / Non-Goals

**Goals:**
- Give new developers one ordered, copyable Windows PowerShell path from prerequisites through local browser checks.
- Explain which facts come from Docker Compose, which variables must reach a separately launched Spring Boot process, and what each endpoint or JSP configuration actually does.
- Keep documentation claims aligned with current files and clearly label previously recorded verification.

**Non-Goals:**
- Change application behavior, source code, Maven dependencies, Spring configuration, Docker configuration, database schema, or test code.
- Add Bash scripts, a Dockerized application service, production deployment guidance, or additional endpoint functionality.
- Remove `HELP.md` or claim previously documented tests/deployment were rerun.

## Decisions

1. **Use one canonical guide at `docs/LOCAL_DEVELOPMENT.md`.** Put complete setup and operating steps there. Keep `HELP.md` as the existing general reference page, correct its Spring Boot links to the project's 3.5.10 line, remove the inaccurate Maven parent override section, and point readers to the new guide. An alternative was to place all onboarding in `HELP.md`; a dedicated guide keeps generated/general references separate from MiniCBS-specific steps.

2. **Use configuration and source as the authority for current behavior.** Document JDK 17 and the Maven wrapper's Maven 3.10.2 distribution; `.env.example` as a template whose password must be replaced locally; PostgreSQL Compose service health and named-volume behavior; and the independent `DB_PORT` and `DB_URL` values. Explain that Compose reads `.env` for interpolation but a direct Spring Boot launch needs variables set in its process environment. Include PowerShell instructions without embedding any real credential.

3. **Describe routes and JSP flow from their actual implementation.** Document that `/` maps to the `home` logical view, resolved with `/WEB-INF/jsp/` and `.jsp` to `home.jsp`, and that `/health` returns a constant process-level status without checking PostgreSQL. Do not describe unimplemented business endpoints or dependency-aware readiness.

4. **Bound external-container claims to existing evidence.** State that `docs/PROGRESS.md` records a successful WAR/JSP check on Apache Tomcat 10.1 with Java 17. Do not expand this into a general compatibility matrix or say that the check was rerun. An alternative was to perform another deployment test, but that would be outside this documentation-only planning scope.

5. **Make the completed checklist heading explicit.** Rename `Remaining Tasks` to a completed Phase 1 checklist heading without changing its checked items or phase status.

## Risks / Trade-offs

- [Risk] A copied `.env.example` still contains a password placeholder and Compose may accept it as a non-empty value. -> The guide must explicitly require replacing it with a local development value before startup and must never reproduce the local `.env` contents.
- [Risk] A developer changes `DB_PORT` but leaves `DB_URL` at port 5432. -> Explain that the app's URL is independent and both values must agree when using a non-default host port.
- [Risk] Historical verification could be mistaken for a result obtained while writing the guide. -> Label those results as previously recorded in `docs/PROGRESS.md`; report any new command or test checks separately with their actual results.
- [Trade-off] PowerShell-specific steps prioritize the explicitly requested Windows onboarding path. -> Do not imply Bash startup/shutdown scripts exist; other platforms can use the Maven wrapper with equivalent exported environment variables.

## Migration Plan

No application or database migration is needed. Add the guide and update the two named Markdown files, then review every command and claim against the current configuration and source. If the documentation review finds an unsupported claim, revise the documentation before approval; rollback is limited to reverting these documentation edits.
