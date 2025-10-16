# Inventory Management Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Inventory Management Service is the authoritative ledger for all sellable and rentable stock across online and in-store channels.
It manages SKU level availability, bundled kit decomposition, safety stock buffers, reservations with TTL, and warehouse level replenishment signals.
The service exposes query projections for storefront availability, supports multi-warehouse sourcing rules, and orchestrates cancellation or expiration flows through sagas.
It provides APIs for downstream services to reserve, confirm, release, and adjust inventory, while publishing immutable events that propagate state changes to Sales, Delivery, Analytics, and Notification services.
Pricing, payment orchestration, and order fulfillment policies remain outside its boundary, yet it offers integration touchpoints to ensure checkout and fulfillment workflows remain strongly consistent.

### 1.2 Architectural Principles

- Enforce source-of-truth ownership of stock quantities and reservation lifecycles via aggregate roots per SKU and warehouse.
- Apply CQRS to separate low latency read models (per channel availability) from command workflows that mutate ledger state.
- Guarantee downstream consistency with transactional outbox publishing and idempotent consumers for all `Inventory.*` events.
- Incorporate resilience patterns (retry with jitter, circuit breakers, bulkheads) for cross-service communication, failing safe on overselling risk.
- Protect operational data by masking PII references, hashing actor identifiers, and limiting logged payloads to business keys.
- Utilize feature flags for experimental allocation strategies (`FEAT_INV_PRIORITY_RULES`) without compromising baseline reservation rules.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Service implementation leveraging virtual threads for reservation sweeps |
| Framework | Spring Boot 3.5.6 | REST controllers, configuration, resilience policies, Actuator |
| Persistence | PostgreSQL 16 (inventory schema) | Stock ledger, reservation, bundle mapping, outbox |
| Cache | Redis 7.2 | Hot availability projections, reservation TTL watchdog, idempotency keys |
| Messaging | Azure Service Bus Premium | Publishes `Inventory.*` events and consumes catalog or order domain events |
| Search Projection | Azure Cognitive Search / OpenSearch | Optional denormalized catalog availability index maintained via events |
| Batch / Scheduling | Spring Batch + Quartz | Reservation expiry sweeps, safety stock audits, warehouse reconciliation |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Traces, metrics, structured JSON logs |
| Secrets | Azure Key Vault + Managed Identity | Credential store for DB, Service Bus, feature flag keys |
| Feature Flags | Azure App Configuration | Controls allocation rules, backorder toggles, reconciliation cadence |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, CVE scanning, progressive delivery |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

Command handlers persist inventory aggregates and append outbox events within a single transaction.
A dedicated dispatcher publishes staged events to Azure Service Bus topics categorized by stock, reservation, and replenishment semantics.
Inbound events from Catalog, Sales Management, and Delivery services drive projections, reservation confirmations, and reverse logistics.
The architecture prioritizes eventual consistency while preventing oversell by requiring reservation confirmations to occur within the allocation TTL.

```mermaid
graph TD
  UI[Storefront / Admin UI] -->|Availability Query| API[Inventory Query Handlers]
  Sales[Sales Management Service] -->|Reserve/Confirm| Commands[Command Handlers]
  Commands --> Repo[PostgreSQL Ledger]
  Repo --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus Topics)]
  SB --> Delivery[Delivery Service]
  SB --> Analytics[Analytics Service]
  SB --> Notification[Notification Service]
  Catalog[Catalog Service] -->|Product Published| Consumers[Event Consumers]
  Delivery -->|Shipment Updates| Consumers
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Inventory Management Service | Stock Ledger | SKU level quantities per warehouse, safety stock, damaged stock | `stock_item`, `stock_snapshot`, `safety_stock` |
| Inventory Management Service | Reservation Ledger | Pending, confirmed, released reservations with TTL and saga references | `reservation`, `reservation_history`, `reservation_outbox` |
| Inventory Management Service | Bundle Composition | Bundle to component mappings with allocation ratios | `bundle`, `bundle_component` |
| Inventory Management Service | Outbox Log | Durable `Inventory.*` events awaiting publish | `outbox_event` |
| Sales Management Service | Order Ledger | Order line items referencing reservation IDs | Private order tables |
| Delivery Service | Fulfillment Projection | Shipment progress, package tracking referencing reservation IDs | Delivery read model |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Catalog.Product.Published` | Catalog Service | `productId`, `sku`, `attributes`, `bundleComponents?` | Initialize stock records, map bundles, seed projections |
| `Catalog.Product.Updated` | Catalog Service | `productId`, changed attributes, discontinued flag | Update availability projections, mark discontinued SKUs |
| `Order.Order.Created` | Sales Management Service | `orderId`, `orderLines`, `reservationRequests` | Attempt reservations per line, emit success or failure events |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `reservationIds`, cancel reason | Release reservations, increment available stock |
| `Order.Order.ShipmentPartiallyFulfilled` | Sales Management Service | `orderId`, `reservationIds`, `shippedQty` | Adjust remaining reservation quantities, track committed stock |
| `Delivery.Shipment.Delivered` | Delivery Service | `shipmentId`, `reservationIds`, `deliveredQty` | Mark reservations as fulfilled, update analytics counters |
| `Return.RMA.Created` | Support Service | `rmaId`, `reservationIds`, condition, restock eligibility | Hold returned items pending inspection, schedule restock |
| `FeatureFlag.Updated` | Platform Config | `flagKey`, `value`, `changedAt` | Reconfigure allocation strategy or safety stock thresholds |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Inventory.Stock.Reserved` | Topic `inventory.reservation.v1` | `reservationId`, `sku`, `warehouseId`, `quantity`, `ttl`, `orderId` | After successful reservation commit |
| `Inventory.Stock.ReservationExpired` | Topic `inventory.reservation.v1` | `reservationId`, `reason`, `expiredAt`, `orderId` | When reservation TTL lapses |
| `Inventory.Stock.Confirmed` | Topic `inventory.reservation.v1` | `reservationId`, `confirmedQty`, `orderId`, `confirmationAt` | Upon order confirmation or capture |
| `Inventory.Stock.Released` | Topic `inventory.reservation.v1` | `reservationId`, `releasedQty`, `reason`, `orderId` | When sales cancels or reduces quantity |
| `Inventory.Stock.Adjusted` | Topic `inventory.stock.v1` | `sku`, `warehouseId`, `delta`, `reason`, `actorHash` | Manual or automated adjustments |
| `Inventory.Stock.ReplenishmentSuggested` | Topic `inventory.planning.v1` | `sku`, `warehouseId`, `suggestedQty`, `leadTimeDays` | During safety stock audit |
| `Inventory.Bundle.ComponentShortage` | Topic `inventory.bundle.v1` | `bundleId`, `componentSku`, `availableQty`, `requiredQty` | When component lacking for bundle orders |
| `Inventory.Returns.Restocked` | Topic `inventory.stock.v1` | `reservationId`, `sku`, `restockedQty`, `inspectionResult` | After RMA restock confirmation |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The service follows a hexagonal layered architecture combining command handlers, domain aggregates, repositories, and outbound adapters.
Command-side controllers accept REST requests or Service Bus commands, enforce idempotency headers, and delegate to application services.
Domain services encapsulate allocation policies, safety stock calculations, and bundle decomposition logic.
Infrastructure adapters manage PostgreSQL persistence, Redis caching, outbox publishing, and external service clients (Catalog API fallback).
Query services expose read models through dedicated REST endpoints, decoupled from command transactions.

```mermaid
graph TD
  Controller[REST Controllers] --> AppService[Application Services]
  SBConsumer[Service Bus Consumers] --> AppService
  AppService --> DomainService[Domain Services]
  DomainService --> Repo[Inventory Repositories]
  Repo --> Postgres[(PostgreSQL)]
  DomainService --> Cache[Redis Cache]
  AppService --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> Publisher[Service Bus Publisher]
  QueryController[Query Controllers] --> ProjectionRepo[Projection Repositories]
  ProjectionRepo --> Projections[(Read Models)]
