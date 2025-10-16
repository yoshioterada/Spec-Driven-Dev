# Inventory Management Service Update Specification

**Last Updated:** 2025-10-02  \
**Author:** Inventory Platform Team  \
**Target Phases:** Phase 4 hardening + New Product CRUD feature

---

## 1. Purpose & Background

The Inventory Management Service currently treats product metadata as an external concern and relies on minimal SKU attributes pulled from Catalog events. With the upcoming merchandising initiative, the service must consume and serve the full product master dataset defined in the Product Catalog service (see `all.sql`). This document prescribes:

1. **Phase 4 change specification** – the safe, incremental adjustments required so the existing Phase 4 implementation can rely on the shared product dataset without breaking current integrations.
2. **New feature specification** – the detailed functional and non-functional requirements for exposing CRUD operations for the full product master within the Inventory Management Service while staying compliant with platform conventions.

This specification must be treated as the single source of truth for implementation, verification, and deployment activities. Deviations require an ADR with architecture review approval.

---

## 2. Scope Definition

### 2.1 In Scope

- Aligning Inventory service data model with product tables defined in `all.sql` (brands, categories, products, variants, images, tags, additional specs).
- Liquibase migrations and data-loading workflows necessary for Inventory to host read-optimized copies of product entities.
- Adjustments to Phase 4 messaging, application services, and repositories to consume the shared product-view safely.
- Introduction of REST endpoints, domain services, and persistence components for CRUD operations on the product dataset.
- Observability, security, resilience, and testing updates necessitated by the new data flow.

### 2.2 Out of Scope

- Changing ownership boundaries of the Product Catalog service (Inventory will maintain a projection, not become the canonical owner).
- Mutating Catalog’s source-of-truth database schemas.
- Building frontend UI components (Next.js) – separate ticket.
- Offline batch exports or BI pipelines (handled by Analytics service).

---

## 3. Assumptions & Constraints

1. Inventory will maintain a **read/write projection** of product data synchronized from Catalog via events. Catalog remains SoT for product definitions; Inventory writes will publish compensating events that Catalog processes to reconcile or reject.
2. PostgreSQL 16 (inventory schema) remains the datastore. Shared tables will live under `inventory_product` schema to avoid name clashes.
3. Liquibase change sets must be forward-only, executed in Phase 4 rollout window with rollback scripts documented (see §5.7).
4. Service Bus topics already provisioned for Catalog → Inventory will emit enriched payloads containing all fields required to populate the new tables. If fields are missing, Inventory will call the Catalog REST fallback with Resilience4j protection.
5. CRUD APIs must enforce RBAC scopes (`inventory.product.admin`, `inventory.product.writer`, `inventory.product.reader`) via Azure Entra roles.
6. All new events follow `<Context>.<Aggregate>.<PastTense>` naming and include mandated envelope fields plus HMAC signature headers for external consumers.
7. Implementation must preserve clear modular boundaries (package separation, interfaces, schema isolation) so product capabilities can be extracted into an independent service with minimal refactoring.

---

## 4. Data Model Alignment

### 4.1 Tables to Materialize

| Schema.Table | Source Definition | Notes |
| --- | --- | --- |
| `inventory_product.brand` | `brands` | Mirror of master data with additional audit columns referencing ingestion metadata. |
| `inventory_product.category` | `categories` | Maintain parent/child relationships, path, level. Add foreign key constraints for hierarchical integrity. |
| `inventory_product.product` | `products` | Extend with `catalog_version`, `ingested_at`, `source_trace_id`, `is_shadow_copy` flags. |
| `inventory_product.product_variant` | `product_variants` | Add `external_id` for reconciliation, enforce `product_id` FK cascade. |
| `inventory_product.product_image` | `product_images` | Maintain `sort_order`, `is_primary`; include `etag` for cache invalidation. |
| `inventory_product.product_tag` | `product_tags` | Many-to-many join; maintain unique PK `(product_id, tag)`. |
| `inventory_product.product_additional_spec` | `product_additional_specs` | Additional specs per product. |

