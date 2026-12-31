# MiniCBS — Development Progress

## Project Status

- Project: Mini Core Banking System
- Current Phase: Phase 4 — Banking Operations
- Overall Status: Phase 3 complete. Phase 4 Logging and Audit Infrastructure is complete and verified: request correlation ID handling, diagnostic logging, persistent audit foundation, and audit integration for customer, account, and financial transaction mutations. Full Maven verification passed 236/236 tests against isolated PostgreSQL database `minicbs_test`, and strict OpenSpec validation passed 5/5. The remaining Phase 4 operations features have not started. Developer review and OpenSpec archive remain pending approval.
- Last Updated: 2026-12-31

## Phase Overview

| Phase | Description | Status |
|---|---|---|
| Phase 1 | Project Foundation | Complete |
| Phase 2 | Customer and Account Management | Complete |
| Phase 3 | Financial Transaction Engine | Complete — implementation, documentation, and verification tasks complete against PostgreSQL; OpenSpec archive pending developer approval |
| Phase 4 | Banking Operations | In Progress — Logging and Audit Infrastructure complete and verified; remaining operations features not started |
| Phase 5 | Testing and Final Review | Not Started |

## Phase 1 — Project Foundation

### Project Initialization
- [x] Create IntelliJ Spring Boot project.
- [x] Configure Java 17.
- [x] Configure Maven.
- [x] Configure Spring Boot 3.5.10.
- [x] Configure WAR packaging.
- [x] Add Spring Web dependency.
- [x] Add Spring Data JPA dependency.
- [x] Add PostgreSQL driver.
- [x] Add Validation dependency.
- [x] Add Lombok.
- [x] Add JSP and JSTL dependencies.
- [x] Add Spring Boot testing dependency.

### Completed Foundation Checklist
- [x] Configure PostgreSQL database through Docker Compose.
- [x] Configure application properties using environment variables for credentials.
- [x] Verify Maven tests against PostgreSQL.
- [x] Verify application startup.
- [x] Establish initial packages as features required them (`operations`, `exception`).
- [x] Configure Liquibase database migrations.
- [x] Implement global API exception handling.
- [x] Implement health endpoint.
- [x] Verify packaged WAR deployment and JSP rendering in embedded and external Tomcat.

### Known Issues

- No outstanding Phase 1 verification issues. `.env` contains local development credentials and is excluded from Git; `.env.example` contains placeholders.
- `DB_PASSWORD` is loaded automatically by Docker Compose from `.env`. Spring Boot itself reads process environment variables, so set `DB_PASSWORD` in the shell or IDE run configuration when launching the app directly.
- `/health` reports application process health only; it is not a dependency-aware readiness probe.

### Phase 1 Implementation Details

- `compose.yaml` defines PostgreSQL 17 with a persistent named volume and readiness health check. `DB_NAME`, `DB_USERNAME`, `DB_PASSWORD`, and `DB_PORT` are configurable through the environment; `DB_PASSWORD` is required by Compose.
- `application.yaml` reads `DB_URL`, `DB_USERNAME`, and `DB_PASSWORD` from the environment, defaults the URL and username for local development, enables Liquibase, and sets Hibernate schema handling to `validate`.
- Liquibase is configured through `db/changelog/db.changelog-master.yaml`. At Phase 1 completion it contained no feature changesets; the Phase 2 customer profile change now adds the first feature table.
- `/health` returns HTTP 200 with `{"status":"UP"}`. It reports application process health only; it is not a dependency-aware readiness probe.
- `ApiExceptionHandler` returns a generic RFC 9457-style problem response for unexpected REST exceptions and logs the exception server-side.
- No customer, account, transaction, or ledger functionality was added.

### Verification Results

- `docker compose --env-file .env config -q`: passed; Compose interpolated the local environment file without printing credential values.
- `.env` ignore check: passed; `.env.example` remains visible to Git.
- `docker compose up -d`: PostgreSQL started successfully using `.env` values.
- `mvnw.cmd -q verify`: passed on Java 17 with PostgreSQL 17; includes the context test and WAR packaging.
- Embedded Tomcat: `mvnw.cmd -q spring-boot:run` started successfully; `GET /` returned HTTP 200 and rendered the JSP content.
- External deployment: packaged WAR deployed to Apache Tomcat 10.1 on Java 17; `GET /` returned HTTP 200 and rendered the JSP content. The temporary Tomcat container was removed.
- `git diff --check`: passed with only Git line-ending notices for edited files.

## Phase 2 — Customer Profile Slice

Status: Implementation and task-level testing complete; independent OpenSpec verification and developer review are pending. Account management has not started.

### Implemented

