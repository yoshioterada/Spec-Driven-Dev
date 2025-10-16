# Coupon Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Coupon Service governs coupon and campaign lifecycle management for the Ski Shop E-commerce Platform.
It issues coupons, enforces combinability and eligibility rules, tracks usage, and reconciles campaign performance.
The service owns the canonical rule engine for promotions across storefront, Payment Cart, and Support services, ensuring deterministic evaluation and auditability.
It provides APIs for issuance, validation, and redemption, while publishing campaign events to inform Loyalty, Analytics, and Notification domains.
Responsibilities exclude pricing calculation, loyalty point ledger adjustments, and order lifecycle orchestration, which remain owned by Pricing Promotion, Point, and Sales services respectively.

### 1.2 Architectural Principles

- Maintain a rule-driven promotion engine with versioned definitions, supporting backward-compatible updates and deterministic evaluation.
- Apply CQRS to separate mutation workflows (issuance, redemption, revocation) from high-volume validation queries required by checkout flows.
- Guarantee at-least-once propagation of `Campaign.*` events through transactional outbox publishing and schema-registry validation.
- Enforce privacy and fraud prevention via hashed identifiers, rate limiting, and feature flags (`SAFE_COUPON_FRAUD_LOCK`) to isolate risky campaigns quickly.
- Utilize resilience patterns (bulkheads, retries with jitter, circuit breakers) when integrating with Payment Cart, Point, and Notification services, failing safe to avoid discount abuse.
- Instrument the service with robust observability, tracking redemption latency, rule evaluation success, and error distributions for rapid incident response.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Rule engine execution, batch processing |
| Framework | Spring Boot 3.5.6 | REST APIs, configuration, actuator |
| Rule Engine | Drools 8 (embedded) | Versioned coupon rule evaluation |
| Persistence | PostgreSQL 16 (coupon schema) | Coupon definitions, campaign metadata, redemption ledger, outbox |
| Cache | Redis 7.2 | Hot rule cache, rate limits, idempotency tokens |
| Messaging | Azure Service Bus Premium | Publishes `Campaign.*` events, consumes loyalty and payment events |
| Scheduler | Spring Batch + Quartz | Campaign activation, sunset jobs, redemption reconciliation |
| Feature Flags | Azure App Configuration | Controls experimental campaigns and fraud detection toggles |
| Secrets | Azure Key Vault + Managed Identity | Protects signing keys, encryption secrets |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Metrics, traces, structured logs |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, security scanning, blue/green deployment |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The Coupon Service ingests campaign configuration updates, loyalty triggers, and checkout validations through REST and Service Bus channels.
Mutation commands persist rule definitions and ledger updates while enqueueing `Campaign.*` events in an outbox table for eventual publication.
Consumers such as Payment Cart, Point, Notification, and Analytics rely on these events to synchronize eligibility, update balances, and drive customer communications.
Caching ensures low-latency rule evaluation during checkout, supported by CQRS projections and incremental cache invalidation upon rule changes.

```mermaid
graph TD
  AdminUI[Marketing Admin UI] -->|REST| CouponAPI[Coupon Service API]
  CouponAPI --> RuleStore[Rule Repository]
  CouponAPI --> Outbox[Outbox Table]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> CartSvc[Payment Cart Service]
  SB --> PointSvc[Point Service]
  SB --> NotificationSvc[Notification Service]
  SB --> AnalyticsSvc[Analytics Service]
  RuleStore --> Redis[(Redis Rule Cache)]
  BatchJobs[Quartz Jobs] --> RuleStore
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Coupon Service | Campaign Ledger | Campaign metadata, eligibility windows, budgets | `campaign`, `campaign_budget`, `campaign_flag` |
| Coupon Service | Coupon Ledger | Issued coupons, status, customer linkage | `coupon`, `coupon_customer`, `coupon_redemption` |
| Coupon Service | Rule Repository | Rule definitions, combinability matrices | `coupon_rule`, `coupon_rule_version` |
| Coupon Service | Outbox Log | Pending `Campaign.*` events | `outbox_event` |
| Payment Cart Service | Cart Ledger | Applies coupons to checkout totals | `cart_coupon` (external reference) |
| Point Service | Loyalty Ledger | Reacts to campaign-issued bonus points | `points_journal` (external reference) |
| Notification Service | Messaging Queue | Sends campaign emails, reminders | Notification storage |
| Analytics Service | Campaign Performance Data | Aggregated metrics for ROI tracking | Synapse tables |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Pricing.Coupon.RuleUpdated` | Pricing Promotion Service | `ruleId`, `version`, `effectiveAt`, `payload` | Imports rule definition, updates cache |
| `Loyalty.Points.Accrued` | Point Service | `customerId`, `points`, `campaignId?` | Adjusts campaign usage metrics, triggers multiplier reviews |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`, `customerId`, `appliedCoupons`, `orderId?` | Confirms redemption, records ledger entry |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `customerId`, `appliedCoupons` | Reverses redemption, updates available budget |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value` | Adjusts rollout parameters for campaigns |
| `Notification.Message.Delivered` | Notification Service | `campaignId`, `channel`, `timestamp` | Tracking campaign reach metrics |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Campaign.Coupon.Issued` | Topic `campaign.lifecycle.v1` | `couponId`, `campaignId`, `customerId`, `expiresAt`, `metadata` | After issuance transaction commits |
| `Campaign.Coupon.Assigned` | Topic `campaign.assignment.v1` | `assignmentId`, `customerId`, `segment`, `traceId` | Upon segment-based assignment |
| `Campaign.Coupon.Redeemed` | Topic `campaign.redemption.v1` | `couponId`, `orderId`, `customerId`, `discountValue`, `balanceRemaining` | After redemption recorded |
| `Campaign.Coupon.Revoked` | Topic `campaign.redemption.v1` | `couponId`, `reason`, `customerId`, `orderId?` | When coupon invalidated or refunded |
| `Campaign.Coupon.Expired` | Topic `campaign.lifecycle.v1` | `couponId`, `campaignId`, `expiredAt`, `budgetRestored` | After expiration batch runs |
| `Campaign.Budget.Depleted` | Topic `campaign.alerts.v1` | `campaignId`, `remainingBudget`, `threshold`, `actionRequired` | When budget crosses thresholds |
| `Campaign.Rule.Versioned` | Topic `campaign.rules.v1` | `ruleId`, `version`, `checksum`, `effectiveWindow` | Upon new rule version activation |
| `Campaign.Campaign.PerformanceUpdated` | Topic `campaign.analytics.v1` | `campaignId`, `metrics`, `period` | Periodic aggregation results |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

Command controllers and event consumers drive application services responsible for rule lifecycle, coupon issuance, redemption accounting, and budget enforcement.
Domain services encapsulate rule evaluation logic, budget checks, and combinability enforcement, while repositories persist aggregates and append outbox records.
Query controllers serve cached rule projections and campaign analytics data, backed by Redis and materialized views for high-volume reads.

```mermaid
graph TD
  CommandController[Command REST Controllers] --> AppServices[Application Services]
  EventConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> RuleRepository[Rule Repository]
  DomainServices --> CouponRepository[Coupon Repository]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  QueryController[Query REST Controllers] --> ReadProjections[Read Projections]
  ReadProjections --> RedisCache[(Redis Cache)]