### 4.2 Key Constraints & Indexes

- UUID primary keys as per source schema (ULIDs allowed for new entries created via Inventory CRUD).
- Unique constraints on business identifiers (`sku`, `name`, path) identical to `all.sql` plus cross-service correlation keys.
- Composite indexes for frequent lookups: `(sku)`, `(category_id, publish_status, is_active)`, `(brand_id, is_active)`, plus a functional index on `lower(name)` to support case-insensitive sorting/filtering.
- Partition consideration: none in initial release; revisit after usage metrics.

### 4.3 Metadata Columns

Add the following columns to each table to support sync audits:

- `source_system` (`VARCHAR(32)`): default `CATALOG`.
- `source_event_id` (`VARCHAR(64)`): ID from Catalog event/outbox.
- `ingested_at` (`TIMESTAMP WITH TIME ZONE`, default `NOW()`).
- `last_synced_at` (`TIMESTAMP WITH TIME ZONE`).
- `checksum` (`VARCHAR(128)`): SHA-256 of canonical JSON for change detection.

Liquibase change set `inventory/V0005__product_projection.yaml` must create schemas, tables, indexes, triggers (see §5.3).

---

## 5. Phase 4 Change Specification (Safe Integration)

### 5.1 Objectives

- Enable Inventory Phase 4 components (reservation handlers, fulfillment listeners, replenishment services) to enrich responses/events with full product metadata without regressing existing functionality.
- Ensure Catalog → Inventory synchronization is idempotent, resilient, and observable.
- Provide deterministic behavior when data is incomplete or stale (fail-safe default outputs with "verification needed" flags).

### 5.2 Incremental Migration Strategy

1. **Create schema & tables** (`inventory_product`). No data mutation yet; run Liquibase changes in maintenance window.
2. **Deploy read-model repositories** returning empty results until ingestion starts.
3. **Feature flag gating**: Introduce `FEAT_INV_PRODUCT_PROJECTION`. Default OFF. When OFF (or when `inventory.product.module.enabled=false`), the service behaves as the current baseline and bypasses module wiring.
4. **Catalog event enhancements**: Extend existing Service Bus consumers to process enriched payloads when flag ON.
5. **Backfill job**: Implement one-off Spring Batch job to call Catalog REST `/api/v1/products?include=variants,images,tags,specs` (paginated) and populate tables. Job must be idempotent and record progress in `inventory_product.sync_checkpoint` table.
6. **Cutover**: Once backfill & continuous sync validated in staging, enable feature flag in canary environment.

### 5.3 Database Changes

- Liquibase change log `db/changelog/inventory/V0005__product_projection.yaml` includes:
  - `CREATE SCHEMA inventory_product`.
  - Table creations with columns from §4 plus metadata and audit triggers (`updated_at` auto-update).
  - Index creation statements matching source definitions.
  - Foreign keys with `ON DELETE CASCADE` where appropriate (variants/images/tags/specs).
  - `sync_checkpoint` table: `(id VARCHAR PK, last_processed_ulid VARCHAR, last_processed_at TIMESTAMPTZ)`.
  - `product_projection_audit` table capturing ingest failures (id ULID, payload JSONB, error_code, error_detail, occurred_at).

### 5.4 Application Layer Adjustments

- **Module isolation**: Implement all product-related components under `com.skishop.platform.inventory.product.*` packages (sub-packages `domain`, `application`, `infrastructure`). Expose functionality through interfaces registered via Spring configuration classes to keep a clean dependency direction from existing inventory modules. Avoid cross-package `@ComponentScan` leakage; wire through explicit configuration beans.
- **Repositories**: Implement Spring Data repositories under `com.skishop.platform.inventory.product.infrastructure.persistence` with query methods for SKU, category path, brand, publish status. Repositories must implement domain-facing ports to decouple persistence details.
- **Services**:
  - `ProductProjectionService`: CRUD-style operations for internal use, with caching integration (Redis key prefix `product:sku:{sku}` TTL 15m, invalidated on updates). Expose an interface `ProductProjectionPort` so future service extraction can provide a remote implementation.
  - `ProductSyncService`: orchestrates event ingestion, fallback REST fetch, checksum comparison, and transactional upsert logic (use `UPSERT` pattern with `excluded` values). Wrap Service Bus interactions behind `CatalogProductEventPort` for potential replacement with remote messaging adapters.
