# Inventory Management Service Implementation Plan

This roadmap sequences the delivery of the Ski Shop Inventory Management Service described in `design-docs/03-Inventory-Management-Service.md`, ensuring alignment with the platform architecture in `design-docs/ski-shop-spec.md`. Five phases incrementally introduce functionality, resilience, and governance until the service satisfies all specification requirements.

## Guiding Principles

- **Protect the stock ledger:** The inventory database is the source of truth; every change must be transactional, auditable, and replicated via the outbox pattern.
- **Prevent oversell at every iteration:** Reservation policies, TTL enforcement, and safety stock guardrails evolve alongside functional scope to avoid regressions.
- **Observability and resilience baked in:** Metrics, tracing, and chaos readiness arrive early, with maturity growing as capabilities expand.
- **Specification compliance:** Each phase references the detailed design, ADR guardrails, and platform conventions to keep APIs, events, and data governance consistent.

## Phase 1 – Platform Bootstrap & Read-Only Stock Projections

### Objectives

- Establish service scaffolding using the shared Maven BOM, platform starter, and CI governance.
- Deliver minimal read APIs for stock summaries leveraging PostgreSQL schema and Redis projection cache.
- Wire base integrations (Liquibase migrations, Redis, Azure Service Bus placeholders) and establish stubbed events.

### Key Activities

- Generate Spring Boot 3.5.6 project with Java 21, Spotless, Checkstyle, OWASP dependency check, and GitHub Actions pipeline.
- Define Liquibase baseline migrations for `stock_item`, `stock_snapshot`, `bundle`, and `outbox_event` tables with ULID identifiers and audit columns.
- Implement read-only controllers (e.g., `GET /api/v1/inventory/stock-items/{sku}`, `GET /api/v1/inventory/availability`) backed by repositories and Redis projections.
- Configure application profiles (local/dev/test) with Azure App Configuration, Key Vault references, and feature flag scaffolding (`FEAT_INV_PRIORITY_RULES`).
- Add Problem+JSON error handling, idempotency middleware stubs, and OpenAPI documentation for read endpoints.
- Stand up local developer stack (Docker Compose: PostgreSQL, Redis, Azurite Service Bus) and validate unit/slice tests with Testcontainers.

### Deliverables

- Source repository with CI pipeline passing lint/unit gates and publishing OpenAPI contract.
- Liquibase migration scripts with onboarding documentation for local environments.
- Read-only APIs serving stock summaries with Redis caching and cache invalidation hooks.

### Exit Criteria

- CI pipeline green for lint/unit stages; secrets validated through Key Vault placeholders.
- Manual smoke test via API Management reaching read endpoints with successful responses.
- Security review approves baseline configuration (TLS, managed identities, no PII leakage).

## Phase 2 – Reservation Ledger & Outbox Eventing Core

### Objectives

- Implement reservation lifecycle APIs (create, confirm, release, fetch) with optimistic locking and transactional integrity.
- Introduce transactional outbox publisher emitting `Inventory.Stock.*` events to Azure Service Bus topics.
- Enforce idempotency using Redis ledger and integrate basic safety stock checks to prevent oversell.

### Key Activities

- Extend schema with `reservation`, `reservation_history`, and reservation-specific outbox metadata.
- Build `ReservationApplicationService`, allocation domain services, and repositories enforcing per-SKU/warehouse locking and safety stock constraints.
- Implement REST endpoints: `POST /reservations`, `PATCH /reservations/{id}/confirm`, `PATCH /reservations/{id}/release`, `GET /reservations/{id}` with Problem+JSON errors.
- Configure outbox dispatcher (synchronous) publishing to Service Bus topics (`inventory.reservation.v1`, `inventory.stock.v1`) in dev/test environments.
- Add contract tests (Spring Cloud Contract/Pact) covering reservation APIs and event schema regression suites.
- Execute k6 smoke tests for reservation flows and provide Postman/VS Code collections for downstream teams.

### Deliverables

- Functional reservation endpoints with persistence, idempotency enforcement, and outbox-driven event publication.
- Service Bus infrastructure templates (Terraform/Bicep overlays) provisioning topics/subscriptions for Sales, Delivery, Analytics consumers.
- Updated OpenAPI spec and AsyncAPI schemas for emitted events, stored in repo with review checklist.

### Exit Criteria

- Reservation smoke test p95 latency < 300 ms (dev), no oversell detected in synthetic scenarios.
- Outbox dispatcher publishes events successfully; downstream mock consumer validates schema compatibility and idempotency.
- Internal security review completes RBAC and header validation for reservation APIs.

## Phase 3 – Catalog Integration, Bundles & Safety Stock Intelligence

### Objectives

- Consume Catalog events to seed/update stock records, bundle compositions, and projections.
- Deliver stock adjustment APIs, safety stock management, and replenishment suggestion workflows.
- Implement bundle availability calculations and shortage alerts per the specification.

### Key Activities

- Build Service Bus consumers for `Catalog.Product.Published` and `Catalog.Product.Updated` initializing stock/bundle data and updating Redis projections.
- Implement `POST /inventory/stock-adjustments`, `PUT /inventory/safety-stock/{sku}`, `GET /inventory/replenishment-suggestions`, and bundle APIs with audit logging and RBAC scopes.
- Develop `BundleAvailabilityService` and validation pipelines that ensure component availability before reservation acceptance.
- Add scheduled jobs (Spring Batch/Quartz) for reservation expiry sweeps, safety stock audits, and replenishment suggestion generation.
- Write unit/component/integration tests for catalog ingestion, bundle calculations, and adjustment workflows, including negative cases and auditing expectations.
- Document runbooks for catalog sync failures, bundle shortages, and safety stock adjustments.

