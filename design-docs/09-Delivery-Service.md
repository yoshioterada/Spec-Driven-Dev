# Delivery Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Delivery Service orchestrates shipment execution for all sales channels, spanning parcel carriers, in-store pickup, ski tuning drop-offs, and third-party logistics partners.
It transforms fulfillment intents from Sales Management into routable shipments, books carrier labels, coordinates warehouse wave picking, and tracks milestone checkpoints until proof of delivery.
The service maintains the canonical shipment ledger, caches operational projections for customer-facing status, and emits telemetry events that keep Notification, Analytics, and Support domains synchronized.
Pricing, inventory ownership, and payment capture remain delegated to their respective bounded contexts, while Delivery focuses on reliable execution under peak season surges and adverse weather disruptions.

### 1.2 Architectural Principles

- Enforce database-per-service isolation with transactional outbox so shipment updates and event publication succeed atomically.
- Apply CQRS by separating command handlers that mutate shipment state from read models powering real-time tracking widgets.
- Embed saga participation with Sales Management to coordinate partial shipments, backorders, and substitutions without deadlocks.
- Integrate carrier and warehouse APIs through resilient adapters featuring retries with jitter, circuit breakers, and bulkhead pools.
- Harden security posture via scoped Entra ID tokens, hashed customer identifiers, and Key Vault-managed carrier credentials.
- Govern experimental routing and locker programs behind feature flags (`FEAT_FULFILL_LOCKER`, `SAFE_FULFILL_ALT_CARRIER`) with telemetry guardrails.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Shipment orchestration leveraging virtual threads for carrier I/O |
| Framework | Spring Boot 3.5.6 | REST endpoints, Resilience4j policies, actuator exposure |
| Persistence | PostgreSQL 16 (delivery schema) | Shipment aggregates, package items, pickup windows, outbox |
| Cache | Redis 7.2 | Shipment projection cache, idempotency keys, rate limits |
| Messaging | Azure Service Bus Premium | Consumes order/inventory events, publishes `Fulfillment.*` telemetry |
| Workflow | Spring Statemachine + Temporal-compatible orchestrator | Coordinates multi-shipment sagas and retries |
| External Integrations | Carrier APIs, Azure Maps, Warehouse WMS | Label booking, routing, dock scheduling |
| Observability | OpenTelemetry, Micrometer, Azure Monitor, Grafana | Latency, carrier error metrics, trace correlation |
| Feature Flags & Secrets | Azure App Configuration, Azure Key Vault | Program toggles, carrier API keys, webhook secrets |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, dependency scanning, progressive delivery |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

Inbound events from Sales and Inventory trigger shipment command handlers that persist aggregates and enqueue outbox records within the same transaction boundary. Redis projections provide low-latency status feeds to the storefront, while resilient adapters reach out to carrier, locker, and warehouse APIs. An autonomous dispatcher publishes `Fulfillment.*` events over Azure Service Bus so downstream services stay eventually consistent. Saga coordinators reconcile partial shipments and pickup readiness, and Resilience4j policies protect the core from partner instability.

```mermaid
graph TD
  subgraph Inbound Topics
    OrderTopic[Azure Service Bus<br/>Order topic] -->|Order.Shipment.Requested| CmdHandler
    InventoryTopic[Azure Service Bus<br/>Inventory topic] -->|Inventory.Allocation.Confirmed| CmdHandler
    PaymentTopic[Azure Service Bus<br/>Payment topic] -->|Payment.Payment.Captured| CmdHandler
  end
  CmdHandler -->|Persist shipment & outbox| PG[(PostgreSQL delivery)]
  PG --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Fulfillment.* events| FulfillmentTopic[Azure Service Bus<br/>Fulfillment topic]
  CmdHandler --> Cache[Redis Shipment Cache]
  CmdHandler --> Routing[Routing Domain Service]
  Routing --> CarrierAdaptor[Carrier API Adapter]
  Routing --> LockerAdaptor[Locker/Store Pickup API]
  FulfillmentTopic --> Analytics[Analytics / Notification / Support]
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Delivery Service | Shipment, package, routing, pickup ledgers | Carrier bookings, milestone tracking, pickup schedules | `shipment`, `package_item`, `carrier_booking`, `pickup_window`, `shipment_event`, `outbox_message` |
| Sales Management Service | Order aggregates | Source orders, line allocations, customer fulfillment preferences | `order`, `order_shipment_plan` |
| Inventory Management Service | Inventory ledger | Allocation confirmation, backorder signals, warehouse stock | `inventory_item`, `stock_reservation` |
| Notification Service | Customer messaging state | Email/SMS/webhook lifecycle tied to shipment events | `message_send`, `channel_status` |
| Support Service | Case & SLA tracking | Escalations for delivery exceptions and reships | `support_case`, `sla_timer` |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Order.Shipment.Requested` | Sales Management | Order ULID, line grouping, fulfillment channel, promised dates, address hash | Create shipment aggregate, allocate packages, start routing saga |
| `Inventory.Allocation.Confirmed` | Inventory Management | Reservation id, warehouse id, pick wave slot, stock status | Unlock picking tasks, update shipment readiness milestone |
| `Payment.Payment.Captured` | Payment Cart | Payment intent id, capture status, fraud flags | Mark shipment eligible for release, attach fraud review hold if required |
| `Order.Shipment.Cancelled` | Sales Management | Shipment reference, cancellation reason, restock directives | Transition shipment to cancelled, trigger reverse logistics workflow |
| `Notification.Message.DeadLettered` | Notification Service | Message id, channel, failure detail | Flag communication retry needed, increment alert counters |
| `Support.Case.Escalated` | Support Service | Case id, shipment id, escalation reason | Apply exception hold, notify operations dashboard |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Fulfillment.Shipment.Created` | Sales, Inventory, Notification | Shipment ULID, carrier selection, pickup slot, initial status | Immediately after shipment persistence succeeds |
| `Fulfillment.Shipment.LabelGenerated` | Warehouse WMS, Notification, Analytics | Label id, carrier tracking number, SLA clock start | Post label booking confirmation |
| `Fulfillment.Shipment.Picked` | Sales, Inventory, Analytics | Shipment ULID, pick wave, picker id hash, item counts | Upon warehouse pick confirmation |
| `Fulfillment.Shipment.InTransit` | Notification, Support, Analytics | Tracking milestone, ETA, carrier status code | When carrier webhook or poller confirms handoff |
| `Fulfillment.Shipment.Delivered` | Sales, Point, Notification | Proof-of-delivery timestamp, signature hash, delivery quality score | Upon verified delivery confirmation |
| `Fulfillment.Shipment.ExceptionRaised` | Support, Notification, Analytics | Exception type, remediation deadline, compensation hint | When carrier reports delay/damage/failure |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

The service follows a hexagonal layout: REST controllers and event listeners translate inputs into application commands, application services coordinate domain services, and domain services enforce routing heuristics, pickups, and milestone transitions. Persistence adapters abstract PostgreSQL, Redis, and outbox interactions, while integration adapters isolate carrier, locker, and warehouse APIs with resilience guards. Observability, security, and feature flag wiring come from the shared starter, ensuring uniform trace context and policy enforcement.

```mermaid
graph TD
  Ingress[REST Controllers<br/>Event Listeners] --> AppServices[Application Services]
  AppServices --> Domain[Domain Services & Aggregates]
  Domain -->|Ports| PersistenceAdapters[PostgreSQL / Redis Ports]
  Domain --> IntegrationAdapters[Carrier & Locker API Ports]
  PersistenceAdapters --> Datastores[(PostgreSQL / Redis)]
  IntegrationAdapters --> External[Carrier APIs / WMS / Maps]
  AppServices --> OutboxPublisher[Outbox Publisher]
  OutboxPublisher --> ServiceBus[Azure Service Bus]
  Platform[Security, Telemetry, Feature Flags] -.-> Ingress
  Platform -.-> AppServices
  Platform -.-> Domain
