# Delivery Service Implementation Plan

This roadmap sequences delivery of the Delivery Service defined in `design-docs/09-Delivery-Service.md`, adhering to platform guardrails in `design-docs/ski-shop-spec.md`, legacy conventions in `OLD/00-CONVENTIONS.md`, and supporting ADRs (`ADR-0004`, `ADR-0007`, `ADR-0008`, `ADR-0009`). Each phase composes incremental capabilities, starting with shipment ledger ingestion and culminating in fully resilient, compliant, and observable fulfillment operations ready for seasonal peaks.

## Guiding Principles

- **Shipment ledger integrity:** Persist shipment, package, booking, and pickup aggregates atomically with transactional outbox so `Fulfillment.*` events never drift from the source of truth.
- **Resilient integrations:** Wrap carrier, locker, warehouse, and routing adapters with Resilience4j timeouts, retries, circuit breakers, and bulkheads to prevent cascading failures during partner incidents.
- **Privacy & security by default:** Hash customer identifiers outside PostgreSQL, encrypt sensitive columns, enforce Entra ID scopes/RBAC, and source secrets exclusively from Azure Key Vault.
- **Feature-flagged experimentation:** Gate new carriers, locker programs, and repair consoles behind flags (`FEAT_FULFILL_LOCKER`, `SAFE_FULFILL_ALT_CARRIER`, `SAFE_DELIVERY_READ_ONLY_MODE`) with telemetry guardrails and rollback plans.
- **Observability as contract:** Emit golden signals (`fulfillment.shipment.create.latency`, `fulfillment.outbox.dispatch.lag`, `fulfillment.carrier.api.failure_rate`, `fulfillment.pickup.capacity.utilization`) and stitch traces across REST, Service Bus, and webhooks before expanding scope.

## Phase 1 – Service Bootstrap & Shipment Ledger Foundation

### Objectives

- Establish Spring Boot 3.5.x service skeleton with shared starters, security filters, Resilience4j defaults, and CI governance.
- Deliver baseline PostgreSQL schema (`shipment`, `package_item`, `outbox_message`, `shipment_event`) plus Liquibase migrations with ULIDs, encrypted columns, and forward-only scripts.
- Ingest core events (`Order.Shipment.Requested`, `Inventory.Allocation.Confirmed`) to build shipment aggregates, persist outbox placeholders, and expose minimal health instrumentation.

### Key Activities

- Scaffold Maven module pinned to platform BOM, enable Spotless/Checkstyle, OWASP dependency check, Sonar gates, GitHub Actions pipeline, and container image build.
- Provision local Docker Compose (PostgreSQL 16, Redis 7.2, Azurite Service Bus) with onboarding guide explaining managed identity, Key Vault secrets, and App Configuration flags.
- Implement `Shipment`, `PackageItem`, repositories with optimistic locking; craft Liquibase scripts (`V1__delivery_core.sql`) applying ULID helpers, encrypted columns, indexes, and outbox table.
- Build Service Bus consumers for `Order.Shipment.Requested` and `Inventory.Allocation.Confirmed`, mapping to `ShipmentApplicationService` to persist aggregates and enqueue outbox rows (no dispatcher yet).
- Wire structured logging filters that hash order/customer identifiers; expose `/actuator/health`, `/actuator/info`, and custom `/internal/health/outbox` endpoint for ingestion checks.
- Add unit/slice tests for repositories, event listeners, Liquibase application; document smoke setup instructions.

### Deliverables

- Running service skeleton with CI green, container image published to dev registry, baseline OpenAPI stub for internal health endpoints.
- Liquibase migrations establishing shipment ledger tables, outbox schema, optimistic locking columns, and core indexes.
- Developer onboarding doc detailing local stack, secret retrieval, and test execution.

### Exit Criteria

- Sample Service Bus replay seeds shipments and writes outbox rows visible via health endpoint.
- Security baseline review confirms TLS defaults, Entra ID resource server wiring, and absence of PII in logs.
- Outbox table populated and ready for dispatcher work in Phase 2.

