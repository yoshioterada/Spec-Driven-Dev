# Phase 1 Readiness Checklist – Inventory Management Service

| Area | Item | Status | Notes |
| --- | --- | --- | --- |
| Architecture | Spring Boot scaffolding aligns with enterprise architecture guidelines | ✅ | Java 21, Spring Boot 3.5.6, Micrometer/OTel starters included |
| Architecture | Problem+JSON error contract in place for REST APIs | ✅ | `ApiExceptionHandler` centralizes ProblemDetail responses |
| Data | Liquibase baseline creates canonical ledger tables (`stock_item`, `stock_snapshot`, `bundle`, `outbox_event`) | ✅ | `db/changelog` applies schema with ULID primary keys and audit columns |
| Data | PostgreSQL schema `inventory` validated via Testcontainers | ✅ | Integration tests run against containerized Postgres |
| Caching | Redis projection cache configured with TTL and namespace conventions | ✅ | `inventory:availability:{sku}` keys with configurable TTL |
| API | `GET /api/v1/inventory/stock-items/{sku}` implemented and documented | ✅ | Returns aggregated warehouse view with Problem+JSON errors |
| API | `GET /api/v1/inventory/availability` implemented with pagination and filters | ✅ | Supports SKU, warehouse, and channel filters |
| API | OpenAPI spec published under `openapi/inventory-management-service.v1.yaml` | ✅ | Documented Phase 1 endpoints with examples |
| API | Problem+JSON responses include traceId field per platform convention | ✅ | `ApiExceptionHandler` enriches responses via MDC trace context |
| Config | Feature flag scaffold (`FEAT_INV_PRIORITY_RULES`) bound via configuration properties | ✅ | `InventoryFeatureFlagsProperties` with env override |
| Config | Azure Service Bus placeholders wired for future outbox publishing | ✅ | `inventory.messaging.*` section in `application.yml` |
| Observability | Structured logging, basic metrics via Actuator enabled | ✅ | Logback JSON encoder available, `/actuator` exposed |
| Security | OAuth2 resource server scaffolding with Entra ID placeholder config | ✅ | Configuration parameters in `application.yml` for issuer/JWKS |
| Operations | Docker Compose stack for Postgres, Redis, Service Bus emulator | ✅ | `docker/docker-compose.inventory-management.yml` provided |
| Operations | CI-ready test suite leveraging Testcontainers | ✅ | `InventoryAvailabilityControllerIT` covers happy path + cache |
| Governance | README updated with local run instructions and roadmap linkage | ✅ | Phase 1 instructions documented |

## Phase Progression

- Phase 1 gate ✅ complete and baselined.
- Phase 2 and Phase 3 now complete; see `phase2-readiness-checklist.md` and `phase3-readiness-checklist.md` for current scope and evidence.