- **Event Consumers**: Extend `CatalogEventListener` to handle new event types. Listener should delegate to the product module via `ProductSyncInboundPort` rather than touching repositories directly, enabling later replacement with a remote command handler:
  - `Catalog.Product.Published`: create or update product and related records.
  - `Catalog.Product.Deleted`: mark `is_active = false`, propagate to caches, emit `Inventory.Product.Deactivated` event.
  - Ensure outbox for ingestion errors to `Inventory.Product.SyncFailed` (internal topic) for observability.
- **Existing Handlers**: Update `ReservationApplicationService`, `ReplenishmentSuggestionService`, and REST responses to fetch product name, category hierarchy, and brand for enriched payloads when flag ON via the `ProductReadFacade` interface. Provide fallback to basic SKU fields when data missing so removal of the embedded product module only requires swapping the facade implementation.

### 5.5 Resilience & Observability

- **Resilience4j Config**: Introduce dedicated circuit breaker, bulkhead, and retry for Catalog REST fallback (`catalogProductClient`). Default values:
  - Circuit breaker failure rate threshold 20%, sliding window 20 calls.
  - Retries: max 3, exponential backoff 200ms → 1s with jitter.
  - Timeouts: 2s per call.
- **Metrics**:
  - `inventory.product.sync.success.count`
  - `inventory.product.sync.failure.count{error}`
  - `inventory.product.projection.lag.seconds`
  - `inventory.product.cache.hit` / `miss`
- **Tracing**: Use OTel instrumentation with span attributes `productSku`, `sourceEventId`, `syncMode` (EVENT/BACKFILL/CRUD).
- **Logging**: Structured JSON logs include hashed actor IDs, event IDs, and checksums. PII-free.
- **Dashboards**: Update Grafana with product sync panels; add alert when `sync.failure.count` increases consecutively beyond threshold or lag > 300s.

### 5.6 Testing & Validation

- **Unit Tests**: Cover upsert merge logic, checksum comparisons, fallback resolution.
- **Component Tests**: Use Testcontainers with ephemeral PostgreSQL to verify multi-table transactions (product + variants/images/tags/specs) succeed and rollback on failure.
- **Contract Tests**: Validate compatibility with updated Catalog event schema via Pact. Ensure optional fields gracefully handled.
- **Integration Tests**: Simulate ingestion of historical backlog, check idempotency with repeated events.
- **Performance**: Run k6 scenario for 10 RPS ingestion while reservation endpoints maintain p95 < 400ms.

### 5.7 Deployment & Rollback

- Deploy Liquibase changes first (empty tables). Use maintenance toggle if necessary.
- Deploy application with feature flag OFF. Validate no regression.
- Run backfill job with `FEAT_INV_PRODUCT_PROJECTION=on` in isolated worker. Monitor metrics.
- Once data verified, enable feature flag in canary (1%) → 10% → 25% → 100% per release policy. Before each promotion step, execute the "New Product API" guardrails in `docs/runbooks/product-sync-dlq-replay.md#9-feature-flag-promotion-guardrails` and confirm Grafana/Azure alerts stay green. Rollback simply toggles flag OFF; database objects remain.
- Rollback scripts: Document steps to clear staging tables if irrecoverable; do **not** drop schema in production.

---

## 6. New Product CRUD Feature Specification

### 6.1 Goals

- Provide authenticated operations for managing product master data within Inventory, synchronizing changes back to Catalog via events while preserving Catalog authority.
- Empower operations team to perform rapid corrections (pricing, media, categorization) when Catalog service is unavailable, with conflict resolution workflow.

### 6.2 Functional Requirements

#### 6.2.1 APIs