```

### 3.2 Inter-Component Interaction

Command controllers validate Entra ID scopes and idempotency headers before delegating to shipment application services.
Domain services compute routing strategies, request carrier label reservations, and schedule pickup windows using Azure Maps travel times.
Results persist through repositories, update Redis projections, and enqueue outbox messages.
Event listeners mirror carrier webhooks into internal events, updating milestones and triggering Notification fan-out.
Concurrency-sensitive flows leverage virtual threads, allowing high-throughput label generation while isolating each carrier adapter in dedicated bulkheads.

```mermaid
graph TD
  Client -->|POST /shipments| ShipmentController
  ShipmentController --> Validator[Request Validator]
  Validator --> ShipmentAppSvc[ShipmentApplicationService]
  ShipmentAppSvc --> RoutingSvc[RoutingDomainService]
  RoutingSvc --> CarrierPort[CarrierBookingPort]
  CarrierPort --> CarrierAPI[Carrier API]
  ShipmentAppSvc --> Repo[ShipmentRepository]
  Repo --> Postgres[(PostgreSQL delivery)]
  ShipmentAppSvc --> CacheUpdater[ProjectionUpdater]
  CacheUpdater --> Redis
  Repo --> OutboxTbl[Outbox Table]
  OutboxTbl --> Dispatcher
  Dispatcher -->|Fulfillment.*| ServiceBus
  ServiceBus --> NotificationSvc
  CarrierWebhook --> EventListener
  EventListener --> ShipmentAppSvc
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Shipment entities encapsulate fulfillment state, carrier artifacts, and pickup commitments. `Shipment` aggregates package items, maintains status transitions, and enforces SLA counters. `PackageItem` records SKU, quantity, and handling requirements. `CarrierBooking` stores label metadata, cost, and handoff times. `PickupWindow` models in-store or locker collection slots with capacity controls. Entities expose methods for advancing milestones while guarding against invalid transitions or overbooking.

```mermaid
classDiagram
  class Shipment {
    +ULID id
    +ULID orderId
    +ShipmentStatus status
    +FulfillmentChannel channel
    +Instant promisedDelivery
    +List<PackageItem> packages
    +CarrierBooking booking
    +PickupWindow pickup
    +advanceStatus(target, occurredAt)
    +applyException(type, detail)
    +assignPickup(window)
  }
  class PackageItem {
    +ULID id
    +String sku
    +int quantity
    +String handlingNotes
  }
  class CarrierBooking {
    +ULID id
    +String carrierCode
    +String trackingNumber
    +BigDecimal cost
    +Instant labelIssuedAt
    +Instant handoffAt
  }
  class PickupWindow {
    +ULID id
    +String locationId
    +Instant start
    +Instant end
    +int capacity
    +reserveSlot()
  }
  Shipment "1" o-- "*" PackageItem : contains
  Shipment "1" --> "1" CarrierBooking : optional
  Shipment "1" --> "0..1" PickupWindow : optional
```

#### 4.1.2 Service Classes

Service classes enforce orchestration logic. `ShipmentApplicationService` coordinates command processing, domain validations, caching, and outbox enqueue. `RoutingDomainService` evaluates warehouse, carrier, and pickup options using heuristics, weather data, and feature flags. `CarrierBookingService` abstracts carrier API communication with retry and circuit breaker policies. `MilestoneProjectionService` materializes read models into Redis for storefront consumption.

```mermaid
classDiagram
  class ShipmentApplicationService {
    +createShipment(command)
    +generateLabel(shipmentId)
    +markInTransit(trackingEvent)
    +completeDelivery(proof)
  }
  class RoutingDomainService {
    +selectCarrier(options)
    +computePromisedDate(input)
    +choosePickupSlot(preference)
  }
  class CarrierBookingService {
    +bookLabel(shipment)
    +cancelBooking(bookingId)
    +track(trackingNumber)
  }
  class MilestoneProjectionService {
    +refreshProjection(shipment)
    +cachePickupAvailability(locationId)
  }
  ShipmentApplicationService --> RoutingDomainService
  ShipmentApplicationService --> CarrierBookingService
  ShipmentApplicationService --> MilestoneProjectionService
```

### 4.2 Sequence Diagrams

Shipment orchestration interacts with multiple services and carriers. The first scenario covers standard parcel shipment after payment capture; the second illustrates store pickup readiness with locker integration.

#### 4.2.1 Parcel Shipment Fulfillment Sequence

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery as Delivery Service
  participant Carrier
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested
  Delivery->>Delivery: Persist shipment & outbox
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Delivery->>Carrier: Create label (REST)
  Carrier-->>Delivery: Label confirmed + tracking
  Delivery->>Delivery: Update ledger & enqueue label event
  Delivery-->>Notification: Fulfillment.Shipment.LabelGenerated
  Carrier-->>Delivery: Tracking webhook (In transit)
  Delivery-->>Notification: Fulfillment.Shipment.InTransit
  Carrier-->>Delivery: Delivery confirmation webhook
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Delivery-->>Notification: Fulfillment.Shipment.Delivered
```

#### 4.2.2 Store Pickup Readiness Sequence

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery as Delivery Service
  participant Locker as Locker API
  participant Inventory
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested (Pickup)
  Delivery->>Inventory: Confirm allocation slot
  Inventory-->>Delivery: Inventory.Allocation.Confirmed
  Delivery->>Locker: Reserve pickup locker slot
  Locker-->>Delivery: Slot reserved
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Delivery-->>Notification: Fulfillment.Shipment.Picked (Ready for pickup)
  Customer->>Delivery: Check-in (QR scan)
  Delivery->>Locker: Release locker
  Locker-->>Delivery: Open confirmation
  Delivery-->>Notification: Fulfillment.Shipment.Delivered (Pickup complete)
```

## 5. ER Diagram Design

The relational model separates shipment aggregates, package compositions, carrier bookings, pickup commitments, and event history. Foreign keys preserve referential integrity while optimistic locking fields support concurrent updates. Outbox and projection tables coexist to enable CQRS without cross-context joins. Auditing columns ensure traceability across compliance reviews.

### 5.1 Database Design

