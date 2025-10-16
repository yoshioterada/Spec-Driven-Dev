# User Management Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The User Management Service is the authoritative system of record for customer and staff profiles.
It orchestrates profile creation, verification, updates, disablement, logical deletion, and anonymization.
The service manages RBAC role assignments for `customer`, `staff`, `admin`, and `support`, including elevated role approvals under feature flag control.
It stores consent and communication preferences, tracks impersonation guardrails, and emits audit-grade events for every mutation.
Authentication tokens remain outside its scope, yet the service normalizes claims data that other services consume for authorization checks.

### 1.2 Architectural Principles

- Enforce least data retention by separating optional marketing attributes from required identity fields.
- Guarantee auditability with immutable event streams and hash-based before or after snapshots.
- Apply strict RBAC consistency rules so role changes are idempotent and propagated to caches quickly.
- Honor privacy by design by masking, hashing, or encrypting sensitive attributes at rest and in transit.
- Maintain backward-compatible APIs and events through additive evolution and schema contracts.
- Use feature flags such as `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` to gate operational experiments safely.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Core implementation using virtual threads for batch anonymization |
| Framework | Spring Boot 3.5.6 | REST layer, configuration management, actuator endpoints |
| Persistence | PostgreSQL 16 (user schema) | Profile, role assignment, consent, and outbox tables |
| Cache | Redis 7.2 | Minimal profile projection cache and idempotency ledger |
| Messaging | Azure Service Bus Premium | Publishes `user.*` events and consumes config broadcasts |
| Batch Processing | Spring Batch + Virtual Threads | Drives anonymization and reconciliation jobs |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Traces, metrics, and structured JSON logs |
| Secrets | Azure Key Vault + Managed Identity | Protects encryption keys, signing seeds, and DB credentials |
| Feature Flags | Azure App Configuration | Controls dual approval workflow, anonymization experiments |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, security scanning, deployment automation |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The service relies on transactional outbox publishing to share profile and role lifecycle events with downstream consumers.
Command handlers persist aggregate updates and enqueue domain events in the same transaction.
A background dispatcher forwards pending events to Azure Service Bus topics dedicated to the User context.
Consumers such as Notification, Analytics, and Authentication react asynchronously to maintain eventual consistency without blocking user flows.

```mermaid
graph TD
  C[Client or Admin UI] -->|REST Command| Svc[User Management Service]
  Svc -->|Persist + Outbox| DB[(PostgreSQL)]
  DB --> Pub[Outbox Publisher]
  Pub -->|Service Bus Topics| Bus[(Azure Service Bus)]
  Bus --> Notif[Notification Service]
  Bus --> Auth[Authentication Service]
  Bus --> Analytics[Analytics Service]
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| User Management Service | Profile Ledger | Authoritative demographics, preferences, anonymization state | `profile`, `profile_contact`, `profile_preference` |
| User Management Service | Role Assignment Ledger | Stores RBAC role grants and approvals | `role_assignment`, `role_approval`, `role_audit` |
| User Management Service | Outbox Log | Durable domain event storage | `outbox_event` |
| Authentication Service | Session Cache | Token state and MFA enrollment data | Reference to userId only |
| Notification Service | Preference Projection | Cached opt in or opt out state for dispatch | Derived read model |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Identity.User.SessionEstablished` | Authentication Service | `userId`, `sessionId`, `issuedAt`, `deviceHash` | Updates `last_authenticated_at` projections with throttled writes |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value`, `changedAt` | Refreshes in memory flag cache and emits internal application event |
| `Notification.ContactChannel.Bounced` | Notification Service | `userId`, `channel`, `reason`, `occurredAt` | Marks contact channel as unverified and schedules verification |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `User.Profile.Created` | Topic `user.profile.v1` | `userId`, `locale`, `marketingOptIn`, `createdAt`, `version` | After successful profile creation commit |
| `User.Profile.Updated` | Topic `user.profile.v1` | `userId`, `changedFields`, `locale?`, `marketingOptIn?`, `version` | After any profile mutation |
| `User.Profile.Disabled` | Topic `user.account.v1` | `userId`, `disabledAt`, `reasonCode`, `byActor` | When profile is disabled |
| `User.Profile.Anonymized` | Topic `user.profile.v1` | `userIdHash`, `anonymizedAt`, `anonymizationBatchId` | Post anonymization job |
| `User.RoleAssignment.Granted` | Topic `user.role.v1` | `userId`, `role`, `grantedAt`, `grantedBy`, `version` | After role grant approval completes |
| `User.RoleAssignment.Revoked` | Topic `user.role.v1` | `userId`, `role`, `revokedAt`, `revokedBy`, `version` | After role removal |
| `User.RoleAssignment.PendingApproval` | Topic `user.role.v1` | `userId`, `role`, `requestedBy`, `requestedAt`, `approvalWindow` | When dual approval workflow initiates |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The service follows a hexagonal layering approach.
HTTP controllers validate requests, enforce idempotency headers, and pass commands to application services.
Application services coordinate domain logic, check policies, and persist aggregates through repositories that encapsulate PostgreSQL access.
Infrastructure adapters handle outbox persistence, Redis caching, and Service Bus publishing, keeping domain logic isolated from technology concerns.

```mermaid
graph TD
  Controllers --> AppServices
  EventConsumers --> AppServices
  AppServices --> DomainServices
  DomainServices --> Repos[Repositories]
  DomainServices --> Cache[(Redis)]
  Repos --> DB[(PostgreSQL)]
  AppServices --> Outbox[Outbox Writer]
  Outbox --> Publisher[Service Bus Publisher]
