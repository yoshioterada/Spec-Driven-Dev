# Payment Cart Service Implementation Plan

This roadmap sequences the work necessary to deliver the Ski Shop Payment Cart Service defined in `design-docs/05-Payment-Cart-Service.md`, honoring cross-cutting governance in `design-docs/ski-shop-spec.md`, `OLD/00-CONVENTIONS.md`, and related ADRs. Each phase increments customer checkout capabilities while preserving security, compliance, and operational resiliency obligations.

## Guiding Principles

- **Checkout consistency first:** Prioritize transactional outbox, sagas, idempotency, and concurrency controls so carts, payments, and downstream orders never diverge even under retry or failure conditions.
- **PCI-conscious design:** Keep tokenized payment data, encryption, and access controls enforced from the outset to minimize PCI scope while safeguarding loyalty and coupon integrations.
- **Observable by default:** Ship metrics, traces, structured logs, and alerting alongside new features so golden signals, DLQ depth, and saga health are continuously visible.
- **Feature-flagged evolution:** Wrap risky flows (express checkout, multi-tender mixes, recovery tooling) in feature flags with rollback playbooks and progressive rollout guardrails.

## Phase 1 – Platform Bootstrap & Core Cart Foundation

### Objectives

- Stand up Spring Boot 3.5.x service skeleton aligned with Maven BOM, CI governance, and security baselines shared across microservices.
- Deliver foundational cart domain: Liquibase migrations for `cart`, `cart_line`, `cart_coupon`, `cart_payment_intent`, audit tables, and Redis projection scaffolding.
- Expose minimal `/api/v1/carts` endpoints for cart creation, item mutation, and retrieval with idempotency, optimistic locking, and Problem+JSON responses.

### Key Activities

- Scaffold project structure, Gradle/Maven modules, shared starters (security, observability, resilience), Spotless/Checkstyle, OWASP Dependency Check, and GitHub Actions pipeline.
- Configure PostgreSQL migrations, Redis cache bootstrap, Azure App Configuration wiring, and Key Vault secret loading for managed identities.
- Implement `CartAggregate`, repositories with version columns and `SELECT FOR UPDATE` helpers, and idempotency ledger stored in Redis with 30-minute TTL.
- Build REST controllers with validation, ETag/`If-Match` support, and ULID generation; document baseline OpenAPI 3.1 contract.
- Seed local Docker Compose (PostgreSQL 16, Redis 7.2, Azurite Service Bus) with onboarding README; add unit and slice tests for controllers, repositories, idempotency filters.

### Deliverables

- Source repo passing lint/unit/security stages, OpenAPI describing cart CRUD/Problem+JSON errors, and Liquibase bundle establishing core tables.
- Baseline Redis projection updater, cache key conventions (`cart:detail:{cartId}`, `cart:list:{userId}:{channel}`), and configuration docs.
- Feature flag placeholders (`FEAT_CART_EXPRESS_CHECKOUT`, `SAFE_CART_COUPON_CACHE`) and secrets sourcing guide.

### Exit Criteria

- CI pipeline green; manual smoke validates cart creation, mutation, and retrieval with idempotency enforced and audit rows written.
- Security review signs off on managed identity usage, TLS, audit columns, and absence of sensitive payment data storage.
- Outbox schema, idempotency ledger, and optimistic locking scaffolding ready for saga enablement.

## Phase 2 – Checkout Orchestration & Partner Integrations

### Objectives

- Implement checkout application service coordinating pricing, coupon validation, loyalty redemption, payment intent creation, and inventory reservation requests.
- Stand up transactional outbox dispatcher and saga coordinator publishing `Cart.Cart.CheckedOut`, `Payment.Payment.Pending`, and consuming downstream events for recovery.
- Deliver customer-facing checkout endpoint with Problem+JSON error taxonomy, fraud hooks, and correlation header propagation.

### Key Activities

