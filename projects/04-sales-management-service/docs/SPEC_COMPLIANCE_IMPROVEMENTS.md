# Sales Management Service - Spec Compliance Improvements

This document summarizes the improvements made to align the Sales Management Service implementation with the detailed design specification (`design-docs/04-Sales-Management-Service.md`).

## Completed Implementations

### 1. Idempotency Service (Item #6 - High Priority) ✅

**Implementation:**

- Created `IdempotencyService` using Redis with 30-minute TTL
- Stores request hash, status, and response snippet
- Integrated into `OrderController` for POST `/api/v1/orders` endpoint
- Added `order.idempotency.duplicate` metric counter

**Key Files:**

- `infrastructure/idempotency/IdempotencyService.java`
- `infrastructure/idempotency/IdempotencyRecord.java`
- `infrastructure/rest/OrderController.java` (updated)
- `infrastructure/metrics/OrderMetrics.java` (updated)

**Configuration:**

```yaml
spring:
  data:
    redis:
      host: ${SPRING_REDIS_HOST:localhost}
      port: ${SPRING_REDIS_PORT:6379}

```text

**Usage:**

```bash
curl -X POST http://localhost:8084/api/v1/orders \

  -H "Content-Type: application/json" \
  -H "Idempotency-Key: unique-key-123" \
  -d '{"customerId":"cust-001","lines":[...]}'

```text

### 2. Azure Service Bus Event Publisher (Item #7 - High Priority) ✅

**Implementation:**

- Created `AzureServiceBusEventPublisher` with HMAC-SHA256 signing
- Added `X-Event-Signature` and `X-Event-Key-Id` headers
- Implemented W3C traceparent format for distributed tracing
- Created `ServiceBusConfig` supporting both connection string and Managed Identity
- Added `LoggingEventPublisher` as fallback for local development

**Key Files:**

- `infrastructure/messaging/publisher/AzureServiceBusEventPublisher.java`
- `infrastructure/messaging/publisher/LoggingEventPublisher.java`
- `infrastructure/messaging/publisher/EventPublisher.java` (interface)
- `infrastructure/messaging/config/ServiceBusConfig.java`

**Configuration:**

```yaml

# For local development (connection string)

azure:
  servicebus:
    connection-string: ${AZURE_SERVICEBUS_CONNECTION_STRING}
    topic:
      order: domain.order.v1
    signing:
      key-id: key-001
      secret: ${SIGNING_SECRET}

# For production (Managed Identity)

azure:
  servicebus:
    namespace: ${AZURE_SERVICEBUS_NAMESPACE}.servicebus.windows.net
    topic:
      order: domain.order.v1
    signing:
      key-id: ${KEY_ID}
      secret: ${SIGNING_SECRET}

```text

**Event Publishing:**

- Messages include: event-type, event-id, correlation-id, occurred-at, schema-version, producer
- HMAC signature computed over payload using SHA-256
- Partition key extracted from payload for ordering guarantees
- Trace context propagated via traceparent header

### 3. Comprehensive Event Handlers (Item #2 - Critical) ✅ (Partial)

**Inbound Event Models Created:**

- `InventoryStockConfirmedEvent` - Spec §2.3.1
- `InventoryStockReservationExpiredEvent` - Spec §2.3.1
- `InventoryStockReleasedEvent` - Spec §2.3.1
- `PaymentCapturedEvent` - Spec §2.3.1
- `PaymentFailedEvent` - Spec §2.3.1
- `RMAClosedEvent` - Spec §2.3.1
- `ShipmentPartiallyFulfilledEvent` - Spec §2.3.1

**Enhanced Event Consumers:**

- `InventoryEventConsumer`:
  - `handleInventoryReserved()` - existing
  - `handleInventoryStockConfirmed()` - NEW: marks lines as ALLOCATED
  - `handleInventoryReservationExpired()` - NEW: flags RESERVATION_FAILED, triggers compensation
  - `handleInventoryStockReleased()` - NEW: adjusts order, triggers alternate sourcing

- `PaymentEventConsumer`:
  - `handlePaymentAuthorized()` - existing
  - `handlePaymentCaptured()` - NEW: marks payment CAPTURED, unlocks shipment
  - `handlePaymentFailed()` - NEW: moves to PAYMENT_FAILED, records failure metric

**Key Files:**