```mermaid
erDiagram
  SHIPMENT ||--o{ PACKAGE_ITEM : contains
  SHIPMENT ||--o| CARRIER_BOOKING : uses
  SHIPMENT ||--o| PICKUP_WINDOW : scheduled
  SHIPMENT ||--o{ SHIPMENT_EVENT : logs
  SHIPMENT {
    ULID id PK
    ULID order_id
    varchar status
    varchar fulfillment_channel
    timestamptz promised_delivery
    timestamptz created_at
    timestamptz updated_at
    int version
    boolean fraud_hold
  }
  PACKAGE_ITEM {
    ULID id PK
    ULID shipment_id FK
    varchar sku
    int quantity
    varchar handling_notes
  }
  CARRIER_BOOKING {
    ULID id PK
    ULID shipment_id FK
    varchar carrier_code
    varchar tracking_number
    numeric cost
    timestamptz label_issued_at
    timestamptz handoff_at
  }
  PICKUP_WINDOW {
    ULID id PK
    ULID shipment_id FK
    varchar location_id
    timestamptz start_at
    timestamptz end_at
    int reserved_slots
  }
  SHIPMENT_EVENT {
    ULID id PK
    ULID shipment_id FK
    varchar event_type
    jsonb payload
    timestamptz occurred_at
  }
  OUTBOX_MESSAGE {
    ULID id PK
    varchar event_type
    jsonb payload
    timestamptz occurred_at
    timestamptz locked_at
    varchar status
  }
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `shipment` | `UNIQUE (order_id, fulfillment_channel, created_at::date)` | Prevent duplicate shipment creation per channel per day |
| `shipment` | `INDEX (status, promised_delivery)` | Support SLA breach scans and dashboard filters |
| `package_item` | `FK (shipment_id) REFERENCES shipment(id) ON DELETE CASCADE` | Maintain referential integrity when shipments cancelled |
| `carrier_booking` | `UNIQUE (tracking_number)` | Ensure tracking numbers are unique across carriers |
| `pickup_window` | `CHECK (reserved_slots <= 50)` | Enforce locker capacity constraints |
| `shipment_event` | `INDEX (shipment_id, occurred_at DESC)` | Accelerate timeline queries |
| `outbox_message` | `INDEX (status, occurred_at)` | Efficient dispatcher polling |

## 6. RESTful API Endpoint Design

### 6.1 Shipment Command API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/shipments` | Create shipment from order request (idempotent by `Idempotency-Key`) | Body: orderId, packages[], fulfillmentChannel, promisedDelivery, pickupPreference, metadata | `201 Created` with shipment resource and tracking stub |
| POST | `/api/v1/shipments/{shipmentId}/labels` | Generate or refresh carrier label after rate shopping | Path: shipmentId; Body: carrierPreference, insurance, signatureOption | `202 Accepted` with label status, tracking number if immediate |
| PATCH | `/api/v1/shipments/{shipmentId}` | Update shipment status (hold/release) or adjust promised date | Path: shipmentId; Body: status, promisedDelivery, reasonCode, actorHash | `200 OK` with updated shipment snapshot |
| POST | `/api/v1/shipments/{shipmentId}/exceptions` | Record exception and trigger remediation workflow | Path: shipmentId; Body: exceptionType, detail, remediationDeadline | `202 Accepted` with exception ticket id |

### 6.2 Shipment Query API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/shipments/{shipmentId}` | Retrieve shipment detail with latest milestones | Path: shipmentId | `200 OK` with shipment aggregate, package lines, milestones |
| GET | `/api/v1/shipments` | Search shipments by status, promised window, warehouse | Query: status, warehouseId, channel, cursor, limit≤100 | `200 OK` paginated list with projection summary |
| GET | `/api/v1/shipments/{shipmentId}/events` | List chronological shipment events for audit | Path: shipmentId; Query: cursor, limit≤200 | `200 OK` with event timeline |
| GET | `/api/v1/pickup-locations/{locationId}/availability` | Provide pickup slot capacity for BFF | Path: locationId; Query: date | `200 OK` with slot availability projections |

### 6.3 Pickup Coordination API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/pickups/{shipmentId}/check-in` | Register customer arrival and validate pickup token | Path: shipmentId; Body: pickupCode, deviceInfo | `200 OK` with locker instructions and release status |
| POST | `/api/v1/pickups/{shipmentId}/complete` | Mark pickup as delivered with proof payload | Path: shipmentId; Body: proofType, evidenceUrl, attendantIdHash | `200 OK` with updated shipment + delivery timestamp |
| POST | `/api/v1/pickups/{shipmentId}/reschedule` | Request new pickup window within SLA constraints | Path: shipmentId; Body: desiredWindow, justification | `202 Accepted` with new window or waitlist token |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 ShipmentCommandController

Handles authenticated command requests, validates idempotency keys, and maps DTOs into application commands. Applies scoped RBAC (`staff`, `support`) and enforces problem+json error responses. Delegates to application services while attaching correlation and trace ids to logs.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createShipment` | Creates shipment aggregate from order request | `CreateShipmentRequest`, `Idempotency-Key`, `Principal` | `ResponseEntity<ShipmentResponse>` | Validates payload, delegates to application service, maps to DTO |
| `generateLabel` | Initiates carrier label booking | `shipmentId`, `LabelRequest` | `ResponseEntity<LabelResponse>` | Checks shipment state, triggers application service, handles async status |
| `updateShipment` | Applies hold/release or promised date adjustment | `shipmentId`, `UpdateShipmentRequest` | `ResponseEntity<ShipmentResponse>` | Validates status transition, logs audit trail |
| `raiseException` | Records shipment exception and notifies downstream | `shipmentId`, `ExceptionRequest` | `ResponseEntity<ExceptionResponse>` | Persists exception, enqueues outbox, triggers notification |

#### 7.1.2 ShipmentQueryController

Provides read-only projections optimized for storefront and operations consoles. Utilizes Redis caches and falls back to PostgreSQL when data is stale, returning consistent pagination tokens with hashed identifiers.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getShipment` | Fetches shipment detail | `shipmentId`, `Principal` | `ResponseEntity<ShipmentResponse>` | Reads cache, refreshes if stale, masks sensitive fields |
| `listShipments` | Searches shipments by filters | `SearchCriteria`, `Pageable` | `ResponseEntity<Page<ShipmentSummary>>` | Builds query spec, enforces limit≤100, attaches traceId |
| `getShipmentEvents` | Retrieves event timeline | `shipmentId`, `Pageable` | `ResponseEntity<Page<ShipmentEventDto>>` | Streams events ordered by occurredAt DESC |
| `getPickupAvailability` | Returns pickup slot info | `locationId`, `LocalDate` | `ResponseEntity<PickupAvailabilityResponse>` | Reads projection, optionally refreshes via locker adapter |

### 7.2 Application Service Classes

#### 7.2.1 ShipmentApplicationService

