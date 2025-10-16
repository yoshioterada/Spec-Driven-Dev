# Inventory Management Service

The Inventory Management Service is the source of truth for stock quantities, read projections, and availability queries across Ski Shop storefronts and in-store channels. It exposes read APIs for stock summaries, maintains Redis-backed projections, and prepares the foundations for reservation lifecycles and downstream eventing.

## Delivered Scope

### Phase 1 – Read Models & Scaffolding

- Spring Boot 3.5.6 application with Java 21, inheriting Spotless/Checkstyle and platform governance.
- Liquibase baseline for the canonical ledger tables (`stock_item`, `stock_snapshot`, `bundle`, `outbox_event`).
- Redis-backed projection cache with automatic refresh on cache misses.
- REST endpoints:
   - `GET /api/v1/inventory/stock-items/{sku}`
   - `GET /api/v1/inventory/availability`
- Problem+JSON error handling and initial idempotency interceptor scaffold.
- OpenAPI contract (`openapi/inventory-management-service.v1.yaml`).
- Testcontainers-backed integration tests covering the availability flows.

### Phase 2 – Reservation Ledger & Outbox Eventing

- Liquibase migration for the `reservation` and `reservation_history` tables plus extended outbox metadata (trace/correlation IDs, retry telemetry).
- Reservation lifecycle REST APIs with full idempotency, optimistic/pessimistic locking, and safety stock validation:
   - `POST /api/v1/inventory/reservations`
   - `GET /api/v1/inventory/reservations/{reservationId}`
   - `PATCH /api/v1/inventory/reservations/{reservationId}/confirm`
   - `PATCH /api/v1/inventory/reservations/{reservationId}/release`
- Redis-backed idempotency store (30 minute TTL) hashing request payloads and replaying cached responses.
- Transactional outbox service wiring structured event envelopes (`Inventory.Stock.Reserved|Confirmed|Released`) with after-commit dispatch and 15s retry scheduler.
- Service Bus publisher abstraction with logging fallback (default) and Azure sender bootstrap when `inventory.messaging.enabled=true`.
- Micrometer trace propagation to event envelopes and ProblemDetail trace enrichment.
- Expanded integration tests validating reservation create/confirm/release flows, idempotency conflicts, and outbox dispatch behaviour.

### Phase 3 – Stock Maintenance, Bundles & Replenishment

- Liquibase change set `0003-phase3-maintenance.yaml` introducing `stock_adjustment`, `bundle_component`, and `replenishment_suggestion` tables with audit metadata.
- Stock maintenance service for manual/automated adjustments, safety stock audits, and `Inventory.Stock.Adjusted` outbox publishing with cache eviction.
- Replenishment intelligence evaluating safety stock breaches, scheduling periodic audits, and emitting `Inventory.Stock.ReplenishmentSuggested` events.
- Catalog ingestion pipeline consuming `Catalog.Product.*` events to hydrate stock, bundles, and safety guardrails (backed by Service Bus listener guarded by feature toggle).
- Bundle management service computing multi-component availability and emitting `Inventory.Bundle.ComponentShortage` alerts.
- Administrative REST APIs (Problem+JSON compliant):
   - `POST /api/v1/inventory/stock-adjustments`
   - `PUT /api/v1/inventory/safety-stock/{sku}`
   - `GET /api/v1/inventory/replenishment-suggestions`
   - `GET /api/v1/inventory/bundles/{bundleSku}/availability`
   - `POST /api/v1/inventory/bundles`
   - `DELETE /api/v1/inventory/bundles/{bundleSku}`
- Updated OpenAPI contract documenting the new endpoints plus DTO coverage for adjustments, bundles, and replenishment suggestions.
- Integration tests covering the new workflows:
   - `StockMaintenanceControllerIT` validates adjustments, safety stock updates, and replenishment telemetry.
   - `BundleControllerIT` exercises bundle CRUD and shortage event triggers.
   - `InventoryAvailabilityControllerIT` includes regression cases for catalog ingestion cache refresh.
- Operational checklist for the catalog ingestion and bundle shortage flows: see `docs/phase3-readiness-checklist.md`.

