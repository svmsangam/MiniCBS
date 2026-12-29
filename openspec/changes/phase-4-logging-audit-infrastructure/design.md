# Design

## Context

See `proposal.md` for motivation and scope, and the `application-diagnostics` and `audit-trail` specs for observable behavior. Customer and account mutations use Spring `@Transactional`; deposits, withdrawals, transfers, and reversals use `TransactionTemplate`. REST and JSP controllers call the same services. The existing `ApiExceptionHandler` logs unexpected exceptions once, while expected domain exceptions are mapped to client responses without logging. Liquibase owns schema changes, Hibernate validates the resulting schema, and the application currently has no authentication or request correlation context.

## Goals / Non-Goals

**Goals:**

- Provide request-scoped correlation for synchronous HTTP work and include it in diagnostic logs and audit rows.
- Persist one compact audit event for each supported successful mutation in the same database transaction as that mutation.
- Keep successful-operation logs accurate when a transaction or audit insert fails.
- Reuse the existing Spring logging, transaction, persistence, and migration infrastructure.

**Non-Goals:**

- Asynchronous logging or audit delivery, external log aggregation, authentication, authorization, or actor attribution derived from request headers.
- Audit search APIs, UI, retention administration, failed-operation records, or later Phase 4 operations features.
- Database permissions or triggers to enforce audit immutability against privileged direct SQL; append-only behavior is an application contract.

## Decisions

### Request correlation and MDC

Add a servlet request filter before MVC dispatch. For a missing `X-Correlation-ID`, it generates a UUID. For a supplied value, it accepts only 1–128 ASCII letters, digits, periods, underscores, or hyphens; an invalid value gets a fresh generated response ID and a `400` response without invoking a business controller. The filter sets `X-Correlation-ID` on every response.

The filter places the chosen value under one documented MDC key before dispatch and removes that key in a `finally` block. It overwrites any stale value at request start. No asynchronous propagation mechanism is needed for the current synchronous servlet flow. The header is untrusted tracing metadata only; it never supplies actor identity or participates in access decisions.

### Diagnostic logging policy

Keep SLF4J/Logback and use a small shared operation-logging helper only where it removes duplicated conventions. `DEBUG` carries detailed troubleshooting state, `INFO` summarizes significant successful customer/account/financial mutations, `WARN` is reserved for expected rejections or recoverable conditions that are operationally useful to record, and `ERROR` is for unexpected technical failures. Expected validation and domain conflicts must not be reported as system errors. Log operation name, safe entity/transaction references, outcome, and correlation ID; do not log credentials, request bodies, customer contact data, full account numbers, idempotency keys, or unnecessary amounts.

Emit success summaries only after commit. Customer and account services register a Spring transaction synchronization and log from `afterCommit`; financial operations can register against their existing `TransactionTemplate` transaction. An idempotent replay does not register a new committed-operation summary. Unexpected exceptions continue to be logged once at the existing centralized exception boundary with the throwable; service layers propagate them without duplicate error logs. Expected domain exceptions remain handled by the existing typed exception mappings and are logged at `WARN` or lower only when useful.

### Audit event model and event coverage

Add one `audit_events` table and a small audit component in the existing modular monolith. Store a generated event ID, event type, entity type, numeric entity reference, occurrence timestamp, nullable actor reference, and nullable correlation ID. Supported entity types are customer, account, and financial transaction. Keep the row compact: do not store request bodies, profile values, account numbers, balances, or transaction amounts. The transaction record and ledger already hold financial details.

Use the existing taxonomy without adding operations: `CUSTOMER_REGISTERED`, `CUSTOMER_UPDATED`, `ACCOUNT_CREATED`, `ACCOUNT_STATUS_UPDATED`, `DEPOSIT_COMPLETED`, `WITHDRAWAL_COMPLETED`, `TRANSFER_COMPLETED`, and `TRANSACTION_REVERSED`. `CUSTOMER_UPDATED` covers profile and status changes made by the existing customer update operation. Reads, rejected/failed attempts, and idempotent replays do not insert audit rows.

The audit component exposes an insert operation with transaction propagation set to mandatory. Customer/account service transactions and the financial `TransactionTemplate` therefore own the audit insert; the audit component cannot silently create an independent transaction. Do not expose update/delete operations through the application repository/service. No foreign key is used for the polymorphic entity reference, so audit history remains meaningful if entity lifecycle rules change later. Avoid query indexes until a supported audit query has a concrete access pattern.

### Transaction integration and failure behavior

Create the audit row after the business mutation has its stable entity ID but before the surrounding transaction completes. A write failure propagates and marks that same transaction for rollback. For financial operations, account balances, financial transaction, ledger entries, and audit event remain one atomic unit. The existing idempotency replay branch returns before the mutation and audit insertion path.

Do not persist rejected or failed attempts in a separate transaction. The existing global exception handler logs unexpected technical failures; expected business rejections keep their normal response mapping. Audit persistence failures are unexpected technical failures and follow the same centralized error logging and generic server response behavior.

### Database migration and API behavior

Add a Liquibase changeset after `003-create-financial-transaction-ledger.yaml` for the audit table, using `TIMESTAMP WITH TIME ZONE` for occurrence time, `BIGINT` for the current numeric entity reference, and bounded text columns for event type, entity type, optional actor reference, and correlation ID. Add only primary-key and validity constraints needed for the compact record; do not add triggers, partitioning, or database-enforced append-only machinery.

Business API routes and payloads do not change. HTTP responses add `X-Correlation-ID`; malformed supplied IDs return `400` before business processing. The additive migration is retained during application rollback so already committed audit history is not dropped. A failed migration is handled by Liquibase/PostgreSQL transaction rollback.

### Verification approach

Use existing JUnit 5, Spring Boot test, MockMvc, PostgreSQL integration, and test logging support. Cover generated/accepted/rejected correlation IDs, response propagation, MDC isolation on a reused thread for normal and exceptional requests, log level and duplicate-exception behavior, each event type and customer status coverage, no event for idempotent replay, and transaction rollback when audit persistence fails. Extend the existing PostgreSQL rollback style to assert financial balances, transaction rows, ledger entries, and audit rows remain unchanged on failure.

## Risks / Trade-offs

- **[Risk]** A caller can choose a valid correlation ID that collides with another request or is misleading to an operator. **Mitigation:** restrict its syntax and length, label it as tracing metadata, and never use it as identity or authorization evidence.
- **[Risk]** Logging before commit could report a successful operation that later rolls back. **Mitigation:** register success summaries for after-commit execution.
- **[Risk]** Audit writes add latency and make audit-table availability part of mutation availability. **Mitigation:** this is intentional for the agreed same-transaction reliability boundary; keep the row compact and write synchronously in the existing transaction.
- **[Risk]** Existing seeded data may affect full integration test assumptions. **Mitigation:** follow the project’s existing isolated PostgreSQL test-database verification procedure and preserve the development database.

## Migration Plan

1. Add and verify the Liquibase audit table migration against PostgreSQL.
2. Deploy application code that writes audit rows and applies the correlation/logging behavior; business mutations fail atomically if an audit insert cannot be committed.
3. For an application rollback, retain the additive table and its history; do not run a destructive rollback that drops audit records.

