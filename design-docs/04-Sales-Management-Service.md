# Sales Management Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Sales Management Service orchestrates the full order lifecycle for the Ski Shop E-commerce Platform.
It ingests checkout intents from the Payment Cart Service, validates inventory reservations, coordinates payment authorization, and manages split fulfillment across warehouses.
The service maintains aggregate order state, including multi-shipment progress, procurement backorders, and preorder commitments tied to seasonal releases.
It drives compensating actions via sagas, ensuring that payment captures, inventory confirmations, and delivery instructions stay consistent even under partial failures.
While pricing, inventory ownership, and payment gateway integrations remain delegated to their respective services, Sales acts as the authoritative ledger for customer orders, procurement requests, and shipment orchestration.

### 1.2 Architectural Principles

- Maintain bounded context ownership for orders by enforcing ULID-based aggregates and versioned state transitions.
- Employ CQRS to split high-volume read queries (order history, shipment tracking) from command workflows that mutate order state.
- Guarantee transactional consistency through outbox-driven event publication and saga orchestration across Payment, Inventory, and Delivery services.
- Embed resilience patterns—retry with jitter, circuit breakers, fallback to compensation—for external dependencies such as payment gateways and carrier integrations.
- Enforce privacy by masking customer PII within log statements, using hashed identifiers for audit trails.
- Leverage feature flags (`FEAT_ORDER_SPLIT_SHIP`, `SAFE_ORDER_FRAUD_CHECK`) to introduce advanced fulfillment rules safely.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Order orchestration leveraging virtual threads for saga steps |
| Framework | Spring Boot 3.5.6 | REST endpoints, transactional orchestration, configuration |
| Persistence | PostgreSQL 16 (sales schema) | Order aggregates, shipment segments, procurement tasks, outbox |
| Messaging | Azure Service Bus Premium | Publishes `Order.*` events, consumes cart, inventory, payment, delivery events |
| Cache | Redis 7.2 | Idempotency keys, short-lived order projections, fraud throttling |
| Saga/Workflow | Spring Statemachine + Temporal compatible adapter | Coordinates multi-step order workflows |
| Batch/Scheduling | Spring Batch + Quartz | Preorder release jobs, procurement escalations, order aging monitors |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Traces, order metrics, structured logs |
| Secrets | Azure Key Vault + Managed Identity | Stores payment token cues, integration credentials |
| Feature Flags | Azure App Configuration | Controls split shipment rollout, fraud gating, preorder release windows |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build pipeline, security scans, progressive delivery |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

Sales Management operates as the central saga orchestrator between cart checkout, payment authorization, inventory confirmation, and delivery initiation.
Checkout commands are processed synchronously to validate idempotency, while state changes emit domain events via the outbox for downstream consumers.
Inbound events from Payment, Inventory, Delivery, Support, and Analytics services update order aggregates asynchronously, allowing resilient compensation flows (e.g., payment reversal triggers inventory release).

```mermaid
graph TD
  Cart[Payment Cart Service] -->|Checkout Command| SalesAPI[Sales Command API]
  SalesAPI --> Orders[Order Aggregates]
  Orders --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> Inventory[Inventory Management]
  SB --> Payment[Payment Gateway Adapter]
  SB --> Delivery[Delivery Service]
  SB --> Analytics[Analytics Service]
  Payment -->|Payment Events| SalesConsumers[Sales Event Consumers]
  Inventory -->|Reservation Events| SalesConsumers
  Delivery -->|Shipment Events| SalesConsumers
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Sales Management Service | Order Ledger | Customer orders, line items, workflow state, payments, shipments | `order_header`, `order_line`, `order_payment`, `order_shipment`, `order_history` |
| Sales Management Service | Procurement Tasks | Purchase orders and vendor confirmations for backorder handling | `procurement_task`, `vendor_ack` |
| Sales Management Service | Outbox Log | Durable order events awaiting publish | `outbox_event` |
| Inventory Management Service | Reservation Ledger | Reservation state keyed by reservationId | `reservation` tables |
| Payment Cart Service | Cart Snapshot | Pre-checkout cart payloads | `cart`, `cart_line` |
| Delivery Service | Shipment Projection | Final mile tracking, labels | Delivery service schemas |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`, `customerId`, `lines[]`, `reservations[]`, `paymentIntentId`, `total`, `traceId` | Creates provisional order, validates idempotency, initiates saga |
| `Inventory.Stock.Reserved` | Inventory Management Service | `reservationId`, `orderId`, `ttl`, `reservedQty` | Updates line items to `RESERVED`, starts confirmation timer |
| `Inventory.Stock.ReservationExpired` | Inventory Management Service | `reservationId`, `reason` | Flags order line as `RESERVATION_FAILED`, triggers compensation |
| `Inventory.Stock.Confirmed` | Inventory Management Service | `reservationId`, `confirmedQty` | Marks line items as `ALLOCATED`, advances order state |
| `Inventory.Stock.Released` | Inventory Management Service | `reservationId`, `releasedQty`, `reason` | Adjusts order, triggers alternate sourcing or cancellation |
| `Payment.Payment.Authorized` | Payment Cart / Payment Service | `paymentIntentId`, `orderId`, `authorizedAmount`, `currency`, `expiresAt` | Transitions payment to `AUTHORIZED`, schedules capture |
| `Payment.Payment.Captured` | Payment Service | `paymentIntentId`, `capturedAmount`, `fees` | Marks payment as `CAPTURED`, unlocks shipment release |
| `Payment.Payment.Failed` | Payment Service | `paymentIntentId`, `reason` | Moves order to `PAYMENT_FAILED`, requests inventory release |
| `Fulfillment.Shipment.Created` | Delivery Service | `shipmentId`, `orderId`, `warehouseId`, `packages[]` | Updates shipment segments to `IN_PROGRESS` |
| `Fulfillment.Shipment.Delivered` | Delivery Service | `shipmentId`, `deliveryTimestamp`, `status` | Marks shipment as `DELIVERED`, updates order completion |
| `Return.RMA.Created` | Support Service | `rmaId`, `orderId`, `lineItems[]`, `reason` | Registers pending return, adjusts analytics, triggers hold |
| `Return.RMA.Closed` | Support Service | `rmaId`, `restockableQty`, `refundAmount` | Updates order history, triggers refunds workflow |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value`, `changedAt` | Reconfigures saga paths (e.g., split shipment) |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Order.Order.Created` | Topic `order.lifecycle.v1` | `orderId`, `customerId`, `status`, `paymentIntentId`, `reservationIds[]`, `total`, `traceId` | After order aggregate persisted |
| `Order.Order.PaymentPending` | Topic `order.lifecycle.v1` | `orderId`, `paymentIntentId`, `amountDue`, `expiresAt` | Awaiting authorization |
| `Order.Order.PaymentAuthorized` | Topic `order.lifecycle.v1` | `orderId`, `authorizedAmount`, `captureDeadline` | After payment success |
| `Order.Order.PaymentFailed` | Topic `order.lifecycle.v1` | `orderId`, `reason`, `failedAt` | On payment failure |
| `Order.Order.InventoryAllocated` | Topic `order.fulfillment.v1` | `orderId`, `reservationIds[]`, `warehouseAssignments` | After all reservations confirmed |
| `Order.Order.ShipmentPartiallyFulfilled` | Topic `order.fulfillment.v1` | `orderId`, `shipmentId`, `lineStatuses[]` | When first package ships |
| `Order.Order.Completed` | Topic `order.lifecycle.v1` | `orderId`, `completedAt`, `deliveredShipments[]` | After final delivery |
| `Order.Order.Canceled` | Topic `order.lifecycle.v1` | `orderId`, `canceledAt`, `reason`, `actorHash` | On user or system cancellation |
| `Order.Order.BackorderCreated` | Topic `order.procurement.v1` | `orderId`, `backorderLines[]`, `vendorId`, `expectedShipDate` | When procurement triggered |
| `Order.Order.PreorderReleased` | Topic `order.lifecycle.v1` | `orderId`, `releaseBatchId`, `shipWindow` | On preorder release job |
| `Order.Order.RefundInitiated` | Topic `order.billing.v1` | `orderId`, `refundId`, `amount`, `reason` | When return or cancellation refunds start |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

