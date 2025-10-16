# Authentication Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Authentication Service brokers identity and session management for the Ski Shop E-commerce Platform.
It integrates with Azure Entra ID to issue, validate, and revoke RS256 JWT tokens.
The service manages multi-factor enrolment, orchestrates PKCE authorization flows for web and staff applications, and publishes revocation or audit events required by downstream services.
It abstracts OAuth/OpenID Connect flows for the platform, encapsulates token caching, and manages feature flags for local development toggles.
The service provides limited self-service endpoints for session introspection used by the BFF and other microservices.
User-profile mutation remains the responsibility of the User Management Service, while this service guarantees session integrity, conditional access enforcement, and revocation propagation throughout the system.

### 1.2 Architectural Principles

- Enforce zero-trust by validating every inbound/outbound call, propagating correlation IDs, and requiring scoped tokens per operation.
- Prefer managed identities and short-lived tokens, eliminating long-lived shared secrets.
- Implement CQRS segregation between command flows (token issuance/revocation) and query flows (session introspection, JWKS metadata).
- Publish domain events via transactional outbox to guarantee downstream consistency and at-least-once delivery.
- Embrace resilience via circuit breakers, retries with jitter, and graceful degradation (e.g., fall back to cached JWKS) while failing safe on security-sensitive paths.
- Support feature-flag-driven toggles for local development (`SAFE_AUTH_ENFORCEMENT`) without compromising production posture.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Service implementation leveraging virtual threads for IO-bound flows |
| Framework | Spring Boot 3.5.6 | REST endpoints, configuration, actuator, security integration |
| OAuth Client | Spring Security OAuth2 Client + Nimbus JOSE | Interacts with Azure Entra ID, processes JWT/JWK |
| Persistence | PostgreSQL 16 (auth schema) | Stores MFA enrolment, session ledger, outbox |
| Cache | Redis 7.2 | Token blacklists, PKCE verifier storage, throttling |
| Messaging | Azure Service Bus (Premium) | Publishes identity domain events, consumes feature flag/safety events |
| CI/CD | Maven with shared BOM, GitHub Actions, FluxCD | Build, security scanning, deployment |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Traces, metrics, structured logs |
| Feature Flags | Azure App Configuration | Manages `SAFE_AUTH_ENFORCEMENT` and rollout toggles |
| Secrets | Azure Key Vault + Managed Identity | Stores client secrets, signing key references |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The Authentication Service uses an event-driven design to decouple session lifecycle events from downstream consumers.
When a user registers via the User Management Service, it emits `Identity.User.Created`.
This service consumes the event to initialize MFA enrolment workflows.
Conversely, it publishes `Identity.User.SessionEstablished`, `Identity.User.SessionRevoked`, and `Identity.User.MfaStatusChanged` events whenever authentication state mutates.
Events are staged in an outbox table within the same transaction as ledger updates, then forwarded to Azure Service Bus topics.
Downstream subscribers such as the BFF, Notification, and Analytics services process these events asynchronously, supporting eventual consistency while preserving security invariants via idempotent consumers.

```mermaid
graph TD
  A[User/BFF] -->|PKCE Auth Code| B[Authentication Service]
  B -->|Token Issuance Command| C[Azure Entra ID]
  C -->|JWT/Refresh Token| B
  B -->|Outbox Event| D[(Outbox Table)]
  D -->|Publisher| E[Azure Service Bus Topic identity.sessions.v1]
  E --> F1[Notification Service]
  E --> F2[Frontend BFF]
  E --> F3[Analytics Service]
  subgraph External
    C
  end
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Authentication Service | Session Ledger | Tracks active refresh tokens, device fingerprints, session metadata | `session`, `refresh_token`, `device`, `mfa_enrolment` tables |
| Authentication Service | MFA Enrolment | Stores TOTP secret seeds, FIDO2 metadata (encrypted) | `mfa_method`, `mfa_audit` |
| Authentication Service | Outbox | Durable event log for session lifecycle events | `outbox_event` |
| User Management Service | User Profile | Master record of user attributes | *Referenced via userId* |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Identity.User.Created` | User Management Service | ULID userId, roles, locale, contact preferences | Pre-provision MFA enrolment stub, log audit entry; legacy alias `User.Profile.Created` supported via schema registry |
| `Identity.User.Disabled` | User Management Service | userId, reason, timestamp | Revoke all active sessions, emit revocation events, mark ledger |
| `Identity.User.Anonymized` | User Management Service | userId, anonymizedAt | Purge session + MFA artefacts, publish confirmation event |
| `FeatureFlag.Updated` | Platform Config Service | Flag key, new value | If `SAFE_AUTH_ENFORCEMENT` toggles, update local cache and broadcast internal application event |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Identity.User.SessionEstablished` | Service Bus topic `identity.sessions.v1` | sessionId, userId, device hash, issuedAt, expiry, scopes | Successful token issuance or refresh |
| `Identity.User.SessionRevoked` | `identity.sessions.v1` | sessionId, userId, revokedAt, reason (`USER_REQUEST` \| `ADMIN_OVERRIDE` \| `SESSION_CAP_EXCEEDED`), actor | Manual logout, forced logout, disabled user |
| `Identity.User.MfaStatusChanged` | `identity.security.v1` | userId, method type, status, updatedAt | MFA enrolment or removal |
| `Identity.User.AuthFailureDetected` | `identity.security.v1` | userId(optional), ip hash, failure reason, attempts | After threshold of failed logins for anomaly detection |

> Session revocation audit log entries mirror the Service Bus contract and must persist the same reason enum values (`USER_REQUEST`, `ADMIN_OVERRIDE`, `SESSION_CAP_EXCEEDED`) to support compliance for operator actions.

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The service implements a layered (hexagonal) architecture with adapters for REST APIs, messaging, and Entra ID integration. Application services orchestrate use cases (token issuance, revocation, MFA enrolment) and persist changes via repositories. Domain services encapsulate policy checks (scope validation, session limit), while infrastructure adapters manage OAuth clients, Redis caches, and Service Bus publishers. The query side exposes read models for session introspection using optimized projections.

```mermaid
graph TD
  UI[REST Controllers] --> APP[Application Services]
  MSG[Service Bus Listener] --> APP
  APP --> DOM[Domain Services]
  DOM --> REP[Repositories]
  DOM --> EXT[OAuth Clients / Managed Identity]
  REP --> DB[(PostgreSQL)]
  DOM --> CACHE[(Redis)]
  APP --> PUB[Outbox Publisher]
  PUB --> BUS[Service Bus]
