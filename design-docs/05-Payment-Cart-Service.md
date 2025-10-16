# Payment Cart Service Detailed Design Specification

## 1. Service Overview

### 1.1 Purpose and Responsibility Scope

The Payment Cart Service manages shopping cart lifecycle, checkout orchestration, and multi-tender payment intents for the Ski Shop E-commerce Platform.
It tracks cart contents across sessions and devices, evaluates promotions, taxes, and loyalty point redemptions, and prepares payment authorizations with third-party gateways.
During checkout the service composes a consolidated order request, coordinates with Inventory reservations, and publishes the `Cart.Cart.CheckedOut` event that triggers Sales Management order creation.
It acts as the primary interface for capturing payment options, applying coupons, validating points balances, and calculating split payments, while deferring order state management to Sales Management and inventory ownership to the Inventory Service.

### 1.2 Architectural Principles

- Treat cart state as session-affinitized aggregates with ULID identifiers and enforce idempotent updates via `Idempotency-Key` headers.
- Apply CQRS to separate write-focused cart mutation flows from read-optimized projections used by storefront and mobile clients.
- Employ transactional outbox for all published `Cart.*` and `Payment.*` events to maintain reliable downstream propagation.
- Integrate resiliency patterns for payment gateway calls, including retries with jitter, circuit breakers, and compensating cancellation logic.
- Enforce privacy and PCI boundary rules by storing only vaulted payment tokens and masking any PAN substitutes in logs and events.
- Control experimental multi-tender or BNPL features behind feature flags (`FEAT_CART_MULTI_TENDER`, `SAFE_CART_FRAUD_SCORE_CHECKOUT`) with progressive rollout telemetry.

### 1.3 Technology Stack

| Technology Item | Selected Technology | Usage |
| --- | --- | --- |
| Language & Runtime | Java 21 (LTS) | Cart aggregation, payment orchestration leveraging virtual threads |
| Framework | Spring Boot 3.5.6 | REST controllers, configuration, resilience policies |
| Persistence | PostgreSQL 16 (cart schema) | Cart aggregates, payment intents, coupon ledger, outbox |
| Cache | Redis 7.2 | Session carts, idempotency keys, temporary authorization holds |
| Messaging | Azure Service Bus Premium | Publishes `Cart.*`, `Payment.*` events, consumes flag and pricing events |
| Payment Gateway SDK | Stripe/Adyen Java SDK via abstraction | Handles authorization and capture orchestration |
| Feature Flags | Azure App Configuration | Governs multi-tender, fraud scoring, expedited checkout toggles |
| Secrets | Azure Key Vault + Managed Identity | Stores gateway credentials, HMAC keys, vault tokens |
| Observability | OpenTelemetry, Micrometer, Azure Monitor | Tracing, metrics, structured logging |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | Build, security scanning, deployments |

## 2. Event-Driven Architecture Design

### 2.1 Architecture Overview

The service persists cart mutations and checkout state in PostgreSQL while queuing domain events in an outbox table for reliable publication.
Upon checkout it orchestrates payment authorization and inventory reservation commands, emitting `Cart.Cart.CheckedOut` for Sales Management to consume and convert into orders.
Payment outcomes are published as `Payment.*` events enabling downstream services (Sales, Loyalty, Analytics) to react asynchronously.
Inbound events, such as flag updates, loyalty adjustments, and coupon revocations, update cached projections and cart totals without blocking user flows.

```mermaid
graph TD
  Storefront[Storefront / Mobile BFF] -->|Cart REST| CartAPI[Payment Cart REST]
  CartAPI --> CartDomain[Cart Aggregates]
  CartDomain --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  CartDomain --> Redis[(Redis Cache)]
  SB --> Sales[Sales Management Service]
  SB --> Inventory[Inventory Management Service]
  SB --> Payment[Payment Gateway Adapter]
  SB --> Loyalty[Loyalty Points Service]
  SB --> Coupon[Coupon Campaign Service]
  PaymentGateway[External Gateway] --> PaymentAdapter[Payment Adapter]
  PaymentAdapter --> CartDomain
```

### 2.2 Data Ownership & Segregation Design

| Service | Data Ownership | Responsibility Scope | Stored Data |
| --- | --- | --- | --- |
| Payment Cart Service | Cart Ledger | Active carts, line items, pricing breakdowns, tender selections | `cart`, `cart_line`, `cart_totals`, `cart_attribute` |
| Payment Cart Service | Payment Intent Ledger | Authorization attempts, multi-tender allocations, capture status | `payment_intent`, `payment_allocation`, `payment_audit` |
| Payment Cart Service | Coupon Usage Ledger | Applied coupons, usage counts, validation artifacts | `coupon_usage`, `coupon_audit` |
| Payment Cart Service | Outbox Log | Staged `Cart.*` and `Payment.*` events | `outbox_event` |
| Loyalty Points Service | Points Ledger | Points balance, redemption status | `points_ledger` (external) |
| Coupon Campaign Service | Coupon Master | Coupon definitions, rules | `coupon_rule` (external) |
| Inventory Management Service | Reservation Ledger | Reservation TTL, stock status | `reservation` tables (external) |
| Sales Management Service | Order Ledger | Authoritative orders post-checkout | `order_header` (external) |

### 2.3 Event Design

#### 2.3.1 Consumed Events (Incoming Events)

