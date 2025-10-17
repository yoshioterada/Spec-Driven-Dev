# Delivery Service

The Delivery Service orchestrates shipment execution for all sales channels, spanning parcel carriers, in-store pickup, ski tuning drop-offs, and third-party logistics partners. It transforms fulfillment intents from Sales Management into routable shipments, books carrier labels, coordinates warehouse wave picking, and tracks milestone checkpoints until proof of delivery.

## Delivered Scope

### Phase 1 – Service Bootstrap & Shipment Ledger Foundation ✅ COMPLETE

- Spring Boot 3.5.6 application with Java 21, inheriting platform governance
- Liquibase baseline for canonical ledger tables (`shipment`, `package_item`, `carrier_booking`, `pickup_window`, `outbox_message`, `shipment_event`)
- Core domain entities with ULID identifiers and optimistic locking
- JPA repositories for shipment management
- Transactional outbox pattern for reliable event publishing
- OAuth2 resource server security with JWT authentication
- Health endpoints and basic observability
- OpenAPI documentation

### Phase 2 – Core Command APIs & Event Publication ✅ COMPLETE

#### REST API Endpoints
- REST API endpoints for shipment operations:
  - `POST /api/v1/shipments` - Create shipment (with idempotency support)
  - `POST /api/v1/shipments/{id}/labels` - Generate carrier label
  - `PATCH /api/v1/shipments/{id}` - Update shipment status
  - `GET /api/v1/shipments/{id}` - Get shipment details (cached)
  - `GET /api/v1/shipments` - List shipments with pagination
  - `GET /api/v1/shipments/{id}/events` - Get shipment event timeline

#### Application Services
- `ShipmentApplicationService` - Orchestrates shipment commands with transactional outbox
- `ShipmentQueryService` - Provides read-only access to shipment data

#### Domain Services
- `RoutingDomainService` - Delivery date calculation and carrier selection

#### Infrastructure
- **Outbox Dispatcher**: `OutboxDispatcherService` - Scheduled polling and publishing of pending events
- **Event Publisher**: `LoggingEventPublisher` - Local development event publisher
- **Redis Cache**: `ShipmentCacheService` - Projection caching with 5-minute TTL
- **Idempotency**: `IdempotencyService` - Redis-based idempotency with 30-minute TTL
- **Carrier Adapter**: `SandboxCarrierAdapter` - Sandbox mode with Resilience4j patterns

#### Documentation & Testing
- DTOs for API layer with validation
- Jackson configuration for JSON serialization
- AsyncAPI 3.0 specification for `Fulfillment.*` events
- Integration tests with Testcontainers (PostgreSQL + Redis)
- All tests passing ✅

## Local Development

### Prerequisites

- Java 21
- Docker and Docker Compose
- Maven 3.9+

### Running Locally

1. Start the authentication stack (Keycloak + Auth Service):

   ```bash
   cd ../../docker
   docker compose -f docker-compose.auth-management.yml up -d keycloak auth-service
   ```

2. Build the service:

   ```bash
   cd /home/runner/work/Spec-Driven-Dev/Spec-Driven-Dev
   export JAVA_HOME=/usr/lib/jvm/java-21-openjdk-amd64
   export PATH=$JAVA_HOME/bin:$PATH
   ./mvnw -pl :delivery-service -am clean package -DskipTests
   ```

3. Run the service:

   ```bash
   ./mvnw -pl :delivery-service spring-boot:run
   ```

4. Access the API documentation:

   - Swagger UI: http://localhost:8089/swagger-ui.html
   - OpenAPI docs: http://localhost:8089/api-docs

### Running Tests

```bash
./mvnw -pl :delivery-service test
```

### Database Migrations

The service uses Liquibase for database schema management. Migrations are applied automatically on startup.

To run migrations manually:

```bash
./mvnw -pl :delivery-service liquibase:update
```

## Configuration

Key configuration properties (via environment variables):

- `DELIVERY_DB_URL`: PostgreSQL connection URL (default: `jdbc:postgresql://localhost:5432/delivery`)
- `DELIVERY_DB_USER`: Database username (default: `delivery`)
- `DELIVERY_DB_PASSWORD`: Database password (default: `delivery`)
- `REDIS_HOST`: Redis host (default: `localhost`)
- `REDIS_PORT`: Redis port (default: `6379`)
- `JWT_ISSUER_URI`: JWT issuer URI for OAuth2 (default: `http://localhost:8085/realms/skishop`)
- `SERVER_PORT`: Service port (default: `8089`)
- `DELIVERY_MESSAGING_ENABLED`: Enable Service Bus messaging (default: `false`)
- `CARRIER_SANDBOX_MODE`: Use sandbox carrier APIs (default: `true`)

## Architecture

The service follows a hexagonal architecture pattern:

```
api/           - REST controllers and DTOs
application/   - Application services and use cases
  command/     - Command handlers (write operations)
  query/       - Query handlers (read operations)
domain/        - Domain entities, enums, repositories, and services
infrastructure/- Persistence, messaging, and external adapters
  outbox/      - Outbox dispatcher and event publishers
config/        - Spring configuration
```

### Key Components

- **Shipment Aggregate**: Core domain entity managing shipment lifecycle
- **Transactional Outbox**: Ensures reliable event publishing via OutboxDispatcherService
- **JPA Repositories**: Data access layer with Spring Data JPA
- **Liquibase Migrations**: Database schema versioning
- **Application Services**: Orchestrate business logic and coordinate repositories
- **Domain Services**: Encapsulate domain-specific logic (routing, etc.)
- **REST Controllers**: Expose HTTP APIs with OAuth2 security

## API Endpoints

### Command APIs (Requires `SCOPE_delivery.write`)

- `POST /api/v1/shipments` - Create a new shipment
- `POST /api/v1/shipments/{id}/labels` - Generate carrier label
- `PATCH /api/v1/shipments/{id}` - Update shipment status

### Query APIs (Requires `SCOPE_delivery.read`)

- `GET /api/v1/shipments/{id}` - Get shipment details
- `GET /api/v1/shipments` - List shipments (paginated)
- `GET /api/v1/shipments/{id}/events` - Get shipment event timeline

## Next Steps (Phase 3 & Beyond)

Phase 2 is complete! Future implementation includes:
