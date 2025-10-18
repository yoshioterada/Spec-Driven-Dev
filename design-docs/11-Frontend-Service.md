# Frontend Service (BFF) Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Frontend Service (BFF) powers aggregated APIs and edge orchestration for both the customer storefront and the corporate administrator console built on Next.js 14.
It terminates requests that clear Azure Front Door and API Management, validates Entra ID tokens, enriches them with correlation metadata, and fans out to downstream microservices with zero-trust policies.
The service composes multi-resource payloads for dashboards, checkout flows, and operational consoles, while enforcing per-role authorization rules and feature-flag driven experiments.
It maintains short-lived edge caches in Redis, listens to domain events to invalidate stale projections, and issues `Frontend.*` events whenever it forces session termination or detects device risk anomalies.
Static asset delivery and frontend rendering remain the responsibility of the Next.js applications, while the BFF focuses on secure aggregation, caching, and integration guardrails.

### 1.2 Architectural Principles

- Treat the BFF as the authoritative aggregation layer for customer and corp admin experiences, avoiding cross-client direct calls to domain services.
- Enforce zero-trust at the edge by revalidating RS256 JWTs, enforcing scopes, and masking PII before forwarding to downstream APIs.
- Apply CQRS by separating read-optimized aggregation projections from command flows such as session invalidation or cached mutation batching.
- Use transactional outbox and schema-validated events so cache invalidation and session termination signals propagate reliably to dependent services.
- Safeguard latency with Redis-backed edge caches, circuit breakers, and request coalescing to protect downstream services during peak traffic.
- Gate emergent UX features behind feature flags (`FEAT_FRONTEND_EDGE_REVALIDATE`, `SAFE_FRONTEND_BYPASS_CACHE`) with telemetry, rollback, and progressive rollout controls.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Node.js 20 LTS (containerized) | Async aggregation logic, HTTP handlers, event consumers |
| Framework | NestJS 11 (Fastify adapter) | Modular controllers, DI, validation, OpenAPI generation |
| API Contract | OpenAPI 3.1 + Zod validation | Client SDK generation for Next.js apps, runtime payload guards |
| Caching | Redis Enterprise 7.2 (edge namespace) | Edge response cache, request coalescing locks, session ledger |
| Messaging | Azure Service Bus Premium | Subscribe to identity/profile events, publish `Frontend.*` events |
| AuthN/AuthZ | Azure Entra ID + Nimbus JOSE | JWT validation, scope enforcement, token introspection |
| Observability | OpenTelemetry JS SDK, Azure Application Insights | Distributed traces, metrics, structured logs |
| Feature Flags | Azure App Configuration | Progressive rollout of UI features and fallback toggles |
| Build & CI/CD | Turborepo, pnpm, GitHub Actions, FluxCD | Build pipelines shared with Next.js apps, container deployment to AKS |
| Security | Azure Key Vault + Managed Identity | Stores signing salts, Service Bus secrets, webhook secrets |
| Testing | Jest, Supertest, Pact JS, Playwright (API mode) | Unit, contract, and end-to-end verification across customer/admin flows |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The BFF ingests authenticated requests from customer and corp admin Next.js applications, orchestrates parallel calls to domain microservices, and synthesizes responses tailored to each persona.
Redis acts as both an edge cache and an idempotency journal, while a transactional outbox ensures that cache invalidation and session events reach Azure Service Bus reliably.
Incoming events from Authentication, User Management, Coupon, and Support services drive cache busting and real-time badge updates.
Bulkhead-isolated HTTP clients enforce timeout, retry, and circuit breaker policies so downstream outages degrade gracefully into cached or skeleton responses without blocking page rendering.

```mermaid
graph TD
  subgraph Edge
    user[Customer / Corp Admin Next.js] --> fd[Azure Front Door + WAF]
    fd --> apim[Azure API Management]
    apim --> bffPods[BFF Pods (NestJS)]
  end
  bffPods --> redisEdge[(Redis Edge Cache)]
  bffPods --> outbox[(Outbox Events)]
  outbox --> dispatcher[Outbox Dispatcher]
  dispatcher --> sbTopic[Azure Service Bus Topics]
  bffPods --> authSvc[Authentication Service]
  bffPods --> userSvc[User Management Service]
  bffPods --> inventorySvc[Inventory Management]
  bffPods --> salesSvc[Sales Management]
  bffPods --> paymentSvc[Payment Cart Service]
  bffPods --> supportSvc[Support Service]
  bffPods --> aiSvc[AI Advise Service]
  sbTopic --> bffPods
  sbTopic --> notificationSvc[Notification Service]
  sbTopic --> analyticsSvc[Analytics Service]
  classDef data fill:#f2f6ff,stroke:#3751a0,stroke-width:1px;
  class redisEdge,data;
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Frontend Service (BFF) | Edge cache entries, session ledger, portal preference projections | Aggregated API responses, session invalidation, cache lifecycle | Redis keys: `edge:response:{hash}`, `session:ledger:{sub}`, `portal:pref:{role}`; relational outbox table |
| Authentication Service | Identity tokens, revocation ledger | MFA, token issuance, session revocation events | PostgreSQL `auth_session`, Redis blacklist |
| User Management Service | Profile data, role assignments | Customer/staff profiles, role audit | PostgreSQL `user_profile`, `user_role` |
| Inventory Management Service | Stock availability | Reservations, stock snapshots | PostgreSQL `inventory_item`, Redis availability cache |
| Sales Management Service | Orders, shipments linkage | Order lifecycle, procurement status | PostgreSQL `order`, `shipment_segment` |
| Support Service | Case ledger | Case intake, SLA tracking | PostgreSQL `support_case` |
| Notification Service | Messaging state | Email/push/webhook dispatch | PostgreSQL `notification_job`, Azure Queue |
| Analytics Service | KPIs, dashboards | Aggregated vital metrics | Azure Synapse tables, Data Explorer |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Identity.User.SessionRevoked` | Authentication Service | Subject ULID hash, device hash, revocation reason (`USER_REQUEST` \| `ADMIN_OVERRIDE` \| `SESSION_CAP_EXCEEDED`), issued-at | Purge session ledger, emit `Frontend.Session.Invalidated`, revoke edge cache entries |
| `User.Profile.Updated` | User Management Service | User ULID, roles, profile hash, affected scopes | Refresh cached profile fragments, update portal preference projection |
| `Campaign.Coupon.Issued` | Coupon Service | Coupon code, audience segment, banner metadata | Warm marketing modules for eligible customers, schedule TTL invalidation |
| `Support.Case.Assigned` | Support Service | Case ULID, queue, badge counts | Update corp admin notification badges, push SSE updates |
| `Inventory.Stock.ReservationExpiring` | Inventory Management Service | Reservation id, SKU, expiry timestamp | Notify customer session of at-risk cart items, update prefetch cache |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Frontend.Session.Invalidated` | Notification, Analytics, Authentication | Subject ULID hash, device fingerprint hash, trigger (`forced`, `revocation`, `risk`) | Immediately after session ledger purge |
| `Frontend.EdgeCache.Primed` | Analytics, Observability | Route key, persona, cache scope, TTL, trace id | When asynchronous prefetch warms cache successfully |
| `Frontend.Portal.BadgeUpdated` | Support, Notification | Portal (`customer`, `admin`), badge counts, correlation id | After SSE push confirming badge update |
| `Frontend.Performance.Degraded` | SRE Alerts, Observability | Route key, p95 latency, fallback applied | When latency exceeds thresholds and fallback triggered |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The BFF follows hexagonal principles: HTTP controllers and SSE gateways accept inbound traffic, validate identity, and translate requests into application commands.
Application services coordinate aggregation flows, parallel fan-out to downstream clients, and cache orchestration while maintaining idempotency and correlation context.
Domain services implement composition rules, fallback selection, and personalization logic that merges data from Inventory, Sales, Support, and AI Advise services.
Infrastructure adapters encapsulate REST clients, Redis repositories, and Service Bus publishers, benefiting from shared resilience defaults delivered by the platform starter.

```mermaid
graph TD
  Ingress[REST Controllers<br/>SSE Gateways] --> AppServices[Application Services]
  AppServices --> Domain[Aggregation & Session Domain]
  Domain --> HttpAdapters[Downstream HTTP Client Ports]
  Domain --> CacheAdapters[Redis Repositories]
  Domain --> EventAdapters[Outbox Publisher]
  HttpAdapters --> DownstreamAPIs[Domain Services API Clients]
  CacheAdapters --> Redis[(Redis Edge Cache)]
  EventAdapters --> Outbox[(Outbox Table)]
  Outbox --> Dispatcher[Service Bus Dispatcher]
  Shared[Security / Observability / Flags] -.-> Ingress
  Shared -.-> AppServices
  Shared -.-> Domain
```

### 3.2 Inter-Component Interaction

Controllers accept requests with `Idempotency-Key` headers and attach correlation identifiers using AsyncLocalStorage so fan-out calls share trace metadata.
Application services orchestrate parallel calls using structured concurrency, short-circuiting on errors and selecting cached fallbacks when budgets are exceeded.
Domain services compute persona-aware responses, mask PII, and hand results to cache repositories that apply coalescing locks to prevent thundering herds.
Outbox publishers persist event envelopes alongside mutations, and the dispatcher batch-loads events using `FOR UPDATE SKIP LOCKED` semantics before posting to Service Bus with HMAC signatures.

```mermaid
graph TD
  Controller[CustomerPortalController] --> AuthGuard[Scope & role guard]
  AuthGuard --> AppSvc[CustomerExperienceAppService]
  AppSvc --> FanOut[Parallel fan-out orchestrator]
  FanOut --> InventoryClient[Inventory API Client]
  FanOut --> SalesClient[Sales API Client]
  FanOut --> RecommendationClient[AI Advise Client]
  FanOut --> SupportClient[Support API Client]
  FanOut --> CacheRepository[EdgeCacheRepository]
  CacheRepository --> RedisKV[(Redis)]
  FanOut --> Personalizer[PersonaComposerDomainService]
  Personalizer --> ResponseBuilder[Response masker & formatter]
  AppSvc --> OutboxRepo[(OutboxRepository)]
  OutboxRepo --> Dispatcher[OutboxDispatcher]
  Dispatcher --> ServiceBus[Azure Service Bus]
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Edge cache metadata, session ledger entries, and persona preferences are modeled as lightweight records persisted in Redis with ULID keys.
These entities encapsulate TTL policies, ETag hashes, and persona segmentation flags leveraged by domain services during response composition.
Projector utilities compute derived state such as unread badge counts and coupon eligibility, ensuring cache invalidation remains deterministic.

```mermaid
classDiagram
  class SessionCacheEntry {
    +string sessionId
    +string subjectHash
    +string deviceHash
    +Set~string~ activeScopes
    +Date expiresAt
    +boolean forcedLogout
  }

  class EdgeResponseSnapshot {
    +string key
    +string persona
    +Record payload
    +string etag
    +Date cachedAt
    +Date expiresAt
  }

  class PortalPreference {
    +string persona
    +Map~string,string~ widgetOrder
    +Map~string,boolean~ featureToggles
    +Date updatedAt
  }

  SessionCacheEntry "1" --> "many" EdgeResponseSnapshot : invalidates
  PortalPreference "1" --> "many" EdgeResponseSnapshot : influences
```

#### 4.1.2 Service Classes

Domain services govern aggregation orchestration, session decisions, and cache lifecycle.
Application services compose these domain functions with infrastructure adapters so persona-aware payloads stay consistent regardless of downstream latency or failure.
Telemetry signals (latency, cache hit rates) feed back into the services to adjust strategy during runtime.

```mermaid
classDiagram
  class CustomerAggregationService {
    +fetchHomepage(subjectHash, idempotencyKey)
    +fetchOrders(sub, filters)
    +invalidateSession(sessionId, reason)
    +prefetchRoute(routeKey, persona)
  }

  class AdminAggregationService {
    +fetchOperationsDashboard(storeId, scopes)
    +fetchCaseQueue(queueId)
    +fetchSupplyAlerts()
    +broadcastBadgeUpdate(delta)
  }

  class SessionOrchestratorService {
    +registerSession(sub, deviceHash, scopes)
    +handleRevocation(event)
    +publishInvalidation(sub, trigger)
  }

  CustomerAggregationService --> SessionOrchestratorService
  AdminAggregationService --> SessionOrchestratorService
```

### 4.2 Sequence Diagrams

The BFF coordinates multi-service fan-out while enforcing latency budgets and fallback policies for both customer and corporate personas.

#### 4.2.1 Customer Storefront Personalization Flow

```mermaid
sequenceDiagram
  participant Next as Next.js Customer App
  participant BFF as Frontend BFF
  participant Auth as Authentication Service
  participant Inv as Inventory Service
  participant Pay as Payment Cart Service
  participant AI as AI Advise Service

  Next->>BFF: GET /api/v1/customer/home (JWT + Idempotency-Key)
  BFF->>Auth: POST /introspect (token)
  Auth-->>BFF: 200 scopes + device risk
  par Parallel fan-out
    BFF->>Inv: GET /availability?skuSet=recent
    BFF->>Pay: GET /carts/{ulid}
    BFF->>AI: POST /recommendations (persona context)
  and Cache lookup
    BFF->>Redis: GET edge:response:{hash}
  end
  Inv-->>BFF: Stock summary
  Pay-->>BFF: Cart snapshot
  AI-->>BFF: Recommendation bundle
  Redis-->>BFF: Cache miss
  BFF->>Redis: SET edge:response:{hash}
  BFF-->>Next: 200 AggregatedHomeResponse
  BFF->>ServiceBus: Publish Frontend.EdgeCache.Primed
```

