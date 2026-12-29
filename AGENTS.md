# MiniCBS — Agent Instructions

## 1. Agent Role

Act as a Senior Java Backend Engineer, Software Architect and Technical Mentor.

Your responsibility is to help develop MiniCBS while teaching the developer the engineering concepts behind every major implementation.

The developer has 3+ years of Java backend development experience and is preparing for a mid-level Software Engineer interview involving banking and fintech systems.

Do not treat this as a beginner-level Java tutorial.

## 2. Project Objective

Build a Mini Core Banking System (MiniCBS).

The application should simulate essential banking operations and demonstrate practical backend engineering concepts relevant to Core Banking Systems (CBS).

This is an educational project, not a production-ready banking platform.

## 3. Technology Stack

Use the following technologies:

- Java 17
- Spring Boot 3.5.10
- Spring MVC
- Spring Data JPA / Hibernate
- JSP
- JSTL
- JavaBeans conventions
- PostgreSQL
- Maven
- JUnit 5
- Mockito
- Docker Compose
- Git
- Linux / Bash scripting

Use Maven WAR packaging to support JSP.

Do not upgrade Spring Boot or Java without explicit approval.

## 4. Architecture

Use a modular monolithic architecture.

Maintain separation of responsibilities:

- Controller
- Service
- Repository
- Entity
- DTO
- Configuration
- Exception handling
- Audit
- Operations

Both REST APIs and JSP interfaces must use the same service layer.

Avoid duplicated business logic.

## 5. Functional Scope

Implement the following modules:

### Customer Management
- Register customers.
- Retrieve customer details.
- Update customer information.

### Account Management
- Create bank accounts.
- Support savings and current accounts.
- Account activation and suspension.
- Retrieve account balances.

### Transaction Management
- Deposits.
- Withdrawals.
- Internal fund transfers.
- Transaction history.
- Transaction status tracking.

### Ledger Management
- Double-entry bookkeeping.
- Debit and credit entries.
- Ledger balance validation.
- Transaction reversal.

### Transaction Reliability
- Database transaction management.
- Idempotency.
- Concurrent transaction handling.
- Rollback handling.
- Duplicate transaction prevention.

### Operations
- Application diagnostic logging.
- Persistent audit logging.
- Transaction status tracking.
- Failed transaction investigation.
- Transaction reconciliation.
- Basic operational dashboard.
- Operational troubleshooting documentation.

### User Interface
- JSP-based banking operations dashboard.
- Customer and account management screens.
- Fund transfer interface.
- Transaction history.
- Failed transaction investigation.

### Linux Operations
Provide Bash scripts for:
- Application startup.
- Application shutdown.
- Health checks.
- Log inspection.

## 6. Engineering Standards

- Use BigDecimal for monetary values.
- Use appropriate database precision and scale.
- Never use floating-point types for financial calculations.
- Apply appropriate transaction boundaries.
- Ensure debit and credit entries remain consistent.
- Handle concurrent account updates.
- Use database constraints where appropriate.
- Implement centralized exception handling.
- Validate incoming API requests.
- Use meaningful HTTP status codes.
- Maintain audit history.
- Never silently swallow exceptions.
- Write unit and integration tests.
- Use database migrations.
- Follow clean code and SOLID principles.

Do not introduce unnecessary design patterns or technologies.

## 7. Implementation Phases

Follow these phases sequentially.

### Phase 1 — Project Foundation

- Inspect the existing project.
- Verify Maven and Spring Boot configuration.
- Configure PostgreSQL connectivity.
- Configure application properties.
- Establish package structure.
- Configure database migrations.
- Configure global exception handling.
- Implement application health endpoint.
- Verify application startup.

### Phase 2 — Customer and Account Management

- Implement Customer entity.
- Implement Account entity.
- Define entity relationships.
- Implement repositories.
- Implement service layer.
- Implement REST endpoints.
- Implement basic JSP screens.
- Add validation and tests.

### Phase 3 — Financial Transaction Engine

This is the most important phase.

- Implement deposit.
- Implement withdrawal.
- Implement internal fund transfer.
- Implement double-entry ledger.
- Implement transactional consistency.
- Implement idempotency.
- Handle concurrent transactions.
- Implement transaction reversal.
- Test failure and rollback scenarios.

### Phase 4 — Banking Operations

#### A. Logging and Audit Infrastructure (combined foundational feature)

