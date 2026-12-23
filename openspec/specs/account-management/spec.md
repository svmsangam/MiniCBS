# account-management Specification

## Purpose

Defines how customers open and manage bank accounts, how account identity and lifecycle are exposed, and how account balances are queried before financial transactions are introduced.

## Requirements

### Requirement: Accounts can be opened for active customers
The system SHALL create an account for an existing ACTIVE customer with a server-assigned immutable account number, account type, ACTIVE status, zero balance, opening timestamp, and initial concurrency version.

#### Scenario: Open a savings account
- **WHEN** a client submits `POST /api/accounts` with an existing active `customerId` and `SAVINGS` account type
- **THEN** the system returns `201 Created` with a `Location` for the new account and persists an ACTIVE account with a unique account number, zero balance, opening timestamp, and initial version

#### Scenario: Open a current account
- **WHEN** a client submits `POST /api/accounts` with an existing active `customerId` and `CURRENT` account type
- **THEN** the system creates an ACTIVE current account with the same server-managed fields as a savings account

#### Scenario: Reject an account for an inactive customer
- **WHEN** a client submits `POST /api/accounts` for a customer whose status is `INACTIVE`
- **THEN** the system returns `409 Conflict` and creates no account

#### Scenario: Reject an account for an unknown customer
- **WHEN** a client submits `POST /api/accounts` with an unknown customer identifier
- **THEN** the system returns `404 Not Found` and creates no account

#### Scenario: Reject invalid account creation details
- **WHEN** a client submits an account request with a missing customer identifier, missing or unsupported account type, or client-supplied account number, status, balance, timestamp, or version
- **THEN** the system returns `400 Bad Request` with a validation problem response and creates no account

#### Scenario: Account numbers remain unique
- **WHEN** multiple accounts are opened
- **THEN** each account has a distinct account number and a client cannot choose or change that number

### Requirement: Accounts can be retrieved by identifier
The system SHALL return the account identity, owning customer identifier, type, status, balance, timestamps, and concurrency version when addressed by its identifier.

#### Scenario: Retrieve an existing account
- **WHEN** a client submits `GET /api/accounts/{id}` for an existing account
- **THEN** the system returns `200 OK` with its identifier, account number, customer identifier, type, status, balance, openedAt, updatedAt, and version

#### Scenario: Retrieve an unknown account
- **WHEN** a client submits `GET /api/accounts/{id}` for an unknown account
- **THEN** the system returns `404 Not Found` with a not-found problem response

#### Scenario: Retrieve an account owned by an inactive customer
- **WHEN** a client retrieves an account whose customer has since become inactive
- **THEN** the system returns the account and its current status and balance without deleting or hiding it

### Requirement: Account balances can be retrieved
The system SHALL provide a balance query for an existing account, initialized to zero and not changed by account-management operations.

#### Scenario: Retrieve a newly opened account balance
- **WHEN** a client submits `GET /api/accounts/{id}/balance` for a newly opened account
- **THEN** the system returns `200 OK` with the account identifier and a zero balance represented as a decimal amount

#### Scenario: Retrieve a balance for an unknown account
- **WHEN** a client submits `GET /api/accounts/{id}/balance` for an unknown account
- **THEN** the system returns `404 Not Found`

#### Scenario: Account lifecycle changes do not change the balance
- **WHEN** an account is activated or suspended through account management
- **THEN** its balance remains unchanged

### Requirement: Account balances use one system currency
The system SHALL represent all account balances in the same system-wide currency and SHALL NOT support per-account currency selection or currency conversion.

#### Scenario: Open accounts without selecting a currency
- **WHEN** a client opens an account without a currency field
- **THEN** the account balance uses the system-wide currency

#### Scenario: Reject a client-selected account currency
- **WHEN** a client includes a currency field in an account creation request
- **THEN** the system returns `400 Bad Request` and creates no account

### Requirement: Accounts can be activated and suspended
The system SHALL allow an account's status to change between ACTIVE and SUSPENDED while retaining its identity and balance.

#### Scenario: Suspend an active account
- **WHEN** a client submits a valid status update with the current account version and `SUSPENDED`
- **THEN** the system returns `200 OK`, stores the suspended status, updates the timestamp and version, and preserves the account number and balance

#### Scenario: Activate a suspended account
- **WHEN** a client submits a valid status update with the current account version and `ACTIVE`
- **THEN** the system returns `200 OK`, stores the active status, updates the timestamp and version, and preserves the account number and balance

#### Scenario: Reject activation while the customer is inactive
- **WHEN** a client submits a valid status update to activate an account whose customer is `INACTIVE`
- **THEN** the system returns `409 Conflict` and leaves the account unchanged

#### Scenario: Reject a stale account status update
- **WHEN** a client submits a status update with a version different from the account version loaded by the service
- **THEN** the system returns `409 Conflict` and leaves the account unchanged

#### Scenario: Reject unsupported account status
- **WHEN** a client submits a status other than `ACTIVE` or `SUSPENDED`
- **THEN** the system returns `400 Bad Request` and leaves the account unchanged

### Requirement: Account JSP screens support basic account tasks
The system SHALL provide JSP screens to open an account, view its details and balance, and activate or suspend it through the same service behavior as REST.

#### Scenario: Open an account through JSP
- **WHEN** a user submits a valid customer and account type through the account form
- **THEN** the system creates the account and presents its account number, status, and zero balance

#### Scenario: Correct invalid account details through JSP
- **WHEN** a user submits invalid account details through the account interface
- **THEN** the system presents validation or domain feedback and creates no account

#### Scenario: Change account status through JSP
- **WHEN** a user submits an activation or suspension form carrying the current account version
- **THEN** the system updates the status and presents the refreshed account details

#### Scenario: Submit a stale status update through JSP
- **WHEN** a user submits an account status form carrying an outdated version
- **THEN** the system preserves the stored account and presents conflict guidance to reload the current account