```

### 3.2 Inter-Component Interaction

Inter-component flows hinge on CQRS separation. Commands (login, revoke, mfaEnroll) go through application services that validate policies, call domain services for business logic, persist command-side aggregates, and enqueue events. Queries (session introspection, JWKS metadata) bypass command logic, reading from projection tables or caches. Sequence control ensures token issuance only occurs after Entra ID confirmation, while revocation cascades update ledger, cache, and events atomically.

```mermaid
graph TD
  subgraph Command Side
    REST[REST Command Endpoint]
    REST --> ASvc[AuthCommandService]
    ASvc --> DomSvc[SessionPolicyDomainService]
    DomSvc --> Repo[SessionRepository]
    Repo --> DB[(PostgreSQL)]
    DomSvc --> Cache
    ASvc --> Outbox[OutboxWriter]
  end
  subgraph Query Side
    QREST[REST Query Endpoint]
    QREST --> QuerySvc[SessionQueryService]
    QuerySvc --> Projection[SessionProjection]
    Projection --> DB
    QuerySvc --> Cache[(Redis)]
  end
  Outbox --> Publisher[MessagePublisher]
  Publisher --> SB[(Azure Service Bus)]
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Entities represent session aggregates, refresh tokens, and MFA methods. They track lifecycle metadata, enforce invariants (e.g., TTL, session cap per user), and include domain events triggered on mutation.

```mermaid
classDiagram
  class Session {
    +ULID sessionId
    +ULID userId
    +Instant issuedAt
    +Instant expiresAt
    +String deviceHash
    +Set<String> scopes
    +boolean revoked
    +revoke(reason)
    +renew(newExpiry)
  }
  class RefreshToken {
    +ULID tokenId
    +ULID sessionId
    +Instant expiresAt
    +String jwtId
    +markUsed()
  }
  class MfaMethod {
    +ULID methodId
    +ULID userId
    +MfaType type
    +MfaStatus status
    +Instant createdAt
    +Instant updatedAt
  }
  Session "1" -- "1..*" RefreshToken : issues
  Session "1" -- "0..*" MfaMethod : verifies
```

#### 4.1.2 Service Classes

Application and domain services coordinate use cases, ensuring isolation of policies and integrations.

```mermaid
classDiagram
  class AuthCommandService {
    +TokenResponse login(AuthRequest)
    +void logout(SessionId, Actor)
    +TokenResponse refresh(RefreshTokenId)
    +void enrolMfa(MfaRequest)
  }
  class SessionPolicyDomainService {
    +void validateDevice(UserId, DeviceFingerprint)
    +void enforceSessionCap(UserId)
    +Duration computeExpiry(Scopes)
  }
  class OAuthClientAdapter {
    +TokenResponse exchangeCode(AuthorizationCode)
    +TokenResponse refresh(RefreshToken)
  }
  AuthCommandService --> SessionPolicyDomainService
  AuthCommandService --> OAuthClientAdapter
  AuthCommandService --> SessionRepository
  AuthCommandService --> OutboxService
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with User Management Service

```mermaid
sequenceDiagram
  participant UMS as User Management Service
  participant SB as Service Bus
  participant Auth as Authentication Service
  participant DB as PostgreSQL
  UMS->>SB: Publish Identity.User.Created
  SB->>Auth: Consume Identity.User.Created
  Auth->>DB: Initialize mfa_method row (status=Pending)
  Auth->>DB: Append outbox event Identity.User.MfaStatusChanged
  Auth->>SB: Publish via outbox dispatcher