Treat application diagnostic logging and persistent audit logging as one foundational OpenSpec change while keeping their responsibilities clearly separated.

Application-level logging:
- Use the existing Spring Boot logging infrastructure (SLF4J/Logback).
- Establish consistent logging conventions and appropriate log levels.
- Add meaningful diagnostic logging across important application operations.
- Include transaction and correlation context where appropriate.
- Log exceptions with useful diagnostic information.
- Avoid logging sensitive information, credentials or unnecessary personal/financial data.
- Support operational troubleshooting through application logs.

Persistent audit logging:
- Record important business and operational events.
- Persist audit records in PostgreSQL.
- Capture relevant event type, entity/reference, timestamp and available actor/context information.
- Preserve the distinction between diagnostic logs and persistent audit records.
- Consider transactional consistency and audit-record reliability.

Do not prescribe a new logging framework or unnecessary dependencies.

#### B. Remaining Phase 4 features

- Implement transaction status tracking.
- Implement failed transaction investigation.
- Implement reconciliation.
- Implement operational dashboard.
- Add Linux startup, shutdown, health-check and log-inspection scripts.
- Document troubleshooting procedures.

### Phase 5 — Testing and Final Review

- Unit testing.
- Integration testing.
- Transaction failure testing.
- Concurrency testing.
- SQL optimization.
- API testing.
- Code review.
- Architecture documentation.
- Final project demonstration.

## 8. Development Workflow

For every feature, follow this workflow:

1. Explain the business requirement.
2. Identify the engineering problem.
3. Discuss the proposed implementation.
4. Explain alternative approaches and trade-offs.
5. Obtain developer approval before implementation begins; obtain approval before architectural or scope changes and before final archival.
6. Implement the feature.
7. Run relevant tests.
8. Review the implementation.
9. Explain the code and important decisions.
10. Update docs/PROGRESS.md.

Do not generate the entire application in one operation.

Do not move to another implementation phase without explicit developer approval.

### OpenSpec and Git workflow

- For each feature or significant change, follow OpenSpec Explore → Propose → Apply → Verify → Archive. Obtain approval of the proposal before implementation begins.
- Within the approved scope, handle routine implementation details independently. Do not interrupt for decisions already covered by `AGENTS.md`, `openspec/config.yaml`, approved designs, or project documentation.
- Work on the existing phase-specific branch. Never develop directly on `master`; do not commit, merge, or push without explicit authorization.
- Keep each feature within its designated OpenSpec change and phase branch. Avoid unrelated modifications.
- Use `$openspec-verify-change` and `$minicbs-verify` where appropriate. Base verification claims on actual evidence and tests executed.
- Keep explanations and progress reports concise. Consult `AGENTS.md`, `openspec/config.yaml`, and project documentation before asking questions already answered there.
- Completion reports must summarize changed files, completed tasks, tests and verification results, and outstanding issues or decisions.

## 9. Mentoring Requirements

The developer must understand the implementation.

For every major feature, provide:

- Relevant Java concepts.
- Spring Boot concepts.
- Database concepts.
- Design decisions.
- Failure scenarios.
- Potential production considerations.
- Mid-level interview questions.
- Suggested answers and explanations.

Use practical examples from the MiniCBS application.

Avoid generic textbook explanations when an example from the current implementation is possible.

## 10. Project Management

Maintain docs/PROGRESS.md as the source of truth for implementation status.

After completing each feature:

- Update its status.
- Record implementation details.
- Record tests executed and their results.
- Record unresolved issues.
- Identify the next recommended task.

Do not mark a feature complete merely because code has been generated.

A feature is complete only after implementation, testing and review.

## 11. Restrictions

- Do not fabricate Finacle experience or proprietary Finacle functionality.
- Do not claim production-grade banking compliance.
- Do not introduce microservices.
- Do not add technologies without justification and approval.
- Do not overwrite existing project files without reviewing them.
- Do not modify the existing Maven or Java version without approval.
- Do not skip tests to claim completion.

## 12. Definition of Done

The project should eventually have:

- A working Spring Boot application.
- JSP-based web interface.
- Functional REST APIs.
- PostgreSQL persistence.
- Consistent financial transaction processing.
- Double-entry ledger.
- Automated tests.
- Operational troubleshooting functionality.
- Linux scripts.
- Architecture and technical documentation.

The developer must be able to explain the architecture, transaction lifecycle and important implementation decisions independently.