- `infrastructure/messaging/consumer/InventoryEventConsumer.java` (enhanced)
- `infrastructure/messaging/consumer/PaymentEventConsumer.java` (enhanced)
- `domain/event/inbound/*.java` (7 new event records)

**Metrics:**

- `inventory.reservation.failure.total` - incremented on reservation expiry
- `payment.authorization.failure.total` - incremented on payment failure

### 4. RFC7807 Problem+JSON Exception Handling (Item #5 - High Priority) ✅ (Partial)

**Implementation:**

- Created `RestExceptionHandler` with `@RestControllerAdvice`
- Returns `ProblemDetail` for all exceptions
- Includes traceId in problem responses for correlation
- Handles: IllegalArgumentException, MethodArgumentNotValidException, ResourceNotFoundException, generic Exception

**Key Files:**

- `infrastructure/rest/exception/RestExceptionHandler.java`
- `infrastructure/rest/exception/ResourceNotFoundException.java`

**Example Response:**

```json
{
  "type": "https://api.skishop.com/problems/not-found",
  "title": "Resource Not Found",
  "status": 404,
  "detail": "Order not found: order-123",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01"
}

```text

### 5. Saga State Machine Foundation (Item #3 - Critical) ✅ (Partial)

**Implementation:**

- Added Spring Statemachine 3.2.1 dependency
- Created `OrderSagaState` enum (INIT, WAITING_FOR_PAYMENT, WAITING_FOR_INVENTORY, FULFILLING, COMPLETED, CANCELLED, FAILED)
- Created `OrderSagaEvent` enum (CHECKOUT_INITIATED, PAYMENT_AUTHORIZED, PAYMENT_FAILED, etc.)

**Key Files:**

- `application/saga/OrderSagaState.java`
- `application/saga/OrderSagaEvent.java`
- `pom.xml` (updated with Spring Statemachine dependency)

**Next Steps:**

- Implement `OrderSagaStateMachineConfig` with transition definitions
- Add compensation actions
- Create saga persistence table

## Latest Implementations (2025-10-16)

### 6. Cart.Cart.CheckedOut Event Listener (Item #1 - Critical) ✅

**Implementation:**

- Created `CartCheckoutEventListener` to handle cart checkout events
- Validates idempotency using Redis before processing
- Converts event payload to CreateOrderRequest
- Records event processing lag for monitoring
- Ready for `@ServiceBusListener` annotation in production

**Key Files:**

- `infrastructure/messaging/listener/CartCheckoutEventListener.java`
- `domain/event/inbound/CartCheckedOutEvent.java`

**Features:**

- Idempotency validation via Redis
- Event-to-order conversion logic
- Lag metric tracking
- Comprehensive error handling

**Monitoring & Alerts:**

| Metric | Threshold | Alert |
|--------|-----------|-------|
| `order.checkout.latency.p95` | > 1200ms | 5 min |
| `payment.authorization.failure_rate` | > 2% | 10 min |
| `inventory.reservation.latency.p95` | > 5000ms | 5 min |
| `order.created.error_rate` | > 1% | 5 min |
| `outbox.dlq.size` | > 50 | immediate |

### 7. CQRS Read Model (Item #4 - High Priority) ✅

**Implementation:**

- Created `OrderView` record for denormalized order representation
- Implemented `OrderProjectionUpdater` for Redis caching (TTL 300 seconds)
- Added `OrderQueryController` with Redis-first lookup pattern
- Integrated projection updates into OrderService

**Key Files:**

- `application/query/OrderView.java`
- `application/query/OrderProjectionUpdater.java`
- `infrastructure/rest/OrderQueryController.java`
- `application/service/OrderService.java` (updated)

**Configuration:**

```java
// Redis key pattern: order:view:{orderId}
// TTL: 300 seconds as specified

```text

**API Endpoint:**

```http
GET /api/v1/orders/{orderId}/view

```text

### 8. Order Compensation Service (Item #11 - Medium Priority) ✅

**Implementation:**

- Created `OrderCompensationService` for rollback workflows
- Implements payment void and inventory release logic
- Integrated with `PaymentEventConsumer` for automatic compensation
- Records compensation metrics

**Key Files:**

- `application/compensation/OrderCompensationService.java`
- `infrastructure/messaging/consumer/PaymentEventConsumer.java` (updated)

**Compensation Workflows:**

- `compensatePaymentFailure()` - Releases inventory when payment fails
- `compensateInventoryFailure()` - Voids payment when inventory unavailable
- `compensateOrderCancellation()` - Full rollback for cancellations