```

### 3.2 Inter-Component Interaction

Commands such as profile updates or role grants pass through orchestrating application services.
These services invoke domain policies that enforce version checks, approval gates, and consent rules.
Persistence logic applies optimistic locks and writes outbox records within the same transaction.
Redis caches invalidate or refresh after successful commits.
Asynchronous publishers pick up the outbox entries, while query services return read optimized projections without touching command state.

```mermaid
graph TD
  Client --> Controller
  Controller --> CommandService
  CommandService --> DomainPolicy
  DomainPolicy --> Repo
  Repo -->|save with version| DB
  DomainPolicy --> CacheInvalidator
  CommandService --> OutboxWriter
  OutboxWriter --> EventPublisher
  EventPublisher --> ServiceBus
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Entities capture profile state, contact channels, preferences, and role assignments with version counters to support optimistic locking.
Domain events attach to aggregates when state changes, reinforcing auditability and supporting outbox publishing.

```mermaid
classDiagram
  class Profile {
    +ULID id
    +String locale
    +Boolean marketingOptIn
    +OffsetDateTime createdAt
    +OffsetDateTime updatedAt
    +OffsetDateTime disabledAt
    +String disabledReason
    +boolean anonymized
    +long version
    +applyUpdate(ProfilePatch)
    +disable(String reason, Actor actor)
  }
  class ProfileContact {
    +ULID profileId
    +ContactType type
    +String valueCipher
    +boolean verified
    +OffsetDateTime lastVerification
  }
  class RoleAssignment {
    +ULID profileId
    +String role
    +OffsetDateTime grantedAt
    +String grantedBy
    +boolean pendingApproval
    +OffsetDateTime revokedAt
    +long version
  }
  class OutboxEvent {
    +ULID id
    +String type
    +OffsetDateTime occurredAt
    +String payloadJson
    +boolean published
  }
  Profile "1" -- "0..*" ProfileContact
  Profile "1" -- "0..*" RoleAssignment
  Profile --> OutboxEvent
```

#### 4.1.2 Service Classes

Application services orchestrate workflows, while domain services encapsulate policy checks for consent, approval, and anonymization sequencing.
Adapters integrate with Redis caches, Service Bus publishers, and feature flag clients.

```mermaid
classDiagram
  class ProfileCommandService {
    +ProfileDto create(CreateProfileCommand)
    +ProfileDto update(UpdateProfileCommand)
    +void disable(DisableProfileCommand)
    +void anonymize(ProfileId)
  }
  class RoleAssignmentService {
    +void grant(RoleGrantCommand)
    +void revoke(RoleRevokeCommand)
    +void approve(RoleApprovalCommand)
  }
  class ProfilePolicyService {
    +void ensureEditable(Profile)
    +void enforceConsentRules(Profile, ProfilePatch)
    +void verifyVersion(Profile, long expectedVersion)
  }
  class RolePolicyService {
    +void requireDualApproval(RoleGrantCommand)
    +void validateRoleTransition(RoleAssignment, RoleGrantCommand)
  }
  ProfileCommandService --> ProfilePolicyService
  ProfileCommandService --> ProfileRepository
  ProfileCommandService --> OutboxService
  RoleAssignmentService --> RolePolicyService
  RoleAssignmentService --> RoleAssignmentRepository
  RoleAssignmentService --> OutboxService
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with Authentication Service

```mermaid
sequenceDiagram
  participant Auth as Authentication Service
  participant Bus as Service Bus
  participant UserSvc as User Management Service
  participant Repo as ProfileRepository
  Auth->>Bus: Identity.User.SessionEstablished
  Bus->>UserSvc: Consume event
  UserSvc->>Repo: updateLastAuthenticatedAt(userId)
  Repo-->>UserSvc: success
  UserSvc->>Cache: set user:lastAuthAt TTL 1h
```

#### 4.2.2 Interaction Sequence with Notification Service

```mermaid
sequenceDiagram
  participant UserSvc as User Management Service
  participant Repo as ProfileRepository
  participant Outbox as OutboxWriter
  participant Bus as Service Bus
  participant Notif as Notification Service
  UserSvc->>Repo: save(profile update)
  Repo-->>UserSvc: success
  UserSvc->>Outbox: enqueue User.Profile.Updated
  Outbox-->>Bus: publish batch
  Bus-->>Notif: deliver event
  Notif->>Cache: invalidate notification preference cache
