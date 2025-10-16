# Point Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Point Service governs loyalty point accrual, redemption, expiration, and tier management for the Ski Shop E-commerce Platform.
It maintains a financial-grade ledger that records every transactional movement, enabling reversible compensations and auditability.
The service evaluates tier progression based on cumulative spend, coordinates point redemptions during checkout, and issues expiration warnings via Notification Service integrations.
While it exposes APIs for Payment Cart, Sales Management, and Support services, it delegates coupon logic to the Coupon Service and order lifecycle ownership to Sales.

### 1.2 Architectural Principles

- Treat loyalty balances as double-entry ledger aggregates with immutable journal entries to ensure financial accuracy and reversibility.
- Apply CQRS to separate command-side ledger mutations from read projections consumed by storefronts and analytics workloads.
- Utilize transactional outbox publishing for all `Loyalty.*` events, guaranteeing at-least-once delivery and consistent downstream updates.
- Enforce resiliency when interacting with external systems (Payment Cart, Sales, Notification) using retries with jitter, circuit breakers, and sagas for compensations.
- Safeguard PII and financial data by hashing customer identifiers in logs, encrypting sensitive ledger fields, and masking point balances in events where not needed.
- Roll out experimental tiers or promotional multipliers under feature flags (`FEAT_LOYALTY_TIER_ACCELERATION`, `SAFE_LOYALTY_FRAUD_RISK_CHECK`) with progressive metrics monitoring.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Ledger processing leveraging virtual threads for parallel accrual jobs |
| Framework | Spring Boot 3.5.6 | REST APIs, scheduling, resilience policies |
| Persistence | PostgreSQL 16 (loyalty schema) | Points ledger, tier history, expiration schedules, outbox |
| Cache | Redis 7.2 | Hot balance projections, tier caches, idempotency tokens |
| Messaging | Azure Service Bus Premium | Publishes `Loyalty.*` events, consumes order and cart events |
| Workflow | Spring Batch + Quartz | Runs nightly accrual aggregation, expiration sweeps, tier recalculation |
| Feature Flags | Azure App Configuration | Controls promotional multipliers, tier accelerators |
| Secrets | Azure Key Vault + Managed Identity | Protects encryption keys, HMAC secrets |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Structured logs, metrics, distributed tracing |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, security scanning, progressive deployment |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The Point Service ingests transactional events from Sales, Payment Cart, and Support services to update loyalty balances and tier progress.
Ledger mutations append outbox entries within the same transaction; a dispatcher publishes `Loyalty.*` events to Azure Service Bus for downstream consumers such as Notification, Analytics, and Coupon services.
CQRS projections in Redis and PostgreSQL materialized views support low-latency balance inquiries, while saga workflows handle redemption rollbacks when external steps fail.

```mermaid
graph TD
  Sales[Sales Management Service] -->|Order Events| LoyaltyConsumers[Point Service Consumers]
  Cart[Payment Cart Service] -->|Redemption Requests| LoyaltyAPI[Point REST API]
  LoyaltyAPI --> Ledger[Points Ledger]
  Ledger --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> Notification[Notification Service]
  SB --> Analytics[Analytics Service]
  SB --> Coupon[Coupon Service]
  Ledger --> Redis[(Redis Balance Cache)]
  Batch[Quartz Jobs] --> Ledger
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Point Service | Loyalty Ledger | Journal entries, balance snapshots, tier progress | `points_journal`, `points_balance`, `tier_progress` |
| Point Service | Expiration Schedule | Pending expirations, notification states | `points_expiration`, `expiration_history` |
| Point Service | Outbox Log | Pending loyalty events | `outbox_event` |
| Sales Management Service | Order Ledger | Order totals, status | `order_header` (external reference) |
| Payment Cart Service | Cart Ledger | Redemption requests | `cart`, `cart_payment` (external reference) |
| Coupon Service | Promotion Rules | Coupons and campaigns | `coupon_rule` (external reference) |
| Notification Service | Communication Queue | Message templates and deliveries | Notification storage |
| Analytics Service | Loyalty Data Lake | Long-term analytics, forecasting | Synapse / Delta Lake |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Order.Order.Completed` | Sales Management Service | `orderId`, `customerId`, `total`, `eligiblePoints`, `tierMultiplier`, `traceId` | Accrues base points, applies multipliers, records journal entry |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `customerId`, `reason`, `previousPoints` | Reverses accrued points via compensating journal |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`, `customerId`, `pointsToRedeem`, `checkoutToken` | Validates redemption request, reserves points |
| `Payment.Payment.AuthorizationFailed` | Payment Cart Service | `paymentIntentId`, `cartId`, `customerId`, `reason` | Releases reserved points, emits rollback event |
| `Payment.Payment.Captured` | Payment Cart / Payment Service | `paymentIntentId`, `orderId`, `capturedAmount` | Confirms redemption, finalizes journal |
| `Return.RMA.Closed` | Support Service | `orderId`, `customerId`, `restockableQty`, `refundAmount` | Adjusts points based on return outcome |
| `Campaign.Coupon.Issued` | Coupon Service | `campaignId`, `customerId`, `bonusPoints`, `expiry` | Optionally awards bonus points via feature flag |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value`, `changedAt` | Refreshes promotional multipliers and tier logic caches |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Loyalty.Points.Accrued` | Topic `loyalty.ledger.v1` | `journalId`, `customerId`, `points`, `orderId`, `balance`, `tier` | After successful accrual journal commit |
| `Loyalty.Points.Deducted` | Topic `loyalty.ledger.v1` | `journalId`, `customerId`, `points`, `reason`, `balance` | When points are redeemed or reversed |
| `Loyalty.Points.Reserved` | Topic `loyalty.redemption.v1` | `reservationId`, `customerId`, `points`, `cartId`, `expiresAt` | Upon redemption reservation during checkout |
| `Loyalty.Points.ReservationReleased` | Topic `loyalty.redemption.v1` | `reservationId`, `customerId`, `points`, `reason` | When reservation expires or fails |
| `Loyalty.Points.Expired` | Topic `loyalty.lifecycle.v1` | `customerId`, `expiredPoints`, `expirationBatchId`, `balance` | After expiration job finalizes |
| `Loyalty.Tier.Updated` | Topic `loyalty.tier.v1` | `customerId`, `previousTier`, `newTier`, `effectiveAt` | When tier progression or demotion occurs |
| `Loyalty.Points.AlertIssued` | Topic `loyalty.notifications.v1` | `customerId`, `pointsExpiring`, `expirationDate`, `channelHints` | Prior to expiration warning notifications |
| `Loyalty.Points.AuditTrail` | Topic `loyalty.audit.v1` | `journalId`, `checksum`, `performedBy`, `traceId` | On demand for audit sync |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

Command controllers and event consumers invoke application services responsible for ledger mutation, redemption orchestration, and tier evaluation.
Domain services encapsulate double-entry ledger rules, tier algorithms, and expiration policies, ensuring invariants are enforced across workflows.
Repositories persist journal entries and balance snapshots within transactions that also append outbox records for event publication.
Read-side services deliver cached balance projections and tier summaries to downstream consumers.

```mermaid
graph TD
  RestController[REST Controllers] --> AppServices[Application Services]
  EventConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> LedgerRepository[Ledger Repository]
  LedgerRepository --> Postgres[(PostgreSQL)]
  DomainServices --> TierEngine[Tier Evaluation Engine]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> EventPublisher[Event Publisher]
  QueryController[Query Controllers] --> ReadProjections[Read Projections]
  ReadProjections --> Redis[(Redis Cache)]
