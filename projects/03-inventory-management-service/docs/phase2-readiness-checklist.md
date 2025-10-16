# Phase 2 Readiness Checklist – Inventory Management Service

| Area | Item | Status | Evidence / Notes |
| --- | --- | --- | --- |
| Data | Liquibase migration creates `reservation` and `reservation_history` tables with ULID keys, FK, and TTL metadata | ✅ | `db/changelog/changesets/0002-reservation-ledger.yaml` applied via Testcontainers |
| Data | Outbox metadata captures correlation, trace, retry tracking | ✅ | `0002-reservation-ledger.yaml` adds columns + scheduler wiring |
| Domain | Reservation lifecycle respects safety stock and discontinued flags | ✅ | `ReservationApplicationService.validateStockAvailability` checks thresholds |
| Domain | Reservation status transitions guarded (pending, confirmed, released, expired) | ✅ | `ReservationEntity` encapsulates transitions and optimistic counters |
| API | Mutation endpoints implemented (`POST`/`GET`/`PATCH confirm`/`PATCH release`) with idempotency enforcement | ✅ | `ReservationController` + `RequireIdempotency` annotation |
| API | Problem+JSON responses cover idempotency conflict, insufficient stock, invalid status | ✅ | `ApiExceptionHandler` handlers added |
| API | OpenAPI spec updated with reservation schemas, status enum, and header contract | ✅ | `openapi/inventory-management-service.v1.yaml` |
| Messaging | Transactional outbox dispatcher publishes `Inventory.Stock.*` events with after-commit dispatch | ✅ | `OutboxService`, `OutboxEventDispatcher`, `OutboxReconciler` |
| Messaging | Azure Service Bus publisher abstraction with logging fallback | ✅ | `ServiceBusInventoryEventPublisher` behind `inventory.messaging.enabled` flag |
| Infrastructure | Outbox retry scheduler (15s) and exponential backoff for failures | ✅ | `OutboxReconciler` + `OutboxEventDispatcher.computeNextAttempt` |
| Infrastructure | Redis-backed idempotency cache storing request hash + serialized response | ✅ | `RedisIdempotencyService` with 30-minute TTL |
| Observability | Event envelopes include correlation + trace IDs; ProblemDetail retains traceId | ✅ | `OutboxEventFactory`, `ApiExceptionHandler` |
| Testing | Integration coverage for reservation create/confirm/release, idempotency conflict, outbox dispatch | ✅ | `ReservationControllerIT` (Testcontainers) |
| Documentation | README + configuration guidance updated for Phase 2 features | ✅ | README Phase 2 section, config table |
| Governance | Phase 2 readiness checklist captured and linked | ✅ | This document |

## Phase Progression

- Phase 2 readiness gate ✅ complete.
- Phase 3 scope delivered and verified via `phase3-readiness-checklist.md`, including catalog ingestion endpoints and integration tests (`StockMaintenanceControllerIT`, `BundleControllerIT`).