```

### 3.2 Inter-Component Interaction

Reservation commands from Sales Management invoke inventory controllers with an `Idempotency-Key` to guard against duplicate submissions.
The application service validates SKU status, checks safety stock thresholds, and calls the allocation domain service to reserve per warehouse.
Successful reservations create ledger entries, adjust available quantity, and enqueue events.
Query controllers deliver aggregated availability across warehouses with optional filters (channel, skill level) served from Redis-backed projections.
Scheduled jobs reconcile reservations with Delivery updates, ensuring partial shipments update ledger and emit remaining availability.

```mermaid
graph TD
  Sales -->|Reserve Request| REST[Inventory Reservation API]
  REST --> Validation[Validation & Idempotency]
  Validation --> Allocation[Allocation Domain Service]
  Allocation --> LedgerUpdate[Ledger Persistence]
  LedgerUpdate --> EventQueue[Outbox Append]
  EventQueue --> Publisher[Service Bus Publish]
  REST --> Response{Reservation Result}
  QueryClient[Storefront] --> QueryAPI[Availability API]
  QueryAPI --> Redis[(Redis Projection)]
  Redis --> QueryResponse{Availability View}
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Inventory entities capture SKU level aggregates, reservation state machines, and bundle compositions.
Each aggregate includes optimistic locking fields, ULID identifiers, and event sourcing hooks to append domain events for the outbox.
History tables maintain append-only audit trails to support forensic analysis and capacity planning.

```mermaid
classDiagram
  class StockItem {
    +ULID id
    +String sku
    +String warehouseId
    +int onHandQty
    +int reservedQty
    +int safetyStock
    +boolean discontinued
    +ZonedDateTime updatedAt
    +int version
    +List<StockAdjustment> adjustments
    +String warehouseId
    +ULID orderId
    +int requestedQty
    +int confirmedQty
    +ReservationStatus status
    +ZonedDateTime expiresAt
    +int version
  }
  class Bundle {
    +ULID id
    +String bundleSku
    +String name
    +boolean active
  }
  class BundleComponent {
    +ULID id
    +String bundleSku
    +String componentSku
    +int quantityRatio
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +ZonedDateTime occurredAt
    +String traceId
    +OutboxStatus status
  }
  StockItem "1" -- "*" Reservation : reserves
  Bundle "1" -- "*" BundleComponent : contains
  StockItem "1" -- "*" OutboxEvent : raises
```

#### 4.1.2 Service Classes

Service classes orchestrate business rules, including allocation strategies, reservation lifecycle management, and replenishment analytics.
They depend on ports for persistence, messaging, and external lookups, enabling isolated testing and future adapter replacements.

```mermaid
classDiagram
  class InventoryAllocationService {
    +reserve(ReserveCommand) Reservation
    +confirm(ConfirmCommand) Reservation
    +release(ReleaseCommand) Reservation
    +expire(ExpireCommand) Reservation
  }
  class BundleAvailabilityService {
    +calculateAvailability(String bundleSku) AvailabilityResult
    +validateComponents(ReserveCommand) void
  }
  class SafetyStockService {
    +evaluateThresholds(String sku) SafetyStockResult
    +suggestReplenishment(String sku) ReplenishmentSuggestion
  }
  class ReservationSagaCoordinator {
    +startSaga(Reservation) void
    +handleOrderResponse(OrderReservationReply) void
  }
  InventoryAllocationService --> ReservationRepository
  InventoryAllocationService --> StockRepository
  InventoryAllocationService --> DomainEventPublisher
  BundleAvailabilityService --> StockRepository
  SafetyStockService --> StockRepository
  ReservationSagaCoordinator --> OutboxPublisher
```