```

### 3.2 Inter-Component Interaction

The Point Service receives accrual triggers from Sales, redemption requests from Payment Cart, and return adjustments from Support.
It processes these inputs via sagas that coordinate reservations, captures, and eventual release or confirmation of points.
Read APIs serve balance and tier inquiries, while administrative endpoints support reconciliation and audit compliance.

```mermaid
graph TD
  SalesSvc -->|OrderComplete| LoyaltySvc
  LoyaltySvc -->|Loyalty.Points.Accrued| NotificationSvc
  CartSvc -->|RedeemPoints| LoyaltySvc
  LoyaltySvc -->|Loyalty.Points.Reserved| CartSvc
  SupportSvc -->|ReturnClosed| LoyaltySvc
  LoyaltySvc -->|Loyalty.Tier.Updated| AnalyticsSvc
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Ledger entities model journal entries, balance snapshots, reservations, and tier progress using ULIDs for identity and optimistic locking for concurrency.

```mermaid
classDiagram
  class PointsJournal {
    +ULID id
    +ULID customerId
    +JournalType type
    +Money monetaryValue
    +long points
    +String referenceId
    +String reason
    +OffsetDateTime occurredAt
    +OffsetDateTime createdAt
    +String performedBy
    +String checksum
  }
  class PointsBalance {
    +ULID customerId
    +long availablePoints
    +long reservedPoints
    +TierLevel tier
    +OffsetDateTime updatedAt
    +long version
  }
  class PointsReservation {
    +ULID id
    +ULID customerId
    +long points
    +String cartId
    +OffsetDateTime expiresAt
    +ReservationStatus status
  }
  class TierProgress {
    +ULID customerId
    +TierLevel currentTier
    +BigDecimal lifetimeSpend
    +OffsetDateTime effectiveAt
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  PointsBalance "1" <-- "*" PointsJournal : reconciles
  PointsReservation "1" --> "1" PointsBalance : reserves
  PointsBalance "1" -- "1" TierProgress : determines
  PointsBalance "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 Service Classes

Services coordinate ledger mutations, redemption sagas, tier evaluations, and expiration workflows.

```mermaid
classDiagram
  class LedgerService {
    +accruePoints(AccrualCommand) LedgerResult
    +deductPoints(DeductionCommand) LedgerResult
    +reservePoints(ReservationCommand) ReservationResult
    +releaseReservation(ReleaseCommand) LedgerResult
  }
  class TierService {
    +evaluateTier(TierEvaluationCommand) TierUpdate
    +applyTierChange(TierUpdate) void
  }
  class ExpirationService {
    +scheduleExpiration(ExpirationCommand) void
    +processExpirationBatch(ExpirationBatch) ExpirationResult
  }
  class RedemptionSagaService {
    +startRedemption(RedemptionCommand) RedemptionState
    +handlePaymentCaptured(PaymentEvent) RedemptionState
    +handlePaymentFailed(PaymentEvent) RedemptionState
  }
  LedgerService --> PointsJournalRepository
  LedgerService --> PointsBalanceRepository
  LedgerService --> OutboxPublisher
  TierService --> TierProgressRepository
  ExpirationService --> ExpirationRepository
  RedemptionSagaService --> ReservationRepository
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with Sales Management

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Loyalty as Point Service
  participant Notification as Notification Service

  Sales->>Loyalty: Order.Order.Completed
  Loyalty->>Loyalty: Accrue points, update ledger
  Loyalty->>Notification: Loyalty.Points.Accrued
  Loyalty->>Loyalty: Evaluate tier, possibly promote
  Loyalty->>Notification: Loyalty.Tier.Updated (if applicable)