Coordinates shipment lifecycle commands, ensuring transactional consistency and saga participation. Manages repository operations, projection refresh, outbox writes, and domain event recording, while applying resilience envelopes around carrier adapters.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `handleCreateShipment` | Creates shipment and initiates label workflow | `CreateShipmentCommand` | `Shipment` | Persist aggregate, schedule routing, enqueue outbox |
| `handleGenerateLabel` | Books carrier label and updates booking entity | `GenerateLabelCommand` | `CarrierBooking` | Call carrier adapter, update ledger, publish label event |
| `handleTrackingUpdate` | Applies carrier milestone updates | `TrackingUpdateCommand` | `Shipment` | Update status, append shipment event, refresh projection |
| `handleDeliveryProof` | Completes shipment with proof-of-delivery metadata | `DeliveryProofCommand` | `Shipment` | Persist POD, trigger loyalty accrual event |

#### 7.2.2 PickupApplicationService

Manages store and locker pickup flows, enforcing capacity limits, verifying customer tokens, and coordinating notifications. Uses Azure Maps travel time to enforce SLA windows.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `reservePickupWindow` | Books pickup slot | `ReservePickupCommand` | `PickupWindow` | Validate capacity, update table, publish readiness |
| `completePickup` | Marks pickup as delivered | `CompletePickupCommand` | `Shipment` | Validate proof, update status, notify Sales |
| `reschedulePickup` | Adjusts pickup window | `ReschedulePickupCommand` | `PickupWindow` | Apply policy, queue notification, update projection |

### 7.3 Domain Service Classes

#### 7.3.1 RoutingDomainService

Computes optimal carrier, warehouse, and pickup choices leveraging heuristics, weather, and feature flags. Applies scoring to ensure SLO compliance and fallback strategies when carriers degrade.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `scoreCarriers` | Evaluates carriers by SLA, cost, reliability | `RoutingContext` | `CarrierOption` | Uses weighted metrics and feature flags |
| `determinePromisedDate` | Calculates delivery ETA | `RoutingContext` | `Instant` | Combines carrier SLA, pick wave slots, weather data |
| `chooseFulfillmentChannel` | Decides between ship-to-home vs pickup | `RoutingContext` | `FulfillmentChannel` | Applies customer preference, capacity, feature flags |

#### 7.3.2 ExceptionDomainService

Centralizes exception categorization, compensation, and escalation logic. Determines when to open support cases or re-route shipments automatically.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `classifyException` | Maps raw carrier codes to domain exceptions | `CarrierEvent` | `ShipmentException` | Uses rule table and ML hints |
| `calculateCompensation` | Suggests customer compensation | `ShipmentException` | `CompensationPlan` | Considers order value, SLA breach severity |
| `escalateIfNeeded` | Triggers support escalation | `ShipmentException` | `Optional<SupportCaseCommand>` | Applies policy thresholds |

### 7.4 Repository Classes

| Class | Description | Methods | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `ShipmentRepository` | Manages shipment aggregate persistence with optimistic locking | `save`, `findById`, `findByOrderId`, `search` | `Shipment`, `Optional<Shipment>`, `Page<Shipment>` | Uses Spring Data JPA with ULID ids, includes version column |
| `CarrierBookingRepository` | Stores carrier booking metadata | `save`, `findByTrackingNumber`, `deleteByShipmentId` | `CarrierBooking`, `Optional<CarrierBooking>` | Index on tracking number |
| `PickupWindowRepository` | Manages pickup capacity | `save`, `findActiveByLocation`, `lockCapacity` | `PickupWindow`, `List<PickupWindow>` | Uses SELECT FOR UPDATE to prevent overbooking |
| `ShipmentEventRepository` | Persists timeline events | `save`, `findRecentByShipmentId` | `ShipmentEvent`, `List<ShipmentEvent>` | Append-only table with occurred_at ordering |

### 7.5 Event Processing Classes

#### 7.5.1 OrderShipmentRequestedConsumer

Consumes `Order.Shipment.Requested` events, validates idempotency, and dispatches create commands. Incorporates retry with exponential backoff and dead-letter routing after five failed attempts.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onMessage` | Processes inbound event | `OrderShipmentRequestedEvent` | `void` | Parses payload, checks duplication, invokes application service |
| `onError` | Handles consumer error | `Throwable`, `EventContext` | `void` | Logs with hashed ids, increments failure metric, schedules retry |

#### 7.5.2 DeliveryEventPublisher

Polls outbox table and publishes `Fulfillment.*` events with signature headers. Ensures at-least-once delivery and supports replay for operational recovery.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPending` | Publishes batch of messages | `int batchSize` | `int publishedCount` | Fetches locked messages, sends via Service Bus client |
| `markPublished` | Updates outbox state | `List<ULID> ids` | `void` | Marks success, releases lock, updates metrics |
| `handleFailure` | Manages failed publish | `OutboxMessage`, `Throwable` | `void` | Requeues with exponential backoff, raises alert after threshold |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

Delivery integrates through Service Bus topics, REST adapters, and secure webhooks. Sales initiates shipment creation, Inventory confirms allocation, and Payment signals capture readiness. Notification and Support consume fulfillment events, while Analytics records KPI deltas. Carrier and locker APIs sit outside the microservice mesh but share observability headers. A dedicated integration sequence ensures each dependency is decoupled via retries, timeouts, and circuit breakers.

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery
  participant Inventory
  participant Payment
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested
  Inventory-->>Delivery: Inventory.Allocation.Confirmed
  Payment-->>Delivery: Payment.Payment.Captured
  Delivery-->>Delivery: Persist, route, enqueue outbox
  Delivery-->>Notification: Fulfillment.Shipment.Created
  Delivery-->>Sales: Fulfillment.Shipment.LabelGenerated
  Delivery-->>Notification: Fulfillment.Shipment.InTransit
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Delivery-->>Support: Fulfillment.Shipment.ExceptionRaised
```

Principles of Integration:

1. Prefer asynchronous events with idempotent handlers to decouple long-running workflows.
2. Enforce authenticated REST calls with Entra ID tokens and correlation headers for synchronous dependencies.
3. Apply circuit breakers on all external carrier and locker adapters with fallback routing policies.
4. Maintain transactional outbox per service to guarantee event durability and replay capability.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Shipment Creation Processing

When Sales requests shipment creation, the Delivery Service validates order state, confirms inventory allocation, and books carrier capacity. Redis projections update immediately so storefront experiences minimal lag.

```mermaid
flowchart TD
  OrderRequest[Order.Shipment.Requested] --> Validate[Validate order & idempotency]
  Validate --> Reserve[Confirm stock & routing]
  Reserve --> Persist[Persist shipment + outbox]
  Persist --> CacheUpdate[Update Redis projection]
  Persist --> Publish[Dispatch Fulfillment.Shipment.Created]
  Publish --> Downstream[Sales / Notification / Analytics]
