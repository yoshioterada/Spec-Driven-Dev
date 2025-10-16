# Payment Cart Service

Payment Cart Service manages shopping cart lifecycle, checkout orchestration, and multi-tender payment intents for the Ski Shop E-commerce Platform.

## Overview

This service is responsible for:
- Shopping cart CRUD operations
- Cart lifecycle management (creation, updates, checkout, abandonment)
- Multi-tender payment allocation
- Coupon application and validation
- Integration with Inventory, Pricing, Loyalty, and Sales Management services
- Event-driven architecture with transactional outbox pattern

## Architecture

The service follows a layered architecture:
- **Domain Layer**: Cart aggregates, entities, and value objects
- **Repository Layer**: JPA repositories for data persistence
- **Service Layer**: Business logic and orchestration
- **Controller Layer**: REST API endpoints
- **Event Layer**: Outbox pattern for reliable event publishing

## Technology Stack

- **Language**: Java 21
- **Framework**: Spring Boot 3.5.6
- **Database**: PostgreSQL 16 (Liquibase migrations)
- **Cache**: Redis 7.2
- **Messaging**: Azure Service Bus (via outbox pattern)
- **API Documentation**: SpringDoc OpenAPI
- **Observability**: OpenTelemetry, Micrometer

## Getting Started

### Prerequisites

- Java 21 or higher
- Maven 3.9+
- PostgreSQL 16
- Redis 7.2
- Docker (optional, for containerized dependencies)

### Local Development

1. **Start dependencies** (PostgreSQL and Redis):
   ```bash
   docker compose up -d postgres redis
   ```

2. **Configure environment variables**:
   ```bash
   export DATABASE_HOST=localhost
   export DATABASE_PORT=5432
   export DATABASE_NAME=cartdb
   export DATABASE_USER=cartuser
   export DATABASE_PASSWORD=cartpass
   export REDIS_HOST=localhost
   export REDIS_PORT=6379
   ```

3. **Build the service**:
   ```bash
   cd /home/runner/work/Spec-Driven-Dev/Spec-Driven-Dev
   ./mvnw clean package -pl :payment-cart-service
   ```

4. **Run the service**:
   ```bash
   ./mvnw spring-boot:run -pl projects/05-payment-cart-service
   ```

5. **Access the API**:
   - Swagger UI: http://localhost:8083/swagger-ui.html
   - API Docs: http://localhost:8083/api-docs
   - Health: http://localhost:8083/actuator/health

### Running Tests

```bash
./mvnw test -pl :payment-cart-service
```

## API Endpoints

### Cart Commands

- `POST /api/v1/carts` - Create a new cart
- `POST /api/v1/carts/{cartId}/items` - Add item to cart
- `PATCH /api/v1/carts/{cartId}/items/{itemId}` - Update item quantity
- `DELETE /api/v1/carts/{cartId}/items/{itemId}` - Remove item from cart
- `GET /api/v1/carts/{cartId}` - Get cart details
- `GET /api/v1/carts?userId={userId}` - List user's carts
- `POST /api/v1/carts/{cartId}/checkout` - **Phase 2** Initiate checkout

### Admin Operations (Phase 3)

- `POST /api/v1/admin/carts/{cartId}/recover` - **NEW** Recover abandoned cart
- `POST /api/v1/admin/carts/checkout-saga/{sagaId}/restart` - **NEW** Restart failed checkout
- `POST /api/v1/admin/carts/outbox/replay` - **NEW** Replay failed outbox events
- `GET /api/v1/admin/carts/abandoned/stats` - **NEW** Get abandoned cart statistics

### Example: Create Cart

```bash
curl -X POST http://localhost:8083/api/v1/carts \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: unique-key-123" \
  -d '{
    "channel": "WEB",
    "userId": "user-123"
  }'
```

### Example: Add Item to Cart

```bash
curl -X POST http://localhost:8083/api/v1/carts/{cartId}/items \
  -H "Content-Type: application/json" \
  -d '{
    "sku": "SKI-001",
    "quantity": 2,
    "attributes": {
      "size": "Large",
      "color": "Blue"
    }
  }'
```