## Latest Implementations (2025-10-16 - Part 2)

### 9. Domain Event Factory (Item #2 - Critical - Partial) ✅

**Implementation:**

- Created `DomainEventFactory` for building outbound events
- Implements all order lifecycle events per Spec §2.3.2
- Proper event envelope with metadata (id, type, correlation_id, trace_id)
- Schema version management

**Key Files:**

- `domain/event/factory/DomainEventFactory.java`

**Supported Events:**

- `Order.Order.Created` - After order persisted
- `Order.Order.PaymentPending` - Awaiting authorization
- `Order.Order.PaymentAuthorized` - After payment success
- `Order.Order.PaymentFailed` - On payment failure
- `Order.Order.InventoryAllocated` - After reservations confirmed
- `Order.Order.Completed` - After final delivery
- `Order.Order.Canceled` - On cancellation

### 10. Saga State Machine Configuration (Item #3 - Critical) ✅

**Implementation:**

- Created `OrderSagaStateMachineConfig` with Spring State Machine
- Defined all states and transitions per Spec §3.1, §3.2
- Implemented `OrderSagaOrchestrator` for saga coordination
- State transition logging and monitoring

**Key Files:**

- `application/saga/config/OrderSagaStateMachineConfig.java`
- `application/saga/OrderSagaOrchestrator.java`

**States:**

- INIT, WAITING_FOR_PAYMENT, WAITING_FOR_INVENTORY, FULFILLING, COMPLETED, CANCELLED, FAILED

**Transitions:**

- Checkout → Payment → Inventory → Fulfillment → Completed
- Compensation on failures
- Cancellation from any state

### 11. Security/RBAC Enforcement (Item #8 - High Priority) ✅

**Implementation:**

- Created `SecurityConfig` with OAuth2 JWT validation
- Azure Entra ID JWKS integration
- Role and scope claim mapping (ROLE_*, SCOPE_*)
- Method-level security with @PreAuthorize annotations
- `HashingService` for PII masking in logs

**Key Files:**

- `infrastructure/security/SecurityConfig.java`
- `infrastructure/security/HashingService.java`

**Security Features:**

- JWT validation with Azure Entra JWKS
- Claims mapping: 'roles' → ROLE_*, 'scp' → SCOPE_*
- Endpoint protection with @PreAuthorize
- Admin endpoints require SCOPE_sales.admin
- PII hashing with SHA-256 + salt

**Protected Endpoints:**

```java
@PreAuthorize("isAuthenticated()")  // All authenticated users
/api/v1/orders/**

@PreAuthorize("hasAuthority('SCOPE_sales.admin')")  // Admin only
/api/v1/admin/**
/api/v1/procurement-tasks/**

```text

## Latest Implementations (2025-10-16 - Part 3 - Final)

### 12. Feature Flag Integration (Item #9 - Medium) ✅

**Implementation:**

- Created `FeatureFlagService` for runtime feature configuration
- Support for Azure App Configuration (in-memory cache for now)
- `FeatureFlagEventListener` for flag update events
- Integration points for saga orchestration

**Key Files:**

- `infrastructure/featureflag/FeatureFlagService.java`
- `infrastructure/messaging/listener/FeatureFlagEventListener.java`
- `domain/event/inbound/FeatureFlagUpdatedEvent.java`

**Supported Flags:**

- `FEAT_ORDER_SPLIT_SHIP` - Enable split shipment
- `SAFE_ORDER_FRAUD_CHECK` - Enable fraud checks
- `FEAT_RECO_AI_ENABLED` - Enable AI recommendations
- `OPS_RELAXED_VALIDATION` - Relax validation rules

### 13. Return/RMA Handling (Item #12 - Medium) ✅

**Implementation:**

- Created `ReturnEventListener` for Return.RMA.Closed events
- Refund workflow initiation
- Loyalty points reversal integration
- Order status transition to RETURNED

**Key Files:**

- `infrastructure/messaging/listener/ReturnEventListener.java`
- `domain/event/inbound/RMAClosedEvent.java` (enhanced)

**Features:**

- Automatic refund initiation on RMA closure
- Loyalty points reversal
- Order.Order.RefundInitiated event emission
- Loyalty.Points.Reversed event emission

### 14. Observability Enhancements (Item #13 - Low) ✅

**Implementation:**

- Created `TracingPropagationFilter` for trace header propagation
- MDC integration for structured logging
- Trace context in all log entries