### Deliverables

- Catalog ingestion consumers with replay protection and monitoring hooks.
- Fully functional adjustment, safety stock, bundle APIs, and replenishment suggestion outputs.
- Updated OpenAPI/AsyncAPI documentation covering new endpoints/events, plus operator guides for audits and adjustments.

### Exit Criteria

- Automated test coverage ≥ 85% for catalog ingestion, bundle logic, and safety stock domain modules.
- Compliance review confirms audit logging, masking of actor identifiers, and adherence to data governance rules.
- Staging demo showing catalog event ingestion, bundle availability updates, and replenishment suggestion generation.

## Phase 4 – Cross-Domain Integrations, Resilience & Observability

### Objectives

- Integrate with Sales, Delivery, Support, and Analytics via inbound/outbound events, ensuring saga coordination and idempotency.
- Harden resilience with Resilience4j policies, chaos testing, DLQ handling, and fallback strategies for query APIs.
- Deliver comprehensive observability (Micrometer metrics, OpenTelemetry traces, structured logging) and operational dashboards.

### Key Activities

- Implement consumers for `Order.Order.Created`, `Order.Order.Canceled`, `Order.Order.ShipmentPartiallyFulfilled`, `Delivery.Shipment.Delivered`, and `Return.RMA.Created` with saga correlation.
- Configure Resilience4j retry/circuit/bulkhead policies for database, Redis, Service Bus, and catalog fallback clients; add cached read fallbacks for availability API.
- Enhance outbox publisher with `FOR UPDATE SKIP LOCKED`, DLQ replay tooling, and alerting for backlog thresholds.
- Instrument service with Micrometer metrics (e.g., `inventory.reservation.ttl_expired.count`, `inventory.stock.adjustment.delta`, `inventory.bundle.shortage.rate`), traces, and structured JSON logs (hashed actor IDs).
- Build Grafana dashboards, Azure Monitor alerts, PagerDuty escalation, and synthetic monitors for reservation create/confirm flows.
- Execute chaos experiments using ToxiProxy (database latency, Service Bus outage) and document mitigations in runbooks.

### Deliverables

- Operational dashboards, alert policies, and synthetic monitoring scripts committed to observability repo.
- DLQ replay CLI/tooling with documentation and runbooks for event backlog recovery.
- Nightly chaos test suite integrated into CI/CD gating and reporting.

### Exit Criteria

- Chaos drills demonstrate recovery within target RTO (≤ 5 minutes for Service Bus disruptions) and no data integrity loss.
- Observability SLOs defined and alerts validated across golden signals; evidence captured.
- Integration tests pass in staging with real upstream/downstream event flows active.

## Phase 5 – Production Hardening, Compliance & Release Readiness

### Objectives

- Validate performance, security, disaster recovery, and operational readiness before production launch.
- Complete documentation, governance artifacts, and handover to operations with training.
- Execute progressive rollout with monitoring, rollback rehearsals, and residual risk tracking.

### Key Activities

- Run full load test (1.5× projected peak orders/reservations) verifying p95 API < 400 ms, DB pool stability, Redis hit ratio, and Service Bus throughput.
- Conduct penetration test, threat modeling, and compliance audits (SOX/SOC2), addressing findings and documenting residual risks with review dates.
- Perform backup/restore drills for PostgreSQL, Redis, and Service Bus; finalize DR runbooks and schedule quarterly validations.
- Prepare release collateral: ADR updates, API consumer guides, feature flag rollout plan, support playbooks, and onboarding materials.
- Execute canary deployment (1% → 10% → 25% → 100%) with feature flags; monitor fallback rates and complete rollback rehearsal.
- Deliver operations training sessions, finalize escalation matrix, and schedule recurring chaos/DR exercises post-launch.

### Deliverables

- Production readiness report summarizing performance, security, DR results, and residual risk decisions.
- Final runbooks (incident response, DLQ handling, catalog replay, safety stock adjustment, feature flag toggles) approved by operations and security.
- Signed release notes and go-live checklist approved by product, operations, and compliance stakeholders.

### Exit Criteria

- All critical findings resolved; remaining risks documented with mitigation timelines.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback drill successful.
- Operations sign-off received; monitoring dashboards verified under live traffic with established KPIs.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, read APIs functional, Liquibase baseline approved, security baseline review complete | Reservation lifecycle development |
| G2 (→ Phase 3) | Reservation APIs/events operational, outbox stable, contract tests signed, idempotency verified | Catalog integration and safety stock features |
| G3 (→ Phase 4) | Catalog ingestion, bundle logic, safety stock workflows validated, compliance review passed | Cross-domain integrations & observability |
| G4 (→ Phase 5) | Resilience policies, observability dashboards, chaos tests, and integration flows validated | Production hardening and rollout |
| Production Launch | Load/pen tests, DR rehearsal, ops handover approvals, residual risk log accepted | General availability deployment |

Dependencies span platform shared modules (Maven BOM, policy libraries), infrastructure readiness (Service Bus namespace, Redis clusters, Azure Monitor workspaces), and downstream consumers prepared to process `Inventory.*` events.

## References

- `design-docs/03-Inventory-Management-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