```

#### 4.2.2 Interaction Sequence with Payment Cart during Redemption

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Loyalty as Point Service
  participant Payment as Payment Service

  Cart->>Loyalty: POST /api/v1/loyalty/redemptions
  Loyalty->>Loyalty: Reserve points, emit Loyalty.Points.Reserved
  Payment-->>Loyalty: Payment.Payment.Captured
  Loyalty->>Loyalty: Finalize deduction, emit Loyalty.Points.Deducted
  Payment-->>Loyalty: Payment.Payment.AuthorizationFailed
  Loyalty->>Loyalty: Release reservation, emit Loyalty.Points.ReservationReleased
```

## 5. ER Diagram Design

The loyalty schema separates immutable journal entries from balance snapshots, reservations, and tier history.

### 5.1 Database Design

```mermaid
erDiagram
  POINTS_BALANCE ||--o{ POINTS_JOURNAL : reconciles
  POINTS_BALANCE ||--o{ POINTS_RESERVATION : reserves
  POINTS_BALANCE ||--o{ TIER_PROGRESS : tracks
  POINTS_BALANCE ||--o{ POINTS_EXPIRATION : schedules
  POINTS_BALANCE ||--o{ OUTBOX_EVENT : emits
  POINTS_EXPIRATION ||--o{ EXPIRATION_HISTORY : logs
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `points_balance` | `PK_points_balance(customer_id)` | Primary key per customer |
| `points_balance` | `IDX_balance_tier(tier)` | Tier analytics |
| `points_journal` | `PK_points_journal(id)` | Journal integrity |
| `points_journal` | `IDX_journal_customer_time(customer_id, occurred_at)` | Balance reconciliation |
| `points_journal` | `IDX_journal_reference(reference_id)` | Reversal lookup |
| `points_reservation` | `PK_points_reservation(id)` | Reservation tracking |
| `points_reservation` | `IDX_reservation_customer_status(customer_id, status)` | Pending reservation queries |
| `points_expiration` | `IDX_expiration_due(expires_at)` | Batch job scheduling |
| `tier_progress` | `IDX_tier_progress_customer(customer_id)` | Tier evaluation |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | Dispatcher performance |
| `expiration_history` | `IDX_expiration_history_batch(batch_id)` | Audit reconstruction |

## 6. RESTful API Endpoint Design

### 6.1 Loyalty Command API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/loyalty/customers/{customerId}/accruals` | Manual accrual (admin) | Path: `customerId`, body: `points`, `reason`, `referenceId?` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/deductions` | Manual deduction | Path: `customerId`, body: `points`, `reason`, `referenceId?` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/redemptions` | Initiate redemption | Path: `customerId`, body: `cartId`, `points`, `ttlSeconds?` | 202 Accepted with reservation token |
| DELETE | `/api/v1/loyalty/redemptions/{reservationId}` | Cancel reservation | Path: `reservationId`, query: `reason` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/tiers/evaluate` | Force tier reevaluation | Path: `customerId` | 202 Accepted |

### 6.2 Loyalty Query API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/loyalty/customers/{customerId}/balance` | Retrieve balance and reserved points | Path: `customerId` | 200 OK balance DTO |
| GET | `/api/v1/loyalty/customers/{customerId}/journal` | Retrieve journal entries | Path: `customerId`, query: `from?`, `to?`, `page`, `size` | 200 OK paginated journal |
| GET | `/api/v1/loyalty/customers/{customerId}/tier` | Retrieve tier info | Path: `customerId` | 200 OK tier DTO |
| GET | `/api/v1/loyalty/customers/{customerId}/expirations` | Upcoming expirations | Path: `customerId` | 200 OK list |
| GET | `/api/v1/loyalty/reservations/{reservationId}` | Reservation status | Path: `reservationId` | 200 OK reservation DTO |

### 6.3 Administrative & Operations API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/admin/v1/loyalty/replay-outbox` | Replay outbox events | Body: `customerId?`, `fromEventId?` | 202 Accepted |
| POST | `/admin/v1/loyalty/rebuild-projection` | Rebuild balance projection | Body: `customerId` | 202 Accepted |
| POST | `/admin/v1/loyalty/expiration/run` | Trigger expiration batch | Body: `batchId?`, `dryRun?` | 202 Accepted |
| GET | `/actuator/loyalty-metrics` | Metrics endpoint | None | 200 OK Prometheus |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 LoyaltyCommandResource

Handles accrual, deduction, redemption initiation, and cancellation operations with RBAC roles (`staff`, `support`, `admin`) and idempotency enforcement using headers.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `accruePoints` | Adds manual points | `customerId`, `AccrualRequest` | `ResponseEntity<Void>` | Validates request, calls ledger service, emits accrual event |
| `deductPoints` | Deducts points | `customerId`, `DeductionRequest` | `ResponseEntity<Void>` | Ensures available balance, records deduction |
| `startRedemption` | Initiates redemption | `customerId`, `RedemptionRequest` | `ResponseEntity<RedemptionTokenDto>` | Reserves points, returns reservation token |
| `cancelRedemption` | Cancels reservation | `reservationId`, `reason` | `ResponseEntity<Void>` | Releases reservation, emits release event |

#### 7.1.2 LoyaltyQueryResource

