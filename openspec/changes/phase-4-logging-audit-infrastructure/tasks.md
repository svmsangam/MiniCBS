# Tasks

## 1. Request correlation and diagnostic logging

- [x] 1.1 Add synchronous HTTP correlation handling for validated or generated `X-Correlation-ID` values, response propagation, and MDC cleanup in guaranteed cleanup logic; verify accepted, absent, and malformed headers plus normal and exceptional requests on a reused thread with MockMvc/filter tests. (application-diagnostics: HTTP requests have a validated correlation identifier; Diagnostic logs carry isolated request context)
- [x] 1.2 Apply the agreed DEBUG/INFO/WARN/ERROR policy and safe operation context across important customer, account, financial, and exception paths; verify correlation presence, expected rejections are not logged as unexpected errors, successful summaries occur only after commit, and unexpected exceptions are logged once with useful details. (application-diagnostics: Diagnostic logs use consistent levels and safe operation context)

## 2. Persistent audit event foundation

- [x] 2.1 Add the Liquibase audit table, entity, and insert/read persistence support for event type, entity type/reference, occurrence time, optional actor, and optional correlation ID; verify PostgreSQL migration and Hibernate validation, and verify stored records omit business payloads and have no application update/delete path. (audit-trail: Audit events retain minimal identifying context and are append-only)
- [x] 2.2 Add the transaction-bound audit service and verify it requires an existing transaction, propagates persistence failures, and captures available correlation context without treating it as actor identity. (audit-trail: Audit events retain minimal identifying context and are append-only; Audit persistence is atomic with the business mutation)

## 3. Customer and account audit integration

- [x] 3.1 Record `CUSTOMER_REGISTERED` and `CUSTOMER_UPDATED` in the customer service transaction; verify profile-only and status-only updates both produce exactly `CUSTOMER_UPDATED`, and audit persistence failure rolls back registration or update with PostgreSQL integration tests. (audit-trail: Audit supported successful business mutations; Audit persistence is atomic with the business mutation)
- [x] 3.2 Record `ACCOUNT_CREATED` and `ACCOUNT_STATUS_UPDATED` in the account service transaction; verify successful account creation/status changes produce one matching event and audit persistence failure rolls back account and ledger-account mapping changes. (audit-trail: Audit supported successful business mutations; Audit persistence is atomic with the business mutation)

## 4. Financial audit integration and change verification

- [ ] 4.1 Record `DEPOSIT_COMPLETED`, `WITHDRAWAL_COMPLETED`, `TRANSFER_COMPLETED`, and `TRANSACTION_REVERSED` within the existing financial transaction boundary; verify successful operations produce one matching event, idempotent replays produce none, and audit failures leave balances, financial transactions, ledger entries, and audit rows unchanged. (audit-trail: Audit supported successful business mutations; Audit persistence is atomic with the business mutation)
- [ ] 4.2 Run `mvnw.cmd -q verify` against the isolated PostgreSQL test database and `openspec validate --all --strict`; update `docs/PROGRESS.md` with implemented scope, actual verification results, unresolved issues, and the next recommended task.