All endpoints versioned under `/api/v1/inventory/products` and adhere to REST + Problem+JSON error responses.

| Method | Path | Description | Scopes |
| --- | --- | --- | --- |
| GET | `/` | Search products with filters (brand, category, subcategory, publish status, text search, price range) and pagination (supports sorting by price or name ascending/descending). | `inventory.product.reader` |
| GET | `/{productId}` | Retrieve full product (variants, images, tags, specs). | `inventory.product.reader` |
| POST | `/` | Create new product (ULID id, optional external id). | `inventory.product.writer` |
| PUT | `/{productId}` | Replace entire product aggregate. | `inventory.product.writer` |
| PATCH | `/{productId}` | Partial update (JSON Merge Patch) limited to safe fields (price, status, descriptions). | `inventory.product.writer` |
| DELETE | `/{productId}` | Soft-delete product (set `is_active=false`, `is_discontinued=true`). | `inventory.product.admin` |
| POST | `/{productId}/variants` | Add variant. | `inventory.product.writer` |
| PUT | `/{productId}/variants/{variantId}` | Update variant. | `inventory.product.writer` |
| DELETE | `/{productId}/variants/{variantId}` | Remove variant. | `inventory.product.writer` |
| POST | `/{productId}/images` | Add image. | `inventory.product.writer` |
| PUT | `/{productId}/images/{imageId}` | Update image metadata. | `inventory.product.writer` |
| DELETE | `/{productId}/images/{imageId}` | Remove image. | `inventory.product.writer` |
| PUT | `/{productId}/tags` | Replace tags list idempotently. | `inventory.product.writer` |
| PUT | `/{productId}/specs` | Replace additional specs map idempotently. | `inventory.product.writer` |

Additional endpoints may be added for bulk operations but must batch by 100 items max.

#### 6.2.2 Request/Response Contracts

- All request bodies validated using Jakarta Bean Validation. Provide OpenAPI documentation with schemas referencing enumerations for `material`, `ski_type`, `difficulty_level`, `flex`, `publish_status`.
- Responses include metadata fields (`sourceSystem`, `catalogVersion`, `ingestedAt`, `checksum`) for traceability.
- Pagination: use `limit` (<=100) + `cursor` per policy. Search endpoint accepts query parameters `brandId`, `categoryId`, `subcategoryId`, `publishStatus`, `q` (name/description contains), `priceMin`, `priceMax`, and `sort=price|name` with optional `direction=asc|desc` (defaults: sort by relevance, direction ascending when applicable).
- Idempotency: Mutating endpoints require `Idempotency-Key` header stored in Redis for 30 minutes (reuse existing idempotency service).

#### 6.2.3 Business Rules

- `sku` unique across service (case-insensitive). Enforce via constraint and preflight check.
- Category must exist and be active; use `inventory_product.category` lookups.
- Brand must exist and active.
- Publish status transitions: `DRAFT` → `PUBLISHED`, `PUBLISHED` → `DISCONTINUED`. Validations enforced in domain service.
- Price rules: `sale_price <= base_price`; `cost_price <= base_price`.
- When product created or updated via Inventory, emit `Inventory.Product.Updated` event with `source="INVENTORY"` so Catalog can reconcile. Include `change_set` describing fields altered.
- Soft delete triggers `Inventory.Product.Deactivated` event and sets `is_featured=false`.
- Variant operations adjust `stock_quantity` default to 0 unless provided.
- Primary image enforced: exactly one `is_primary=true` per product.

### 6.3 Architecture & Components