```

## 5. ER Diagram Design

The schema separates sensitive contact information, role assignments, and preferences to reduce blast radius during anonymization.
Outbox and audit tables provide durable evidence of all changes and support eventual publication.

### 5.1 Database Design

```mermaid
erDiagram
  PROFILE ||--o{ PROFILE_CONTACT : has
  PROFILE ||--o{ PROFILE_PREFERENCE : has
  PROFILE ||--o{ ROLE_ASSIGNMENT : has
  PROFILE ||--o{ OUTBOX_EVENT : emits
  PROFILE {
    ULID id PK
    VARCHAR locale
    BOOLEAN marketing_opt_in
    TIMESTAMPTZ created_at
    TIMESTAMPTZ updated_at
    TIMESTAMPTZ disabled_at
    VARCHAR disabled_reason
    BOOLEAN anonymized
    TIMESTAMPTZ anonymized_at
    BIGINT version
  }
  PROFILE_CONTACT {
    ULID id PK
    ULID profile_id FK
    VARCHAR contact_type
    BYTEA value_cipher
    BOOLEAN verified
    TIMESTAMPTZ last_verification
  }
  PROFILE_PREFERENCE {
    ULID id PK
    ULID profile_id FK
    VARCHAR preference_key
    TEXT preference_value
    TIMESTAMPTZ updated_at
  }
  ROLE_ASSIGNMENT {
    ULID id PK
    ULID profile_id FK
    VARCHAR role
    BOOLEAN pending_approval
    VARCHAR requested_by
    TIMESTAMPTZ requested_at
    VARCHAR approved_by
    TIMESTAMPTZ granted_at
    TIMESTAMPTZ revoked_at
    BIGINT version
  }
  OUTBOX_EVENT {
    ULID id PK
    VARCHAR aggregate_type
    ULID aggregate_id
    VARCHAR type
    JSONB payload
    BOOLEAN published
    TIMESTAMPTZ occurred_at
    INTEGER retry_count
  }
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `profile` | `UNIQUE(lower(email_hash))` in future split table | Prevent duplicate accounts by contact identity |
| `profile` | `INDEX(anonymized, anonymized_at)` | Batch anonymization selection |
| `profile_contact` | `UNIQUE(profile_id, contact_type)` | Enforce single channel record per type |
| `role_assignment` | `UNIQUE(profile_id, role)` | Guarantee one active record per role |
| `role_assignment` | `INDEX(pending_approval, requested_at)` | Efficient dual approval polling |
| `outbox_event` | `INDEX(published, occurred_at)` | Support publisher batching |

## 6. RESTful API Endpoint Design

### 6.1 Profile API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/users` | Creates a new profile with idempotency support | Headers: `Idempotency-Key`; Body: profile fields | `201` profile DTO |
| GET | `/api/v1/users/{userId}` | Retrieves profile with ETag for optimistic updates | Headers: `Authorization`; Path: `userId` | `200` profile DTO |
| PATCH | `/api/v1/users/{userId}` | Applies partial updates enforcing consent rules | Headers: `If-Match`, `Idempotency-Key`; Body: patch ops | `200` updated profile DTO |
| DELETE | `/api/v1/users/{userId}` | Initiates logical deletion and anonymization pipeline | Headers: `Authorization`; Path: `userId` | `202` accepted |
| POST | `/api/v1/users/{userId}/disable` | Disables user account with reason | Body: `reasonCode`, `actor` | `204` |

### 6.2 Role Assignment API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/users/{userId}/roles` | Grants role with optional dual approval | Body: `role`, `requestedBy`, optional `comment` | `202` pending approval or `201` if immediate |
| POST | `/api/v1/users/{userId}/roles/{role}/approve` | Approves pending elevated role | Body: `approvedBy` | `204` |
| DELETE | `/api/v1/users/{userId}/roles/{role}` | Revokes role idempotently | Path: `userId`, `role` | `204` |

### 6.3 Preference API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/users/{userId}/preferences` | Lists communication preferences | Path: `userId`; Query: pagination | `200` list |
| PUT | `/api/v1/users/{userId}/preferences/{key}` | Sets preference value | Body: `value`, `source` | `200` updated preference |
| DELETE | `/api/v1/users/{userId}/preferences/{key}` | Removes preference entry | Path: `userId`, `key` | `204` |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 ProfileResource

Handles profile CRUD, disablement, and anonymization initiation while enforcing headers and security scopes.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createProfile()` | Creates a profile with idempotency key | `CreateProfileRequest` | `ProfileResponse` | Validates schema, invokes command service, returns DTO with ETag |
| `getProfile()` | Retrieves profile projection | `userId` | `ProfileResponse` | Resolves from cache or repository, attaches ETag |
| `patchProfile()` | Applies partial update | `userId`, `ProfilePatchRequest` | `ProfileResponse` | Checks `If-Match`, enforces policies, triggers outbox |
| `deleteProfile()` | Initiates logical delete | `userId`, `DeleteProfileRequest` | `void` | Flags as deleted, schedules anonymization job |
| `disableProfile()` | Disables account | `userId`, `DisableRequest` | `void` | Records reason, emits disable event |

#### 7.1.2 RoleResource

Manages RBAC role grants, approvals, and revocations with feature flag controlled workflows.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `grantRole()` | Initiates or completes grant | `userId`, `RoleGrantRequest` | `ResponseEntity<Void>` | Validates role, checks dual approval requirement, writes outbox |
| `approveRole()` | Approves pending grant | `userId`, `role`, `RoleApproveRequest` | `void` | Confirms pending record, transitions to granted |
| `revokeRole()` | Revokes role | `userId`, `role`, `actor` | `void` | Idempotently marks revoked, emits event |

#### 7.1.3 PreferenceResource

Exposes preference management with audit metadata and rate limiting to prevent abuse.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `listPreferences()` | Returns preferences | `userId`, `PageRequest` | `PreferenceListResponse` | Reads projection, masks sensitive data |
| `upsertPreference()` | Sets preference | `userId`, `key`, `PreferenceRequest` | `PreferenceResponse` | Validates allowed keys, stores value |
| `deletePreference()` | Removes preference | `userId`, `key`, `actor` | `void` | Deletes record, emits update |

### 7.2 Application Service Classes

#### 7.2.1 ProfileCommandService

Coordinates profile create, update, disable, and anonymization operations.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `create()` | Creates profile aggregate | `CreateProfileCommand` | `Profile` | Validates uniqueness, persists profile, enqueues event |
| `update()` | Applies patch | `UpdateProfileCommand` | `Profile` | Enforces policy, saves with optimistic lock, writes outbox |
| `disable()` | Disables account | `DisableProfileCommand` | `void` | Marks disabled, logs audit, emits event |
| `anonymize()` | Performs anonymization | `ProfileId` | `void` | Nulls PII, stores hashed references, emits event |

#### 7.2.2 RoleAssignmentService

Coordinates role lifecycle and dual approval flows.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `grant()` | Creates role grant | `RoleGrantCommand` | `void` | Validates transition, persists pending or granted record, outbox |
| `approve()` | Completes approval | `RoleApprovalCommand` | `void` | Confirms pending entry, transitions to granted |
| `revoke()` | Revokes role | `RoleRevokeCommand` | `void` | Marks revoked, ensures idempotency |

### 7.3 Domain Service Classes

#### 7.3.1 ProfilePolicyService

Encapsulates business rules for profile editing, consent enforcement, and anonymization prerequisites.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `ensureEditable()` | Validates profile can be mutated | `Profile`, `Actor` | `void` | Prevents edits on deleted or anonymized profiles |
| `enforceConsentRules()` | Applies consent validations | `Profile`, `ProfilePatch` | `void` | Blocks unauthorized marketing opt in or out |
| `validateAnonymization()` | Checks anonymization prerequisites | `Profile` | `void` | Ensures no pending legal hold |

#### 7.3.2 RolePolicyService

Enforces RBAC guardrails and dual approval requirements.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `requireDualApproval()` | Determines approval necessity | `RoleGrantCommand`, `FeatureFlagState` | `boolean` | Requires second approver when flag on and elevated role |
| `validateRoleTransition()` | Prevents invalid transitions | `RoleAssignment`, `RoleGrantCommand` | `void` | Ensures no duplicate grants or downgrade of same actor |
| `logApprovalAudit()` | Captures approval audit entry | `RoleApprovalCommand` | `void` | Writes audit row hashed with salt |

### 7.4 Repository Classes

#### 7.4.1 ProfileRepository

Performs CRUD on profile aggregates using optimistic locking and projection queries.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save()` | Persists profile | `Profile` | `Profile` | Uses `version` column with optimistic locking |
| `findById()` | Loads profile or projection | `ProfileId`, `ProjectionType` | `Optional<Profile>` | Supports partial selects to reduce IO |
| `markDeleted()` | Flags profile deleted | `ProfileId`, `Actor` | `int` rows | Updates `deleted` and `deleted_at` fields |

#### 7.4.2 RoleAssignmentRepository

Manages role assignment lifecycle state.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `findActive()` | Retrieves active role | `ProfileId`, `Role` | `Optional<RoleAssignment>` | Uses covering index on `(profile_id, role)` |
| `save()` | Saves role assignment | `RoleAssignment` | `RoleAssignment` | Inserts or updates with optimistic locking |
| `delete()` | Marks revoked | `ProfileId`, `Role`, `Actor` | `int` rows | Updates `revoked_at`, `revoked_by` |

### 7.5 Event Processing Classes

#### 7.5.1 SessionEventConsumer

Processes Authentication events to update profile projections.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `handleSessionEstablished()` | Updates last authentication timestamp | `SessionEstablishedEvent` | `void` | Writes projection, emits metric |
| `handleAuthFailure()` | Optionally records failure | `AuthFailureEvent` | `void` | Flags risk for support follow up |

#### 7.5.2 OutboxPublisherService

Publishes pending domain events with retry semantics.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPending()` | Sends unpublished outbox entries | `batchSize` | `int` count | Uses FIFO ordering, exponential backoff |
| `markPublished()` | Marks entry published | `EventId` | `void` | Sets `published=true`, updates timestamp |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The User Management Service integrates with Authentication, Notification, Analytics, Support, and Logging & Audit services.
Service Bus topics distribute profile and role events, while REST APIs expose authoritative profile queries for privileged consumers.
All integrations propagate correlation headers and enforce least privilege scopes.

```mermaid
sequenceDiagram
  participant Auth as Authentication
  participant UserSvc as User Management
  participant Notif as Notification
  participant Audit as Logging & Audit
  Auth->>UserSvc: GET /users/{id} (claim normalization)
  UserSvc-->>Auth: Profile DTO (hash masked)
  UserSvc->>Notif: Publish User.Profile.Updated via Bus
  UserSvc->>Audit: Append audit log through outbox event
```

Principles of Integration:

1. Propagate `traceparent`, `x-correlation-id`, and hashed `userId` across all calls.
2. Keep events backward compatible and versioned using additive schema changes only.
3. Enforce idempotency on mutating REST endpoints by requiring `Idempotency-Key` headers.
4. Fail closed for privacy-sensitive operations when downstream dependencies are unavailable.
5. Use feature flags to stage risky integrations, with rollback toggles documented in App Configuration.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Profile Update

Profile updates trigger projections and notifications without blocking the user request path.

```mermaid
flowchart TD
  A[PATCH /users/{id}] --> B[Apply Policy Checks]
  B --> C[Persist Profile]
  C --> D[Write Outbox Event]
  D --> E[Publish to user.profile.v1]
  E --> F[Notification Service Updates Templates]
  E --> G[Analytics Service Refreshes Dimension]
```

#### 8.2.2 Integration During Dual Approval Workflow

```mermaid
flowchart TD
  A[Role Grant Request] --> B[Create Pending Approval]
  B --> C[Outbox User.RoleAssignment.PendingApproval]
  C --> D[Service Bus Topic user.role.v1]
  D --> E[Support Workflow Service]
  E --> F[Admin Approver Notification]
  F --> G[Approve Endpoint]
  G --> H[Persist Approval]
  H --> I[Publish User.RoleAssignment.Granted]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Use ULID identifiers to maintain chronological ordering per aggregate.
- Outbox publisher processes events FIFO per `aggregate_id` to avoid reordering.
- Downstream consumers enforce idempotency using event `id` and maintain de duplication caches.

#### 8.3.2 Cache Consistency Management

Redis caches store minimal profile projections and last authentication timestamps.
Cache entries are invalidated immediately after outbox commit to prevent stale reads.
Fallback to database occurs when cache is unavailable, combined with short TTL to balance freshness and cost.

```mermaid
flowchart TD
  A[Profile Update Success] --> B[Emit Application Event]
  B --> C[Delete Redis Key user:profile:{id}]
  C --> D[Publish Outbox Event]
  D --> E[Consumers Rehydrate Their Caches]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `user:profile:{id}` | After profile write commit | Compare cache version with DB version |
| `user:lastAuthAt:{id}` | On session established event | Validate timestamp monotonicity |
| `user:roles:{id}` | After role grant or revoke | Cross check against repository count |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

The service applies standardized retry policies with exponential backoff for transient outbound failures.
For irreversible privacy operations (e.g., anonymization) the service halts and alerts rather than retrying blindly.

- OAuth or Service Bus errors trigger three retries with jitter; persistent failures leave events pending and raise alerts.
- Downstream cache invalidation failures are tolerated; caches will self heal via TTL expiry.
- REST clients receive RFC7807 Problem JSON with redacted details and trace IDs.

#### 8.4.2 Data Repair / Recovery Functions

| Function | Description | Execution Method |
| --- | --- | --- |
| `replay-user-outbox` | Replays unpublished or failed events | Runbook invoking admin CLI |
| `rebuild-profile-cache` | Rehydrates Redis projections from DB | Spring Batch job triggered manually |
| `audit-diff-export` | Exports hashed before or after snapshots for investigation | Scheduled job to Azure Blob |

```mermaid
flowchart TD
  A[Incident Detected] --> B[Run replay-user-outbox]
  B --> C[Check Service Bus Delivery]
  C --> D[Execute rebuild-profile-cache]
  D --> E[Validate Metrics]
  E --> F[Close Incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 New Setup of User Management Service

Initial deployment requires seeding configuration, verifying integrations, and ensuring observability hooks are active.

#### 9.1.1 Initial Configuration Setup

```mermaid
flowchart TD
  A[Provision Infra via Terraform] --> B[Create Entra App Registration]
  B --> C[Deploy Service via FluxCD]
  C --> D[Sync Feature Flags from App Configuration]
  D --> E[Run Smoke Tests (profile create, role grant, anonymization dry run)]
```

Steps:

1. Apply Terraform modules creating PostgreSQL schema, Redis instance, and Service Bus topics.
2. Configure Azure Entra ID permissions for admin consoles and service principals.
3. Deploy Helm release with managed identity and Key Vault references.
4. Run smoke tests covering profile create, role grant, and anonymization dry run.
5. Verify dashboards, metrics, and alert rules for profile latency and event lag.

#### 9.1.2 Enabling Dual Approval Workflow

```mermaid
flowchart TD
  A[Enable FEAT_USER_DUAL_APPROVAL_ROLE_GRANT at 10%] --> B[Deploy workflow service changes]
  B --> C[Send comms to security approvers]
  C --> D[Monitor role approval latency metric]
  D --> E[Gradually roll to 100%]
```

Steps:

1. Enable feature flag to 10% of elevated role requests.
2. Deploy RoleAssignment service changes and update runbooks.
3. Notify security approvers of new workflow requirements.
4. Monitor `user.role.approval.workflow.latency.p95` and abandonment rate.
5. Increase rollout when metrics remain within thresholds.

### 9.2 Mass Account Disablement Operation

Used during security incidents requiring bulk account suspension.

```mermaid
flowchart TD
  A[Security Alert] --> B[Generate affected user list]
  B --> C[Execute bulk disable job]
  C --> D[Service processes disable API]
  D --> E[Publish User.Profile.Disabled events]
  E --> F[Notification Service alerts users]
```

Steps:

1. Security team exports affected ULIDs or hashed identifiers.
2. Run bulk disable job invoking admin API with justification.
3. Service marks profiles disabled and writes audit trail.
4. Outbox publishes `User.Profile.Disabled`; Notification Service informs impacted users.
5. Analytics validates completion and support team monitors follow up tickets.

### 9.5 Integration with Logging & Audit Service

```mermaid
flowchart TD
  A[Profile Mutation] --> B[Generate Audit Payload]
  B --> C[Write Outbox Audit Event]
  C --> D[Publish to Audit Topic]
  D --> E[Logging & Audit Service store immutable record]
```

Steps:

1. Profile mutation triggers audit payload creation with hashed before and after diff.
2. Outbox writer records `Audit.Security.EventLogged` message referencing resource identifiers.
3. Publisher sends event to the audit topic with signature per ADR-0008.
4. Logging & Audit Service persists immutable entry and exposes investigation dashboards.

### 9.x Summary

Operational scenarios emphasize staged rollouts, bulk disablement safety, and deep integration with audit pipelines.
Robust telemetry and feature flags enable rapid yet controlled responses during security or compliance events.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Concurrent profile updates, role grants, and anonymization tasks require coordination to avoid lost updates.
Optimistic locking guards write paths, while Redis based distributed locks protect dual approval state transitions.
Batch anonymization selects rows with `FOR UPDATE SKIP LOCKED` to prevent contention across workers.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| User Management Service | Profile mutations | Optimistic locking with version column |
| User Management Service | Role approval workflow | Redis semaphore per `userId` with short TTL |
| Batch Anonymizer | Anonymization pipeline | Database cursor with `SKIP LOCKED` |

#### 10.1.2 Concurrency Control Implementation Approach

```mermaid
flowchart TD
  A[Incoming Command] --> B[Load Aggregate with Version]
  B --> C[Apply Policy]
  C --> D{Optimistic Lock Success?}
  D -->|No| E[Retry with Backoff]
  D -->|Yes| F[Persist Changes]
  F --> G[Write Outbox]
  G --> H[Commit Transaction]
```

#### 10.1.3 Database-Level Control

Row versions increment on every update, and triggers maintain `updated_at` for auditing.
Role approval tables use check constraints to ensure `approved_by` is not null when `pending_approval` is false.

##### Table Design Extensions

```sql
ALTER TABLE role_assignment
  ADD COLUMN approved_by VARCHAR(64),
  ADD COLUMN approved_at TIMESTAMPTZ,
  ADD CONSTRAINT chk_role_approval
    CHECK ((pending_approval = FALSE AND approved_by IS NOT NULL)
           OR pending_approval = TRUE);
```

##### Atomic Update Query Patterns

```sql
UPDATE profile
SET locale = :locale,
    marketing_opt_in = :marketingOptIn,
    updated_at = now(),
    version = version + 1
WHERE id = :profileId AND version = :expectedVersion;
```

### 10.2 Implementation Class Extensions

#### 10.2.1 ProfileRepositoryExtension

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `updateWithOptimisticLock()` | Updates profile record | `boolean` success | Retries up to three times on `OptimisticLockException` |

#### 10.2.2 RoleApprovalLockService

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `acquireApprovalToken()` | Acquire per user semaphore | `boolean` | Uses Redis `SETNX` with expiry to serialize approvals |

#### 10.2.3 Contention Handling Flow

```mermaid
flowchart TD
  A[Second Approval Request] --> B[Acquire Redis Lock]
  B --> C{Lock Acquired?}
  C -->|No| D[Return 409 Conflict]
  C -->|Yes| E[Process Approval]
  E --> F[Release Lock]
```

### 10.3 Error Handling Strategy

#### 10.3.1 Conflict Error Response Design

Conflict responses leverage RFC7807, redacting personal data while exposing trace IDs for support teams.

```json
{
  "type": "https://errors.skishop.example.com/user/profile/conflict",
  "title": "Profile version conflict",
  "status": 409,
  "detail": "The profile was modified by another process. Please retry with the latest ETag.",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-01b067aa0ba902b7-01"
}
```

### 10.4 Performance Optimization

#### 10.4.1 Distributed Lock Using Redis

Redis locks support the dual approval workflow by preventing concurrent approvals and minimizing race conditions.
Metrics track lock contention and expiry rates to tune TTL settings.

```mermaid
flowchart TD
  A[Approval Request] --> B[Redis Lock Acquire]
  B --> C{Lock Success?}
  C -->|No| D[Fail Fast + Retry Guidance]
  C -->|Yes| E[Complete Approval]
  E --> F[Release Lock]
```

#### 10.4.2 Queuing System

High volume profile updates during migration use bounded executor queues and backpressure to protect downstream systems.
Bulk operations may schedule via Spring Batch with chunk-based commits and pause or resume controls.

```mermaid
flowchart TD
  A[Bulk Update Job] --> B[Chunk Reader]
  B --> C[Task Queue]
  C --> D[Worker Threads]
  D --> E[Database Transactions]
  E --> F[Outbox Writes]
```

## 11 Summary

The User Management Service governs customer and staff profile integrity, RBAC state, and privacy compliance.
Hexagonal layering, transactional outbox publishing, and feature gated workflows protect security and regulatory requirements.
Robust telemetry, audit trails, and recovery procedures uphold operational excellence during peak season and incident response.

## 12 References

### 12.1 Reference Links

| Link Name | URL | Description |
| --- | --- | --- |
| Ski Shop Platform Spec | [design-docs/ski-shop-spec.md](../design-docs/ski-shop-spec.md) | System-wide reference |
| Microservice Template | [template/micro-service-spec-template-en.md](../template/micro-service-spec-template-en.md) | Template guidelines |
| Spring Data Documentation | [docs.spring.io/spring-data](https://docs.spring.io/spring-data/) | Repository reference |
| Azure Service Bus Docs | [learn.microsoft.com/azure/service-bus-messaging](https://learn.microsoft.com/azure/service-bus-messaging/) | Messaging reference |
| Azure Key Vault Docs | [learn.microsoft.com/azure/key-vault](https://learn.microsoft.com/azure/key-vault/) | Secret management reference |

## 13. Anonymization & PII Handling (Governance Standard)

The service stores direct PII including names, salted contact hashes, encrypted email or phone values, and marketing preferences.
Encryption uses envelope keys from Azure Key Vault with per environment rotation.
Events avoid raw PII, relying on hashed identifiers.
Anonymization jobs null direct identifiers, retain hashed references, and emit `User.Profile.Anonymized` events.
Deletion triggers originate from user requests or regulatory obligations and cascade to downstream caches via emitted events.

## 14. Standard Backward Compatibility Statement

User Management REST APIs and `User.*` event schemas evolve under an additive-only policy.
Existing fields keep their validation rules and semantics; new attributes are introduced as optional and defaulted server side so existing consumers remain unaffected.
Mutating endpoints require `Idempotency-Key` and `If-Match` headers to protect against duplicate requests and lost updates while enabling safe retries.
Service Bus payloads carry versioned schemas (`schema_version`) and reuse aggregate ULIDs to simplify consumer idempotency; changes roll out with dual publish windows when structure shifts are required.
Redis keyspaces encode a version suffix (for example, `user:roles:v1:{userId}`) so migrations can dual-write before cutting over readers.
Breaking changes demand an updated ADR, contract test approvals from all consumers, and a progressive deployment with feature flag guardrails plus rollback procedures.

## 15. Related ADRs

- ADR-0001 Bounded Context Segmentation Strategy – affirms User Management ownership of profile and role aggregates.
- ADR-0002 Transactional Outbox for Domain Events – mandates the outbox mechanism used for `User.*` events.
- ADR-0003 PostgreSQL Per Service (No Shared Schemas) – enforces isolated persistence for the `user` schema.
- ADR-0006 Privacy Anonymization Workflow & Delayed Hard Delete – governs anonymization sequencing and retention obligations.
- ADR-0008 Feature Flags for Risky Changes (App Configuration) – defines rollout guardrails for role approval and impersonation features.
- ADR-0009 Supply Chain Security (SBOM + Signed Images) – requires provenance and scanning controls for this service’s deliverables.

## Appendix C. Testing Strategy

User Management testing spans unit, component, contract, and operational drills to uphold privacy safeguards and RBAC integrity.

| Risk | Test Type | Tooling | Evidence |
| --- | --- | --- | --- |
| Profile mutation regression | Unit tests | JUnit 5, Mockito | `mvn -pl user-management-service test` coverage ≥ 85% |
| Role dual-approval workflow drift | Integration tests | Spring Boot Test + Testcontainers (PostgreSQL, Redis, Service Bus emulator) | CI job `user-role-approval-int` |
| Outbox delivery gap | Component tests | Testcontainers + embedded Service Bus | GitHub Action `user-outbox` report |
| Contract mismatch with BFF & Support | Consumer-driven contract | Pact JVM broker `user-profile-contract` | Badge gated in CI |
| Anonymization pipeline correctness | Scenario tests | Spring Batch integration + synthetic datasets | Artifact `reports/anonymization-validation/` |
| Security regression | Dynamic & static scans | OWASP ZAP baseline, Snyk, OWASP Dependency Check | Security gate `user-security` |
| Chaos tolerance for cache or Service Bus outages | Chaos experiments | Toxiproxy, k6 fault injection | Grafana dashboard `user-chaos` |

### Quality Gates

- Line + branch coverage ≥ 85%; mutation score ≥ 70% for domain modules.
- Contract suites must pass for BFF, Support, Notification, and Authentication consumers prior to merge.
- Load tests (k6 bulk profile update, dual approval) executed pre-release with profile update p95 < 850 ms and role approval SLA < 120 seconds.
- Monthly chaos exercise injects 30% latency to Service Bus and Redis; success criteria include outbox lag < 10 seconds and no data loss.
- Security scans block on CVSS ≥ 7.0 vulnerabilities unless an approved exception exists in `SECURITY_EXCEPTIONS.md`.

## Appendix D. Feature Flags Summary

| Flag | Purpose | Type | Default | Rollout Metrics | Rollback Trigger | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` | Require dual approval for elevated roles | Experiment | Off (prod), On (pre-prod) | `user.role.approval.workflow.latency.p95`, abandonment rate | Latency > 120s or abandonment > 10% | Progressive rollout 1% → 100% with on-call sign-off |
| `SAFE_USER_READ_ONLY_MODE` | Force read-only mode during incidents | Safety | Off | Error rate, backlog depth | Write queue depth > threshold or manual abort | Auto disables after incident closes |
| `FEAT_USER_PROFILE_SCHEMA_V2` | Introduce extended profile attributes | Experiment | Off | Consumer contract success rate, schema registry warnings | Any consumer contract failure | Dual-write to v1 + v2 until stability confirmed |
| `SAFE_USER_BULK_DISABLE_GUARD` | Gate bulk disablement flows | Safety | On (prod) | Disable batch size, audit trail completeness | Audit discrepancy or unverified actor | Requires CAB approval to toggle Off |
| `FEAT_USER_AI_PROFILE_ENRICHMENT` | Enable AI-assisted preference suggestions | Experiment | Off | Suggestion acceptance, false positive rate | False positives > 5% sustained | Requires coordination with AI Advise service |

## Appendix E. Configuration Properties

| Property | Default | Range | Purpose | Change Strategy |
| --- | --- | --- | --- | --- |
| `user.profile.idempotencyTtlMinutes` | 30 | 15–60 | Retention window for idempotency entries in Redis | Adjust via App Configuration; monitor `user.idempotency.evictions` |
| `user.profile.cacheTtlSeconds` | 120 | 60–300 | Hot profile projection cache TTL | Tune with cache hit ratio metrics |
| `user.role.dualApprovalTimeoutMinutes` | 240 | 60–480 | Window before pending approvals expire | Communicate to security ops before changes |
| `user.anonymization.batchSize` | 250 | 100–500 | Batch chunk for anonymization job | Increase only after dry run benchmark |
| `user.outbox.batchSize` | 200 | 100–400 | Number of events published per batch | Observe `user.outbox.lag.seconds` prior to adjustments |
| `user.serviceBus.maxDeliveryAttempts` | 5 | 3–7 | Delivery attempts before DLQ | Update with runbook + alert threshold review |
| `user.api.maxConcurrentRequests` | 500 | 300–800 | Virtual thread executor bound for REST layer | Adjust via Helm values with canary |

Configuration sources: immutable defaults in Helm values, environment overrides defined in FluxCD manifests, secrets sourced from Key Vault references. All changes emit audit logs capturing operator identity, trace ID, and previous values.

## Appendix F. Security & Data Classification

| Table/Field | Classification | Protection |
| --- | --- | --- |
| `profile_contact.value_cipher` | HIGHLY_SENSITIVE | AES-GCM envelope encryption; values decrypted only within managed identity context |
| `profile.email_hash` | SENSITIVE_PII | Salted SHA-512 hash, never logged or exported |
| `role_assignment.approved_by` | SENSITIVE_OPERATIONAL | Masked in events, hashed in audit trail |
| `outbox_event.payload` | SENSITIVE_OPERATIONAL | Encrypted JSONB; decrypted in publisher VM only |
| Redis key `user:lastAuthAt:{id}` | SENSITIVE_PII | TTL-limited, ACL restricted to User Management + Authentication clients |

Threat Summary:

| Threat | Vector | Mitigation |
| --- | --- | --- |
| Unauthorized role escalation | Compromised admin credentials | Dual approval workflow, audit hashing, rate limiting |
| Data exfiltration via cache | Compromised Redis credentials | TLS, ACL segregation, automated rotation, anomaly alerts |
| Event tampering | Service Bus interception | HMAC signatures per ADR-0008, schema validation, replay protection |
| Anonymization failure | Batch job crash mid-run | Idempotent job checkpoints, `anonymization_batch` markers, alerting |
| Insider misuse | Manual profile export | Audit trail with hashed before/after snapshots, quarterly reviews |

## Appendix G. Resilience Overrides & Capacity Baselines

| Operation | Timeout | Retries | Notes |
| --- | --- | --- | --- |
| PostgreSQL profile mutation | 250 ms | 0 (application retries with backoff) | Optimistic locking; virtual threads prevent pool exhaustion |
| Redis idempotency ledger read | 50 ms | 1 (25 ms backoff + jitter) | On failure, fallback to database dedupe with warning |
| Service Bus publish batch | 600 ms | 3 (75/150/300 ms) | Residual failures remain in outbox; alert `user.outbox.publish.failures` |
| Feature flag refresh | 200 ms | 2 (50/100 ms) | Circuit breaker opens after 10% failure rate; defaults to cached state |
| Anonymization batch job | 5 min per chunk | 2 (exponential) | Checkpoints enable resume; alert if SLAs exceeded |

Baseline capacity targets: 900 TPS profile reads, 350 TPS profile mutations, 150 TPS role grants with 30% headroom. Virtual thread executors sized at 256 for REST operations and 128 for batch jobs. Circuit breaker policies emit `user.service.degraded` metrics when failure ratio > 15%, triggering SRE notification and runbook execution.
