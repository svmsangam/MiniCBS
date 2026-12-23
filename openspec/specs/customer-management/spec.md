# customer-management Specification

## Purpose

Defines observable behavior for registering, retrieving, and updating basic customer profiles in MiniCBS. Profiles include optional address and middle name, status, timestamps, and concurrency tokens, while excluding KYC verification.

## Requirements

### Requirement: Customers can be registered
The system SHALL create customer profiles with required names, optional contact/address details, a generated immutable identifier, an initial status, timestamps, and a concurrency version.

#### Scenario: Register a customer with valid details
- **WHEN** a client submits `POST /api/customers` with valid `firstName` and `lastName` and optional `middleName`, `address`, `email`, and `phoneNumber`
- **THEN** the system returns `201 Created` with a `Location` for the new customer and persists the submitted profile with its identifier, `ACTIVE` status, `createdAt`, `updatedAt`, and version

#### Scenario: Reject a client-supplied registration status
- **WHEN** a client submits `POST /api/customers` with any `status` property
- **THEN** the system returns `400 Bad Request` and creates no customer; registration status remains server-assigned

#### Scenario: Reject invalid registration details
- **WHEN** a client submits a missing, blank, or over-limit first or last name, a middle name longer than 100 characters, an address longer than 500 characters, an invalid email address, an email longer than 254 characters, or a phone number longer than 32 characters
- **THEN** the system returns `400 Bad Request` with a validation problem response and creates no customer

#### Scenario: Accept profile fields at their maximum lengths
- **WHEN** a client submits names or middle name of 100 characters, an address of 500 characters, a valid email of 254 characters, or a phone number of 32 characters
- **THEN** the system accepts those fields, subject to the other validation rules

#### Scenario: Allow customers to share contact details
- **WHEN** a client registers a customer using an email address or phone number already used by another customer
- **THEN** the system allows the registration because contact details are not unique identifiers

#### Scenario: Initialize status and timestamps
- **WHEN** a customer is registered without a `status` property
- **THEN** the service assigns `ACTIVE`, sets `createdAt` and `updatedAt`, returns its initial version, and does not accept client-supplied timestamps or version

### Requirement: Customers can be retrieved by identifier
The system SHALL return a customer's identity, address, contact details, status, timestamps, and current concurrency version when addressed by its identifier.

#### Scenario: Retrieve an existing customer
- **WHEN** a client submits `GET /api/customers/{id}` for an existing customer
- **THEN** the system returns `200 OK` with the customer's identifier, first name, middle name, last name, address, email, phone number, status, `createdAt`, `updatedAt`, and version

#### Scenario: Retrieve a customer that does not exist
- **WHEN** a client submits `GET /api/customers/{id}` for an unknown identifier
- **THEN** the system returns `404 Not Found` with a not-found problem response

#### Scenario: Retrieve an inactive customer
- **WHEN** a client retrieves a customer whose status is `INACTIVE`
- **THEN** the system returns its profile and `INACTIVE` status without deleting or hiding the record

### Requirement: Customer profiles can be updated with optimistic concurrency
The system SHALL replace editable profile fields only when the update carries the current version, retain server-managed identity and creation time, and reject stale concurrent updates.

#### Scenario: Update an existing customer with its current version
- **WHEN** a client submits a valid complete profile and current version using `PUT /api/customers/{id}`
- **THEN** the system returns `200 OK`, retains the identifier and `createdAt`, updates `updatedAt`, returns the new version, and saves the supplied profile and status

#### Scenario: Reject invalid profile updates
- **WHEN** a client submits invalid fields or a status other than `ACTIVE` or `INACTIVE` using `PUT /api/customers/{id}`
- **THEN** the system returns `400 Bad Request` with a validation problem response and leaves the stored profile, status, timestamps, and version unchanged

#### Scenario: Update a customer that does not exist
- **WHEN** a client submits `PUT /api/customers/{id}` for an unknown identifier
- **THEN** the system returns `404 Not Found` with a not-found problem response and creates no customer

#### Scenario: Reject a version that is stale when the customer is loaded
- **WHEN** a client submits `PUT /api/customers/{id}` with an expected version different from the version loaded for the customer
- **THEN** the system returns `409 Conflict` with a conflict problem response and does not modify the profile

#### Scenario: Reject a concurrent modification after the customer is loaded
- **WHEN** a client submits `PUT /api/customers/{id}` with the version current at load time but another transaction commits an update before this update commits
- **THEN** JPA `@Version` detects the conflict, the API returns `409 Conflict`, and the newer profile is not overwritten

#### Scenario: Change status between active and inactive
- **WHEN** a client updates a customer using the current version and sets status to `ACTIVE` or `INACTIVE`
- **THEN** the system stores that status while retaining the customer record and its identifier

### Requirement: Customer JSP screens support basic profile tasks
The system SHALL provide JSP screens to register a customer, view its details, and edit its profile using the same validation and update-conflict behavior as the REST interface.

#### Scenario: Register or edit a profile through JSP
- **WHEN** a user submits valid details through the customer JSP interface
- **THEN** the system saves the profile, defaults a new profile to `ACTIVE`, and presents its details and server-managed timestamps

#### Scenario: Correct invalid profile details through JSP
- **WHEN** a user submits invalid details through the customer JSP interface
- **THEN** the system presents validation feedback and does not create or partially update a customer

#### Scenario: Submit a stale customer edit through JSP
- **WHEN** a user submits an edit form carrying an outdated customer version
- **THEN** the system preserves the stored profile and presents a conflict message with guidance to reload the current profile
