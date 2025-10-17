# AI Advise Service

AI-powered recommendation and advisory service for the Ski Shop E-commerce Platform. This service provides personalized gear recommendations, sizing guidance, and resort insights using LangChain4j and Azure OpenAI.

## Overview

The AI Advise Service delivers personalized experiences by:
- Analyzing customer behavior and purchase history
- Generating contextual product recommendations
- Providing sizing advice based on customer profiles
- Offering resort condition insights
- Supporting conversational AI interactions (future phase)

## Technology Stack

- **Framework**: Spring Boot 3.5.6 with Java 21
- **AI Orchestration**: LangChain4j 1.0.0-beta1
- **LLM Provider**: Azure OpenAI (GPT-4o-mini)
- **Database**: PostgreSQL 16 (schema: aiadv)
- **Cache**: Redis 7.2
- **Messaging**: Azure Service Bus
- **Observability**: OpenTelemetry, Micrometer, Prometheus

## Current Implementation Status

### ✅ Phase 1 - Service Bootstrap & Profile Ingestion Foundation (In Progress)
- [x] Maven module structure created
- [x] Core domain entities (RecommendationProfile, BehaviorEvent, OutboxMessage)
- [x] Repository layer with JPA
- [x] Liquibase database migrations
- [x] Basic configuration and health endpoints
- [x] Event DTOs for Order and Inventory events
- [x] Profile ingestion service
- [ ] Service Bus event listeners (integration pending)
- [ ] Unit and integration tests (in progress)

### 🔄 Upcoming Phases
- Phase 2: Core Recommendation Engine & Synchronous API MVP
- Phase 3: Conversational Concierge & Feedback Loop
- Phase 4: Resilience, Observability & Safety Automation
- Phase 5: Production Hardening & Progressive Rollout

## Building and Running

### Prerequisites
- Java 21
- PostgreSQL 16
- Redis 7.2
- Azure Service Bus (or local emulator)

### Build
```bash
# From project root
./mvnw clean package -pl :ai-advise-service -am

# Run tests
./mvnw test -pl :ai-advise-service
```

### Run Locally
```bash
# Set environment variables
export DB_HOST=localhost
export DB_PORT=5432
export DB_NAME=aiadvise
export DB_USERNAME=aiadvise
export DB_PASSWORD=aiadvise
export REDIS_HOST=localhost
export REDIS_PORT=6379
export AZURE_OPENAI_API_KEY=your-api-key
export AZURE_OPENAI_ENDPOINT=https://your-instance.openai.azure.com
export AZURE_OPENAI_DEPLOYMENT=gpt-4o-mini
export AZURE_SERVICEBUS_CONNECTION_STRING=your-connection-string

# Run the service
./mvnw spring-boot:run -pl :ai-advise-service
```

The service will start on port 8088 by default.

## API Endpoints

### Health & Admin
- `GET /actuator/health` - Health check
- `GET /actuator/prometheus` - Prometheus metrics
- `GET /internal/health/profile-cache` - Profile cache status

### Recommendation APIs (Phase 2+)
- `POST /api/v1/recommendations/checkout` - Generate checkout recommendations
- `GET /api/v1/recommendations/profiles/{customerHash}` - Get profile snapshot
- `POST /api/v1/recommendations/feedback` - Submit feedback

## Database Schema

The service uses the `aiadv` schema with the following tables:
- `feature_profile` - Customer recommendation profiles
- `behavior_event` - Time-series user interaction events
- `outbox_message` - Transactional outbox for event publishing

## Event Contracts

### Consumed Events
- `Order.Order.Created` - Updates customer profile with purchase behavior
- `Inventory.Stock.Adjusted` - Tracks product availability for recommendations
- `Loyalty.Points.Accrued` - Adjusts recommendations based on loyalty tier
- `Campaign.Coupon.Issued` - Incorporates active campaigns

### Published Events
- `Recommendation.Model.ProfileUpdated` - Profile enrichment completed
- `Recommendation.Suggestion.Generated` - Recommendations produced
- `Recommendation.Model.InferenceLogged` - Inference telemetry

## Configuration

Key configuration properties in `application.yml`:
- `langchain4j.azure-openai.*` - Azure OpenAI settings
- `app.recommendation.*` - Recommendation engine parameters
- `app.outbox.dispatcher.*` - Outbox dispatcher settings

## Security

- OAuth2 JWT authentication (Azure Entra ID)
- Customer identifiers hashed in logs
- Secrets managed via Azure Key Vault
- PII redaction in structured logging

## Observability

- **Metrics**: Custom metrics for inference latency, cache hit ratios, outbox backlog
- **Tracing**: OpenTelemetry distributed tracing
- **Logging**: Structured JSON logs with correlation IDs
- **Dashboards**: Grafana dashboards for golden signals (Phase 4)

## Development

### Adding New Features
1. Follow the phase plan in `imple-plan/08-AI-Advise-Service-PLAN.md`
2. Implement domain logic first, then infrastructure
3. Add tests for all new functionality
4. Update documentation

### Testing Strategy
- Unit tests for domain logic
- Repository tests with `@DataJpaTest`
- Integration tests with Testcontainers (PostgreSQL, Redis, Service Bus)
- Contract tests for event schemas
- Performance tests with k6 (Phase 4+)

## References

- [Design Specification](../../design-docs/08-AI-Advise-Service.md)
- [Implementation Plan](../../imple-plan/08-AI-Advise-Service-PLAN.md)
- [Ski Shop Platform Spec](../../design-docs/ski-shop-spec.md)

## License

Copyright (c) 2025 Ski Shop Platform
