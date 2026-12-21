# Proposal

## Why

MiniCBS can manage customer profiles but cannot represent the bank accounts those customers own. Account records are the prerequisite for the Phase 3 transaction engine, so this change establishes the account lifecycle and query behavior without implementing money movement.

## What Changes

- Add bank accounts linked to customers, with savings or current type, a server-generated account number, opening time, status, and concurrency version.
- Allow account creation only for an ACTIVE customer; retain account records when a customer later becomes inactive.
- Provide REST and JSP flows to create accounts, view account details, activate or suspend accounts, and retrieve the account balance.
- Initialize newly created accounts with a zero balance. Defer balance-changing operations and ledger integration to Phase 3.
- Treat all account balances as denominated in one system-wide currency; multi-currency accounts and currency conversion are out of scope.

## Capabilities

### New Capabilities
- `account-management`: Account creation, account identity and lifecycle, account lookup, and balance query behavior.

### Modified Capabilities

None.

## Impact

- Adds account entity, repository, service, DTOs, REST and JSP controllers/views, validation, and account-specific errors.
- Adds a Liquibase migration for accounts, account-number uniqueness, customer relationship, type/status constraints, and an initial balance representation consistent with the Phase 3 transaction design.
- Depends on the existing customer profile and database migration setup. No new dependencies are expected.
- Deposits, withdrawals, transfers, ledger entries, transaction idempotency, multi-currency support, account closure, and authentication remain out of scope. A material design risk is how the zero balance is represented so that Phase 3 can later make the ledger the authoritative source without conflicting account balance state.