- Extend schema with `checkout_saga`, `cart_history`, idempotency tables, and indexes supporting lookup by `cartId`, `userId`, and status.
- Integrate Pricing, Coupon, and Loyalty services via REST with Resilience4j timeouts, retries, and circuit breakers; propagate `traceparent` and `x-correlation-id`.
- Build `CheckoutApplicationService`, domain services (`PricingDomainService`, `PaymentDomainService` skeleton) and saga orchestrator handling payment authorization and inventory reservations.
- Implement transactional outbox with `FOR UPDATE SKIP LOCKED`, HMAC signature headers, Azure Service Bus publishers partitioned by `cartId`.
- Add Testcontainers integration tests covering full checkout happy path, failure compensations (coupon rejection, payment decline), and AsyncAPI contract verification.
- Update OpenAPI with checkout endpoint, idempotency requirements, and Problem+JSON detail codes; publish contract bundle to consumers.

### Deliverables

- Functional checkout flow issuing payment intents, reserving inventory, and emitting `Cart.Cart.CheckedOut` events; Service Bus topics/subscriptions provisioned for dev/test.
- Saga coordinator with retry/backoff policy, DLQ routing, and recovery commands; documentation of compensation scenarios.
- Contract and integration test suite demonstrating checkout success/failure paths with correlation IDs and signature headers.

### Exit Criteria

- End-to-end integration test passes in CI; k6 smoke run achieves checkout p95 < 400 ms using mocked dependencies.
- Outbox dispatcher publishes to Service Bus; consumer stubs validate schema, idempotency, and signature headers.
- Runbook draft captures checkout flow, error taxonomy, and compensating actions.

## Phase 3 – Multi-Tender, Express Checkout & Recovery Tooling

### Objectives

- Add multi-tender payment allocations (loyalty points, gift cards, credit token) and express checkout capabilities governed by feature flags and fraud scoring.
- Implement abandoned cart detection, recovery campaigns, and customer notification triggers per spec.
- Provide operational tooling for cart recovery, payment reconciliation, and saga replay with RBAC and audit logging.

### Key Activities

- Extend domain with `PaymentDomainService.allocateSplit`, loyalty/gift card allocation records, and cart attribute enrichment (fraud score, channel metadata).
- Implement express checkout flows pulling saved carts from Redis, verifying token freshness, and running fraud/velocity checks before authorization.
- Build scheduled jobs for abandonment detection, emit `Cart.Cart.Abandoned`, and integrate Notification/Analytics services.
- Deliver admin APIs (`/api/v1/carts/{cartId}/recover`, `/replay-outbox`, `/restart-checkout`) with RBAC, `X-Admin-Reason`, and audit trails.
- Add comprehensive integration tests covering multi-tender authorization, recovery success paths, and express checkout feature flag gating.
- Document marketing playbooks, fraud guardrails, and customer messaging templates for recovery campaigns.

### Deliverables

- Multi-tender checkout with loyalty/gift card allocations, express checkout gated by `FEAT_CART_EXPRESS_CHECKOUT`, and abandonment job orchestration.
- Notification/Analytics integrations emitting required events; dashboards showing recovery funnel metrics.
- Operational tooling and runbooks for cart recovery, payment reconciliation, and saga restarts.

### Exit Criteria

- Staging demo validates multi-tender, express checkout, and abandoned cart flows with downstream services; audit logs capture admin actions.
- Security/compliance review affirms PCI boundaries, encrypted token handling, and administrative access controls.
- Feature flag rollout plan approved with rollback timelines and monitoring hooks.

## Phase 4 – Resilience, Observability & Chaos Readiness

### Objectives

- Harden resilience patterns across payment gateway, coupon, loyalty, and inventory integrations with retries, circuit breakers, and fallback caches.
- Instrument metrics, traces, logs, dashboards, and alerts defined in Section 11 of the design doc; validate DLQ handling and projection rebuild tooling.
- Execute chaos scenarios (payment latency, coupon outage, Service Bus delay) and codify runbooks.

### Key Activities