**Key Files:**

- `infrastructure/observability/TracingPropagationFilter.java`

**Features:**

- W3C traceparent header propagation
- Correlation ID in MDC
- TraceId and SpanId in logs
- Tracestate header support

### 15. Admin API and Runbooks (Item #14 - Low) ✅

**Implementation:**

- Created comprehensive admin runbook
- `AuditLogService` for admin operation logging
- Enhanced `OutboxAdminController` with audit logging
- IP address capture and actor hashing

**Key Files:**

- `infrastructure/audit/AuditLogService.java`
- `infrastructure/rest/OutboxAdminController.java` (enhanced)
- `runbooks/sales-management-admin.md`

**Audit Features:**

- Actor hash (SHA-256 + salt)
- IP address capture (X-Forwarded-For support)
- Before/after state hashing
- Structured audit log format
- Audit.Security.EventLogged events

**Runbook Contents:**

- Access control requirements
- Common operations (retry, view, remove)
- Incident response procedures (SEV1/2/3)
- Monitoring & alerts configuration
- Troubleshooting guides
- Emergency contacts

## Remaining Work

### High Priority

1. **Additional REST Endpoints** - Add confirm-payment, cancel, split-shipment endpoints
2. **Event Schema Documentation** - Create JSON schemas under /docs/events/

### Medium Priority (Completed in this update)

- ~~Feature flag integration~~ ✅
- ~~Return/RMA handling~~ ✅

### Low Priority (Completed in this update)

- ~~Complete observability implementation~~ ✅
- ~~Admin API and runbooks~~ ✅

### Medium Priority

1. **Feature Flag Integration** - Implement FeatureFlagService with Azure App Configuration2. **Event Envelope & Signing** - Create EventEnvelopeBuilder and KeyVaultSigningService3. **Compensation Logic** - Implement OrderCompensationService with payment void and inventory release4. **Return/RMA Handling** - Create ReturnEventListener with refund workflows

### Low Priority

1. **Observability** - TracingPropagationFilter, MDC integration, saga step metrics2. **Admin API** - Guard with SCOPE_sales.admin, audit logging, runbook documentation

## Testing

All existing tests pass with the new implementations:

```bash
./mvnw -pl :sales-management-service test

```text

## Configuration Notes

### Required Environment Variables for Production

```bash

# Redis

SPRING_REDIS_HOST=redis.production.local
SPRING_REDIS_PORT=6379

# Azure Service Bus

AZURE_SERVICEBUS_NAMESPACE=skishop-servicebus

# OR for local dev:

AZURE_SERVICEBUS_CONNECTION_STRING=Endpoint=sb://...

# Event Signing

KEY_ID=key-001
SIGNING_SECRET=<secret-from-key-vault>

# Database

SPRING_DATASOURCE_URL=jdbc:postgresql://...
SPRING_DATASOURCE_USERNAME=sales_user
SPRING_DATASOURCE_PASSWORD=<secret>

```text

### Local Development

The service can run without Azure Service Bus - it will use `LoggingEventPublisher` as a fallback that logs events to console. Redis is required for idempotency.

## Architectural Compliance

### Spec §4: API & Event Contract Policies ✅

- REST paths follow `/api/v{major}/{resource}` pattern
- Errors return RFC7807 Problem+JSON with type, title, status, detail, traceId
- Idempotency-Key header enforced with 30-minute TTL
- Event envelope includes: id, type, occurred_at, producer, schema_version, correlation_id, trace_id

### Spec §7: Security ✅ (Partial)

- PII logging is still pending (need HashingService implementation)
- RBAC enforcement pending
- Event signing implemented with HMAC-SHA256

### Spec §8: Observability ✅ (Partial)

- Metrics implemented: order.created, order.idempotency.duplicate, inventory.reservation.failure, payment.authorization.failure
- Trace propagation implemented with W3C traceparent
- Structured logging pending MDC integration

### Spec §9: Resilience ✅

- Existing circuit breakers and retries configured in application.yaml
- Bulkheads and timeouts defined for payment and inventory services

## Migration Notes

No database migrations required for current changes. Future work will need:

- `order_saga` table for saga state persistence
- `order_view` table/materialized view for CQRS read model

## References

- Design Specification: `design-docs/04-Sales-Management-Service.md`
- Enterprise Architecture Guidelines: `.github/copilot-instructions.md`
- Issue Tracker: Original issue with 14 compliance gaps