- **Module boundaries**: Introduce a dedicated Spring `@Configuration` module (`ProductModuleConfiguration`) wiring controllers, services, and repositories via interfaces. All outbound dependencies (DB, Service Bus, Redis) must be accessed through adapter classes inside `product.infrastructure`, ensuring the rest of Inventory interacts only through `product.api` interfaces.
- **Controllers** under `com.skishop.platform.inventory.product.api` for request mapping. Controllers call application services through interfaces to support future HTTP gateway delegation.
- **Application Services** (`ProductCommandService`, `ProductQueryService`) orchestrating validation, transactions, and event emission. `ProductQueryService` must expose filter and sort capabilities for price, category/subcategory, and name, while delegating to repository specifications/criteria. Expose them via interfaces `ProductCommandPort` / `ProductQueryPort`.
- **Domain Validators** encapsulate rules (category/brand existence, pricing constraints, publish status transitions) inside `product.domain.validation`, enabling reuse by a standalone Product-Service.
- **Repositories** reuse tables from §4 with transaction-scoped operations. Persistence adapters must implement `ProductRepositoryPort`, `ProductVariantRepositoryPort`, etc., facilitating later swap with REST/gRPC clients.
- **Messaging**: extend Outbox to support product events. New event types: `Inventory.Product.Created`, `Inventory.Product.Updated`, `Inventory.Product.Deactivated`, `Inventory.Product.VariantChanged`. All published to topic `inventory.product.v1` with schema versioning and signature headers. Encapsulate publishing logic in `ProductEventPublisher`, exposing `ProductEventPort`.
- **Catalog Sync**: when Inventory-originated change occurs, enqueue command to Catalog via Service Bus command queue `catalog.product.command.v1` (payload includes diff). Implement Resilience4j on command publisher (retry 3, backoff) and DLQ handling. Wrap command publishing in an interface `CatalogCommandGateway` that can be reimplemented in a dedicated Product-Service.
- **Caching**: clear `product:sku:{sku}` and `product:list:{cursor}` caches on mutation. Cache invalidation must be triggered through `ProductCachePort` to keep caching concerns replaceable.

### 6.4 Security & Compliance

- Enforce OAuth scopes as per §6.2.1. Map Entra roles: `InventoryProductReader`, `InventoryProductWriter`, `InventoryProductAdmin`.
- Audit log entries (`inventory_audit` table) capturing actor hash, action, resource id, before/after checksum, trace id.
- Rate limiting: 100 writes/min per client for CRUD endpoints using API Gateway configuration (`Bucket4j`).
- Input sanitization: reject HTML tags in descriptions longer than permitted, enforce allowed protocols for URLs (`https` only).
- Secrets: use Key Vault references for Catalog command queue credentials.

### 6.5 Observability & Metrics

- Micrometer timers: `inventory.product.api.latency{operation}`.
- Counters: `inventory.product.api.error{operation,status}`.
- Gauge: `inventory.product.shadow.count` (records not yet acknowledged by Catalog).
- Tracing: annotate spans with `productId`, `sku`, `changeType`.
- Logs: structured JSON with hashed actor id, `idempotencyKey`, `changeSet`. No raw PII.

### 6.6 Testing Strategy

- **Unit Tests**: domain validators (price, publish transitions), service logic, mapper conversions.
- **Component Tests**: Controller tests (WebMvcTest) verifying JSON contracts, Problem+JSON errors, and correct filtering/sorting semantics for price and name.
- **Integration Tests**: Testcontainers verifying transaction atomicity across product + child tables; ensure outbox entry persisted with product changes.
- **Contract Tests**: AsyncAPI schema validation for product events; consumer-driven tests with Catalog team.
- **Performance Tests**: k6 scenario for CRUD endpoints (50 rps reads, 10 rps writes) ensuring p95 < 350 ms.
- **Chaos Tests**: simulate Catalog command queue outage → ensure DLQ + retry behavior documented.

### 6.7 Deployment Plan

1. Deploy Phase 4 adjustments (with feature flag) first (§5).
2. Roll out CRUD controllers with endpoints disabled via new feature flag `FEAT_INV_PRODUCT_CRUD`.
3. Conduct staging validation, run backfill, confirm Catalog acknowledges Inventory-originated events.
4. Enable write endpoints for internal admins (1%) → general availability after 1 week of stable operations.
5. Update API documentation (`openapi/inventory-management-service.v1.yaml`) and share with downstream teams.

### 6.8 Runbooks & Documentation

