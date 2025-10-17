# Support Service

The Support Service orchestrates customer and staff case management across defects, delivery exceptions, tuning issues, and general inquiries for the Ski Shop e-commerce platform.

## Overview

This microservice is responsible for:

- Managing support case lifecycle (creation, assignment, escalation, closure)
- Tracking SLA timers for response and resolution deadlines
- Storing case notes with visibility controls
- Managing attachments via Azure Blob Storage
- Publishing domain events through transactional outbox pattern
- Integrating with other services (Delivery, Returns, Payment, Notification)

## Architecture

The service follows a hexagonal (ports and adapters) architecture with:

- **Domain Layer**: Entities, value objects, and domain services
- **Application Layer**: Application services orchestrating use cases
- **Infrastructure Layer**: Repositories, messaging, external integrations
- **REST API Layer**: Controllers exposing HTTP endpoints

## Technology Stack

- Java 21
- Spring Boot 3.5.6
- PostgreSQL 16
- Redis 7.2
- Azure Service Bus
- Flyway for database migrations
- OpenTelemetry for observability

## Phase 1 - Bootstrap Status

✅ Completed:
- Project structure created
- Maven configuration
- Domain entities (SupportCase, CaseNote, CaseAttachment, CaseSLATimer, OutboxEvent)
- Repository interfaces
- Database migration scripts
- Basic configuration
- Initial tests

## Running Locally

### Prerequisites

- Java 21
- Docker and Docker Compose
- PostgreSQL 16 (via Docker)
- Redis 7.2 (via Docker)

### Setup

1. Start infrastructure:
```bash
docker-compose up -d postgres redis
```

2. Build the service:
```bash
../../mvnw clean package
```

3. Run the service:
```bash
../../mvnw spring-boot:run
```

4. Access endpoints:
- API: http://localhost:8090
- Health: http://localhost:8090/actuator/health
- Metrics: http://localhost:8090/actuator/metrics

## Testing

Run unit and integration tests:
```bash
../../mvnw test
```

## Next Steps (Phase 2)

- Implement REST controllers for case management
- Add SLA scheduling service with Redis
- Implement outbox dispatcher
- Create OpenAPI specification
- Add contract tests

## Documentation

- [Support Service Specification](../../design-docs/10-Support-Service.md)
- [Implementation Plan](../../imple-plan/10-Support-Service-PLAN.md)
- [Platform Architecture](../../design-docs/ski-shop-spec.md)
