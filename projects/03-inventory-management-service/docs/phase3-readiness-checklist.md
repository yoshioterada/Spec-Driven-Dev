# Phase 3 Readiness Checklist – Inventory Management Service

| Area | Item | Status | Evidence / Notes |
| --- | --- | --- | --- |
| Data | Liquibase change set adds `stock_adjustment`, `bundle_component`, `replenishment_suggestion` tables with audit metadata | ✅ | `db/changelog/changesets/0003-phase3-maintenance.yaml` (applied via Testcontainers) |
| Domain | Stock maintenance service supports on-hand/damaged/safety adjustments with cache eviction and replenishment evaluation | ✅ | `StockMaintenanceService.adjustStock` & `updateSafetyStock` evoke `evaluateStockItem` |
| Domain | Bundle composition lifecycle enforces component availability and emits shortage alerts | ✅ | `BundleService`, `BundleController`, `Inventory.Bundle.ComponentShortage` event |
| Domain | Replenishment intelligence evaluates individual items and whole catalog on schedule | ✅ | `ReplenishmentSuggestionService.evaluateStockItem/evaluateAll`, `ReplenishmentSuggestionJob` (fixed delay) |
| Domain | Catalog ingestion consumes `Catalog.Product.*` events behind feature flag and performs idempotent upserts | ✅ | `CatalogEventListener` (`inventory.messaging.enabled`), `CatalogIngestionService` upsert logic |
| API | Administrative endpoints exposed & documented (adjustments, safety stock, bundles, replenishment queries) | ✅ | Controllers under `application` package, documented in `openapi/inventory-management-service.v1.yaml` |
| Messaging | Outbox publishes `Inventory.Stock.Adjusted`, `Inventory.Stock.ReplenishmentSuggested`, `Inventory.Bundle.ComponentShortage` events | ✅ | `OutboxService.enqueue` invocations across services |
| Caching | Redis availability cache invalidated after catalog ingestion and stock maintenance operations | ✅ | `CatalogIngestionService.evictCache`, `StockMaintenanceService.evictCache` |
| Observability | Metrics and traces captured for stock adjustments and replenishment workflows | ✅ | Micrometer counter `inventory.stock.adjustment.delta`, trace IDs stored with outbox events |
| Testing | Integration coverage for stock maintenance, bundle flows, and ingestion projections | ✅ | `StockMaintenanceControllerIT`, `BundleControllerIT`, `InventoryAvailabilityControllerIT` |
| Documentation | README updated to reflect Phase 3 completion with links to endpoints/tests | ✅ | `README.md` Phase 3 section |
| Operations | Prepared runbook for catalog ingestion & bundle shortage flows (this checklist) | ✅ | See sections below |

## Catalog Listener Replay & Duplicate Handling

- **At-least-once delivery expectation:** Azure Service Bus may redeliver catalog events; ingestion is treated as idempotent. Both `ingestPublished` and `ingestUpdated` perform upserts, ensuring repeated messages refresh rather than duplicate stock records.
- **Duplicate bundle definitions:** `BundleService.upsertBundle` replaces existing composition, so replayed events keep bundle components consistent.
- **Cache consistency:** Every ingest evicts `inventory:availability:{sku}` ensuring projections refresh on next read.
- **Residual risk:** If the upstream catalog publishes an out-of-date `Catalog.Product.Updated` (e.g., missing a warehouse or components due to partial payload bugs), the upsert will faithfully persist the incomplete snapshot. Runbook action: compare payload to catalog system of record, request replay of the correct event, and restore expected definition via manual admin API if necessary.
- **Replay procedure:** To reprocess a catalog event, toggle the feature flag (`inventory.messaging.enabled`) off, backfill the message to the Service Bus dead-letter queue, then re-enable the listener; verify success through `CatalogEventListener` structured logs and rerun `StockMaintenanceControllerIT` regression suite before closing the incident.