Provides balance, journal, tier, and expiration views optimized for storefronts, staff dashboards, and analytics tools.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getBalance` | Retrieves balance | `customerId` | `ResponseEntity<LoyaltyBalanceDto>` | Fetches from Redis cache, fallback to DB |
| `getJournal` | Retrieves journal entries | `customerId`, `filters` | `ResponseEntity<Page<LoyaltyJournalDto>>` | Streams from materialized view |
| `getTier` | Retrieves tier data | `customerId` | `ResponseEntity<LoyaltyTierDto>` | Returns tier projection with upcoming milestones |
| `getExpirations` | Lists pending expirations | `customerId` | `ResponseEntity<List<LoyaltyExpirationDto>>` | Uses expiration schedule table |

### 7.2 Application Service Classes

#### 7.2.1 LedgerApplicationService

Central coordinator for accrual, deduction, and redemption workflows, ensuring transactional integrity and outbox publication.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `accruePoints` | Processes accrual | `AccrualCommand` | `LedgerResult` | Creates journal entry, updates balance, emits events |
| `deductPoints` | Processes deduction | `DeductionCommand` | `LedgerResult` | Handles manual adjustments, ensures non-negative balance |
| `reservePoints` | Reserves points | `ReservationCommand` | `ReservationResult` | Creates reservation, adjusts reserved balance |
| `finalizeRedemption` | Converts reservation to deduction | `FinalizationCommand` | `LedgerResult` | Deducts points after payment capture |
| `releaseReservation` | Releases reservation | `ReleaseCommand` | `LedgerResult` | Restores available balance, emits release event |

#### 7.2.2 TierApplicationService

Encapsulates tier evaluation and progression logic leveraging spend thresholds, feature flags, and analytics inputs.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `evaluateTier` | Triggers tier evaluation | `TierEvaluationCommand` | `TierResult` | Calculates new tier, adjusts benefits |
| `applyTierAdjustment` | Applies tier change | `TierUpdate` | `TierResult` | Updates progress table, emits tier update event |
| `scheduleReview` | Schedules periodic tier review | `TierReviewCommand` | `void` | Enqueues Quartz job |

### 7.3 Domain Service Classes

#### 7.3.1 LedgerDomainService

Implements double-entry rules, validations, and compensations for loyalty transactions.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `applyAccrual` | Applies accrual | `PointsJournal`, `PointsBalance` | `PointsBalance` | Adds points, updates checksum |
| `applyDeduction` | Applies deduction | `PointsJournal`, `PointsBalance` | `PointsBalance` | Subtracts points, ensures non-negative |
| `applyReservation` | Applies reservation | `PointsReservation`, `PointsBalance` | `PointsBalance` | Moves points to reserved bucket |
| `revertReservation` | Reverts reservation | `PointsReservation`, `PointsBalance` | `PointsBalance` | Restores available points |

#### 7.3.2 TierDomainService

Handles tier thresholds, multipliers, and benefits mapping with feature flag overrides.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `calculateTier` | Determines tier | `TierProgress`, `SpendMetrics`, `FlagSnapshot` | `TierLevel` | Applies thresholds, promotions |
| `calculateMultiplier` | Computes earnings multiplier | `TierLevel`, `FlagSnapshot` | `BigDecimal` | Determines promotional boost |
| `determinePerks` | Produces perk set | `TierLevel` | `TierPerks` | Returns benefits list |

### 7.4 Repository Classes

#### 7.4.1 PointsJournalRepository

Manages persistence of journal entries with partitioning and audit-friendly retrieval patterns.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists journal entry | `PointsJournal` | `PointsJournal` | Writes to partitioned table |
| `findByCustomerId` | Retrieves journals | `customerId`, `pageable` | `Page<PointsJournal>` | Uses index on `(customer_id, occurred_at)` |
| `findByReferenceId` | Finds by reference | `referenceId` | `Optional<PointsJournal>` | Supports reversals |

#### 7.4.2 PointsBalanceRepository

Provides balance snapshot access with optimistic locking and projection rebuild support.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists balance snapshot | `PointsBalance` | `PointsBalance` | Updates versioned record |
| `findByCustomerIdForUpdate` | Locks balance | `customerId` | `Optional<PointsBalance>` | Uses `SELECT FOR UPDATE` |
| `findProjectedBalance` | Retrieves projection | `customerId` | `Optional<PointsBalanceProjection>` | Materialized view |

#### 7.4.3 PointsReservationRepository

Handles reservation lifecycle operations and expiration lookups.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists reservation | `PointsReservation` | `PointsReservation` | Stores expiry timestamp |
| `findActiveByCustomer` | Retrieves active reservations | `customerId` | `List<PointsReservation>` | Indexed by status |
| `findExpiringWithin` | Finds soon-to-expire reservations | `Duration` | `List<PointsReservation>` | Used by cleanup job |

### 7.5 Event Processing Classes

#### 7.5.1 LoyaltyEventConsumer

Processes inbound events from Sales, Payment, Cart, Coupon, and Support services to adjust loyalty state.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onOrderCompleted` | Accrues points | `OrderCompletedEvent` | `void` | Calls ledger service, evaluates tier |
| `onOrderCanceled` | Reverses accrual | `OrderCanceledEvent` | `void` | Creates reversal journal |
| `onReturnClosed` | Adjusts points | `ReturnClosedEvent` | `void` | Applies proration based on restocked quantity |
| `onRedemptionRequest` | Validates redemption | `CartCheckoutEvent` | `void` | Reserves points via saga |
| `onPaymentEvent` | Finalizes redemption | `PaymentEvent` | `void` | Finalizes or releases reservation |

#### 7.5.2 LoyaltyEventPublisher

Publishes ledger, reservation, tier, and expiration events while enforcing schema validation and signing requirements.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Publishes outbox batch | None | `void` | Reads outbox, signs payload, pushes to Service Bus |
| `publishEvent` | Publishes single event | `LoyaltyDomainEvent` | `void` | Serializes to JSON, includes `schema_version`, `traceId` |
| `markPublished` | Marks event as published | `eventId` | `void` | Updates status, increments retry count |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The Point Service integrates with Payment Cart for redemption, Sales for accrual triggers, Support for returns, Coupon for bonus campaigns, and Notification for customer outreach.
Asynchronous messaging underpins most workflows, with synchronous REST or gRPC adapters reserved for real-time balance checks and redemptions.
Sagas coordinate redemption flows, ensuring compensations occur when payment authorization fails or orders are canceled.

