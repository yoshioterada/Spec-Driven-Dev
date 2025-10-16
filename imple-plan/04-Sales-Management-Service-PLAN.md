# Sales Management Service Implementation Plan

This roadmap sequences the work required to implement the Ski Shop Sales Management Service described in `design-docs/04-Sales-Management-Service.md` while honoring the platform baseline in `design-docs/ski-shop-spec.md` and shared governance in `OLD/00-CONVENTIONS.md`. Each phase delivers deployable value, deepens order orchestration capabilities, and reinforces the service's security, resiliency, and compliance obligations.

## Guiding Principles

- **Saga-first reliability:** Prioritize transactional outbox, saga orchestration, and compensating actions so order state never diverges from payment, inventory, or delivery services.
- **Defense in depth:** Enforce idempotency, audit logging, privacy masking, and feature flag safety nets before expanding functionality or traffic.
- **Observable operations:** Instrument golden signals, structured logs, and actionable alerts alongside each capability to meet SLOs and runbook expectations.
- **Specification fidelity:** Map scope to the design spec and ADRs, ensuring every API, event, and data contract remains backward compatible and governed.

## Phase 1 – Platform Bootstrap & Minimal Order Ledger

### Objectives

- Establish Spring Boot service skeleton aligned with Maven BOM, platform starters, and CI governance gates.
- Deliver foundational order ledger with Liquibase migrations for `order_header`, `order_line`, and `outbox_event` tables using ULIDs and audit columns.
- Expose minimal `/api/v1/orders` endpoint accepting checkout payloads, enforcing idempotency headers, and persisting provisional orders with stubbed responses.

### Key Activities

- Scaffold project with Java 21, platform starter, Spotless/Checkstyle, OWASP Dependency Check, and GitHub Actions pipeline mirroring other services.
- Configure PostgreSQL schema migrations, Redis cache bootstrap, and environment profiles leveraging Azure App Configuration and Key Vault references.
- Implement request validation, Problem+JSON error handling, and optimistic locking placeholders in the order repository.
- Seed local Docker Compose stack (PostgreSQL, Redis, Azurite Service Bus) and document onboarding instructions.
- Author unit and slice tests covering REST controller validation, repository bootstrap, and idempotency key enforcement.

### Deliverables

- Source repository with passing lint/unit CI stages and baseline OpenAPI 3.1 contract documenting order creation endpoint and error envelopes.
- Liquibase migration bundle establishing core tables plus database README describing local setup and seed data strategy.
- Documentation of env configuration, feature flag placeholders (`FEAT_ORDER_SPLIT_SHIP`, `SAFE_ORDER_FRAUD_CHECK`), and secrets sourcing.

### Exit Criteria

- CI pipeline green (lint, unit, security scan) with zero leaked secrets; manual smoke confirms `/api/v1/orders` accepts stubbed payloads.
- Security baseline review signs off on managed identity wiring, TLS enforcement, and audit column presence.
- Order records persist with ULID identifiers, version columns, and outbox scaffolding ready for future phases.

## Phase 2 – Payment & Inventory Orchestration Backbone

### Objectives

- Implement full checkout flow creating order aggregates, reserving inventory, requesting payment authorization, and emitting `Order.Order.Created` events via transactional outbox.
- Stand up Azure Service Bus topics/subscriptions, outbox dispatcher, and saga coordinator skeleton handling payment and reservation state transitions.
- Deliver read-side projections for order summaries and `/api/v1/orders/{orderId}` endpoint backed by materialized views or views.

### Key Activities

- Extend schema with `order_payment`, `order_history`, reservation linkage fields, and indexes supporting fetch-by-cart and customer queries.
- Implement `OrderApplicationService`, `OrderDomainService`, and saga coordinator handling events `Cart.Cart.CheckedOut`, `Inventory.Stock.Reserved`, `Payment.Payment.Authorized`.
- Wire Resilience4j clients for Inventory and Payment integrations with retries, timeouts, circuit breakers, and correlation ID propagation.
- Build outbox publisher using `FOR UPDATE SKIP LOCKED`, HMAC signature headers, and Service Bus partitioning by `orderId`.
- Add Testcontainers-based integration tests covering saga happy path, idempotency, outbox publication, and AsyncAPI contract verification for `Order.Order.*` lifecycle events.
- Update OpenAPI to include payment confirmation and cancellation endpoints; distribute contract pack to consumers.

