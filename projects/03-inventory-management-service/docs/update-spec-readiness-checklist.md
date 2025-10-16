# Inventory Management Service Update Spec Readiness Checklist

This checklist tracks progress against the implementation plan defined in `imple-plan/03-Inventory-Management-Service-Update-Spec-PLAN.md`.

## Phase A – Product Projection Foundation

- [x] Liquibase change set `db/changelog/inventory/V0005__product_projection.yaml` creates the `inventory_product` schema, reference tables, audit metadata, checkpoints, and touch triggers.
- [x] Feature toggles added (`inventory.feature-flags.product-projection-enabled`, `inventory.product.module.enabled`) with configuration properties.
- [x] Product module skeleton established with ports (`ProductProjectionPort`, `ProductCachePort`, `ProductSyncInboundPort`), facade (`ProductReadFacade`), and conditional wiring guarded by feature flags.
- [x] Redis cache strategy placeholder provided via `ProductCachePort` and no-op adapter.
- [x] Backfill job coordinator placeholder created for future Spring Batch integration.
- [x] Unit test coverage added (`ProductModuleConfigurationTest`) to verify feature flag gating behaviour.
- [x] Extraction guardrails documented via JavaDoc in the public facade to align with Spec §9.

## Phase B – Catalog Synchronisation & Observability

- [x] Implement Service Bus consumers for catalog events and REST fallback client with Resilience4j policies.
- [x] Deliver Spring Batch backfill job, DLQ handling, and monitoring dashboards/metrics (`inventory.product.sync.*`).
  - [x] Spring Batch backfill job implemented with chunked reader/writer and coordinating launcher.
  - [x] Dead-letter handling and Micrometer counters/timers added to Service Bus listener.
  - [x] Grafana dashboard (`ops/observability/grafana/inventory-product-sync-phaseb.json`) and Azure Monitor alerts (`ops/observability/azure-monitor-alerts.json`) checked in; DLQ replay runbook published in `docs/runbooks/product-sync-dlq-replay.md`.
- [ ] Wire `ProductReadFacade` enrichment into existing services with feature flag-controlled rollout.
- [ ] Document and automate chaos drills plus observability enhancements (logs, traces, dashboards).

## Phase C – Product CRUD API & Bidirectional Sync

- [ ] Expose `/api/v1/products` CRUD endpoints with validation, idempotency, and RBAC scopes.
- [ ] Integrate outbox events (`Inventory.Product.*`) and Catalog command queue publishing with retries and DLQ runbooks.
- [ ] Implement cache invalidation, audit logging, and comprehensive testing (unit/component/contract/performance/chaos).
- [ ] Finalise documentation (OpenAPI/AsyncAPI, runbooks) and feature flag rollout plan (`FEAT_INV_PRODUCT_CRUD`).