Command controllers and message consumers interact with application services that encapsulate saga orchestration and domain rules.
Domain services enforce order status transitions, split shipment eligibility, fraud gates, and procurement policies.
Repositories persist aggregates and histories using optimistic locking, while outbox publishers deliver events asynchronously.
Read-side projections expose order summaries optimized for customer or staff dashboards, backed by Redis and denormalized PostgreSQL views.

```mermaid
graph TD
  Controller[REST Controllers] --> AppServices[Application Services]
  SBConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> Repositories[Order Repositories]
  Repositories --> Postgres[(PostgreSQL)]
  DomainServices --> SagaEngine[Saga Coordinator]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> Publisher[Event Publisher]
  QueryAPI[Query Controllers] --> Projections[Read Projections]
  Projections --> Redis[(Redis Cache)]
```

### 3.2 Inter-Component Interaction

Sales receives checkout commands, validates inventory reservations with Inventory Management, requests payment authorization, and upon success, confirms reservations.
Delivery Service subscribes to allocation events to create shipments, while Support and Analytics listen for lifecycle updates.
Saga orchestration coordinates rollbacks—if payment capture fails, reservation release and refund flows trigger automatically.
Read APIs provide consolidated views for storefront order history and staff consoles, combining data from projections and other services’ summaries when needed.

```mermaid
graph TD
  Cart -->|Checkout| SalesREST[Sales REST]
  SalesREST --> Validate[Validate & Persist Order]
  Validate --> Reserve[Notify Inventory]
  Reserve --> PaymentReq[Request Payment]
  PaymentReq --> Await[Await Payment Event]
  Await --> Confirm[Confirm Reservations]
  Confirm --> Ship[Trigger Delivery]
  Ship --> Complete[Mark Order Completed]
  Complete --> EmitEvents[Publish Order Events]
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Order aggregates capture header, lines, payments, and shipments with state machines and audit histories.
Entities leverage ULIDs, version counters, and event collections to support outbox publishing and forensic analysis.

```mermaid
classDiagram
  class Order {
    +ULID id
    +ULID customerId
    +OrderStatus status
    +Money grandTotal
    +Money authorizedAmount
    +Money capturedAmount
    +ZonedDateTime createdAt
    +ZonedDateTime updatedAt
    +List<OrderLine> lines
    +List<OrderPayment> payments
    +List<OrderShipment> shipments
    +int version
  }
  class OrderLine {
    +ULID id
    +String sku
    +String reservationId
    +int quantity
    +OrderLineStatus status
    +Money unitPrice
    +Money discount
  }
  class OrderPayment {
    +ULID id
    +String paymentIntentId
    +PaymentStatus status
    +Money amount
    +ZonedDateTime authorizedAt
    +ZonedDateTime capturedAt
  }
  class OrderShipment {
    +ULID id
    +String shipmentId
    +ShipmentStatus status
    +String warehouseId
    +ZonedDateTime estimatedShipDate
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +ZonedDateTime occurredAt
    +OutboxStatus status
  }
  Order "1" -- "*" OrderLine : contains
  Order "1" -- "*" OrderPayment : includes
  Order "1" -- "*" OrderShipment : tracks
  Order "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 Service Classes