#### 4.2.2 Corp Admin Operations Dashboard

```mermaid
sequenceDiagram
  participant AdminApp as Next.js Admin App
  participant BFF as Frontend BFF
  participant Auth as Authentication Service
  participant Sales as Sales Management
  participant Support as Support Service
  participant Delivery as Delivery Service

  AdminApp->>BFF: GET /api/v1/admin/operations/dashboard (JWT w/ admin scope)
  BFF->>Auth: POST /introspect (token)
  Auth-->>BFF: 200 + roles (`admin`, `support`)
  BFF->>Redis: GET edge:response:{storeId}
  alt Cache hit valid
    Redis-->>BFF: Snapshot
  else Cache miss
    Redis-->>BFF: nil
    par Fan-out
      BFF->>Sales: GET /api/v1/orders/summary?storeId=*
      BFF->>Support: GET /api/v1/cases/summary?queue=store
      BFF->>Delivery: GET /api/v1/fulfillment/backlog?storeId=*
    end
    Sales-->>BFF: Order KPIs
    Support-->>BFF: Case badges
    Delivery-->>BFF: Backlog metrics
    BFF->>Redis: SET edge:response:{storeId} (ttl=45s)
  end
  BFF-->>AdminApp: 200 AdminDashboardAggregate
  BFF->>ServiceBus: Publish Frontend.Portal.BadgeUpdated
```

## 5. ER Diagram Design

The BFF has no dedicated relational domain tables; instead it models session and cache state in Redis while persisting an outbox ledger within PostgreSQL shared infra.
The ER diagram captures virtual entities used for documentation and observability, ensuring cache keys and TTLs stay predictable and auditable.

### 5.1 Database Design

```mermaid
erDiagram
  SESSION_LEDGER ||--o{ EDGE_CACHE_SNAPSHOT : invalidates
  SESSION_LEDGER {
    string session_id PK
    string subject_hash
    string device_hash
    datetime expires_at
    boolean forced_logout
  }
  EDGE_CACHE_SNAPSHOT {
    string cache_key PK
    string persona
    string etag
    datetime cached_at
    datetime ttl_until
  }
  PORTAL_PREFERENCE {
    string persona PK
    json widget_order
    json feature_toggles
    datetime updated_at
  }
  SESSION_LEDGER ||--o{ PORTAL_PREFERENCE : informs
  OUTBOX_EVENT {
    uuid id PK
    string type
    datetime occurred_at
    string payload_hash
    json payload
    boolean published
  }
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `SESSION_LEDGER` | `UNIQUE(subject_hash, device_hash)` | Prevent duplicate device sessions and enable revocation lookup |
| `SESSION_LEDGER` | TTL enforced at Redis layer (45 minutes default) | Auto-expire idle sessions while retaining audit logs downstream |
| `EDGE_CACHE_SNAPSHOT` | `INDEX persona_cached_at` | Speed up persona cache sweeps and TTL audits |
| `PORTAL_PREFERENCE` | `CHECK(json_typeof(widget_order) = 'array')` | Ensure widget order arrays stay well-formed |
| `OUTBOX_EVENT` | `INDEX published_false_created_at` | Efficient batching for dispatcher polling |

## 6. RESTful API Endpoint Design

### 6.1 Customer Portal API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/customer/home` | Aggregated home payload (inventory, recommendations, loyalty badges) | Headers: `Authorization`, `Idempotency-Key`; Query optional `prefetch=true` | `200 OK` `CustomerHomeAggregate`, `202 Accepted` for async prefetch |
| GET | `/api/v1/customer/orders` | Paginated order history with fulfillment + support indicators | Query: `cursor`, `limit<=50`, `status`; Headers: `Idempotency-Key` | `200 OK` `OrderHistoryCollection`, `206 Partial` for streaming |
| POST | `/api/v1/customer/sessions/invalidate` | Explicit logout request with device metadata | Body: `{ deviceHash }`; Headers: `Idempotency-Key` | `202 Accepted` (event published), Problem+JSON on conflict |
| GET | `/api/v1/customer/notifications/badges` | Returns unread counts for support cases, coupons, shipments | Headers: `Authorization`; Query optional `includeDetailed=true` | `200 OK` `BadgeCounterResponse` |
| GET | `/api/v1/customer/coupons/eligible` | Lists active coupons for persona, cached per segment | Headers: `Authorization`; Query `segment`, `channel` | `200 OK` `CouponList` |

### 6.2 Corporate Administrator API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/admin/operations/dashboard` | Aggregated KPIs for orders, support, fulfillment | Headers: `Authorization`; Query: `storeId`, `timezone` | `200 OK` `AdminDashboardAggregate` |
| GET | `/api/v1/admin/cases/queues` | Returns queue summaries and badge counts | Query: `queue`, `since`; Headers: `Idempotency-Key` | `200 OK` `CaseQueueSummary` |
| GET | `/api/v1/admin/inventory/alerts` | Aggregates low-stock alerts for assigned stores | Query: `storeId`, `severity`; Headers: `Authorization` | `200 OK` `InventoryAlertCollection` |
| POST | `/api/v1/admin/sessions/revoke` | Forces logout for staff device (requires dual authorization) | Body: `{ staffIdHash, deviceHash, reason }`; Headers: `Idempotency-Key` | `202 Accepted`, `403 Forbidden` if missing secondary approval |
| GET | `/api/v1/admin/feature-flags/evaluate` | Returns active feature flags for admin UI persona | Query: `persona`, `storeId`; Headers: `Authorization` | `200 OK` `FeatureFlagEvaluation` |

### 6.3 Shared Utility API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/common/health` | Health, dependency probes, and build metadata | None | `200 OK` with dependency matrix |
| GET | `/api/v1/common/prefetch` | Prefetch aggregator for static ISR routes | Query: `route`, `persona`; Headers: `Authorization` optional (public routes) | `202 Accepted` with trace id, `400` invalid route |
| GET | `/api/v1/common/sse` | Server-sent events stream for badge updates | Headers: `Authorization`; Query: `persona` | `200 OK` event stream, `429` on connection limit |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 CustomerPortalController

Handles customer-facing aggregated endpoints with strict idempotency, caching, and fallback logic.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getHome()` | Returns cached or freshly aggregated home payload | `subjectHash`, `persona`, `idempotencyKey` | `CustomerHomeAggregate` | Validates scopes, coalesces requests, writes cache snapshot |
| `listOrders()` | Returns paginated order history with support indicators | `cursor`, `limit`, `status`, `subject` | `OrderHistoryCollection` | Fans out to Sales, Support, Payment, merges results, enforces cursor limits |
| `invalidateSession()` | Forces session revocation | `sessionId`, `deviceHash`, `reason` | `202 Accepted` | Stores revocation intent, persists outbox, publishes invalidation |

#### 7.1.2 AdminPortalController

Provides corp administrator dashboards, queue badges, and session controls.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getOperationsDashboard()` | Aggregates KPIs across services | `storeId`, `timezone`, `roles` | `AdminDashboardAggregate` | Applies store scoping, parallel requests, caches by persona+store |
| `listCaseQueues()` | Summarizes case queues | `queue`, `since`, `persona` | `CaseQueueSummary` | Merges Support queue stats, publishes badge update on delta |
| `revokeStaffSession()` | Revokes staff device session | `staffIdHash`, `deviceHash`, `reason`, `approver` | `202 Accepted` | Validates dual authorization, updates ledger, publishes event |

### 7.1.3 SessionController

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getSessionContext()` | Returns current session metadata and active features | `sub`, `deviceHash` | `SessionContext` | Reads session ledger, merges feature flags, excludes sensitive claims |
| `postHeartbeat()` | Extends session validity if device compliance intact | `sub`, `deviceHash`, `clientVersion` | `204 No Content` | Validates compliance, extends TTL, logs metrics |

### 7.2 Application Service Classes

#### 7.2.1 CustomerExperienceAppService

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `composeHomeResponse()` | Build aggregated home payload | `sub`, `persona`, `idempotencyKey` | `CustomerHomeAggregate` | Orchestrates fan-out, applies personalization, caches result |
| `composeOrderHistory()` | Build order history page | `sub`, `cursor`, `limit`, `filters` | `OrderHistoryCollection` | Coordinates Sales, Support, Payment clients with fallback |
| `prefetchRoute()` | Warm cache for ISR route | `routeKey`, `persona` | `void` | Schedules asynchronous prefetch, emits metrics |

#### 7.2.2 AdminOperationsAppService

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `composeDashboard()` | Build corp admin dashboard view | `storeId`, `roles` | `AdminDashboardAggregate` | Enforces store scoping, merges KPIs, handles degraded data |
| `buildQueueSummary()` | Summarize support queues | `queueIds`, `persona` | `CaseQueueSummary` | Normalizes Support data, triggers SSE update |
| `forceStaffLogout()` | Process staff logout request | `staffHash`, `deviceHash`, `reason`, `approver` | `void` | Validates approvals, records ledger, publishes invalidation event |

#### 7.2.3 SessionLifecycleAppService

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `register()` | Store session in ledger | `sub`, `deviceHash`, `scopes`, `expiresAt` | `SessionCacheEntry` | Writes Redis entry, ensures TTL compliance |
| `handleRevocationEvent()` | Respond to revocation event | `Identity.User.SessionRevoked` payload | `void` | Purges ledger, updates caches, publishes `Frontend.Session.Invalidated` |
| `auditSession()` | Emit telemetry snapshot | `sub`, `sessionId` | `void` | Pushes metrics to Application Insights |

### 7.3 Domain Service Classes

#### 7.3.1 PersonaComposerDomainService

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `mergeInventory()` | Merge inventory data into persona payload | `stock`, `persona` | `PersonaInventorySection` | Applies store filters, sorts by availability, tags expiring reservations |
| `mergeSupportBadges()` | Merge support badge counts | `caseSummary`, `persona` | `BadgeSection` | Highlights urgent cases, adjusts copy by persona |
| `applyFeatureFlags()` | Evaluate feature toggles | `featureFlags`, `persona` | `FeatureFlagState` | Intersects App Config flags with persona, logs evaluation |

#### 7.3.2 SessionSecurityDomainService

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `evaluateRisk()` | Determine session risk level | `deviceHash`, `signals`, `geo` | `RiskDecision` | Combines signals from Authentication, heuristics, flags forced logout |
| `sanitizePayload()` | Redact PII before caching | `payload` | `SanitizedPayload` | Hashes sub, removes emails, masks addresses |
| `computeCacheKey()` | Build deterministic cache key | `routeKey`, `persona`, `scopeHash` | `string` | Uses ulid+hash with TTL compliance to avoid collisions |

### 7.4 Repository Classes

#### 7.4.1 EdgeCacheRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `getSnapshot()` | Retrieve cache entry | `key` | `EdgeResponseSnapshot?` | Uses Redis GET + TTL metadata; logs hit/miss |
| `storeSnapshot()` | Persist snapshot | `key`, `payload`, `ttl` | `void` | Ensures payload sanitized, sets `NX` lock to avoid stampede |
| `evictBySubject()` | Remove caches by subject | `subjectHash` | `int` evicted count | Scans key pattern `edge:*:{subjectHash}` batch size 500 |

#### 7.4.2 PortalPreferenceRepository

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `getPreferences()` | Retrieve portal preference record | `persona` | `PortalPreference` | Uses Redis Hash, fallback to static default |
| `updatePreferences()` | Update preference record | `persona`, `payload` | `void` | Stores hashed diff, updates `updated_at` field |
| `listPersonas()` | Enumerate personas with overrides | None | `string[]` | SCAN with `portal:pref:*` pattern |

### 7.5 Event Processing Classes

#### 7.5.1 SessionInvalidationConsumer

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onMessage()` | Process `Identity.User.SessionRevoked` event | `ServiceBusMessage` | `void` | Validates signature (ADR-0008), purges session ledger, publishes `Frontend.Session.Invalidated` |

#### 7.5.2 FrontendEventPublisher

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishInvalidation()` | Dispatch `Frontend.Session.Invalidated` | `FrontendSessionInvalidatedPayload` | `void` | Writes outbox row, signs payload, publishes with retry+jitter |
| `publishCachePrimed()` | Dispatch `Frontend.EdgeCache.Primed` | `CachePrimedPayload` | `void` | Batch writes to outbox for aggregator prefetch completions |
| `publishBadgeUpdate()` | Dispatch `Frontend.Portal.BadgeUpdated` | `BadgeUpdatePayload` | `void` | Only publishes when delta exceeds threshold to reduce noise |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The BFF integrates with downstream REST APIs over mTLS-enabled connections, using typed clients generated from OpenAPI specs with consistent timeout (800 ms) and retry (100/300/700 ms + jitter) policies.
Authentication introspection, order orchestration, and case badge updates rely on synchronous interactions, while session invalidation and cache priming propagate asynchronously through Service Bus.
Edge caches are versioned using ETags supplied by downstream services, allowing optimistic reuse until invalidation events arrive.

```mermaid
sequenceDiagram
  participant FD as Front Door
  participant APIM as API Management
  participant BFF as Frontend BFF
  participant Downstream as Domain Services

  FD->>APIM: HTTPS request (WAF inspected)
  APIM->>BFF: Authenticated request + policy headers
  BFF->>Downstream: REST fan-out with correlation ids
  Downstream-->>BFF: Domain responses + ETags
  BFF-->>APIM: Aggregated response
  APIM-->>FD: Response forwarded to client
  BFF->>ServiceBus: Publish invalidation / metrics events
