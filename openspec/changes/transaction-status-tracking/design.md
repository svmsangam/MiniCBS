# Design

## Context

See [proposal.md](proposal.md) for motivation and scope. The financial service currently uses `TransactionTemplate` for deposit, withdrawal, transfer, and reversal posting. A failed operation rolls back its financial transaction, ledger entries, and account changes. `financial_transactions` is constrained to `COMPLETED`, its ID is the parent identity for ledger entries, and its idempotency key is globally unique. Audit writes use the same business transaction through `AuditService` with mandatory propagation.

`CorrelationIdFilter` establishes synchronous HTTP correlation context in MDC and clears it after the request. Direct calls to the public financial service do not currently guarantee that context. Logback includes the `correlationId` MDC value.

## Goals / Non-Goals

**Goals:**
- Persist final rejected or technically failed outcomes for synchronous financial write operations.
- Keep attempt identity and persistence separate from the committed transaction, ledger, idempotency, and audit models.
- Make the correlation ID available and searchable for both HTTP and direct synchronous service invocations.
- Keep the current HTTP response and financial rollback behavior when recording a failed attempt fails.

**Non-Goals:**
- Adding transaction lifecycle states such as `PENDING` to `FinancialTransaction`.
- Recording requests rejected before they reach the financial service.
- Adding failed-attempt search APIs, JSP screens, dashboards, or authorization.
- Capturing account identifiers, amounts, idempotency keys, raw request content, or exception text in attempt records.

## Decisions

### Use a separate operational attempt table

Add a Liquibase changeset for `transaction_attempts`, with an independent generated numeric primary key, operation type, outcome, stable reason code, occurrence timestamp, and required correlation ID. Add check constraints for supported operation types and outcome values, plus a non-unique index on `correlation_id` for later investigation queries. Do not add account foreign keys or a foreign key to `financial_transactions`.

The separate table avoids making a failed operation look posted, avoids satisfying the `ledger_entries.transaction_id` relationship with a non-financial record, and avoids reserving an idempotency key. A failed attempt has its own server-generated identity. Its correlation ID can group multiple attempts if a caller reuses a correlation value.

An alternative was to add `FAILED` to `financial_transactions`. That was rejected because its current meaning is a committed financial operation, the table is a ledger parent, and its unique idempotency key controls successful replay. Another alternative was to place failures in `audit_events`; that was rejected because audit events record successful business mutations and must remain transactionally atomic with those mutations.

### Model final outcomes as `REJECTED` and `FAILED`

Use `REJECTED` for expected service-level validation, missing-resource, and business-conflict exceptions. Use `FAILED` for unexpected technical exceptions. The initial stable reason-code mapping is based only on exception type and known business conditions: `TransactionValidationException` maps to `VALIDATION_FAILED`; `AccountNotFoundException` maps to `ACCOUNT_NOT_FOUND`; `TransactionNotFoundException` maps to `TRANSACTION_NOT_FOUND`; `TransactionConflictException` maps to the generic `BUSINESS_CONFLICT`; and any other unexpected technical exception maps to `TECHNICAL_FAILURE`. Do not parse exception messages to classify reasons. Keep the generic codes where a more specific condition cannot be established reliably from a typed exception or explicit business condition.

Cover deposit, withdrawal, transfer, and reversal service operations. Service-level validation can fail before `TransactionTemplate` begins, for example while validating the amount or idempotency key or detecting identical transfer accounts. Record those failures independently because no financial transaction is active. Failures raised during the financial operation must be recorded only after `TransactionTemplate` has rolled its transaction back. In both cases, the attempt insert uses its independent transaction. Exclude read-only retrieval methods and requests stopped before service invocation. A successful idempotent replay is not an attempt failure.

This distinction gives operators a useful business-versus-technical filter without persisting exception payloads. It also reflects the current synchronous service behavior: operations either return successfully or throw; no durable intermediate state is needed.

### Persist after financial rollback in an independent Spring bean

Add a small attempt-recording service in the operations area. Its write method uses `Propagation.REQUIRES_NEW` and inserts through a repository. `FinancialTransactionService` invokes it only after the `TransactionTemplate` call has thrown and its financial transaction has rolled back, then rethrows the original exception. Keep the recorder in a separate Spring bean so proxy-based transaction propagation applies.

The financial posting template remains responsible for account locks, balance updates, financial transaction rows, ledger entries, and successful audit events. A failed attempt insert therefore cannot accidentally commit a partial financial operation, and its independent commit is not undone by the failed posting transaction.

### Use only minimum metadata and existing error responses

Persist operation type, outcome, stable reason code, timestamp, correlation ID, and attempt ID. Do not include account IDs (including for reversal), amount, client idempotency key, raw payload, or exception text. Keep current endpoint status codes and response bodies; the correlation ID response header already gives HTTP callers the lookup value. No attempt lookup endpoint is part of this change.

### Establish correlation context at the service boundary when absent

Establish correlation context at the outer boundary of each synchronous financial write-service operation, before service-level validation or transaction execution. HTTP requests continue using the ID installed by `CorrelationIdFilter`. For a direct invocation with no current ID, create a UUID and install it before validation; use the same ID in diagnostic logs and any failed-attempt record. Preserve an existing context without replacing or clearing it. Clear a generated context in a `finally` path on every return or exception exit, including validation failures before `TransactionTemplate` execution.

This keeps correlation propagation local to the existing synchronous modular monolith. Thread-local MDC is not propagated to asynchronous work; asynchronous execution is outside this feature.

### Keep recording failure from masking the original operation result

If the independent attempt insert fails, do not replace an expected rejection or unexpected financial exception with the recorder exception. This applies both to an expected service-level validation failure before `TransactionTemplate` execution and to an unexpected technical failure after the financial transaction has rolled back. Emit an ERROR diagnostic for the failed recording with safe operation context and correlation ID, then rethrow the original exception in either case. A failed attempt may consequently be absent while the attempt store is unavailable; the diagnostic log makes this limitation visible. Successful transaction and audit behavior are not affected.

## Risks / Trade-offs

- **Attempt storage can be unavailable after a financial rollback** → preserve the existing client response and financial invariants, log the attempt-recording failure at ERROR with correlation context, and document that durable capture cannot be guaranteed during a storage outage.
- **A caller can reuse or deliberately choose a correlation ID** → treat it only as tracing metadata, keep lookup non-unique, and do not use it for identity or access control.
- **Stable reason codes require maintenance as validation rules change** → centralize the mapping in the transaction-attempt recording boundary and test each supported expected rejection class.
- **Direct service context cleanup could leak between calls if mishandled** → scope fallback MDC installation with `try/finally` and preserve/restore any preexisting value; test normal and exceptional exits.
- **Separate transaction writes add a second database transaction on failure paths** → limit the extra write to failed financial mutations and leave successful posting paths unchanged.

## Migration Plan

1. Add a forward Liquibase changeset creating `transaction_attempts`, constraints, and the correlation lookup index. Include a rollback that drops the index and table.
2. Deploy the migration before application code that maps the new table; retain all existing financial and audit tables and constraints.
3. On application rollback, remove the attempt entity/service use before rolling back the new changeset. No existing financial data needs conversion, and attempt rows do not reference or modify financial rows.

## Open Questions

None. Search presentation and retention policy can be decided by the later Failed Transaction Investigation feature without changing this persistence contract.