### 4.2 Sequence Diagrams

Inter-service sequences illustrate reservation flows and fulfillment adjustments across Sales, Inventory, and Delivery domains.
Saga coordination ensures that failure cases trigger compensating actions to maintain inventory integrity and prevent oversell.

#### 4.2.1 Interaction Sequence with Sales Management Service

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Sales as Sales Management Service
  participant Inv as Inventory Management Service
  participant Bus as Azure Service Bus

  Cart->>Sales: Submit Checkout(orderDraft)
  Sales->>Inv: POST /api/v1/inventory/reservations (orderLines, Idempotency-Key)
  Inv->>Inv: Validate SKUs and safety stock
  Inv->>Inv: Persist reservation ledger (transaction + outbox)
  Inv->>Bus: Publish Inventory.Stock.Reserved
  Inv-->>Sales: 200 OK (reservationIds)
  Bus-->>Sales: Inventory.Stock.Reserved
  Sales->>Cart: Reservation confirmation & payment instructions
```

#### 4.2.2 Interaction Sequence with Delivery Service

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Inv as Inventory Management Service
  participant Delivery as Delivery Service
  participant Bus as Azure Service Bus

  Sales->>Inv: PATCH /api/v1/inventory/reservations/{id}/confirm
  Inv->>Bus: Publish Inventory.Stock.Confirmed
  Delivery-->>Bus: Subscribe to Inventory.Stock.Confirmed
  Delivery->>Delivery: Create shipment tasks
  Delivery->>Bus: Publish Delivery.Shipment.Delivered
  Bus-->>Inv: Delivery.Shipment.Delivered
  Inv->>Inv: Mark reservation fulfilled, adjust ledger
  Inv->>Bus: Publish Inventory.Returns.Restocked (if restock)
```

## 5. ER Diagram Design

The database schema separates stock, reservations, bundles, and historical adjustments to maintain clear audit trails and support efficient queries for availability and replenishment analyses.
Secondary projections support read models while the canonical ledger enforces integrity through foreign keys and optimistic locking.

### 5.1 Database Design

```mermaid
erDiagram
  STOCK_ITEM ||--o{ RESERVATION : has
  STOCK_ITEM ||--o{ STOCK_ADJUSTMENT : records
  STOCK_ITEM ||--o{ SAFETY_STOCK : enforces
  BUNDLE ||--o{ BUNDLE_COMPONENT : includes
  RESERVATION ||--o{ RESERVATION_HISTORY : tracks
  RESERVATION ||--o{ RESERVATION_OUTBOX : emits
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `stock_item` | `PK_stock_item(id)`, `UK_stock_item_sku_wh(sku, warehouse_id)` | Guarantee unique SKU per warehouse and enable fast lookup |
| `stock_item` | `IDX_stock_item_available` on `(sku, warehouse_id, discontinued)` | Speed availability queries |
| `reservation` | `PK_reservation(id)` | Primary key |
| `reservation` | `IDX_reservation_order` on `(order_id)` | Fetch reservations per order |
| `reservation` | `IDX_reservation_status_ttl` on `(status, expires_at)` | Accelerate TTL sweeps |
| `reservation_history` | `IDX_reservation_history_reservation` | Audit trail retrieval |
| `bundle_component` | `PK_bundle_component(id)`, `IDX_bundle_component_bundle` | Bundle decomposition |
| `outbox_event` | `IDX_outbox_status_created` on `(status, created_at)` | Efficient dispatcher polling |

## 6. RESTful API Endpoint Design

### 6.1 Reservation Management API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/inventory/reservations` | Create reservations for order lines | Body: `orderId`, `lines[]`, headers: `Idempotency-Key` | 201 Created with reservation summaries |
| PATCH | `/api/v1/inventory/reservations/{reservationId}/confirm` | Confirm allocated reservation quantities | Path: `reservationId`, body: `confirmedQty` | 200 OK with updated reservation |
| PATCH | `/api/v1/inventory/reservations/{reservationId}/release` | Release reservation partially or fully | Path: `reservationId`, body: `releaseQty`, `reason` | 200 OK |
| GET | `/api/v1/inventory/reservations/{reservationId}` | Retrieve reservation details | Path: `reservationId` | 200 OK with reservation object |

### 6.2 Stock Adjustment API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/inventory/stock-adjustments` | Record manual or automated stock adjustments | Body: `sku`, `warehouseId`, `delta`, `reason`, `actor` | 201 Created with adjustment record |
| GET | `/api/v1/inventory/stock-items/{sku}` | Fetch stock summary across warehouses | Path: `sku`, query: `channel?` | 200 OK with availability summary |
| PUT | `/api/v1/inventory/safety-stock/{sku}` | Update safety stock thresholds | Path: `sku`, body: `warehouseId`, `safetyStock` | 200 OK |
| GET | `/api/v1/inventory/replenishment-suggestions` | List replenishment suggestions | Query: `warehouseId?`, `status?` | 200 OK with suggestion list |

### 6.3 Bundle Availability API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/inventory/bundles/{bundleSku}/availability` | Calculate available bundles based on component stock | Path: `bundleSku` | 200 OK with bundle availability |
| POST | `/api/v1/inventory/bundles` | Create or update bundle composition | Body: `bundleSku`, `components[]` | 201 Created / 200 OK |
| DELETE | `/api/v1/inventory/bundles/{bundleSku}` | Deactivate bundle | Path: `bundleSku` | 204 No Content |