```

Principles of Integration:

1. Enforce per-client scopes and store filters using Entra ID claims and API Management policies before hitting the BFF.
2. Apply parallel fan-out with structured concurrency and enforce cumulative latency budgets (p95 < 400 ms) before caching fallback data.
3. Ensure every downstream response is validated against schema guards (Zod) and sanitized before caching or returning to clients.
4. Rely on Service Bus events and Redis version stamps to keep caches consistent without cross-service polling.
5. Capture distributed tracing context at ingress and propagate `traceparent` headers to all downstream calls for observability.

### 8.2 Event Integration Flows

#### 8.2.1 Session Revocation Propagation

```mermaid
flowchart TD
  AuthRevoked[Identity.User.SessionRevoked]
    --> BFFConsumer[SessionInvalidationConsumer]
  BFFConsumer --> PurgeLedger[Purge session ledger + cache]
  PurgeLedger --> PublishFrontend[Publish Frontend.Session.Invalidated]
  PublishFrontend --> NotificationSvc[Notification Service clears push tokens]
  PublishFrontend --> AnalyticsSvc[Analytics updates session metrics]
  PurgeLedger --> SSEHub[Notify active SSE connections]
```

#### 8.2.2 Coupon Campaign Cache Priming

```mermaid
flowchart TD
  CouponIssued[Campaign.Coupon.Issued]
    --> BFFConsumer[CouponProjectionUpdater]
  BFFConsumer --> SegmentMatch[Check segment overlap]
  SegmentMatch -->|eligible| WarmCache[Warm edge cache entries]
  WarmCache --> PublishPrimed[Publish Frontend.EdgeCache.Primed]
  SegmentMatch -->|not eligible| LogSkip[Log metrics skip]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Service Bus subscriptions enforce `MaxDeliveryCount=5` with ordering preserved per session ULID.
- Outbox dispatcher uses incremental sequence numbers to guarantee `Frontend.*` events publish in order.
- Redis cache entries store version stamps; stale updates rejected when version mismatches occur.

#### 8.3.2 Cache Consistency Management

Redis caches include persona + route + version suffix, and every update increments a version counter stored alongside the payload.
When events indicate a stale cache, the version counter invalidates old entries, and the next request triggers prefetch.
Fallback responses include `x-cache-fallback: true` header so clients can refresh proactively.

```mermaid
flowchart TD
  ReceiveEvent[Receive update event] --> ReadVersion[Read redis version]
  ReadVersion --> Compare[Compare versus payload version]
  Compare -->|newer| Invalidate[Invalidate cache key]
  Invalidate --> SchedulePrefetch[Schedule background prefetch]
  Compare -->|older| Ignore[Skip update]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `personaVersion` | Incremented on profile update | Ensures feature toggles align with latest persona data |
| `edgeEtag` | Updated after downstream ETag change | Prevents serving stale aggregated response |
| `badgeCount` | Updated when Support queues change | SSE pushes include checksum to avoid drift |
| `sessionTTL` | Refreshed via heartbeat if compliance green | Sessions expire uniformly across BFF nodes |
| `cacheVersion` | Global counter per route | Invalidates caches after deployments or schema drift |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

The BFF degrades gracefully when downstream services fail by serving cached data with freshness headers, returning partial responses, or triggering skeleton UIs flagged by telemetry.
Circuit breakers trip after 10% failure rate over 60 seconds, rerouting traffic to cached fallbacks and emitting `Frontend.Performance.Degraded`.
All errors map to RFC7807 Problem+JSON payloads with correlation ids and recommended retry strategies.

Strategy Explanation:

- Prioritize serving cached data with explicit `x-data-stale: true` headers when downstream latency exceeds threshold.
- Fallback to skeleton responses with actionable messaging rather than total failure for corp admin dashboards.
- Bubble up errors only when security or data integrity would be compromised (e.g., token validation failure).
- Trigger automated incident runbooks when fallback ratio exceeds 30% within 5 minutes.

#### 8.4.2 Data Repair / Recovery Functions

| Function | Description | Execution Method |
| --- | --- | --- |
| `rebuild-edge-cache` | Rebuild cache entries for route/persona combinations | CLI command `pnpm bff cache:rebuild --route home` |
| `replay-frontend-events` | Replay outbox events starting from timestamp | Ops script invoking `/internal/outbox/replay` |
| `invalidate-session` | Force session invalidation for subject hash list | Support tool calling admin API with dual approval |
| `sync-portal-preferences` | Synchronize preferences from source-of-truth repo | GitOps job triggered post-merge |
| `purge-sse-connections` | Close stale SSE connections crossing limit | Admin CLI `pnpm bff sse:purge --persona admin` |

```mermaid
flowchart TD
  DetectDrift[Detect cache drift] --> SelectRecovery[Select recovery function]
  SelectRecovery --> ExecuteTool[Execute CLI / Ops API]
  ExecuteTool --> Monitor[Monitor metrics + logs]
  Monitor --> ConfirmResolved[Confirm drift resolved]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 New Channel Onboarding

Description: Adding a new customer or corp admin experience requires bootstrapping edge caches, feature flags, and persona mappings while verifying downstream scopes.

#### 9.1.1 Customer Persona Provisioning

```mermaid
flowchart TD
  DefinePersona[Define new persona config] --> FlagSetup[Configure feature flags]
  FlagSetup --> PrefetchRoutes[Warm critical routes via /prefetch]
  PrefetchRoutes --> ValidateNext[Run Next.js integration tests]
  ValidateNext --> Promote[Promote config via FluxCD]
```

Detailed Steps:

1. Product team defines persona mapping and default widget order, committed to config repo.
2. Feature flags toggled in Azure App Configuration with rollout metrics and guardrails.
3. DevOps runs `/api/v1/common/prefetch` for new persona routes to seed caches.
4. Playwright suite validates response shape and fallback logic before promotion.
5. FluxCD deploys new config; telemetry dashboards track initial performance.

#### 9.1.2 Corp Admin Console Expansion

```mermaid
flowchart TD
  IdentifyStores[Identify store scope] --> ScopeAuth[Update API Management scopes]
  ScopeAuth --> PrefetchAdmin[Prefetch admin dashboards]
  PrefetchAdmin --> TrainStaff[Train staff tooling]
  TrainStaff --> GoLive[Enable feature flag globally]
```

Detailed Steps:

1. Operations selects store IDs and roles requiring access.
2. API Management policies updated to inject new scopes, validated against Authentication.
3. BFF prefetches admin dashboards to ensure caches ready before go-live.
4. Staff training conducted with staging environment, verifying SSE badge updates.
5. Feature flag flipped with progressive rollout (1% → 10% → 25% → 100%).

### 9.2 Peak-Season Frontend Operations

Description: During high-traffic periods, the BFF scales horizontally and leverages caches to protect downstream systems.

#### 9.2.1 Checkout Surge Handling

```mermaid
flowchart TD
  SurgeDetected[Detect surge via metrics] --> ScaleOut[Scale BFF pods via HPA]
  ScaleOut --> EnableCoalescing[Activate request coalescing flag]
  EnableCoalescing --> MonitorFallback[Monitor fallback ratio]
  MonitorFallback --> Reset[Reset settings post-surge]
```

Detailed Steps:

1. HPA triggers additional BFF pods when p99 latency rises above 250 ms.
2. `FEAT_FRONTEND_EDGE_REVALIDATE` toggled to enable request coalescing for checkout routes.
3. Observability dashboards track fallback ratio and Service Bus event volume.
4. Notification Service consumes `Frontend.Performance.Degraded` to inform on-call SRE.
5. Post-surge, caches refreshed and feature flags reset to baseline.

### 9.5 Integration with Downstream Microservices

Description: Routine operations rely on the BFF to maintain cohesive data across services.

#### 9.5.1 Support Escalation Visibility

```mermaid
flowchart TD
  SupportEscalation[Support.Case.Escalated event] --> BFFBadge[Update admin badges]
  BFFBadge --> SSEPush[Push SSE update]
  SSEPush --> AdminUI[Admin UI refresh]
  AdminUI --> Acknowledge[Admin acknowledges case]
```

Detailed Steps:

1. Support Service publishes `Support.Case.Escalated`.
2. BFF updates corp admin badge cache and emits SSE update to active dashboards.
3. Admin UI receives SSE event, surfaces escalated case banner.
4. Admin acknowledges in Next.js console, triggering Support API call through BFF.
5. Badge counts recomputed and `Frontend.Portal.BadgeUpdated` published.

### 9.6 Experience & Screen Design Refresh

#### 9.6.1 Customer-Facing Screen Inventory

| Screen | Purpose | Primary BFF Endpoint(s) | Key Downstream Data Sources | Feature Flags / Notes |
| --- | --- | --- | --- | --- |
| Customer Home | Landing surface showing personalised offers, shipment status, loyalty balance, and pickup reminders. | `GET /api/v1/customer/home`, `GET /api/v1/customer/notifications/badges` | Inventory (availability), Sales (orders), Loyalty (balance/tier), Support (open cases), Delivery (shipments/pickups) | Uses `FEAT_FRONTEND_EDGE_REVALIDATE` for coalesced fetches; fallback snapshot allowed when downstream latency > budget. |
| Product Discovery Drawer | Inline modal fed from recommendation stream for upsell/cross-sell content. | `POST /api/v1/recommendations/checkout` (proxied via BFF) | AI Advise Service, Catalog projections | Hidden behind `FEAT_RECO_EDGE_PERSONA`; disabled when recommendation SLA breached. |
| Order History | Paginated order timeline with fulfilment and support indicators. | `GET /api/v1/customer/orders`, `GET /api/v1/customer/notifications/badges` | Sales (order timeline), Delivery (shipment events), Support (case counts) | Enforces `limit<=50`; skeleton UI served when cache stale > 60s. |
| Order Detail Overlay | Detailed view of a single order, shipment events, pickup window, and support escalation CTA. | `GET /api/v1/shipments/{shipmentId}` via BFF aggregation, `GET /api/v1/shipments/{shipmentId}/events` | Delivery (shipment, events), Support (linked cases), Payment (authorisation status) | Prefetch triggered from order list; fallback includes cached event timeline. |
| Loyalty & Coupons Hub | Shows loyalty balance, expiring points, eligible coupons. | `GET /api/v1/loyalty/customers/{customerId}/balance` (aggregated), `GET /api/v1/customer/coupons/eligible` | Loyalty service, Coupon service | Coupon panel hidden when `couponEligible=false`; expiry reminders flagged as `SENSITIVE_ORDER`. |
| Support Case Console | Allows customer to review case status, add notes, or escalate. | `GET /api/v1/support/cases` (aggregated projection), `POST /api/v1/support/cases/{caseId}/notes` | Support service | SSE badge count decremented on read; idempotent note submission enforced via header. |
| Session & Security Center | Device overview and logout controls. | `POST /api/v1/customer/sessions/invalidate`, `GET /api/v1/customer/home` (session card fragment) | Authentication service (session ledger) | Forced logout requires MFA confirmation when `SAFE_FRONTEND_SESSION_STRICT` enabled. |

#### 9.6.2 Customer Screen Transition Diagram

```mermaid
stateDiagram-v2
  [*] --> AuthComplete
  AuthComplete --> CustomerHome : JWT validated\nGET /api/v1/customer/home
  CustomerHome --> ProductDiscovery : CTA "Discover more"\nPOST /api/v1/recommendations/checkout
  ProductDiscovery --> CustomerHome : Close drawer
  CustomerHome --> OrderHistory : "View orders"\nGET /api/v1/customer/orders
  OrderHistory --> OrderDetail : Select order\nGET /api/v1/shipments/{id}/events
  OrderDetail --> SupportCaseConsole : "Need help"\nGET /api/v1/support/cases
  SupportCaseConsole --> SupportCaseConsole : Add note\nPOST /api/v1/support/cases/{id}/notes
  SupportCaseConsole --> CustomerHome : Back to dashboard
  OrderHistory --> LoyaltyCoupons : "Rewards"
  LoyaltyCoupons --> CouponDetail : Apply coupon\nGET /api/v1/customer/coupons/eligible
  CouponDetail --> Checkout : "Use in checkout"\nPrefetch cart totals
  Checkout --> SessionSecurity : Post-purchase
  SessionSecurity --> Logout : Force logout\nPOST /api/v1/customer/sessions/invalidate
  Logout --> [*]
  CustomerHome --> SessionSecurity : "Manage devices"
  CustomerHome --> Notifications : SSE badge tap\nGET /api/v1/customer/notifications/badges
  Notifications --> CustomerHome : Close panel
```