- Configure Resilience4j policies with jitter, bulkheads for payment calls, Redis-based locks for capture, and fallback states for coupon outages.
- Emit Micrometer metrics (`cart.checkout.latency.p95`, `payment.authorization.success_rate`, `cart.saga.failure.count`, `cart.event.dispatch.lag.seconds`) and OpenTelemetry traces with 100% sampling for checkout.
- Implement structured Logback JSON logging with hashed user/payment identifiers; propagate correlation IDs through events and logs.
- Build Grafana/Azure Monitor dashboards, alerts, synthetic probes, and PagerDuty routing referencing incident playbooks.
- Implement DLQ replay CLI/API, projection rebuild scripts, and automation for saga restart; secure via RBAC and audit logging.
- Run chaos drills using ToxiProxy/Chaos Mesh; capture outcomes, residual risks, and remediation tasks.

### Deliverables

- Observability artifacts (dashboards, alerts, synthetic checks) checked into repo with documentation; alert playbooks linked to runbooks.
- DLQ replay, projection rebuild, and saga restart tooling validated in staging with security controls in place.
- Chaos experiment reports demonstrating recovery within defined RTO/RPO and updated residual risk register.

### Exit Criteria

- Chaos drills meet recovery targets (e.g., payment latency spike resolved within 5 minutes) and alerts fire/auto-resolve as expected.
- Operations sign off on tooling usability and telemetry coverage; DLQ replay tested end-to-end without data loss.
- All golden signal SLOs monitored and passing in staging environment.

## Phase 5 – Production Hardening, Compliance & Release

### Objectives

- Achieve GA readiness through load testing, security assessments, PCI validation, disaster recovery rehearsal, and progressive rollout governance.
- Finalize documentation, training, and cross-team onboarding for sustained operations.
- Close remaining ADR/spec follow-ups and capture residual risks with re-evaluation dates.

### Key Activities

- Execute load tests at 1.5× projected peak validating checkout latency (< 350 ms p95), outbox throughput, Redis hit ratios, and JVM tuning; iterate on pooling/thread configs.
- Conduct penetration test, threat modeling, event signing rotation rehearsal, and remediate findings; update `SECURITY_EXCEPTIONS.md` with expiry dates for any accepted risk.
- Validate PostgreSQL PITR, Redis snapshot restore, Service Bus failover, and document DR playbook with drill cadence.
- Prepare release collateral: API/event consumer guides, observability how-to, feature flag rollout plan, support training deck, and incident escalation matrix.
- Execute canary rollout (1% → 10% → 25% → 50% → 100%) under monitoring, ready rollback scripts, and capture telemetry snapshots before/after each step.
- Compile production readiness report with approvals from product, security, compliance, and operations stakeholders.

### Deliverables

- Production readiness dossier covering performance, security, DR results, rollout plan, and residual risks with owners.
- Final runbooks (payment gateway degradation, coupon outage, loyalty mismatch, feature flag rollback) and support training materials.
- Release notes and onboarding artifacts shared with Sales, Inventory, Support, and Analytics consumers.

### Exit Criteria

- All critical/major findings resolved; medium risks documented with mitigation timelines and owners.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback procedure validated during canary.
- Operations acceptance received; observability dashboards reflect live traffic and analytics reconciliation variance < 0.5%.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, baseline OpenAPI published, Liquibase migrations applied, security baseline approved | Checkout orchestration capabilities |
| G2 (→ Phase 3) | Checkout saga functional with outbox events, AsyncAPI contracts verified, runbook draft completed, integration tests passing | Multi-tender/express/recovery features |
| G3 (→ Phase 4) | Multi-tender & recovery flows validated in staging, admin tooling secured, compliance review passed | Resilience, observability, chaos initiatives |
| G4 (→ Phase 5) | Observability dashboards & alerts live, chaos drills successful, DLQ tooling approved by operations | Production hardening & rollout |
| Production Launch | Load/perf tests, pen test, DR rehearsal, rollout plan, stakeholder approvals finalized | General availability |

Dependencies include provisioned Azure Service Bus namespace, Pricing/Coupon/Loyalty APIs ready for integration, Inventory and Payment services emitting/receiving required events, shared policy libraries, Key Vault secrets, Azure Monitor workspaces, Notification/Analytics consumers prepared for new `Cart.*`/`Payment.*` events, and fraud scoring service availability.

## References

- `design-docs/05-Payment-Cart-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- `design-docs/05-Payment-Cart-Service.md#11-observability-telemetry`