### 6.4 Projection & Reporting API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/inventory/availability` | Query aggregated availability by filters | Query: `sku?`, `category?`, `warehouseId?`, `channel?` | 200 OK with paginated projection |
| GET | `/api/v1/inventory/reservations` | List reservations filtered by status or TTL | Query: `status?`, `expiresBefore?`, `orderId?` | 200 OK with paginated list |
| GET | `/api/v1/inventory/audit/adjustments` | Export stock adjustments for audit | Query: `from`, `to`, `warehouseId?` | 200 OK with CSV/JSON link |
| GET | `/actuator/inventory-metrics` | Publish metrics for observability stack | None | 200 OK with Prometheus format |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 ReservationResource

Exposes reservation lifecycle operations consumed by Sales Management and Support services.
Validates idempotency, session scopes (`inventory.reserve`), and forwards commands to the application layer while mapping problem+json responses for errors.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createReservation` | Creates reservations per order line | `CreateReservationRequest` | `ResponseEntity<List<ReservationDto>>` | Validates stock availability, triggers allocation service |
| `confirmReservation` | Confirms reserved quantities | `reservationId`, `ConfirmReservationRequest` | `ResponseEntity<ReservationDto>` | Ensures status is `PENDING_CONFIRMATION`, updates ledger |
| `releaseReservation` | Releases reserved quantities | `reservationId`, `ReleaseReservationRequest` | `ResponseEntity<ReservationDto>` | Handles partial release, records reason |
| `getReservation` | Retrieves reservation details | `reservationId` | `ResponseEntity<ReservationDto>` | Returns ledger snapshot |

#### 7.1.2 StockAdjustmentResource

Handles manual adjustments, safety stock updates, and replenishment suggestion queries for operations teams.
Integrates with RBAC via scopes (`inventory.admin`) and logs hashed actor identifiers for audit compliance.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `adjustStock` | Creates stock adjustment | `StockAdjustmentRequest` | `ResponseEntity<StockAdjustmentDto>` | Applies delta, writes audit history, emits event |
| `updateSafetyStock` | Updates safety stock thresholds | `sku`, `SafetyStockRequest` | `ResponseEntity<StockItemDto>` | Recalculates reorder warnings, updates ledger |
| `listReplenishmentSuggestions` | Lists suggestions | `SuggestionFilter` | `ResponseEntity<Page<ReplenishmentSuggestionDto>>` | Queries computed projections |
| `getStockItem` | Fetches stock summary | `sku`, `channel?` | `ResponseEntity<StockSummaryDto>` | Reads from projection cache, falls back to DB |

### 7.2 Application Service Classes

#### 7.2.1 ReservationApplicationService

Coordinates reservation requests, ensures saga correlation with Sales Management, and enforces concurrency safeguards.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `reserve` | Handles reservation creation | `ReserveCommand` | `ReservationResult` | Validates SKU state, delegates to allocation service, persists ledger |
| `confirm` | Confirms reservation | `ConfirmCommand` | `ReservationResult` | Updates confirmed quantity, emits event |
| `release` | Releases reservation | `ReleaseCommand` | `ReservationResult` | Applies compensating action, triggers event |
| `expire` | Expires reservation | `ExpireCommand` | `ReservationResult` | Invoked by scheduler, releases stock |

#### 7.2.2 StockMaintenanceService

Maintains stock levels, safety stock thresholds, and triggers replenishment workflows.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `adjustStock` | Applies manual/automated adjustment | `AdjustStockCommand` | `StockItem` | Persists delta, logs audit, publishes `Stock.Adjusted` |
| `updateSafetyStock` | Updates safety stock thresholds | `UpdateSafetyStockCommand` | `StockItem` | Validates minimum thresholds, schedules alerts |
| `generateReplenishment` | Generates suggestions | `GenerateReplenishmentCommand` | `List<ReplenishmentSuggestion>` | Analyzes sales velocity, safety stock |

### 7.3 Domain Service Classes

#### 7.3.1 InventoryAllocationDomainService

Encapsulates reservation allocation algorithms considering warehouse priorities, safety stock buffers, and bundle decomposition.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `allocate` | Allocates quantities across warehouses | `AllocationRequest` | `AllocationResult` | Applies priority rules, respects safety stock, splits across warehouses |
| `validateBundle` | Ensures bundle components available | `BundleAllocationRequest` | `void` | Checks component availability, raises shortage event |
| `computeTTL` | Calculates reservation TTL | `AllocationContext` | `Duration` | Applies SLA based TTL with feature flag overrides |

#### 7.3.2 SafetyStockDomainService

Manages safety stock calculations and replenishment triggers using demand forecasts and lead times.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `calculateThreshold` | Computes safety stock level | `SafetyStockInput` | `SafetyStockResult` | Combines demand forecast, service level target |
| `detectBreach` | Detects safety stock violation | `StockItem` | `boolean` | Flags low inventory, notifies operations |
| `buildSuggestion` | Builds replenishment suggestion | `StockItem`, `SafetyStockResult` | `ReplenishmentSuggestion` | Packages payload for planning topic |

### 7.4 Repository Classes

#### 7.4.1 StockRepository

Provides persistence and query methods for stock ledger operations with optimistic locking semantics.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `findBySkuAndWarehouseForUpdate` | Locks stock row for update | `sku`, `warehouseId` | `Optional<StockItem>` | Uses `SELECT ... FOR UPDATE SKIP LOCKED` |
| `save` | Persists stock item | `StockItem` | `StockItem` | Writes with version check |
| `findAvailableBySku` | Fetches aggregated availability | `sku` | `List<StockAvailabilityProjection>` | Joins projections, caches results |

#### 7.4.2 ReservationRepository

Manages reservation aggregates and history records for saga coordination.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists reservation | `Reservation` | `Reservation` | Saves aggregate and history entry in same transaction |
| `findByIdForUpdate` | Locks reservation row | `reservationId` | `Optional<Reservation>` | Uses pessimistic write lock |
| `findExpiringReservations` | Lists reservations nearing TTL | `Instant threshold` | `List<Reservation>` | Supports scheduled sweeps |
| `findByOrderId` | Fetch reservations per order | `orderId` | `List<Reservation>` | Supports Sales reconciliation |

### 7.5 Event Processing Classes

#### 7.5.1 InventoryEventConsumer

Consumes events from Service Bus to update projections and trigger internal processes.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onCatalogProductPublished` | Handles catalog publish event | `CatalogProductPublished` | `void` | Seeds stock ledger and projections |
| `onOrderCreated` | Handles new order event | `OrderCreatedEvent` | `void` | Delegates to reservation application service |
| `onDeliveryShipmentDelivered` | Handles delivered shipments | `DeliveryShipmentDeliveredEvent` | `void` | Marks reservations fulfilled |