```

#### 8.2.2 Integration During Shipment Exception Processing

Carrier anomalies raise domain exceptions that cascade to Support and Notification, while Sales adjusts order state. Compensation and reshipment flows leverage saga coordination.

```mermaid
flowchart TD
  CarrierWebhook[Carrier exception webhook] --> Consumer[ExceptionDomainService]
  Consumer --> Classify[Classify & map exception]
  Classify --> PersistException[Append shipment event]
  PersistException --> Compensation[Calculate compensation]
  Compensation --> SupportCmd[Raise Support case]
  PersistException --> PublishException[Emit Fulfillment.Shipment.ExceptionRaised]
  PublishException --> NotificationSvc
  PublishException --> SalesSvc
  SupportCmd --> SupportSvc
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Outbox dispatcher preserves FIFO ordering per shipment by publishing events in occurred_at order.
- Event consumers use ULID monotonicity to detect gaps and request replay when timestamps regress.
- Carrier webhook deduplication relies on tracking-number idempotency keys stored in Redis.
- Saga orchestrator maintains per-order state machines to prevent concurrent conflicting transitions.

#### 8.3.2 Cache Consistency Management

Redis projections mirror shipment milestones for the storefront. Cache entries use ULID-based version tags; listeners invalidate projections when newer events arrive. Locker availability caches automatically expire after 5 minutes or when pickup schedules change.

```mermaid
flowchart TD
  Event[Fulfillment event] --> CheckVersion[Compare cache version]
  CheckVersion -->|Newer| Refresh[Refresh projection from PostgreSQL]
  CheckVersion -->|Older| Skip[No action]
  Refresh --> UpdateRedis[Write new projection]
  UpdateRedis --> NotifyBFF[Publish cache version to BFF]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `shipmentStatus` | On every status-changing event | Compare ULID timestamp to cached version |
| `promisedDelivery` | On create, reschedule, carrier delay | Validate ETA drift < SLA threshold before overwrite |
| `pickupCapacity` | On locker reservation or release | Recompute capacity, enforce non-negative slots |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

Delivery distinguishes transient partner failures from systemic issues. Transient errors enter retry queues with exponential backoff and jitter, while systemic failures trigger feature flag fallbacks and alerts. Dead-letter queues capture unrecoverable events, and compensation sagas reverse actions when shipments cannot proceed.

- Use Resilience4j retries (3 attempts) for carrier timeouts with jittered backoff (100ms, 300ms, 700ms).
- Open circuit breaker when failure rate >10% within 60s; route shipments to alternate carrier or manual queue.
- Publish `Fulfillment.Shipment.ExceptionRaised` for severe errors so Support engages quickly.
- Record audit logs with hashed user identifiers to meet compliance requirements.

#### 8.4.2 Data Repair / Recovery Functions

Operations can replay outbox messages, rebuild projections, or trigger manual shipment reconciliation when discrepancies arise. Repair utilities run with elevated scopes and produce immutable audit entries.

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(batchId)` | Re-publish stuck Fulfillment events | CLI backed by secured Spring Shell, requires dual approval |
| `reconcileShipment(shipmentId)` | Re-sync shipment state with carrier | Admin API call guarded by feature flag |
| `rebuildProjection(orderId)` | Refresh Redis and search projections | Async job triggered via Ops console |

```mermaid
flowchart TD
  DetectIssue[Detection via alert] --> Assess[Assess impact]
  Assess --> ChooseRepair[Select repair function]
  ChooseRepair --> Execute[Execute with dual approval]
  Execute --> Verify[Verify outcome]
  Verify --> Close[Close incident & document runbook]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 New Setup of Delivery Network Onboarding

Delivery must support onboarding of new carriers or store pickup nodes ahead of peak season. The workflow ensures credentials, routing rules, and capacity data flow safely into production without downtime.

#### 9.1.1 Initial Carrier Setup

```mermaid
flowchart TD
  Plan[Plan carrier onboarding] --> Provision[Provision API credentials in Key Vault]
  Provision --> Configure[Configure carrier profile & routing weights]
  Configure --> Test[Run sandbox label tests]
  Test --> EnableFlag[Enable FEAT_FULFILL_ALT_CARRIER]
  EnableFlag --> Monitor[Monitor metrics & adjust weights]
```

1. Architecture team provisions carrier credentials into Key Vault with managed identity access.
2. Routing service updates carrier scoring rules via admin UI, persisting to configuration store.
3. Sandbox shipments validate label booking, tracking webhooks, and billing reconciliation.
4. Feature flag enables limited rollout (1% → 10% → 50% → 100%) with latency/error guardrails.
5. Operations monitors dashboards (`fulfillment.carrier.latency.p95`) and adjusts weights accordingly.

#### 9.1.2 Adding Pickup Capacity to Existing Store

```mermaid
flowchart TD
  AssessDemand[Assess demand spike] --> ScheduleInstall[Schedule locker installation]
  ScheduleInstall --> Integrate[Integrate locker API credentials]
  Integrate --> Verify[Verify check-in flow]
  Verify --> PublishSlots[Publish new pickup slots]
  PublishSlots --> NotifyCustomers[Notify eligible customers]
```

1. Analytics flags capacity shortages; operations schedules new locker hardware.
2. Locker provider credentials stored in Key Vault; integration adapter configured with new endpoint.
3. QA runs check-in and release flows in staging to validate QR code handling.
4. Pickup slots published through `PickupWindowRepository`, synced to Redis and Notification templates.
5. Customers in affected region receive upgrade notifications via targeted campaigns.

### 9.2 Peak Season Wave Picking Operation

During peak season, wave picking ensures shipments leave warehouses within SLA despite high volume. Delivery coordinates picking waves, carrier pickups, and Notification updates.

#### 9.2.1 Wave Picking and Dispatch Scenario

```mermaid
flowchart TD
  StartWave[Start wave schedule] --> FetchShipments[Fetch shipments due]
  FetchShipments --> NotifyWarehouse[Send pick list to WMS]
  NotifyWarehouse --> TrackProgress[Track pick confirmations]
  TrackProgress --> BookCarrier[Book carrier pickups]
  BookCarrier --> Finalize[Finalize dispatch & publish events]
```

1. Wave scheduler selects shipments with promised delivery inside next 12 hours.
2. Shipment list transmitted to WMS through secure API, referencing reservation ids.
3. Warehouse scan events stream back via carrier booking adapter, updating `Fulfillment.Shipment.Picked` events.
4. Carrier pickups booked with aggregated manifest to reduce API chatter and ensure truck capacity.
5. Notifications fire to customers with updated ETAs and tracking information.

### 9.5 Integration with Support Escalation Workflows

Delivery and Support coordinate to resolve delayed or damaged shipments. Automated exception detection opens support cases with relevant context.

#### 9.5.1 Damaged Shipment Resolution

```mermaid
flowchart TD
  DetectDamage[Carrier damage report] --> Classify[Classify exception]
  Classify --> OpenCase[Open Support case]
  OpenCase --> NotifyCustomer[Trigger apology notification]
  OpenCase --> ArrangeReship[Arrange reshipment workflow]
  ArrangeReship --> PublishEvents[Emit compensation & reship events]