### Deliverables

- Functional order creation with payment and reservation orchestration, Service Bus topics (`order.lifecycle.v1`, `order.fulfillment.v1`) provisioned in dev/test.
- Read-side projection artifacts, Redis cache scaffolding (`order:summary:{orderId}`) with cache invalidation hooks.
- Contract tests (Pact/Spring Cloud Contract) published for checkout, payment confirmation, and key event schemas.

### Exit Criteria

- End-to-end integration test (checkout → payment authorization) passes in CI with mocked dependencies; k6 smoke achieves p95 < 400 ms in dev.
- Outbox dispatcher publishes events to Service Bus; mock consumer validates schema, correlation headers, and idempotency.
- Runbook draft documents saga flow, compensation triggers, and error taxonomy.

## Phase 3 – Fulfillment, Procurement & Returns Enablement

### Objectives

- Enable split shipments, partial fulfillment, procurement tasks, preorder release workflows, and return hooks per spec.
- Integrate Delivery service events (`Fulfillment.Shipment.*`) and Support service returns (`Return.RMA.*`) to maintain order state accuracy.
- Expand admin tooling and read APIs for shipment tracking, procurement dashboards, and audit exports.

### Key Activities

- Add schema objects for `order_shipment`, `shipment_package`, `procurement_task`, vendor acknowledgments, and partitioned history tables.
- Implement `ShipmentPlanningService`, `ProcurementApplicationService`, preorder Quartz jobs, and feature-flag-controlled split shipment flows.
- Consume delivery and support events, update order aggregates, emit `Order.Order.ShipmentPartiallyFulfilled`, `Order.Order.BackorderCreated`, and `Order.Order.RefundInitiated` events.
- Build admin endpoints (`/api/v1/orders/{orderId}/timeline`, `/procurement-tasks`, manual adjustments) with RBAC enforcement and audit logging.
- Extend integration and contract tests covering partial shipment, backorder, preorder release, and return compensation scenarios.
- Document support runbooks for backorder escalation, preorder release, and refund coordination with Payment service.

### Deliverables

- Production-ready fulfillment and procurement workflows with feature flags, audit trails, and compensation logic.
- Updated OpenAPI/AsyncAPI assets reflecting shipment, procurement, and refund capabilities; shared with Delivery, Support, Analytics teams.
- Read model refresh jobs and caching strategy documented, with automated reconciliation scripts for projections.

### Exit Criteria

- Staging demo shows partial shipment and backorder flows completing with downstream notifications; order history reflects complete timeline.
- Compliance/privacy review signs off on audit logs, anonymization hooks, and RBAC for administrative actions.
- Support and operations approve runbooks for procurement escalation, return processing, and manual adjustments.

## Phase 4 – Resilience, Observability & Operational Tooling

### Objectives

- Harden resilience patterns, observability stack, DLQ management, and chaos testing across payment, inventory, delivery, and messaging integrations.
- Implement comprehensive metrics, tracing, logging, and alerting aligned with Section 11 of the design spec.
- Provide operational tooling for outbox replay, saga restart, projection rebuild, and DLQ inspection.

### Key Activities

- Configure Resilience4j retries/circuit breakers with jitter, Redis-based distributed locks for payment capture, and fallback strategies for read APIs.
- Instrument Micrometer metrics (`order.checkout.latency.p95`, `order.saga.failure.count`, `order.inventory.reservation_lag.seconds`), OpenTelemetry traces, and JSON logging with hashed PII.
- Build Grafana dashboards (`sales-order-lifecycle`), Azure Monitor alerts, synthetic probes, and PagerDuty escalation policies; link to runbooks.
- Implement DLQ replay CLI/API, saga restart tooling, projection rebuild endpoints, and RBAC-guarded admin interfaces.
- Execute chaos drills (Service Bus delay, payment timeout, database latency) using ToxiProxy/Chaos Mesh; capture learnings and residual risks.
- Extend automated tests to include chaos harness validation and alert firing smoke tests.