```mermaid
sequenceDiagram
  participant Cart
  participant Loyalty
  participant Sales
  participant Payment
  participant Notification

  Sales->>Loyalty: Order.Order.Completed
  Loyalty->>Loyalty: Accrue points, publish Loyalty.Points.Accrued
  Cart->>Loyalty: Redeem points request
  Loyalty->>Cart: Loyalty.Points.Reserved
  Payment-->>Loyalty: Payment.Payment.Captured
  Loyalty->>Notification: Loyalty.Points.Accrued / Tier updates
```

Principles of Integration:

1. Propagate `traceparent`, `x-correlation-id`, and saga IDs across all loyalty-related calls and events.
2. Maintain consumer-driven contracts with Payment Cart, Sales, and Notification services to detect schema drift early.
3. Implement idempotent handlers for repeated events using journal reference IDs and reservation tokens.
4. Restrict synchronous integrations to low-latency balance checks; use asynchronous compensations for longer workflows.
5. Mask customer identifiers in logs and events using hashed surrogates to satisfy privacy requirements.

### 8.2 Event Integration Flows

#### 8.2.1 Accrual and Tier Progression Flow

```mermaid
flowchart TD
  CompleteOrder[Order Completed] --> Accrue[Accrue Points]
  Accrue --> EvaluateTier[Evaluate Tier]
  EvaluateTier --> EmitAccrual[Emit Loyalty.Points.Accrued]
  EvaluateTier --> EmitTier[Emit Loyalty.Tier.Updated]
  EmitAccrual --> Notify[Notification Service reminders]
  EmitTier --> Analytics[Analytics updates tier dashboards]
```

#### 8.2.2 Redemption and Compensation Flow

```mermaid
flowchart TD
  RedeemRequest[Checkout Redeem Request] --> Reserve[Reserve Points]
  Reserve --> EmitReserved[Emit Loyalty.Points.Reserved]
  EmitReserved --> AwaitPayment[Await Payment Capture]
  AwaitPayment -->|Success| Deduct[Finalize Deduction]
  AwaitPayment -->|Failure| Release[Release Reservation]
  Deduct --> EmitDeduct[Emit Loyalty.Points.Deducted]
  Release --> EmitRelease[Emit Loyalty.Points.ReservationReleased]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Outbox entries are persisted per customer to maintain order; Service Bus sessions use `customerId` hashed tokens to preserve sequencing.
- Consumers track `journalId` or `reservationId` to deduplicate events and ensure idempotent updates.
- Replay tooling supports deterministic reprocessing using journal timestamps and partitioned ordering.

#### 8.3.2 Cache Consistency Management

Redis projections store keys `loyalty:balance:{customerId}` and `loyalty:tier:{customerId}`.
Caches update immediately after ledger commits and are invalidated by expiration jobs, ensuring that stale data is minimized; fallback to PostgreSQL occurs on cache miss or version mismatch.

```mermaid
flowchart TD
  JournalCommit[Journal Commit] --> UpdateCache[Update Redis]
  UpdateCache --> PublishEvent[Publish Outbox Event]
  PublishEvent --> ProjectionConsumer[Projection Consumer]
  ProjectionConsumer --> Validate[Validate Projection State]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `availablePoints` | After journal commit | Compare projection vs balance table |
| `tier` | After tier evaluation | Verify with tier progress table |
| `reservedPoints` | After reservation change | Reconcile with reservation table |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Retry transient downstream failures (Notification, Payment) with exponential backoff (100ms, 300ms, 700ms) and jitter, backing off to DLQ after three attempts.
- For irrecoverable business errors (insufficient points, fraud alerts) return RFC7807 problem responses and emit compensating events.
- Monitor DLQ size and loyalty-specific metrics (`loyalty.redemption.failure.count`, `loyalty.expiration.job.duration`) to trigger alerts.
- Implement circuit breakers for coupon bonus integrations to avoid cascading failures during campaign load spikes.

Strategy Explanation:

- Ensures financial accuracy by preventing double deductions and providing transparent failure states to upstream services.
- Aligns with platform resilience policies, enabling rapid detection and remediation of loyalty-specific incidents.

#### 8.4.2 Data Repair / Recovery Functions

