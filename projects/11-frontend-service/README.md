# Frontend Service (BFF)

## Overview

The Frontend Service (BFF - Backend for Frontend) is a NestJS-based microservice that provides aggregated APIs and edge orchestration for both the customer storefront and corporate administrator console.

This service is built with:
- **Node.js 20 LTS**
- **NestJS 11** with Fastify adapter
- **TypeScript** (strict mode)
- **Azure Integration** (Entra ID, Service Bus, Redis, Key Vault)

## Architecture

The Frontend Service follows the specifications defined in:
- `design-docs/11-Frontend-Service.md` - Detailed design specification
- `imple-plan/11-Frontend-Service-PLAN.md` - Five-phase implementation plan

Key responsibilities:
- JWT validation and authorization
- API aggregation from downstream microservices
- Edge caching with Redis
- Event consumption from Azure Service Bus
- Server-Sent Events (SSE) for real-time updates
- RFC7807 Problem+JSON error responses

## Development

### Prerequisites

- Node.js 20 LTS
- npm or pnpm
- Docker and Docker Compose (for local dependencies)

### Installation

```bash
npm install
```

### Running the Application

```bash
# Development mode
npm run start:dev

# Production mode
npm run build
npm run start:prod
```

### Testing

```bash
# Unit tests
npm test

# Test coverage
npm run test:cov

# E2E tests
npm run test:e2e
```

### Linting and Formatting

```bash
# Lint code
npm run lint

# Format code
npm run format
```

## Configuration

Copy `.env.example` to `.env` and configure the following:

- **PORT**: Server port (default: 3000)
- **AZURE_TENANT_ID, AZURE_CLIENT_ID**: Azure Entra ID credentials
- **REDIS_HOST, REDIS_PORT**: Redis connection
- **SERVICE_BUS_CONNECTION_STRING**: Azure Service Bus connection
- **KEY_VAULT_URL**: Azure Key Vault URL

## API Endpoints

### Health Check
- **GET** `/api/v1/common/health` - Health status with dependency matrix

### Customer Portal (Phase 2+)
- **GET** `/api/v1/customer/home` - Aggregated home payload
- **GET** `/api/v1/customer/orders` - Paginated order history
- **POST** `/api/v1/customer/sessions/invalidate` - Logout

### Admin Portal (Phase 3+)
- **GET** `/api/v1/admin/operations/dashboard` - Operations KPIs
- **GET** `/api/v1/admin/cases/queues` - Support queue summaries

## Implementation Status

### Phase 1: Platform Scaffolding & Edge Security Baseline ✅
- [x] NestJS project structure with Fastify
- [x] TypeScript, ESLint, Prettier configuration
- [x] Basic health check endpoint
- [x] RFC7807 Problem+JSON error handling
- [x] Structured JSON logging with PII masking
- [ ] Azure Entra ID JWT validation
- [ ] Docker Compose for local development
- [ ] OpenAPI documentation
- [ ] CI/CD pipeline

### Phase 2: Customer Experience Aggregation & Edge Cache (IN PROGRESS) ⏳

**Implemented:**
- [x] Customer API endpoints (home, orders, sessions, badges, coupons)
- [x] Redis edge caching with TTL
- [x] Cache key computation (persona + route + locale)
- [x] Request coalescing locks
- [x] ETag versioning

**Placeholder data:**
- Endpoints return mock data
- To be connected to downstream microservices in subsequent commits

### Phase 3: Corporate Admin Console, SSE, and Event Consumption (IN PROGRESS) ⏳

**Implemented:**
- [x] 5 Admin API endpoints (dashboard, cases, alerts, session revoke, feature flags)
- [x] Server-Sent Events (SSE) endpoint with connection management
- [x] Event consumer service with 5 event handlers
- [x] Badge update broadcasting via SSE
- [x] Connection throttling (max 5 per user)
- [x] Heartbeat mechanism (30s intervals)

**Placeholder functionality:**
- Admin endpoints return mock data
- Event handlers log events but don't connect to Service Bus yet
- To be connected to Azure Service Bus in subsequent commits

### Phase 4: Resilience, Observability, and Feature-Flag Governance (COMPLETE) ✅

**Implemented:**
- [x] Circuit breaker service
- [x] Retry service with exponential backoff and jitter
- [x] Fallback service (cached snapshots, skeleton responses)
- [x] Prometheus-compatible metrics service
- [x] Metrics endpoint at `/metrics`
- [x] 11 key metrics for monitoring
- [x] Automatic HTTP request tracking
- [x] **OpenTelemetry distributed tracing**
- [x] **Grafana dashboards and alert rules**
- [x] **Feature flags service with 5 flags**
- [x] **Transactional outbox dispatcher**

**Observability:**
- OpenTelemetry tracing with OTLP exporter
- Prometheus metrics collection
- Grafana dashboard (frontend-overview.json)
- Alert rules (latency, errors, cache, SSE, outbox)
- Cache hit/miss rates by route and persona
- HTTP request duration and counts
- SSE active connections and lifecycle
- Badge update lag tracking
- Outbox backlog monitoring

**Feature Flags:**
- FEAT_FRONTEND_EDGE_REVALIDATE
- SAFE_FRONTEND_BYPASS_CACHE
- SAFE_FRONTEND_SESSION_STRICT
- FEAT_RECO_PERSONALIZED
- FEAT_ADMIN_DUAL_APPROVAL

**Outbox:**
- Batch event processing (5s intervals)
- HMAC-SHA256 event signing
- Dead letter queue (5 retry limit)
- Automatic cleanup
- Metrics integration

**Future Enhancements:**
- Azure App Configuration integration for feature flags
- PostgreSQL persistence for outbox
- Azure Service Bus publishing
- Bulkhead isolation per downstream service

### Phase 5: To be implemented
See `imple-plan/11-Frontend-Service-PLAN.md` for detailed roadmap.

## Security

- JWT tokens validated with RS256
- PII masked in logs (hashed user IDs)
- Zero-trust policies enforced
- CORS configured for allowed origins

## Observability

- Structured JSON logging
- Request/response logging with trace IDs
- Performance metrics (to be added)
- OpenTelemetry integration (to be added)

## License

PROPRIETARY - Ski Shop Platform Team
