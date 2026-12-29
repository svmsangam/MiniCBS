# Spec Delta

## Purpose

Defines consistent diagnostic logging and per-request correlation behavior so operators can trace synchronous HTTP operations and their failures without exposing sensitive data.

## ADDED Requirements

### Requirement: HTTP requests have a validated correlation identifier
The system SHALL assign each incoming HTTP request a correlation ID, expose it in the response, and make it available to request-scoped diagnostic logs and audit creation.

#### Scenario: Accept a valid caller-provided correlation ID
- **WHEN** an HTTP request includes an `X-Correlation-ID` containing 1 to 128 ASCII letters, digits, periods, underscores, or hyphens
- **THEN** the system uses that value as the request correlation ID and returns it in the `X-Correlation-ID` response header

#### Scenario: Generate a correlation ID when the request has no correlation header
- **WHEN** an HTTP request has no `X-Correlation-ID` header
- **THEN** the system generates a UUID, uses it as the request correlation ID, and returns it in the `X-Correlation-ID` response header

#### Scenario: Reject a malformed caller-provided correlation ID
- **WHEN** an HTTP request includes an `X-Correlation-ID` that is blank, longer than 128 characters, or contains characters outside the accepted set
- **THEN** the system does not process the requested business operation, returns `400 Bad Request`, and returns a newly generated correlation ID in the response header

### Requirement: Diagnostic logs carry isolated request context
The system SHALL make the current request correlation ID available to relevant synchronous diagnostic log statements and SHALL prevent request context from leaking to later requests handled by the same thread.

#### Scenario: Include correlation ID in relevant diagnostic logs
- **WHEN** the system writes a diagnostic log for an HTTP request operation or its failure
- **THEN** the log entry includes that request's correlation ID and contains no credentials or unnecessary personal or financial payload data

#### Scenario: Clear request context after normal processing
- **WHEN** an HTTP request completes normally and the servlet thread is reused for another request
- **THEN** the second request's diagnostic logs contain only its own correlation ID and no context from the first request

#### Scenario: Clear request context after exceptional processing
- **WHEN** an HTTP request exits through an exception and the servlet thread is reused for another request
- **THEN** the next request's diagnostic logs contain only its own correlation ID and no context from the exceptional request