#### 7.5.2 InventoryEventPublisher

Encapsulates outbox publishing logic, ensuring event metadata adheres to platform envelope requirements.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Publishes staged outbox events | None | `void` | Reads pending events, signs payload, pushes to Service Bus |
| `publishEvent` | Publishes single domain event | `InventoryDomainEvent` | `void` | Serializes payload, attaches tracing headers |
| `markPublished` | Marks event as dispatched | `eventId` | `void` | Updates outbox status with retry metadata |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

Inventory integrates with Sales Management, Payment Cart, Delivery, Support, Analytics, and Catalog services through REST APIs and Service Bus topics.
Synchronous interactions remain limited to reservation commands and availability queries, while all state changes propagate via `Inventory.*` events with schema-registry validation.
Saga orchestration coordinates order reservation, payment authorization, and fulfillment to support compensating actions on failures.

```mermaid
sequenceDiagram
  participant Sales
  participant Inventory
  participant Payment as Payment Cart
  participant Delivery
  participant Analytics

  Sales->>Inventory: Reserve items
  Inventory-->>Sales: Reservation IDs
  Sales->>Payment: Authorize payment
  Payment-->>Sales: Authorization result
  Sales->>Inventory: Confirm reservation
  Inventory->>Delivery: Inventory.Stock.Confirmed event
  Delivery-->>Inventory: Delivery.Shipment.Delivered event
  Inventory->>Analytics: Inventory.Stock.Adjusted / Reservation events
```

Principles of Integration:

1. Prefer async event propagation and idempotent commands to avoid distributed locks.
2. Attach `Idempotency-Key`, `traceparent`, and `x-correlation-id` headers for observability and deduplication.
3. Validate inbound payload schemas against JSON Schema registry before processing.
4. Defer to saga compensations for payment or fulfillment failures rather than in-place rollbacks.
5. Enforce contract testing (Spring Cloud Contract, Pact) for REST integrations before deployment.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Checkout Reservation Processing

The checkout flow reserves stock, awaiting payment confirmation while ensuring TTL-bound availability.

```mermaid
flowchart TD
  A[Checkout Initiated] --> B[Sales Service emits Order.Order.Created]
  B --> C[Inventory reserves stock]
  C --> D[Inventory.Stock.Reserved event]
  D --> E[Payment Cart awaits reservation confirmation]
  E --> F[Payment Authorized]
  F --> G[Sales confirms order]
  G --> H[Inventory.Stock.Confirmed event]
```

#### 8.2.2 Integration During Return Restock Processing

```mermaid
flowchart TD
  RMA[Return Created] --> Inspect[Inspection & Grading]
  Inspect --> Decision{Restockable?}
  Decision -- Yes --> Update[Inventory updates stock ledger]
  Update --> Event[Inventory.Returns.Restocked event]
  Event --> Analytics[Analytics & Notification consume]
  Decision -- No --> Dispose[Route to disposal / refurbishment]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Events for the same reservation ID are emitted in commit order using ULID identifiers, preserving temporal sequence.
- Outbox dispatcher publishes events sequentially per aggregate, using partition keys by `reservationId` on Service Bus to maintain order.
- Consumers implement idempotent handlers keyed by `eventId` and `reservationId` to deduplicate in case of retries.

#### 8.3.2 Cache Consistency Management

Redis caches store hot availability projections keyed by `inventory:sku:{sku}:channel:{channel}`.
Caches update synchronously after successful ledger commits and asynchronously via event consumers to guard against drift.
Fallback to database occurs if cache is stale or missing, ensuring consistent reads even during cache failures.

```mermaid
flowchart TD
  Commit[Ledger Commit] --> CacheUpdate[Update Redis Projection]
  CacheUpdate --> Publish[Publish Inventory.* Event]
  Publish --> Consumer[Projection Consumer]
  Consumer --> Rebuild[Rebuild Derived Caches/Search Index]
  Rebuild --> Validation[Run Consistency Checks]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `availableQty` | After reservation commit / release | Compare ledger vs cache values |
| `safetyStock` | After safety stock update | Validate threshold in Redis matches DB |
| `bundleAvailability` | After component changes | Recompute using bundle service, assert >=0 |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Apply retry with exponential backoff for transient Service Bus publish failures, capped at three attempts before DLQ.
- Route unrecoverable business validation failures (e.g., discontinued SKU) to `inventory.reservation.dlq` with problem+json payload for manual review.
- Emit structured audit logs (`ts`, `level`, `service`, `traceId`, `reservationId`, `errorCode`) with hashed actor identifiers.
- Provide compensating events (`Inventory.Stock.Released`) when downstream services signal failure to proceed.

Strategy Explanation:

- Maintain platform error taxonomy and map to RFC7807 response bodies.
- Monitor DLQ size and publish alerts when backlog exceeds threshold (50 messages).
- Implement circuit breakers for Catalog or Sales dependency outages to avoid cascading failures.

#### 8.4.2 Data Repair / Recovery Functions

