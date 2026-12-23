# Tasks

## 1. Local environment and PostgreSQL guide

- [x] 1.1 Document prerequisites and safe local environment setup for **Local environment and database setup is documented**; verify the software list, Maven wrapper version, `.env.example` keys, `.env` ignore rule, and application environment requirements against the repository without copying or printing local credentials.
- [x] 1.2 Document PostgreSQL Compose startup, health checks, named-volume persistence, and the separate `DB_PORT`/`DB_URL` settings for **Local environment and database setup is documented**; verify `docker compose --env-file .env config -q` succeeds and confirm the documented health command reflects the actual Compose status.

## 2. Application lifecycle and endpoints

- [x] 2.1 Add Windows PowerShell instructions for loading `.env` values into the Spring Boot process, starting with the Maven wrapper, and stopping the foreground process for **Application lifecycle and endpoint behavior is documented**; verify the documented start/stop sequence with PostgreSQL healthy and ensure no credential value appears in documentation or command output.
- [x] 2.2 Document `GET /` and `GET /health`, including the process-only health limitation, for **Application lifecycle and endpoint behavior is documented**; run the documented app startup and endpoint checks, then run `.\mvnw.cmd -q test` with PostgreSQL ready and record only the results actually observed.

## 3. JSP, references, and consistency review

- [x] 3.1 Explain the `home` view resolution, JSP location under `WEB-INF`, and the externally deployed WAR evidence for **JSP rendering and external Tomcat compatibility is documented**; cross-check the routing/configuration against source and identify Tomcat 10.1 with Java 17 only as previously recorded verification.
- [x] 3.2 Correct `HELP.md` Spring Boot links and inaccurate Maven parent override text, retain useful references, and rename the completed checklist heading in `docs/PROGRESS.md`; verify links match Spring Boot 3.5.10 and the progress checklist items/status remain unchanged.
- [x] 3.3 Review the complete documentation diff against all three requirements; verify `git diff --check` passes, only the requested documentation files changed, no credential values are present, and historical verification is not described as rerun.
