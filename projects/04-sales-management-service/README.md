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

## Database Schema

- `order_header`: Main order aggregate
- `order_line`: Order line items
- `order_payment`: Payment tracking
- `order_history`: Audit trail of state transitions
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

### Next Steps (Phase 3)
- [ ] Shipment and procurement tables
- [ ] ShipmentPlanningService implementation
- [ ] Admin endpoints for procurement
- [ ] Delivery and Support event consumers
- [ ] Split shipment logic
- [ ] Compensation workflows

## Documentation

See `design-docs/04-Sales-Management-Service.md` for detailed design specification.
See `imple-plan/04-Sales-Management-Service-PLAN.md` for phased implementation plan.