- Added a customer profile entity and PostgreSQL Liquibase migration with optional middle name, free-text address, optional non-unique email/phone, `ACTIVE`/`INACTIVE` status, UTC timestamps, and JPA `@Version`.
- Added service, request/response DTOs, and REST endpoints: `POST /api/customers`, `GET /api/customers/{id}`, and `PUT /api/customers/{id}`. Registration assigns `ACTIVE`; a supplied registration `status` is rejected with 400. Status changes are supported through update.
- Added customer registration, details, and edit JSP pages under `WEB-INF/jsp/customers/`, using the same service as REST. Edit forms carry the version token and show conflict guidance.
- Normalized server-generated timestamps to PostgreSQL's microsecond storage precision so immediate responses match subsequent reads.

### Verification Results

- `mvnw.cmd -q verify` with local `.env` variables and PostgreSQL 17: passed. Surefire reports 24 tests, 0 failures, 0 errors, 0 skipped, across repository, service, REST, concurrency, JSP MVC, and application context tests. This run was executed during the customer profile implementation.
- Liquibase reported the customer changeset already applied; Hibernate initialized with `ddl-auto: validate` against PostgreSQL 17.10 during the full verification run.
- PostgreSQL-backed REST tests passed for registration and update responses, Location, timestamps/version, field and status validation, unknown IDs, stale-at-load conflict preservation, and an after-load concurrent update rejected by `@Version` with the winner's values preserved.
- Integration tests remove their generated customer records after each test; a PostgreSQL row-count check after the final suite confirmed the `customers` table was empty.
- JSP MVC tests passed for registration default/status control, profile details, status updates, validation feedback, redirects, and stale-version conflict feedback.
- Embedded Tomcat runtime check: `GET /customers/new` returned 200 and rendered the registration JSP; `/health` returned `UP`; a synthetic local profile was submitted through the form and the details and edit JSPs returned 200 with expected fields and controls. The temporary application process was stopped afterward.
- External Tomcat deployment of the customer pages was not tested in this slice. Phase 1's recorded external WAR verification covered the foundation home page only.
- `git diff --check`: passed; Git reported only line-ending normalization notices for edited text files. The final source diff was reviewed against the registration, retrieval, optimistic update, and JSP requirements.

### Scope Notes

- Customer endpoints and screens are unauthenticated educational functionality for synthetic local data. KYC, search/list, deletion, audit history, account relationships, and financial operations remain out of scope.
## Phase 2 — Customer and Account Management

### Account Management

Status: Complete; account persistence, service, REST, and JSP slices implemented and reviewed.

#### Implemented

- Added savings/current account types and ACTIVE/SUSPENDED lifecycle, mandatory customer relationship, immutable sequence-generated account number, zero `BigDecimal` balance, timestamps, and optimistic version.
- Added Liquibase account table and account-number sequence with customer foreign key, uniqueness, type/status and nonnegative-balance constraints, and rollback. Hibernate validates the migrated PostgreSQL schema.
- Added shared transactional account service and REST endpoints for account creation, retrieval, balance queries, and versioned activation/suspension. Account creation and reactivation require an ACTIVE customer under a customer-row lock.
- Added API validation that rejects client-supplied server-managed create fields and currency selection with HTTP 400. Account balances use one system-wide currency; multi-currency support remains out of scope.
- Added JSP account creation and details/status screens using the shared account service, with form validation and stale/customer-status conflict feedback. Added an account-opening link to the home page.

#### Verification Results

- `mvnw.cmd -q verify` with PostgreSQL 17: passed; 56 tests with 0 failures, 0 errors, 0 skipped. Liquibase applied the account migration and Hibernate initialized with `ddl-auto: validate`.
- Focused account suite, `.\mvnw.cmd -q '-Dtest=Account*Test' test`: passed, 25 tests with 0 failures, 0 errors, 0 skipped. Coverage includes REST status/Location and validation responses, both account types, unique account numbers, decimal balance scale, inactive and unknown customers, version conflicts, concurrent sequence allocation, and customer/account lifecycle locking.
- Focused JSP suite, `.\mvnw.cmd -q -Dtest=AccountPageControllerTest test`: passed, 7 tests with 0 failures, 0 errors, 0 skipped. Coverage includes form rendering and validation, valid account creation, inactive/unknown customer feedback, status changes, and stale/inactive-customer activation conflicts.
- Account migration, REST, JSP, customer-locking, optimistic concurrency, and existing customer behavior passed together in full verification.

## Phase 3 — Financial Transaction Engine