Domain services coordinate order validations, payment capture scheduling, split shipment logic, and procurement tasks.
They rely on ports for persistence, event publication, and integration clients.

```mermaid
classDiagram
  class OrderOrchestrationService {
    +createOrder(CreateOrderCommand) Order
    +handlePaymentAuthorized(PaymentAuthorizedEvent) Order
    +handleReservationExpired(ReservationExpiredEvent) Order
    +completeOrder(OrderId) Order
  }
  class PaymentCaptureService {
    +scheduleCapture(OrderPayment) void
    +captureNow(OrderPayment) CaptureResult
    +handleCaptureFailure(OrderPayment, FailureReason) void
  }
  class ShipmentPlanningService {
    +planShipments(Order) List<OrderShipment>
    +updateShipmentStatus(ShipmentEvent) void
    +splitShipmentIfNeeded(Order) void
  }
  class ProcurementService {
    +createProcurementTasks(Order) List<ProcurementTask>
    +acknowledgeVendorResponse(VendorAckEvent) void
  }
  OrderOrchestrationService --> OrderRepository
  OrderOrchestrationService --> ReservationGateway
  OrderOrchestrationService --> PaymentGateway
  PaymentCaptureService --> PaymentGateway
  ShipmentPlanningService --> DeliveryClient
  ProcurementService --> VendorClient
  OrderOrchestrationService --> DomainEventPublisher
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with Payment Cart and Inventory

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Sales as Sales Management Service
  participant Inventory as Inventory Service
  participant Payment as Payment Service

  Cart->>Sales: POST /api/v1/orders (checkout payload + Idempotency-Key)
  Sales->>Sales: Validate cart, create order aggregate
  Sales->>Inventory: Reserve stock via event/command
  Inventory-->>Sales: Inventory.Stock.Reserved
  Sales->>Payment: Initiate payment authorization
  Payment-->>Sales: Payment.Payment.Authorized
  Sales->>Inventory: Confirm reservations
  Inventory-->>Sales: Inventory.Stock.Confirmed
  Sales-->>Cart: Order confirmation with orderId
```

#### 4.2.2 Interaction Sequence with Delivery Service

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Delivery as Delivery Service
  participant Inventory as Inventory Service
  participant Notification as Notification Service

  Sales->>Delivery: Publish Order.Order.InventoryAllocated
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Sales->>Sales: Update shipment segment state
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Sales-->>Notification: Order.Order.ShipmentPartiallyFulfilled / Completed
  Sales->>Inventory: Request restock or release if delivery fails