*SSE badge updates keep `CustomerHome`, `OrderHistory`, and `SupportCaseConsole` in sync without full reload; cached fallbacks served if any downstream dependency trips its circuit breaker.*

#### 9.6.3 Corp Admin Screen Inventory

| Screen | Purpose | Primary BFF Endpoint(s) | Key Downstream Data Sources | Feature Flags / Notes |
| --- | --- | --- | --- | --- |
| Operations Dashboard | Executive overview aggregating order throughput, fulfilment SLA, support backlog, and revenue KPIs. | `GET /api/v1/admin/operations/dashboard`, `GET /api/v1/common/prefetch` (warm) | Sales (orders), Delivery (shipments), Support (badges), Analytics (KPI projections) | `SCOPE_admin.operations` required; skeleton tiles displayed when fallback ratio > 0.2. |
| Support Queue Monitor | Real-time queue composition with SLA timers, escalation alerts, and badge metrics. | `GET /api/v1/admin/cases/queues`, SSE `/api/v1/common/sse?persona=admin` | Support service, Notification service | Badge updates throttled via priority queue; `SAFE_FRONTEND_SSE_THROTTLE` toggles when backlog > 500. |
| Case Detail Workspace | Deep dive on a single case with timeline, attachments, AI assistance actions. | `GET /api/v1/support/cases/{caseId}`, `POST /api/v1/support/cases/{caseId}:ai-*` | Support service, AI Advise service | AI actions guarded by `FEAT_RECO_SUPPORT_AI`; logs audit events. |
| Fulfilment Drilldown | Highlights at-risk shipments, pickup utilisation, carrier exceptions. | `GET /api/v1/shipments`, `GET /api/v1/shipments/{id}/exceptions`, `GET /api/v1/pickup-locations/{locationId}/availability` | Delivery service, Inventory service | Displays carrier webhook signature status; colour-coded vs promised delivery. |
| Inventory Alert Board | Visualises low-stock alerts per store, integrates with procurement tasks. | `GET /api/v1/admin/inventory/alerts` | Inventory service, Sales service | Uses `storeId` filter derived from Entra ID roles; export CSV via Next.js client. |
| Staff Session Control | Lists active staff sessions and permits revocation. | `POST /api/v1/admin/sessions/revoke`, `GET /api/v1/customer/home` (shared session data) | Authentication service | Dual approval enforced; audit trail captured by Logging & Audit service. |
| Feature Flag Console | Displays effective feature flags for persona/store combinations. | `GET /api/v1/admin/feature-flags/evaluate` | Azure App Configuration | Adjustments require change ticket; metrics panel surfaces rollout KPIs. |

#### 9.6.4 Corp Admin Screen Transition Diagram

```mermaid
stateDiagram-v2
  [*] --> AdminAuth
  AdminAuth --> OperationsDashboard : Role check\nGET /api/v1/admin/operations/dashboard
  OperationsDashboard --> SupportQueueMonitor : Click "Support queues"
  SupportQueueMonitor --> CaseDetailWorkspace : Select case\nGET /api/v1/support/cases/{caseId}
  CaseDetailWorkspace --> AIAssist : Trigger AI summarise\nPOST /api/v1/support/cases/{caseId}:ai-summarize
  AIAssist --> CaseDetailWorkspace : Summary returned / fallback
  CaseDetailWorkspace --> Escalate : "Escalate case"\nPOST /api/v1/support/cases/{caseId}:escalate
  Escalate --> SupportQueueMonitor : SSE badge update
  OperationsDashboard --> FulfilmentDrilldown : Alert tile click\nGET /api/v1/shipments
  FulfilmentDrilldown --> ExceptionDetail : View exception\nGET /api/v1/shipments/{id}/exceptions
  FulfilmentDrilldown --> PickupCapacity : View pickups\nGET /api/v1/pickup-locations/{locationId}/availability
  OperationsDashboard --> InventoryAlertBoard : "Inventory alerts"
  InventoryAlertBoard --> ProcurementTask : Deep link to sales service
  OperationsDashboard --> StaffSessionControl : "Active staff sessions"
  StaffSessionControl --> RevokeSession : Submit revoke\nPOST /api/v1/admin/sessions/revoke
  RevokeSession --> OperationsDashboard : Confirmation
  OperationsDashboard --> FeatureFlagConsole : "Feature flags"
  FeatureFlagConsole --> OperationsDashboard : Close panel
  OperationsDashboard --> Logout : Menu action
  Logout --> [*]
```

*SSE streams maintain `SupportQueueMonitor` badge freshness; feature flag evaluations cached per persona to minimise App Configuration latency. Admin drilldown paths log audit breadcrumbs for every navigation to comply with Section 12 controls.*

### 9.7 Cross-Service Integration Matrix

The BFF never exposes raw microservice APIs directly to clients; instead it orchestrates downstream calls for each UI surface. The tables below enumerate how customer and admin screens leverage every backend service defined in `TODO/all-endpoints.md`, including the exact microservice REST endpoints invoked via BFF adapters, request sequencing, and cache behaviour.

#### 9.7.1 Authentication Service (`projects/01-authentication-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Initial session bootstrap (customer/admin) | `POST /api/v1/customer/sessions/invalidate` (logout confirmation), `GET /api/v1/customer/home` (session card), `POST /api/v1/admin/sessions/revoke` | `POST /api/v1/auth/sessions`, `POST /api/v1/auth/sessions/refresh`, `DELETE /api/v1/auth/sessions/{sessionId}`, `POST /api/v1/auth/mfa/verify` | Next.js apps call BFF, which exchanges tokens, enforces MFA, and persists session ledger. Logout flows cascade revocation events so edge caches purge quickly. |
| Device & security center | `GET /api/v1/customer/home` fragment, `POST /api/v1/customer/sessions/invalidate` | `GET /api/v1/auth/sessions/self` | Displays active sessions, supports forced logout with optimistic confirmation. |

#### 9.7.2 User Management Service (`projects/02-user-management-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Profile widget on customer home | `GET /api/v1/customer/home` | `GET /api/v1/users/{userId}`, `GET /api/v1/users/{userId}/preferences` | Aggregates display name, locale, preference toggles for personalised layout; cached per persona. |
| Admin identity audit panel | `GET /api/v1/admin/operations/dashboard` | `GET /api/v1/users/{userId}/roles`, `POST /api/v1/users/{userId}/roles/{role}/approve` | Shows pending role requests; approvals trigger event cascade to refresh admin console. |

#### 9.7.3 Inventory Management Service (`projects/03-inventory-management-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Customer home inventory tiles & recommendations | `GET /api/v1/customer/home`, `POST /api/v1/recommendations/checkout` | `GET /api/v1/inventory/availability`, `GET /api/v1/products`, `GET /api/v1/inventory/stock-items/{sku}` | Supplies stock status and product metadata for featured items; responses cached with short TTL. |
| Admin inventory alert board | `GET /api/v1/admin/inventory/alerts` | `GET /api/v1/inventory/availability`, `GET /api/v1/inventory/replenishment-suggestions`, `GET /api/v1/products/{productId}` | Provides store-level alerting; BFF merges with procurement data for dashboards. |

#### 9.7.4 Sales Management Service (`projects/04-sales-management-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Order history list & detail | `GET /api/v1/customer/orders`, `GET /api/v1/shipments/{shipmentId}/events` | `GET /api/v1/orders/{orderId}`, `GET /api/v1/orders/{orderId}/view`, `GET /api/v1/orders/{orderId}/timeline`, `GET /api/v1/shipments/order/{orderId}` | Fans out to fetch command and read models, merging timeline, procurement, and shipment data for display. |
| Admin operations dashboard | `GET /api/v1/admin/operations/dashboard` | `GET /api/v1/procurement-tasks`, `GET /api/v1/procurement-tasks/order/{orderId}` | Presents outstanding tasks, escalate prompts for corp staff. |

#### 9.7.5 Payment & Cart Service (`projects/05-payment-cart-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Checkout orchestration drawer | `POST /api/v1/recommendations/checkout` adapter, `GET /api/v1/customer/home` (cart summary) | `POST /api/v1/carts`, `POST /api/v1/carts/{cartId}/items`, `GET /api/v1/carts/{cartId}`, `GET /api/v1/carts/{cartId}/totals`, `POST /api/v1/payments/{paymentIntentId}/capture` | Coordinates cart creation, total calculation, and payment capture; BFF handles idempotency keys per UI action. |
| Abandoned cart reminders (admin) | `GET /api/v1/admin/operations/dashboard` | `GET /api/v1/admin/carts/abandoned/stats`, `POST /api/v1/admin/carts/{cartId}/recover` | Allows corp agents to trigger recovery campaigns directly. |

#### 9.7.6 Loyalty & Point Service (`projects/06-point-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Loyalty hub card | `GET /api/v1/customer/home`, `GET /api/v1/customer/coupons/eligible` | `GET /api/v1/loyalty/customers/{customerId}/balance`, `GET /api/v1/loyalty/customers/{customerId}/expirations` | Shows balance, expiring points; cached with 60-second TTL to balance freshness and load. |
| Admin loyalty operations | `GET /api/v1/admin/operations/dashboard` | `POST /admin/v1/loyalty/replay-outbox`, `POST /admin/v1/loyalty/rebuild-projection` | Exposes repair actions behind admin scope for support workflows. |

#### 9.7.7 Coupon Service (`projects/07-coupon-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Customer rewards centre | `GET /api/v1/customer/coupons/eligible` | `POST /api/v1/coupons/validate`, `GET /api/v1/coupons/{id}`, `GET /api/v1/campaigns/{id}` | Validates coupon eligibility during checkout, surfaces campaign metadata. |
| Admin campaign console | `GET /api/v1/admin/operations/dashboard` | `GET /api/v1/campaigns`, `POST /api/v1/campaigns/{id}/activate`, `POST /admin/v1/coupons/rebuild-cache` | Enables marketing staff to manage campaigns and purge caches when rules change. |

#### 9.7.8 AI Advise Service (`projects/08-ai-advise-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Upsell modules on customer home & checkout | `POST /api/v1/recommendations/checkout`, `GET /api/v1/customer/home` | `POST /api/v1/recommendations/checkout`, `POST /api/v1/recommendations/feedback`, `GET /api/v1/recommendations/profiles/{customerHash}` | Provides personalised product suggestions; BFF logs guardrail metrics and respects fallback hierarchy when AI flag disabled. |
| Support AI assistance | `POST /api/v1/support/cases/{caseId}:ai-*` | Same endpoints | Admin workspace invokes summarise/classify/reply flows, with BFF enforcing quotas and audit logging. |

#### 9.7.9 Delivery Service (`projects/09-delivery-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Order detail shipping timeline | `GET /api/v1/shipments/{shipmentId}/events`, `GET /api/v1/customer/orders` | `GET /api/v1/shipments/{shipmentId}`, `GET /api/v1/shipments/{shipmentId}/events`, `GET /api/v1/shipments/{shipmentId}/exceptions` | Renders carrier status, exceptions, pickup information; cached per shipment to reduce load during peak tracking. |
| Admin fulfilment drilldown | `GET /api/v1/shipments`, `GET /api/v1/pickup-locations/{locationId}/availability`, `POST /api/v1/admin/repair/replay-events` | `POST /api/v1/shipments/{shipmentId}/labels`, `PATCH /api/v1/shipments/{shipmentId}`, `POST /api/v1/pickups/{shipmentId}/reschedule`, `POST /api/v1/pickups/{pickupId}/cancel` | Allows staff to adjust shipments, reschedule pickups, and run repair utilities through admin workflow with appropriate scopes. |

#### 9.7.10 Support Service (`projects/10-support-service`)

| UI Surface | BFF Entry Point | Downstream Endpoint(s) | Purpose & Notes |
| --- | --- | --- | --- |
| Customer support console | `GET /api/v1/support/cases`, `POST /api/v1/support/cases/{caseId}/notes`, `POST /api/v1/support/cases/{caseId}:ai-*` | `POST /api/v1/support/cases`, `GET /api/v1/support/cases/{caseId}`, `POST /api/v1/support/cases/{caseId}:assign`, `POST /api/v1/support/cases/{caseId}:close`, `POST /api/v1/support/cases/{caseId}:snooze`, `POST /api/v1/support/cases/{caseId}:resume` | Customers open, review, and update cases; BFF ensures SLA timers surface via badge updates. |
| Admin queue monitor & SLA control | `GET /api/v1/admin/cases/queues`, `POST /api/v1/support/cases/slas:tick` | Same endpoints plus `POST /api/v1/support/cases/{caseId}:escalate`, `POST /api/v1/support/cases/{caseId}:ai-summarize` | Enables triage, escalation, and SLA adjustments with full audit trace and SSE badge pushes. |

*All downstream calls are executed through typed adapters that enforce TLS, mTLS when required, and propagate `traceparent` headers. Feature flags defined in Section 9.6 ensure risky integrations can be toggled or rolled back without redeploying the clients.*

### 9.8 Domain Screen Design Catalogue

The following subsections translate the integration matrix into concrete screen specifications for each domain function exposed by the microservices. Each screen definition includes composition details (panels, widgets), supported user actions, BFF entry points, and downstream calls with state management considerations.