```

### 3.2 Inter-Component Interaction

The Coupon Service exposes REST APIs for marketing admins and Payment Cart validations.
It consumes checkout and loyalty events, orchestrates redemption confirmation, and publishes lifecycle events that inform external services of coupon issuance, redemption, and expiration.

```mermaid
graph TD
  MarketingAdmin -->|Create Campaign| CouponSvc
  CouponSvc -->|Campaign.Coupon.Issued| NotificationSvc
  CartSvc -->|Validate / Redeem| CouponSvc
  CouponSvc -->|Campaign.Coupon.Redeemed| PointSvc
  SalesSvc -->|Order Canceled| CouponSvc
  CouponSvc -->|Campaign.Budget.Depleted| AnalyticsSvc
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Coupon entities capture campaign metadata, issuance records, redemption ledger, and budget tracking.

```mermaid
classDiagram
  class Campaign {
    +ULID id
    +String name
    +CampaignType type
    +CampaignStatus status
    +OffsetDateTime startAt
    +OffsetDateTime endAt
    +Money budget
    +Money budgetConsumed
    +int maxRedemptions
    +String createdBy
    +OffsetDateTime createdAt
  }
  class Coupon {
    +ULID id
    +ULID campaignId
    +CouponType type
    +CouponStatus status
    +OffsetDateTime issuedAt
    +OffsetDateTime expiresAt
    +String codeHash
    +String metadata
  }
  class CouponCustomer {
    +ULID couponId
    +ULID customerId
    +OffsetDateTime assignedAt
    +CouponAssignmentStatus status
  }
  class CouponRedemption {
    +ULID id
    +ULID couponId
    +ULID orderId
    +ULID customerId
    +Money discountValue
    +OffsetDateTime redeemedAt
    +RedemptionStatus status
  }
  class RuleVersion {
    +ULID id
    +ULID ruleId
    +int version
    +String droolsDsl
    +OffsetDateTime effectiveFrom
    +OffsetDateTime effectiveTo
    +String checksum
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  Campaign "1" o-- "*" Coupon : contains
  Coupon "1" o-- "*" CouponRedemption : tracks
  Coupon "1" o-- "*" CouponCustomer : assigns
  Campaign "1" o-- "*" RuleVersion : governs
  Campaign "1" o-- "*" OutboxEvent : emits
```

#### 4.1.2 Service Classes

Services orchestrate rule lifecycle, coupon issuance, validation, and redemption accounting.

```mermaid
classDiagram
  class CampaignService {
    +createCampaign(CreateCampaignCommand) CampaignResult
    +updateCampaign(UpdateCampaignCommand) CampaignResult
    +activateCampaign(ActivateCampaignCommand) CampaignResult
    +deactivateCampaign(DeactivateCampaignCommand) CampaignResult
  }
  class CouponService {
    +issueCoupon(IssueCouponCommand) CouponResult
    +assignCoupon(AssignCouponCommand) AssignmentResult
    +redeemCoupon(RedeemCouponCommand) RedemptionResult
    +revokeCoupon(RevokeCouponCommand) RedemptionResult
  }
  class RuleService {
    +publishRule(PublishRuleCommand) RuleVersion
    +evaluateRule(EvaluateRuleCommand) RuleEvaluation
    +invalidateRule(InvalidateRuleCommand) void
  }
  class BudgetService {
    +reserveBudget(ReserveBudgetCommand) BudgetReservation
    +releaseBudget(ReleaseBudgetCommand) void
    +checkBudget(BudgetCheckCommand) BudgetStatus
  }
  class OutboxPublisher {
    +publishPendingEvents() void
    +publishEvent(CampaignDomainEvent) void
  }
  CampaignService --> CampaignRepository
  CouponService --> CouponRepository
  RuleService --> RuleRepository
  BudgetService --> CampaignRepository
  CouponService --> BudgetService
  OutboxPublisher --> OutboxRepository
```

### 4.2 Sequence Diagrams

#### 4.2.1 Campaign Creation and Rule Publication

```mermaid
sequenceDiagram
  participant Admin as Marketing Admin
  participant Coupon as Coupon Service
  participant RuleRepo as Rule Repository
  participant Outbox as Outbox Dispatcher

  Admin->>Coupon: POST /api/v1/campaigns
  Coupon->>Coupon: Validate request, create campaign
  Coupon->>RuleRepo: Save rule version
  Coupon->>Outbox: Enqueue Campaign.Rule.Versioned
  Outbox->>ServiceBus: Publish event
```