Operational tooling enables safe ledger reconciliation, event replay, and projection rebuilds under RBAC controls.

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(customerId, fromEventId)` | Replays loyalty events for a customer | Admin CLI / Job |
| `rebuildBalanceProjection(customerId)` | Recomputes balance from journal | Admin API |
| `reconcileJournal(orderId)` | Reconciles journal entries for order | Admin API |
| `rerunExpiration(batchId)` | Re-executes expiration batch | Admin API |

```mermaid
flowchart TD
  Detect[Detect anomaly] --> Identify[Identify affected customer]
  Identify --> Choose{Remediation}
  Choose -- Outbox gap --> ReplayOutbox[Replay Outbox]
  Choose -- Projection drift --> RebuildProjection[Rebuild Projection]
  Choose -- Journal mismatch --> ReconcileJournal[Reconcile Journal]
  Choose -- Expiration issue --> RerunExpiration[Rerun Expiration]
  ReplayOutbox --> Verify[Verify results]
  RebuildProjection --> Verify
  ReconcileJournal --> Verify
  RerunExpiration --> Verify
  Verify --> Close[Close incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 Seasonal Bonus Campaign Accrual

Supports temporary promotional multipliers during peak season equipment launches.

#### 9.1.1 Campaign Activation

```mermaid
flowchart TD
  Marketing[Marketing configures campaign] --> FlagUpdate[Feature flag update]
  FlagUpdate --> CacheRefresh[Point Service refreshes cache]
  CacheRefresh --> ApplyMultiplier[Apply campaign multiplier]
```

Detailed Steps:

1. Marketing team toggles `FEAT_LOYALTY_TIER_ACCELERATION` with multiplier values in Azure App Configuration.
2. Point Service consumes `FeatureFlag.Updated`, refreshing multiplier caches and validating thresholds.
3. Subsequent `Order.Order.Completed` events apply the multiplier when accruing points, emitting annotated events for Analytics.
4. Notification Service informs eligible customers about the bonus via `Loyalty.Points.Accrued` metadata.

#### 9.1.2 Campaign Settlement

```mermaid
flowchart TD
  CampaignEnd[Campaign ends] --> FlagDisable[Disable flag]
  FlagDisable --> NormalAccrual[Return to standard accrual]
  NormalAccrual --> Analytics[Analytics reconciles uplift]
```

Detailed Steps:

1. Campaign flag disabled after promotion window.
2. Point Service reverts to baseline multipliers and logs campaign conclusion entries.
3. Analytics Service reconciles uplift and calculates ROI using `Loyalty.Points.Accrued` event metadata.

### 9.2 Expiration Reminder Workflow

Ensures expiring points are communicated to customers with sufficient lead time.

#### 9.2.1 Expiration Scheduling

```mermaid
flowchart TD
  Accrual[Points Accrued] --> Schedule[Schedule expiration]
  Schedule --> Store[Persist expiration entry]
```

Detailed Steps:

1. Each accrual computes expiration date per policy (e.g., 24 months).
2. Entry recorded in `points_expiration` table with reminder lead time.
3. Quartz job runs daily to detect expirations within threshold (e.g., 14 days).

#### 9.2.2 Reminder Dispatch

```mermaid
flowchart TD
  JobRun[Expiration job] --> EmitAlert[Emit Loyalty.Points.AlertIssued]
  EmitAlert --> NotificationSvc[Notification Service sends reminder]
  NotificationSvc --> UpdateStatus[Updates expiration history]
```

Detailed Steps:

1. Job emits `Loyalty.Points.AlertIssued` events specifying points due to expire.
2. Notification Service sends targeted emails/push messages with personalized offers.
3. Expiration history records outcomes and response rates for analytics.

### 9.3 Return and Refund Adjustment Scenario

Handles partial returns that require point adjustments while maintaining ledger integrity.

```mermaid
flowchart TD
  ReturnApproved[Return approved] --> CalculateAdjustment[Calculate point adjustment]
  CalculateAdjustment --> CreateReversal[Create reversal journal]
  CreateReversal --> EmitEvents[Emit deduction or accrual]
  EmitEvents --> NotifyCustomer[Notify customer of adjustment]
```

Detailed Steps:

1. Support Service emits `Return.RMA.Closed` with restockable quantities and refund amount.
2. Point Service calculates point adjustment proportional to refunded amount.
3. Reversal journal entry created; if necessary, new accrual added for restocked items.
4. Customers receive notification about adjusted balance.

### 9.x Summary

The Point Service maintains a resilient loyalty program by combining ledger-grade accounting with event-driven integrations.
It supports promotional agility, customer engagement, and financial accuracy while coordinating with Payment Cart, Sales, Support, Coupon, Notification, and Analytics services.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Ledger updates use optimistic locking on balance snapshots and idempotency keys for external commands, ensuring consistency under high concurrency.
Reservations employ Redis-based distributed locks keyed by `reservationId` to prevent duplicate redemption processing across nodes.
Batch jobs partition workloads by customer hash ranges to prevent hotspots during accrual or expiration sweeps.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Point Service | Loyalty ledger, tiers, expirations | Optimistic locking, double-entry ledger |
| Sales Management Service | Order lifecycle | Emits accrual triggers, consumes tier updates |
| Payment Cart Service | Redemption orchestration | Requests reservations, reacts to reservation events |
| Notification Service | Customer outreach | Consumes alerts and tier updates |
| Analytics Service | Loyalty analytics | Consumes ledger/tier events |
| Support Service | Returns adjustments | Emits return events for ledger correction |

#### 10.1.2 Concurrency Control Implementation Approach

Ledger operations wrap balance updates and journal entries in transactions, retrying on optimistic lock failures with exponential backoff.
Redis-based semaphores throttle simultaneous redemption attempts per customer to mitigate fraud and race conditions.
Expiration jobs use advisory locks to prevent double execution and mark processed rows to avoid duplication.

```mermaid
flowchart TD
  Command[Incoming Command] --> LoadBalance[Load balance with lock]
  LoadBalance --> ApplyJournal[Apply ledger operation]
  ApplyJournal --> Commit{Commit success?}
  Commit -- Yes --> UpdateCache[Update cache & outbox]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> LoadBalance
```

#### 10.1.3 Database-Level Control

Tables include `version` columns and triggers that log changes into audit tables with hashed customer identifiers.
Partitioning by month for journal tables improves query performance and archival operations.

##### Table Design Extensions

```sql
ALTER TABLE points_journal
  PARTITION BY RANGE (occurred_at);

ALTER TABLE points_balance
  ADD COLUMN customer_hash CHAR(64) NOT NULL,
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb;
```

##### Atomic Update Query Patterns

```sql
UPDATE points_balance
   SET available_points = available_points - :redeemed,
       reserved_points = reserved_points + :redeemed,
       updated_at = NOW(),
       version = version + 1
 WHERE customer_id = :customerId
   AND version = :expectedVersion;

UPDATE points_reservation
   SET status = 'FINALIZED',
       updated_at = NOW()
 WHERE id = :reservationId
   AND status = 'PENDING';
```

## 11. Observability & Telemetry

### 11.1 Golden Signals & KPIs

| Metric Name | Description | Target / Threshold | Action on Breach |
| --- | --- | --- | --- |
| `loyalty.points.accrual.latency.p95` | Time to persist journal + publish `Loyalty.Points.Accrued` | p95 < 450 ms sustained | Investigate Postgres latency, verify outbox worker health, scale service pod replica |
| `loyalty.reservation.failure.rate` | Ratio of failed reservations vs total requests | < 1% over 10 min | Inspect Payment Cart correlation IDs for fraud or balance issues, run ledger reconciliation |
| `loyalty.outbox.backlog.count` | Number of pending outbox rows older than 2 min | < 25 rows | Check dispatcher pods, Service Bus availability, replay backlog using admin API |
| `loyalty.expiration.job.duration.p95` | Duration of daily expiration batch | p95 < 3 min | Partition batch by customer hash, verify Quartz scheduler and DB indexes |
| `loyalty.tier.update.success.rate` | Successful tier recalculations vs attempts | ≥ 99.5% | Validate feature flag overrides, review tier thresholds in App Configuration |
| `loyalty.event.dlq.depth` | Messages in loyalty DLQ subscriptions | = 0 sustained | Drain DLQ, root-cause schema drift, replay events after fix |

Dashboards:

- **Grafana Loyalty Ledger Overview** – Golden signals above, outbox backlog heatmap, reservation success trend.
- **Azure Monitor Workbook – Loyalty Expiration Ops** – Expiration job duration, batch size distribution, alert tiles for DLQ growth.
- **Customer Experience Board** – Aggregated loyalty balance latency, API success rate, correlated Sales accrual metrics.

### 11.2 Logging & Tracing Standards

- Emit structured JSON logs: `{ts, level, service="loyalty", traceId, spanId, userHash, reservationId?, msg}` with SHA-256 hashed `customerId` using platform salt.
- Include ledger context fields: `journalId`, `tier`, `pointsDelta`, `eventType`, avoiding raw PII or PAN substitutes.
- Tag traces with `loyalty.flow` attribute (`accrual`, `redemption`, `expiration`, `tier-eval`) to ease filtering in Azure Monitor and Jaeger.
- Sample 100% of redemption sagas and 50% of expiration jobs; default 10% otherwise. Propagate `traceparent` and `x-correlation-id` across Service Bus messages.

### 11.3 Alerting & Incident Signals

| Alert | Trigger | Channel | Runbook Reference |
| --- | --- | --- | --- |
| Accrual Latency Breach | `loyalty.points.accrual.latency.p95 > 450 ms` for 15 min | PagerDuty SEV2 | §14.1 |
| Outbox Backlog Rising | `loyalty.outbox.backlog.count > 25` for 5 min | PagerDuty SEV2 | §14.2 |
| Expiration Job Failed | `loyalty.expiration.job.duration.p95` missing or Quartz failure event | Microsoft Teams #loyalty-ops | §14.3 |
| DLQ Growth | `loyalty.event.dlq.depth > 0` sustained 5 min | PagerDuty SEV1 | §14.4 |
| Reservation Failure Spike | `loyalty.reservation.failure.rate > 0.01` for 10 min | PagerDuty SEV2 | §14.5 |

Sample Kusto query (Service Bus DLQ visibility):

```kusto
AzureDiagnostics
| where ResourceProvider == "MICROSOFT.SERVICEBUS"
| where EntityName startswith "loyalty" and OperationName == "DeadLetterMessages"
| summarize dlqCount = count() by EntityName, bin(TimeGenerated, 5m)
| where dlqCount > 0
```

### 11.4 Synthetic Probes & Smoke Tests

- Hourly k6 smoke script mimics a small redemption flow (reserve → capture → release) using sandbox API keys; ensures Redis + Postgres connectivity.
- Synthetic Azure Monitor availability test hits `/api/v1/loyalty/health` (Actuator) and `/api/v1/loyalty/customers/{testId}/balance` to verify read projections.
- Weekly ledger reconciliation job compares snapshot vs journal totals for 100 sampled customers; anomalies trigger `loyalty.audit.anomaly` metric.

## 12. Security & Compliance

### 12.1 Access Control & Authentication

- Expose REST APIs as OAuth2 resource server validating Azure Entra ID RS256 JWTs; enforce scopes: `loyalty.read`, `loyalty.write`, `loyalty.admin`.
- Administrative endpoints (`/admin/v1`) require `roles` claim `admin` plus Conditional Access (MFA) and are shielded behind API Management IP allow lists.
- Service-to-service calls rely on managed identities; no shared client secrets. Payment Cart and Sales principals granted least-privilege scopes.

### 12.2 Data Protection Controls

- Classify data: `customerId` surrogate hash = `PII`, journal entries = `SENSITIVE_ORDER`; encrypt columns (`monetary_value`, `checksum`) using PgCrypto with Key Vault-managed keys.
- Store no raw payment tokens; only Payment Cart-supplied vault references. Redis caches include TTL (≤ 15 min) and use TLS + AUTH.
- Domain events signed with HMAC-SHA256, headers: `X-Event-Signature`, `X-Event-Key-Id`; reject unknown key IDs and log WARN.

### 12.3 Threat Detection & Hardening

- Implement rate limiting for manual admin actions (`/accruals`, `/deductions`) via Spring Cloud Gateway bucket4j filters.
- Statically analyze with OWASP Dependency Check (fail ≥ CVSS 7), SonarQube security profile, and secret scanning (Gitleaks) each pipeline.
- Enable ledger tamper detection: every journal entry includes SHA-256 checksum referencing prior entry for customer to form hash chain; anomalies publish `Audit.Security.EventLogged`.

### 12.4 Compliance & Audit

- Retain journal data for ≥ 7 years; support GDPR deletion via surrogate re-key + anonymization job, preserving ledger totals.
- Quarterly access review verifies RBAC assignments and Key Vault access policies; log evidence in compliance tracker.
- Provide monthly SOX readiness package: event schema diffs, outbox replay logs, reconciliation reports.

## 13. Testing & QA Strategy

| Test Layer | Tooling | Focus Areas | Risk Mitigated |
| --- | --- | --- | --- |
| Unit | JUnit 5, AssertJ, Mockito | Ledger domain rules, checksum chaining, tier calculations | Logic regressions, financial inaccuracies |
| Component | Spring Boot Test (slice) | REST controllers with security filters, outbox persistence, Redis fallback | Auth misconfigurations, serialization drift |
| Contract | Spring Cloud Contract, AsyncAPI schema tests | REST payloads with Payment Cart/Support, event schemas to Notification/Analytics | Schema drift, consumer breakage |
| Integration | Testcontainers (PostgreSQL, Redis, Service Bus emulator) | Redemption saga, expiration job, outbox dispatcher | Cross-service workflow failures |
| Performance | k6, Gatling | Peak-season accrual (500 TPS), redemption latency, expiration batch load | Hot path contention, resource starvation |
| Chaos & Resilience | Toxiproxy, Resilience4j fault injection | Service Bus outage, Redis latency, Postgres failover | Resilience gaps, retry/circuit breaker tuning |
| Security | ZAP baseline, dependency scanning, secrets lint | API authZ, input sanitization, leaking secrets | Vulnerability exploitation |

Additional Practices:

- Run idempotency regression suite to ensure duplicate `Order.Order.Completed` events do not double accrue points.
- Maintain deterministic seed data for ledger totals to validate double-entry invariants each pipeline run.
- Shadow compare 1% of production events against analytics replay (feature flag `SAFE_LOYALTY_LEDGER_VERIFY`) before promoting major tier rule changes.

## 14. Operational Runbooks

### 14.1 Accrual Latency Degradation (SEV2)

1. Confirm alert via Grafana panel "Accrual Latency"; capture trace IDs.
2. Check Postgres metrics (`pg_stat_activity`, locks on `points_journal`). If high wait events, enable read replica for analytics, throttle batch jobs.
3. Review outbox dispatcher logs for retries; if backpressure, scale worker deployment and confirm Service Bus throughput units.
4. Coordinate with Sales to throttle promotional campaigns if needed; monitor metric recovery over 30 min.

### 14.2 Outbox Backlog Accumulation (SEV2)

1. Inspect `loyalty.outbox.backlog.count` and outbox table for oldest event timestamp.
2. Validate dispatcher health probes; restart pod if stuck. Run `/admin/v1/loyalty/replay-outbox` scoped by `fromEventId` to drain backlog.
3. Check Service Bus topic status for throttling or auth failures; rotate credentials if required (Managed Identity preferred).
4. After draining, reconcile consumer DLQs and replay affected messages.

### 14.3 Expiration Job Failure (SEV2)

1. Review Quartz cluster logs for misfire and ensure leader election healthy.
2. Execute admin API `/admin/v1/loyalty/expiration/run` with `dryRun=true` to validate dataset integrity.
3. If data corruption suspected, rebuild indexes on `points_expiration`, partition by week.
4. Once fixed, rerun batch, verify `Loyalty.Points.AlertIssued` emission resumes, notify Support to pause reminder campaigns if delay > 12 h.

### 14.4 DLQ Growth / Event Schema Drift (SEV1)

1. Fetch DLQ sample messages, inspect `schema_version` and payload anomalies.
2. Determine offending consumer (Notification, Analytics, Coupon); coordinate rollback or schema patch.
3. Apply hotfix or configuration update; replay DLQ via Service Bus explorer after verifying consumers.
4. Document schema regression in ADR and add contract test coverage.

### 14.5 Reservation Failure Spike (SEV2)

1. Correlate failure logs with Payment Cart IDs; check fraud/scoring flags and feature toggles.
2. Ensure Redis availability; flush stuck reservations older than TTL via admin script.
3. Temporarily disable experimental flag `SAFE_LOYALTY_FRAUD_RISK_CHECK` if recently enabled.
4. Run ledger reconciliation to confirm no orphaned reservations; communicate status to Support for customer messaging.

### 14.6 Ledger Reconciliation Anomaly (SEV2)

1. Trigger `/admin/v1/loyalty/rebuild-projection` for affected customer set.
2. Recompute journal checksum chain; if mismatch, escalate to security team and emit `Audit.Security.EventLogged` with evidence.
3. Replay outbox events to downstream services to ensure projection alignment.
4. File incident report with residual risk assessment and follow-up tasks (database maintenance, contract enhancements).

### 14.7 Tier Evaluation Drift (SEV3)

1. Audit App Configuration for multiplier/threshold updates; roll back suspicious values.
2. Run tier evaluation job in sandbox with production snapshot to confirm deterministic output.
3. Notify Analytics to adjust dashboards and inform Marketing of temporary suspension of tier-based benefits.
4. Add automated alert when tier distribution deviates > 10% from trailing 7-day average.

Runbooks are reviewed quarterly; updates tracked in the operations wiki with sign-off from the loyalty product owner and SRE lead.