```

1. Carrier webhook reports damage; exception domain service classifies severity.
2. Support case opened with shipment timeline, photos, and compensation suggestion.
3. Notification service sends apology and instructions to customer.
4. Delivery orchestrates reshipment or refund path using Sales saga interface.
5. Analytics records incident for KPI monitoring.

### 9.x Summary

Delivery’s operational scenarios emphasize resilient onboarding, peak-volume execution, and tight coordination with Support. Feature flags, telemetry, and repair utilities provide guardrails so new carriers, locker nodes, and exception flows can evolve without jeopardizing SLOs.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Shipment creation, label booking, and pickup rescheduling can occur simultaneously across channels. Delivery employs optimistic locking on aggregates, synchronized Redis operations for capacity counters, and queue-based retries for carrier calls. Virtual threads keep threads lightweight while isolating carrier adapters in bulkhead pools, preventing cascading slowdowns when APIs degrade.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Delivery Service | Shipment ledger, routing, pickup availability | Optimistic locking with version column, Redis atomic counters |
| Sales Management | Order state machine, saga initiation | Publishes shipment requests, reacts to fulfillment events |
| Inventory Management | Reservation lifecycle | Confirms allocations before Delivery releases shipment |
| Notification Service | Customer messaging | Consumes fulfillment events, applies retry policies |

#### 10.1.2 Concurrency Control Implementation Approach

Carrier bookings execute within dedicated executor pools capped per carrier to avoid hitting rate limits. Redis scripted operations (`EVALSHA`) atomically adjust pickup capacity. Idempotency keys ensure duplicate `POST /shipments` requests reuse existing aggregates.

```mermaid
flowchart TD
  ReceiveRequest[Receive command] --> CheckIdempotency[Check Redis idempotency key]
  CheckIdempotency -->|Duplicate| ReturnExisting[Return existing shipment]
  CheckIdempotency -->|New| LoadAggregate[Load shipment aggregate]
  LoadAggregate --> ApplyCommand[Apply command]
  ApplyCommand --> Persist[Persist with optimistic lock]
  Persist --> Publish[Enqueue outbox]
```

#### 10.1.3 Database-Level Control

Row-level locks prevent concurrent updates on the same shipment, while selective `FOR UPDATE SKIP LOCKED` queries support dispatcher batching without blocking. Liquibase migrations add indexes supporting high-volume queries.

##### Table Design Extensions

Locker capacity management uses a junction table `pickup_location_capacity` with composite keys (`location_id`, `slot_start`) to enforce uniqueness and facilitate analytics.

```sql
CREATE TABLE pickup_location_capacity (
  location_id VARCHAR(36) NOT NULL,
  slot_start TIMESTAMPTZ NOT NULL,
  slot_end TIMESTAMPTZ NOT NULL,
  capacity INT NOT NULL,
  reserved INT NOT NULL DEFAULT 0,
  PRIMARY KEY (location_id, slot_start)
);
```

##### Atomic Update Query Patterns

Atomic updates ensure capacity never dips below zero during concurrent reschedules.

```sql
UPDATE pickup_location_capacity
SET reserved = reserved + :delta
WHERE location_id = :locationId
  AND slot_start = :slotStart
  AND reserved + :delta BETWEEN 0 AND capacity;
```

### 10.2 Implementation Class Extensions

#### 10.2.1 ShipmentApplicationService Extension

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `handleCreateShipment` | Creates shipment aggregate | `Shipment` | Optimistic locking, idempotency key guard |
| `handleGenerateLabel` | Books label with carrier | `CarrierBooking` | Bulkhead executor, retry with jitter |

#### 10.2.2 PickupApplicationService Extension

| Method | Description | Return Value | Concurrency Handling |
| --- | --- | --- | --- |
| `reservePickupWindow` | Reserves pickup slot | `PickupWindow` | Redis Lua script updates capacity atomically |
| `reschedulePickup` | Moves pickup slot | `PickupWindow` | Executes within transaction; compensation if conflict |

#### 10.2.3 Contention Handling Flow

```mermaid
flowchart TD
  DetectContention[Detect contention (optimistic lock failure)] --> RetryPolicy[Apply retry policy]
  RetryPolicy -->|Within limit| ReloadAggregate[Reload latest aggregate]
  ReloadAggregate --> Reapply[Reapply command]
  RetryPolicy -->|Exceeded| Escalate[Escalate conflict]
  Escalate --> Respond409[Return 409 Problem+JSON]
```

### 10.3 Error Handling Strategy

Conflict responses follow RFC7807 with traceable ids so clients can safely retry.

```json
{
  "type": "https://ski-shop.example.com/problems/shipment-conflict",
  "title": "Shipment update conflict",
  "status": 409,
  "detail": "Shipment was modified by another process. Reload and retry with the latest version.",
  "traceId": "00-f3b6c45b6d6d4b3f9e2d9fd42c730df2-4d2f6c8d5a3b9f7c-01"
}
```

### 10.4 Performance Optimization

#### 10.4.1 Distributed Lock Using Redis

Redis-based locks protect short-lived operations such as locker unlock sequences. Locks auto-expire within 5 seconds to avoid deadlocks, and operations log lock contention metrics for observability.

```mermaid
flowchart TD
  Acquire[Acquire redis lock] --> ExecuteTask[Execute critical section]
  ExecuteTask --> ReleaseLock[Release lock]
  Acquire -->|Fail| RetryLater[Queue retry]
```

#### 10.4.2 Queuing System

High-volume carrier calls run through asynchronous queues to smooth spikes. Background workers drain queues, obeying per-carrier rate limits and surfacing telemetry on backlog depth.

```mermaid
flowchart TD
  Command[Label command] --> Enqueue[Enqueue carrier task]
  Enqueue --> Worker[Carrier task worker]
  Worker --> ExecuteAPI[Execute carrier API]
  ExecuteAPI --> UpdateLedger[Update shipment ledger]
  UpdateLedger --> PublishEvent[Publish Fulfillment event]