#### 4.2.2 Checkout Redemption Interaction with Payment Cart

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Coupon as Coupon Service
  participant Points as Point Service

  Cart->>Coupon: POST /api/v1/coupons/validate
  Coupon->>Coupon: Evaluate rules, reserve budget
  Coupon->>Cart: Validation response (eligible, discount amount)
  Cart-->>Coupon: Cart.Cart.CheckedOut event
  Coupon->>Coupon: Record redemption, update ledger
  Coupon->>Points: Campaign.Coupon.Redeemed event (bonus eligibility)
```

## 5. ER Diagram Design

The schema separates campaign metadata from coupon issuance and redemption ledgers to support auditing and rapid queries.

### 5.1 Database Design

```mermaid
erDiagram
  CAMPAIGN ||--o{ COUPON : contains
  COUPON ||--o{ COUPON_CUSTOMER : assigned_to
  COUPON ||--o{ COUPON_REDEMPTION : redeemed_by
  CAMPAIGN ||--o{ RULE_VERSION : governed_by
  CAMPAIGN ||--o{ OUTBOX_EVENT : emits
  COUPON ||--o{ BUDGET_RESERVATION : tracks
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `campaign` | `PK_campaign(id)` | Campaign identity |
| `campaign` | `IDX_campaign_status(status, start_at, end_at)` | Activation queries |
| `coupon` | `PK_coupon(id)` | Coupon identity |
| `coupon` | `IDX_coupon_code_hash(code_hash)` | Lookup by code |
| `coupon_customer` | `PK_coupon_customer(coupon_id, customer_id)` | Enforce unique assignment |
| `coupon_customer` | `IDX_coupon_customer_status(status)` | Segment queries |
| `coupon_redemption` | `PK_coupon_redemption(id)` | Redemption ledger |
| `coupon_redemption` | `IDX_coupon_redemption_order(order_id)` | Reconciliation |
| `rule_version` | `PK_rule_version(id)` | Rule version identity |
| `rule_version` | `IDX_rule_version_active(rule_id, effective_from, effective_to)` | Version selection |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | Dispatcher efficiency |
| `budget_reservation` | `IDX_budget_reservation_campaign(campaign_id)` | Budget tracking |

## 6. RESTful API Endpoint Design

### 6.1 Campaign Administration API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/campaigns` | Create campaign with rules | Body: `name`, `type`, `budget`, `rules`, `schedule` | 201 Created with campaign DTO |
| PATCH | `/api/v1/campaigns/{campaignId}` | Update campaign attributes | Path: `campaignId`, body: partial fields | 200 OK with updated DTO |
| POST | `/api/v1/campaigns/{campaignId}/activate` | Activate campaign | Path: `campaignId` | 202 Accepted |
| POST | `/api/v1/campaigns/{campaignId}/deactivate` | Deactivate campaign | Path: `campaignId`, body: `reason?` | 202 Accepted |
| POST | `/api/v1/campaigns/{campaignId}/rules` | Publish new rule version | Path: `campaignId`, body: `ruleDsl`, `effectiveFrom`, `effectiveTo` | 201 Created |
| GET | `/api/v1/campaigns` | List campaigns | Query: `status?`, `type?`, `page`, `size` | 200 OK paginated list |

### 6.2 Coupon Issuance & Validation API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/coupons` | Issue coupon | Body: `campaignId`, `customerId?`, `segment?`, `metadata?` | 201 Created, coupon DTO |
| POST | `/api/v1/coupons/{couponId}/assign` | Assign coupon to customer | Path: `couponId`, body: `customerId` | 202 Accepted |
| POST | `/api/v1/coupons/validate` | Validate coupon for cart | Body: `couponCode`, `customerId`, `cartSummary` | 200 OK validation result |
| POST | `/api/v1/coupons/{couponId}/redeem` | Redeem coupon | Path: `couponId`, body: `orderId`, `discountValue`, `cartHash` | 202 Accepted |
| POST | `/api/v1/coupons/{couponId}/revoke` | Revoke coupon | Path: `couponId`, body: `reason` | 202 Accepted |
| GET | `/api/v1/coupons/{couponId}` | Retrieve coupon details | Path: `couponId` | 200 OK coupon DTO |

### 6.3 Operational & Analytics API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/coupons/{couponId}/redemptions` | List redemption history | Path: `couponId`, query: `page`, `size` | 200 OK paginated redemptions |
| GET | `/api/v1/campaigns/{campaignId}/metrics` | Retrieve campaign metrics | Path: `campaignId`, query: `period?` | 200 OK metrics DTO |
| POST | `/admin/v1/coupons/rebuild-cache` | Rebuild rule cache | Body: `campaignId?` | 202 Accepted |
| POST | `/admin/v1/coupons/replay-outbox` | Replay outbox events | Body: `campaignId?`, `fromEventId?` | 202 Accepted |
| POST | `/actuator/coupon-metrics` | Coupon-specific metrics | None | 200 OK Prometheus |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 CampaignResource

Handles campaign lifecycle operations, ensuring RBAC restrictions (`marketing_admin`, `support`) and idempotency for repeated requests.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createCampaign` | Creates campaign | `CreateCampaignRequest` | `ResponseEntity<CampaignDto>` | Validates budget, persists campaign, enqueues rule version |
| `updateCampaign` | Updates campaign | `campaignId`, `UpdateCampaignRequest` | `ResponseEntity<CampaignDto>` | Applies partial updates, records audit trail |
| `activateCampaign` | Activates campaign | `campaignId` | `ResponseEntity<Void>` | Sets status to active, schedules activation job |
| `deactivateCampaign` | Deactivates campaign | `campaignId`, `reason` | `ResponseEntity<Void>` | Suspends campaign, issues revocation events |
| `publishRule` | Publishes rule | `campaignId`, `PublishRuleRequest` | `ResponseEntity<RuleVersionDto>` | Stores rule version, warms cache |

#### 7.1.2 CouponResource

Provides issuance, validation, redemption, and revocation endpoints with fraud throttling and idempotent semantics.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `issueCoupon` | Issues coupon | `IssueCouponRequest` | `ResponseEntity<CouponDto>` | Generates ULID, hashes code, stores ledger, emits issuance event |
| `assignCoupon` | Assigns coupon | `couponId`, `AssignCouponRequest` | `ResponseEntity<Void>` | Binds coupon to customer, updates cache |
| `validateCoupon` | Validates coupon | `ValidateCouponRequest` | `ResponseEntity<ValidationResultDto>` | Evaluates rule via Drools, reserves budget |
| `redeemCoupon` | Redeems coupon | `couponId`, `RedeemCouponRequest` | `ResponseEntity<Void>` | Confirms redemption, writes ledger, emits event |
| `revokeCoupon` | Revokes coupon | `couponId`, `RevokeCouponRequest` | `ResponseEntity<Void>` | Reverses redemption, restores budget |

### 7.2 Application Service Classes

#### 7.2.1 CampaignApplicationService

Coordinates campaign creation, activation, deactivation, and rule publishing, encapsulating business invariants.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `createCampaign` | Creates campaign aggregate | `CreateCampaignCommand` | `CampaignResult` | Validates schedule, budget, creates domain object |
| `updateCampaign` | Applies updates | `UpdateCampaignCommand` | `CampaignResult` | Handles partial updates with audit logging |
| `activateCampaign` | Activates campaign | `ActivateCampaignCommand` | `CampaignResult` | Checks prerequisites, triggers activation events |
| `deactivateCampaign` | Deactivates campaign | `DeactivateCampaignCommand` | `CampaignResult` | Suspends campaign, enqueues revocation |
| `publishRule` | Publishes rule version | `PublishRuleCommand` | `RuleVersionResult` | Stores rule DSL, updates caches, outbox |

#### 7.2.2 CouponApplicationService

Manages coupon issuance, assignment, validation, and redemption while coordinating budget and rule checks.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `issueCoupon` | Issues coupon | `IssueCouponCommand` | `CouponResult` | Generates coupon entity, reserves budget |
| `assignCoupon` | Assigns coupon | `AssignCouponCommand` | `AssignmentResult` | Links coupon to customer, updates cache |
| `validateCoupon` | Validates coupon | `ValidateCouponCommand` | `ValidationResult` | Evaluates rule, ensures combinability |
| `redeemCoupon` | Redeems coupon | `RedeemCouponCommand` | `RedemptionResult` | Confirms redemption, writes ledger |
| `revokeCoupon` | Revokes coupon | `RevokeCouponCommand` | `RedemptionResult` | Reverses ledger, updates budget |

#### 7.2.3 AnalyticsApplicationService

Provides campaign metrics aggregation and reporting.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `aggregateMetrics` | Aggregates metrics | `AggregateMetricsCommand` | `CampaignMetrics` | Runs scheduled aggregation, emits analytics event |
| `fetchMetrics` | Retrieves metrics | `FetchMetricsQuery` | `CampaignMetrics` | Pulls from materialized views |

### 7.3 Domain Service Classes

#### 7.3.1 RuleEvaluationDomainService

Encapsulates rule evaluation logic, integrating Drools, contextual data, and feature flags.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `evaluate` | Evaluates rule | `RuleEvaluationContext` | `RuleEvaluationResult` | Executes DSL, handles combinability, returns discount |
| `loadRule` | Loads rule | `ruleId`, `version` | `RuleDefinition` | Retrieves rule, ensures checksum |
| `invalidateCache` | Invalidates cache | `ruleId` | `void` | Flushes Redis, rebuilds |

#### 7.3.2 BudgetDomainService

Ensures budget constraints and threshold notifications are enforced.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `reserve` | Reserves budget | `BudgetReservationRequest` | `BudgetReservation` | Deducts provisional budget, checks thresholds |
| `release` | Releases budget | `BudgetReleaseRequest` | `void` | Restores budget on reversal |
| `checkDepletion` | Checks depletion | `Campaign` | `BudgetStatus` | Determines if alerts needed |

### 7.4 Repository Classes

#### 7.4.1 CampaignRepository

Manages campaign aggregates with versioning and schedule queries.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists campaign | `Campaign` | `Campaign` | Writes aggregate, handles optimistic lock |
| `findById` | Retrieves campaign | `campaignId` | `Optional<Campaign>` | Includes rule metadata |
| `findActiveCampaigns` | Lists active campaigns | `Instant` | `List<Campaign>` | Filters by status, schedule |

#### 7.4.2 CouponRepository

Provides coupon issuance and redemption persistence.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists coupon | `Coupon` | `Coupon` | Hashes code before persist |
| `findByCodeHash` | Retrieves coupon | `codeHash` | `Optional<Coupon>` | Validates during validation |
| `saveRedemption` | Stores redemption | `CouponRedemption` | `CouponRedemption` | Inserts ledger row, references order |
| `findActiveByCustomer` | Retrieves active coupons | `customerId` | `List<Coupon>` | Supports wallet views |

#### 7.4.3 RuleRepository

Stores and retrieves rule DSL versions.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `saveRuleVersion` | Persists rule version | `RuleVersion` | `RuleVersion` | Stores DSL, checksum |
| `findActiveRule` | Retrieves active rule | `ruleId`, `Instant` | `Optional<RuleVersion>` | SELECT by effective window |
| `findLatestVersion` | Retrieves latest | `ruleId` | `Optional<RuleVersion>` | For admin UI |

### 7.5 Event Processing Classes

#### 7.5.1 CouponEventConsumer

Processes inbound events to maintain ledger consistency and adapt to external state changes.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onCartCheckedOut` | Handles checkout | `CartCheckedOutEvent` | `void` | Confirms redemption, finalizes ledger |
| `onOrderCanceled` | Handles cancellation | `OrderCanceledEvent` | `void` | Reverses redemption, restores budget |
| `onFeatureFlagUpdated` | Handles flag changes | `FeatureFlagUpdatedEvent` | `void` | Adjusts flag-driven behavior |
| `onNotificationDelivered` | Handles notification ack | `NotificationDeliveredEvent` | `void` | Updates campaign reach metrics |

#### 7.5.2 CouponEventPublisher

Publishes outbox events with signing, schema validation, and retry semantics.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Publishes batch | None | `void` | Reads outbox, signs payload, transmits to Service Bus |
| `publishEvent` | Publishes single event | `CampaignDomainEvent` | `void` | Serializes with metadata, handles retries |
| `markPublished` | Marks event | `eventId` | `void` | Updates status, increments counter |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The Coupon Service integrates with Payment Cart to validate and redeem coupons, Point Service to award bonus points, Pricing Promotion for rule updates, Notification for campaign messaging, and Analytics for performance insight.
Integration relies on asynchronous events for lifecycle changes and synchronous REST for real-time validation during checkout.

```mermaid
sequenceDiagram
  participant Marketing
  participant Coupon
  participant Cart
  participant Points
  participant Notification
  participant Analytics

  Marketing->>Coupon: Create campaign & rules
  Coupon->>Coupon: Persist campaign, publish rules
  Cart->>Coupon: Validate coupon during checkout
  Coupon-->>Cart: Validation response
  Cart-->>Coupon: Cart.Cart.CheckedOut event
  Coupon->>Points: Campaign.Coupon.Redeemed
  Coupon->>Notification: Campaign.Coupon.Issued / Expired
  Coupon->>Analytics: Campaign.Campaign.PerformanceUpdated
```

Principles of Integration:

1. Enforce idempotent coupon redemption by hashing codes and tracking cart hashes to avoid duplicate discounts.
2. Propagate `traceparent` and `x-correlation-id` to tie promotions to checkout flows and analytics pipelines.
3. Provide consumer-driven contracts with Payment Cart and Point services to ensure rule and payload compatibility.
4. Use feature flags to control experimental campaigns and emergency kill switches, with rollout telemetry to prevent widespread issues.
5. Mask customer identifiers in logs and events except for hashed surrogates required for reconciliation.

### 8.2 Event Integration Flows

#### 8.2.1 Campaign Lifecycle Flow

```mermaid
flowchart TD
  CreateCampaign[Create Campaign] --> ActivateCampaign[Activate Campaign]
  ActivateCampaign --> IssueCoupons[Issue Coupons]
  IssueCoupons --> EmitIssued[Emit Campaign.Coupon.Issued]
  EmitIssued --> NotifyCustomers[Notification sends offers]
  IssueCoupons --> MonitorBudget[Monitor Budget]
  MonitorBudget --> EmitBudgetAlert[Emit Campaign.Budget.Depleted]
  ActivateCampaign --> ScheduleExpiration[Schedule Expiration]
  ScheduleExpiration --> RunExpirationJob[Run Expiration Job]
  RunExpirationJob --> EmitExpired[Emit Campaign.Coupon.Expired]
```

#### 8.2.2 Redemption & Reversal Flow

```mermaid
flowchart TD
  ValidateRequest[Validate Coupon at Checkout] --> ReserveBudget[Reserve Budget]
  ReserveBudget --> EmitReserved[Emit Campaign.Coupon.Assigned]
  EmitReserved --> AwaitCheckout[Await Checkout Event]
  AwaitCheckout -->|Success| ConfirmRedemption[Confirm Redemption]
  ConfirmRedemption --> EmitRedeemed[Emit Campaign.Coupon.Redeemed]
  AwaitCheckout -->|Order Canceled| Reverse[Reverse Redemption]
  Reverse --> EmitRevoked[Emit Campaign.Coupon.Revoked]
  ConfirmRedemption --> UpdatePoints[Point Service awards bonus points]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Coupons are partitioned by `campaignId` and `couponId`, maintaining order within Service Bus sessions.
- Idempotency keys based on `couponId + orderId` prevent duplicate ledger entries during retries.
- Outbox events include monotonic sequence numbers for consumers to detect gaps and request replay.

#### 8.3.2 Cache Consistency Management

Redis caches store keys `coupon:rule:{ruleId}:{version}` and `coupon:active:{customerId}`.
Caches update after campaign activation, rule publication, redemption, or revocation events.
Fallback to PostgreSQL occurs on cache miss or stale version detection.

```mermaid
flowchart TD
  RuleChange[Rule Change] --> UpdateCache[Update Redis Cache]
  UpdateCache --> PublishEvent[Publish Rule Event]
  PublishEvent --> Consumers[Downstream consumers refresh]
  Redemption -> UpdateCache
  BudgetAlert -> UpdateCache
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| Rule DSL | Post rule publication | Compare checksum against DB |
| Coupon Status | After redemption/revocation | Cross-verify with ledger |
| Budget Consumed | After redemption | Ensure `budgetConsumed <= budget` |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Retry transient failures in Payment Cart or Notification integrations with exponential backoff (100ms, 300ms, 700ms) and jitter.
- Move irrecoverable poison events to DLQ after five attempts, raising alerts (`coupon.event.dlq.size`).
- Return RFC7807 problem responses for business validation errors (e.g., expired coupon, over-budget) to clients.
- Trigger feature flag-based kill switch for campaigns exceeding fraud thresholds or causing high error rates.

Strategy Explanation:

This ensures financial integrity and protects against coupon abuse, while providing rapid remediation paths for operational teams.

#### 8.4.2 Data Repair / Recovery Functions

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(campaignId, fromEventId)` | Replays campaign events | Admin CLI / API |
| `rebuildRuleCache(ruleId)` | Rehydrates rule cache | Admin API |
| `reconcileRedemption(orderId)` | Reconciles redemption ledger | Admin API |
| `restoreBudget(campaignId)` | Adjusts budget after manual review | Admin API |

```mermaid
flowchart TD
  DetectIssue[Detect Issue] --> IdentifyRootCause[Identify Root Cause]
  IdentifyRootCause --> ChooseAction{Choose Action}
  ChooseAction -- Event gap --> ReplayOutbox
  ChooseAction -- Cache drift --> RebuildRuleCache
  ChooseAction -- Ledger mismatch --> ReconcileRedemption
  ChooseAction -- Budget error --> RestoreBudget
  ReplayOutbox --> Validate
  RebuildRuleCache --> Validate
  ReconcileRedemption --> Validate
  RestoreBudget --> Validate
  Validate --> CloseIssue[Close Issue]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 Flash Sale Campaign Launch

Rapid rollout of time-boxed flash sale discount.

#### 9.1.1 Launch Sequence

```mermaid
flowchart TD
  ConfigureCampaign[Configure Flash Sale] --> PublishRule[Publish Rule DSL]
  PublishRule --> Activate[Activate Campaign]
  Activate --> WarmCache[Warm Rule Cache]
  WarmCache --> Notify[Notify Customers]
```

Detailed Steps:

1. Marketing publishes flash sale campaign via admin API; rule DSL encapsulates discount logic.
2. Rule cache warms using prefetch job; campaign status set to active.
3. Notification Service receives `Campaign.Coupon.Issued` events to trigger communications.
4. Payment Cart validates coupons in real time, applying discounts during the sale window.

#### 9.1.2 Deactivation & Analytics

```mermaid
flowchart TD
  SaleEnd[Sale Window Ends] --> DeactivateCampaign[Deactivate Campaign]
  DeactivateCampaign --> EmitExpired[Emit Expiration Events]
  EmitExpired --> Analytics[Analytics aggregates performance]
```

Detailed Steps:

1. Quartz job detects end of sale window, deactivates campaign.
2. Expiration events emitted, unused coupons marked expired.
3. Analytics aggregates metrics via `Campaign.Campaign.PerformanceUpdated` events for ROI reporting.

### 9.2 Loyalty Bonus Integration

Combines coupon redemption with loyalty point bonuses.

```mermaid
flowchart TD
  LoyaltySegment[Loyalty Segment Identified] --> IssueBonusCoupon[Issue Bonus Coupon]
  IssueBonusCoupon --> RedeemAtCheckout[Redeem at Checkout]
  RedeemAtCheckout --> EmitRedeemed[Emit Campaign.Coupon.Redeemed]
  EmitRedeemed --> PointService[Point Service awards bonus points]
  PointService --> EmitAccrued[Loyalty.Points.Accrued informs Analytics]
```

Detailed Steps:

1. Loyalty segmenting job instructs Coupon Service to issue customer-specific bonus coupons.
2. Customers redeem coupons during checkout; Payment Cart validates using Coupon Service synchronous API.
3. Coupon Service emits redemption events consumed by Point Service to award bonus points.
4. Analytics correlates coupon effectiveness with loyalty engagement metrics.

### 9.3 Fraud Detection & Kill Switch

Mitigates coupon abuse by leveraging feature flags and monitoring metrics.

```mermaid
flowchart TD
  DetectAnomaly[Detect Fraud Anomaly] --> TriggerFlag[Toggle SAFE_COUPON_FRAUD_LOCK]
  TriggerFlag --> SuspendCampaign[Suspend high-risk campaigns]
  SuspendCampaign --> EmitRevoked[Emit Campaign.Coupon.Revoked]
  EmitRevoked --> NotifyCustomers[Notify impacted users]
```

Detailed Steps:

1. Monitoring detects abnormal redemption patterns (e.g., sudden spike, overlapping segments).
2. Operations toggles `SAFE_COUPON_FRAUD_LOCK` flag, invoking kill switch logic.
3. Coupon Service suspends affected campaigns, emits revocation events, and restores budgets.
4. Notification Service sends advisory messages to impacted customers.

### 9.x Summary

Operational scenarios demonstrate dynamic campaign management, loyalty integration, and fraud mitigation.
The Coupon Service enables rapid marketing experimentation while protecting revenue integrity and coordinating with Payment Cart, Point, Notification, and Analytics services.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Optimistic locking on campaign and coupon aggregates, combined with Redis-based request throttling, ensures consistent state under concurrent issuance and redemption.
Idempotent APIs with `Idempotency-Key` headers prevent duplicate issuance or redemption during retries.
Batch jobs partition campaigns by ULID hash to avoid database hotspots.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Coupon Service | Campaign lifecycle, coupon issuance, rule evaluation | Optimistic locking, rule engine, budget enforcement |
| Payment Cart Service | Checkout validation, discount application | Consumes validation responses, publishes checkout events |
| Point Service | Loyalty bonus processing | Consumes redemption events, awards points |
| Notification Service | Campaign messaging | Consumes issuance/expiration events |
| Analytics Service | Campaign performance analytics | Consumes performance events |
| Pricing Promotion Service | Base price and discount orchestration | Publishes rule updates |

#### 10.1.2 Concurrency Control Implementation Approach

Ledger operations wrap coupon status updates and budget adjustments in transactions, retrying on optimistic lock failures with jitter.
Redis rate limits (per customer, per coupon) mitigate brute-force attempts, while distributed locks guard against simultaneous updates to the same coupon.

```mermaid
flowchart TD
  Request[Incoming Request] --> AcquireLock[Acquire Redis Lock]
  AcquireLock --> LoadAggregate[Load Aggregate with Version]
  LoadAggregate --> ApplyChange[Apply Change]
  ApplyChange --> Commit{Commit success?}
  Commit -- Yes --> ReleaseLock[Release Lock]
  Commit -- No --> Retry[Retry with Backoff]
  Retry --> AcquireLock
```

#### 10.1.3 Database-Level Control

Tables include `version` columns and hashed identifiers for privacy.
Partial indexes support filtering by active status to optimize queries under load.

##### Table Design Extensions

```sql
ALTER TABLE coupon
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
  ADD COLUMN code_salt BYTEA NOT NULL;

CREATE INDEX IF NOT EXISTS IDX_coupon_active
  ON coupon(status)
  WHERE status IN ('ACTIVE','RESERVED');
```

##### Atomic Update Query Patterns

```sql
UPDATE coupon
   SET status = 'REDEEMED',
       version = version + 1,
       updated_at = NOW()
 WHERE id = :couponId
   AND version = :expectedVersion;

UPDATE campaign
   SET budget_consumed = budget_consumed + :amount,
       version = version + 1
 WHERE id = :campaignId
   AND version = :expectedVersion
   AND budget_consumed + :amount <= budget;
```

## 11. Observability & Telemetry

### 11.1 Golden Signals & KPIs

| Metric Name | Description | Target / Threshold | Action on Breach |
| --- | --- | --- | --- |
| `coupon.rule.evaluation.latency.p95` | Time to evaluate and respond to validation requests | p95 < 250 ms | Inspect Drools rule performance, warm caches, scale API pods |
| `coupon.redemption.success.rate` | Successful redemptions / total attempts | ≥ 99% rolling 10 min | Investigate rule drift, fraud lock flags, reconcile budget state |
| `coupon.outbox.backlog.count` | Pending outbox rows older than 2 min | < 30 rows | Check dispatcher pods, Service Bus throttling, trigger replay runbook §14.2 |
| `coupon.rule.cache.staleness.seconds` | Age of rule cache entries | < 60 s | Refresh cache, verify FeatureFlag updates, monitor Drools reload |
| `coupon.dlq.depth` | Messages in coupon DLQ subscriptions | = 0 sustained | Execute DLQ triage runbook §14.3, validate schema compatibility |
| `coupon.budget.alert.rate` | Alerts emitted vs campaigns active | < 5% mismatches | Audit campaign configuration, review marketing notifications |

Dashboards:

- **Grafana Coupon Operations Overview** – Displays golden signals above, redemption latency heatmap, rule cache hit rate, and Service Bus backlog.
- **Azure Monitor Workbook – Campaign Health** – Highlights campaign-level KPIs, budget thresholds, DLQ depth, and feature flag correlations.
- **Marketing Insights Dashboard** – Correlates `Campaign.Coupon.Redeemed` events with sales conversion, loyalty uplift, and promotion ROI.

### 11.2 Logging & Tracing Standards

- Emit structured JSON logs: `{ts, level, service="coupon", traceId, spanId, campaignId?, couponHash, ruleId?, msg}` ensuring coupon codes are SHA-256 hashed with platform salt.
- Capture contextual fields: `ruleVersion`, `budgetDelta`, `featureFlag`, `eventType`, while omitting raw PII and PAN substitutes.
- Sample 100% of redemption validation traces, 50% of rule publication flows, and 10% baseline elsewhere; propagate `traceparent` and `x-correlation-id` across REST and Service Bus calls.
- Annotate spans with `coupon.flow` attribute (`issuance`, `validation`, `redemption`, `expiration`, `analytics`) to simplify filtering in Azure Monitor and Jaeger.

### 11.3 Alerting & Incident Signals

| Alert | Trigger | Channel | Runbook Reference |
| --- | --- | --- | --- |
| Rule Evaluation Latency Spike | `coupon.rule.evaluation.latency.p95 > 250 ms` for 15 min | PagerDuty SEV2 | §14.1 |
| Outbox Backlog Growth | `coupon.outbox.backlog.count > 30` for 5 min | PagerDuty SEV2 | §14.2 |
| DLQ Messages Present | `coupon.dlq.depth > 0` for 5 min | PagerDuty SEV1 | §14.3 |
| Budget Alert Surge | `coupon.budget.alert.rate > 0.05` for 10 min | Teams #coupon-ops | §14.4 |
| Validation Failure Spike | `coupon.redemption.success.rate < 0.97` for 10 min | PagerDuty SEV2 | §14.5 |

Sample Kusto Query – monitor coupon DLQ depth:

```kusto
AzureDiagnostics
| where ResourceProvider == "MICROSOFT.SERVICEBUS"
| where EntityName startswith "coupon" and OperationName == "DeadLetterMessages"
| summarize dlqCount = count() by EntityName, bin(TimeGenerated, 5m)
| where dlqCount > 0
```

### 11.4 Synthetic Probes & Smoke Tests

- Hourly k6 smoke script executes issue → validate → redeem → revoke cycle using sandbox campaigns, ensuring Drools cache and Redis locks behave.
- Azure Monitor availability test invokes `/api/v1/coupons/{testCouponId}` and `/api/v1/coupons/validate` with canned payload to verify end-to-end latency.
- Weekly reconciliation job compares campaign budgets between ledger and analytics warehouse; anomalies increment `coupon.audit.anomaly.count` metric and trigger SEV3 review.

## 12. Security & Compliance

### 12.1 Access Control & Authentication

- REST APIs operate as OAuth2 resource server validating Azure Entra ID RS256 JWTs with scopes `coupon.read`, `coupon.write`, `coupon.admin`.
- Administrative endpoints (`/admin/v1`) require `roles` claim `marketing_admin` and are gated behind API Management IP allow lists and Conditional Access MFA.
- Service-to-service integrations (Payment Cart, Point, Notification) use managed identities with least-privilege `coupon.validate`/`coupon.events` app roles.

### 12.2 Data Protection Controls

- Classify coupon codes and campaign metadata as `SENSITIVE_ORDER`; persist only salted hashes (`code_hash`, `code_salt`) and redact raw codes outside controlled issuance flows.
- Encrypt sensitive columns (`budget`, `rule_dsl`, `metadata`) using PgCrypto with keys sourced from Azure Key Vault via managed identity.
- Redis caches enforce TLS 1.2+, AUTH, and short TTLs (≤ 15 min) for rule and coupon entries; flush caches on administrative revoke to avoid stale exposure.
- Domain events include HMAC-SHA256 signatures with `X-Event-Signature` and `X-Event-Key-Id`; consumers deny unknown key ids.

### 12.3 Threat Detection & Hardening

- Apply rate limiting (bucket4j) on issuance and validation endpoints to mitigate brute-force attacks; log suspicious activity via `Audit.Security.EventLogged`.
- Execute OWASP Dependency Check and SonarQube security gates (block CVSS ≥ 7) in CI; run Gitleaks for secret scanning on each PR.
- Integrate rule evaluation fraud heuristics: sudden cross-segment redemption spikes trigger `SAFE_COUPON_FRAUD_LOCK` feature flag for automatic suspension.
- Harden admin UI by enforcing CSP headers, anti-CSRF tokens, and strict input validation on rule DSL uploads.

### 12.4 Compliance & Audit

- Retain coupon ledger and campaign audit trails for ≥ 7 years; support GDPR deletion by anonymizing customer bindings while preserving aggregate metrics.
- Quarterly access reviews validate role and managed identity entitlements; evidence stored in compliance tracker.
- Provide monthly SOX package covering rule version history, outbox replay logs, and budget reconciliation reports.
- Maintain immutable hash chain for campaign configuration changes with dual-approval workflow (`FEAT_COUPON_DUAL_APPROVAL`) and log all actions to audit store.

## 13. Testing & QA Strategy

| Test Layer | Tooling | Focus Areas | Risk Mitigated |
| --- | --- | --- | --- |
| Unit | JUnit 5, AssertJ, Mockito | Rule evaluation logic, budget calculations, feature flag fallbacks | Logical defects, fraud bypass |
| Component | Spring Boot Test slices (`@WebMvcTest`, `@DataJpaTest`) | REST controllers with security filters, Drools integration, outbox persistence | Auth misconfigurations, serialization drift |
| Contract | Spring Cloud Contract, AsyncAPI schema tests | REST payloads with Payment Cart, Point, Notification; `Campaign.*` event schemas | Schema drift, consumer breakage |
| Integration | Testcontainers (PostgreSQL, Redis, Service Bus emulator) | Redemption saga, rule cache reload, outbox dispatcher | Cross-service workflow failures |
| Performance | k6, Gatling | Flash sale peak (1000 req/min), rule evaluation latency, budget alert throughput | Latency spikes, resource exhaustion |
| Chaos & Resilience | Toxiproxy, Resilience4j fault injection | Service Bus outage, Redis latency, Drools reload failure | Resilience gaps, retry/circuit risk |
| Security | ZAP baseline scan, dependency scanning, secret lint | OAuth scope enforcement, XSS/CSRF, secret leakage | Vulnerability exploitation |

Additional Practices:

- Run idempotency regression suite simulating duplicate `Cart.Cart.CheckedOut` events to verify ledger deduplication.
- Maintain deterministic fixture sets for rule evaluation to assert expected discounts across versions prior to rollout.
- Shadow 1% of production validation calls in dark mode (`SAFE_COUPON_VALIDATION_SHADOW`) to evaluate new rule engines before activation.

## 14. Operational Runbooks

### 14.1 Rule Evaluation Latency Degradation (SEV2)

1. Confirm alert in Grafana "Coupon Validation Latency" and capture trace IDs.
2. Inspect Drools heap usage and rule reload logs; clear suspect rules from cache and reload active versions.
3. Review PostgreSQL query stats for rule lookups; add index or enable query plan hints if scans detected.
4. Scale API pods temporarily and coordinate with Marketing to throttle flash campaigns until latency stabilizes (< 250 ms p95).

### 14.2 Outbox Backlog Accumulation (SEV2)

1. Check `coupon.outbox.backlog.count` dashboard and identify oldest pending event timestamp.
2. Validate dispatcher health probes; restart worker pod if stuck, ensuring idempotent publish.
3. Inspect Service Bus namespace for throttling or auth errors; if necessary, scale throughput units or rotate managed identity.
4. Execute `/admin/v1/coupons/replay-outbox` scoped by `fromEventId`; monitor backlog drop and confirm consumers caught up.

### 14.3 DLQ Growth / Event Schema Drift (SEV1)

1. Retrieve DLQ sample messages, inspect `schema_version`, payload changes, and failing consumer details.
2. Determine impacted consumer (Point, Notification, Analytics); coordinate rollback or patch to align schema.
3. After fix, replay DLQ messages via Service Bus explorer or admin tooling, verifying zero new failures.
4. Update contract tests and document schema change with backward compatibility rationale.

### 14.4 Budget Alert Flood (SEV2)

1. Review campaigns triggering alerts; verify budget configuration and recent marketing changes.
2. Audit redemption logs for abnormal spikes; engage Fraud team if patterns suggest abuse.
3. Temporarily disable affected campaigns using `/api/v1/campaigns/{id}/deactivate` while preserving audit trail.
4. Once stabilized, adjust campaign thresholds, update marketing comms, and document residual risk review date.

### 14.5 Redemption Failure Spike (SEV2)

1. Correlate failure logs with `traceId` and `cartHash`; confirm Payment Cart or Point service dependencies are healthy.
2. Validate feature flags (`SAFE_COUPON_FRAUD_LOCK`, experimental rule engines) for recent changes; roll back if necessary.
3. Purge stale Redis locks/reservations older than TTL and re-run validation on sample carts to confirm recovery.
4. Communicate status to Customer Support and Marketing, providing ETA and customer impact summary.

Runbooks reviewed quarterly with loyalty operations and marketing stakeholders; updates tracked in operations wiki with sign-offs.