Status: Complete. Ledger foundation, deposit/withdrawal service operations, internal transfer service and REST API, deposit/withdrawal REST APIs, atomic rollback verification, concurrent transaction verification, client idempotency, transaction detail/account history retrieval, and compensating transaction reversal are implemented and verified. Full Maven `verify` passed 181/181 tests against isolated PostgreSQL database `minicbs_test`, including Liquibase/Hibernate schema validation, rollback, idempotency, concurrency, and ledger balancing; the existing `minicbs` database and seeded data were preserved. Independent developer review and OpenSpec archive remain pending approval.

### Ledger schema and account mappings
- Added a Liquibase changeset for `financial_transactions`, `ledger_accounts`, and `ledger_entries`.
- Seeded the internal `CASH_CLEARING` ledger account and added ledger-account mappings for existing customer accounts.
- Added PostgreSQL foreign keys, indexes, unique constraints, positive-amount/direction/type/status checks, and rollback support.
- Transaction and ledger entities, repositories, and PostgreSQL persistence tests verify monetary precision, relationships, constraints and ledger-account uniqueness.
- New customer accounts receive a matching `CUSTOMER-<accountId>` ledger mapping in the same account-opening transaction.

### Deposit and withdrawal
- Implemented service-level `BigDecimal` validation: amounts must be present and positive, have at most two fractional digits, and remain within `NUMERIC(19,2)` precision; accepted amounts are normalized to scale two without silent rounding.
- Deposits are permitted for ACTIVE and SUSPENDED accounts. Withdrawals require an ACTIVE account and sufficient funds.
- Deposit posting: `CASH_CLEARING` DEBIT and customer ledger CREDIT.
- Withdrawal posting: customer ledger DEBIT and `CASH_CLEARING` CREDIT.
- Account balance updates, transaction records and ledger entries commit within the same Spring transaction boundary orchestrated by `TransactionTemplate`.
- Deposit balance overflow is a business conflict, while invalid amounts remain validation errors.
- REST endpoints expose `POST /api/transactions/deposits` and `POST /api/transactions/withdrawals`.
- Successful operations return HTTP 201 with `Location: /api/transactions/{id}`.
- Domain error mappings: HTTP 400 for invalid request amounts, HTTP 404 for unknown accounts, and HTTP 409 for account status, insufficient-funds and resulting-balance conflict conditions.

### Internal transfers
- Added `AccountRepository.findAllByIdForUpdate` with a pessimistic write lock and `ORDER BY account.id ASC` to lock both requested accounts in a stable order regardless of transfer direction.
- Added `FinancialTransactionService.transfer(idempotencyKey, sourceAccountId, destinationAccountId, amount)` using the shared idempotent transaction orchestration and pessimistic account locks.
- Transfer validation rejects identical source and destination IDs, missing accounts, non-ACTIVE source or destination accounts, insufficient source funds, destination `NUMERIC(19,2)` balance overflow, and invalid amounts using the shared monetary validation.
- Successful transfers update both account balances, create one `COMPLETED` `TRANSFER` transaction with the client-provided idempotency key and `TRANSFER:<sourceId>:<destinationId>:<normalizedAmount>` request fingerprint, and post exactly two customer ledger entries: source `DEBIT` and destination `CREDIT`.
- Transfers never use the `CASH_CLEARING` ledger account and run the existing ledger balancing verification before returning `FinancialTransactionResponse`.
- REST endpoint `POST /api/transactions/transfers` accepts `TransferRequest` with required positive `sourceAccountId`, `destinationAccountId`, and `amount` fields and rejects unknown JSON properties using the existing DTO convention.
- Successful transfers return HTTP 201, the existing `FinancialTransactionResponse`, and `Location: /api/transactions/{id}`; rejected transfers map validation failures to HTTP 400, unknown accounts to HTTP 404, and account status, insufficient-funds, and overflow conflicts to HTTP 409 without partial writes.

### Atomic rollback verification
- Added PostgreSQL-trigger-based failure injection for financial transaction inserts, ledger-entry inserts and account balance updates.
- Verified deposit and withdrawal transaction insert failures leave account balances, transactions and ledger entries unchanged.
- Verified deposit and withdrawal ledger-entry partial-write failures roll back the transaction and all ledger entries.
- Verified transfer destination credit failure after the source debit insert rolls back both account balances, the transaction and all ledger entries.
- Verified account update failures after transaction and ledger writes roll back the transaction, ledger entries and account balance update.
- Trigger/function cleanup and `CASH_CLEARING` ledger integrity are verified after each rollback test.