```

## 11 Observability & Telemetry

### 11.1 Golden Signal Metrics

| Metric Name | Purpose | Type | Instrumentation | SLO / Threshold |
| --- | --- | --- | --- | --- |
| `fulfillment.shipment.create.latency.p95` | Measures latency between `POST /shipments` request receipt and persisted aggregate + outbox completion | Micrometer timer | Spring MVC filter + Micrometer timer exported via OpenTelemetry collector | p95 ≤ 1.2s for 5-minute windows; warn at 1.0s, alert at 1.2s |
| `fulfillment.carrier.api.failure_rate` | Tracks carrier adapter error ratio to detect degraded partners | Micrometer counter / rate | Resilience4j `CircuitBreaker` events bridged to Micrometer | Alert when failure rate ≥ 5% for 3 consecutive minutes |
| `fulfillment.outbox.dispatch.lag.p95` | Quantifies delay between shipment event creation and Service Bus publish | Distribution summary | Outbox dispatcher calculates `now - occurred_at` stamped in Micrometer | Alert if p95 ≥ 60s for 10 minutes |
| `fulfillment.pickup.capacity.utilization` | Shows locker / store pickup slot consumption and saturation pressure | Gauge | Redis projection exporter pushes utilization per location | Alert when sustained ≥ 95% for 15 minutes |
| `fulfillment.shipment.exception.rate` | Highlights exception volume to trigger proactive remediation | Rate | Domain event listener increments counter per exception type | Alert if rate ≥ 2% of shipments in 10-minute rolling window |

### 11.2 Logging & Tracing

- Emit one-line JSON logs containing `ts`, `level`, `service`, `traceId`, `spanId`, `shipmentId`, `orderIdHash`, `carrierCode`, and `message` fields; hash or ULID-mask any actor identifiers before logging.
- Sanitize payloads sent to carrier adapters; redact PII (names, phone numbers, addresses) before logging request/response bodies and tag sensitive fields with `classification:"PII"` for downstream filtering.
- Propagate W3C `traceparent` headers across REST, Service Bus, and webhook integrations to stitch full shipment timelines; include `correlation_id` from Sales Management in every published `Fulfillment.*` event envelope.
- Enable OpenTelemetry span events around carrier calls (`carrier.api.call`, `carrier.api.retry`) and queue processing (`outbox.dispatch`, `redis.projection.refresh`) so latency root causes are visible in Grafana Tempo / Azure Monitor.
- Sample rate: 100% for create/exception flows, 25% baseline for in-transit updates; downgrade to 10% only during peak if storage pressure occurs.

Example structured log (with hashes shortened for readability):

```json
{"ts":"2025-09-30T02:15:27.182Z","level":"INFO","service":"delivery-service","traceId":"f3b6c45b6d6d4b3f9e2d9fd42c730df2","spanId":"4d2f6c8d5a3b9f7c","shipmentId":"01J8NQ6Y7Z8WT4T03A0G2H8M1D","orderIdHash":"a3f1bc","carrierCode":"YMT","msg":"Carrier label confirmed","latencyMs":842}
```

### 11.3 Alerting & SLO Monitoring

| Signal | Detection Logic | Threshold | Alert Channel | Runbook |
| --- | --- | --- | --- | --- |
| Shipment create latency | Azure Monitor KQL on `fulfillment.shipment.create.latency.p95` | p95 > 1.2s for 2 consecutive 5-minute windows | PagerDuty (Delivery On-Call) | §14.1 |
| Carrier API failure rate | Resilience4j events aggregated via Micrometer | Failure rate ≥ 5% over 3 minutes | PagerDuty + Teams Logistics Channel | §14.1 |
| Outbox dispatch lag | `fulfillment.outbox.dispatch.lag.p95` | ≥ 60s for 10 minutes | PagerDuty | §14.2 |
| Shipment exception rate | `fulfillment.shipment.exception.rate` | ≥ 2% over 10 minutes | Teams Ops War Room | §14.1 & §14.3 |
| Pickup capacity utilization | Gauge per location | ≥ 95% for 15 minutes | Teams Retail Ops | §14.3 |

Sample Azure Monitor Kusto query for shipment latency dashboard:

```kusto
customMetrics
| where name == "fulfillment.shipment.create.latency.p95"
| summarize AvgLatencyMs = avg(value) by bin(timestamp, 5m), dimensions.OrderChannel
| order by timestamp desc
```

### 11.4 Synthetic Probes & Health Signals

- **Carrier label smoke test (5-minute cadence):** Publishes a synthetic shipment to a sandbox carrier endpoint, validates round-trip label generation within 2 seconds, and measures Resilience4j retry counts.
- **Service Bus contract probe (2-minute cadence):** Sends and consumes a signed `Fulfillment.Shipment.Created` health message in a dedicated diagnostics subscription, verifying envelope schema and signature headers.
- **Pickup check-in rehearsal (15-minute cadence per flagship store):** Exercises QR check-in API with masked test account to confirm Redis projection and locker adapter integration.
- **Outbox dispatcher heartbeat (every minute):** Ensures dispatcher thread is running and publishes `delivery.outbox.heartbeat` metric, alerting if missing for 3 consecutive intervals.

## 12 Security, Privacy & Compliance

### 12.1 Identity & Access Control

- All REST endpoints validate Azure Entra ID JWTs with `aud = delivery-api` and enforce scopes: `delivery.write` for command surfaces, `delivery.read` for projections, and `delivery.ops` for repair utilities.
- Internal service-to-service calls rely on managed identities with Azure AD application roles; granular RBAC ensures only Sales, Inventory, Notification, and Support services can invoke relevant adapters.
- Feature flag toggles and repair consoles require dual-approval workflow (`SAFE_FULFILL_ALT_CARRIER`, `SAFE_DELIVERY_REPAIR`) traced via audit events.
- Enforce optimistic concurrency with ETag + `If-Match` headers on mutable REST resources to prevent lost updates and support safe retries.

### 12.2 Data Protection & Privacy

- Customer-facing data (addresses, locker codes, phone numbers) are encrypted at rest using PostgreSQL column-level encryption keys sourced from Azure Key Vault; locker codes expire automatically within 24 hours.
- Logs and events replace PII with salted hashes (`SHA-256` + per-service salt) and store only minimal metadata such as `orderIdHash` and `shipmentId`.
- Carrier payloads transmitted over TLS 1.2+ with mutual authentication when providers support mTLS; fallback flows encapsulate secrets via managed identity tokens.
- Redis caches store only operational data (status, capacity) without PII; entries adopt 15-minute TTL and are purged upon shipment completion.

### 12.3 Compliance & Auditability

- Append-only `shipment_event` table records every status transition with actor hash, IP hash, and `trace_id` to satisfy PCI-DSS delivery evidence and SOC 2 audit trails.
- Transactional outbox includes immutable `signature` and `schema_version` fields, enabling downstream validation per enterprise architecture guidelines.
- Daily anonymization job masks aged shipment records (>18 months) after aggregating metrics for analytics, preserving legal retention policies.
- Audit events stream to the centralized Logging & Audit Service under `Audit.Shipment.EventLogged`, providing independent tamper detection.

### 12.4 Threat Detection & Response

- Correlate carrier callback anomalies (unexpected IP ranges, malformed signatures) via Azure Sentinel analytics rules; auto-quarantine offending IPs via Web Application Firewall.
- Monitor Redis command audit logs to detect privilege escalation attempts or suspicious key mutations; trigger `SAFE_DELIVERY_READ_ONLY_MODE` when anomaly score exceeds threshold.
- Implement fraud throttles: repeated locker check-in failures (>5 attempts within 10 minutes) trigger CAPTCHA + Support notification.
- Quarterly penetration tests validate API rate limiting, signature verification, and tamper-proof outbox handling.

## 13 Testing Strategy

### 13.1 Test Matrix

| Test Type | Scope & Scenarios | Tooling | Coverage Expectations | Risks Mitigated |
| --- | --- | --- | --- | --- |
| Unit | Domain logic for routing heuristics, exception classification, pickup capacity math | JUnit 5, AssertJ, Mockito | ≥ 80% statement coverage on `RoutingDomainService`, `ExceptionDomainService` | Regression in core domain rules |
| Component / Slice | REST controllers, repositories, Redis projection updates with embedded database | Spring Boot Test slices, Testcontainers (PostgreSQL, Redis) | CRUD + idempotency flows for `/shipments`, `/pickups` | Serialization, persistence drift, idempotency breakage |
| Contract (Async + REST) | Validate `Fulfillment.*` event schema and REST Problem+JSON responses | Spring Cloud Contract, Pact, JSON Schema validation | All public events and high-traffic REST endpoints | Backward compatibility, consumer breakage |
| Chaos / Resilience | Inject carrier latency, Service Bus delays, Redis failures | Toxiproxy, Chaos Mesh, Resilience4j fault injection | Monthly chaos day covering top 3 partners | Hidden coupling, retry storms, SLA breaches |
| Performance / Load | Wave picking throughput, label booking burst (1.5x peak), pickup check-in concurrency | k6, Gatling, Azure Load Testing | Meet p95 latency ≤ 1.2s for create API, dispatcher backlog < 30s | Capacity shortfall, saturation under peak |

### 13.2 CI Enforcement & Quality Gates

- GitHub Actions pipeline orchestrates unit → slice → contract tests, followed by Testcontainers-based integration suite before packaging images; failures block merges.
- OWASP Dependency Check, Trivy image scan, and SpotBugs execute on every PR; high severity CVEs (CVSS ≥ 7.0) fail the build unless `SECURITY_EXCEPTIONS.md` records approved mitigation.
- Async contract tests verify that new event fields are additive and optional; schema diff automation prevents removal of required properties.
- Smoke deployments in staging replay synthetic shipments and assert zero DLQ messages before progressive rollout proceeds.

## 14 Operational Runbooks

### 14.1 Carrier API Latency or Failure Spike

**Trigger:** `fulfillment.carrier.api.failure_rate` ≥ 5% or Resilience4j circuit breaker opens for a carrier adapter.

1. Check Grafana dashboard for affected carrier timelines (`carrier_code` dimension) and confirm retries / fallback usage.
2. Enable `SAFE_FULFILL_ALT_CARRIER` to divert new shipments to alternate carriers; cap experimental carriers at ≤25% until stabilized.
3. Inspect carrier status portal / trust center for outages; escalate via vendor contact if SLA breach imminent.
4. Increase Resilience4j backoff (e.g., 200ms, 500ms, 900ms) via dynamic configuration if partial recovery observed.
5. Communicate status in Logistics Teams channel; create incident ticket with trace links for audit.
6. After recovery, disable flag gradually (10% → 50% → 100%), monitor latency metric for 30 minutes, and capture post-mortem notes.

### 14.2 Outbox Dispatcher Backlog or DLQ Growth

**Trigger:** `fulfillment.outbox.dispatch.lag.p95` ≥ 60s or Service Bus DLQ for `Fulfillment` topic > 20 messages.

1. Verify dispatcher pods are healthy (`delivery-outbox` deployment) and check logs for lock contention or DB connectivity issues.
2. Run `replayOutbox(batchId)` via secured Spring Shell to process stuck messages; include trace IDs in ticket.
3. Inspect PostgreSQL for long-running transactions locking `outbox_message`; terminate rogue sessions after confirming impact with DBA.
4. Validate Service Bus health by consuming from diagnostics subscription; clear DLQ entries after root cause resolved, reprocessing via DLQ runbook.
5. If lag persists >15 minutes, scale dispatcher workers (HPA) and temporarily reduce event batch size to 50 to avoid lock waits.
6. Update incident record and confirm metrics return below warning thresholds for 30 minutes before closing.

### 14.3 Pickup Capacity Desynchronization

**Trigger:** `fulfillment.pickup.capacity.utilization` ≥ 95% sustained or Support escalations citing overbooked lockers.

1. Review Redis projection vs. PostgreSQL `pickup_window` table for affected location to detect divergence; execute `rebuildProjection(orderId)` if mismatch found.
2. If capacity legitimately saturated, coordinate with Retail Ops to extend hours or open overflow lockers; adjust capacity via admin workflow under dual approval.
3. Activate `SAFE_DELIVERY_READ_ONLY_MODE` for pickup mutations if data corruption suspected; restrict to read-only until corrections applied.
4. Send advisory via Notification service to impacted customers with updated pickup windows or alternative options.
5. Monitor utilization metric and Support ticket volume; disable read-only mode once metrics fall below 85% for 20 minutes.
6. Document remediation steps and file follow-up tasks for root cause (e.g., locker firmware update, capacity prediction tuning).

## 15 Summary

The Delivery Service delivers resilient shipment orchestration by combining CQRS, sagas, and robust integration adapters. It owns the shipment ledger, coordinates carriers and pickup nodes, and keeps downstream services synchronized via well-structured `Fulfillment.*` events. Resilience patterns, feature flags, and repair tooling guard the platform against partner instability while enabling rapid experimentation with new logistics capabilities.

## 16 References

### 16.1 Reference Links

| Link Name | URL | Description |
| --- | --- | --- |
| Azure Service Bus Messaging | [https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview](https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview) | Official guidance for managed messaging integration |
| Spring Boot Resilience4j | [https://docs.spring.io/spring-cloud-circuitbreaker/reference/html/resilience4j.html](https://docs.spring.io/spring-cloud-circuitbreaker/reference/html/resilience4j.html) | Resilience patterns for Spring microservices |
| Azure Key Vault Managed Identity | [https://learn.microsoft.com/azure/key-vault/general/authentication](https://learn.microsoft.com/azure/key-vault/general/authentication) | Secure secret access patterns |
| Azure Maps Routing | [https://learn.microsoft.com/azure/azure-maps/how-to-route](https://learn.microsoft.com/azure/azure-maps/how-to-route) | Routing and travel time calculation |
| Langchain4j Carrier Adapter Sample | [https://github.com/langchain4j/langchain4j-examples](https://github.com/langchain4j/langchain4j-examples) | Example patterns for external adapter orchestration |
| Azure App Configuration Feature Flags | [https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management](https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management) | Feature flag management best practices |
| OpenTelemetry Java Instrumentation | [https://github.com/open-telemetry/opentelemetry-java-instrumentation](https://github.com/open-telemetry/opentelemetry-java-instrumentation) | Tracing and metrics instrumentation |
| RFC 7807 Problem Details | [https://datatracker.ietf.org/doc/html/rfc7807](https://datatracker.ietf.org/doc/html/rfc7807) | Error response specification |
| ULID Specification | [https://github.com/ulid/spec](https://github.com/ulid/spec) | Monotonic identifier standard |
| Liquibase Best Practices | [https://docs.liquibase.com/best-practices/home.html](https://docs.liquibase.com/best-practices/home.html) | Schema migration guidelines |
| Azure Monitor Metrics | [https://learn.microsoft.com/azure/azure-monitor/essentials/metrics-overview](https://learn.microsoft.com/azure/azure-monitor/essentials/metrics-overview) | Metric collection and alerting |
| Redis Streams and Locks | [https://redis.io/docs/latest/develop/data-types/streams/](https://redis.io/docs/latest/develop/data-types/streams/) | Distributed locking and queuing techniques |
