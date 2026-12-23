# Tasks

## 1. Customer persistence

- [x] 1.1 Implement the customer entity, repository, and Liquibase table/rollback for **Customers can be registered**, **Customers can be retrieved by identifier**, and **Customer profiles can be updated**; verify the migration and persistence mapping against PostgreSQL for all profile fields, optional/non-unique contacts, `ACTIVE`/`INACTIVE` constraint/default, UTC timestamps, and the `@Version` column.

## 2. Customer service and REST API

- [x] 2.1 Implement request/response DTOs and service behavior for **Customers can be registered**, **Customers can be retrieved by identifier**, and **Customer profiles can be updated**; add unit tests for required names, optional middle name/address/contact fields, email validation, length boundaries, ACTIVE default with no registration status input, status changes only through update, immutable IDs/creation time, updated timestamps, and shared contact values.
- [x] 2.2 Implement the REST contract and expected error mappings for **Customers can be registered**, **Customers can be retrieved by identifier**, and **Customer profiles can be updated**; add API tests for 201/200 responses, Location, returned timestamps/version, invalid input/status, rejection of any registration status with 400, and unknown IDs.
- [x] 2.3 Add an API test for a version already stale when the service loads the customer; verify `409 Conflict` and that no profile fields, status, or timestamps are changed.
- [x] 2.4 Add a PostgreSQL-backed concurrent-update test where another transaction commits after the customer is loaded; verify JPA `@Version` causes the losing API request to return `409 Conflict` and preserves the winner's data.

## 3. Customer JSP interface and integrated completion

- [x] 3.1 Implement customer registration, details, and edit JSP flows for **Customer JSP screens support basic profile tasks** using the shared service; add MVC tests for middle name/address/status rendering, no status control on registration, ACTIVE creation default, update-only status changes, server-managed timestamps, successful form submission/redirect, validation feedback, and stale-version conflict feedback.
- [x] 3.2 Run the full Maven verification against PostgreSQL and review the customer feature diff against all four requirements; confirm Liquibase/Hibernate consistency and REST/JSP scenarios, run `git diff --check`, and update `docs/PROGRESS.md` with only the implementation and test results actually observed.

## Workflow follow-up

- Run `$openspec-verify-change` together with `$minicbs-verify` after implementation and report passed, failed, partially verified, and unverified requirements with evidence.
- Archive this change only after review and explicit developer approval.
