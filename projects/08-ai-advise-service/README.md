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
- **AI Orchestration**: LangChain4j 1.7.1 (latest stable)
- **LLM Provider**: Azure OpenAI (GPT-4o-mini)
- **Database**: PostgreSQL 16 (schema: aiadv)
- **Cache**: Redis 7.2
- **Messaging**: Azure Service Bus
- **Resilience**: Resilience4j (circuit breakers, retries, timeouts, bulkheads)
- **Observability**: OpenTelemetry, Micrometer, Prometheus, Grafana

## Current Implementation Status

### ✅ Phase 1 - Service Bootstrap & Profile Ingestion Foundation (COMPLETE)

- [x] Maven module structure created
- [x] Core domain entities (RecommendationProfile, BehaviorEvent, OutboxMessage)
- [x] Repository layer with JPA
- [x] Liquibase database migrations
- [x] Basic configuration and health endpoints
- [x] Event DTOs for Order and Inventory events
- [x] Profile ingestion service
- [x] Service Bus event listeners (infrastructure ready)
- [x] Unit and integration tests (4 tests passing)

### ✅ Phase 2 - Core Recommendation Engine & Synchronous API MVP (COMPLETE)

- [x] Add RecommendationResult entity and repository
- [x] Implement RecommendationEngine domain service with fallback strategy
- [x] Integrate SizingAdvisorService for biomechanics-based size guidance
- [x] Integrate ResortInsightService for weather API and resort conditions
- [x] Create RecommendationApplicationService orchestration layer
- [x] Build checkout recommendation REST API (`/api/v1/recommendations/checkout`)
- [x] Implement idempotency handling with Redis (30-min TTL)
- [x] Create OutboxDispatcherService for event publishing
- [x] Add Liquibase migration for recommendation_result table
- [x] Configure Redis with JSON serialization and cache management
- [x] Enable scheduling for outbox dispatcher
- [x] Add integration tests (7 tests total, all passing)
- [x] Create AsyncAPI specification for events
- [x] Document Phase 2 completion

### ✅ Phase 3 - Conversational Concierge, Feedback Loop & Profile Governance (COMPLETE)

- [x] Implement FeedbackMessage entity with sentiment classification
- [x] Create FeedbackClassifier with rule-based sentiment analysis
- [x] Add FeedbackApplicationService for feedback processing
- [x] Implement ProfileManagementService for staff profile retrieval
- [x] Build feedback and profile REST APIs
- [x] Update database schema for feedback_message table
- [x] Add profile weight adjustment based on feedback sentiment
- [x] Create comprehensive unit and integration tests (20 tests total)
- [x] Update AsyncAPI specification with Feedback.Received event
- [x] Document Phase 3 completion
- [ ] Conversational concierge API (deferred to Phase 4 - optional)
- [ ] Extended event consumers (deferred to Phase 4)
- [ ] Profile retrain endpoint (deferred to Phase 4)

### ✅ Phase 4 - Resilience, Observability & Safety Automation (COMPLETE)

- [x] Update to LangChain4j 1.7.1 (latest stable version)
- [x] Create Azure OpenAI configuration with conditional bean creation
- [x] Implement RecommendationChainService with LangChain4j prompt templates
- [x] Configure Resilience4j policies (circuit breakers, retries, timeouts, bulkheads)
- [x] Implement custom Micrometer metrics (8 domain metrics)
- [x] Create SafetyAutomationService with negative feedback monitoring
- [x] Configure structured logging with OpenTelemetry
- [x] Document Phase 4 completion

### ✅ Phase 5 - Production Hardening, Compliance & Progressive Rollout (COMPLETE)

- [x] Create k6 performance test scripts (checkout and feedback APIs)
- [x] Build Grafana dashboards (inference operations, safety telemetry)
- [x] Define alerting rules (10 alerts with SLO thresholds)
- [x] Write disaster recovery runbook (all failure scenarios)
- [x] Document security assessment guidelines
- [x] Create progressive rollout plan (1% → 100%)
- [x] Compile production readiness report
- [x] Document Phase 5 completion

**Current Test Status:**

```text
Tests run: 20, Failures: 0, Errors: 0, Skipped: 0
- 9 unit tests (FeedbackClassifier)
- 11 integration tests (APIs with Testcontainers)
Build: SUCCESS
```

**Production Readiness:** ✅ 100% Complete - All 5 phases delivered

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

### Recommendation APIs ✅ Phase 2 Implemented

- `POST /api/v1/recommendations/checkout` - Generate checkout recommendations
  - Request: Cart context with SKUs, channel, locale, feature flags
  - Header: `Idempotency-Key` (optional, 30-min TTL)
  - Response: Ranked SKU recommendations with confidence scores
  - Status: 201 Created (new), 200 OK (cached idempotent response)

### Feedback & Profile APIs ✅ Phase 3 Implemented

- `POST /api/v1/recommendations/feedback` - Submit user/staff feedback
  - Request: Recommendation ID, sentiment, comments, channel
  - Response: Acknowledgement with follow-up token
  - Status: 201 Created
  
- `GET /api/v1/recommendations/profiles/{customerHash}` - Get profile snapshot (staff)
  - Query: `includeHistory` (optional, 30-day window)
  - Response: Profile with preference weights, tier, recent count
  - Status: 200 OK or 404 Not Found
  
### Upcoming APIs (Phase 4)

- `POST /api/v1/recommendations/conversation` - Conversational concierge (optional)
- `POST /api/v1/recommendations/profile-retrain` - Trigger profile retraining

## Database Schema

The service uses the `aiadv` schema with the following tables:

- `feature_profile` - Customer recommendation profiles
- `behavior_event` - Time-series user interaction events
- `outbox_message` - Transactional outbox for event publishing
- `recommendation_result` - Inference results with latency tracking (Phase 2)
- `feedback_message` - User/staff feedback with sentiment classification (Phase 3)

## Event Contracts

### Consumed Events

- `Order.Order.Created` - Updates customer profile with purchase behavior
- `Inventory.Stock.Adjusted` - Tracks product availability for recommendations
- `Loyalty.Points.Accrued` - Adjusts recommendations based on loyalty tier
- `Campaign.Coupon.Issued` - Incorporates active campaigns

### Published Events

- `Recommendation.Model.ProfileUpdated` - Profile enrichment completed
- `Recommendation.Suggestion.Generated` - Recommendations produced ✅ Phase 2
- `Recommendation.Model.InferenceLogged` - Inference telemetry ✅ Phase 2
- `Recommendation.Feedback.Received` - User/staff feedback submitted ✅ Phase 3

See `docs/api/asyncapi.yaml` for complete event specifications.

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