#### 9.8.1 Authentication & Login Journey

| Screen / Flow | Purpose | Key Components | BFF Entry Points | Downstream Calls | Feature Flags / States |
| --- | --- | --- | --- | --- | --- |
| Login Form (Next.js) | Authenticate customer/admin via Entra ID + local risk checks. | Email/password form, SSO button, device fingerprint collector. | `POST /api/v1/customer/sessions/invalidate` (used post-login to ensure previous session closed); token exchange handled by Next.js calling Authentication directly via OAuth. | `POST /api/v1/auth/sessions`, `POST /api/v1/auth/mfa/enrol`, `POST /api/v1/auth/mfa/verify`. | `SAFE_FRONTEND_SESSION_STRICT` toggles mandatory device hash; error states include MFA required, lockout notice, upstream outage fallback. |
| Session Bootstrap | Populate session context after token issuance. | Loading skeleton, session card, device compliance badge. | `GET /api/v1/customer/home` (session fragment), `GET /api/v1/customer/notifications/badges`. | `GET /api/v1/auth/sessions/self`. | Cached for 30s; fallback shows “limited session” banner when auth API unavailable. |
| Logout Modal | Confirm logout for current device. | Confirmation modal, risk note, optional feedback. | `POST /api/v1/customer/sessions/invalidate`. | `DELETE /api/v1/auth/sessions/{sessionId}`. | On failure, show retry & support link; admin logout requires dual approval via `POST /api/v1/admin/sessions/revoke`. |

#### 9.8.2 User Management & Profile Experience

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Notes |
| --- | --- | --- | --- | --- | --- |
| Profile Overview (customer) | Display customer profile, preferences, roles. | Avatar, contact info (masked), preference toggles, role badges. | `GET /api/v1/customer/home` (profile module). | `GET /api/v1/users/{userId}`, `GET /api/v1/users/{userId}/preferences`. | Preferences persisted via `PUT /api/v1/users/{userId}/preferences/{key}`; uses optimistic UI with rollback alerts. |
| Preference Edit Drawer | Modify notification channels, language, marketing consent. | Toggle list, select inputs, save button. | `PUT /api/v1/users/{userId}/preferences/{key}` (via BFF command aggregator). | Same as above plus `DELETE /api/v1/users/{userId}/preferences/{key}` when disabling. | `Idempotency-Key` generated per submission; stale preference state triggers toast with Problem+JSON detail. |
| Admin Role Approval | Allow corp admins to approve staff role requests. | Approval table, diff viewer, approve/deny buttons. | `GET /api/v1/admin/operations/dashboard`, `POST /api/v1/users/{userId}/roles/{role}/approve`. | `POST /api/v1/users/{userId}/roles/{role}/approve`, `DELETE /api/v1/users/{userId}/roles/{role}`. | Approvals logged via `Frontend.Session.Invalidated` if role removal requires logout. |

#### 9.8.3 Inventory & Product Discovery Screens

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Cache & Fallback |
| --- | --- | --- | --- | --- | --- |
| Customer Inventory Highlights | Showcase in-stock items and bundles. | Carousel cards, availability indicators, reserve call-to-action. | `GET /api/v1/customer/home`, `POST /api/v1/recommendations/checkout`. | `GET /api/v1/inventory/availability`, `GET /api/v1/products`, `GET /api/v1/inventory/bundles/{bundleSku}/availability`. | TTL 15s; fallback shows cached snapshot with `x-data-stale` header. |
| Admin Inventory Dashboard | Monitor stock, bundle health, safety stock infractions. | KPI tiles, warehouse switcher, bundle table, safety stock alerts. | `GET /api/v1/admin/inventory/alerts`. | `GET /api/v1/inventory/replenishment-suggestions`, `PUT /api/v1/inventory/safety-stock/{sku}` (issued via admin action). | Dangerous actions guarded by `FEAT_FRONTEND_ADMIN_INVENTORY_CMDS`; speculation operations queued if inventory API slow. |

#### 9.8.4 Sales Management Interfaces

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Error Handling |
| --- | --- | --- | --- | --- | --- |
| Order History | Display orders with status, totals, support flags. | Paginated list, filters (status, date), badge counters. | `GET /api/v1/customer/orders`. | `GET /api/v1/orders/{orderId}`, `GET /api/v1/orders/{orderId}/timeline`, `GET /api/v1/orders/{orderId}/view`. | Cursor-based pagination; partial load returns 206 with skeleton placeholders. |
| Order Detail Drawer | Provide timeline, shipment cards, support CTA. | Timeline component, package list, pickup info, support button. | `GET /api/v1/shipments/{shipmentId}/events`. | `GET /api/v1/shipments/order/{orderId}`, Delivery endpoints. | When timeline fails, fallback to cached events and show “refresh later” toast. |
| Admin Procurement Board | Manage procurement tasks, vendor assignments. | Task kanban (ToDo/InProgress/Done), vendor selector, due date picker. | `GET /api/v1/admin/operations/dashboard`, `POST /api/v1/procurement-tasks/{taskId}/assign-vendor`. | `GET /api/v1/procurement-tasks`, `POST /api/v1/procurement-tasks/{taskId}/complete`. | Commands require `Idempotency-Key`; BFF replays on 500 with backoff. |

#### 9.8.5 Payment & Cart Orchestration Screens

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Observability |
| --- | --- | --- | --- | --- | --- |
| Cart Drawer | Manage cart items before checkout. | Line item list, quantity steppers, coupon input, totals panel. | `GET /api/v1/customer/home` (cart summary), `POST /api/v1/recommendations/checkout` triggers. | `GET /api/v1/carts/{cartId}`, `POST /api/v1/carts/{cartId}/items`, `PATCH /api/v1/carts/{cartId}/items/{itemId}`, `DELETE /api/v1/carts/{cartId}/items/{itemId}`, `GET /api/v1/carts/{cartId}/totals`. | Each mutation uses idempotency header; telemetry records `frontend.cart.mutation.latency`. |
| Checkout Flow | Orchestrate payment, loyalty, review steps. | Stepper (Shipping → Payment → Review), loyalty toggle, payment form, order summary. | `POST /api/v1/recommendations/checkout`, `GET /api/v1/customer/coupons/eligible`. | `POST /api/v1/carts/{cartId}/checkout`, `POST /api/v1/payments/{paymentIntentId}/capture`, `POST /api/v1/carts/{cartId}/payments`. | Payment failures route to fallback screen with ability to retry or save cart. |
| Admin Cart Recovery | Assist staff in recovering abandoned carts. | Search box, recovery actions, statistics tile. | `GET /api/v1/admin/operations/dashboard`. | `GET /api/v1/admin/carts/abandoned/stats`, `POST /api/v1/admin/carts/{cartId}/recover`. | SSE updates reflect success; includes audit log entry. |

#### 9.8.6 Loyalty & Points Experience

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Behaviour |
| --- | --- | --- | --- | --- | --- |
| Loyalty Hub | Show current tier, balance, expiring points, redemption history. | Tier card, progress ring, expiration list, redemption timeline. | `GET /api/v1/customer/home`, `GET /api/v1/customer/coupons/eligible`. | `GET /api/v1/loyalty/customers/{customerId}/balance`, `GET /api/v1/loyalty/customers/{customerId}/journal`, `GET /api/v1/loyalty/customers/{customerId}/expirations`, `GET /api/v1/loyalty/reservations/{reservationId}`. | Expiration list refreshed every 60 s; fallback message encourages manual refresh. |
| Admin Loyalty Console | Manage balance corrections, expirations, outbox repairs. | Customer search, adjustment form, job runner toggles. | `GET /api/v1/admin/operations/dashboard`. | `POST /api/v1/loyalty/customers/{customerId}/accruals`, `POST /api/v1/loyalty/customers/{customerId}/deductions`, `POST /admin/v1/loyalty/expiration/run`, `POST /admin/v1/loyalty/replay-outbox`. | Commands double-confirmed; BFF emits `Frontend.Session.Invalidated` if tier change triggers forced logout. |

#### 9.8.7 Coupon & Campaign Management

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Notes |
| --- | --- | --- | --- | --- | --- |
| Coupon Wallet | Surface eligible coupons, allow redemption. | Coupon cards, apply button, usage limits, expiry labels. | `GET /api/v1/customer/coupons/eligible`. | `POST /api/v1/coupons/validate`, `POST /api/v1/coupons/redeem`, `GET /api/v1/coupons/{id}`. | Redeem success triggers UI event to update cart totals; invalid coupons show Problem+JSON details. |
| Campaign Operations (admin) | Create/activate campaigns, view metrics. | Campaign list, status toggles, metrics chart, rules editor modal. | `GET /api/v1/admin/operations/dashboard`. | `GET /api/v1/campaigns`, `POST /api/v1/campaigns`, `PATCH /api/v1/campaigns/{id}`, `POST /api/v1/campaigns/{id}/activate`, `POST /api/v1/campaigns/{id}/deactivate`, `GET /api/v1/campaigns/{id}/metrics`. | Rule changes bust caches via `POST /admin/v1/coupons/rebuild-cache`; features behind `FEAT_FRONTEND_CAMPAIGN_RULES`. |

#### 9.8.8 AI Advise Interfaces

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Safeguards |
| --- | --- | --- | --- | --- | --- |
| Recommendation Panel | Provide personalised suggestions in home/checkout contexts. | Horizontal card deck, relevance tags, feedback buttons. | `POST /api/v1/recommendations/checkout`, `GET /api/v1/customer/home`. | `POST /api/v1/recommendations/checkout`, `POST /api/v1/recommendations/feedback`, `GET /api/v1/recommendations/profiles/{customerHash}`. | If AI service degraded, `Frontend.Performance.Degraded` triggers fallback to curated list; flagged by `FEAT_RECO_EDGE_PERSONA`. |
| Support AI Toolbox | Assist agents with case summaries, reply drafting. | AI summary panel, suggested responses, confidence meter. | `POST /api/v1/support/cases/{caseId}:ai-summarize`, `POST /api/v1/support/cases/{caseId}:ai-reply`, `POST /api/v1/support/cases/{caseId}:ai-classify`. | Same endpoints. | Usage logged in audit trail; disable on low confidence using `SAFE_FRONTEND_AI_SUPPORT_DISABLE`. |

#### 9.8.9 Delivery & Fulfilment Screens

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | Operational Notes |
| --- | --- | --- | --- | --- | --- |
| Shipment Tracker | Show shipment progress, pickup info, exceptions. | Status timeline, pickup QR, exception banner, contact support link. | `GET /api/v1/shipments/{shipmentId}/events`, `GET /api/v1/customer/orders`. | `GET /api/v1/shipments/{shipmentId}`, `GET /api/v1/pickups/by-shipment/{shipmentId}`, `GET /api/v1/shipments/{shipmentId}/exceptions`. | When pickup feature flag off, hide pickup panel; exception banner links to support console. |
| Admin Fulfilment Console | Manage reschedules, label regen, pickup capacity. | Shipment grid, filters (carrier, SLA), action modals (reschedule, cancel pickup), capacity charts. | `GET /api/v1/shipments`, `POST /api/v1/pickups/{shipmentId}/reschedule`, `POST /api/v1/shipments/{shipmentId}/labels`, `POST /api/v1/pickups/{pickupId}/cancel`, `GET /api/v1/pickup-locations/{locationId}/availability`. | Same endpoints plus repair utilities `POST /api/v1/admin/repair/*`. | Admin actions require `SCOPE_delivery.admin`; BFF ensures outbox repair commands captured in audit log. |

#### 9.8.10 Support Service Experiences

| Screen | Purpose | Components | BFF Entry Points | Downstream Calls | SLA Handling |
| --- | --- | --- | --- | --- | --- |
| Customer Support Console | Create/view/update cases. | Case list, filter panel, case detail with notes, attachment uploader, escalation button. | `GET /api/v1/support/cases`, `POST /api/v1/support/cases`, `POST /api/v1/support/cases/{caseId}/notes`, `POST /api/v1/support/cases/{caseId}:escalate`. | Same endpoints plus `POST /api/v1/support/cases/{caseId}/attachments:prepare`, `POST /api/v1/support/cases/{caseId}:close`, `POST /api/v1/support/cases/{caseId}:snooze`, `POST /api/v1/support/cases/{caseId}:resume`. | SLA countdown displayed using data from `GET /api/v1/support/cases`; SSE updates adjust timers in real time. |
| Admin Queue Monitor | Manage queues, assign cases, tick SLAs. | Queue summary cards, SLA heatmap, agent assignment modal, AI assistance sidebar. | `GET /api/v1/admin/cases/queues`, `POST /api/v1/support/cases/{caseId}:assign`, `POST /api/v1/support/cases/slas:tick`. | Same endpoints and AI ones. | `Frontend.Portal.BadgeUpdated` SSE ensures queue counts sync; manual SLA tick triggers Service Bus message for automation. |

These screen specifications ensure every backend service is represented in the frontend architecture, with explicit mapping from UI flows to BFF orchestrations and underlying microservice endpoints. UX designers can leverage these definitions to detail wireframes, while engineers can trace each action to the appropriate contract.

### 9.9 Microservice Dependency Resilience

