# Local development

This guide describes the existing MiniCBS local setup. It is intended for development only; it does not describe a production banking deployment.

## Prerequisites

- Git to clone the repository.
- JDK 17. Confirm it with `java -version`.
- Docker Desktop or Docker Engine with the Docker Compose plugin. The project does not pin a minimum Docker version; confirm the `docker compose` command is available with `docker compose version`.
- Windows PowerShell for the commands below.
- A web browser for the home page.

The repository includes the Maven wrapper, configured to download Maven 3.10.2. A separate global Maven installation is not required. The first wrapper run may need network access to download Maven and dependencies; Docker may need to download the PostgreSQL image if it is not already present.

## Create local environment settings

From the repository root, create your local Compose environment file:

```powershell
Copy-Item .env.example .env
```

Open `.env` and replace the `DB_PASSWORD` placeholder with a password used only for local development before starting PostgreSQL. Keep `.env` local: it is excluded by `.gitignore`. Do not commit it, copy its password into documentation, or use the example placeholder as a real credential. `.env.example` is a template and contains no usable credential.

| Variable | Purpose |
|---|---|
| `DB_NAME` | PostgreSQL database name; Compose defaults to `minicbs`. |
| `DB_USERNAME` | PostgreSQL user; Compose defaults to `minicbs`. |
| `DB_PASSWORD` | Required PostgreSQL password. Set a local-only value in `.env`. |
| `DB_PORT` | Host port published for PostgreSQL; defaults to `5432`. |
| `DB_URL` | JDBC URL Spring Boot uses; the example points to `localhost:5432/minicbs`. |

Compose reads `.env` for variable interpolation when run from the repository root. That does not export those values into a separately launched Spring Boot process; see [Run MiniCBS](#run-minicbs).

## Start PostgreSQL

From the repository root, start the database service:

```powershell
docker compose up -d postgres
docker compose ps
```

The Compose service is named `postgres` and runs `postgres:17-alpine`. Wait until `docker compose ps` reports it as `healthy` before starting MiniCBS. Its health check runs `pg_isready` every five seconds, with a three-second timeout and up to ten retries. If startup fails, inspect the service log with `docker compose logs --tail 50 postgres`.

Compose publishes the container's port 5432 on the host port in `DB_PORT`. Spring Boot uses `DB_URL` independently; if you change `DB_PORT`, update the port in `DB_URL` to match. The application is not a Compose service and is started separately in the next section.

PostgreSQL data is stored in the named volume `minicbs-postgres-data`. `docker compose down` removes the container but keeps that volume. `docker compose down --volumes` also removes the volume and its database data; use that only when you intend to discard the local database.

## Run MiniCBS

Docker Compose does not pass its `.env` interpolation values into a separately launched Spring Boot process. In the same PowerShell window opened at the repository root, load the local key/value entries into that shell's process environment without printing them:

```powershell
Get-Content .env | ForEach-Object {
    if ($_ -match '^\s*([^#\s][^=]*)=(.*)$') {
        [Environment]::SetEnvironmentVariable($Matches[1].Trim(), $Matches[2], 'Process')
    }
}
```

Then start the application with the included Maven wrapper:

```powershell
.\mvnw.cmd -q spring-boot:run
```

Wait for Spring Boot to report that Tomcat started. By default, the app listens on port 8080. Keep this terminal open while using the app. Press `Ctrl+C` in that terminal to stop the foreground Spring Boot process; this does not stop PostgreSQL. To stop PostgreSQL separately while keeping its named data volume, run `docker compose stop postgres` from the repository root.

## Check the local endpoints

With MiniCBS running, open these URLs in a browser:

- Home page: <http://localhost:8080/>
- Health response: <http://localhost:8080/health>

The home route returns the MiniCBS JSP page. The health route returns HTTP 200 with `{"status":"UP"}`. `HealthController` returns this fixed process-level status; it does not query PostgreSQL or verify dependency readiness. Check the database separately with `docker compose ps`.

The same requests can be checked from PowerShell:

```powershell
Invoke-WebRequest -Uri http://localhost:8080/ -UseBasicParsing | Select-Object StatusCode
Invoke-WebRequest -Uri http://localhost:8080/health -UseBasicParsing | Select-Object StatusCode, Content
```

With PostgreSQL healthy and `.env` values loaded into the current PowerShell process as shown above, run the context test with:

```powershell
.\mvnw.cmd -q test
```

## How the home page is rendered

A browser request to `GET /` is handled by `HomeController.home()`, which returns the logical view name `home`. Spring MVC's JSP view resolver combines that name with the configured prefix `/WEB-INF/jsp/` and suffix `.jsp`, selecting `src/main/webapp/WEB-INF/jsp/home.jsp`. The JSP lives under `WEB-INF`, so clients cannot request the JSP file directly; they reach it through the controller and view resolution. The rendered response is sent back through the Spring MVC request handling flow.

The project is packaged as a WAR. Its Maven configuration includes embedded Tomcat's JSP compiler (`tomcat-embed-jasper`) and JSTL, and marks `spring-boot-starter-tomcat` as `provided` for WAR deployment. `ServletInitializer` supports startup by a servlet container. The Phase 1 progress record documents a previous packaged-WAR deployment to Apache Tomcat 10.1 on Java 17, where `GET /` rendered the JSP. That is historical verification recorded in `docs/PROGRESS.md`; this documentation change does not rerun or extend that compatibility check.