### Deliverables

- Observability dashboards, alert definitions, synthetic checks, and chaos experiment scripts checked into ops repo with documentation.
- DLQ replay/runbook tooling deployed with security controls, plus incident response playbooks for payment degradation and backlog scenarios.
- Updated onboarding and troubleshooting guides covering telemetry interpretation, flag toggles, and compensation flows.

### Exit Criteria

- Chaos experiments achieve recovery within defined RTO (≤ 5 minutes for broker outage) and alert/auto-remediation workflows verified.
- All golden signal SLOs monitored with alerts firing in staging; dry-run evidence stored with trace links.
- Operations sign off on tooling usability and runbooks; DLQ replay and saga restart actions validated in staging.

## Phase 5 – Production Hardening, Compliance & Release Readiness

### Objectives

- Finalize performance, security, compliance, and disaster recovery readiness for general availability.
- Execute progressive rollout strategy, verify DR/backup procedures, and close remaining specification or ADR tasks.
- Complete cross-team onboarding, documentation, and training for sustained operations.

### Key Activities

- Run full load test at 1.5× projected peak validating API latency (< 350 ms p95), saga throughput, DB/Redis saturation, and cache hit ratios; tune HikariCP and thread pools.
- Conduct penetration test, threat model workshop, event signing rotation rehearsal, and remediate findings; update `SECURITY_EXCEPTIONS.md` if needed with expiry dates.
- Validate PostgreSQL PITR, Redis snapshot restoration, and Service Bus failover; document DR runbook and monthly drill cadence.
- Prepare release collateral: architecture highlights, API/event consumer guides, feature flag rollout plan, support playbooks, and KT sessions.
- Execute canary rollout (1% → 10% → 25% → 50% → 100%) with feature flag guardrails, monitor for SEV triggers, and maintain rollback scripts.
- Capture production smoke test, residual risk register, and approval sign-offs from security, compliance, operations, and product stakeholders.

### Deliverables

- Production readiness report summarizing load tests, security/pen test results, DR rehearsals, and residual risks with re-evaluation dates.
- Finalized runbooks (payment degradation, DLQ growth, partial shipment stall, feature flag rollback) and escalation matrix.
- Release notes, training decks, and handover checklist completed with operations acceptance.

### Exit Criteria

- All critical/blocker findings resolved; medium risks documented with owners and deadlines.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback procedure exercised successfully.
- Operations sign-off received; observability dashboards validated against live telemetry and analytics reconciliation passing (<0.5% variance).

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, Liquibase migrations validated, OpenAPI checkout endpoint published, security baseline approved | Payment & inventory orchestration features |
| G2 (→ Phase 3) | Checkout saga functional with outbox events, AsyncAPI contracts signed, read projections live, runbook draft completed | Fulfillment, procurement, returns backlog |
| G3 (→ Phase 4) | Shipment/backorder/preorder flows validated in staging, admin tooling secured, compliance review passed | Resilience, observability, chaos engineering |
| G4 (→ Phase 5) | Observability dashboards/alerts operational, chaos drills successful, tooling (DLQ replay, saga restart) approved by operations | Production hardening and rollout |
| Production Launch | Load/perf tests, pen test, DR rehearsal, rollout plan, and stakeholder approvals complete | General availability release |

Key dependencies include provisioned Azure Service Bus namespace, Payment Cart and Inventory services exposing required events/APIs, Delivery and Support consumers prepared for new `Order.*` events, shared policy libraries, Key Vault secrets, Azure Monitor workspaces, and Analytics schema readiness for lifecycle metrics.

## References

- `design-docs/04-Sales-Management-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