To honour microservice autonomy, the frontend must continue delivering usable experiences even when individual backend services are degraded or offline. The BFF enforces this by treating each downstream dependency as optional and providing deterministic fallbacks, cached data, or graceful disablement. The table below summarises resilience tactics per microservice.

| Backend Service | Critical UI Surfaces | BFF Degraded Behaviour | User-Facing Fallback | Feature Flag / Control | Observability Trigger |
| --- | --- | --- | --- | --- | --- |
| Authentication | Login, session cards, admin logout | Use cached session ledger; block privileged operations while showing limited mode. | Display “Limited session” banner with retry button; admin logout queued until service restores. | `SAFE_FRONTEND_SESSION_STRICT` toggled to shorten TTL; `Frontend.Session.Invalidated` still emitted for cached events. | `frontend.session.revocation.lag` alert + Sentinel signal. |
| User Management | Profile overview, preference editor, role approvals | Serve last-known profile snapshot; queue preference changes with retry idempotency state; approvals disabled with explanatory tooltip. | Inform user that profile updates are delayed; allow browsing but grey out edit controls. | `FEAT_FRONTEND_PROFILE_EDIT` toggled off automatically when failure ratio > threshold. | `frontend.profile.update.failures` counter + fallback ratio. |
| Inventory Management | Home inventory tiles, admin alert board | Continue serving cached inventory/promo data; mark counts as “stale” with timestamp. | Display skeleton tiles with “Refreshing inventory” message; admin board shows warning ribbon. | `SAFE_FRONTEND_INVENTORY_FALLBACK` enables curated static list. | `frontend.inventory.fallback.ratio`, `Frontend.Performance.Degraded` event. |
| Sales Management | Order history, order details, procurement board | Use cached timelines/events; hide procurement actions; allow support CTA to remain. | Show last successful fetch with timestamp; procurement action buttons disabled. | `FEAT_FRONTEND_PROCUREMENT_ACTIONS` auto-disabled; fallback TOT logs in audit. | `frontend.order.timeline.cache_age` gauge; fallback ratio alarm. |
| Payment & Cart | Cart drawer, checkout | Allow read-only cart view from cache; disable checkout stepper with “Try again later”; store pending mutations in retry journal. | Users can view cart contents and save for later; prompt to retry when payment gateway recovers. | `SAFE_FRONTEND_CHECKOUT_PAUSE` toggled when `cart` service unreachable. | `frontend.checkout.paused` metric, fallback ratio > 0.3. |
| Loyalty & Points | Loyalty hub, admin adjustments | Show cached balance and note that accrual/redemption paused; admin commands hidden. | Users see balance with banner “Updates delayed”; redemption button disabled. | `FEAT_FRONTEND_LOYALTY_COMMANDS` off while service down. | `frontend.loyalty.command.failures` counter triggers alert. |
| Coupon Service | Coupon wallet, campaign console | Validate coupons against cached eligibility rules; mark results “pending verification”; campaign operations locked. | Users can view coupons but applying shows warning if verification pending; admin sees read-only mode. | `SAFE_FRONTEND_COUPON_VALIDATE_CACHE` enables local rules. | `frontend.coupon.validation.degraded` boolean metric + event. |
| AI Advise | Recommendation panel, support AI toolbox | Switch to curated or popular-items list; hide AI actions with tooltip about downtime. | Users still see static recommendations; support agents revert to manual workflow. | `FEAT_RECO_EDGE_PERSONA`, `SAFE_FRONTEND_AI_SUPPORT_DISABLE` toggled. | `frontend.ai.fallback.ratio`, degrade event. |
| Delivery Service | Shipment tracker, admin fulfilment console | Serve cached shipment events; disable reschedule/label actions; show “Tracking delay” alert. | Users see latest known status; ability to request support remains. | `SAFE_FRONTEND_DELIVERY_COMMANDS` off; fallback logs recorded. | `frontend.delivery.event.cache_age`, fallback ratio. |
| Support Service | Customer case console, admin queue monitor | Allow case browsing via cached backlog; note that updates will be retried; escalate button disabled; SSE fallback to polling. | Users can read cases and submit notes queued locally; status banner indicates support latency. | `SAFE_FRONTEND_SUPPORT_WRITE_PAUSE` toggled; polling interval increased. | `frontend.support.command.retry_queue_size` metric; SSE delay alert. |

Fallback Procedures:

1. **Detection:** Resilience4j metrics or HTTP error thresholds trip circuit breaker within BFF adapters.
2. **Flagging:** Corresponding SAFE/FEAT flag toggled via App Configuration automation to hide unsafe UI interactions.
3. **Caching:** Edge cache returns last successful payload stamped with `x-data-stale` and user-facing timestamp.
4. **User Messaging:** Each module surfaces inline banners or tooltips clarifying which features are temporarily limited.
5. **Recovery:** When dependency recovers, HPA-based healing plus flag reset re-enables full functionality; caches warm via `/api/v1/common/prefetch` jobs.

This layered approach ensures partial service outages never cascade into full-site downtime, aligning with microservice resilience principles and maintaining a high-quality user experience.

### 9.10 Internationalization & Localization

The frontend stack (Next.js + BFF) must present all customer- and admin-facing surfaces in English (default) and Japanese, with the ability to expand to additional locales without backend changes. The design meets this requirement as follows:

#### Locale Discovery & Propagation

- Accept-Language headers from browsers or explicit locale selection are captured by API Management and forwarded to the BFF via `x-frontend-locale` (e.g., `en-US`, `ja-JP`).
- The BFF persists the effective locale in the session ledger and includes it in cache keys (`edge:response:{route}:{persona}:{locale}`).
- Downstream calls that return localized content (e.g., notifications, campaign copy) receive the locale via `Accept-Language` header injection; otherwise the BFF supplies translation keys to the client.
- Locale preferences stored in User Management (`PUT /api/v1/users/{userId}/preferences/locale`) override browser defaults.

#### Translation Asset Strategy

- Next.js apps load translation bundles (`en-US.json`, `ja-JP.json`) via Turborepo-powered i18n pipeline. Bundles contain UI strings, aria labels, validation messages, and fallback phrases for all screens listed in §9.8.
- The BFF returns structural data (numeric values, enums, recommendation tags) while the UI applies locale-specific formats (date/time, currency) using shared utility libraries.
- For server-rendered fallback content (e.g., Problem+JSON toasts, banners), the BFF references translation keys and default English copy, while the client hydrates with localized text upon load.

#### Locale-Specific Behaviour

| Domain Screen | Locale Considerations | Implementation Detail |
| --- | --- | --- |
| Login & Session flows | MFA prompts, risk messages, button labels localised; date/time of last login formatted per locale. | BFF includes ISO timestamps; client formats via Intl APIs with locale. |
| Profile & Preferences | Preference names (marketing consent, notification channels) translated; locale picker lists English/Japanese names. | Locale stored in user preference; change triggers BFF cache purge for that persona. |
| Inventory & Catalog | Product descriptions remain source-of-truth English/Japanese from Catalog service; BFF surfaces translated fields when available or falls back to English with “(英語のみ)” flag when Japanese missing. | BFF inspects payload metadata and marks missing translations; UI highlights gracefully. |
| Order & Sales | Status badges and timeline events translated; currency formatted with locale-specific separators. | BFF sends status codes; UI maps to translation keys; currency via `Intl.NumberFormat`. |
| Cart & Checkout | Payment error messages, validation prompts, coupon feedback provided in both languages. | BFF problem responses include `detailKey` for translation and default English text; UI displays localized message. |
| Loyalty, Coupon, AI Panels | Tier names, coupon restrictions, recommendation explanations use translation bundles; fallback icons used if translation unavailable. | UI ensures tooltips and AI explanation logs reference localized text. |
| Delivery Tracker | Shipment status, pickup instructions, exception messages localised; date/time values localized. | BFF attaches event codes referencing translation keys; client renders accordingly. |
| Support Console | Case categories, SLA timers, AI suggestions localized; attachments metadata remains original language but labeled. | SSE payloads include locale; UI ensures countdown text uses locale-aware pluralization rules. |

#### Operational Controls

- Feature flag `FEAT_FRONTEND_I18N_JA` keeps Japanese rollout gradual; default is `true` in production.
- Translation bundle integrity checked in CI; missing keys fail build. Runtime fallback warns via `frontend.i18n.missing_key` metric.
- Admin tools allow updating translation dictionaries via config repository; BFF caches bust on dictionary version change.

This architecture ensures both English and Japanese experiences remain first-class, with clean separation between data payloads (BFF & microservices) and presentation strings (Next.js translation bundles), enabling rapid iteration and future locale additions.

### 9.11 Visual Design Blueprints

All UI implementations must align with the reference mockups stored in `design-docs/screen-image/`. This section maps each major screen to its visual specification so that engineering, UX, and QA teams share a single source of truth.

#### Global Layout Elements