| Event Name | Source | Payload Summary | Processing Logic |
| --- | --- | --- | --- |
| `Inventory.Stock.ReservationExpired` | Inventory Management Service | `reservationId`, `cartId`, `reason`, `expireAt` | Notifies user session, removes pending checkout lock, recalculates availability |
| `Pricing.Coupon.Deactivated` | Coupon Campaign Service | `couponCode`, `reason`, `effectiveAt` | Removes coupon from affected carts, emits telemetry |
| `Loyalty.Points.Accrued` | Loyalty Points Service | `userId`, `points`, `source`, `orderId` | Updates projected balance for UI, refreshes cart spending limits |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value`, `changedAt` | Refreshes feature toggles, alters checkout workflows |
| `User.Profile.Updated` | User Management Service | `userId`, `preferredAddress`, `contactHash` | Refreshes cart checkout defaults, shipping estimation |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `cartId`, `reason`, `traceId` | Releases captured payment holds if necessary, clears cart associations |
| `Payment.Payment.Refunded` *(future)* | Payment Service | `paymentIntentId`, `amount`, `reason` | Updates payment ledger, reconciles multi-tender allocations |

#### 2.3.2 Published Events (Outgoing Events)

| Event Name | Destination | Payload Summary | Emission Timing |
| --- | --- | --- | --- |
| `Cart.Cart.Created` | Topic `cart.lifecycle.v1` | `cartId`, `userId`, `channel`, `createdAt` | On new cart creation |
| `Cart.Cart.Updated` | Topic `cart.lifecycle.v1` | `cartId`, `lineChanges[]`, `totals`, `version` | After cart mutation |
| `Cart.Cart.CheckedOut` | Topic `order.checkout.v1` | `cartId`, `checkoutToken`, `lines[]`, `paymentIntentId`, `pointsUsed`, `coupons[]`, `traceId` | Upon successful checkout orchestration |
| `Payment.Payment.Authorized` | Topic `payment.lifecycle.v1` | `paymentIntentId`, `cartId`, `authorizedAmount`, `currency`, `expiresAt` | When gateway authorization succeeds |
| `Payment.Payment.AuthorizationFailed` | Topic `payment.lifecycle.v1` | `paymentIntentId`, `cartId`, `reason`, `errorCode` | On authorization failure |
| `Payment.Payment.CaptureRequested` | Topic `payment.lifecycle.v1` | `paymentIntentId`, `orderId`, `captureAmount`, `splitAllocations[]` | After Sales requests capture |
| `Payment.Payment.CaptureFailed` | Topic `payment.lifecycle.v1` | `paymentIntentId`, `orderId`, `reason` | If capture attempt fails |
| `Payment.Payment.Canceled` | Topic `payment.lifecycle.v1` | `paymentIntentId`, `cartId`, `canceledAt`, `reason` | When authorization is voided |
| `Cart.Cart.Abandoned` | Topic `cart.behavior.v1` | `cartId`, `userId`, `lastUpdatedAt`, `items[]` | When abandonment job runs |
| `Cart.Cart.CouponRejected` | Topic `cart.lifecycle.v1` | `cartId`, `couponCode`, `reason` | When coupon fails validation |

## 3. Overall Architecture Design

### 3.1 Layered Architecture

REST controllers and async consumers delegate to application services that orchestrate cart mutations, pricing evaluations, and payment interactions.
Domain services encapsulate pricing rules, coupon validation, loyalty redemption, and fraud checks under feature flag control.
Repositories persist aggregates and emit domain events into the outbox within the same transaction, while query handlers serve denormalized cart projections from Redis and materialized views.

```mermaid
graph TD
  Controllers[REST Controllers] --> AppServices[Application Services]
  EventConsumers[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> Repositories[Repositories]
  Repositories --> Postgres[(PostgreSQL)]
  DomainServices --> PaymentClient[Payment Gateway Client]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> EventPublisher[Event Publisher]
  QueryControllers[Query Controllers] --> ReadModels[Read Projections]
  ReadModels --> Redis[(Redis Cache)]
```

### 3.2 Inter-Component Interaction

Cart write operations invoke pricing calculators, coupon services, and loyalty services via synchronous adapters or cached projections to update totals.
Checkout flows orchestrate payment authorization, request inventory reservations, and publish checkout events for Sales to consume.
Query endpoints focus on cached projections to deliver snappy UI experiences while synchronizing with authoritative aggregates as needed.

```mermaid
graph TD
  Client -->|Add Item| CartWriteAPI
  CartWriteAPI --> PricingCalc[Pricing Calculator]
  CartWriteAPI --> CouponAdapter[Coupon Validation]
  CartWriteAPI --> LoyaltyAdapter[Loyalty Redemption]
  CartWriteAPI --> CartAggregate[Persist Cart]
  CartAggregate --> OutboxEvents
  Client -->|Get Cart| CartQueryAPI
  CartQueryAPI --> RedisCache[Cart Projection]
```

## 4. UML Diagram Design

### 4.1 Class Diagrams

#### 4.1.1 Entity Classes

Cart aggregates contain cart lines, applied coupons, points redeemers, payment intents, and tenant metadata.
Entities maintain change history for audit and event sourcing, capturing before/after hashes per mutation in the ledger.

```mermaid
classDiagram
  class Cart {
    +ULID id
    +ULID userId
    +Channel channel
    +CartStatus status
    +Money merchandiseTotal
    +Money discountTotal
    +Money taxTotal
    +Money payableTotal
    +List<CartLine> lines
    +List<CartCoupon> coupons
    +List<CartPayment> payments
    +int version
    +OffsetDateTime createdAt
    +OffsetDateTime updatedAt
  }
  class CartLine {
    +ULID id
    +String sku
    +int quantity
    +Money unitPrice
    +Money extendedPrice
    +String reservationId
    +Map<String,String> attributes
  }
  class CartCoupon {
    +ULID id
    +String couponCode
    +Money discountAmount
    +CouponStatus status
  }
  class CartPayment {
    +ULID id
    +String paymentIntentId
    +PaymentMethod method
    +Money amount
    +PaymentStatus status
    +OffsetDateTime authorizedAt
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  Cart "1" -- "*" CartLine : contains
  Cart "1" -- "*" CartCoupon : applies
  Cart "1" -- "*" CartPayment : allocates
  Cart "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 Service Classes

Service classes coordinate cart creation, mutation, checkout orchestration, payment lifecycle, and pricing recalculation.

```mermaid
classDiagram
  class CartCommandService {
    +createCart(CreateCartCommand) Cart
    +addItem(AddItemCommand) Cart
    +updateQuantity(UpdateQuantityCommand) Cart
    +applyCoupon(ApplyCouponCommand) Cart
    +removeItem(RemoveItemCommand) Cart
  }
  class CheckoutService {
    +initiateCheckout(CheckoutCommand) CheckoutResult
    +confirmInventory(InventoryResponseEvent) void
    +handleReservationExpired(ReservationExpiredEvent) void
    +finalizeCheckout(PaymentResult) void
  }
  class PaymentService {
    +authorizePayment(AuthorizePaymentCommand) PaymentResult
    +capturePayment(CapturePaymentCommand) PaymentResult
    +voidPayment(VoidPaymentCommand) void
    +handleGatewayWebhook(GatewayEvent) void
  }
  class PricingService {
    +recalculateTotals(Cart) CartTotals
    +applyPromotions(Cart, PromotionContext) Cart
  }
  CartCommandService --> CartRepository
  CheckoutService --> InventoryGateway
  CheckoutService --> SalesPublisher
  PaymentService --> PaymentGatewayClient
  PricingService --> PricingRuleEngine
```

### 4.2 Sequence Diagrams

#### 4.2.1 Interaction Sequence with Sales Management and Inventory

```mermaid
sequenceDiagram
  participant Client as Storefront
  participant CartSvc as Payment Cart Service
  participant Inventory as Inventory Service
  participant Sales as Sales Management Service

  Client->>CartSvc: POST /api/v1/carts/{cartId}/checkout
  CartSvc->>CartSvc: Validate cart, recalc totals, fraud screening
  CartSvc->>Inventory: Publish reservation request (Inventory.Stock.ReserveRequested)
  Inventory-->>CartSvc: Inventory.Stock.Reserved
  CartSvc->>CartSvc: Update cart status to CHECKOUT_PENDING
  CartSvc->>Sales: Publish Cart.Cart.CheckedOut
  Sales-->>CartSvc: Ack via async correlation (order created)
```

#### 4.2.2 Interaction Sequence with Payment Gateway and Loyalty Service

```mermaid
sequenceDiagram
  participant CartSvc as Payment Cart Service
  participant PaymentGW as Payment Gateway
  participant Loyalty as Loyalty Service

  CartSvc->>Loyalty: Redeem points (REST)
  Loyalty-->>CartSvc: Redemption confirmation
  CartSvc->>PaymentGW: Authorize payment
  PaymentGW-->>CartSvc: Authorization response
  CartSvc->>CartSvc: Emit Payment.Payment.Authorized, persist intent
  CartSvc->>Loyalty: Rollback redemption on failure (if needed)
```

## 5. ER Diagram Design

The schema separates cart aggregates, line items, coupons, payment intents, and audit tables, with materialized views supporting read projections.

### 5.1 Database Design

```mermaid
erDiagram
  CART ||--o{ CART_LINE : contains
  CART ||--o{ CART_COUPON : applies
  CART ||--o{ CART_PAYMENT : allocates
  CART ||--o{ CART_AUDIT : logs
  CART_PAYMENT ||--o{ PAYMENT_ALLOCATION : splits
  CART ||--o{ OUTBOX_EVENT : emits
```

### 5.2 Database Constraints & Index Design

| Table | Constraint / Index | Purpose |
| --- | --- | --- |
| `cart` | `PK_cart(id)` | Primary key |
| `cart` | `UK_cart_user_channel(user_id, channel)` | Prevent duplicate active carts per channel |
| `cart` | `IDX_cart_status_updated(status, updated_at)` | Abandonment detection |
| `cart_line` | `IDX_cart_line_cart(cart_id)` | Retrieve lines per cart |
| `cart_line` | `IDX_cart_line_sku(cart_id, sku)` | Update operations |
| `cart_coupon` | `IDX_cart_coupon_code(cart_id, coupon_code)` | Coupon validation |
| `cart_payment` | `UK_cart_payment_intent(payment_intent_id)` | Ensure unique payment intents |
| `payment_allocation` | `IDX_payment_allocation_payment(payment_intent_id)` | Multi-tender lookup |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | Dispatcher polling |
| `cart_audit` | `IDX_cart_audit_cart(cart_id)` | Audit timeline |

## 6. RESTful API Endpoint Design

### 6.1 Cart Command API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts` | Create new cart | Headers: `Idempotency-Key`, body: `channel`, `userId?` | 201 Created with cart summary |
| POST | `/api/v1/carts/{cartId}/items` | Add item to cart | Path: `cartId`, body: `sku`, `quantity`, `attributes?` | 200 OK updated cart |
| PATCH | `/api/v1/carts/{cartId}/items/{itemId}` | Update quantity or attributes | Path: `cartId`, `itemId`, body: `quantity?`, `attributes?` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/items/{itemId}` | Remove item | Path params | 204 No Content |
| POST | `/api/v1/carts/{cartId}/coupons` | Apply coupon | Path: `cartId`, body: `couponCode` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/coupons/{couponCode}` | Remove coupon | Path params | 204 No Content |
| POST | `/api/v1/carts/{cartId}/payments` | Add payment method allocation | Path: `cartId`, body: `method`, `amount`, `token` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/payments/{paymentId}` | Remove payment method | Path params | 204 No Content |
| POST | `/api/v1/carts/{cartId}/checkout` | Initiate checkout | Path: `cartId`, body: checkout payload | 202 Accepted with checkout token |

### 6.2 Cart Query API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/carts/{cartId}` | Retrieve cart | Path: `cartId`, query: `expand=lines,coupons,payments?` | 200 OK cart detail |
| GET | `/api/v1/carts` | List carts for user | Query: `userId`, `channel?`, `status?`, `page`, `size` | 200 OK paginated list |
| GET | `/api/v1/carts/{cartId}/totals` | Fetch pricing totals | Path: `cartId` | 200 OK totals DTO |
| GET | `/api/v1/carts/{cartId}/audit` | Retrieve cart audit history | Path: `cartId`, query: `format=csv\|json?` | 200 OK |

### 6.3 Payment Intent API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts/{cartId}/payments/{paymentId}/authorize` | Trigger manual authorization | Path params | 202 Accepted |
| POST | `/api/v1/payments/{paymentIntentId}/capture` | Request capture | Path: `paymentIntentId`, body: `amount?`, `orderId` | 202 Accepted |
| POST | `/api/v1/payments/{paymentIntentId}/void` | Void authorization | Path params | 202 Accepted |
| GET | `/api/v1/payments/{paymentIntentId}` | Retrieve payment status | Path params | 200 OK payment DTO |

### 6.4 Administrative & Operations API

| Method | Endpoint | Description | Parameters | Response |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts/{cartId}/force-expire` | Force cart expiration | Path params, body: `reason` | 202 Accepted |
| POST | `/api/v1/carts/{cartId}/resend-checkout` | Re-emits checkout event | Path params | 202 Accepted |
| POST | `/admin/v1/carts/rebuild-projection` | Rebuilds cart projection | Body: `cartId` | 202 Accepted |
| GET | `/actuator/cart-metrics` | Metrics endpoint | None | 200 OK Prometheus |

## 7. Implementation Class Design

### 7.1 REST Resource Classes

#### 7.1.1 CartCommandResource

Handles cart creation, item management, coupon application, payment allocation, and checkout initiation with RBAC roles (`customer`, `staff`, `support`) and idempotency enforcement.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `createCart` | Creates cart aggregate | `CreateCartRequest`, headers | `ResponseEntity<CartSummaryDto>` | Validates channel, enforces per-user limit, delegates to command service |
| `addItem` | Adds item to cart | `cartId`, `AddItemRequest` | `ResponseEntity<CartDetailDto>` | Validates inventory snapshot, recalculates totals |
| `applyCoupon` | Applies coupon | `cartId`, `ApplyCouponRequest` | `ResponseEntity<CartDetailDto>` | Calls coupon adapter, handles rejections |
| `checkout` | Initiates checkout | `cartId`, `CheckoutRequest` | `ResponseEntity<CheckoutResponseDto>` | Orchestrates payment, reservations, emits checkout event |

#### 7.1.2 CartQueryResource

Provides read endpoints for storefront and staff consoles, using cached projections and fallbacks to aggregate reconstruction when necessary.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `getCart` | Fetch cart details | `cartId`, `expand` | `ResponseEntity<CartDetailDto>` | Retrieves from Redis projection, fallback to repository |
| `listCarts` | List carts by filters | `userId`, `status`, `page`, `size` | `ResponseEntity<Page<CartSummaryDto>>` | Paginates materialized view |
| `getTotals` | Get pricing totals | `cartId` | `ResponseEntity<CartTotalsDto>` | Recalculates on demand with pricing engine |
| `getAuditTrail` | Retrieve audit history | `cartId`, `format` | `ResponseEntity<Resource>` | Streams from audit table |

### 7.2 Application Service Classes

#### 7.2.1 CartApplicationService

Coordinates cart command flows, ensuring idempotency, validation, pricing recalculation, and event emission.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `createCart` | Creates cart aggregate | `CreateCartCommand` | `CartResult` | Persists new cart, emits creation event |
| `mutateCart` | Applies mutation | `MutateCartCommand` | `CartResult` | Routes to specific handler, recalculates totals |
| `applyCoupon` | Applies coupon | `ApplyCouponCommand` | `CartResult` | Validates with coupon service, updates ledger |
| `removeCart` | Expires cart | `RemoveCartCommand` | `CartResult` | Marks cart expired, emits abandonment event |

#### 7.2.2 CheckoutOrchestrationService

Orchestrates the checkout workflow, coordinating payment authorization, loyalty redemption, and inventory reservation.

| Method | Description | Parameters | Return Value | Responsibility |
| --- | --- | --- | --- | --- |
| `initiateCheckout` | Starts checkout | `CheckoutCommand` | `CheckoutToken` | Validates readiness, triggers payment and reservations |
| `handleInventoryResponse` | Handles inventory events | `InventoryEvent` | `void` | Updates cart status, propagates to Sales |
| `handlePaymentResult` | Handles payment events | `PaymentEvent` | `void` | Finalizes checkout, publishes events |
| `recoverCheckout` | Recovers failed checkout | `CheckoutRecoveryCommand` | `void` | Replays saga, triggers compensations |

### 7.3 Domain Service Classes

#### 7.3.1 PricingDomainService

Encapsulates pricing and discount calculations, ensuring consistent tax and rounding rules aligned with pricing service contracts.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `calculateTotals` | Computes totals | `Cart`, `PricingContext` | `CartTotals` | Applies promotions, taxes, rounding rules |
| `validateCoupon` | Validates coupon | `Cart`, `CouponRule` | `CouponValidationResult` | Checks eligibility, stacking rules |
| `applyLoyalty` | Applies loyalty usage | `Cart`, `LoyaltyUsage` | `Cart` | Ensures point limits, updates balances |

#### 7.3.2 PaymentDomainService

Handles payment intent lifecycle, multi-tender allocation, and idempotent authorization/capture logic.

| Method | Description | Parameters | Return Value | Business Logic |
| --- | --- | --- | --- | --- |
| `authorize` | Authorizes payment | `PaymentIntent`, `PaymentCommand` | `PaymentResult` | Interacts with gateway, records hold |
| `capture` | Captures payment | `PaymentIntent`, `CaptureCommand` | `PaymentResult` | Ensures capture window, handles partial capture |
| `voidIntent` | Voids authorization | `PaymentIntent` | `void` | Cancels hold, emits cancellation event |
| `allocateSplit` | Allocates multi tender | `PaymentIntent`, `AllocationCommand` | `PaymentIntent` | Balances points, card, gift card allocations |

### 7.4 Repository Classes

#### 7.4.1 CartRepository

Provides persistence operations for cart aggregates with optimistic locking, partition awareness, and projection generation.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists cart aggregate | `Cart` | `Cart` | Writes lines, coupons, payments transactionally |
| `findByIdForUpdate` | Locks cart aggregate | `cartId` | `Optional<Cart>` | Uses `SELECT FOR UPDATE` |
| `findActiveByUserAndChannel` | Retrieves cart | `userId`, `channel` | `Optional<Cart>` | Enforces one active cart rule |
| `findSummaryByFilter` | Lists carts | `CartFilter` | `Page<CartSummaryProjection>` | Uses materialized view |

#### 7.4.2 PaymentIntentRepository

Manages payment intent persistence, ensuring consistent authorization state and multi-tender allocation.

| Method | Description | Parameters | Return Value | Data Access Notes |
| --- | --- | --- | --- | --- |
| `save` | Persists payment intent | `PaymentIntent` | `PaymentIntent` | Writes allocations, audit records |
| `findByPaymentIntentId` | Loads by gateway id | `paymentIntentId` | `Optional<PaymentIntent>` | Indexed lookup |
| `findByCartId` | Retrieves payment intents | `cartId` | `List<PaymentIntent>` | Supports reconciliation |
| `lockForCapture` | Locks intent for capture | `paymentIntentId` | `Optional<PaymentIntent>` | Prevents double capture |

### 7.5 Event Processing Classes

#### 7.5.1 CartEventConsumer

Processes inbound events from inventory, coupon, loyalty, and sales services to keep cart state consistent and trigger compensations.

| Method | Description | Parameters | Return Value | Event Handling |
| --- | --- | --- | --- | --- |
| `onInventoryExpired` | Handles reservation expiration | `InventoryExpiredEvent` | `void` | Updates cart status, notifies client |
| `onCouponDeactivated` | Handles coupon deactivation | `CouponEvent` | `void` | Removes coupon, recalculates totals |
| `onPointsAccrued` | Handles loyalty accrual | `PointsEvent` | `void` | Updates projected balance, UI refresh |
| `onOrderCanceled` | Handles downstream cancellation | `OrderCanceledEvent` | `void` | Releases payment, resets cart |

#### 7.5.2 PaymentEventPublisher

Publishes payment lifecycle events after ensuring schema compliance, signature headers, and trace propagation.

| Method | Description | Parameters | Return Value | Event Publication |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | Publishes queued payment events | None | `void` | Reads outbox, signs payload, sends to Service Bus |
| `publishAuthorization` | Publishes authorization event | `PaymentDomainEvent` | `void` | Serializes, attaches `traceId`, updates outbox |
| `markPublished` | Marks event as published | `eventId` | `void` | Updates status, increments retry count |

## 8. Integration Design with Other Microservices

### 8.1 Integration Architecture

The Payment Cart Service integrates synchronously with coupon, loyalty, and pricing engines, while communicating asynchronously with Sales, Inventory, Payment, and Analytics services via Service Bus topics.
Checkout orchestrations rely on sagas to coordinate payment authorizations and inventory reservations, ensuring compensating actions run when any step fails.
Contracts adhere to AsyncAPI schemas with consumer-driven tests to prevent regression across services.

```mermaid
sequenceDiagram
  participant Storefront
  participant CartSvc
  participant CouponSvc
  participant LoyaltySvc
  participant PaymentSvc
  participant SalesSvc

  Storefront->>CartSvc: Cart mutation
  CartSvc->>CouponSvc: Validate coupon (REST)
  CouponSvc-->>CartSvc: Validation result
  CartSvc->>LoyaltySvc: Redeem points (REST)
  LoyaltySvc-->>CartSvc: Redemption result
  CartSvc->>PaymentSvc: Authorize payment (REST/Webhook)
  PaymentSvc-->>CartSvc: Authorization event
  CartSvc->>SalesSvc: Publish Cart.Cart.CheckedOut (Service Bus)
```

Principles of Integration:

1. Propagate correlation IDs (`traceparent`, `x-correlation-id`) from client requests through all downstream events.
2. Maintain contract tests to assert event schema compatibility with Sales, Loyalty, and Payment services.
3. Enforce RBAC and token scopes for each synchronous integration, using managed identities where possible.
4. Prefer asynchronous compensations over synchronous distributed transactions, releasing resources via events.
5. Log minimal sensitive data, hash identifiers, and encrypt tokens at rest to satisfy PCI scope minimization.

### 8.2 Event Integration Flows

#### 8.2.1 Checkout Flow Integration

```mermaid
flowchart TD
  Start[Checkout Request] --> Validate[Validate cart + fraud check]
  Validate --> RedeemPoints[Redeem points]
  RedeemPoints --> AuthorizePayment[Authorize payment]
  AuthorizePayment --> ReserveInventory[Request inventory reservations]
  ReserveInventory --> EmitCheckout[Emit Cart.Cart.CheckedOut]
  EmitCheckout --> AwaitResponses[Await Sales acknowledgement via correlated event]
```

#### 8.2.2 Cancellation and Refund Flow

```mermaid
flowchart TD
  Cancel[Order cancellation event] --> VoidPayment[Void or refund payment]
  VoidPayment --> ReleasePoints[Release loyalty redemption]
  ReleasePoints --> UpdateCart[Update cart status]
  UpdateCart --> EmitEvents[Emit Payment.Payment.Canceled]
```

### 8.3 Data Consistency Assurance

#### 8.3.1 Event Ordering Guarantees

- Outbox entries are appended per cart aggregate, ensuring sequential publication per `cartId` and `paymentIntentId`.
- Service Bus sessions keyed by `cartId` preserve ordering for cart events consumed by Sales.
- Consumers deduplicate via `eventId` and track last processed version per aggregate to avoid replays.

#### 8.3.2 Cache Consistency Management

Redis caches store cart projections with keys `cart:detail:{cartId}` and `cart:list:{userId}:{channel}`.
Cache updates occur immediately after aggregate mutation and receive invalidation events to maintain coherence; TTL-based expiration and version stamping prevent stale data.
Fallback queries to PostgreSQL occur whenever the cache misses or detects version mismatch, ensuring strong consistency for checkout flows.

```mermaid
flowchart TD
  Commit[Cart Mutation Commit] --> UpdateCache[Update Redis Projection]
  UpdateCache --> PublishOutbox[Append Outbox Event]
  PublishOutbox --> ProjectionConsumer[Projection Rebuilder]
  ProjectionConsumer --> Verify[Validate projection state]
```

| Field | Update Timing | Consistency Check |
| --- | --- | --- |
| `payableTotal` | After pricing recalculation | Compare projection vs aggregate |
| `paymentStatus` | After payment event | Reconcile with PaymentIntent record |
| `couponStatus` | After coupon validation | Verify against coupon ledger |

### 8.4 Integration Error Handling

#### 8.4.1 Error Handling Strategy

- Retry transient payment gateway failures with exponential backoff (100ms, 300ms, 700ms) containing jitter; escalate to DLQ after three attempts.
- For loyalty redemption failures, rollback local state and emit `Cart.Cart.CouponRejected` or equivalent compensation events.
- Harden against coupon service outages by caching recent validation results with TTL and marking cart as `VALIDATION_PENDING` until retry succeeds.
- Security-sensitive failures (fraud scoring) default to denial, requiring manual override flagged to support staff.

Strategy Explanation:

- Aligns with platform-wide resilience policies ensuring downstream systems can detect failure states via metrics and DLQ messages.
- Ensures no double charges by voiding payment intents before retries exceed thresholds.
- Records detailed structured logs for auditing, excluding sensitive tokens per security guidelines.

#### 8.4.2 Data Repair / Recovery Functions

Operational tooling allows safe replay of events, projection rebuilds, and payment reconciliation through RBAC-guarded administrative endpoints.

| Function | Description | Execution Method |
| --- | --- | --- |
| `replayOutbox(cartId, fromEventId)` | Replays outbox events for a cart | Admin CLI / Job |
| `rebuildCartProjection(cartId)` | Reconstructs Redis projection | Admin API |
| `reconcilePayment(paymentIntentId)` | Re-fetches gateway state | Admin API |
| `restartCheckoutSaga(cartId)` | Restarts checkout saga | Admin API |

```mermaid
flowchart TD
  Detect[Detect inconsistency] --> Classify{Issue type}
  Classify -- Event gap --> Replay[Replay Outbox]
  Classify -- Projection drift --> Rebuild[Rebuild Projection]
  Classify -- Payment mismatch --> Reconcile[Reconcile Payment]
  Classify -- Saga stalled --> RestartSaga[Restart Saga]
  Replay --> Verify[Run validation]
  Rebuild --> Verify
  Reconcile --> Verify
  RestartSaga --> Verify
  Verify --> Close[Close incident]
```

## 9. Concrete Operational Integration Scenarios

### 9.1 Peak Season Express Checkout

During peak ski season the service enables express checkout combining saved carts, stored payment tokens, and predicted shipping preferences.

#### 9.1.1 Express Checkout Preparation

```mermaid
flowchart TD
  Load[User revisits site] --> FetchCart[Fetch saved cart]
  FetchCart --> Prefill[Prefill shipping + payment]
  Prefill --> FraudCheck[Run fraud/velocity checks]
  FraudCheck --> Ready[Display one-click checkout]
```

Detailed Steps:

1. Retrieve stored cart projections and cached payment tokens from Redis.
2. Apply latest pricing, taxes, and inventory availability via background job.
3. Run fraud scoring (external service) to determine express checkout eligibility.
4. Present one-click checkout backed by feature flag gating for targeted cohorts.

#### 9.1.2 Express Checkout Execution

```mermaid
flowchart TD
  OneClick[User taps one-click checkout] --> Authorize[Authorize payment]
  Authorize --> Reserve[Reserve inventory]
  Reserve --> EmitCheckout[Emit checkout event]
  EmitCheckout --> Notify[Notify user and Sales]
```

Detailed Steps:

1. Validate token freshness and re-authenticate if required.
2. Authorize payment immediately using stored token; on success, proceed to reservation.
3. Publish `Cart.Cart.CheckedOut` and `Payment.Payment.Authorized` together, enabling Sales to proceed.
4. Notify user via Notification Service, track metrics for conversion.

### 9.2 Abandoned Cart Recovery Campaign

Supports marketing campaigns to recover abandoned carts via Notification and Analytics services.

#### 9.2.1 Detection & Event Emission

```mermaid
flowchart TD
  Monitor[Abandonment job] --> Identify[Identify stale carts]
  Identify --> EmitEvent[Emit Cart.Cart.Abandoned]
  EmitEvent --> NotifySvc[Notification Service]
```

Detailed Steps:

1. Scheduled job scans `cart` table for carts inactive beyond threshold.
2. Marks cart status `ABANDONED`, emits `Cart.Cart.Abandoned` with context for personalization.
3. Notification Service triggers email or push reminders with dynamic incentives.
4. Analytics Service updates conversion funnel metrics.

### 9.3 Multi-Tender Payment with Loyalty Points and Gift Card

Handles complex payment allocations combining points, gift cards, and credit card authorization.

```mermaid
flowchart TD
  Start[Checkout Initiated] --> RedeemPoints[Redeem loyalty points]
  RedeemPoints --> ApplyGiftCard[Apply gift card]
  ApplyGiftCard --> AuthorizeCard[Authorize remaining balance]
  AuthorizeCard --> EmitEvents[Emit Payment events]
```

Detailed Steps:

1. Redeem loyalty points using Loyalty service, locking redemption entries.
2. Apply gift card via stored value provider, generating new allocation entry.
3. Authorize remaining balance using credit card via gateway.
4. Emit `Payment.Payment.Authorized` with allocation breakdown and update cart ledger.

### 9.x Summary

The Payment Cart Service underpins cart persistence, checkout orchestration, payment lifecycle, and customer engagement features.
Its event-driven design ensures consistent collaboration with Sales, Inventory, Loyalty, Coupon, and Notification services while maintaining resilience during peak traffic.

## 10. Concurrency Control & Contention Handling

### 10.1 Control Design for Concurrent Requests

Cart mutation endpoints enforce optimistic locking using aggregate version numbers and support automatic retries on `OptimisticLockingFailureException`.
Idempotency keys avoid duplicate checkout execution, while Redis-based distributed locks guard payment capture operations.
Background jobs process cart expirations and abandonment with partitioned scheduling to minimize contention.

#### 10.1.1 Responsibility Separation Principles

| Service | Responsibility Scope | Implementation Detail |
| --- | --- | --- |
| Payment Cart Service | Cart lifecycle and payment orchestration | Optimistic locking, idempotency ledger |
| Sales Management Service | Order lifecycle | Consumes checkout events, manages shipments |
| Inventory Management Service | Reservation lifecycle | Validates allocation, emits expiration events |
| Loyalty Points Service | Points ledger | Processes redemption, accrual |
| Coupon Campaign Service | Coupon validation | Enforces rules, usage limits |

#### 10.1.2 Concurrency Control Implementation Approach

Saga coordinator ensures only one checkout saga per cart executes at a time using Redis locks and transactionally persisted saga state.
Multi-node deployments rely on sticky sessions for read operations while write operations can route to any node thanks to optimistic locking.
Payment capture uses per-intent locks to prevent duplicate capture requests when Sales triggers partial shipments.

```mermaid
flowchart TD
  Request[Incoming Mutation] --> AcquireLock[Acquire cart lock (optimistic)]
  AcquireLock --> ApplyChange[Apply change]
  ApplyChange --> Commit{Commit successful?}
  Commit -- Yes --> PublishEvents[Append outbox events]
  PublishEvents --> UpdateCache[Update Redis projection]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> AcquireLock
```

#### 10.1.3 Database-Level Control

Cart and payment tables include `version` columns and triggers that append entries to `cart_audit` for every modification, storing salted hashes of sensitive fields.
Partitioning by `created_at` month improves vacuum efficiency and supports long-term archiving.

##### Table Design Extensions

```sql
ALTER TABLE cart
  PARTITION BY RANGE (created_at);

ALTER TABLE cart_payment
  ADD COLUMN fraud_score NUMERIC(5,2) DEFAULT 0 NOT NULL,
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb;
```

##### Atomic Update Query Patterns

```sql
UPDATE cart
   SET status = :newStatus,
       updated_at = NOW(),
       version = version + 1
 WHERE id = :cartId
   AND version = :expectedVersion;

UPDATE payment_intent
   SET status = 'CAPTURE_REQUESTED',
       capture_amount = :amount,
       updated_at = NOW(),
       version = version + 1
 WHERE payment_intent_id = :paymentIntentId
   AND status IN ('AUTHORIZED', 'PARTIALLY_CAPTURED');
```

## 11. Observability & Telemetry

### 11.1 Structured Logging & Tracing

- Emit single-line JSON logs (`ts`, `level`, `service`, `traceId`, `spanId`, `userHash`, `cartId`, `channel`, `msg`) via Logback + logstash encoder.
- Hash customer identifiers and payment tokens with dual-salted SHA-256 before logging; never log PAN or CVV substitutes.
- Propagate W3C Trace Context headers (`traceparent`, `tracestate`) and `x-correlation-id` through REST calls and Service Bus events; include checkout saga ULID in MDC for cross-service replay.
- Enforce 100% trace sampling for checkout and payment authorization endpoints; maintain 25% baseline sampling for mutation APIs to balance storage and diagnostics.

### 11.2 Metrics & KPIs

Micrometer exports domain metrics scraped by Prometheus and surfaced in Grafana and Azure Monitor dashboards:

| Metric Name | Type | Purpose | Target / SLO | Notes |
| --- | --- | --- | --- | --- |
| `cart.checkout.latency.p95` | Timer | Measure end-to-end checkout orchestration | < 1.0s | Segmented by channel and feature flag |
| `payment.authorization.success_rate` | Gauge | Detect gateway degradation | > 98% over 10m | Alert at < 98% |
| `cart.abandonment.rate` | Gauge | Track abandonment trends | < 35% daily | Derived from abandonment job |
| `cart.saga.failure.count` | Counter | Monitor checkout saga compensations | 0 baseline | Alert at 5 failures/5m |
| `payment.capture.retry.count` | Counter | Identify capture retry bursts | < 3 retries/hour | Tag by gateway |
| `cart.event.dispatch.lag.seconds` | Gauge | Track outbox-to-bus latency | < 5s | Measured per outbox event |

Sample Azure Monitor query to investigate latency regressions:

```kusto
traces
| where cloud_RoleName == "payment-cart-service"
| where customDimensions.metricName == "cart.checkout.latency"
| summarize p95(duration) by bin(timestamp, 5m), customDimensions.channel
| order by timestamp desc
```

### 11.3 Dashboards & Alerts

- Grafana dashboard `cart-checkout-health` visualizes checkout latency, authorization success, outbox lag, and DLQ depth; links to runbooks in Section 14.
- Azure Monitor alerts:
  - `cart.checkout.latency.p95` > 1.0s for 3 consecutive periods → SEV2 escalation.
  - `payment.authorization.success_rate` < 98% for 10 minutes → SEV1 engagement with payment gateway.
  - `order.checkout.dlq.size` (Service Bus) > 50 messages or age > 5 minutes → SEV2 queue remediation.
- Alert payloads include `dashboardUrl`, `runbookUrl`, `traceIdSample`, and `featureFlagState` to accelerate triage.

### 11.4 Data Quality & Analytics Alignment

- Analytics service consumes `Cart.*` and `Payment.*` events for funnel metrics; enforce AsyncAPI contract verification in CI to prevent schema drift.
- Nightly reconciliation job compares cart abandonment counts with analytics warehouse; discrepancies >0.5% increment `cart.analytics.reconciliation_gap` metric and open an operations ticket.
- Document visualization queries and ownership metadata in `docs/observability/` with semantic versioning.

## 12. Security & Compliance Controls

### 12.1 Authentication & Authorization

- REST APIs validate Azure Entra ID JWTs (`aud=api://payment-cart`, `iss` per tenant) and enforce RBAC claims for `customer`, `staff`, and `support` roles.
- Administrative endpoints (projection rebuild, saga restart) require `staff` + `support` roles and log `X-Admin-Reason` header for audit trails.
- Service-to-service calls leverage managed identities; gateway secrets retrieved on demand from Azure Key Vault.

### 12.2 Data Protection & PCI Scope Management

- Store only vaulted payment token references; never persist raw card data. Mask last four digits only when required for UX and store hashed surrogates in `cart_payment`.
- Encrypt sensitive columns (`payment_intent`, `cart_attribute`) using transparent encryption with rotating keys managed via Key Vault.
- Classify data: cart aggregates = `SENSITIVE_ORDER`, payment intents = `PAYMENT_SCOPE`, cached projections = `PII` with TTL ≤ 30 minutes.
- Enforce TLS 1.2+ for all external and internal integrations; enable mutual TLS with payment gateway where supported.

### 12.3 Event Integrity & Secret Rotation

- Sign outgoing events with HMAC-SHA256, attaching `X-Event-Key-Id` and `X-Event-Signature`; unknown key IDs trigger WARN logs and increment `cart.event.signature.mismatch.count`.
- Rotate signing keys every 180 days, supporting dual-sign windows to avoid consumer downtime; document rotation schedule in security calendar.
- Integrate FluxCD to restart pods automatically when Key Vault secrets rotate, ensuring refreshed credentials without manual intervention.

### 12.4 Audit Logging & Retention

- `cart_audit` table captures `actor`, `action`, `resource_id`, `before_hash`, `after_hash`, `trace_id`, and `ip`; retention = 7 years with monthly partition archival to immutable Azure Blob storage.
- GDPR/CCPA deletion flow anonymizes customer attributes while preserving aggregate financial metrics; event emitted to notify downstream projections.
- Fraud investigation tooling gains read-only access to audit partitions via RBAC; all access logged and reviewed quarterly.

## 13. Testing & Quality Assurance Strategy

### 13.1 Test Coverage Matrix

| Test Type | Focus Area | Tooling | Risk Mitigated |
| --- | --- | --- | --- |
| Unit Tests | Pricing, coupon, loyalty, payment domain logic | JUnit 5, AssertJ, Mockito | Regression in business rules |
| Component Tests | REST controllers, message consumers | Spring Boot Test, WebTestClient, Testcontainers (Redis) | Contract drift, validation gaps |
| Contract Tests | AsyncAPI schemas for `Cart.*`/`Payment.*`, REST Problem+JSON | Spring Cloud Contract, Pact | Schema incompatibility |
| Integration Tests | Checkout saga with PostgreSQL, Redis, payment gateway stub | Testcontainers, WireMock | Data consistency, saga orchestration |
| Performance Tests | Checkout latency, outbox throughput | k6 (checkout.js), Gatling | SLO adherence during peak |
| Chaos / Resilience | Payment gateway latency spikes, coupon outage | Toxiproxy, Chaos Mesh | Retry/circuit breaker coverage |

### 13.2 Idempotency & Concurrency Validation

- Duplicate `Idempotency-Key` submissions validated to ensure single checkout execution and identical response hashes.
- Concurrent payment capture simulations verify optimistic locking behavior and proper `HTTP 409` Problem+JSON responses with retry hints.
- Outbox replay tests confirm at-least-once delivery without duplicate state mutations across `Cart.*` and `Payment.*` events.

### 13.3 Release Quality Gates

- CI runs `./mvnw -q -pl :payment-cart-service -am test` with coverage gate ≥ 85% on domain modules.
- OpenAPI and AsyncAPI diffs gate merges; failures require consumer sign-off.
- OWASP Dependency Check, Snyk, and Trivy scans enforce CVE remediation (CVSS ≥7 resolved ≤72h) with documented exceptions in `SECURITY_EXCEPTIONS.md`.
- Pact broker verification must pass before production deployment, publishing verification matrix as PR comment.

### 13.4 Performance & Chaos Validation Cadence

- Monthly load tests simulate 1.5× projected peak traffic, ensuring `cart.checkout.latency.p95` < 1.0s and CPU < 70% utilization.
- Quarterly chaos drills inject 30% payment latency and coupon service downtime; findings recorded in incident playbook with remediation backlog.

## 14. Operational Runbooks & Playbooks

### 14.1 Payment Gateway Degradation (SEV1)

1. Alert triggered (`payment.authorization.success_rate` < 98%).
2. On-call inspects Grafana `payment-gateway-health` dashboard and correlated traces.
3. Enable `SAFE_CART_FRAUD_SCORE_CHECKOUT` fallback to queue checkouts and avoid duplicate authorizations within 2 minutes.
4. Coordinate with gateway provider; document incident reference and temporary thresholds.
5. Monitor DLQ depth, void stale authorizations via `reconcilePayment` endpoint, and replay checkout messages once gateway stabilizes.
6. Record residual risk, schedule regression test against gateway sandbox before closing incident.

### 14.2 Coupon Service Outage (SEV2)

1. Alert triggered by spike in `cart.saga.failure.count` tagged with coupon validation errors.
2. Activate cached validation mode (`SAFE_CART_COUPON_CACHE`) via feature flag to leverage last-known rules.
3. Communicate partial degradation to storefront UI; display banner warning of coupon delays.
4. Queue failed validations for retry and notify campaign owners; reconcile ledger once service restored.

### 14.3 Loyalty Redemption Mismatch (SEV2)

1. Detection via reconciliation job raising `cart.analytics.reconciliation_gap`.
2. Run `reconcilePayment` and loyalty rollback scripts to true-up mismatched redemptions.
3. Notify Loyalty service owners, provide list of affected `cartId` values from audit logs.
4. Emit corrective `Cart.Cart.Updated` events after adjustments to refresh projections.

### 14.4 Feature Flag Rollout Safeguards

- Progressive rollout: 1% → 10% → 25% → 50% → 100%, gating on latency and authorization metrics (Section 11.2).
- Each rollout step logs audit event with flag key, cohort, and operator; synthetic transactions verify express checkout, multi-tender, and fraud flows.
- Rollback path disables flag within 1 minute, replays affected sagas, and reconciles analytics funnels.
