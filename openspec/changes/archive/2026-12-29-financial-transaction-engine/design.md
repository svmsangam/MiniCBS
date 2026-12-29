# Design

## Context

See `proposal.md` for motivation and `specs/financial-transactions/spec.md` for externally visible behavior. The existing `Account` stores a `NUMERIC(19,2)` balance and `@Version`; its service uses Spring-managed transactions. No transaction or ledger persistence currently exists.

## Goals / Non-Goals

**Goals:**
- Keep transaction orchestration, account updates, ledger writes, and idempotency in the existing modular monolith and PostgreSQL transaction boundary.
- Make the ledger the durable explanation for balance movements while retaining `accounts.balance` as the efficient current-balance read model.
- Keep request retry results deterministic and preserve original history when reversing a transaction.

**Non-Goals:**
- External payment rails, multiple currencies, fees, interest accrual, asynchronous settlement, authentication/authorization, or production-grade banking controls.
- Transaction JSP screens and operations workflows, which are later phase work.

## Decisions

### Domain and request flow

Add a transaction module containing transaction and ledger entities, request/response DTOs, repositories, service, and REST controller. REST endpoints call the service; no controller performs financial calculations. Deposit, withdrawal, transfer, read, and reversal use explicit service methods. Request validation handles malformed fields; domain exceptions map to the existing centralized problem response style.

Suggested REST contract:
- `POST /api/transactions/deposits`, `POST /api/transactions/withdrawals`, and `POST /api/transactions/transfers` accept an `Idempotency-Key` header and a body with account IDs and amount, returning `201 Created` with transaction ID and `Location` for a newly completed operation.
- An equivalent retry returns the same transaction representation; key reuse with different normalized request details returns `409 Conflict`.
- `GET /api/transactions/{id}` retrieves a transaction; `GET /api/accounts/{id}/transactions?page=&size=` retrieves account history ordered deterministically by `created_at DESC, id DESC`. Pagination defaults to 20 records per page and accepts a maximum page size of 100; requests above that maximum are rejected with `400 Bad Request`.
- `POST /api/transactions/{id}/reversals` creates the compensating transaction and returns it. A repeated reversal returns `409 Conflict`.

Amounts are `BigDecimal`, strictly positive, scale at most two, and no larger than `NUMERIC(19,2)`. Do not silently round client input. Normalize accepted amounts to scale two for request fingerprint comparison and persistence.

### Persistence model and ledger

Add Liquibase tables for `financial_transactions`, `ledger_accounts`, and `ledger_entries`.
- A transaction stores type, amount, status, created timestamp, idempotency key, normalized request fingerprint, and an optional `reverses_transaction_id` foreign key for reversal transactions. The `reverses_transaction_id` column is unique, so at most one reversal can reference an original transaction. The original transaction’s reversal can be found by querying for a transaction whose `reverses_transaction_id` equals the original transaction ID; do not store a redundant `reversed_by_transaction_id` column.
- A ledger account represents either one customer account or the bank cash/clearing account. The customer mapping is unique; a stable code identifies the clearing account. Seed the clearing account in the migration. Existing customer accounts receive ledger accounts in the migration; account creation creates its ledger account in the same service transaction.
- Each ledger entry references one transaction and one ledger account and stores one positive amount plus `DEBIT` or `CREDIT`. Database checks constrain positive amount and valid direction. A transaction's debit/credit totals are checked by the service before completion because a normal row check cannot aggregate sibling entries.
- `accounts.balance` remains the current balance read model. The service updates it in the same transaction as corresponding entries; ledger history is append-only. No balance is updated by overwriting ledger entries.

Use one system-wide currency, as account management currently does. Ledger accounting signs follow customer-account semantics: deposits debit clearing and credit customer; withdrawals debit customer and credit clearing; transfers debit source and credit destination.

### Atomicity and concurrent account updates

Use one Spring transaction boundary (implemented with `TransactionTemplate` for write operations) for key resolution, account locking, validation, transaction creation, balance updates, ledger entry creation, and completion. Lock all affected account rows with a pessimistic write query in ascending account ID order, then validate status and available balance while locked. This serializes conflicting debits and uses a stable lock order to reduce deadlocks for opposite-direction transfers. Keep `@Version` as a secondary stale-write guard and update the account timestamp/version through the normal managed entity update.