See `../imple-plan/03-Inventory-Management-Service-PLAN.md` for the incremental roadmap through all five phases.

## Local Development

1. Bring up the authentication stack (Keycloak + Auth Service) so that JWT validation resolves against the shared realm:

   ```bash
   docker compose -f ../../docker/docker-compose.auth-management.yml up -d keycloak auth-service
   ```

   The command also provisions PostgreSQL, Redis, Azurite, and Service Bus emulators used by the authentication service. Wait for `auth-keycloak` to report `healthy` before continuing.

2. Start inventory dependencies together with the service container (PostgreSQL, Redis, Service Bus emulator, Spring Boot app):

   ```bash
   docker compose -f ../../docker/docker-compose.inventory-management.yml up -d
   ```

   The `inventory-service` container exposes port `8082` on the host and already points to `http://auth-keycloak:8085/realms/skishop` for JWT validation.

3. Run the test suite:

   ```bash
   ../../mvnw -pl :inventory-management-service -am test
   ```

4. (Optional) Seed local sample data (requires PostgreSQL running):

   ```bash
   ../../mvnw -pl :inventory-management-service liquibase:update -Dliquibase.contexts=dev
   ```

5. Launch the application locally (only required when not using the containerised service). The `local` profile auto-enables the product module feature flags so that `/api/v1/products` endpoints are exposed:

   ```bash
   ../../mvnw -pl :inventory-management-service spring-boot:run -Dspring-boot.run.profiles=local
   ```

OpenAPI docs are available at `http://localhost:8082/swagger-ui.html` for both the containerised app and local `spring-boot:run` session.

> **Heads-up:** `springdoc-openapi` 2.6.0 is currently incompatible with Spring Boot 3.5.x when resolving `/v3/api-docs`; expect a 500 error if you hit that endpoint. The UI loads, but schema export fails until the upstream project ships an update. Track the upgrade in the dependency BOM once a compatible release is published.

### Configuration

- Feature flags: toggle priority allocation experiments via `FEAT_INV_PRIORITY_RULES` (default `false`).
- Reservations: default TTL (`INVENTORY_RESERVATION_TTL_SECONDS`, default 900s), max TTL (`INVENTORY_RESERVATION_MAX_TTL_SECONDS`, default 3600s), and idempotency cache TTL (`INVENTORY_RESERVATION_IDEMPOTENCY_TTL_SECONDS`, default 1800s).
- Messaging (default disabled): set `INVENTORY_MESSAGING_ENABLED=true` and provide topic names (`INVENTORY_SERVICE_BUS_TOPIC_RESERVATION`, `INVENTORY_SERVICE_BUS_TOPIC_STOCK`) plus optional dedicated sender identities to publish via Azure Service Bus. When disabled the service logs envelopes for local development.
- Catalog synchronisation: `inventory.catalog.scheduler-pool-size` controls the pool size for catalog REST fallback executions (default 2); adjust for higher throughput backfills while monitoring executor saturation metrics.
- Azure integrations: optional `AZURE_APP_CONFIG_ENDPOINT` and `AZURE_KEY_VAULT_URI` environment variables align with enterprise configuration baselines.

## Operations & Observability

- **DLQ Replay Runbook:** Follow `docs/runbooks/product-sync-dlq-replay.md` for triage and recovery steps when catalog events land in the product sync dead-letter queue.
- **Grafana Dashboard:** Import `ops/observability/grafana/inventory-product-sync-phaseb.json` (UID `inventory-sync-phaseb`) to monitor event throughput, sync latency, projection lag, and DLQ depth.
- **Azure Alerts:** Apply `ops/observability/azure-monitor-alerts.json` to enable SEV2 failure bursts and SEV3 projection lag notifications routed to the inventory on-call rotation.

## Next Phases

- **Phase 2:** Reservation ledger, transactional outbox dispatcher, and safety stock guardrails (✅ complete).
- **Phase 3:** Catalog ingestion, bundle availability workflows, and replenishment intelligence (✅ complete – see `docs/phase3-readiness-checklist.md`).
- **Phase 4:** Cross-domain event integrations, resilience hardening, and observability dashboards.
- **Phase 5:** Production readiness validation, performance testing, and compliance handover.