- Update `docs/phase4-readiness-checklist.md` with product sync validation steps.
- Create new runbooks:
  - `runbooks/product-sync-recovery.md`
  - `runbooks/product-crud-dlq.md`
  - `runbooks/product-cache-invalidation.md`
- Document sample API workflows (create product, add variant, publish, deactivate) with curl examples in README.

---

## 7. Risks & Mitigations

| Risk | Impact | Mitigation |
| --- | --- | --- |
| Inconsistent data between Catalog and Inventory projections | Incorrect stock visibility | Checksums, sync lag alerts, DLQ replay tooling, manual reconciliation runbook |
| CRUD writes diverge from Catalog rules | Data integrity issues | Shared validation library, contract tests, Catalog command acknowledgement with compensating actions |
| Performance degradation during bulk sync | Reservation SLA breach | Run backfill outside peak hours, throttle ingestion, monitor DB load, use SKIP LOCKED in outbox |
| Unauthorized access to CRUD APIs | Compliance breach | Strict RBAC scopes, API Gateway rate limiting, audit logs |
| Cache staleness | UI mismatches | TTL controls, explicit invalidation on mutations, health checks |

---

## 8. Acceptance Criteria Summary

1. Liquibase `V0005__product_projection` applied without errors; tables populated after backfill.
2. Phase 4 flows (reservations, fulfillment) enrich payloads with product metadata when flag ON, fallback gracefully when OFF.
3. Product sync metrics and dashboards operational; alerts triggered on induced failure.
4. CRUD endpoints pass automated and manual test suites, enforce security scopes, and produce correct event outbox entries.
5. Catalog acknowledges Inventory-originated updates within SLA (≤ 2 minutes) or DLQ workflow captures discrepancy.
6. Documentation and runbooks updated, reviewed, and approved by operations and architecture teams.

---

## 9. Future Extraction Readiness Plan

To keep a clear path toward a standalone Product-Service, the implementation must satisfy the following guardrails:

1. **Schema Isolation**: maintain all product tables inside the `inventory_product` schema. No cross-schema joins with inventory ledger tables; access occurs via repositories that can be remapped to a remote service.
2. **API Surface Contracts**: document `ProductReadFacade`, `ProductCommandPort`, and related interfaces in `product.api` package with JavaDoc describing expected behavior. These interfaces will become the public contract if the module is extracted.
3. **Configuration Toggle**: externalize wiring of product module behind configuration property `inventory.product.module.enabled` (default true). When set to false, Inventory must fall back to thin DTOs retrieved from Catalog, proving that the rest of the system can function without the embedded product module.
4. **Event Versioning Strategy**: align event schemas with AsyncAPI documentation that can be adopted unchanged by a future service. Maintain backward-compatible evolution rules within the product module.
5. **Integration Tests as Contract**: add test suite `ProductModuleDecouplingIT` validating that product interactions occur strictly through module interfaces. Tests should fail if other packages directly reference infrastructure classes.
6. **Operational Independence**: provide helm/manifest overlays that allow disabling product migrations and batch jobs independently. This ensures a migration path where a dedicated Product-Service owns migrations while Inventory consumes remote APIs.
7. **Metrics & Logs Namespacing**: prefix all product-related metrics and loggers with `product.` so they can be transferred or filtered when ownership changes.

These measures should be reviewed quarterly. Any violation requires an ADR explaining why the boundary was crossed and how it will be restored.

## 10. Open Questions & Follow-Up

1. **Catalog Acknowledgement Protocol**: Decide between event-based ACK or REST callback; default assumption is Service Bus command reply within 2 minutes. Track outcome in ADR.
2. **Search/Indexing Integration**: Determine if new product data must sync to Azure Cognitive Search via Inventory or remain Catalog responsibility.
3. **Pricing Governance**: Align with PricingPromotion service to ensure price edits respect pricing rules; may require additional event handshake.
4. **Future Phase**: Evaluate GraphQL exposure for aggregated product + inventory data (Phase 5 candidate).

All open items require resolution before activating `FEAT_INV_PRODUCT_CRUD` in production.