The database nonnegative-balance check is the final invariant guard. A rejected operation or persistence failure rolls back transaction records, entries, and balance changes together. Ledger entry insertion and transaction completion stay in this unit of work; there is no separate asynchronous posting step.

### Idempotency

Require a bounded, nonblank `Idempotency-Key` header for deposit, withdrawal, and transfer requests. The key is globally unique across all three operation types, enforced by one database unique constraint on the idempotency-key column (not a composite constraint scoped by operation type). Store it alongside a canonical fingerprint containing operation type, account IDs, and normalized amount. On a matching key and fingerprint, return the persisted result without reapplying effects; on a mismatched fingerprint, return conflict. Reject client keys beginning with the reserved internal prefix `REVERSAL:` with a validation error, because reversal transactions use `REVERSAL:<originalTransactionId>` as their internal idempotency key and fingerprint; this prevents a client request from occupying the namespace needed by a later reversal.

The unique constraint is necessary because application-level lookup alone races when identical requests arrive concurrently. Handle the unique-key race by resolving the winning transaction after the failed attempt has rolled back, using a fresh read transaction. Do not catch a constraint violation and continue using a transaction that PostgreSQL has marked aborted.

### Reversal

Reversal is a new transaction whose ledger entries invert the original entries and whose internal idempotency key/fingerprint is the reserved value `REVERSAL:<originalTransactionId>`. The service locks all affected customer accounts in stable ID order, verifies the original is completed and not reversed, and validates that the reversal will not make an account negative. Reversal is permitted whether an affected customer account is ACTIVE or SUSPENDED; suspension does not block a compensating correction. A unique reversal relationship prevents concurrent duplicate reversal. Original transaction and entries remain unchanged. Deposit and transfer reversals can fail if a customer account no longer has enough funds; this educational scope has no overdraft or forced-adjustment workflow.

### API errors and security boundary

Use `400 Bad Request` for request validation, including malformed or reserved `REVERSAL:` idempotency keys, `404 Not Found` for missing transaction/account, and `409 Conflict` for withdrawals or transfers on suspended accounts, insufficient funds, key reuse mismatch, or already-reversed transactions. Deposits and reversals are permitted on suspended accounts, subject to their other validation rules. Unexpected persistence errors continue through centralized handling and must be logged rather than swallowed. This slice remains unauthenticated like current customer/account endpoints and is limited to synthetic educational data.

### Migration and rollback

Add a new Liquibase changeset without modifying applied changesets. Create transaction and ledger tables, indexes, checks, unique constraints, seed the clearing ledger account, and create a ledger account mapping for existing accounts. The migration is additive and can be rolled back by dropping the new tables in dependency order; rollback discards transaction history and is suitable only before real use. Existing account balances are treated as opening balances; this change does not invent historical ledger entries for them.

## Risks / Trade-offs

- [Risk] A cached account balance can diverge from ledger history if any code path updates one without the other → keep all monetary changes behind the transaction service and test balance-to-ledger reconciliation invariants.
- [Risk] Pessimistic locking limits throughput and may still deadlock in broader database activity → lock affected accounts in ascending ID order, keep transactions short, and return a conflict on deadlock/lock failure without partial effects.
- [Risk] Idempotency-key race handling can be mishandled if constraint exceptions are caught inside the failed transaction → resolve the winner only after rollback in a fresh transaction.
- [Risk] Existing balances have no historical ledger provenance → document them as opening balances; do not claim the ledger reconstructs pre-migration activity.
- [Trade-off] A simulated clearing account supports balanced educational entries but does not prove actual cash movement or external settlement.

## Migration Plan

1. Apply the additive Liquibase changeset, creating ledger structures and mappings for existing accounts.
2. Deploy service/API code that routes all new monetary operations through the atomic transaction service.
3. Verify schema validation, migrations, and integration behavior against PostgreSQL, including rollback and concurrency cases.

For rollback before use, roll back the new changeset and application release together. After transaction data exists, prefer forward fixes; dropping the ledger tables destroys financial history.
