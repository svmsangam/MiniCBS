# Spec Delta

## Purpose

Defines durable operational records for failed synchronous financial operations so they can be connected to diagnostic logs without being mistaken for committed financial transactions.

## ADDED Requirements

### Requirement: Record failed financial operation attempts
The system SHALL persist an operational attempt record when a deposit, withdrawal, transfer, or reversal reaches the financial transaction service and is rejected or fails before successful completion.

#### Scenario: Record an expected business rejection
- **WHEN** a service-level financial operation is rejected by validation, a missing resource, or a business conflict
- **THEN** the system records the attempt with outcome `REJECTED` and a stable reason code
- **AND** preserves the existing client response for the rejection

#### Scenario: Record an unexpected technical failure
- **WHEN** a service-level financial operation fails because of an unexpected technical error
- **THEN** the system records the attempt with outcome `FAILED` and a stable technical reason code
- **AND** preserves the existing client response for the failure

#### Scenario: Do not record request failures before service invocation
- **WHEN** request parsing, HTTP binding, or request DTO validation rejects an operation before it reaches the financial transaction service
- **THEN** the system creates no operational attempt record for that request
- **AND** handles the failure through existing application diagnostics

#### Scenario: Do not record a successful idempotent replay as a failure
- **WHEN** a financial operation returns the result of an already committed equivalent idempotent request
- **THEN** the system creates no failed-attempt record

### Requirement: Keep failed attempts separate from committed financial state
The system SHALL assign each failed attempt an independent server-generated identifier and SHALL NOT use a failed attempt as a committed financial transaction, ledger parent, or successful-operation idempotency record.

#### Scenario: Persist a failed attempt without financial postings
- **WHEN** a financial operation is rejected or fails
- **THEN** the system persists its operational attempt independently of the financial transaction rollback
- **AND** creates no financial transaction or ledger entry for that failed attempt
- **AND** does not reserve or change a successful-operation idempotency key
- **AND** leaves all account balances and existing audit behavior unchanged

#### Scenario: Keep successful financial operations unchanged
- **WHEN** a financial operation completes successfully
- **THEN** the system records it using the existing completed financial transaction, ledger, idempotency, and audit behavior
- **AND** creates no failed-attempt record

#### Scenario: Keep operational attempts outside the audit trail
- **WHEN** the system records a failed financial operation attempt
- **THEN** it creates no audit event for that attempt

### Requirement: Retain minimal searchable attempt context
Each failed-attempt record SHALL retain its independent identifier, operation type, outcome, stable reason code, occurrence time, and correlation ID without storing account IDs, amounts, idempotency keys, or raw request payloads.

#### Scenario: Find an attempt by correlation ID
- **WHEN** an operational consumer searches failed-attempt records using a correlation ID
- **THEN** the system can identify the matching attempt records and connect them to diagnostic logs carrying that correlation ID

#### Scenario: Preserve correlation context for direct service calls
- **WHEN** a synchronous financial service operation is invoked without an existing HTTP request correlation context
- **THEN** the system assigns a correlation ID for the operation
- **AND** uses that same ID in its diagnostic logs and any failed-attempt record
- **AND** clears the operation-scoped context after the call completes

### Requirement: Preserve the original operation outcome if attempt recording fails
The system SHALL keep failed-attempt persistence independent from financial processing and SHALL preserve the original financial operation outcome if recording the operational attempt itself fails.

#### Scenario: Attempt record persistence fails
- **WHEN** the system cannot persist a failed-attempt record
- **THEN** it does not change the original business or technical response and does not alter financial transaction, ledger, account, idempotency, or audit state
- **AND** emits an application error diagnostic with safe operation context and the correlation ID so the recording failure is visible

### Requirement: Failed-attempt outcomes are final for synchronous operations
The system SHALL record failed synchronous financial operation attempts as final `REJECTED` or `FAILED` outcomes and SHALL NOT introduce a pending status for these operations.

#### Scenario: Record a synchronous rejection or failure
- **WHEN** a synchronous financial service operation finishes by rejection or technical failure
- **THEN** its operational attempt record has the corresponding final outcome and occurrence time
- **AND** no `PENDING` attempt state is created
