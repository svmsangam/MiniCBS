# Proposal

## Why

MiniCBS currently has only limited diagnostic logging and no persistent record of successful business changes, making it harder to understand application behavior and trace committed operations. A foundational logging and audit capability will support operational troubleshooting while ensuring successful changes and their audit records remain transactionally consistent.

## What Changes

- Establish consistent application diagnostic logging conventions using the existing Spring Boot SLF4J/Logback infrastructure: `DEBUG` for detailed troubleshooting context, `INFO` for significant successful operations, `WARN` for operationally useful expected rejections or recoverable conditions, and `ERROR` for unexpected technical failures. Include safe operation context, avoid sensitive payloads, and log an unexpected exception with useful details once at the handling boundary rather than duplicating it across layers.
- Assign every incoming HTTP request a correlation ID. Accept a valid caller-provided `X-Correlation-ID`; generate a UUID when the header is absent; reject a malformed header without processing the business operation. Treat a caller-provided value as tracing metadata only: it does not establish actor identity or prove who initiated an operation, and it must not be used for authentication or authorization. Make the ID available in SLF4J MDC during synchronous request processing and clear the MDC value after processing, including exceptional paths.
- Add persistent PostgreSQL audit records for the successful mutations currently supported by the services: `CUSTOMER_REGISTERED`, `CUSTOMER_UPDATED`, `ACCOUNT_CREATED`, `ACCOUNT_STATUS_UPDATED`, `DEPOSIT_COMPLETED`, `WITHDRAWAL_COMPLETED`, `TRANSFER_COMPLETED`, and `TRANSACTION_REVERSED`. `CUSTOMER_UPDATED` covers both profile and status mutations performed by the existing customer update operation. Reads, rejected or failed attempts, and idempotent retries that only replay an existing result do not create audit events.
- Each audit event will capture its event type, entity type and reference, occurrence timestamp, optional actor identity, and correlation ID. Audit records will not duplicate sensitive business payloads and will be append-only from normal application operations: those operations will not update or delete historical records.
- Write each successful business change's audit record in the same database transaction as that change. If audit persistence fails, the business operation must roll back and must not commit.
- Keep diagnostic logs and persistent audit records separate in purpose: diagnostic logs support troubleshooting, while audit records describe committed business changes. Rejected and failed attempts use diagnostic logging only in this foundational change; durable failed-operation records and investigation workflows are deferred to the later transaction status and investigation change.
- Verify transactional audit behavior, request correlation and MDC cleanup, safe log context, and continued financial transaction atomicity through explicit acceptance scenarios.

## Capabilities

### New Capabilities

- `application-diagnostics`: Consistent, level-appropriate diagnostic logging for important application operations and failures, including safe context, validated tracing-only request correlation IDs in synchronous logs, and reliable MDC cleanup.
- `audit-trail`: Append-only durable records of the currently supported successful customer, account, and financial mutations, linked to their affected entity and committed atomically with the business operation.

### Modified Capabilities

None.

## Impact

- Customer, account, and financial transaction service operations will integrate with the audit capability within their existing Spring-managed transaction boundaries, including financial operations orchestrated with `TransactionTemplate`. Audit insert failure will fail the enclosing operation so financial balances, transaction rows, ledger entries, and audit records remain atomic.
- HTTP request handling will validate or generate a correlation ID, place it in MDC for synchronous diagnostic logging, make it available to audit creation, and remove it in guaranteed cleanup after request handling.
- PostgreSQL schema will gain an audit-event table through Liquibase, and the application will gain audit persistence and service components.
- Existing REST and JSP business behavior will continue through the shared service layer; this change does not add an audit API or operations UI.
- No new logging framework or dependency is expected. Actor identity remains optional because authentication is not implemented; correlation context is included when available.
- Out of scope: durable records for rejected or failed attempts, failed-transaction investigation, transaction status expansion, reconciliation, operational dashboard, and Linux operations scripts. Those remain later Phase 4 work.

