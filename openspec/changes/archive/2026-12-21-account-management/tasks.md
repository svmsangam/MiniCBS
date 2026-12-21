# Tasks

## 1. Account persistence and identity

- [x] 1.1 Add account type/status enums, account entity, customer association, and repository; verify entity metadata maps the required fields, immutable account identity, and optimistic version (account retrieval and lifecycle requirements).
- [x] 1.2 Add Liquibase account table and account-number sequence with foreign key, unique/check constraints, zero `NUMERIC(19,2)` balance, timestamps, and rollback; verify migration applies and Hibernate schema validation passes against PostgreSQL (account creation and balance requirements).
- [x] 1.3 Implement concurrent-safe account-number assignment and repository customer-lock lookup; verify concurrent account creation yields distinct numbers and inactive-customer changes serialize with creation (account creation requirement).

## 2. Account service and REST API

- [x] 2.1 Implement transactional account creation, retrieval, balance query, and versioned status update in a shared service; verify initial values, immutable fields, single-currency behavior, status transitions including rejection of activation for an inactive customer, unchanged balance, missing-resource behavior, and stale-version conflicts (account creation, retrieval, balance, currency, and lifecycle requirements).
- [x] 2.2 Add validated request/response DTOs and REST endpoints for create, details, balance, and status; verify HTTP status codes, Location header, validation problems, client-managed fields are rejected, and client-selected currency receives 400 (account creation, retrieval, balance, currency, and lifecycle requirements).
- [x] 2.3 Add PostgreSQL-backed service and REST tests for active/inactive/unknown customers, both account types, account-number uniqueness, single-currency enforcement, balance precision, invalid input, unknown IDs, activation/suspension including inactive-customer activation rejection, and concurrent stale updates; run the focused account test suite and record results in `docs/PROGRESS.md` (all REST-visible account requirements).Verify that concurrent account activation and customer deactivation serialize correctly: activation succeeds only if the customer remains ACTIVE at the point the activation transaction obtains the required lock; otherwise, activation returns 409 Conflict.

## 3. Account JSP interface

- [x] 3.1 Add account creation and details JSPs with form validation feedback, balance display, and status controls; verify pages render and valid forms use the shared account service (account JSP requirement).
- [x] 3.2 Add JSP MVC tests for successful creation, inactive/unknown customer feedback, validation errors, status changes, and stale-version conflict guidance; run focused MVC tests and record results in `docs/PROGRESS.md` (account JSP requirement).

## 4. Integration and review

- [x] 4.1 Run the full Maven verification suite with PostgreSQL and review migration, REST, JSP, and concurrency behavior together; record actual outcomes and remaining issues in `docs/PROGRESS.md` (all account-management requirements).