```

## 5. ER Diagram Design

Order persistence uses normalized tables for headers, lines, payments, shipments, and procurement tasks, with history tables capturing state transitions.
Read projections derive from materialized views to support quick retrieval for customer portals and staff consoles.

### 5.1 Database Design

```mermaid
erDiagram
  ORDER_HEADER ||--o{ ORDER_LINE : contains
  ORDER_HEADER ||--o{ ORDER_PAYMENT : includes
  ORDER_HEADER ||--o{ ORDER_SHIPMENT : tracks
  ORDER_HEADER ||--o{ ORDER_HISTORY : logs
  ORDER_HEADER ||--o{ PROCUREMENT_TASK : triggers
  ORDER_SHIPMENT ||--o{ SHIPMENT_PACKAGE : details
  ORDER_HEADER ||--o{ OUTBOX_EVENT : emits
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `order_header` | `PK_order_header(id)` | Primary key |
| `order_header` | `UK_order_header_cart(cart_id)` | Prevent duplicate order per cart |
| `order_header` | `IDX_order_header_customer_status` on `(customer_id, status, created_at)` | Accelerate history queries |
| `order_line` | `IDX_order_line_order_id` | Fetch lines per order |
| `order_line` | `IDX_order_line_reservation` on `(reservation_id)` | Map to reservations quickly |
| `order_payment` | `UK_order_payment_intent(payment_intent_id)` | Ensure unique payment intent |
| `order_shipment` | `IDX_order_shipment_status` on `(order_id, status)` | Fast shipment tracking |
| `order_history` | `IDX_order_history_order` | Timeline reconstruction |
| `procurement_task` | `IDX_procurement_vendor_status` | Vendor SLA monitoring |
| `outbox_event` | `IDX_outbox_status_created` on `(status, created_at)` | Efficient dispatcher polling |

## 6. RESTful API Endpoint Design

### 6.1 Order Command API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders` | Create order from checkout payload | Body: checkout request (cartId, reservations, paymentIntent), headers: `Idempotency-Key` | 201 Created with order summary |
| POST | `/api/v1/orders/{orderId}/confirm-payment` | Confirm payment capture | Path: `orderId`, body: `paymentIntentId` | 202 Accepted |
| POST | `/api/v1/orders/{orderId}/cancel` | Cancel order prior to shipment | Path: `orderId`, body: `reason`, `actor` | 202 Accepted |
| POST | `/api/v1/orders/{orderId}/split-shipment` | Trigger manual split | Path: `orderId`, body: `lineAllocations[]` | 202 Accepted |

### 6.2 Order Query API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/orders/{orderId}` | Retrieve order detail | Path: `orderId` | 200 OK with full order DTO |
| GET | `/api/v1/orders` | List orders with filtering | Query: `customerId?`, `status?`, `createdFrom?`, `createdTo?`, `page`, `size` | 200 OK paginated response |
| GET | `/api/v1/orders/{orderId}/timeline` | Retrieve order history timeline | Path: `orderId` | 200 OK with events |
| GET | `/api/v1/orders/{orderId}/shipments` | List shipments for order | Path: `orderId` | 200 OK with shipment DTOs |

### 6.3 Procurement & Preorder API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders/{orderId}/procurement` | Initiate procurement for backorder | Path: `orderId`, body: `lines[]`, `vendorId` | 202 Accepted |
| GET | `/api/v1/procurement-tasks` | List procurement tasks | Query: `status?`, `vendorId?`, `dueBefore?` | 200 OK |
| POST | `/api/v1/preorders/release` | Release preorder batch | Body: `releaseBatchId`, `orderIds[]` | 202 Accepted |

### 6.4 Administrative API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders/{orderId}/manual-adjustment` | Adjust order totals for audit | Path: `orderId`, body: `adjustment` | 200 OK |
| GET | `/api/v1/orders/{orderId}/audit` | Export order audit trail | Path: `orderId`, query: `format=csv\|json` | 200 OK |
| GET | `/actuator/order-metrics` | Expose order metrics | None | 200 OK Prometheus |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 OrderCommandResource

Handles order creation, cancellation, and manual adjustments with strict RBAC (`sales.write`, `sales.admin`) and idempotency enforcement.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createOrder` | Creates order from checkout payload | `CreateOrderRequest`, `Idempotency-Key` | `ResponseEntity<OrderSummaryDto>` | Validates cart, delegates to orchestration service |
| `confirmPayment` | Confirms payment capture | `orderId`, `ConfirmPaymentRequest` | `ResponseEntity<Void>` | Schedules capture via PaymentCaptureService |
| `cancelOrder` | Cancels order | `orderId`, `CancelOrderRequest` | `ResponseEntity<Void>` | Performs state transition, triggers compensation |
| `splitShipment` | Splits order shipments | `orderId`, `SplitShipmentRequest` | `ResponseEntity<Void>` | Enables manual overrides under flag |

#### 7.1.2 OrderQueryResource

Exposes order history and shipment status views for storefront and staff consoles, leveraging cached projections.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getOrder` | Retrieves detailed order | `orderId` | `ResponseEntity<OrderDetailDto>` | Combines projection + live status from Delivery service |
| `listOrders` | Lists orders with filters | `OrderFilter` | `ResponseEntity<Page<OrderSummaryDto>>` | Uses read-side repository with pagination |
| `getOrderTimeline` | Returns history | `orderId` | `ResponseEntity<List<OrderEventDto>>` | Assembles from history table |
| `getShipments` | Lists shipments | `orderId` | `ResponseEntity<List<ShipmentDto>>` | Aggregates shipment data |

### 7.2 Application Service Classes

#### 7.2.1 OrderApplicationService

Coordinates primary order lifecycle events, bridging REST commands and domain policy enforcement.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `createOrder` | Creates order aggregate | `CreateOrderCommand` | `OrderResult` | Validates idempotency, persists order, kicks off saga |
| `handlePaymentAuthorized` | Updates payment state | `PaymentAuthorizedEvent` | `OrderResult` | Moves order to next state, schedules capture |
| `handleReservationExpired` | Handles expired reservation | `ReservationExpiredEvent` | `OrderResult` | Initiates compensation or alternate sourcing |
| `completeOrder` | Completes order | `OrderId` | `OrderResult` | Closes order, publishes completion event |

#### 7.2.2 ProcurementApplicationService

Manages procurement tasks for backorders and vendor interactions.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `initiateProcurement` | Creates procurement tasks | `InitiateProcurementCommand` | `List<ProcurementTask>` | Records vendor tasks, emits `Order.BackorderCreated` |
| `ackVendorResponse` | Handles vendor acknowledgment | `VendorAckEvent` | `ProcurementTask` | Updates status, escalates delays |
| `releasePreorderBatch` | Releases preorders | `ReleasePreorderCommand` | `List<Order>` | Updates orders, emits release events |

### 7.3 Domain Service Classes

#### 7.3.1 OrderDomainService

Encapsulates order status transitions, ensuring invariants across payment, reservation, and shipment states.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `applyCheckout` | Processes checkout command | `CheckoutPayload` | `Order` | Validates totals, fraud checks, constructs order |
| `applyPaymentTransition` | Updates payment state | `PaymentUpdate` | `Order` | Ensures state machine rules |
| `applyInventoryUpdate` | Applies reservation status change | `InventoryUpdate` | `Order` | Keeps line statuses, triggers backorder |
| `applyShipmentUpdate` | Updates shipment | `ShipmentUpdate` | `Order` | Validates completion |

#### 7.3.2 SagaCoordinatorDomainService

Handles saga orchestration, including compensation strategies and timeouts.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `startOrderSaga` | Initiates saga for order | `Order` | `void` | Creates state machine, schedules callbacks |
| `handleTimeout` | Handles step timeout | `SagaTimeout` | `void` | Invokes compensation, notifies services |
| `completeSaga` | Completes saga | `Order` | `void` | Marks saga success, persists outcome |

### 7.4 Repository Classes

#### 7.4.1 OrderRepository

Provides aggregate persistence with optimistic locking and projection support.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists order | `Order` | `Order` | Saves header, lines, payments in transaction |
| `findByIdForUpdate` | Locks order aggregate | `orderId` | `Optional<Order>` | Uses `SELECT FOR UPDATE` |
| `findByCartId` | Retrieves order by cart | `cartId` | `Optional<Order>` | Idempotency support |
| `findSummaryByFilters` | Query orders | `OrderFilter` | `Page<OrderSummaryProjection>` | Uses materialized view |

#### 7.4.2 ProcurementRepository

Manages procurement tasks and vendor acknowledgments.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists procurement task | `ProcurementTask` | `ProcurementTask` | Writes history row per change |
| `findPendingByVendor` | Query tasks | `vendorId` | `List<ProcurementTask>` | Supports vendor dashboards |
| `markAcknowledged` | Updates status | `taskId`, `VendorAck` | `ProcurementTask` | Ensures optimistic locking |

### 7.5 Event Processing Classes

#### 7.5.1 SalesEventConsumer

Processes incoming events from Inventory, Payment, Delivery, and Support services.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onCartCheckedOut` | Handles checkout event | `CartCheckedOutEvent` | `void` | Delegates to order creation |
| `onPaymentEvent` | Handles payment transitions | `PaymentEvent` | `void` | Updates payment state, triggers capture |
| `onInventoryEvent` | Handles reservation updates | `InventoryEvent` | `void` | Adjusts line statuses, compensates |
| `onShipmentEvent` | Handles delivery updates | `ShipmentEvent` | `void` | Updates shipments, completion checks |

#### 7.5.2 SalesEventPublisher

Manages outbox publishing with schema validation and trace propagation.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Publishes queued events | None | `void` | Reads outbox, signs payloads, pushes to Service Bus |
| `publishEvent` | Publishes single event | `OrderDomainEvent` | `void` | Serializes to JSON, includes envelope fields |
| `markPublished` | Marks outbox event | `eventId` | `void` | Updates status, persists retry metadata |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

Sales Management integrates with Payment Cart, Inventory, Payment, Delivery, Support, Analytics, User, and Notification services.
Synchronous calls remain limited to REST endpoints for order queries, while state transitions occur through Service Bus topics using versioned schemas.
Sagas coordinate across services, ensuring compensations (refunds, releases) on failure paths and propagating outbox events consecutively to maintain ordering per aggregate.

```mermaid
sequenceDiagram
  participant Cart
  participant Sales
  participant Inventory
  participant Payment
  participant Delivery
  participant Notification
  participant Analytics

  Cart->>Sales: Checkout payload
  Sales->>Inventory: Reserve request
  Inventory-->>Sales: Reservation result
  Sales->>Payment: Authorization request
  Payment-->>Sales: Payment authorized
  Sales->>Notification: Order.Order.PaymentAuthorized
  Sales->>Delivery: Order.Order.InventoryAllocated
  Delivery-->>Sales: Shipment updates
  Sales->>Analytics: Order lifecycle events
```

Principles of Integration:

1. Preserve idempotency via `Idempotency-Key` and ULID identifiers for every command.
2. Propagate correlation IDs (`traceparent`, `x-correlation-id`) and saga IDs for end-to-end observability.
3. Validate JSON payloads against AsyncAPI schemas before persisting or publishing events.
4. Prefer compensating events (refunds, releases) over distributed transactions across services.
5. Maintain consumer-driven contract tests to prevent schema drift and ensure backward compatibility.

### 8.2 Event Integration Flows

#### 8.2.1 Integration During Checkout & Fulfillment Processing

```mermaid
flowchart TD
  Start[Checkout Submission] --> CreateOrder[Sales creates order aggregate]
  CreateOrder --> ReserveStock[Inventory reserves stock]
  ReserveStock --> PaymentAuth[Payment authorization]
  PaymentAuth --> ConfirmInventory[Inventory confirmation]
  ConfirmInventory --> TriggerDelivery[Delivery shipment creation]
  TriggerDelivery --> Notify[Notification sends confirmation]
  Notify --> CompleteOrder[Order completes after delivery]
```

#### 8.2.2 Integration During Cancellation & Refund Processing

```mermaid
flowchart TD
  CancelRequest[Cancellation Requested] --> UpdateOrder[Order set to CANCELLATION_PENDING]
  UpdateOrder --> ReleaseInventory[Send Inventory.Stock.Released]
  ReleaseInventory --> PaymentRefund[Initiate refund via Payment service]
  PaymentRefund --> NotifyUser[Notification sends cancellation]
  NotifyUser --> CloseOrder[Order moves to CANCELED]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Outbox entries are appended in the same transaction as order state changes; dispatcher publishes sequentially per order ID.
- Service Bus partitioning uses `orderId` to preserve order of events for a given aggregate.
- Downstream consumers deduplicate using `eventId` and maintain last-processed version per order.

#### 8.3.2 Cache Consistency Management

Order projections cached in Redis use keys `order:summary:{orderId}` and `order:list:{customerId}:{page}`.
Caches update synchronously after state transitions and asynchronously via projection rebuild events to ensure eventual coherence.
Fallback to database occurs when cache misses or TTL expirations happen, minimizing stale data exposure.

```mermaid
flowchart TD
  Commit[Order State Commit] --> UpdateCache[Update Redis]
  UpdateCache --> PublishEvent[Publish Order Event]
  PublishEvent --> ProjectionConsumer[Projection Consumer]
  ProjectionConsumer --> Rebuild[Rebuild Materialized View]
  Rebuild --> Validate[Run consistency checks]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `status` | After each state transition | Compare projection with aggregate |
| `shipmentProgress` | After shipment events | Validate against Delivery API |
| `paymentStatus` | After payment events | Verify with Payment service response |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Retry transient failures (HTTP 5xx, Service Bus throttle) using exponential backoff and jitter, max three attempts before DLQ.
- Route unrecoverable business errors (invalid reservation, fraud flag) to `order.lifecycle.dlq` with problem+json payload for manual investigation.
- Emit structured logs and metrics (`order.saga.failure.count`, `order.payment.retry.count`) for observability and alerting.
- Trigger compensating flows automatically (inventory releases, refund requests) on saga failure.

Strategy Explanation:

- Align error taxonomy with platform RFC7807 definitions for consistent handling by consumers.
- Monitor DLQ size and raise alerts when backlog exceeds threshold (50 messages or 5 minutes age).
- Open circuit breakers when dependency failures exceed thresholds to prevent cascading outages.

#### 8.4.2 Data Repair / Recovery Functions

Operational tooling enables safe replay of outbox events, projection rebuilds, and saga restarts.

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(orderId, fromEventId)` | Replays order events | Admin CLI / Job |
| `rebuildOrderProjection(orderId)` | Reconstructs Redis/materialized view | Admin API with RBAC |
| `restartSaga(orderId)` | Restarts order saga from checkpoint | Admin API |
| `forceCompleteShipment(orderId, shipmentId)` | Resolves stuck shipments | Admin API / CLI |

```mermaid
flowchart TD
  Detect[Detect discrepancy] --> Identify[Identify affected order]
  Identify --> Choose{Remediation}
  Choose -- Outbox Gap --> ReplayOutbox[Replay Outbox]
  Choose -- Projection Drift --> RebuildProj[Rebuild Projection]
  Choose -- Saga Stalled --> RestartSaga[Restart Saga]
  ReplayOutbox --> Verify[Run checks]
  RebuildProj --> Verify
  RestartSaga --> Verify
  Verify --> Close[Close incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 Peak Season Preorder Release

Sales Management coordinates preorder releases for seasonal gear launches, ensuring inventory and payment captures schedule correctly.

#### 9.1.1 Preorder Batch Preparation

```mermaid
flowchart TD
  Load[Merchandising uploads preorder batch] --> Validate[Validate inventory commitments]
  Validate --> Schedule[Schedule release job]
  Schedule --> Notify[Notify customers via Notification service]
```

Detailed Steps:

1. Merchandising imports preorder batch metadata; Sales stores associated orders with `PREORDER_PENDING` status.
2. Inventory reserves future allocation windows and informs Sales via `Inventory.Stock.Reserved` events with future TTL.
3. Sales schedules release job using Quartz, referencing feature flag for phased rollout.
4. Notification service sends reminders and instructions to customers.

#### 9.1.2 Preorder Release Execution

```mermaid
flowchart TD
  ReleaseJob[Quartz release job fires] --> Capture[Request payment capture]
  Capture --> Confirm[Confirm inventory allocation]
  Confirm --> Ship[Trigger shipment creation]
  Ship --> Notify[Emit Order.Order.PreorderReleased]
```

Detailed Steps:

1. Scheduled job triggers `releasePreorderBatch`, moving orders to `PAYMENT_PENDING`.
2. Payment service captures authorized amounts; on success Sales marks orders `READY_TO_SHIP`.
3. Inventory confirms reservations and provides warehouse assignments.
4. Delivery service initiates fulfillment; Sales publishes `Order.Order.PreorderReleased` and `Order.Order.InventoryAllocated` events.

### 9.2 Partial Shipment & Backorder Handling

Supports partial shipments when inventory is limited, creating backorders and procurement tasks while keeping customers informed.

#### 9.2.1 Partial Shipment Flow

```mermaid
flowchart TD
  OrderCreated --> AllocationCheck{Inventory available?}
  AllocationCheck -- Partially --> PartialReserve[Reserve available items]
  PartialReserve --> CreateShipment[Create first shipment]
  PartialReserve --> CreateBackorder[Create procurement task]
  CreateBackorder --> VendorNotify[Notify vendor]
  VendorNotify --> AwaitAck[Await vendor acknowledgment]
  AwaitAck --> ReleaseShipment[Ship remaining items]
```

Detailed Steps:

1. Sales receives `Inventory.Stock.Reserved` with partial quantities.
2. Order lines with available inventory progress to shipment; remaining lines spawn `Order.Order.BackorderCreated` events.
3. Procurement service engages vendors, recording expected ship dates.
4. Upon vendor acknowledgment, Sales updates order lines and triggers subsequent shipments when stock arrives.

### 9.3 Integration with Payment & Support Services

Ensures synchronized refunds and return handling across Payment and Support services.

#### 9.3.1 Refund After Return Scenario

```mermaid
flowchart TD
  SupportReturn[Support approves RMA] --> SalesUpdate[Sales marks items RETURN_PENDING]
  SalesUpdate --> NotifyPayment[Emit Order.Order.RefundInitiated]
  NotifyPayment --> PaymentProcess[Payment service processes refund]
  PaymentProcess --> SalesComplete[Sales updates order status]
  SalesComplete --> NotifyCustomer[Notification sends refund confirmation]
```

Detailed Steps:

1. Support emits `Return.RMA.Closed` with restockable quantities.
2. Sales marks order lines as `RETURN_COMPLETED`, calculates refund amount, and emits `Order.Order.RefundInitiated`.
3. Payment service processes refund and emits `Payment.Payment.Refunded` (future event) consumed by Sales to finalize ledger.
4. Notification service informs customer, while Analytics updates refund metrics.

### 9.4 Summary

Sales Management orchestrates order creation, payment coordination, inventory allocation, shipment execution, procurement, and refunds.
Its event-driven workflows ensure downstream services stay synchronized, enabling resilient peak-season operations with clear auditability and compensating actions.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Command handlers use idempotency keys and pessimistic locking on order aggregates to prevent duplicate operations per cart or order.
Optimistic locking with version fields detects conflicting updates; retries with exponential backoff resolve transient conflicts.
Redis-based rate limiting throttles rapid repeated checkout attempts from a single account or IP, aiding fraud mitigation.
Saga steps execute on virtual threads for scalability, while long-running operations (e.g., procurement) persist checkpoints for recovery.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Sales Management | Order lifecycle, saga orchestration | Pessimistic/optimistic locking, idempotency keys |
| Inventory Management | Reservation state integrity | Locks stock rows, emits reservation events |
| Payment Service | Authorization/capture | Handles gateway retries, exposes events |
| Delivery Service | Shipment execution | Consumes order events, publishes shipment updates |
| Support Service | Returns, refunds | Emits RMA events, expects refund events |

#### 10.1.2 Concurrency Control Implementation Approach

Saga operations acquire locks on order aggregates before state transitions, with retries for `OptimisticLockingFailureException`.
Payment capture scheduling uses distributed locks in Redis to avoid duplicate captures across pods.
Cache updates use Lua scripts to atomically adjust projection counters based on order state.

```mermaid
flowchart TD
  Command[Incoming Command] --> Lock[Acquire order lock]
  Lock --> Mutate[Apply state change]
  Mutate --> Commit{Commit success?}
  Commit -- Yes --> UpdateCache[Refresh projections]
  UpdateCache --> Publish[Append outbox event]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> Lock
```

#### 10.1.3 Database-Level Control

Tables include `version` columns and triggers that append history rows capturing before/after hashes for audit.
Partial indexes support queries on active orders while keeping archive partitions for historical data.

##### Table Design Extensions

Use partitioning on `order_header` by `created_at` month to optimize archival and query performance.
Include JSONB `attributes` column for custom metadata (e.g., marketing campaign codes) with validation.

```sql
ALTER TABLE order_header
  PARTITION BY RANGE (created_at);

ALTER TABLE order_header
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb,
  ADD COLUMN customer_hash CHAR(64) NOT NULL;
```

##### Atomic Update Query Patterns

Atomic queries ensure consistent status transitions and prevent double captures.

```sql
UPDATE order_payment
   SET status = 'CAPTURED',
       captured_amount = :amount,
       captured_at = NOW(),
       version = version + 1
 WHERE order_id = :orderId
   AND payment_intent_id = :paymentIntentId
   AND status = 'AUTHORIZED';
```

## 11. Observability & Telemetry

### 11.1 Structured Logging & Tracing

- Emit single-line JSON logs (`ts`, `level`, `service`, `traceId`, `spanId`, `userHash`, `orderId`, `msg`, `residualRisk`) using Logback + logstash encoder.
- Hash `customerId` and `email` using dual-salted SHA-256 before logging to comply with PII masking policy.
- Propagate W3C Trace Context headers (`traceparent`, `tracestate`) and platform `x-correlation-id` through REST and Service Bus interactions; include saga ULID in MDC for stitching.
- For payment and checkout flows, enforce 100% trace sampling; fall back to 25% baseline for non-critical projections to manage storage cost.

### 11.2 Metrics & KPIs

Micrometer exposes the following domain metrics, scraped by Prometheus and surfaced in Grafana and Azure Monitor:

| Metric Name | Type | Purpose | Target / SLO | Notes |
| --- | --- | --- | --- | --- |
| `order.checkout.latency.p95` | Timer | Checkout end-to-end latency | < 1.2s | Segmented by channel, feature flag |
| `order.payment.authorization_failure_rate` | Gauge | Detect gateway issues | < 2% over 10m | Alert at >2%; auto circuit breaker |
| `order.saga.duration.p95` | Timer | Saga completion time | < 90s | Tag by saga type (standard, preorder) |
| `order.saga.failure.count` | Counter | Track compensations | 0 baseline | Alert threshold: 5 failures/5m |
| `order.inventory.reservation_lag.seconds` | Gauge | Detect inventory sync delays | < 5s | Derived from event timestamp delta |
| `order.notification.queue_depth` | Gauge | Monitor downstream backlog | < 50 messages | Pulled via Service Bus Management API |

Sample Azure Monitor query for latency regression triage:

```kusto
traces
| where cloud_RoleName == "sales-management-service"
| where customDimensions.metricName == "order.checkout.latency"
| summarize p95(duration) by bin(timestamp, 5m), customDimensions.channel
| order by timestamp desc
```

### 11.3 Dashboards & Alerts

- Grafana dashboard `sales-order-lifecycle` stitches timers, DLQ depth, and saga states; links to relevant runbooks.
- Azure Monitor alert rules:
  - `order.checkout.latency.p95` > 1.2s for 3 consecutive periods triggers SEV2.
  - `order.payment.authorization_failure_rate` > 2% for 10 minutes triggers SEV1 with payment gateway escalation runbook.
  - DLQ size (`order.lifecycle.dlq`) > 50 messages or age > 5 minutes triggers on-call rotation.
- Configure Alert annotations to include `dashboardUrl`, `runbookUrl`, and `traceId` sample for fast triage.

### 11.4 Data Quality & Analytics Alignment

- Analytics service consumes `Order.Order.*` events to compute conversion funnels; ensure schema registry remains backward compatible via AsyncAPI contract tests.
- Daily reconciliation job compares `order_header` aggregates with analytics warehouse; discrepancies >0.5% raise `order.analytics.reconciliation_gap` metric.
- Document dashboards and queries in `docs/observability/` with version tags for audit.

## 12. Security & Compliance Controls

### 12.1 Authentication & Authorization

- REST endpoints enforce Azure Entra ID JWT validation (`aud=api://sales`, `iss` per tenant); roles claim (`roles`) checked for `customer`, `staff`, `support`, `admin` scopes.
- Administrative APIs (projection rebuild, saga restart) require `staff`+`support` role combination and explicit `X-Admin-Reason` header logged for audit.
- Service Bus consumers authenticate via managed identity scoped to `order-*` topics; no shared secrets.

### 12.2 Data Protection & Privacy

- Customer identifiers stored as salted hash columns (`customer_hash`) and reversible surrogate keys for business reporting.
- Sensitive payment tokens never persisted; store opaque references to Payment service vault IDs.
- Encryption-at-rest via PostgreSQL TDE; in-flight TLS 1.2+ enforced for all service-to-service calls.
- Apply data classification tags: `order_header` = `SENSITIVE_ORDER`, `order_history` = `PII`, cached projections = `PII` with TTL ≤ 15 minutes.

### 12.3 Event Integrity & Secret Management

- Outgoing events signed with HMAC-SHA256; headers `X-Event-Key-Id` and `X-Event-Signature` included. Unknown key IDs are rejected with WARN log and metric increment (`order.event.signature.mismatch.count`).
- Signing keys rotated every 180 days; overlap window ensures dual signing and consumer verification.
- Secrets and certificates sourced from Azure Key Vault; rotation automation integrates with FluxCD to refresh deployments.

### 12.4 Audit Logging & Retention

- Each state transition appends to `order_history` with fields: `actor`, `action`, `resource_type`, `resource_id`, `before_hash`, `after_hash`, `trace_id`, `ip`.
- Audit records retained for 7 years; archived monthly partitions compressed and mirrored to Azure Blob with immutability policy.
- Support GDPR/CCPA deletion by anonymizing customer attributes, preserving aggregate sales statistics.

## 13. Testing & Quality Assurance Strategy

### 13.1 Test Coverage Matrix

| Test Type | Focus Area | Tooling | Risk Mitigated |
| --- | --- | --- | --- |
| Unit Tests | Domain services, saga transitions, projection mappers | JUnit 5, AssertJ, Mockito | Regression in business rules |
| Component Tests | REST controllers, message consumers with slices | Spring Boot Test, WebTestClient | Contract regression, validation gaps |
| Contract Tests | AsyncAPI schemas for `Order.*` events, REST Problem+JSON | Spring Cloud Contract, Pact | Schema drift, incompatible payloads |
| Integration Tests | PostgreSQL + Service Bus via Testcontainers | Testcontainers, Awaitility | Data consistency, outbox dispatch |
| Performance Tests | Checkout, saga throughput | k6 (checkout.js), Gatling | SLO adherence, resource saturation |
| Chaos / Resilience | Payment timeout, Service Bus delay | Toxiproxy, Chaos Mesh | Retry/circuit breaker efficacy |

### 13.2 Idempotency & Concurrency Validation

- Duplicate checkout submissions (`Idempotency-Key` reuse) verified via integration tests ensuring single order creation and consistent response payload hashes.
- Optimistic locking collision tests replay concurrent payment capture updates to assert `HTTP 409` Problem+JSON compliance and retry hints.
- Outbox replay tests confirm at-least-once delivery, dedupe handling, and absence of duplicate state mutations.

### 13.3 Release Quality Gates

- CI executes `./mvnw -q -pl :sales-management-service -am test` with code coverage threshold ≥ 85% on domain module.
- OpenAPI diff and AsyncAPI schema diff jobs run per PR; failures block merge until consumers acknowledge.
- OWASP Dependency Check and Snyk scans enforce vulnerability SLA (CVSS ≥7 resolved ≤72h) with `SECURITY_EXCEPTIONS.md` tracking.
- Pact broker verification required before production deploy; automated comment includes contract matrix.

### 13.4 Performance & Chaos Validation Cadence

- Monthly load test simulating 1.5× projected peak QPS, validating `order.checkout.latency.p95` and CPU saturation < 70%.
- Quarterly chaos drills inject 30% payment latency and Service Bus delays; results recorded in incident playbook with remediation backlog.

## 14. Operational Runbooks & Playbooks

### 14.1 Payment Gateway Degradation (SEV1)

1. Alert triggered (`order.payment.authorization_failure_rate` > 2%).
2. On-call reviews Grafana panel `payment-gateway-health` and correlating traces.
3. Enable `SAFE_ORDER_PAYMENT_PAUSE` feature flag to route checkouts into retry queue within 2 minutes.
4. Engage payment provider, capture incident reference, log in runbook.
5. Monitor DLQ to ensure compensations emitted for pending orders; initiate batch retry once gateway stabilized.
6. Post-incident, record residual risk and schedule regression test against sandbox.

### 14.2 Service Bus Backlog / DLQ Growth (SEV2)

1. Alert triggered by DLQ depth > 50 or message age > 5 minutes.
2. Inspect DLQ payloads via secure tooling; categorize as transient vs. schema errors.
3. If transient, scale out outbox dispatcher deployment (HPA) and replay messages using `replayOutbox` script.
4. For schema errors, toggle `SAFE_ORDER_EVENT_FALLBACK` feature to emit compatibility shim while root cause patched.
5. Annotate incident with related `traceId` samples and update analytics reconciliation job status.

### 14.3 Partial Shipment Stalled (SEV2)

1. Detection via `order.saga.duration.p95` breach and support escalation.
2. Use admin API `restartSaga(orderId)` to resume from last checkpoint; ensure inventory reservation still valid.
3. Trigger procurement escalation via `initiateProcurement` command if vendor acknowledgment overdue.
4. Communicate expected shipment ETA to customer support through Notification service templated message.

### 14.4 Feature Flag Rollout Safeguards

- Progressive rollout steps: 1% ➝ 10% ➝ 25% ➝ 50% ➝ 100%, gating on latency/error thresholds per Section 11.3.
- Each step logged with `flag rollout` audit entry and validated through synthetic transactions.
- Rollback path: disable flag (< 1 minute), replay affected sagas, and reconcile analytics metrics.