### Client idempotency and duplicate-key race resolution
- Deposit, withdrawal and transfer endpoints require a nonblank `Idempotency-Key` header of at most 255 characters; missing, blank or oversized keys are rejected with HTTP 400 and no financial changes.
- Canonical request fingerprints contain operation type, affected account IDs, and amount normalized to two decimal places: `DEPOSIT:<accountId>:<amount>`, `WITHDRAWAL:<accountId>:<amount>`, and `TRANSFER:<sourceId>:<destinationId>:<amount>`.
- Keys are stored unchanged on `financial_transactions` and are globally unique across operation types through the existing `uq_financial_transactions_idempotency_key` database constraint.
- Repeating an operation with the same key and fingerprint returns the original persisted transaction result with HTTP 201 and `Location: /api/transactions/{id}` without changing balances or ledger entries. Reusing a key with a different operation type, account or amount returns HTTP 409.
- Duplicate-key insert races are resolved after the failed transaction rolls back by reading the winning transaction in a fresh `PROPAGATION_REQUIRES_NEW` read-only transaction; unrelated data integrity failures are rethrown unchanged.
- Business validation failures raised before persistence, such as insufficient funds or suspended accounts, do not create an idempotency record because the schema stores only completed transactions.

### Transaction detail and bounded account history
- Added `GET /api/transactions/{id}` returning the persisted transaction detail with `id`, `type`, `amount`, `status`, `createdAt`, and `affectedAccountIds`; unknown transaction IDs return HTTP 404.
- Added `GET /api/accounts/{id}/transactions?page=&size=` returning `content`, `page`, `size`, `totalElements`, and `totalPages`. The default page is 0 with size 20; size 100 is accepted, while negative pages, size below 1, or size above 100 return HTTP 400 before any history query executes.
- Account history includes every transaction tied to the account through its ledger entries, so transfers appear in both the source and destination account histories. Missing accounts return HTTP 404.
- Affected account identifiers are resolved from customer ledger-account mappings (excluding the clearing account), sorted ascending and deduplicated. `FinancialTransactionResponse` exposes these identifiers for detail reads, history items, and create/idempotent-retry responses.
- Account history queries are ordered deterministically by `created_at DESC, id DESC` and use an `exists` predicate to avoid duplicate transaction rows for an account.
- Added `TransactionNotFoundException` with centralized HTTP 404 mapping and centralized HTTP 400 handling for invalid path/query argument types.

### Compensating transaction reversals
- Added `POST /api/transactions/{id}/reversals` returning HTTP 201 with the compensating transaction representation and `Location: /api/transactions/{reversalId}`. Unknown original transactions return HTTP 404; repeated or ineligible reversals return HTTP 409.
- Added `FinancialTransactionService.reverse(Long)` using one transaction boundary. It verifies the original transaction exists, is `COMPLETED`, and has no existing reversal, then loads the original ledger entries to derive affected customer accounts.
- Affected customer accounts are locked in ascending ID order through `AccountRepository.findAllByIdForUpdate`; the already-reversed check is repeated after locking, and the database unique constraint on `reverses_transaction_id` remains the final concurrent-duplicate guard. Violation of `uq_financial_transactions_reversal` maps to HTTP 409.
- Reversal creates a new `COMPLETED` `REVERSAL` transaction with the original amount, a `REVERSAL:<originalId>` internal idempotency key/fingerprint, and a `reverses_transaction_id` relationship to the original transaction. The original transaction and its ledger entries are left unchanged.
- The internal `REVERSAL:` idempotency-key prefix is reserved: client-supplied deposit, withdrawal, and transfer keys starting with `REVERSAL:` are rejected with HTTP 400 before any financial changes, preventing a client transaction from occupying the key needed by a later reversal.
- Reversal ledger postings invert each original entry's direction while preserving its ledger account mapping (`CASH_CLEARING` or `CUSTOMER-<accountId>`). Customer account balance deltas are computed from the original customer entries; ACTIVE and SUSPENDED accounts are permitted, while a reversal that would make any account negative or exceed `NUMERIC(19,2)` precision is rejected with HTTP 409 before writes.
- Unit tests cover deposit, withdrawal, and transfer reversals, stable lock ordering, unknown and already-reversed transactions, post-lock duplicate detection, insufficient funds, overflow, unique-constraint conflict mapping, and rejection of reserved `REVERSAL:` client keys across all operation types.
- PostgreSQL-backed service tests cover ACTIVE and SUSPENDED accounts, original history preservation, inverted ledger entries, insufficient funds for deposit and transfer reversals, repeated reversal, unknown transactions, and unchanged database state on failure.
- REST tests cover created reversal responses and `Location`, transaction/history visibility, repeated reversal HTTP 409, suspended-account success, insufficient funds HTTP 409, unknown/invalid identifier HTTP 404/400, and a regression proving a client cannot claim `REVERSAL:<originalId>` as a key to cause an unexpected reversal server error; reserved-key attempts return HTTP 400 and the subsequent reversal returns HTTP 201 with the internal key.
- Concurrency tests hold an account lock while three simultaneous reversal attempts wait, then verify exactly one reversal succeeds, two conflict, balances and ledger counts change once, and original postings remain intact.
- PostgreSQL trigger-based rollback tests inject failures on reversal transaction insert, reversal ledger-entry insert, and account balance update, verifying full rollback of transaction, ledger entries, and balance changes.
- No new Liquibase migration was required; the existing `REVERSAL` type, `reverses_transaction_id` foreign key, and unique reversal constraint support the implementation.