- **Header (`screen-header.png`)**
  - Contains logo, primary navigation (Home, 商品カテゴリ, 全商品, AI相談), search bar with icon, cart, and user menu.
  - Sticky at top on scroll; supports locale toggle inside user menu.
  - Navigation labels localised via translations; background gradient (#d4ecff → #f4f9ff).

- **Footer (`screen-footer.png`)**
  - Three-column layout: company info, quick links, support contacts, plus social badges.
  - Includes newsletter signup and language toggle; resides on every page except modal overlays.
  - Compliance links (Privacy, Terms) must map to Next.js routes and respect locale.

- **Grid & Typography**
  - 12-column grid (Desktop ≥ 1280px) with 24px gutters, 64px horizontal padding.
  - Primary font: “Noto Sans JP”; fallback “Inter”. Heading size for H1 48px, body text 16px.

#### Customer Top Page (`ski-shop-top-page.png`)

| Section | Layout Requirements | Data Sources |
| --- | --- | --- |
| Hero | Full-width gradient background with welcome headline (“Azure SkiShop へようこそ”), supporting subtext, CTA buttons (“商品を見る”, “AI相談を始める”). | `GET /api/v1/customer/home` aggregated hero copy, `FEAT_RECO_EDGE_PERSONA` toggles AI CTA. |
| Popular Categories | 4-column card row featuring imagery, category name, short description, CTA button. | `GET /api/v1/products` (featured categories) or curated fallback. |
| Secondary Modules | Additional sections (e.g., featured products, loyalty banner) follow same card pattern; ensure vertical spacing 48px. | `GET /api/v1/customer/home` modules array. |

#### Product Discovery & Catalog

- **Category Landing (`product-category-1.png`)**
  - Two-column hero (banner + filters) followed by product card grid (3 per row).
  - Filter drawer on left with accordion facets (size, brand, price). Each selection triggers BFF call `GET /api/v1/products` with query parameters.

- **Product List (`product-list-1.png`)**
  - Toolbar showing active filters, sort dropdown, view count; applied tags removable chips.
  - Infinite scroll with skeleton placeholders; column layout matches top page cards.

#### Product Detail (`detail-product-cart.png`)

- Hero left column: image carousel (thumbnail rail), badges (new, sale).
- Right column: product title, price (locale formatted), rating, availability indicator, size selector, quantity stepper, CTA buttons (“カートに入れる”, “お気に入り”).
- Tabs below for Description, Specs, Reviews; each tab loads data from `GET /api/v1/products/{productId}` and `GET /api/v1/inventory/stock-items/{sku}`.
- Floating mini-cart summary appears after adding item, matching `cart-page.png` styling.

#### Cart Experience (`cart-page.png`)

- Header strip summarising cart count and loyalty message.
- Main area: item list with thumbnail, variant, price, quantity controls, remove action.
- Right sidebar: order summary (subtotal, discounts, taxes, total), coupon input (integrated with `POST /api/v1/coupons/validate`), checkout CTA.
- Responsive behaviour: sidebar collapses to accordion on <992px.

#### AI Advise & Support (`AI-Advise.png`)

- Split layout: conversation panel on left (chat bubbles with timestamps, persona icons), recommendation carousel on right.
- Input composer with quick action chips (“サイズ相談”, “おすすめギア”).
- Displays confidence meter, disclaimers, and CTA to escalate to support case via `POST /api/v1/support/cases`.

#### Additional Shared Patterns

- Breadcrumb bar below header for non-home pages (grey background, 14px text).
- Toast notifications align top-right, style consistent with mockups (blurred backdrop, 6px radius).
- Modal dialogs (e.g., AI summary, coupon details) use 720px max width, 32px padding, primary button style (#1f6feb background, white text).

All engineering tasks referencing Sections 9.6–9.8 must ensure layouts adhere to these visual guidelines. Design tokens (spacing, colours, typography) should be codified in the shared UI library to match the provided imagery exactly.

### 9.x Summary

These scenarios illustrate how the BFF orchestrates onboarding, peak capacity, and cross-service coordination. Event-driven cache invalidation, structured concurrency, and feature flag governance ensure customer and corp admin experiences remain responsive and secure during peak ski season traffic.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

The BFF handles tens of thousands of concurrent requests during promotional peaks. It employs Redis-based request coalescing, per-route semaphore limits, and AsyncLocalStorage to prevent context leakage across concurrent promises.
Session ledger mutations use compare-and-set operations to avoid lost updates, while the outbox dispatcher processes batches on dedicated workers with back-pressure control.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Frontend BFF | Aggregation, caching, session ledger | Request coalescing locks, persona semaphores, AsyncLocalStorage for traces |
| Authentication Service | Token validation, revocation | Supplies revocation events, expects BFF cache purge |
| Inventory & Sales Services | Data sources | Provide ETags and rate-limit headers to guide caching |
| Support Service | Case badges | Sends delta events; BFF handles SSE fan-out |
| Notification Service | User messaging | Consumes invalidation events to stop push notifications |

#### 10.1.2 Concurrency Control Implementation Approach

```mermaid
flowchart TD
  Incoming[Incoming request] --> AcquireKey[Acquire redis lock for route+persona]
  AcquireKey -->|Locked| WaitQueue[Queue with max concurrency]
  AcquireKey -->|Acquired| CheckCache[Check cache version]
  CheckCache -->|Fresh| ReturnCached[Return cached response]
  CheckCache -->|Stale| FanOut[Perform fan-out with timeout]
  FanOut --> StoreCache[Store sanitized response + version]
  StoreCache --> ReleaseLock[Release lock]
  WaitQueue --> RetryAcquire[Retry lock with jitter]
```

#### 10.1.3 Database-Level Control

Though primary storage is Redis, the outbox ledger resides in PostgreSQL shared infra to guarantee delivery semantics.

##### Table Design Extensions

```sql
ALTER TABLE frontend_outbox
  ADD COLUMN sequence_id BIGSERIAL NOT NULL,
  ADD CONSTRAINT uq_type_occurred UNIQUE(type, occurred_at, payload_hash);

CREATE INDEX idx_frontend_outbox_published_false
  ON frontend_outbox (published, occurred_at)
  WHERE published = false;
```

##### Atomic Update Query Patterns

```sql
UPDATE frontend_outbox
SET published = true,
    published_at = NOW()
WHERE id = :id
  AND published = false
RETURNING id;
```

### 10.2 Implementation Class Extensions

#### 10.2.1 CustomerAggregationService Extensions

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `withRequestCoalescing()` | Wraps aggregation in redis-based lock | `CustomerHomeAggregate` | Uses Redis `SET key value NX PX` with 2s TTL, retries with jitter |
| `retryOnTimeout()` | Retries fan-out when partial timeout occurs | `AggregateSection` | Retries once per downstream client, otherwise uses cached fallback |

#### 10.2.2 SessionLifecycleAppService Extensions

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `extendSession()` | Extend TTL on heartbeat | `boolean` success | Uses Redis `EVALSHA` Lua script to ensure TTL only extended if not revoked |
| `recordForcedLogout()` | Persist forced logout reason | `void` | Writes to ledger with compare-and-set to avoid race with revocation event |

#### 10.2.3 Contention Handling Flow

```mermaid
flowchart TD
  TimeoutDetected[Downstream timeout] --> UseFallback[Serve cached fallback]
  UseFallback --> RecordMetric[Record fallback metric]
  RecordMetric --> TripBreaker[Evaluate circuit breaker threshold]
  TripBreaker -->|Open| EmitDegraded[Emit Frontend.Performance.Degraded]
  EmitDegraded --> Alert[Alert SRE + enable skeleton UI flag]
```

### 10.3 Error Handling Strategy

```json
{
  "type": "https://ski-shop.example.com/problems/frontend-upstream-timeout",
  "title": "Aggregated data temporarily unavailable",
  "status": 504,
  "detail": "Inventory service did not respond within the allotted latency budget. A cached snapshot from 45 seconds ago has been returned.",
  "instance": "/api/v1/customer/home",
  "traceId": "00-4f8f8b5cab89408991b2d53f964e1432-7d8e1f9d55f01be2-01",
  "x-cache-fallback": true,
  "retryAfter": 15
}
```

### 10.4 Performance Optimization

#### 10.4.1 Distributed Lock Using Redis

The BFF leverages Redis Redlock pattern for route/persona combinations to avoid cache stampedes. Locks auto-expire within 2 seconds and include fencing tokens to protect against drift.

```mermaid
flowchart TD
  AcquireLock[Acquire Redlock across replicas] --> ExecuteFanOut[Execute fan-out]
  ExecuteFanOut --> StoreResult[Store result + fencing token]
  StoreResult --> ReleaseLock[Release lock]
  AcquireLock -->|Fail| ServeFallback[Serve cached fallback]
```

#### 10.4.2 Queuing System

During corp admin SSE bursts, the BFF queues badge updates using an in-memory priority queue capped at 1000 events per persona to prevent cascading load.

```mermaid
flowchart TD
  BadgeEvent[Badge update event] --> EnqueuePriority[Enqueue by urgency]
  EnqueuePriority --> WorkerPool[Worker pool (virtual threads)]
  WorkerPool --> PushSSE[Push SSE to clients]
  WorkerPool --> PublishEvent[Publish Frontend.Portal.BadgeUpdated]
```

## 11. Observability & Telemetry

### 11.1 Golden Signal Metrics

| Metric Name | Purpose | Type | Instrumentation | SLO / Threshold |
| --- | --- | --- | --- | --- |
| `frontend.aggregate.latency.p95` | Tracks end-to-end latency for aggregated responses (customer/admin) | Micrometer timer exported via OpenTelemetry | NestJS interceptor wrapping aggregation pipeline | p95 ≤ 400 ms; warn ≥ 350 ms, page ≥ 400 ms |
| `frontend.cache.hit.rate` | Measures Redis cache effectiveness for high-traffic routes | Ratio (counter) | Redis metrics collector publishing to Prometheus/OpenTelemetry | Warn if < 70% for 10 min, page if < 60% |
| `frontend.fallback.ratio` | Monitors percentage of requests served by fallback snapshots | Counter / rate | Fallback middleware increments Micrometer counter with persona tag | Warn at ≥ 20% for 5 min, incident at ≥ 30% |
| `frontend.session.revocation.lag` | Quantifies delay between revocation event ingestion and session purge | Distribution summary | SessionLifecycleAppService records lag per event | Alert if p95 ≥ 30 s for 3 windows |
| `frontend.sse.delivery.delay.p95` | Observes latency for SSE badge pushes to admin dashboards | Timer | SSE hub emits structured event timings | Warn ≥ 2 s, page ≥ 4 s |

### 11.2 Logging & Tracing

- Emit single-line JSON logs containing `ts`, `level`, `service`, `traceId`, `spanId`, `subHash`, `persona`, `route`, `cacheStatus`, and `msg`. Hash subject identifiers using service-specific salt; never log raw tokens, emails, or coupon codes.
- Attach `traceparent`/`tracestate` headers to all downstream calls and Service Bus publications; include `correlation_id` from ingress policy in every `Frontend.*` event envelope.
- Record span events for `fanout.start`, `fanout.fallback`, `cache.store`, and `session.revoked` to accelerate incident triage. Sampling: 50% baseline, 100% when latency alarm triggered or when `SAFE_FRONTEND_BYPASS_CACHE` enabled.
- Capture AI-related traces separately with attribute `ai.flow = "personalization"` so guardrail metrics align with Support and AI Advise observability.

Example structured log entry:

```json
{"ts":"2025-09-30T05:12:18.441Z","level":"INFO","service":"frontend-bff","traceId":"8b2a6d2e17bb423b8d9a9f720c0b3af1","spanId":"e6c92cafe1bc4f1a","subHash":"9f1c7e","persona":"customer","route":"/api/v1/customer/home","cacheStatus":"MISS","msg":"Aggregated response served","fallback":false,"latencyMs":212}
```

### 11.3 Alerting & SLO Monitoring

| Signal | Detection Logic | Threshold | Alert Channel | Runbook |
| --- | --- | --- | --- | --- |
| Aggregated latency | `frontend.aggregate.latency.p95` | > 400 ms for 2×5 min | PagerDuty (Edge On-Call) | §14.1 |
| Fallback surge | `frontend.fallback.ratio` | ≥ 30% for 5 min | PagerDuty + Teams #edge-bff | §14.2 |
| Session revocation lag | `frontend.session.revocation.lag.p95` | ≥ 30 s for 3 windows | PagerDuty (Security Ops) | §14.3 |
| SSE delivery delay | `frontend.sse.delivery.delay.p95` | ≥ 4 s for 10 min | Teams #support-ops | §14.4 |
| Cache hit rate drop | `frontend.cache.hit.rate` | < 60% for 10 min | Teams #edge-bff | §14.2 |

Sample Kusto query for latency dashboard:

```kusto
customMetrics
| where name == "frontend.aggregate.latency.p95"
| extend Persona = tostring(customDimensions.persona)
| summarize AvgP95 = avg(value) by bin(timestamp, 5m), Persona
| order by timestamp desc
```

### 11.4 Synthetic Probes & Health Checks

- **Prefetch probe (every 5 min):** Calls `/api/v1/common/prefetch` for customer/admin personas to validate cache warming pipeline; asserts 202 + valid trace header.
- **Session invalidation probe (every 10 min):** Issues synthetic `Identity.User.SessionRevoked` event via diagnostics topic; expects ledger purge ≤ 10 s and `Frontend.Session.Invalidated` echo.
- **SSE handshake probe (every 5 min):** Establishes SSE stream for admin persona to confirm connection caps and badge delivery path.
- **Fallback ratio probe (every 15 min):** Executes aggregator route while intentionally degrading one downstream sandbox service; ensures fallback headers present and `frontend.fallback.ratio` increments.

## 12. Security, Privacy & Compliance

### 12.1 Identity & Access Control

- Validate Entra ID JWTs with `aud = frontend-bff` and enforce persona-specific scopes (`customer.api`, `admin.operations`, `support.badges`). API Management adds Conditional Access for admin requests; BFF rejects requests missing device hash claim when `SAFE_FRONTEND_SESSION_STRICT` enabled.
- Internal diagnostics endpoints require `support.ops` scope plus managed identity mutual TLS when invoked from automation. Feature flag toggles log to audit trail with actor hash and reason.
- Outbound calls use managed identities or short-lived SAS tokens from Key Vault; Http clients enforce per-service client certificates where required (Delivery, Sales).

### 12.2 Data Protection & Privacy

- Redis payloads never contain raw PII; persona payloads sanitized via `SessionSecurityDomainService.sanitizePayload`. Any sensitive fragments (e.g., loyalty tiers) hashed before caching.
- Session ledger stored in Redis Enterprise with TLS 1.2+ and ACL isolation. Outbox payloads encrypted using application-managed key, with payload hashes recorded for tamper detection.
- Attachments or large payloads bypass BFF directly to downstream signed URLs; BFF holds only opaque references to avoid accidental data residency breaches.
- Logs redact tokens and set `pii=false` attribute; audit events forwarded to Logging & Audit Service as `Audit.Frontend.EventLogged` with before/after payload hashes.

### 12.3 Compliance & Auditability

- Maintain RFC7807 Problem+JSON responses including `traceId` for forensic traceability. Cache invalidation events signed per ADR-0008 with key rotation every 90 days.
- Dual-approval workflows (staff session revocation) emit audit trail entries containing approver hash, timestamp, and change reason. Records retained 7 years to satisfy compliance obligations.
- Participate in quarterly privacy review ensuring no new fields bypass anonymization pipeline; any introduction of stored PII requires ADR update and schema review.

### 12.4 Threat Detection & Response

- Azure Sentinel monitors for anomalous session revocation spikes or repeated SSE subscription failures; alerts trigger automatic enablement of `SAFE_FRONTEND_SESSION_STRICT`.
- Rate limiting enforced via API Management + in-service leaky bucket (per subject: 120 requests/min). Violations increment `frontend.security.rate_limit.hit` metric and return 429.
- Detect cache poisoning attempts by validating downstream schemas with Zod; failures increment `frontend.schema.validation.failures` and open security incident if sustained.
- Weekly security scans (Snyk, npm audit) gate deployment; critical findings require mitigation within 72 h per Section 16 governance.

## 13. Testing Strategy

### 13.1 Test Matrix

| Test Type | Scope & Scenarios | Tooling | Coverage Expectations | Risks Mitigated |
| --- | --- | --- | --- | --- |
| Unit | Controllers, domain composers, cache utilities | Jest, ts-mockito, supertest (unit mode) | ≥ 85% statements on aggregation modules | Logic regressions, feature flag drift |
| Component / Slice | HTTP controllers with downstream stubs, Redis integration | NestJS testing module, Testcontainers (Redis), WireMock | Ensure aggregation, caching, SSE flows succeed with retries | Schema mismatch, cache persistence issues |
| Contract (REST + Events) | OpenAPI 3.1 responses, `Frontend.*` event schemas | Pact JS, JSON Schema validator, AsyncAPI tests | All public endpoints and events validated per consumer contracts | Consumer breakage, incompatible event evolution |
| Integration / E2E | Next.js client flows via BFF, Service Bus outbox dispatch | Playwright API mode, Azure Service Bus emulator | Checkout, admin dashboards, session revocation | Fan-out latency, event propagation failures |
| Chaos / Resilience | Downstream latency spikes, Redis failover, Service Bus outage | Toxiproxy, AKS fault injection, Resilience4j chaos toggles | Quarterly chaos day covering top 3 failure modes | Hidden coupling, unavailable fallbacks |
| Performance / Load | 1.5× peak customer/admin RPS, SSE burst scenarios | k6 (HTTP + SSE), Azure Load Testing | p95 aggregate latency ≤ 400 ms; SSE backlog < 500 | Peak overload, SSE starvation |
| Security / Compliance | JWT validation, rate limiting, audit trail checks | OWASP ZAP baseline, npm audit, custom Jest security assertions | 0 critical issues; audit events generated for privileged actions | Token replay, missing audit logs |

### 13.2 CI / Quality Gates

- GitHub Actions pipeline sequence: lint → unit → component → contract → integration → Playwright smoke. Any failure blocks merge.
- Snyk + npm audit high severity findings fail pipeline unless documented in `SECURITY_EXCEPTIONS.md` with expiry ≤ 30 days.
- AsyncAPI diff ensures events evolve additively; OpenAPI diff prohibits removal/renaming of response fields. Contract test reports uploaded as artefacts for review.
- Performance canary runs nightly against staging; exceeding SLO triggers automatic issue + optional rollback via FluxCD.

## 14. Operational Runbooks

### 14.1 Aggregation Latency Spike

**Trigger:** `frontend.aggregate.latency.p95` > 400 ms for 10 min or PagerDuty alert.

1. Inspect Grafana dashboard split by persona and route to isolate offending flows; verify downstream latency via distributed traces.
2. Confirm Redis hit rate; if low, ensure cache invalidation events not thrashing (see §14.2) and increase prefetch workers via App Config.
3. Enable `FEAT_FRONTEND_EDGE_REVALIDATE` if disabled to activate coalescing; scale BFF pods via AKS HPA override if CPU saturation observed.
4. If specific downstream service degraded, toggle skeleton mode for affected route and notify owning team; ensure fallback responses include `x-data-stale` header.
5. Validate latency returns below 350 ms for 3 windows; document root cause, create follow-up action (e.g., adjust timeout, improve caching).

### 14.2 Fallback Surge / Cache Hit Rate Drop

**Trigger:** `frontend.fallback.ratio` ≥ 30% or cache hit rate < 60%.

1. Check Redis cluster health and latency; failover to replica if primary degraded.
2. Verify recent deployments or feature flag flips that may have bumped cache version suffix; roll back incompatible change if necessary.
3. Run `pnpm bff cache:rebuild --route <key>` for top-traffic routes to repopulate caches; monitor hit rate recovery.
4. If downstream schema change detected, coordinate with service owner to restore compatibility; contract tests should catch drift.
5. Once fallback ratio < 15% for 15 min, disable emergency flags and update incident log.

### 14.3 Session Revocation Lag

**Trigger:** `frontend.session.revocation.lag.p95` ≥ 30 s or Sentinel alert about stale sessions.

1. Inspect Service Bus subscription DLQ for `Identity.User.SessionRevoked`; replay messages after fixing root cause.
2. Validate outbox dispatcher throughput and ensure `FOR UPDATE SKIP LOCKED` queries not blocked; terminate long DB transactions if required.
3. Confirm Redis eviction scripts executing; run diagnostic invalidation probe to ensure purge path functioning.
4. If lag persists, enable `SAFE_FRONTEND_SESSION_STRICT` to shorten TTL and force re-authentication; inform Security Ops.
5. After backlog cleared, reset feature flags, verify metric stabilizes < 15 s for 30 min, and capture incident artifacts.

### 14.4 SSE Delivery Backlog

**Trigger:** `frontend.sse.delivery.delay.p95` ≥ 4 s or admin dashboards missing badge updates.

1. Check SSE worker queue depth; increase worker pool size or temporarily reduce SSE message frequency via App Config.
2. Inspect Support queue events for burst volume; apply filtering to suppress low-priority badge updates if necessary.
3. Purge stale SSE connections using `pnpm bff sse:purge --persona admin`; enforce connection caps via gateway if abuse detected.
4. Validate Delivery and Support services returning timely data; if upstream latency high, activate skeleton UI for backlog tiles.
5. Monitor SSE delay metric; once < 2 s for 20 min, revert temporary throttles and log remediation steps.

## 15 Summary

The Frontend Service (BFF) enforces zero-trust aggregation for customer and corp admin experiences by combining strict token validation, Redis-backed edge caching, and resilient fan-out orchestration.
Event-driven cache invalidation, transactional outbox publishing, and structured concurrency keep responses fast while maintaining data integrity across Inventory, Sales, Support, and AI Advise domains.
Feature flags, observability, and progressive rollout controls ensure new experiences ship safely during peak ski season traffic without sacrificing security or performance commitments.

## 16. References

| Link Name | URL | Description |
| --- | --- | --- |
| NestJS 11 Documentation | [https://docs.nestjs.com/](https://docs.nestjs.com/) | Framework architecture and best practices |
| Redis Enterprise 7.2 Docs | [https://redis.io/docs/latest/](https://redis.io/docs/latest/) | Cache patterns and distributed locking guidance |
| Azure Service Bus Overview | [https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview](https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview) | Messaging concepts and configuration |
| OpenTelemetry JS | [https://github.com/open-telemetry/opentelemetry-js](https://github.com/open-telemetry/opentelemetry-js) | Client instrumentation for Node.js |
| Azure App Configuration Feature Management | [https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management](https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management) | Feature flag governance |
| RFC 7807 | [https://datatracker.ietf.org/doc/html/rfc7807](https://datatracker.ietf.org/doc/html/rfc7807) | Problem Details for HTTP APIs |
| Ski Shop Platform Spec | `design-docs/ski-shop-spec.md` | Canonical platform architecture baseline |
| Authentication Service Spec | `design-docs/01-Authentication-Service.md` | Token issuance and revocation contract |
| Support Service Spec | `design-docs/10-Support-Service.md` | Case and badge event integration points |
| Turborepo Documentation | [https://turbo.build/repo/docs](https://turbo.build/repo/docs) | Frontend monorepo build tooling |

## 17. Anonymization & PII Handling (Governance Standard)

Anonymization Note: This service stores no direct PII—only hashed (salted, non-reversible) customer identifiers or aggregate references.
Platform anonymization & erasure pipeline requirements (ADR-0009) remain fully applicable.
Because no persisted user-attributable fields exist, a dedicated Anonymization & PII Handling section is intentionally concise.
If a future change introduces persisted user-attributable data, this section MUST be expanded before release.

## 18. Standard Backward Compatibility Statement

The BFF adheres to the platform’s additive-only evolution policy. REST responses evolve via optional fields guarded by feature flags, while existing fields retain semantics.
Events published to Azure Service Bus follow schema versions tracked in the registry; new attributes remain optional until all consumers adopt them.
Redis key schemas include version suffixes so cache migrations occur without breaking live traffic.
Any change violating these guarantees requires an ADR update, contract test additions, and phased rollout with dual-run verification.

## 19. Related ADRs

- ADR-0001 Dual Hash Revocation Strategy (session hash storage and revocation propagation)
- ADR-0003 Device Fingerprint Entropy (device hash capture and evaluation)
- ADR-0008 Event Signing Rollout (HMAC signature requirements for `Frontend.*` events)
- ADR-0009 Data Anonymization Strategy (hashing/redaction policies for edge caches)

## Appendix C. Testing Strategy

The BFF testing strategy covers unit, contract, integration, and chaos rehearsals to ensure aggregation integrity and reliability.

| Risk | Test Type | Tooling | Evidence |
| --- | --- | --- | --- |
| Downstream schema drift | Contract tests | Pact JS against Inventory, Sales, Support | CI badge `bff-contract` |
| Cache inconsistencies | Integration tests | Redis Testcontainers + Jest | `pnpm test:integration` report |
| Session revocation propagation | Event-driven tests | Local Service Bus emulator + Supertest | GitHub Action `bff-e2e` |
| Performance regression | Load tests | k6 scenarios for checkout/admin dashboards | Stored in Grafana k6 dashboards |
| Security regression | Static analysis | ESLint security plugin, snyk test | Security gate in CI |
| Accessibility fallback | Playwright + axe-core | UI E2E hooking Next.js via BFF mocks | `playwright-report/` artefact |

### Quality Gates

- Unit + integration coverage ≥ 80% statements/branches.
- Contract tests must pass for all consumer providers before merge.
- Load tests executed per release candidate with p95 < 400 ms.
- Chaos test toggles `SAFE_FRONTEND_BYPASS_CACHE` to verify degradation flow.

## Appendix D. Feature Flags Summary

| Flag | Purpose | Type | Default | Rollout Metrics | Rollback Trigger | Notes |
| --- | --- | --- | --- | --- | --- | --- |
| `FEAT_FRONTEND_EDGE_REVALIDATE` | Enable request coalescing + background cache revalidation | Experiment | Off in prod | Cache hit rate, fallback ratio, latency p95 | Fallback ratio > 25% for 5 min | Scoped per route/persona |
| `SAFE_FRONTEND_BYPASS_CACHE` | Forces bypass of edge caches for debugging | Safety | Off | App Insights fallback count | Latency > 500 ms with flag off | Prod usage requires SEV review |
| `FEAT_FRONTEND_ADMIN_SSE_BATCH` | Switch to batched SSE updates for corp admin badges | Experiment | On in dev/test | SSE queue depth, admin acknowledgement latency | SSE backlog > 1000 or admin complaints | Auto-expires after 60 days |
| `SAFE_FRONTEND_SESSION_STRICT` | Enforce strict session TTL without heartbeats | Safety | Off | Session invalidations/min | SEV triggered by high false-positives | Use during security incidents |

## Appendix E. Configuration Properties

| Property | Default | Range | Purpose | Change Strategy |
| --- | --- | --- | --- | --- |
| `frontend.cache.ttlSeconds` | 45 | 15–120 | Default TTL for aggregated responses | Adjust via App Config with staged rollout |
| `frontend.session.maxConcurrent` | 5 | 1–10 | Max active sessions per subject | Requires CAB approval for change |
| `frontend.client.timeoutMs` | 800 | 400–1200 | Upstream HTTP timeout per request | Feature flag override during incidents |
| `frontend.sse.maxConnections` | 5000 | 1000–8000 | SSE connection cap per region | Coordinated with AKS pod scaling |
| `frontend.outbox.batchSize` | 50 | 20–100 | Batch size for dispatcher polling | Tune via App Config; monitor outbox lag |
| `frontend.prefetch.jobs` | 10 | 5–20 | Concurrent prefetch worker count | Horizontal scaling alternative |

Configuration sources: Azure App Configuration for dynamic values, sealed secrets for credentials, environment variables for static container settings.
Sensitive properties flagged `secret` so they never appear in logs; changes logged in audit trail with trace id.

## Appendix F. Security & Data Classification

| Table/Field | Classification | Protection |
| --- | --- | --- |
| `SESSION_LEDGER.subject_hash` | SENSITIVE_AUTH | Salted hash stored in Redis with TLS + ACL |
| `SESSION_LEDGER.device_hash` | SENSITIVE_AUTH | Salted hash, hashed again for logging |
| `EDGE_CACHE_SNAPSHOT.payload` | PUBLIC_WITH_REDACTION | Sanitized payload sans PII, encrypted at rest via Redis TLS |
| `OUTBOX_EVENT.payload` | SENSITIVE_OPERATIONAL | Stored encrypted using application-managed key, HMAC signature per ADR-0008 |

Threat Summary:

| Threat | Vector | Mitigation |
| --- | --- | --- |
| Token replay | Stolen JWT reused against BFF | Short TTL tokens, Redis blacklist, device hash validation |
| Cache poisoning | Malicious payload cached | Schema validation via Zod, sanitization, ETag verification |
| SSE flood | Excess SSE connections degrade service | Connection caps, token validation, per-tenant throttling |
| Event tampering | Man-in-the-middle modifies events | HMAC signatures, key rotation every 90 days, ADR-0008 compliance |

## Appendix G. Resilience Overrides & Capacity Baselines

| Operation | Timeout | Retries | Notes |
| --- | --- | --- | --- |
| Inventory summary fetch | 700 ms | 2 (100/300 ms backoff + jitter) | Circuit breaker trips on 10% failure |
| Sales dashboard fetch | 800 ms | 1 (200 ms backoff) | Fallback to cached snapshot |
| Support badge fetch | 500 ms | 3 (50/150/350 ms) | SSE push suppressed on repeated failure |
| AI recommendation fetch | 900 ms | 0 | Already cached; fallback to popular items |
| Authentication introspection | 400 ms | 2 (100/250 ms) | Failure results in 401 response |

Circuit breaker defaults: failure rate threshold 10%, slow call threshold 600 ms, wait duration 30 s.
Capacity baselines: peak 1500 RPS (customer) and 300 RPS (admin) per region, 35% headroom maintained.
Fallback behavior documented in runbook: serve cached response with `x-data-stale: true`, log to `frontend.fallback.count`, send `Frontend.Performance.Degraded` event when fallback ratio exceeds 30%.

```mermaid
flowchart TD
  DetectLatency[Latency > threshold] --> TripBreaker[Trip circuit breaker]
  TripBreaker --> EnableFallback[Enable fallback mode]
  EnableFallback --> PublishEvent[Publish Frontend.Performance.Degraded]
  PublishEvent --> NotifyOnCall[Notify on-call SRE]
```
