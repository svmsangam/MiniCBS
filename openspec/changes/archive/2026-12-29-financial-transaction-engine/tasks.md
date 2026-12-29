# Tasks

## 1. Ledger schema and account mappings

- [x] 1.1 Add a Liquibase changeset for financial transactions, ledger accounts, ledger entries, clearing-account seed data, constraints, and indexes; verify it applies and rolls back against PostgreSQL.
- [x] 1.2 Add ledger account mapping for newly opened accounts in the account service; verify account creation persists one matching ledger account and existing account tests still pass.
- [x] 1.3 Add transaction and ledger entities, repositories, and persistence tests; verify precision, constraints, relationships, and ledger account uniqueness against PostgreSQL.

## 2. Atomic deposit and withdrawal

- [x] 2.1 Implement monetary amount validation and transaction service operations for deposit and withdrawal; verify deposits succeed on ACTIVE and SUSPENDED accounts, withdrawals require ACTIVE status, and amount, funds, and clearing/customer debit-credit rules with service tests.
- [x] 2.2 Add REST request/response DTOs, deposit and withdrawal endpoints, and domain error mappings; verify HTTP status, Location, validation responses, and persisted results with PostgreSQL-backed controller tests.
- [x] 2.3 Verify atomic rollback for failures during transaction, ledger, and account persistence; assert no partial balance, transaction, or ledger changes remain.

## 3. Internal transfers and concurrency

- [x] 3.1 Implement transfer with stable account lock ordering and debit/credit ledger posting; verify same-account, unknown, suspended, and insufficient-funds cases with service tests.
- [x] 3.2 Add transfer REST endpoint and verify successful and rejected transfers using PostgreSQL-backed controller tests.
- [x] 3.3 Add concurrent withdrawal and opposite-direction transfer tests; verify balances remain nonnegative, successful ledger entries balance, and failed requests leave no partial effects.

## 4. Idempotency and transaction history

- [x] 4.1 Implement idempotency key storage, canonical request fingerprinting, and duplicate-key race resolution; verify identical retry returns the original result and mismatched reuse conflicts, including reuse across operation types, under sequential and concurrent tests; verify the database enforces global idempotency-key uniqueness.
- [x] 4.2 Add transaction detail and bounded account history queries/endpoints; verify returned fields, deterministic `created_at DESC, id DESC` ordering, default page size of 20, maximum page size of 100, rejection above the maximum, and unknown-resource responses.

## 5. Reversal and integrated verification

- [x] 5.1 Implement compensating reversals with single-reversal enforcement and account balance validation; verify reversals succeed on ACTIVE and SUSPENDED accounts when balances permit, preserve original history, and reject repeated reversal or insufficient balance.
- [x] 5.2 Run the financial transaction suite and full Maven verification against PostgreSQL; verify Liquibase/Hibernate schema validation, rollback, idempotency, concurrency, and ledger balancing scenarios.
- [x] 5.3 Update `docs/PROGRESS.md` with implementation details, executed verification results, unresolved issues, and the next recommended task; verify it accurately reflects completed work.

## Verification evidence

- Task 5.2: Full Maven `verify` executed from IntelliJ against isolated PostgreSQL database `minicbs_test` — 181 tests run, 0 failures, 0 errors, 0 skipped; `BUILD SUCCESS`; WAR packaging and Spring Boot repackage completed; existing `minicbs` database and seeded data preserved. Detailed evidence is recorded in `docs/PROGRESS.md`.
- Task 5.3: `openspec validate --all --strict` passed (4 items, 0 failed); `openspec doctor` reported the OpenSpec root as `ok`; `git diff --check` passed with only line-ending notices.