## Phase 2 – Core Command APIs, Routing MVP & Event Publication

### Objectives

- Deliver RESTful shipment command/query APIs (`POST /shipments`, `POST /shipments/{id}/labels`, `GET /shipments/{id}`) with idempotency, Problem+JSON errors, and RBAC enforcement.
- Integrate Routing and Carrier booking adapters (sandbox only) with Langchain-free heuristics, enabling label booking MVP and Redis projection cache.
- Implement transactional outbox dispatcher publishing `Fulfillment.Shipment.Created` and `Fulfillment.Shipment.LabelGenerated` events with HMAC signatures and AsyncAPI contracts.

### Key Activities

- Extend schema with `carrier_booking`, `pickup_window` placeholders, `shipment_event` ledger, `pickup_location_capacity`, plus Redis projection structures and TTL policies.
- Implement `ShipmentApplicationService`, `RoutingDomainService`, `CarrierBookingService` (sandbox adapter), `MilestoneProjectionService`, with Resilience4j timeouts (1.5s booking), retries (100/300/700ms), and circuit breakers per carrier.
- Build REST controllers validating `Idempotency-Key`, `If-Match` headers, Entra ID scopes (`delivery.write`, `delivery.read`); produce OpenAPI 3.1 definitions and sample Problem+JSON responses.
- Implement outbox dispatcher using virtual threads, `FOR UPDATE SKIP LOCKED`, Micrometer metrics, Service Bus publisher with schema validation; author AsyncAPI spec for outgoing events and consumer contract tests.
- Create Redis projection updater and health checks; integrate Testcontainers (PostgreSQL, Redis, Azurite Service Bus) to test end-to-end create → label → event publication flow.
- Document runbook for sandbox carrier credential bootstrap, fallback activation, and dispatcher monitoring.

### Deliverables

- Fully functional shipment creation + label booking MVP returning tracking numbers (mocked) and emitting fulfillment events.
- OpenAPI/AsyncAPI artifacts versioned and shared with Sales, Notification, Analytics teams for contract alignment.
- Integration tests covering idempotent create, label booking fallback, Redis projection refresh, outbox dispatch success/failure paths.

### Exit Criteria

- k6 smoke (checkout -> shipment create) meets p95 ≤ 1.2s; fallback path logs `SAFE_FULFILL_ALT_CARRIER` usage when carrier adapter disabled.
- Fulfillment events validated in Service Bus dev namespace with signature verification and schema regression tests passing.
- Redis projections reflect shipment status within 500ms of event, confirmed via synthetic API probe.

## Phase 3 – Pickup & Exception Workflows, Saga Participation & External Integrations

### Objectives

- Enable full pickup orchestration (locker/store) with `PickupApplicationService`, QR check-in APIs, capacity management (`/api/v1/pickups/...`) and Redis-backed projections.
- Integrate Payment capture, Support escalation, Notification DLQ consumers, and carrier webhooks to drive shipment status transitions, exception classification, and saga coordination with Sales/Inventory.
- Introduce Exception domain logic, compensation recommendations, and publish remaining events (`Fulfillment.Shipment.Picked`, `Fulfillment.Shipment.InTransit`, `Fulfillment.Shipment.Delivered`, `Fulfillment.Shipment.ExceptionRaised`).

### Key Activities

- Flesh out `pickup_window`, `pickup_location_capacity` tables, Redis Lua scripts for atomic capacity updates, locker adapter clients with feature flag gating (`FEAT_FULFILL_LOCKER`).
- Implement consumers for `Payment.Payment.Captured`, `Order.Shipment.Cancelled`, `Support.Case.Escalated`, `Notification.Message.DeadLettered`; ensure idempotency, fraud hold logic, and saga callbacks to Sales.
- Build carrier webhook ingestion endpoints verifying HMAC signatures, deduplicating via Redis idempotency keys, updating shipment timeline, publishing corresponding events.
- Implement `ExceptionDomainService`, Support escalation integration, compensation plan generation, and Notification triggers; extend AsyncAPI contracts with new event types.
- Add CQRS read models for shipment event timelines, pickup availability, and exception dashboards; expose secured admin APIs for projection rebuilds.
- Expand integration tests (Testcontainers + WireMock) covering pickup reservation/reschedule, carrier webhook → event pipeline, cancellation compensation, Support escalation.
- Update documentation for locker onboarding, exception management, saga troubleshooting, and feature flag rollout.

