# Proposal

## Why

MiniCBS currently stores account balances but has no way to move money with an auditable record of how each balance changed. Phase 3 adds a transaction engine so deposits, withdrawals, and transfers preserve account and ledger consistency across retries, concurrency, and failures.

## What Changes

- Add transaction requests and history for deposits, withdrawals, and internal transfers.
- Record balanced debit and credit ledger entries, including a simulated bank cash/clearing account for cash deposits and withdrawals.
- Apply account balance changes and ledger entries atomically, with operation-specific account status rules: deposits are accepted for ACTIVE and SUSPENDED accounts; withdrawals and transfers require ACTIVE accounts; reversals are allowed on ACTIVE and SUSPENDED accounts when sufficient balance remains. Validate available funds, amount precision, and self-transfers.
- Support idempotent request retries and safe concurrent account updates.
- Support transaction reversal through a compensating transaction that preserves the original transaction and ledger history.
- Expose the transaction operations through REST using the service layer as the business boundary.

## Capabilities

### New Capabilities
- `financial-transactions`: Execute and retrieve deposit, withdrawal, and internal transfer transactions with idempotency, concurrency safeguards, balanced ledger records, and reversal.

### Modified Capabilities
- None.

## Impact

- Adds transaction and ledger domain packages, DTOs, repositories, service logic, REST endpoints, exception mappings, and focused tests.
- Adds Liquibase tables and constraints for transaction records, idempotency keys, ledger accounts, and debit/credit entries.
- Integrates financial operations with the existing `accounts` balance and optimistic version model.
- No new runtime dependency is expected. JSP transaction screens, operations dashboards, reconciliation, and failed-transaction investigation remain later work unless separately approved.

## Assumptions and Risks

- The system continues to use one system-wide currency and `NUMERIC(19,2)` monetary precision.
- Deposits and withdrawals are modeled against a simulated bank cash/clearing ledger account; this does not represent integration with an external payment provider.
- Synchronous operations use a single PostgreSQL transaction so the transaction record, ledger entries, and account balance updates commit or roll back together.
- Idempotency keys are globally unique across deposit, withdrawal, and transfer operations. Retrying a key with the same normalized request returns the original transaction result; reusing it for a different operation or payload is a conflict.
- Reversal is allowed only once for an eligible completed transaction and creates opposite ledger entries; historical records are not deleted or rewritten.
- Lock ordering and database constraints must prevent overdrafts and duplicate idempotency records under concurrent requests. Transaction retries after deadlocks or serialization failures may remain a caller concern in this educational slice.
