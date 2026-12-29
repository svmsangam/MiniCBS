# financial-transactions Specification

## Purpose

Defines how MiniCBS accepts and records account deposits, withdrawals, internal transfers, and compensating reversals while preserving balanced ledger history, safe retry behavior, and atomic account updates.

## Requirements

### Requirement: Valid deposits credit an active or suspended account
The system SHALL accept a positive amount with at most two fractional digits for an existing ACTIVE or SUSPENDED account and record a completed deposit with an equal debit to the bank cash/clearing ledger account and credit to the customer account.

#### Scenario: Deposit funds into an active account
- **WHEN** a client submits a valid deposit request for an ACTIVE account
- **THEN** the system returns the completed transaction and increases the account balance by the requested amount
- **AND** records equal debit and credit ledger entries for the transaction

#### Scenario: Deposit funds into a suspended account
- **WHEN** a client submits a valid deposit request for a SUSPENDED account
- **THEN** the system returns the completed transaction and increases the account balance by the requested amount
- **AND** records equal debit and credit ledger entries for the transaction

#### Scenario: Reject a deposit to an unknown account
- **WHEN** a client submits a deposit request for an unknown account
- **THEN** the system returns not found and records no transaction or ledger entries

#### Scenario: Reject an invalid deposit amount
- **WHEN** a client submits a deposit with zero, a negative value, more than two fractional digits, or a value exceeding supported precision
- **THEN** the system returns a validation error and does not change the account balance or ledger

### Requirement: Valid withdrawals debit an active account with sufficient funds
The system SHALL accept a positive amount with at most two fractional digits only when the account is ACTIVE and its balance is sufficient, and record an equal debit to the customer account and credit to the bank cash/clearing ledger account.

#### Scenario: Withdraw available funds
- **WHEN** a client submits a valid withdrawal request for an active account with sufficient balance
- **THEN** the system returns the completed transaction and decreases the account balance by the requested amount
- **AND** records equal debit and credit ledger entries for the transaction

#### Scenario: Reject a withdrawal that would overdraw
- **WHEN** a client submits a withdrawal greater than the available account balance
- **THEN** the system returns a conflict and leaves the account balance, transaction history, and ledger unchanged

#### Scenario: Reject a withdrawal from a suspended or unknown account
- **WHEN** a client submits a withdrawal request for a suspended or unknown account
- **THEN** the system returns a conflict for the suspended account or not found for the unknown account and records no transaction or ledger entries

### Requirement: Internal transfers move funds between distinct active accounts
The system SHALL transfer a positive amount with at most two fractional digits between two distinct existing ACTIVE accounts when the source has sufficient funds, recording equal debit and credit entries for the two customer accounts.

#### Scenario: Transfer funds successfully
- **WHEN** a client submits a valid transfer between two active accounts with sufficient source funds
- **THEN** the system returns the completed transaction, debits the source, credits the destination, and records equal ledger entries

#### Scenario: Reject a transfer to the same account
- **WHEN** a client submits a transfer whose source and destination account identifiers are equal
- **THEN** the system returns a validation error and makes no balance or ledger changes

#### Scenario: Reject a transfer with an unavailable account or insufficient funds
- **WHEN** a client submits a transfer with an unknown account, a suspended account, or insufficient source funds
- **THEN** the system returns not found for an unknown account or conflict for a suspended account or insufficient funds, and changes neither account nor ledger

#### Scenario: Reject an invalid transfer amount
- **WHEN** a client submits a transfer with zero, a negative value, more than two fractional digits, or a value exceeding supported precision
- **THEN** the system returns a validation error and makes no balance or ledger changes

### Requirement: Financial operations are atomic and ledger entries balance
The system SHALL commit a completed transaction, its ledger entries, and all affected account balance changes together, and SHALL ensure each transaction's total debit equals its total credit.

#### Scenario: Failure during transaction persistence
- **WHEN** a failure occurs while saving a transaction, ledger entry, or affected account update
- **THEN** the operation rolls back all changes so no partial transaction, ledger, or account balance update remains

#### Scenario: Every completed transaction has balanced ledger entries
- **WHEN** a deposit, withdrawal, transfer, or reversal completes
- **THEN** its ledger entries have equal total debits and credits in the system currency