## Database Schema

The service uses Liquibase for database migrations. Key tables:

- `cart` - Cart aggregates
- `cart_line` - Cart line items
- `cart_coupon` - Applied coupons
- `cart_payment` - Payment method allocations
- `outbox_event` - Transactional outbox for events

## Event Publishing

The service publishes domain events using the transactional outbox pattern:

- `Cart.Cart.Created` - When a new cart is created
- `Cart.Cart.Updated` - When cart contents change
- `Cart.Cart.CheckedOut` - When checkout is completed
- `Payment.Payment.Authorized` - When payment is authorized

## Configuration

Key configuration properties in `application.yml`:

- Database connection settings
- Redis cache configuration
- Actuator endpoints
- Logging levels
- API documentation

## Monitoring

- **Metrics**: Exposed via `/actuator/metrics` and `/actuator/prometheus`
- **Health**: Available at `/actuator/health`
- **Tracing**: OpenTelemetry integration for distributed tracing

## Development Roadmap

### Phase 1: Platform Bootstrap & Core Cart Foundation ✓
- [x] Project structure and Maven configuration
- [x] Core domain entities (Cart, CartLine, CartCoupon, CartPayment)
- [x] JPA repositories
- [x] Basic REST API endpoints
- [x] Liquibase database migrations
- [x] Outbox event foundation

### Phase 2: Checkout Orchestration & Partner Integrations ✓
- [x] Checkout saga orchestration service
- [x] Outbox dispatcher with scheduled polling
- [x] Payment authorization (placeholder)
- [x] Inventory reservation (placeholder)
- [x] Event publishing to outbox
- [x] Problem+JSON error handling (RFC 7807)
- [x] Correlation ID tracking
- [x] 20 unit tests passing (12 cart + 8 checkout)

### Phase 3: Multi-Tender, Express Checkout & Recovery Tooling ✓
- [x] Multi-tender payment allocation support
- [x] Payment domain service for split payments
- [x] Loyalty points, gift card, and credit card allocations
- [x] Abandoned cart detection (scheduled job)
- [x] Recovery email campaign triggers
- [x] Admin operational tooling (cart recovery, saga replay, outbox retry)
- [x] Admin API endpoints with audit logging
- [x] Cart metadata extensions (fraud score, express checkout flags)

### Phase 4: Resilience, Observability & Chaos Readiness ✓
- [x] Resilience4j patterns (circuit breaker, retry, bulkhead, time limiter)
- [x] Custom metrics with Micrometer (25+ domain KPIs)
- [x] Structured JSON logging with Logstash encoder
- [x] Enhanced health indicators
- [x] Grafana dashboard configuration
- [x] Prometheus alerting rules (15+ alerts)
- [x] Chaos engineering simulator and control API
- [x] Observability configuration with OpenTelemetry

### Phase 5: Production Hardening, Compliance & Release
- [ ] Checkout application service
- [ ] Integration with Pricing service
- [ ] Integration with Coupon service
- [ ] Integration with Loyalty service
- [ ] Outbox dispatcher for event publishing
- [ ] Azure Service Bus integration

### Phase 3: Multi-Tender, Express Checkout & Recovery Tooling
- [ ] Multi-tender payment allocation
- [ ] Express checkout flows
- [ ] Abandoned cart detection
- [ ] Operational/admin APIs

### Phase 4: Resilience, Observability & Chaos Readiness
- [ ] Resilience4j patterns (circuit breaker, retry, bulkhead)
- [ ] Enhanced metrics and dashboards
- [ ] Structured logging with correlation IDs
- [ ] Chaos engineering scenarios

### Phase 5: Production Hardening, Compliance & Release
- [ ] Load testing
- [ ] Security assessment
- [ ] Performance optimization
- [ ] Production deployment

## References

- [Design Specification](../../design-docs/05-Payment-Cart-Service.md)
- [Implementation Plan](../../imple-plan/05-Payment-Cart-Service-PLAN.md)
- [Ski Shop Platform Overview](../../design-docs/ski-shop-spec.md)
