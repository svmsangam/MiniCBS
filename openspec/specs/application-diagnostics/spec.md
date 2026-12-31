# application-diagnostics Specification

## Purpose

Defines consistent diagnostic logging and per-request correlation behavior so operators can trace synchronous HTTP operations and their failures without exposing sensitive data.

## Requirements

### Requirement: HTTP requests have a validated correlation identifier
The system SHALL assign each incoming HTTP request a correlation ID, expose it in the response, and make it available to request-scoped diagnostic logs and audit creation.

#### Scenario: Accept a valid caller-provided correlation ID
- **WHEN** an HTTP request includes an `X-Correlation-ID` containing 1 to 128 ASCII letters, digits, periods, underscores, or hyphens
- **THEN** the system uses that value as the request correlation ID and returns it in the `X-Correlation-ID` response header

#### Scenario: Treat a caller-provided correlation ID as tracing metadata only
- **WHEN** a caller supplies a valid `X-Correlation-ID`
- **THEN** the system uses it only to correlate request processing and does not treat it as an authenticated identity, actor identity, authorization input, or proof of who initiated the operation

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

### Requirement: Diagnostic logs use consistent levels and safe operation context
The system SHALL use `DEBUG` for detailed troubleshooting context, `INFO` for significant successful operations, `WARN` for operationally useful expected rejections or recoverable conditions, and `ERROR` for unexpected technical failures. Relevant logs SHALL include safe business-operation context and the request correlation ID without sensitive payloads.

#### Scenario: Log successful business operations at an appropriate level
- **WHEN** an important customer, account, or financial business operation succeeds
- **THEN** its diagnostic summary is logged at `INFO`, with additional troubleshooting details only at `DEBUG` and without credentials, personal data, full account numbers, or unnecessary financial payloads

#### Scenario: Keep expected business rejections distinct from system errors
- **WHEN** a request is rejected for an expected validation, account-state, concurrency, or business-rule reason
- **THEN** any diagnostic log uses `WARN` or a lower appropriate level and does not label or log the rejection as an unexpected `ERROR`

#### Scenario: Log unexpected technical failures with useful details once
- **WHEN** an unexpected technical failure prevents an operation from completing
- **THEN** the system emits one `ERROR` diagnostic record with the exception details and safe operation context, and application layers do not duplicate the same exception log

#### Scenario: Keep diagnostic logs separate from persistent audit records
- **WHEN** the system writes a diagnostic log or persists an audit event
- **THEN** each record retains its separate troubleshooting or business-history purpose, and neither is treated as a substitute for the other
