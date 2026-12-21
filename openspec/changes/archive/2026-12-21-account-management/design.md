# Design

## Context

See proposal.md for motivation and scope. The customer module already establishes the package-by-feature structure, DTO validation, a transactional service shared by REST and JSP controllers, Liquibase migrations, RFC 9457-style API errors, and `@Version` optimistic locking. Customer status is mutable, so account opening must check status as part of the creation transaction.

## Goals / Non-Goals

**Goals:**

- Extend the existing customer profile model with a one-to-many customer/account relationship.
- Keep REST and JSP behavior in one account service and expose reliable account identity and lifecycle state.
- Define an account balance representation that Phase 3 can update consistently with ledger entries.

**Non-Goals:**

- Money movement, ledger posting, overdrafts, fees, interest, account closure, customer/account search, authentication, or authorization.
- Claims of production banking controls or regulatory compliance.

## Decisions

### Account aggregate and customer relationship

Create an account entity with a mandatory many-to-one association to customer. The account owns its immutable generated account number, type (`SAVINGS` or `CURRENT`), status (`ACTIVE` or `SUSPENDED`), balance, opened/updated timestamps, and JPA version. Use a foreign key and database check constraints, and a unique constraint on account number. Customer deletion is not part of this feature; do not cascade account deletion from a customer.

A create request contains only the customer identifier and account type. Registration fields such as status, number, balance, timestamps, and version are server managed. The service checks that the customer exists and is ACTIVE within the creation transaction. Use a pessimistic write lock on the customer row for this check so a concurrent customer deactivation cannot commit between eligibility validation and account creation. This makes the activation policy deterministic; the trade-off is brief serialization of account creation and customer status changes for one customer.

### Account number generation

Generate account numbers from a PostgreSQL sequence and format the sequence value as a stable opaque string (for example, a fixed `ACC` prefix plus zero-padded digits). Never derive the number from a customer ID or accept it from a client. PostgreSQL sequence allocation is concurrent-safe and does not require a check-then-insert loop; gaps after rollback are expected and harmless. A unique constraint remains the final integrity guard. The exact width/prefix is an internal format choice, not a promise of a production account-numbering scheme.

### Balance representation and later ledger integration

Store the current balance as `NUMERIC(19,2)` and map it to `BigDecimal`, initialized to `0.00`. Return a normalized decimal amount in account details and the dedicated balance response. Account-management operations never alter the balance.

All balances use one system-wide currency. Do not add a per-account currency field, accept currency selection in account requests, or perform currency conversion. The specific currency designation is outside this feature's scope; amounts are interpreted in the same system currency throughout MiniCBS.

When Phase 3 is implemented, the balance column is a transactionally maintained account balance projection: every deposit, withdrawal, transfer, or reversal must update it in the same database transaction as the corresponding balanced ledger entries. The ledger remains the auditable source for reconciliation; do not permit an independent balance update endpoint. An alternative is calculating each balance from ledger rows, but that would require ledger infrastructure in this phase and make the requested balance query unavailable until Phase 3. The projection creates a dual-representation consistency obligation that must be covered by transaction and reconciliation tests later.

### Lifecycle and concurrency

Use `ACTIVE` at creation and permit only `ACTIVE` and `SUSPENDED`. Status updates require the current version, update `updatedAt`, and use JPA optimistic locking so concurrent updates cannot silently overwrite each other. Account number, owner, and type are immutable through this API. Activating an account also requires its customer to be ACTIVE; check this in the status-update transaction while locking the customer row, and reject activation with `409 Conflict` otherwise. Status changes preserve the balance. Account operations must not delete the record or cascade changes to the customer.

### API and JSP flow

Expose `POST /api/accounts`, `GET /api/accounts/{id}`, `GET /api/accounts/{id}/balance`, and `PUT /api/accounts/{id}/status` with a status and expected version. Return `201 Created` plus `Location` on creation, `200 OK` on reads/updates, `400` for malformed or unsupported input including client-selected currency, `404` for missing customer/account, and `409` for inactive-customer account creation or activation, or a stale update. Keep response DTOs separate from entities.

Add JSP pages for account creation and account details/status changes. Both controllers call the same service. For form validation errors, render the form with field feedback; for a stale status version, reload current data and show conflict guidance, following the customer JSP pattern. Do not add a customer picker/search page; account creation may accept a customer ID and explain the ID field in the form.

### Database migration

Add a new Liquibase changeset after the customer table changeset. Create an accounts table with identity primary key, customer foreign key, unique account number, constrained type and status, `NUMERIC(19,2)` balance with zero default and nonnegative check, timezone-aware timestamps, and non-null version defaulting to zero. Create the account-number sequence as part of the migration and define rollback for both table and sequence. Hibernate remains in validate mode.

## Risks / Trade-offs

- [Balance projection can diverge from ledger entries] → Phase 3 must update balance and ledger atomically and add reconciliation coverage; no independent balance mutation is exposed.
- [Account-number format may be mistaken for a real bank convention] → Treat it as an opaque educational identifier and keep the format internal.
- [Customer row locking may briefly serialize operations] → Lock only during account creation and keep the transaction short.
- [Suspended-account transaction policy is deferred] → Phase 3 must reject debit and transfer operations on suspended accounts and define explicitly whether deposits are allowed before implementing transaction endpoints.

## Migration Plan

Apply the additive Liquibase changeset after the existing customer changeset. Existing customers are unchanged and existing databases gain an empty accounts table and sequence. Rollback drops the new accounts table and sequence; no existing table data is rewritten. Run schema validation and PostgreSQL-backed account tests after applying the migration.

## Open Questions

None that change the current behavior contract or implementation approach. Phase 3 must resolve the suspended-account transaction policy before transaction behavior is specified.