### Deliverables

- Pickup flows (reserve, check-in, complete, reschedule) operational with locker adapter, capacity safeguards, and BFF-ready projections.
- Complete Fulfillment event catalog emitted with schema validation and consumer contract tests (Sales, Support, Notification, Analytics).
- Exception handling pipeline producing Support cases, compensation hints, and Notification hooks; runbooks for damaged/delayed shipments drafted.

### Exit Criteria

- Dark launch (≤5% traffic) of pickup flow shows successful QR journeys and locker releases in staging; feature flag rollback verified.
- End-to-end saga (Sales request → carrier label → delivery/pickup completion) passes integration tests and synthetic probes without DLQ growth.
- Support escalation scenario automatically opens case and emits `Fulfillment.Shipment.ExceptionRaised` with correct payload, observed by downstream stubs.

## Phase 4 – Resilience, Observability, Safety Automation & Chaos Readiness

### Objectives

- Harden resilience envelopes for all adapters (carrier, locker, WMS, Service Bus) with tuned retries, bulkheads, thread pools, rate limits, and fallback routes.
- Complete observability stack: dashboards, alerts, synthetic probes, OpenTelemetry instrumentation, structured logging, trace propagation, and safety automation toggles.
- Implement repair utilities, DLQ replay, and automated responses for negative signals (carrier outage, pickup capacity saturation, safety breach).

### Key Activities

- Tune Resilience4j policies per dependency (timeouts, circuit breaker thresholds, bulkhead pools, rate limiters); instrument fallback usage metrics and feature flag toggles.
- Emit Micrometer metrics `fulfillment.shipment.create.latency.p95`, `fulfillment.carrier.api.failure_rate`, `fulfillment.outbox.dispatch.lag.p95`, `fulfillment.pickup.capacity.utilization`, `fulfillment.shipment.exception.rate`, `delivery.outbox.heartbeat`.
- Build Grafana dashboards (carrier health, shipment latency, pickup utilization, exception trends) and Azure Monitor workbooks with Kusto queries; configure PagerDuty/Teams alerts matching runbooks (§14).
- Implement synthetic probes (carrier label smoke, Service Bus contract probe, pickup check-in rehearsal, outbox heartbeat) and integrate results into CI/nightly jobs.
- Deliver repair tooling: secured CLI/API for `replayOutbox`, `rebuildProjection`, `reconcileShipment`, with dual-approval workflows and audit logging.
- Enhance structured logging with hashed identifiers, correlation IDs, and sanitized payload fields; ensure 100% trace sampling for create/exception flows, 25% for baseline.
- Run chaos drills (Toxiproxy) injecting carrier latency, Service Bus throttling, Redis outage; capture recovery metrics, update residual risk registry, and finalize incident response templates.

### Deliverables

- Committed observability assets (dashboards, alerts, probes) and safety automations toggling `SAFE_FULFILL_ALT_CARRIER` / `SAFE_DELIVERY_READ_ONLY_MODE` based on telemetry.
- Chaos experiment reports demonstrating recovery within SLOs, with remediation follow-ups filed.
- Updated runbooks for carrier outage, outbox backlog, pickup desync, and safety breaches validated via tabletop exercises.

### Exit Criteria

- Chaos drills and synthetic probes pass acceptance thresholds (latency recovered <15 min, outbox backlog cleared <5 min, safety toggle executed automatically).
- Alert pipelines verified end-to-end (test incidents reach PagerDuty/Teams, runbooks referenced) and operations sign-off granted.
- Logs/traces reviewed for privacy compliance; security approves repair tooling access controls and audit coverage.

