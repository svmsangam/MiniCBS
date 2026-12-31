# Tasks

## 1. Persist operational attempt records

- [ ] 1.1 Add a Liquibase changeset for `transaction_attempts` with an independent generated ID, operation type, `REJECTED`/`FAILED` outcome, stable reason code, occurrence time, required correlation ID, check constraints, and a non-unique correlation lookup index; verify its schema, constraints, index, and rollback with PostgreSQL-backed migration tests. (Spec: **Keep failed attempts separate from committed financial state**; **Retain minimal searchable attempt context**; Design: separate operational attempt table.)
- [ ] 1.2 Add the attempt entity, enums, repository, and independent attempt-recording service with `REQUIRES_NEW`; verify persistence, required metadata, non-unique correlation lookup, and absence of account, amount, key, payload, and financial transaction relationships in repository tests. (Spec: **Keep failed attempts separate from committed financial state**; **Retain minimal searchable attempt context**; Design: independent Spring bean.)

## 2. Establish correlation context for financial service operations

- [ ] 2.1 Preserve the HTTP filter correlation ID and scope a generated UUID in MDC for direct synchronous financial write-service calls when no ID exists; restore or clear context on normal and exceptional exits, verified with focused correlation-context tests. (Spec: **Retain minimal searchable attempt context**; Design: service-boundary correlation context.)
- [ ] 2.2 Verify attempt records and diagnostic logs use the same correlation ID for HTTP calls and direct service invocations, and that caller-supplied HTTP correlation IDs remain tracing metadata only. (Spec: **Retain minimal searchable attempt context**; Design: service-boundary correlation context.)

## 3. Record expected rejections and technical failures

- [ ] 3.1 Integrate attempt recording for deposit, withdrawal, transfer, and reversal failures across the complete service boundary: record validation failures that occur before `TransactionTemplate` execution independently, and record failures raised inside the financial transaction only after rollback. Map `TransactionValidationException` to `REJECTED`/`VALIDATION_FAILED`, `AccountNotFoundException` to `REJECTED`/`ACCOUNT_NOT_FOUND`, `TransactionNotFoundException` to `REJECTED`/`TRANSACTION_NOT_FOUND`, `TransactionConflictException` to `REJECTED`/`BUSINESS_CONFLICT`, and unexpected technical exceptions to `FAILED`/`TECHNICAL_FAILURE`, without parsing exception messages; verify persisted outcomes and unchanged original responses. (Spec: **Record failed financial operation attempts**; Design: final outcome classification and independent persistence.)
- [ ] 3.2 Verify business rejections and technical failures leave account balances, `financial_transactions`, ledger entries, successful idempotency behavior, and audit events unchanged; verify failed attempts have independent IDs, no ledger parent, and no account or amount data. (Spec: **Keep failed attempts separate from committed financial state**; **Record failed financial operation attempts**.)
- [ ] 3.3 Verify request parsing and DTO-validation failures that never reach the service create no attempt, and equivalent successful idempotent replays and successful financial operations create no failed-attempt record. (Spec: **Record failed financial operation attempts**; **Keep failed attempts separate from committed financial state**.)

## 4. Verify recording failure behavior and document completion

- [ ] 4.1 Verify attempt-store persistence failures after both an expected business rejection (including service validation before `TransactionTemplate`) and an unexpected technical failure (after financial rollback) preserve and rethrow the original exception in each case, leave all financial and audit state unchanged, and emit a safe ERROR diagnostic with the correlation ID. (Spec: **Preserve the original operation outcome if attempt recording fails**.)
- [ ] 4.2 Run the focused and full relevant test suites, review the migration and failure boundaries, and update `docs/PROGRESS.md` with implementation details, actual verification results, unresolved issues, and the next Phase 4 task; verify the documented status matches executed evidence. (Spec: all requirements; Project progress documentation.)