### Verification evidence
- Task 2.1: 17 tests passed across the financial transaction service unit suite, PostgreSQL service integration suite and API exception-handler tests.
- Task 2.2: combined 57 tests passed across transaction service, persistence, REST, account service and account REST suites.
- Task 2.3 latest revision `e39bdaf54f7f879df5d14dcea9969af5dfab63be`:
  - Rollback suite: 6 passed, 0 failures, 0 errors, 0 skipped.
  - Combined relevant transaction suite: 43 passed, 0 failures, 0 errors, 0 skipped.
  - PostgreSQL cleanup confirmed no rollback-test accounts or triggers remain and `CASH_CLEARING` remains intact.
  - `git diff --check` passed.
- Task 3.1 focused transaction suite command: `.\mvnw.cmd -q '-Dtest=FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionRollbackIntegrationTest,TransactionRestControllerTest,FinancialTransactionPersistenceTest' test`.
  - `FinancialTransactionServiceTest`: 16 passed.
  - `FinancialTransactionServiceIntegrationTest`: 9 passed.
  - `FinancialTransactionRollbackIntegrationTest`: 7 passed.
  - `TransactionRestControllerTest`: 7 passed.
  - `FinancialTransactionPersistenceTest`: 15 passed.
  - Combined: 54 tests passed, 0 failures, 0 errors, 0 skipped.
  - PostgreSQL cleanup confirmed no rollback/transaction test accounts or triggers remain, `CASH_CLEARING` remains intact, and pre-existing seeded accounts were left untouched.
  - `git diff --check` passed.
- Task 3.2 focused transaction suite command: `.\mvnw.cmd -q '-Dtest=TransactionRestControllerTest,FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionRollbackIntegrationTest,FinancialTransactionPersistenceTest' test`.
  - `TransactionRestControllerTest`: 14 passed, covering successful transfer creation and response/`Location` headers, persisted balances/transaction/ledger postings, same-account and validation rejections, unknown accounts, suspended accounts, insufficient funds, destination overflow, and no partial writes.
  - `FinancialTransactionServiceTest`: 16 passed.
  - `FinancialTransactionServiceIntegrationTest`: 9 passed.
  - `FinancialTransactionRollbackIntegrationTest`: 7 passed.
  - `FinancialTransactionPersistenceTest`: 15 passed.
  - Combined: 61 tests passed, 0 failures, 0 errors, 0 skipped.
  - PostgreSQL cleanup confirmed no REST/rollback test accounts or `tr_fail_%` triggers remain and `CASH_CLEARING` remains intact.
  - `git diff --check` passed.
- Task 3.3 and Task 4.1 latest focused transaction suite command: `.\mvnw.cmd '-Dtest=FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionPersistenceTest,TransactionRestControllerTest,FinancialTransactionRollbackIntegrationTest,FinancialTransactionConcurrencyTest' test` against PostgreSQL 17:
  - `FinancialTransactionConcurrencyTest`: 4 passed, covering concurrent withdrawals serializing without overdrawing, concurrent opposite-direction transfers preserving balances and balanced ledger entries, concurrent identical same-key requests returning one result and applying effects once, and concurrent same-key mismatched requests allowing one winner while rolling back the loser.
  - `TransactionRestControllerTest`: 17 passed, including missing/blank/oversized key HTTP 400 responses, replay of identical deposit/withdrawal/transfer requests, and HTTP 409 conflicts for key reuse across operation types or payloads.
  - `FinancialTransactionPersistenceTest`: 16 passed, including database rejection of duplicate idempotency keys across operation types.
  - `FinancialTransactionRollbackIntegrationTest`: 7 passed, preserving rollback assertions with explicit client keys.
  - `FinancialTransactionServiceIntegrationTest`: 13 passed, including identical retries for deposit/withdrawal/transfer and mismatched/cross-operation conflicts without duplicate financial effects.
  - `FinancialTransactionServiceTest`: 22 passed, including key validation, canonical fingerprint storage, replay/conflict behavior, duplicate-key race resolution in a fresh read transaction, and rethrow of unrelated integrity failures.
  - Combined: 79 tests passed, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.
  - `git diff --check` passed with only Git line-ending notices for edited files.
