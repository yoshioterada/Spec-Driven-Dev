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

### Key Components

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
```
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
```

### Get Order Timeline
```
GET /api/v1/orders/{orderId}/timeline
```

Returns the complete audit history of order state transitions.

### Track Order Shipments
```
GET /api/v1/shipments/order/{orderId}
```

Returns all shipments for an order with tracking details.

### Get Procurement Tasks (Admin)
```
GET /api/v1/procurement-tasks
GET /api/v1/procurement-tasks/order/{orderId}
```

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
```

2. Run the service:
```bash
../../mvnw spring-boot:run
```

### Testing

Run tests:
```bash
../../mvnw test
```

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

### Next Steps (Phase 4)
- [ ] Resilience4j patterns (circuit breaker, retry, bulkhead)
- [ ] Observability (metrics, tracing, dashboards)
- [ ] Operational tooling (DLQ replay, saga restart)
- [ ] Feature flags for split shipment
- [ ] Chaos testing scenarios

## Documentation

See `design-docs/04-Sales-Management-Service.md` for detailed design specification.
See `imple-plan/04-Sales-Management-Service-PLAN.md` for phased implementation plan.
