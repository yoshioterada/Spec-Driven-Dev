# Sales Management Service

## Overview

The Sales Management Service orchestrates the full order lifecycle for the Ski Shop E-commerce Platform. It manages:

- Order creation and tracking
- Payment authorization coordination
- Inventory reservation management
- Shipment orchestration
- Order state transitions and event publishing

## Architecture

This service follows Domain-Driven Design principles with:

- **Domain Layer**: Core business entities (Order, OrderLine, OrderPayment)
- **Application Layer**: Service orchestration and DTOs
- **Infrastructure Layer**: Persistence, messaging, and REST endpoints

### Key Features

### Resilience

- Circuit breakers for external dependencies (Payment, Inventory)
- Automatic retry with exponential backoff
- Bulkhead isolation for resource management
- Timeout protection (3s payment, 2s inventory)

### Observability

- Prometheus metrics export
- Golden signal monitoring (latency, traffic, errors, saturation)
- Grafana dashboard for order lifecycle
- Health checks via Spring Actuator
- Distributed tracing support (OpenTelemetry)

### Operational Tooling

- DLQ replay for failed events
- Outbox management endpoints
- Event status monitoring
- Operations runbook for incident response

- **Order Aggregate**: Manages order lifecycle with lines, payments, and shipments
- **Transactional Outbox**: Ensures reliable event publishing
- **ULID Identifiers**: For distributed order tracking
- **Optimistic Locking**: Prevents concurrent modification conflicts

## Technology Stack

- Java 21
- Spring Boot 3.5.6
- PostgreSQL 16 (persistence)
- Liquibase (schema migrations)
- Redis 7.2 (caching)
- Azure Service Bus (messaging)

## API Endpoints

### Create Order

```http
POST /api/v1/orders
Headers:
  Idempotency-Key: <uuid>
Body:
{
  "customerId": "01abc...",
  "cartId": "01def...",
  "grandTotalCurrency": "JPY",
  "grandTotalValue": 45800,
  "lines": [
    {
      "sku": "2025-ATOMIC-RACE-175",
      "quantity": 1,
      "unitPriceCurrency": "JPY",
      "unitPriceValue": 45800
    }
  ]
}

```text

### Get Order Timeline

```http
GET /api/v1/orders/{orderId}/timeline

```text

Returns the complete audit history of order state transitions.

### Track Order Shipments

```http
GET /api/v1/shipments/order/{orderId}

```text

Returns all shipments for an order with tracking details.

### Get Procurement Tasks (Admin)

```http
GET /api/v1/procurement-tasks
GET /api/v1/procurement-tasks/order/{orderId}

```text

Returns pending procurement tasks or tasks for a specific order.

## Database Schema

- `order_header`: Main order aggregate
- `order_line`: Order line items
- `order_payment`: Payment tracking
- `order_history`: Audit trail of state transitions
- `order_shipment`: Shipment tracking with carrier and delivery info
- `shipment_package`: Package contents linking shipments to order lines
- `procurement_task`: Backorder and vendor management
- `outbox_event`: Event publishing queue

## Running Locally

### Prerequisites

- Java 21
- Docker & Docker Compose
- Maven 3.9+

### Setup

1. Start infrastructure:

```bash
docker-compose up -d postgres redis

```text

1. Run the service:

```bash
../../mvnw spring-boot:run

```text

### Testing

Run tests:

```bash
../../mvnw test

```text

## Configuration

Key environment variables:

- `SPRING_DATASOURCE_URL`: PostgreSQL connection URL
- `SPRING_DATASOURCE_USERNAME`: Database username
- `SPRING_DATASOURCE_PASSWORD`: Database password
- `SPRING_REDIS_HOST`: Redis host
- `SPRING_REDIS_PORT`: Redis port

## Phase 1 Implementation Status

✅ Platform bootstrap complete
✅ Domain model entities created
✅ Liquibase migrations configured
✅ Basic REST endpoints implemented
✅ Transactional outbox pattern
✅ Idempotency support via cart_id
✅ Unit test structure

## Phase 2 Implementation Status

✅ Order history table and entity
✅ Domain service for business rules
✅ Event consumers (Payment, Inventory)
✅ Outbox dispatcher with scheduling
✅ Timeline API endpoint
✅ State machine foundation
✅ Comprehensive test coverage (18+ tests)

## Phase 3 Implementation Status

✅ Shipment and procurement tables
✅ ShipmentPlanningService implementation
✅ ProcurementApplicationService implementation
✅ Delivery and Support event consumers
✅ Admin endpoints for procurement and shipments
✅ Complete order lifecycle tracking
✅ 24+ tests all passing

## Phase 4 Implementation Status

✅ Resilience4j patterns (circuit breaker, retry, bulkhead, time limiter)
✅ Metrics instrumentation with Micrometer (golden signals + domain KPIs)
✅ Grafana dashboard for order lifecycle monitoring
✅ Operational tooling (DLQ replay, outbox management)
✅ Health checks and actuator endpoints
✅ Operations runbook with incident response procedures
✅ Comprehensive observability configuration

## Phase 5 Implementation Status

✅ Performance testing strategy with k6 load test scenarios
✅ Security hardening with STRIDE threat model
✅ Disaster recovery procedures and business continuity plan
✅ Progressive rollout plan with canary deployment
✅ Compliance documentation (GDPR, PCI DSS)
✅ 91 pages of production readiness documentation
✅ All 5 phases complete - **PRODUCTION READY** 🎉

### Production Deployment

Service is ready for progressive rollout to production following the documented deployment strategy.

## Spec Compliance Improvements (2025-10)

Recent enhancements to align implementation with design specification:

✅ **Redis-backed Idempotency Service** - 30-minute TTL with duplicate detection metrics
✅ **Azure Service Bus Event Publisher** - HMAC-SHA256 signing, X-Event-Key-Id headers, W3C traceparent
✅ **Comprehensive Event Handlers** - Inventory (confirmed/expired/released), Payment (captured/failed)
✅ **RFC7807 Problem+JSON** - Standardized error responses with trace correlation
✅ **Saga State Machine Foundation** - Spring Statemachine with OrderSagaState and OrderSagaEvent enums

See `docs/SPEC_COMPLIANCE_IMPROVEMENTS.md` for detailed implementation notes.

## Configuration

Key environment variables:

### Database

- `SPRING_DATASOURCE_URL`: PostgreSQL connection URL
- `SPRING_DATASOURCE_USERNAME`: Database username
- `SPRING_DATASOURCE_PASSWORD`: Database password

### Redis

- `SPRING_REDIS_HOST`: Redis host (default: localhost)
- `SPRING_REDIS_PORT`: Redis port (default: 6379)

### Azure Service Bus

- `AZURE_SERVICEBUS_CONNECTION_STRING`: Connection string (local dev)
- `AZURE_SERVICEBUS_NAMESPACE`: Namespace (production with Managed Identity)
- `AZURE_SERVICEBUS_TOPIC_ORDER`: Order topic name (default: domain.order.v1)
- `AZURE_EVENT_SIGNING_KEY_ID`: Key identifier for HMAC signing
- `AZURE_EVENT_SIGNING_SECRET`: Secret for HMAC signing

## Documentation

- Design Specification: `design-docs/04-Sales-Management-Service.md`
- Implementation Plan: `imple-plan/04-Sales-Management-Service-PLAN.md`
- Spec Compliance: `docs/SPEC_COMPLIANCE_IMPROVEMENTS.md`