```

#### 4.2.2 Interaction Sequence with Frontend BFF

```mermaid
sequenceDiagram
  participant FE as Frontend BFF
  participant Auth as Authentication Service
  participant Entra as Azure Entra ID
  participant Redis as Redis Cache
  participant DB as PostgreSQL
  FE->>Auth: POST /auth/sessions (PKCE code)
  Auth->>Entra: Exchange authorization_code
  Entra-->>Auth: Access+Refresh tokens
  Auth->>SessionPolicyDomainService: Validate session cap
  Auth->>DB: Persist session + refresh token
  Auth->>Redis: Cache token fingerprint
  Auth->>DB: Insert outbox event Identity.User.SessionEstablished
  Auth->>FE: 201 Created (token payload)
```

## 5. ER Diagram Design

The database schema maintains normalization for security-sensitive data while separating outbox tables for asynchronous delivery. Sensitive columns (e.g., device fingerprints, TOTP secrets) are encrypted using envelope encryption (Key Vault managed keys).

### 5.1 Database Design

```mermaid
erDiagram
  SESSION ||--o{ REFRESH_TOKEN : issues
  SESSION {
    ULID session_id PK
    ULID user_id
    TEXT device_hash
    TEXT scopes_json
    TIMESTAMP issued_at
    TIMESTAMP expires_at
    BOOLEAN revoked
    TIMESTAMP revoked_at
    TEXT revoke_reason
  }
  REFRESH_TOKEN {
    ULID token_id PK
    ULID session_id FK
    TEXT jwt_id
    TIMESTAMP expires_at
    BOOLEAN used
  }
  MFA_METHOD {
    ULID method_id PK
    ULID user_id
    TEXT method_type
    TEXT status
    BYTEA secret_cipher
    TIMESTAMP created_at
    TIMESTAMP updated_at
  }
  OUTBOX_EVENT {
    ULID event_id PK
    TEXT event_type
    TIMESTAMP occurred_at
    JSONB payload
    BOOLEAN published
    TIMESTAMP published_at
  }
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `session` | `UNIQUE(user_id, revoked, device_hash)` (partial) | Prevent duplicate active sessions per device when cap is 1 |
| `session` | `INDEX(user_id, expires_at)` | Query active sessions for revocation |
| `refresh_token` | `UNIQUE(jwt_id)` | Enforce single use per JWT |
| `mfa_method` | `UNIQUE(user_id, method_type)` | Prevent duplicate enrolments |
| `outbox_event` | `INDEX(published, occurred_at)` | Efficient publisher polling |

## 6. RESTful API Endpoint Design

### 6.1 Authentication API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/auth/sessions` | Exchanges PKCE authorization code for tokens, creates session | Headers: `Idempotency-Key`; Body: `code`, `codeVerifier`, `redirectUri` | `201` with access token, refresh token, expiry |
| POST | `/api/v1/auth/sessions/refresh` | Issues new tokens using refresh token | Body: `refreshToken` | `200` with new tokens |
| DELETE | `/api/v1/auth/sessions/{sessionId}` | Revokes session | Path: `sessionId`; Header: Bearer token | `204` |
| GET | `/api/v1/auth/.well-known/jwks.json` | Exposes JWKS metadata cached from Entra | None | `200` JSON |

### 6.2 MFA API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/auth/mfa/enrol` | Initiates MFA enrolment, returns secret QR or challenge | Body: `methodType` | `201` with enrolment challenge |
| POST | `/api/v1/auth/mfa/verify` | Confirms MFA secret | Body: `methodId`, `otp` | `204` |
| DELETE | `/api/v1/auth/mfa/{methodId}` | Disables MFA method | Path: `methodId` | `204` |

### 6.3 Session Introspection API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/auth/sessions/self` | Lists active sessions for current user | Query: `limit`, `cursor` | `200` with paginated session list |
| POST | `/api/v1/auth/sessions/introspect` | Validates token signature and status | Body: `token` | `200`/`401` |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 SessionResource

Handles OAuth command endpoints. Applies feature flag gating, ensures idempotency, and emits audit events.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createSession()` | Exchanges code for token | `AuthSessionRequest` | `TokenResponse` | Validate `SAFE_AUTH_ENFORCEMENT`, call command service, persist session |
| `refreshSession()` | Renews access | `RefreshRequest` | `TokenResponse` | Validate refresh token, enforce reuse prevention |
| `revokeSession()` | Revokes session | `sessionId` | `void` | Confirm ownership/admin rights, mark session revoked |

#### 7.1.2 MfaResource

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `enrol()` | Start MFA enrolment (requires `X-Authenticated-User`) | `MfaEnrollRequest` | `MfaEnrollResponse` | Validate method support, persist pending method, issue shared secret and backup codes |
| `verify()` | Confirm MFA (requires `X-Authenticated-User`) | `MfaVerifyRequest` | `void` | Check OTP or backup code, transition method to active, publish status event |
| `delete()` | Disable MFA method (`X-Authenticated-User`, optional `X-Admin-Override`) | `methodId` | `void` | Mark method disabled, emit audit + outbox entries |

### 7.2 Application Service Classes

#### 7.2.1 AuthCommandService

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `login()` | Orchestrates token issuance | `AuthRequest` | `TokenResponse` | Validate PKCE, call Entra, persist session |
| `logout()` | Revokes session | `SessionId`, `Actor` | `void` | Revoke session, clear cache, emit event |
| `refresh()` | Issues new tokens | `RefreshTokenId` | `TokenResponse` | Enforce single use, update expiry |

#### 7.2.2 MfaCommandService

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `enrol()` | Provision secret and backup codes | `userId`, `MfaEnrollRequest`, `actorId` | `MfaEnrollResponse` | Generate encrypted secret, persist method, generate hashed backup codes, audit |
| `verify()` | Activate method | `userId`, `MfaVerifyRequest`, `actorId` | `void` | Validate OTP/backup code, rotate codes on use, mark method active, publish outbox event |
| `disable()` | Remove or revoke method | `userId`, `methodId`, `actorId`, `adminOverride` | `void` | Enforce ownership/override, mark disabled, append audit + outbox |
| `disable()` | Remove method | `MethodId`, `Actor` | `void` | Update status, event emission |

### 7.3 Domain Service Classes

#### 7.3.1 SessionPolicyDomainService

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `enforceSessionCap()` | Limit concurrent sessions | `UserId` | `void` | Query active sessions, revoke oldest if exceeding cap |
| `calculateExpiry()` | Determine TTL | `Scopes` | `Duration` | Apply policy: base 10 min access, 14-day refresh |
| `validateDeviceFingerprint()` | Prevent anomalies | `UserId`, `Fingerprint` | `void` | Check risk model, log anomalies |

#### 7.3.2 MfaPolicyDomainService

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `ensureMethodAllowed()` | Validate method type by role | `MethodType`, `Role` | `void` | For staff/admin, require FIDO2 primary |
| `enforceRecoveryCodes()` | Guarantee backup codes | `UserId` | `void` | Generate codes on first enrolment |

### 7.4 Repository Classes

#### 7.4.1 SessionRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `saveSession()` | Persist session aggregate | `Session` | `Session` | Uses optimistic locking, writes to outbox in same txn |
| `findActiveByUser()` | Query active sessions | `UserId` | `List<Session>` | Index-backed, filters `revoked=false` |
| `markRevoked()` | Update session status | `SessionId` | `void` | Sets `revoked=true`, `revoked_at`, `reason` |

#### 7.4.2 RefreshTokenRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save()` | Persist new refresh token | `RefreshToken` | `RefreshToken` | Inserts with TTL; triggers `afterInsert` hook to outbox |
| `consume()` | Mark used | `TokenId` | `void` | Uses `used` flag to prevent reuse |

### 7.5 Event Processing Classes

#### 7.5.1 EventConsumer (Profile events)

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `handleUserCreated()` | Initialize enrolment | `UserCreatedEvent` | `void` | Creates pending MFA record |
| `handleUserDisabled()` | Force revoke | `UserDisabledEvent` | `void` | Revokes sessions, publishes revocation |

#### 7.5.2 OutboxPublisherService

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPending()` | Dispatch unpublished events | `batchSize` | `int published` | Reads `outbox_event` where `published=false`, sends to Service Bus |
| `markPublished()` | Update status | `EventId` | `void` | Sets `published=true` |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The Authentication Service integrates with multiple services: User Management (profile events), Frontend BFF (authentication endpoints), Notification Service (security alerts), Analytics (login metrics), and Logging & Audit (immutable logs). Interactions rely on Service Bus topics, REST APIs, and shared tracing. Sagas coordinate complex flows such as forced logout sequences triggered by risk analytics, ensuring eventual completion.

```mermaid
sequenceDiagram
  participant Risk as Risk Analytics
  participant SB as Service Bus
  participant Auth as Authentication Service
  participant Notif as Notification Service
  participant Audit as Logging & Audit Service
  Risk->>SB: Publish Identity.User.AuthFailureDetected
  SB->>Auth: Consume event
  Auth->>Auth: Evaluate Saga state (failure thresholds)
  Auth->>SB: Publish Identity.User.SessionRevoked
  Auth->>Notif: REST /security/alerts (optional immediate alert)
  Auth->>Audit: Append audit log entry
```

Principles of Integration:

1. All cross-service communication must include `traceparent` and `correlationId` headers.
2. Events are versioned and strictly additive to maintain backward compatibility.
3. Commands are idempotent; retries from orchestrators must not cause duplicate sessions.
4. Security-sensitive flows fall back to safe-fail (deny access) when dependencies fail.
5. Feature flags impacting security (e.g., local enforcement toggle) are environment-scoped with audit trails.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Session Establishment

```mermaid
flowchart TD
  A[Frontend BFF] --> B{Auth Command}
  B -->|Valid| C[Session Ledger]
  C --> D[Outbox Append]
  D --> E[Publisher]
  E --> F[identity.sessions.v1]
  F --> G[Notification Service]
  F --> H[Analytics Service]
```

#### 8.2.2 Integration During Forced Logout Saga

```mermaid
flowchart TD
  A[Risk Analytics Alert] --> B[Service Bus]
  B --> C[Auth Saga Orchestrator]
  C --> D[SessionRepository markRevoked]
  C --> E[Outbox Append]
  E --> F[identity.sessions.v1]
  F --> G[Frontend BFF purge session]
  F --> H[Notification notify user]
  C --> I[Audit Service log]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Use ULID-based event IDs to maintain temporal ordering across partitions.
- Outbox publisher processes events FIFO per aggregate (sessionId).
- Consumers use idempotency keys (event id) to ensure once-only side effects.

#### 8.3.2 Cache Consistency Management

Redis caches session fingerprints and JWKS metadata. Cache invalidation occurs on revocation events (local) and via `Identity.User.SessionRevoked` for distributed invalidation. JWKS caches refresh every 5 minutes with backoff when Entra is unavailable.

```mermaid
flowchart TD
  A[Revocation Event] --> B[Auth Consumer]
  B --> C[Redis Cache Delete]
  C --> D[Publish Local Application Event]
  D --> E[Invalidate BFF Cache]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `session_fingerprint:{userId}` | Login, logout | Compare against ledger count |
| `jwks_cache` | Every 5 min | Validate signature against known kid |
| `mfa_status:{userId}` | MFA change event | Confirm DB row matches cache |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- OAuth exchange failures return sanitized 502 with retry guidance.
- Service Bus publishing failures trigger exponential backoff; after 5 attempts, events remain in outbox and raise alerts.
- Redis unavailability causes fallback to DB check; access is denied if ledger cannot be confirmed.
- Entra ID outages activate `SAFE_AUTH_ENFORCEMENT` fallback to offline mode only in local dev; prod denies sessions.

#### 8.4.2 Data Repair / Recovery Functions

| Function | Description | Execution Method |
| --- | --- | --- |
| `replay-outbox` | Replays outbox events after transient failure | `make replay-outbox service=auth` |
| `session-ledger-reconcile` | Rebuilds cache from DB after outage | Spring Batch job triggered via FluxCD |
| `mfa-audit-export` | Exports enrolment history for compliance | Scheduled job writing to Blob |

```mermaid
flowchart TD
  A[Incident Trigger] --> B[Run replay-outbox]
  B --> C[Verify Service Bus ack]
  C --> D[Run session-ledger-reconcile]
  D --> E[Update cache]
  E --> F[Close incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 New Setup of Authentication Service

During greenfield deployment, bootstrap secrets, load feature flags, connect to Entra, and validate event publishing.

#### 9.1.1 Initial Configuration

```mermaid
flowchart TD
  A[Provision resources via Terraform] --> B[Deploy AKS workloads]
  B --> C[Configure Managed Identity]
  C --> D[Sync feature flags (App Configuration)]
  D --> E[Run smoke tests (PKCE flow)]
```

Steps:

1. Apply Terraform modules creating PostgreSQL schema, Redis instance, Service Bus topic.
2. Configure Entra app registration and expose scopes.
3. Deploy Helm chart via FluxCD; secrets pulled through CSI driver.
4. Run smoke suite verifying login, refresh, revocation, outbox publication.
5. Validate metrics export and dashboards.

#### 9.1.2 Adding MFA to Existing Deployment

```mermaid
flowchart TD
  A[Enable Feature Flag] --> B[Deploy application changes]
  B --> C[Update App Configuration for MFA policy]
  C --> D[Notify users via Notification Service]
```

Steps:

1. Enable `FEAT_AUTH_MFA_ENROLMENT` progressively (1% -> 10% -> 50% -> 100%).
2. Deploy code enabling FIDO2/TOTP flows.
3. Update documentation and notify impacted roles.
4. Monitor `identity.mfa.enrolment_rate` metric and DLQ depth.

### 9.2 Forced Logout Operation

During security incident, operations must revoke sessions for a user or group.

```mermaid
flowchart TD
  A[Security Alert] --> B[Run forced logout CLI]
  B --> C[Auth API POST /forced-logout]
  C --> D[Revoke sessions]
  D --> E[Publish events]
  E --> F[Notification Service alert user]
```

Steps:

1. Security team identifies compromised user.
2. Run CLI invoking admin endpoint with evidence and actor metadata.
3. Authentication Service revokes sessions, updates ledger, emits events.
4. Analytics records incident; Notification Service informs user.
5. Post-incident review ensures caches reconciled.

### 9.5 Integration with Notification Service

When sessions are revoked or unusual login occurs, notifications must be sent.

```mermaid
flowchart TD
  A[Identity.User.AuthFailureDetected] --> B[Notification Service]
  B --> C[Compose template]
  C --> D[Send email/push]
  D --> E[Track delivery]
```

Steps:

1. Authentication Service publishes event.
2. Notification Service consumes event, applies template, sends message.
3. Delivery status is reported back; failures trigger DLQ.

### 9.x Summary

Integrations rely on Service Bus topics and well-defined REST APIs. Forced logout and MFA rollouts highlight Saga and feature-flag usage. Robust telemetry (metrics, traces, audit logs) ensures operations can diagnose and remediate incidents quickly.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Concurrent login attempts, refresh cycles, and revocation commands require strict control to avoid race conditions. The service uses optimistic locking with retry for session updates. Managed thread pools with virtual threads minimize contention while applying fine-grained locks per user when enforcing session caps. Redis distributed locks guard refresh token reuse operations, ensuring single-use semantics without blocking unrelated users.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Authentication Service | Token issuance | Optimistic locking on session aggregate |
| Authentication Service | Refresh token reuse prevention | Redis atomic scripts |
| Authentication Service | Revocation propagation | Outbox events + cache invalidation |

#### 10.1.2 Concurrency Control Implementation Approach

- Use `SELECT ... FOR UPDATE` when updating session rows, retry up to 3 times.
- Employ Redis Lua scripts to atomically mark refresh token as used.
- Publish revocation events after commit to avoid duplicates.

```mermaid
flowchart TD
  A[Start Transaction] --> B[Load session with FOR UPDATE]
  B --> C{Conflict?}
  C -->|Yes| D[Retry with backoff]
  C -->|No| E[Apply change]
  E --> F[Commit]
  F --> G[Outbox dispatch]
```

#### 10.1.3 Database-Level Control

##### Table Design Extensions

Session table includes row version (`bigint version`) for optimistic locking and triggers to update `updated_at` automatically.

##### Atomic Update Query Patterns

```sql
UPDATE session
SET revoked = TRUE,
    revoked_at = now(),
    revoke_reason = :reason,
    version = version + 1
WHERE session_id = :sessionId AND version = :expectedVersion;
```

### 10.2 Implementation Class Extensions

#### 10.2.1 SessionRepositoryExtension

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `revokeWithOptimisticLock()` | Revokes session | boolean success | Retries on `OptimisticLockingFailureException` |

#### 10.2.2 RefreshTokenLockingService

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `acquireRefreshToken()` | Atomically claim refresh token | `boolean` | Redis `SETNX` with expiry |

#### 10.2.3 Contention Handling Flow

```mermaid
flowchart TD
  A[Refresh Request] --> B[Acquire Redis lock]
  B --> C{Lock acquired?}
  C -->|No| D[Return 409 conflict]
  C -->|Yes| E[Proceed with refresh]
  E --> F[Release lock]
```

### 10.3 Error Handling Strategy

- Return RFC7807 errors with trace IDs for all failures.
- Throttle brute-force attempts by combining rate limiters with lockout events.
- When Entra ID errors occur, map to `identity.auth.provider_unavailable`, advise retry.

```json
{
  "type": "https://errors.skishop.example.com/identity/auth/provider_unavailable",
  "title": "Authorization provider unavailable",
  "status": 503,
  "detail": "Azure Entra ID did not respond within the configured timeout.",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "retryAfter": 5
}
```

### 10.4 Performance Optimization

#### 10.4.1 Distributed Lock Using Redis

Authentication flows rely on Redis for rapid locking. Lua scripts ensure atomic operations and minimize network overhead. Metrics monitor lock contention to adjust expiration values.

#### 10.4.2 Queuing System

For high-concurrency login spikes, service uses bounded thread pools and leverages Entra ID rate limits. Should upstream throttling occur, requests are queued with exponential backoff and immediate failure after threshold, protecting downstream systems.

## 11 Summary

The Authentication Service delivers secure, resilient identity management by combining OAuth flows, event-driven consistency, and strict policy enforcement. It integrates seamlessly with the platform via Service Bus events, enforces observability and audit trails, and supports feature-flag-driven experimentation for local development without compromising production security. CQRS, Saga patterns, and solid concurrency controls guarantee scalability during peak season.

## 12 References

### 12.1 Reference Links

| Link Name | URL | Description |
| --- | --- | --- |
| Ski Shop Platform Spec | ../ski-shop-spec.md | Source requirements |
| DDD & Architecture Guardrails | ../template/spec-template.md | Global architectural constraints |
| Spring Security OAuth Docs | [docs.spring.io/spring-security](https://docs.spring.io/spring-security/reference/servlet/oauth2) | OAuth2 client reference |
| Azure Entra ID OAuth | [learn.microsoft.com/azure/active-directory/develop](https://learn.microsoft.com/azure/active-directory/develop) | Entra integration guidance |
| Azure Service Bus Docs | [learn.microsoft.com/azure/service-bus-messaging](https://learn.microsoft.com/azure/service-bus-messaging/) | Messaging reference |
| Redis 7.2 Documentation | [https://redis.io/docs/latest/](https://redis.io/docs/latest/) | Cache strategies, Lua scripting patterns |
| PostgreSQL 16 Documentation | [https://www.postgresql.org/docs/16/](https://www.postgresql.org/docs/16/) | Transaction, indexing, and locking reference |
| Azure Key Vault Docs | [https://learn.microsoft.com/azure/key-vault/general/](https://learn.microsoft.com/azure/key-vault/general/) | Secret management and envelope encryption |
| RFC 7636 PKCE | [https://datatracker.ietf.org/doc/html/rfc7636](https://datatracker.ietf.org/doc/html/rfc7636) | PKCE extension specification |

---

## 13. Anonymization & PII Handling (Governance Standard)

The Authentication Service stores only hashed identifiers and encrypted artefacts.
User IDs are ULIDs referencing User Management records.
Device fingerprints are salted hashes.
MFA secrets (TOTP seeds, recovery codes, FIDO attestation blobs) are envelope encrypted using Azure Key Vault-managed keys.
Logs hash `userId`, `deviceId`, and `ip` before emission.
Retention matches security policy: session ledger retained 1 year and audit events captured by the Logging & Audit service for 7 years.
Deletion triggers come from account anonymization events; upon receiving `Identity.User.Anonymized`, the service purges residual session and MFA records and publishes confirmation events.

## 14. Standard Backward Compatibility Statement

Authentication APIs and events evolve under the platform’s additive-only contract policy.
REST resources introduce new optional fields guarded by feature flags or defaulted server-side; existing fields retain their semantics and validation rules.
Event schemas (`Identity.User.*`) add optional attributes with version bumps tracked in the schema registry, and consumers must tolerate unknown fields.
Redis key namespaces include version suffixes (e.g., `session:v1:{sessionId}`) so cache migrations can proceed with dual-writing during rollout windows.
Any change that would break these guarantees requires an ADR update, contract test coverage, and a staged deployment with shadow traffic validation.

## 15. Related ADRs

- ADR-0001 Dual Hash Revocation Strategy (device + session hash management)
- ADR-0002 Risk Scoring Integration Mode (future device risk orchestration)
- ADR-0003 Device Fingerprint Entropy (hashing entropy requirements)
- ADR-0008 Event Signing Rollout (HMAC envelope for identity events)
- ADR-0009 Data Anonymization Strategy (enforced purge workflow)

## Appendix C. Testing Strategy

Authentication testing spans unit, contract, integration, and chaos validations to protect security posture and session integrity.

| Risk | Test Type | Tooling | Evidence |
| --- | --- | --- | --- |
| Token issuance regression | Unit tests | JUnit 5, Mockito | `mvn -pl auth-service test` coverage ≥ 85% |
| PKCE / OAuth handshake drift | Integration tests | Spring Boot Test + WireMock (Entra mock) | CI job `auth-integration` |
| Outbox delivery gaps | Component tests | Testcontainers (PostgreSQL, Redis, Service Bus emulator) | GitHub Action `auth-outbox` |
| Contract mismatch with BFF | Consumer-driven contract | Pact JVM against BFF + Support | Pact broker badge `identity-session` |
| MFA enrolment race | Scenario tests | Karate + virtual threads | Report stored in `artifacts/mfa-race/` |
| Security regression | Dynamic scan | OWASP ZAP baseline, snyk monitor | Security gate `auth-security` |
| Chaos resilience | Chaos scenario | Toxiproxy induced Entra latency | Grafana dashboard `identity-chaos` |

### Quality Gates

- Statement + branch coverage ≥ 85%; mutation score ≥ 70% for domain modules.
- Contract tests must pass for every registered consumer before merge.
- Load tests (k6 PKCE + refresh flows) executed per release candidate with checkout p95 < 900 ms and auth throughput > 1200 TPS.
- Chaos rehearsal monthly: inject 30% latency to Entra; verify fallback to cached JWKS and alerting pipeline.
- Security scans block on any CVSS ≥ 7.0 vulnerability without approved exception.

## Appendix D. Feature Flags Summary

| Flag | Purpose | Type | Default | Rollout Metrics | Rollback Trigger | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| `SAFE_AUTH_ENFORCEMENT` | Toggle relaxed enforcement for local labs without affecting prod | Safety | Off (prod) | Unauthorized access count, 401 rate | Any prod environment observes flag enabled outside change window | Requires CAB approval in prod |
| `FEAT_AUTH_DEVICE_TRUST` | Enable device risk scoring enrichment with User Management | Experiment | Off | Risk score accuracy, false positive ratio | False positives > 5% for 10 min | Gradual rollout 1% →100% |
| `FEAT_AUTH_STEP_UP_MFA` | Introduce adaptive step-up MFA during sensitive operations | Experiment | Off | Step-up success rate, abandonment rate | Abandonment > 15% | Coordinates with Cart & Sales |
| `SAFE_AUTH_FORCE_LOGOUT` | Force global logout for compromised accounts | Safety | Off | Session revoke latency, queue depth | Outbox lag > 30s or revocation failure | Auto-disables after runbook completion |
| `FEAT_AUTH_VIRTUAL_THREADS_TUNING` | Adjust virtual thread pool and structured concurrency thresholds | Experiment | On (dev/test) | JVM thread count, latency p95 | Thread count spike > 20% beyond baseline | Observability guardrails enforced |

## Appendix E. Configuration Properties

| Property | Default | Range | Purpose | Change Strategy |
| --- | --- | --- | --- | --- |
| `auth.token.accessTtlMinutes` | 10 | 5–30 | Access token lifetime aligned with risk posture | Adjust via App Configuration with staged rollout |
| `auth.token.refreshTtlDays` | 14 | 7–30 | Refresh token validity | Requires comms + cache flush notice |
| `auth.session.maxActivePerUser` | 5 | 1–10 | Concurrent session cap | CAB approval; notify Support |
| `auth.pkce.verifierTtlSeconds` | 600 | 300–900 | Redis TTL for PKCE code verifier storage | Tune with load testing |
| `auth.rateLimit.loginAttemptsPerMinute` | 12 | 6–20 | Per-device brute force limiter | Change via App Config + alert thresholds |
| `auth.outbox.batchSize` | 100 | 50–200 | Publisher batch size | Observe `identity.outbox.lag` metric before increase |
| `auth.jwks.cacheTtlSeconds` | 300 | 120–600 | JWKS metadata cache TTL | Shorten during key rotation windows |

Configuration sources: dynamic overrides in Azure App Configuration, secrets pulled via Key Vault references, immutable defaults captured in Helm values. All property changes are audited with trace IDs and operator identity.

## Appendix F. Security & Data Classification

| Table/Field | Classification | Protection |
| --- | --- | --- |
| `session.device_hash` | SENSITIVE_AUTH | Salted hash stored encrypted at rest, masked in logs |
| `session.refresh_token_id` | SENSITIVE_AUTH | Stored UUID references; actual tokens encrypted via AES-GCM |
| `mfa_method.secret_cipher` | HIGHLY_SENSITIVE | Envelope encryption with Key Vault-managed keys, retrieval via managed identity |
| `outbox_event.payload` | SENSITIVE_OPERATIONAL | JSONB encrypted using application master key; decrypted only in publisher |
| Redis key `token:blacklist:{jti}` | SENSITIVE_AUTH | TLS enforced, ACL per service principal, auto-purge on expiry |

Threat Summary:

| Threat | Vector | Mitigation |
| --- | --- | --- |
| Credential stuffing | Automated login attempts | Rate limiting, anomaly detection, `SAFE_AUTH_ENFORCEMENT` disabled in prod |
| Token replay | Compromised refresh token reuse | Redis blacklist, one-time refresh enforcement, device hash verification |
| JWKS poisoning | Malicious JWKS endpoint response | Pin issuer, validate signature chain, fallback to cached key set |
| Event tampering | Message alteration in transit | HMAC signatures per ADR-0008, signature validation downstream |
| Insider misuse | Excessive admin revocations | Audit trail with before/after hashes, quarterly review |

## Appendix G. Resilience Overrides & Capacity Baselines

| Operation | Timeout | Retries | Notes |
| --- | --- | --- | --- |
| Entra token exchange | 1500 ms | 2 (100/300 ms backoff + jitter) | Circuit breaker threshold 10%, fallback to denial |
| Redis blacklist lookup | 75 ms | 1 (25 ms backoff) | On failure, require token introspection before issuance |
| PostgreSQL session persist | 200 ms | 0 (retry at application layer) | Optimistic locking handles contention |
| Outbox publish batch | 500 ms | 3 (50/150/350 ms) | Retryable; on exhaustion remain in outbox and alert |
| MFA TOTP verification | 300 ms | 1 (50 ms) | Fallback to offline recovery codes |

Baseline capacity per region: 1,500 login TPS, 600 refresh TPS, 400 revoke TPS with 30% headroom. Connection pools sized 50 (JDBC) and 200 (Redis virtual threads). Degradation path serves 503 with guidance, emits `Identity.Auth.Degraded` metric when fallback ratio > 20%.

```mermaid
flowchart TD
  DetectFailure[External dependency failure] --> TripCB[Trip circuit breaker]
  TripCB --> ActivateFallback[Activate safe-fail response]
  ActivateFallback --> EmitMetric[Emit identity.auth.degraded metric]
  EmitMetric --> NotifyOnCall[Notify on-call SRE]
```