## Phase 5 – Production Hardening, Compliance Sign-off & Progressive Rollout

### Objectives

- Validate performance (1.5× peak), security, DR, and compliance readiness; finalize documentation/training for Logistics, Support, Marketing, Analytics stakeholders.
- Execute progressive rollout (dev → test → stage → prod, 1% → 10% → 25% → 50% → 100%) with rollback rehearsals, telemetry checkpoints, and cost monitoring.
- Close outstanding ADR follow-ups, residual risks, and governance tasks related to AI, data retention, and carrier onboarding.

### Key Activities

- Run k6/Gatling load tests for shipment create, label booking, pickup check-in, and carrier webhook ingestion at 1.5× projected peak; tune HikariCP, executor sizing, Redis TTLs, queue batch sizes.
- Conduct security assessments: penetration test, threat modeling (carrier spoofing, locker abuse), dependency/Trivy scan, Key Vault rotation drill, event signing rotation; log findings and mitigation commitments in `SECURITY_EXCEPTIONS.md` if needed.
- Rehearse disaster recovery: PostgreSQL PITR restore, Redis snapshot recovery, Service Bus failover, carrier adapter regional failover, vector to Synapse analytics pipeline verification; update DR runbook cadence.
- Prepare release collateral: API consumer guide, event schemas, observability how-to, feature flag rollout plan, Support escalation matrix, warehouse playbooks, compliance evidence binder.
- Execute progressive rollout with feature flag governance, shadow mode comparisons, and rollback drill at 10% stage; monitor golden signals and cost metrics (carrier spend, queue utilization).
- Compile production readiness dossier summarizing performance, security, DR, safety, residual risks with owners and review dates; secure approvals from product, operations, compliance, security, and finance.

### Deliverables

- Production readiness report and release notes distributed to cross-functional teams; runbooks and training materials archived in knowledge base.
- Completed rollout with monitoring evidence, rollback rehearsals, and analytics reconciliation variance <0.5%.
- Residual risk registry updated with mitigation plans, review dates, and accountable owners.

### Exit Criteria

- All critical/blocking findings resolved; medium risks documented with remediation timelines; compliance sign-off obtained.
- Progressive rollout completes without SEV incidents; rollback drill validated; telemetry dashboards show steady-state SLO compliance.
- Operations acceptance granted and post-launch monitoring plan scheduled.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, Liquibase baseline applied, ingestion consumers persisting shipments + outbox rows, security baseline checklist complete | Public APIs, routing/label MVP, outbox dispatcher |
| G2 (→ Phase 3) | Command/query APIs passing integration tests, outbox dispatcher publishing events with schema approval, Redis projections operational | Pickup workflows, carrier webhooks, saga integrations |
| G3 (→ Phase 4) | Pickup & exception flows dark-launched, full event catalog validated, admin tooling secured, AsyncAPI contracts signed off | Resilience hardening, observability/chaos, safety automation |
| G4 (→ Phase 5) | Observability assets live, chaos drills completed, alerts firing successfully, repair tooling audited | Performance/security/DR validation, production rollout |
| Production Launch | Load/security/DR tests passed, rollout/rollback plan approved, compliance & finance sign-offs recorded, residual risks documented | General availability |

Critical dependencies: Azure Service Bus topics & schema registry, Sales/Inventory/Payment/Support event availability, Redis enterprise namespace, carrier sandbox credentials & contracts, locker/warehouse API integrations, Azure Maps routing quotas, Key Vault secrets, App Configuration feature flags, Analytics ingestion pipelines, and operational staffing for wave picking and support escalation.

## References

- `design-docs/09-Delivery-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- ADRs: `ADR-0004-virtual-partitioning-strategy-hot-skus.md`, `ADR-0007-multi-gateway-routing-and-failover.md`, `ADR-0008-event-signing-rollout.md`, `ADR-0009-data-anonymization-strategy.md`