Inventory offers operational tasks to reconcile reservations, rebuild projections, and reprocess outbox events safely.

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(eventIdRange)` | Replays missed events | Admin CLI or scheduled job |
| `rebuildProjection(sku)` | Regenerates Redis projection from DB | Admin API with RBAC |
| `reconcileReservation(orderId)` | Compares reservation vs order state | Admin API invoking saga check |
| `adjustForDiscrepancy(sku, warehouseId, delta)` | Applies corrective adjustment | Admin API / CLI |

```mermaid
flowchart TD
  Start[Detection of Anomaly] --> Identify[Identify affected SKUs]
  Identify --> Action{Action Type}
  Action -- Outbox Gap --> Replay[Replay Outbox]
  Action -- Projection Drift --> Rebuild[Rebuild Projection]
  Action -- Quantity Mismatch --> Adjust[Adjustment Command]
  Replay --> Verify[Run Consistency Checks]
  Rebuild --> Verify
  Adjust --> Verify
  Verify --> End[Close Incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 New Setup of Seasonal Inventory

The service supports bulk onboarding of seasonal SKUs, warehouse assignment, and safety stock definitions before peak season.

#### 9.1.1 Initial Inventory Setup

Merchandising operations upload catalog data, after which Inventory initializes stock records and safety stock baselines.

```mermaid
flowchart TD
  CatalogImport[Catalog Upload Completed] --> Publish[Catalog.Product.Published]
  Publish --> Init[Inventory seeds stock_item entries]
  Init --> Safety[Set safety stock baseline]
  Safety --> Audit[Record audit logs]
```

Detailed Steps:

1. Catalog service publishes `Catalog.Product.Published` for new SKUs.
2. Inventory consumer creates `stock_item`, `bundle_component`, and default `safety_stock` entries.
3. Operations API sets initial on-hand quantities via `stock-adjustments` endpoint.
4. Service publishes `Inventory.Stock.Adjusted` for analytics and notification.

#### 9.1.2 Adding Inventory to Existing Product

```mermaid
flowchart TD
  Receive[Receive shipment at warehouse] --> Scan[Scan SKU and quantity]
  Scan --> Adjust[POST /stock-adjustments]
  Adjust --> Ledger[Update ledger & history]
  Ledger --> Event[Emit Inventory.Stock.Adjusted]
  Event --> Notify[Analytics & Delivery projections update]
```

Detailed Steps:

1. Warehouse system calls `POST /stock-adjustments` with receipt details.
2. Inventory persists adjustment, updates projections, and enqueues event.
3. Analytics consumes event to update dashboards; Notification service informs merchandising.
4. Safety stock service recalculates thresholds if inbound quantity exceeds forecast.

### 9.2 Reservation Lifecycle Operation

During peak season, the reservation lifecycle must handle concurrent reservations, expirations, and releases without overselling.

#### 9.2.1 High-Concurrency Reservation Scenario

```mermaid
flowchart TD
  Start[Concurrent checkout requests] --> Throttle[Apply rate limiting per user]
  Throttle --> Reserve[Reserve stock with Idempotency-Key]
  Reserve --> TTL[Persist expiration TTL]
  TTL --> Monitor[Scheduler monitors expiring reservations]
  Monitor --> Expire[Expire stale reservations]
  Expire --> Release[Emit Inventory.Stock.ReservationExpired]
  Release --> UpdateCache[Update Redis projections]
```

Detailed Steps:

1. Sales service throttles repeated reserve attempts per user via Redis counters.
2. Inventory validates each request, using `SELECT ... FOR UPDATE SKIP LOCKED` to prevent deadlocks.
3. Reservations store TTL and saga correlation IDs.
4. Scheduled job expires reservations past TTL, releasing stock and emitting events.
5. Storefront availability updates reflect reverted stock within sub-second latency via cache update.

### 9.3 Integration with Other Microservices

Inventory collaborates with Support and Delivery services for return processing and shipment confirmation.

#### 9.3.1 Return Restock Scenario

```mermaid
flowchart TD
  Support[Support Service approves RMA] --> Event[Return.RMA.Created]
  Event --> Hold[Inventory holds quantity for inspection]
  Hold --> Inspect[Inspection results from warehouse]
  Inspect --> Decision{Restockable?}
  Decision -- Yes --> Restock[Adjust stock ledger]
  Restock --> Publish[Inventory.Returns.Restocked]
  Publish --> UpdateAnalytics[Analytics updates restock metrics]
  Decision -- No --> Scrap[Notify disposal workflow]
```

Detailed Steps:

1. Support service emits `Return.RMA.Created` with reservation references.
2. Inventory holds quantity, preventing double counting.
3. Warehouse inspection updates Inventory via admin API.
4. Restockable items trigger ledger adjustments and event emission; non-restockable items produce `Inventory.Stock.Adjusted` with scrap reason.

### 9.4 Warehouse Outage Recovery Scenario

```mermaid
flowchart TD
  Detect[Monitor detects warehouse outage] --> Flag[Set warehouse status = DEGRADED]
  Flag --> Notify[Emit Inventory.Warehouse.CapacityDegraded event]
  Notify --> Allocation[Allocation service rebalances to alternate warehouses]
  Allocation --> Safety[Safety stock recalculation]
  Safety --> ManualOps[Ops console prompts for manual confirmation]
  ManualOps --> Restore{Warehouse restored?}
  Restore -- Yes --> Normalize[Clear degraded flag, resume normal routing]
  Restore -- No --> Replenish[Trigger emergency replenishment & cross-dock]
  Replenish --> Normalize
```

Detailed Steps:

1. Observability alerts (Section 11) raise a `SEV2` incident when carrier telemetry or WMS webhooks mark a warehouse as offline.
2. An internal admin command switches the affected warehouse to `DEGRADED`, which reduces allocation weights to zero and pushes an `Inventory.Warehouse.CapacityDegraded` event for downstream subscribers (Delivery, Analytics).
3. The allocation domain service consults the updated warehouse priority table and reallocates open reservations to alternate nodes while respecting safety stock buffers.
4. Scheduled reconciliation jobs pause new reservations for the impacted warehouse but continue to expire existing reservations so capacity can be reclaimed once service resumes.
5. When the warehouse becomes available again, operations clear the degraded flag, run the `rebuildProjection` task, and monitor `inventory.reservation.latency.p95` for 15 minutes before closing the incident.

Risk Controls & Residual Risk:

- **Controls**: Feature flag `SAFE_INV_DISABLE_WAREHOUSE` gates manual overrides, and audit logs capture actor hashes plus change rationale. Idempotent admin APIs ensure repeated degradation commands do not oscillate state.
- **Residual Risk**: Alternate warehouses may lack sufficient component inventory for bundles. Mitigation includes pre-computed cross-dock plans reviewed quarterly.

### 9.5 Flash Sale Surge Safeguards

```mermaid
flowchart TD
  Promo[Promotion Flag Enabled] --> Warmup[Warm cache & prefetch projections]
  Warmup --> Throttle[Dynamic rate limit + queue depth checks]
  Throttle --> Reserve[Reservation API]
  Reserve --> Autoscale[Autoscale workers & dispatcher]
  Autoscale --> Observe[Observe metrics inventory.reservation.latency.p95]
  Observe --> Adjust{Latency within SLO?}
  Adjust -- No --> Backpressure[Return 429 with retry hints]
  Adjust -- Yes --> Continue[Maintain throughput]
```

Playbook Elements:

1. Flash sale flags (`FEAT_INV_PRIORITY_RULES`, `SAFE_INV_BACKPRESSURE`) trigger cache priming for the top-N SKUs using the projection API so first-wave requests avoid cold cache misses.
2. Redis Lua scripts enforce per-account reservation concurrency (`inventory:reserve:acct:{userId}`) and dynamic TTL reduction (e.g., from 15 minutes to 5 minutes) to recycle stock quickly.
3. The REST layer exposes `Retry-After` headers on 429 responses and documents a bounded retry policy (100ms, 300ms, 700ms) for consuming services.
4. Outbox dispatcher horizontal pod autoscaling is tied to `inventory.outbox.backlog` gauge to sustain event publication rates > 5k msg/minute without lag.
5. After the surge, automated scripts compare `stock_item.available_qty` deltas against analytics projections to spot anomalies; discrepancies over 1% trigger the `reconcileReservation` runbook.

### 9.6 Summary

The Inventory Management Service maintains authoritative stock state, coordinating with Sales, Delivery, Support, Catalog, and Analytics through REST and event-driven integrations.
Reservation sagas, safety stock analytics, and return restocking workflows ensure customers receive accurate availability while operations teams maintain control over replenishment and anomaly handling.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Inventory commands operate within transactions that lock stock rows per SKU and warehouse using `SELECT ... FOR UPDATE SKIP LOCKED` to avoid deadlocks.
Idempotency keys stored in Redis ensure duplicate reservation requests return the original result without reapplying state.
Virtual threads allow high concurrency sweeps for reservation expirations without exhausting thread pools.
Optimistic locking on aggregates prevents lost updates, triggering retry loops in application services when a concurrent update conflicts.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Inventory Management | Stock ledger integrity, reservation lifecycle | Pessimistic row locks, optimistic version checks |
| Sales Management | Order orchestration, saga coordination | Uses reservation IDs, retries on 409 Conflict |
| Delivery Service | Shipment status, restock triggers | Consumes events, provides shipment confirmations |
| Support Service | Return authorization | Issues events, defers quantity adjustments to Inventory |

#### 10.1.2 Concurrency Control Implementation Approach

Reserved quantities update within a transaction boundary that collects all impacted `stock_item` rows, preventing partial commits.
Concurrency exceptions (`OptimisticLockingFailureException`) trigger retry policies with exponential backoff and jitter.
Redis Lua scripts atomically update cache entries to reflect ledger changes without race conditions.

```mermaid
flowchart TD
  Request[Incoming Command] --> Lock[Lock stock rows]
  Lock --> Update[Apply ledger updates]
  Update --> Commit{Commit success?}
  Commit -- Yes --> CacheSync[Update Redis]
  CacheSync --> Publish[Append Outbox Event]
  Commit -- No (Conflict) --> Retry[Apply retry with backoff]
  Retry --> Lock
```

#### 10.1.3 Database-Level Control

The service leverages PostgreSQL advisory locks for bundle availability calculations to prevent concurrent recomputation thrashing.
Table design includes version columns and `updated_at` timestamps for optimistic locking, while triggers capture audit history.

##### Table Design Extensions

Use JSONB columns for supplemental attributes (e.g., seasonal flags) with partial indexes for fast queries.
Incorporate computed columns for available quantity (`on_hand_qty - reserved_qty`) to simplify query logic.

```sql
ALTER TABLE stock_item
  ADD COLUMN available_qty GENERATED ALWAYS AS (on_hand_qty - reserved_qty) STORED,
  ADD COLUMN metadata JSONB DEFAULT '{}'::jsonb,
  ADD COLUMN updated_by_hash CHAR(64) NOT NULL;
```

##### Atomic Update Query Patterns

Commands rely on atomic update statements with conditional checks to prevent negative availability.

```sql
UPDATE stock_item
   SET reserved_qty = reserved_qty + :reserveQty,
       available_qty = on_hand_qty - (reserved_qty + :reserveQty),
       updated_at = NOW(),
       version = version + 1
 WHERE id = :stockItemId
   AND (on_hand_qty - reserved_qty) >= :reserveQty;
```

## 11. Observability, Telemetry, & Alerting

### 11.1 Logging & Tracing

- **Structured JSON Logs**: `ts`, `level`, `service="inventory"`, `traceId`, `spanId`, `reservationId`, `sku`, `warehouseId`, `userHash`, `msg`. Actor identifiers and any optional human-entered comments are salted hashes to prevent PII leakage.
- **Tracing**: OpenTelemetry propagates `traceparent`/`tracestate` headers across REST and Service Bus hops. Reservation and allocation flows sample at 100%; background jobs sample at 25% with forced sampling when `SAFE_INV_BACKPRESSURE` is enabled.
- **Retention**: Logs remain in Azure Monitor for 30 days, with weekly exports to cold storage for 12 months to support postmortems and compliance reviews.

### 11.2 Metrics & Dashboards

| Metric | Type | Purpose | SLO / Alert Threshold |
| --- | --- | --- | --- |
| `inventory.reservation.latency.p95` | Histogram | Checkout health | SLO 350 ms, alert 750 ms for 5 min |
| `inventory.reservation.ttl.expired.count` | Counter | Detect reservation leakage | Alert when > 200/min |
| `inventory.stock.adjustment.delta` | Gauge | Warehouse reconciliation | Alert when abs(delta) > 3% of safety stock |
| `inventory.outbox.backlog` | Gauge | Outbox dispatcher health | Alert when > 500 events pending |
| `inventory.cache.hit_ratio` | Gauge | Redis projection efficiency | Alert when < 0.80 over 10 min |

Grafana dashboards overlay these metrics with warehouse capacity, safety stock burn-down, and feature flag states. Panels link directly to runbooks and Service Bus DLQ explorers for rapid triage.

### 11.3 Alerting & Chaos Validation

- Azure Monitor routes critical alerts to PagerDuty; `SEV1` (oversell risk) pages the on-call SRE, while `SEV2` (warehouse outage) notifies operations and fulfillment teams.
- Each alert payload includes trace exemplars, recent deployment SHA, and suggested runbook steps (`replayOutbox`, `rebuildProjection`, `adjustForDiscrepancy`).
- Monthly chaos experiments (Service Bus lag, Redis eviction storms) validate that alerts fire within 2 minutes and that compensating automation (backpressure, circuit breakers) engages as designed.

## 12. Security & Compliance Controls

### 12.1 Authentication & Authorization

- REST APIs enforce Azure Entra ID JWT scopes: `inventory.reserve`, `inventory.admin`, and `inventory.read`. Access is mediated by Spring Security with method-level annotations for least privilege.
- Service Bus consumers verify envelope signatures (`X-Event-Signature`, `X-Event-Key-Id`) and correlation metadata before ACKing messages; unknown key IDs generate WARN logs and send the message to DLQ.
- Admin operations (stock adjustments, warehouse disablement) require dual approval via feature flag `FEAT_INV_DUAL_APPROVAL`, with approvals recorded in the audit ledger.

### 12.2 Data Protection & Privacy

- PostgreSQL leverages Transparent Data Encryption, row-level security for admin-only tables, and column-level masking for optional operator comments.
- Redis namespaces store only derived quantities and hashed identifiers (`inventory:sku:{sku}`), never raw customer data. Keys expire automatically after configured TTLs to reduce blast radius.
- Secrets and certificates come from Azure Key Vault via managed identity; rotations occur at least every 90 days with zero-downtime reload using Spring Cloud Azure secret refresh.

### 12.3 Auditability & Regulatory Alignment

- Every command-side mutation appends an entry to `inventory_audit` capturing `actor_hash`, `action`, `before_hash`, `after_hash`, `trace_id`, and `occurred_at` for SOC2 Type II evidence.
- Schema migrations follow forward-only strategy with rollback compensations documented; Liquibase change logs embed ticket references and reviewer signatures.
- Quarterly access reviews reconcile Entra ID group membership with service RBAC; drift remediation is automated via the Identity service.

## 13. Testing & Quality Assurance

### 13.1 Test Coverage Strategy

- **Unit Tests**: Validate allocation heuristics (multi-warehouse splits, bundle decomposition, TTL calculations) with JUnit 5 and AssertJ.
- **Component Tests**: `@WebMvcTest` suites assert Problem+JSON error handling, idempotency key reuse, and rate-limiting headers under surge conditions.
- **Contract Tests**: Pact + Spring Cloud Contract ensure REST and event payloads comply with consumer expectations. CI rejects incompatible schema changes.
- **Integration Tests**: Testcontainers orchestrate PostgreSQL, Redis, and Azure Service Bus emulator; scenarios cover reservation sweeps, DLQ replay, and bundle shortages.
- **Performance & Chaos Tests**: k6 profiles reservation throughput to 1.5× peak; Toxiproxy injects latency against Redis to validate circuit breaker rollback.

### 13.2 CI/CD Quality Gates

- Pipelines run SpotBugs, OWASP Dependency Check, Checkstyle, and mutation tests (Pitest) before packaging. Failing quality gates block deployment.
- `mvn -q dependency:tree` and BOM drift checks ensure no unmanaged dependency versions slip in.
- Synthetic canaries execute end-to-end reservation flows in staging; promotion requires <1% error rate and adherence to `inventory.reservation.latency.p95` SLO.

### 13.3 Release Readiness Checklist

1. Confirm feature flags (`FEAT_INV_PRIORITY_RULES`, `SAFE_INV_BACKPRESSURE`, `SAFE_INV_DISABLE_WAREHOUSE`) are scoped to the intended cohort and dashboard panels are pinned.
2. Verify Service Bus DLQs are empty and outbox backlog <100 prior to rollout; remediate before cutover.
3. Run smoke tests for reservation create/confirm/release and a stock adjustment; attach results to the release ticket along with updated runbook links.
