# Local Development Guide Specification

## Purpose

Gives new MiniCBS developers a single, accurate guide for configuring, starting, understanding, and locally verifying the existing application. The guide distinguishes configured behavior from historical verification evidence.

## Requirements

### Requirement: Local environment and database setup is documented
The repository SHALL provide a local development guide that identifies required software and explains safe `.env` setup, PostgreSQL Compose startup, readiness checks, persistence, and the difference between Compose interpolation and Spring Boot process environment variables.

#### Scenario: Developer prepares a local checkout
- **WHEN** a developer follows the guide before first startup
- **THEN** the guide explains how to copy `.env.example`, replace its password placeholder locally, keep credentials uncommitted, and provide required variables to the separately launched application process

#### Scenario: Developer starts PostgreSQL
- **WHEN** a developer starts the database using the documented Compose procedure
- **THEN** the guide identifies the PostgreSQL service, explains how to observe its health, and describes the named-volume persistence and the data-removing option

#### Scenario: Developer encounters a PostgreSQL startup failure
- **WHEN** PostgreSQL fails to start or does not become healthy
- **THEN** the guide directs the developer to check the required local `DB_PASSWORD`, wait for the service health check, and inspect the PostgreSQL service logs

### Requirement: Application lifecycle and endpoint behavior is documented
The guide SHALL describe the supported Windows PowerShell Maven-wrapper startup and shutdown steps and the observable behavior and limits of `GET /` and `GET /health`.

#### Scenario: Developer starts and stops MiniCBS
- **WHEN** a developer follows the application lifecycle instructions
- **THEN** the guide passes environment variables to the Spring Boot process, starts it with the Maven wrapper, and explains how to stop the foreground process

#### Scenario: Developer checks the endpoints
- **WHEN** a developer requests `GET /` and `GET /health`
- **THEN** the guide describes the home page and the `200` response containing `{"status":"UP"}`, and states that `/health` does not establish PostgreSQL or dependency readiness

### Requirement: JSP rendering and external Tomcat compatibility is documented
The guide SHALL explain how the home controller's logical view name resolves to the JSP under `WEB-INF` and accurately bound external WAR compatibility claims to recorded verification.

#### Scenario: Developer traces home page rendering
- **WHEN** a developer follows the request from `GET /` to its rendered page
- **THEN** the guide explains the configured JSP prefix and suffix, the location under `WEB-INF`, and the role of the controller's logical view name

#### Scenario: Developer reads external deployment compatibility
- **WHEN** the guide describes external WAR deployment
- **THEN** it identifies Apache Tomcat 10.1 on Java 17 as previously recorded verification and does not imply a broader tested version range or that the verification was rerun for this documentation change
