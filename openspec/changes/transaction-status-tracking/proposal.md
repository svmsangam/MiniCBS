# Proposal

## Why

MiniCBS records successful financial operations as completed transactions, but rejected and technically failed operations leave no durable operational record. Operators can use application logs for immediate diagnosis, but need a stable record searchable by correlation ID to connect a failed service operation to its diagnostic context without treating it as a posted financial transaction.

## What Changes

- Add durable operational records for failed deposit, withdrawal, transfer, and reversal attempts that reach the financial transaction service.
- Give each failed attempt its own server-generated identity and record the operation, outcome classification, stable reason code, occurrence time, and correlation ID.
- Persist attempt records independently from the financial operation so account, transaction, ledger, and audit rollback behavior remains unchanged.
- Ensure service-level financial operation attempts have a correlation ID, including direct synchronous service invocations without an HTTP filter context.
- Keep failed attempts outside `financial_transactions`, ledger entries, successful-operation idempotency, and `audit_events`.
- Record expected rejections as `REJECTED` and unexpected technical errors as `FAILED`; do not add a `PENDING` state to the synchronous flow.
- Leave request parsing and DTO validation failures that do not reach the service in application logs only.
- Defer failed-attempt search APIs, JSP investigation screens, dashboard views, and authorization to the later Failed Transaction Investigation feature.

## Capabilities

### New Capabilities
- `transaction-status-tracking`: Durable, correlation-searchable records for failed synchronous financial operation attempts, separate from committed transactions and audit events.

### Modified Capabilities
- None.

## Impact

- A new Liquibase migration, JPA entity, repository, and small operations service for failed-attempt persistence.
- `FinancialTransactionService` will record expected and unexpected failed attempts after financial rollback while preserving the original operation response and exception behavior.
- Correlation context will be established for direct synchronous financial service calls when no request context exists, and cleared after the operation.
- Existing transaction endpoints, successful transaction responses, account history, ledger posting, idempotency behavior, and audit event behavior remain unchanged.
- No new dependency, investigation API/UI, authentication, authorization, or unrelated operational feature is introduced.