- Task 4.2 focused transaction suite command: `.\mvnw.cmd '-Dtest=FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionPersistenceTest,TransactionRestControllerTest,FinancialTransactionRollbackIntegrationTest,FinancialTransactionConcurrencyTest,ApiExceptionHandlerTest' test` against PostgreSQL 17:
  - `ApiExceptionHandlerTest`: 4 passed, including HTTP 404 for unknown transactions and HTTP 400 for invalid argument types.
  - `FinancialTransactionConcurrencyTest`: 4 passed, preserving existing concurrent withdrawal, transfer, and duplicate-key race coverage.
  - `TransactionRestControllerTest`: 21 passed, including transaction detail fields and affected accounts, history across both transfer participants, deterministic `created_at DESC, id DESC` ordering, default page size 20, page/page-size navigation, size 100 acceptance, rejection of size 101/invalid page arguments, and unknown transaction/account HTTP 404 responses.
  - `FinancialTransactionPersistenceTest`: 16 passed.
  - `FinancialTransactionRollbackIntegrationTest`: 7 passed.
  - `FinancialTransactionServiceIntegrationTest`: 14 passed, including detail and account-history read coverage for deposit, withdrawal, and both transfer accounts.
  - `FinancialTransactionServiceTest`: 28 passed, including detail lookup, unknown transaction/account rejection, pagination validation before queries, empty-page handling, and affected-account mapping for create/replay/detail/history responses.
  - Combined: 94 tests passed, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.
- A full `.\mvnw.cmd -q test` run was also attempted, but unrelated customer and account-page tests failed because the shared PostgreSQL database contained pre-existing seeded `Alex Morgan` accounts/customers. All transaction test classes passed; the seeded data was left untouched.
- At Task 4.2 completion, no full Maven `verify` result had been claimed for this Phase 3 implementation stage.
- Task 5.1 focused transaction suite command: `.\mvnw.cmd '-Dtest=FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionPersistenceTest,TransactionRestControllerTest,FinancialTransactionRollbackIntegrationTest,FinancialTransactionConcurrencyTest,ApiExceptionHandlerTest' test` against PostgreSQL 17:
  - `ApiExceptionHandlerTest`: 4 passed.
  - `FinancialTransactionConcurrencyTest`: 5 passed, including three concurrent reversals of the same transaction yielding exactly one success and two conflicts with only one reversal/ledger pair persisted.
  - `TransactionRestControllerTest`: 27 passed, including reversal creation/`Location`, preserved history, repeated reversal HTTP 409, suspended-account reversal success, insufficient funds HTTP 409, unknown/invalid identifier HTTP 404/400, and reserved `REVERSAL:` prefix regression coverage proving collision attempts return HTTP 400 and do not break reversal.
  - `FinancialTransactionPersistenceTest`: 16 passed, including database enforcement of the unique reversal relationship.
  - `FinancialTransactionRollbackIntegrationTest`: 10 passed, including reversal rollback after transaction insert failure, ledger-entry insert failure, and account update failure.
  - `FinancialTransactionServiceIntegrationTest`: 21 passed, including ACTIVE/SUSPENDED reversal success, original transaction/ledger preservation, insufficient funds, repeated reversal, and unknown transaction behavior.
  - `FinancialTransactionServiceTest`: 38 passed, including reversal ledger inversion, stable account locking, validation, conflict mapping, and reserved `REVERSAL:` key rejection.
  - Combined: 121 tests passed, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.
  - PostgreSQL cleanup confirmed no reversal test rows, temporary test customers/accounts, or `tr_fail_%` triggers remain, and `CASH_CLEARING` remains intact.
  - `git diff --check` passed with only Git line-ending notices for edited files.
- Task 5.2 complete financial transaction suite command: `.\mvnw.cmd '-Dtest=FinancialTransactionServiceTest,FinancialTransactionServiceIntegrationTest,FinancialTransactionPersistenceTest,TransactionRestControllerTest,FinancialTransactionRollbackIntegrationTest,FinancialTransactionConcurrencyTest,ApiExceptionHandlerTest' test` against PostgreSQL 17:
  - `ApiExceptionHandlerTest`: 4 passed.
  - `FinancialTransactionConcurrencyTest`: 5 passed, covering concurrent withdrawals, opposite-direction transfers, identical and mismatched idempotency-key races, and duplicate reversal attempts.
  - `TransactionRestControllerTest`: 27 passed, covering deposits, withdrawals, transfers, reversals, idempotency/replay conflicts, validation, transaction detail/history, and unknown-resource responses.
  - `FinancialTransactionPersistenceTest`: 16 passed, including database constraints and unique idempotency/reversal relationships.
  - `FinancialTransactionRollbackIntegrationTest`: 10 passed, including forced failures during deposit, withdrawal, transfer, and reversal persistence.
  - `FinancialTransactionServiceIntegrationTest`: 21 passed, including ledger balancing and rollback/insufficient-fund invariants.
  - `FinancialTransactionServiceTest`: 38 passed, including validation, idempotency resolution, and reversal logic.
  - Combined: 121 tests passed, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.
