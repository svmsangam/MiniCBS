# Design

## Context

See `proposal.md` for motivation and scope, and `specs/customer-management/spec.md` for observable behavior. The current application has no business entities or changesets. Spring Data JPA, Jakarta validation, Liquibase, Spring MVC, JSP/JSTL, and a generic `ProblemDetail` exception handler are already present. Hibernate is configured with `ddl-auto: validate`, so the database migration must create the schema before the application starts.

## Goals / Non-Goals

**Goals:**
- Keep customer behavior in one service layer used by both REST and JSP controllers.
- Keep persistence constraints, request validation, API errors, status values, timestamps, and concurrency behavior aligned with the capability spec.
- Keep customer identifiers stable and independent of mutable or shared contact data.

**Non-Goals:**
- Add search/listing, deletion, KYC verification, date of birth, identity-document data, account relationships, authentication, authorization, or audit history.
- Add dependencies, change the existing runtime stack, or build production security claims.

## Decisions

1. **Use the existing modular-monolith layers.** Add a `customer` module with an entity/repository, request and response DTOs, a service, a REST controller, and a JSP controller. Both controllers call the same service; the JSP flow does not call the REST endpoint internally. This keeps business behavior in one place while allowing HTTP and HTML-specific response handling.

2. **Use a generated database identifier; contact values are not identity keys.** Use a generated `Long` primary key as the stable API resource identifier. Store required given/family names (maximum 100 characters), optional middle name (100), optional free-text address (500), optional email (254), and optional phone number (32). Validate email syntax when present; do not impose a phone format that rejects international forms. Do not make email or phone unique: either may be shared or changed, and neither reliably identifies a customer. Duplicate contact values therefore remain valid.

   Alternative considered: using email or phone as a unique key. That would reject shared family contacts and make updates to mutable contact details affect identity. A human-readable customer number can be added separately if later account workflows require it; it is not needed for this slice.

3. **Represent status explicitly and manage timestamps on the server.** Persist status as the exact values `ACTIVE` or `INACTIVE`, constrain the database column to those values, and assign `ACTIVE` server-side on registration. A registration request containing any `status` property is rejected with `400 Bad Request`; status can be changed between the two values only through customer updates. Updates may switch either way; inactive records remain retrievable and editable. Store `createdAt` and `updatedAt` as UTC instants. Set both on creation; preserve `createdAt` and refresh `updatedAt` on a successful update. Use an application `Clock` (system UTC in production, controllable in tests) so clients cannot supply timestamps and tests can verify behavior deterministically. These timestamps are not an actor audit trail.

4. **Use optimistic locking with a version token.** Optimistic locking is appropriate for occasional profile edits: it avoids silently losing one user's changes without adding a lock manager or serializing normal reads. Add a JPA `@Version` field backed by a database version column. Return the current version in responses and require it in `PUT` requests. Handle two distinct conflict points. First, compare the request version with the loaded profile before applying changes; if it is already stale, return `409 Conflict` without writing. Second, if another transaction updates the profile after load, rely on JPA `@Version` at flush/commit to detect the race, translate that persistence conflict to `409 Conflict`, and preserve the winning profile.

   Alternative considered: last-write-wins. It is simpler but silently discards valid edits when two clients update the same profile. Pessimistic locking adds unnecessary lock contention and complexity for this low-contention profile workflow. `@Version` is a small, dependency-free fit for the educational system and provides a concrete concurrency example without confusing customer-record concurrency with the later financial transaction engine.

5. **Create one Liquibase table and align JPA validation with it.** Add a `customers` table with an identity primary key; required given/family columns; nullable middle name, address, email, and phone columns with the spec lengths; a constrained status column; non-null UTC timestamp columns; and a non-null version column. Add no unique constraints on contact values. Include a rollback that drops the table and document that rollback discards customer rows. Keep Hibernate at `validate` so schema drift fails at startup rather than being silently altered.

6. **Keep the REST contract explicit and map expected failures separately from unexpected failures.** Use `POST /api/customers`, `GET /api/customers/{id}`, and full-replacement `PUT /api/customers/{id}`. Return `201 Created` plus `Location` on creation, and `200 OK` on reads and updates. Return `400 Bad Request` for invalid fields/status and for any `status` property supplied on registration, `404 Not Found` for unknown IDs, and `409 Conflict` for either stale-version conflict point, using `ProblemDetail` responses. Keep response DTOs separate from JPA entities. Add focused handlers to the existing advice for validation, customer-not-found, and optimistic-lock conflicts; preserve generic 500 handling for unexpected exceptions. Creation rejects a client-supplied status and the service assigns `ACTIVE` plus initial timestamps/version; update requests supply the current version and may change status, but not the generated ID or timestamps.

   Alternative considered: returning generic 500 responses for all exceptions. The current advice does that today, but it would contradict the specified validation, not-found, and conflict behavior.

7. **Render customer pages through JSP controllers that share the service.** Place views under `src/main/webapp/WEB-INF/jsp/customers/`. Provide registration, details, and edit flows. Use Post/Redirect/Get after successful form submissions; on validation failure, re-render the form with field feedback. Include status controls on edit pages, display server-managed timestamps, and carry the version in a hidden form field. A stale form must show a conflict and reload guidance rather than overwrite newer values.

8. **Treat profile data as synthetic and local-only.** No authentication or authorization dependency exists and adding one is outside this proposal. The endpoints and pages must not be exposed as a secure customer-data system; use synthetic local development records only. Before any real-data or public deployment, access control and security review require a separate approved change.

9. **Verify each behavior with the existing test stack.** Add service unit tests for field validation, defaults, timestamps, status updates, and IDs; persistence/API integration tests for the migration, status constraints, duplicate contacts, CRUD status codes, and stale-version conflicts; and MVC tests for JSP rendering, form validation, status selection, and stale-form feedback. Test separately (a) a submitted version already stale when the service loads the profile and (b) a concurrent update after load that fails through JPA `@Version`; verify each API outcome is `409 Conflict` and the winning data remains intact. Run database-dependent checks against PostgreSQL. No transaction-ledger or idempotency tests apply to this feature.

## Risks / Trade-offs

- [Risk] Customer names, address, and contact details are personal information, while current pages and APIs are unauthenticated. -> Restrict this educational feature to synthetic local data and keep public/real-data use explicitly out of scope; design access control before such use.
- [Risk] A rollback drops profile rows. -> Keep rollback available for local development and warn against using it where customer data must be retained.
- [Trade-off] Optional, non-unique contact fields avoid rejecting shared contacts but cannot identify or deduplicate a person. -> Use the generated ID for retrieval and defer identity-proofing/deduplication to a separately scoped customer-identity design.
- [Trade-off] Optimistic locking makes stale clients handle a conflict instead of silently overwriting data, at the cost of sending a version token and handling `409 Conflict`. -> Include the token in API and JSP edit flows and test both pre-existing stale versions and commit-time races.
- [Limitation] Profile updates have no actor-level audit history. -> Keep audit logging out of this slice as approved; the timestamps only describe when the profile was created and last updated.

## Migration Plan

1. Add a Liquibase changeset creating `customers` with identity, profile, status, timestamp, and version columns plus constraints; include a rollback that drops the table.
2. Implement and test persistence, service, REST, and JSP layers in the existing WAR application.
3. Start against PostgreSQL, let Liquibase create the table, verify Hibernate schema validation, and run unit/integration tests including two-update optimistic-lock coverage.
4. If reverting locally, run the changeset rollback only when deleting customer rows is acceptable; otherwise preserve the schema/data and roll forward with a corrective migration.

No application configuration or dependency migration is needed.
