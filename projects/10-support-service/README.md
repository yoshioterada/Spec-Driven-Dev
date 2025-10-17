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
- AI-powered case classification and summarization (Phase 4)
- Resilience patterns with circuit breakers and bulkheads (Phase 4)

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
- Resilience4j for resilience patterns
- Micrometer for metrics

## Implementation Progress

### Phase 1 - Bootstrap ✅

- Project structure created
- Maven configuration
- Domain entities (SupportCase, CaseNote, CaseAttachment, CaseSLATimer, OutboxEvent)
- Repository interfaces
- Database migration scripts
- Basic configuration
- Initial tests

### Phase 2 - REST APIs ✅

- REST controllers for case management
- Application services (command/query separation)
- SLA configuration with duration-based timers
- Outbox event publishing
- Integration tests

### Phase 3 - Event Ingestion ✅

- Service Bus event listeners
- Cross-service event ingestion (Fulfillment, Return, Payment, Order)
- Attachment management with pre-signed URLs
- Outbox dispatcher with retry logic
- Idempotent event processing

### Phase 4 - AI & Resilience ✅

- AI-powered case classification with fallback
- AI-powered case summarization
- AI response suggestions
- Resilience4j circuit breakers and bulkheads
- Enhanced observability with custom metrics
- Rate limiting and retry policies
- Feature flag support for AI features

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

1. Build the service:

```bash
../../mvnw clean package
```

1. Run the service:

```bash
../../mvnw spring-boot:run
```

1. Access endpoints:

- API: <http://localhost:8090>
- Health: <http://localhost:8090/actuator/health>
- Metrics: <http://localhost:8090/actuator/metrics>
- OpenAPI: <http://localhost:8090/swagger-ui.html>

## API Endpoints

### Case Management

- `POST /api/v1/support/cases` - Create case
- `GET /api/v1/support/cases/{id}` - Get case details
- `GET /api/v1/support/cases` - List cases
- `POST /api/v1/support/cases/{id}/notes` - Add note
- `POST /api/v1/support/cases/{id}:assign` - Assign case
- `POST /api/v1/support/cases/{id}:escalate` - Escalate case
- `POST /api/v1/support/cases/{id}:close` - Close case
- `PATCH /api/v1/support/cases/{id}` - Update case

### Attachments

- `POST /api/v1/support/cases/{id}/attachments:prepare` - Prepare attachment upload

### AI Features (Phase 4)

- `GET /api/v1/support/cases/{id}/ai:classify` - AI case classification
- `GET /api/v1/support/cases/{id}/ai:summarize` - AI case summary
- `GET /api/v1/support/cases/{id}/ai:suggest-response` - AI response suggestion

## Configuration

### SLA Timers

Configurable response and resolution SLA by severity:

- CRITICAL: 1h response, 4h resolution
- HIGH: 4h response, 24h resolution
- MEDIUM: 24h response, 72h resolution
- LOW: 72h response, 168h resolution

### AI Features

Enable AI features via environment variables:

```bash
FEAT_SUPPORT_AI_CLASSIFICATION=true
```

### Resilience

Circuit breakers, bulkheads, rate limiters, and retry policies are configured in `application.yml` and can be customized per service type (default, AI, messaging).

## Metrics

The service exposes the following custom metrics:

- `support.case.created.total` - Total cases created
- `support.case.closed.total` - Total cases closed
- `support.case.escalated.total` - Total cases escalated
- `support.case.create.latency` - Case creation latency
- `support.ai.classification.count` - AI classification requests
- `support.ai.summarization.count` - AI summarization requests
- `support.ai.failure.count` - AI processing failures
- `support.ai.chain.latency` - AI chain processing latency
- `support.sla.breach.response.total` - Response SLA breaches
- `support.sla.breach.resolution.total` - Resolution SLA breaches
- `support.event.ingested.total` - External events processed
- `support.outbox.published.total` - Outbox events published

## Testing

Run unit and integration tests:

```bash
../../mvnw test
```

## Next Steps (Phase 5)

- Performance testing
- Security assessments
- Disaster recovery validation
- Production hardening
- Progressive rollout

## Documentation

- [Support Service Specification](../../design-docs/10-Support-Service.md)
- [Implementation Plan](../../imple-plan/10-Support-Service-PLAN.md)
- [Platform Architecture](../../design-docs/ski-shop-spec.md)