- Task 5.2 full Maven verification — verified final run executed from IntelliJ against the isolated PostgreSQL database `minicbs_test`:
  - Overall Surefire result: 181 tests run, 0 failures, 0 errors, 0 skipped; BUILD SUCCESS.
  - Maven WAR packaging and Spring Boot repackage completed successfully, producing `target/minicbs-0.0.1-SNAPSHOT.war`.
  - Spring context startup exercised Liquibase migration/validation and Hibernate schema validation (`ddl-auto: validate`) against PostgreSQL, including transaction and ledger schema and constraints.
  - The run included all seven focused transaction/exception suites (121 tests: service, PostgreSQL integration, persistence, REST, rollback, concurrency, and API exception handling) together with the Phase 1/2 customer, account, JSP, and application-context tests.
  - Workspace verification artifacts corroborate the final run: 20 Surefire XML reports under `target/surefire-reports` total 181 tests with 0 failures, 0 errors, and 0 skipped, and `target/minicbs-0.0.1-SNAPSHOT.war` is present.
  - Read-only PostgreSQL verification during Task 5.3 confirmed both `minicbs` and `minicbs_test` exist and existing `minicbs` seeded data was preserved: 5 `Alex Morgan0`–`Alex Morgan4` customers, 5 accounts (IDs 440–444, balance 750.00 each), 6 ledger accounts including `CASH_CLEARING`, 10 financial transactions, and 20 ledger entries; no test records or `tr_fail_%` triggers remain.
  - Historical context: an earlier Task 5.2 attempt against the shared seeded `minicbs` database reached schema validation and passed all transaction tests but failed 14 unrelated Phase 2 tests that assume an empty shared database. The isolated `minicbs_test` run resolved that test-environment blocker without modifying application code, unrelated tests, or seeded data.
- Task 5.3 documentation and OpenSpec verification:
  - Updated `docs/PROGRESS.md`, `openspec/changes/financial-transaction-engine/tasks.md`, `design.md`, and `specs/financial-transactions/spec.md` to record the verified Task 5.2 result, complete Tasks 5.2/5.3, and align OpenSpec documentation with reserved `REVERSAL:` key validation and reversal behavior.
  - `openspec validate --all --strict`: passed (4 items: 3 specs and the financial-transaction-engine change, 0 failed).
  - `openspec doctor`: OpenSpec root reported `ok`; no relationship references declared.
  - `git diff --check`: passed with only Git line-ending notices for edited files.

### Scope notes and unresolved issues
- No unresolved implementation or verification issues remain within Phase 3.
- Full Maven verification requires the isolated empty `minicbs_test` database because Phase 2 customer/account tests assume an empty shared database; running them against the seeded `minicbs` database remains an environment/test-isolation constraint outside Phase 3 scope.
- `DATABASE_LEARNING_PROGRESS.md` was requested for review during Task 5.3 but is not present in the repository or its Git history.
- OpenSpec change archival and independent developer review have not been performed and require explicit approval.

### Remaining Phase 3 work
- [x] 5.1 Compensating transaction reversal and single-reversal enforcement.
- [x] 5.2 Full financial transaction suite and Maven verification against PostgreSQL.
- [x] 5.3 Final Phase 3 documentation update and verification.

### Next recommended task
- Obtain developer approval for independent Phase 3 review and OpenSpec archive. Phase 4 has since started with the now-complete Logging and Audit Infrastructure; see the Phase 4 section for remaining work.

## Phase 4 — Banking Operations

Status: In Progress. The foundational Logging and Audit Infrastructure OpenSpec change is complete and verified; the remaining Phase 4 operations features have not started.

### Completed — Logging and Audit Infrastructure

Status: Complete and verified. OpenSpec change `openspec/changes/phase-4-logging-audit-infrastructure` remains unarchived pending explicit developer approval.

#### Implemented

