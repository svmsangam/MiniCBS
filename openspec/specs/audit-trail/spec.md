# audit-trail Specification

## Purpose

Defines durable, append-only records of successful customer, account, and financial changes so committed business operations can be traced without duplicating sensitive business data.

## Requirements

### Requirement: Audit supported successful business mutations
The system SHALL persist one audit event for each successful supported business mutation, using event types that correspond to existing service operations.

#### Scenario: Audit customer mutations
- **WHEN** customer registration or an existing customer update commits successfully
- **THEN** the system persists respectively `CUSTOMER_REGISTERED` or `CUSTOMER_UPDATED` for the affected customer

#### Scenario: Include customer status changes in the customer update event
- **WHEN** the existing customer update operation commits a profile change, a status change, or both
- **THEN** the system persists `CUSTOMER_UPDATED` for the affected customer and does not create a separate customer-status event

#### Scenario: Audit account mutations
- **WHEN** account creation or account status update commits successfully
- **THEN** the system persists respectively `ACCOUNT_CREATED` or `ACCOUNT_STATUS_UPDATED` for the affected account

#### Scenario: Audit completed financial operations
- **WHEN** a deposit, withdrawal, transfer, or reversal commits successfully
- **THEN** the system persists respectively `DEPOSIT_COMPLETED`, `WITHDRAWAL_COMPLETED`, `TRANSFER_COMPLETED`, or `TRANSACTION_REVERSED` for the resulting financial transaction

#### Scenario: Do not audit reads, rejected attempts, or idempotent replays
- **WHEN** a request only reads data, is rejected or fails, or replays the result of an already committed idempotent financial request
- **THEN** the system creates no audit event for that request

### Requirement: Audit events retain minimal identifying context and are append-only
Each audit event SHALL record its event type, entity type and reference, occurrence timestamp, optional actor identity, and request correlation ID when available, without copying sensitive business payloads. Normal application operations SHALL NOT update or delete historical audit records.

#### Scenario: Persist identifying context without business payload duplication
- **WHEN** the system records a successful business mutation
- **THEN** the audit event contains its type, affected entity reference, timestamp, available actor and correlation context, and no copied credentials or unnecessary personal or financial payload

#### Scenario: Preserve historical audit records
- **WHEN** normal application operations run after an audit event has been created
- **THEN** the application does not modify or delete that historical audit event

### Requirement: Audit persistence is atomic with the business mutation
The system SHALL commit an audit event in the same database transaction as its successful business mutation, and SHALL roll back the business mutation if audit persistence fails.

#### Scenario: Commit a successful business mutation and audit event together
- **WHEN** a customer, account, or financial mutation and its audit event both persist successfully
- **THEN** the business mutation and exactly one corresponding audit event commit together

#### Scenario: Roll back a business mutation when audit persistence fails
- **WHEN** audit persistence fails while a customer, account, or financial mutation is being committed
- **THEN** the business mutation and audit event both roll back and no partial business change remains

#### Scenario: Preserve financial transaction atomicity with audit persistence
- **WHEN** a deposit, withdrawal, transfer, or reversal succeeds
- **THEN** the account balance changes, financial transaction, ledger entries, and audit event commit together; if any part fails, none of those changes remain committed