### Requirement: Transaction requests are idempotent
The system SHALL accept a client-provided idempotency key for each deposit, withdrawal, and transfer operation and associate the key with the normalized operation request and its result. Idempotency keys SHALL be globally unique across these operation types, rather than unique only within an operation type. Client-supplied idempotency keys SHALL NOT use the reserved internal `REVERSAL:` prefix.

#### Scenario: Retry an identical request
- **WHEN** a client repeats an operation with the same idempotency key and equivalent operation details
- **THEN** the system returns the original transaction result without applying another balance or ledger change

#### Scenario: Reuse a key for different operation details
- **WHEN** a client reuses an idempotency key with a different operation type, account, or amount
- **THEN** the system returns a conflict and makes no additional financial changes

#### Scenario: Reject reuse of a key across operation types
- **WHEN** a client submits a deposit, withdrawal, or transfer using a key already used by a different operation type
- **THEN** the system returns a conflict and makes no additional financial changes

#### Scenario: Reject a missing or malformed idempotency key
- **WHEN** a client submits an operation without a valid idempotency key
- **THEN** the system returns a validation error and makes no financial changes

#### Scenario: Reject a reserved internal idempotency key prefix
- **WHEN** a client submits a deposit, withdrawal, or transfer using an idempotency key beginning with `REVERSAL:`
- **THEN** the system returns a validation error and makes no financial changes

### Requirement: Transactions can be retrieved
The system SHALL expose completed transactions by identifier and provide paginated transaction history for an account, including operation type, amount, affected account identifiers, timestamp, and transaction status. Account history SHALL be ordered deterministically by `created_at DESC, id DESC`. The default page size SHALL be 20 and the maximum page size SHALL be 100; a requested page size above 100 SHALL be rejected with a validation error.

#### Scenario: Retrieve a completed transaction
- **WHEN** a client requests an existing transaction by identifier
- **THEN** the system returns its recorded operation details and completed status

#### Scenario: Retrieve account transaction history
- **WHEN** a client requests transaction history for an existing account
- **THEN** the system returns that account's transactions ordered by `created_at DESC, id DESC`, using a default page size of 20 and a maximum page size of 100

#### Scenario: Reject a transaction history page size above the maximum
- **WHEN** a client requests account transaction history with a page size greater than 100
- **THEN** the system returns a validation error and does not execute an unbounded history query

#### Scenario: Retrieve an unknown transaction or account history
- **WHEN** a client requests an unknown transaction or transaction history for an unknown account
- **THEN** the system returns not found

### Requirement: Completed transactions can be reversed once
The system SHALL reverse an eligible completed transaction by recording a new compensating transaction with opposite ledger entries and corresponding balance effects, preserving the original transaction and its ledger entries.

#### Scenario: Reverse a completed transaction on active accounts
- **WHEN** a client requests reversal of an eligible completed transaction whose affected customer accounts are ACTIVE
- **THEN** the system records one completed compensating transaction, restores the affected balances, and retains both original and reversal history

#### Scenario: Reverse a completed transaction on suspended accounts
- **WHEN** a client requests reversal of an eligible completed transaction whose affected customer account is SUSPENDED and has sufficient balance for the compensating debit
- **THEN** the system records one completed compensating transaction, applies the corresponding balance and ledger effects, and retains both original and reversal history

#### Scenario: Reject repeated or invalid reversal
- **WHEN** a client requests reversal of a transaction that has already been reversed, does not exist, or cannot be reversed without violating account balance constraints
- **THEN** the system returns conflict for an ineligible or already reversed transaction or not found for an unknown transaction, with no partial reversal effects

### Requirement: Concurrent operations preserve account funds and ledger integrity
The system SHALL serialize or reject conflicting concurrent financial operations so account balances never become negative and every committed transaction has corresponding balanced ledger entries.

#### Scenario: Concurrent withdrawals exceed available balance in aggregate
- **WHEN** concurrent withdrawals each pass initial validation but their combined amount exceeds the account balance
- **THEN** at most the withdrawals that fit the available balance complete and the account balance never becomes negative

#### Scenario: Concurrent transfers touch the same accounts in opposite order
- **WHEN** concurrent transfers use the same accounts in opposite source and destination order
- **THEN** each completed transfer preserves balanced ledger entries and nonnegative balances, and any unsuccessful operation leaves no partial effects
