# Proposal

## Why

MiniCBS has no customer domain model, persistence, or customer-facing behavior yet, while Phase 2 calls for customer registration, retrieval, and updates. A bounded customer-management slice establishes the first business module using the existing modular-monolith stack and gives later account work a stable customer foundation.

## What Changes

- Add customer registration, retrieval by identifier, and updates for basic identity, address, contact details, and `ACTIVE`/`INACTIVE` status through REST endpoints and simple JSP screens that share one service layer.
- Persist profiles with Spring Data JPA and Liquibase, including created/updated timestamps and optimistic concurrency control; validate requests and return meaningful HTTP outcomes for invalid, missing, or stale updates.
- Add focused unit and integration tests for service rules, persistence, API behavior, concurrency conflicts, and JSP request flow.

### Out of scope

- Account creation or customer-account relationships; handle those in a separate Phase 2 change.
- KYC verification, date of birth, identity-document data, customer deletion, customer search/listing, authentication, authorization, and audit-history implementation. Address is an ordinary optional profile field, not verified KYC evidence.
- Deposits, withdrawals, transfers, ledger behavior, and production deployment or banking compliance.
- New dependencies or changes to the Java 17 / Spring Boot 3.5.10 versions.

## Assumptions and Risks

- Proposed fields: required given and family names; optional middle name, free-text address, email, and phone; a generated immutable identifier; status; and server-managed `createdAt`/`updatedAt` timestamps. The address is limited to 500 characters in this slice; it is not a structured or verified address record.
- Email and phone remain non-unique. Customers may share or change contact details, so these are not reliable identifiers; the generated customer ID is the stable key. No duplicate-detection policy is introduced.
- Registration always assigns `ACTIVE` server-side and rejects a client-supplied `status` field with `400 Bad Request`. Status may be changed between `ACTIVE` and `INACTIVE` only through customer updates. `createdAt` is immutable and `updatedAt` changes on successful profile updates.
- Optimistic locking is appropriate for profile updates: expose a version token and require the expected token on update. If the token is already stale when the service loads the customer, return `409 Conflict`; if another transaction updates after load, JPA `@Version` detects the conflict at flush/commit and the API also returns `409 Conflict`. This prevents silent last-write-wins data loss with little infrastructure cost.
- The current application has no authentication or authorization layer. Screens and endpoints are local educational functionality for synthetic data only; this change does not make the application safe for real customer information or public deployment.
- The Liquibase master changelog is currently empty, so the feature needs a first business-table migration. Existing validation, JPA, Liquibase, Spring MVC, and JSP/JSTL dependencies appear sufficient; no added dependency is proposed.
- The listed field limits, request contracts, status behavior, and error details are specified in the capability delta and design for review.

## Capabilities

### New Capabilities

- `customer-management`: Register, retrieve, and update basic customer identity, address, contact information, and status through REST and JSP interfaces.

### Modified Capabilities

None.

## Impact

- Application: customer entity, DTOs, repository, service, MVC/REST controllers, JSP pages, concurrency and validation handling, and focused tests.
- Database: Liquibase changeset for the PostgreSQL customer table, status, timestamps, and optimistic-lock version.
- Existing exception handling may need targeted validation, not-found, and stale-update mappings; preserve generic handling for unexpected failures.
- No Maven dependency, Java version, Spring Boot version, or runtime configuration changes are planned.