- **Request correlation:** Added a synchronous servlet filter that accepts valid caller-provided `X-Correlation-ID` headers, generates a UUID when absent, rejects malformed values with HTTP 400 before business processing, propagates the ID on responses, and stores it in SLF4J MDC with guaranteed cleanup after normal and exceptional requests. The value is tracing metadata only and is never treated as actor identity or authorization context.
- **Diagnostic logging:** Established consistent SLF4J/Logback conventions using DEBUG for detailed troubleshooting, INFO for significant successful operations after commit, WARN for expected rejections or operationally useful recoverable conditions, and ERROR for unexpected technical failures. Added safe operation context across customer, account, financial, and centralized exception paths without logging sensitive payloads; unexpected exceptions are logged once at the handling boundary.
- **Persistent audit foundation:** Added Liquibase changeset `004-create-audit-events.yaml` for `audit_events` with event type, entity type/reference, occurrence timestamp, optional actor reference, and optional correlation ID. Added the immutable append-only `AuditEvent` entity, insert/read repository surface with no application update/delete path, and transaction-bound `AuditService` using `Propagation.MANDATORY`, capturing MDC correlation context separately from actor identity and propagating persistence failures.
- **Customer and account audit integration:** Recorded `CUSTOMER_REGISTERED` and `CUSTOMER_UPDATED` for successful customer registration and profile/status updates, and `ACCOUNT_CREATED` and `ACCOUNT_STATUS_UPDATED` for successful account creation and status changes. Business mutations and audit inserts share the same transaction; audit persistence failures roll back customer changes and account plus ledger-account mapping changes.
- **Financial transaction audit integration:** Recorded `DEPOSIT_COMPLETED`, `WITHDRAWAL_COMPLETED`, `TRANSFER_COMPLETED`, and `TRANSACTION_REVERSED` inside the existing financial transaction boundary. Audit insert failures roll back account balances, financial transactions, ledger entries, and audit rows; rejected operations and idempotent replays create no audit events.
- No new logging framework or dependency was introduced, and existing REST/JSP business behavior was preserved.

#### Verification Results

- Full Maven verification: `./mvnw -q verify` against isolated PostgreSQL database `minicbs_test` passed with **236 tests, 0 failures, 0 errors, 0 skipped**.
- Strict OpenSpec validation: `openspec validate --all --strict` passed with **5 passed, 0 failed**.
- PostgreSQL-backed integration coverage verifies correlation ID handling and MDC cleanup, logging behavior, audit schema and append-only persistence, mandatory transaction participation, customer/account/financial audit event correctness, exclusion of reads/rejections/idempotent replays, and rollback of business and audit changes on audit persistence failure.

### Remaining Phase 4 Work

The following agreed Phase 4 features remain not started:

- [ ] Transaction status tracking.
- [ ] Failed transaction investigation.
- [ ] Reconciliation.
- [ ] Operational dashboard.
- [ ] Linux startup, shutdown, health-check, and log-inspection scripts.
- [ ] Troubleshooting documentation.

### Next recommended task

- Obtain developer review and approval for the completed Logging and Audit Infrastructure and its OpenSpec archive; after approval, proceed to the next remaining Phase 4 feature only with explicit developer approval, starting with transaction status tracking.

## Phase 5 — Testing and Final Review

Status: Not Started.

## Technical Decisions

| Decision | Selected Approach |
|---|---|
| Architecture | Modular monolith |
| Backend | Spring Boot |
| Language | Java 17 |
| Build | Maven |
| Packaging | WAR |
| Database | PostgreSQL |
| Web interface | JSP / JSTL |
| Persistence | Spring Data JPA |
| Testing | JUnit 5 / Mockito |

## Development Notes

- Phase 1 foundation and Phase 2 customer/account management are complete.
- Phase 3 financial transaction engine is complete: ledger foundation, deposit/withdrawal and internal transfer service/REST operations, atomic rollback verification, concurrent transaction tests, client idempotency, transaction detail/account history retrieval, and compensating transaction reversal.
- Phase 3 final Task 5.2 verification: full Maven `verify` executed from IntelliJ against isolated PostgreSQL `minicbs_test` passed 181/181 tests with BUILD SUCCESS and successful WAR packaging; `minicbs` seeded data was preserved. Task 5.3 documentation and OpenSpec validation are complete.
- Phase 4 Logging and Audit Infrastructure is complete and verified: full Maven `verify` passed 236/236 tests against isolated PostgreSQL `minicbs_test`, and `openspec validate --all --strict` passed 5/5. Request correlation, diagnostic logging, persistent audit foundation, and customer/account/financial audit integration are implemented; the OpenSpec change remains unarchived pending approval.
- The next step is developer review and approval for the Logging and Audit Infrastructure OpenSpec archive, then explicit approval before starting the remaining Phase 4 operations features (transaction status tracking, failed transaction investigation, reconciliation, operational dashboard, Linux operational scripts, and troubleshooting documentation).
- Foundation startup and health endpoint have been verified.
- All later implementation tasks require explicit developer approval before proceeding.
