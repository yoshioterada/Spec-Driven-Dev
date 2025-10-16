# Point Service Implementation Plan

This roadmap sequences the delivery of the Ski Shop Point Service outlined in `design-docs/06-Point-Service.md`, aligned with shared platform governance in `design-docs/ski-shop-spec.md`, `OLD/00-CONVENTIONS.md`, and relevant ADRs. Each phase builds toward a financially accurate, resilient, and observable loyalty platform.

## Guiding Principles

- **Ledger-grade accuracy:** Enforce double-entry journal integrity, idempotency, and compensating transactions before expanding surface area.
- **PII minimization & PCI awareness:** Hash identifiers, encrypt sensitive columns, and segregate admin capabilities to guard loyalty balances and tier data.
- **Event-first consistency:** Use transactional outbox, schema-governed events, and CQRS projections to synchronize downstream consumers without divergence.
- **Progressive resilience:** Layer retries, circuit breakers, chaos drills, and runbooks incrementally so each phase remains operable under peak season load.

## Phase 1 – Platform Bootstrap & Minimal Ledger Skeleton

### Objectives

- Stand up Spring Boot 3.5.x service skeleton conforming to Maven BOM, shared starters, and CI governance.
- Deliver foundational loyalty ledger schema (`points_balance`, `points_journal`, `outbox_event`) with Liquibase migrations and ULID identifiers.
- Expose minimal balance and accrual APIs for admin use, enforcing idempotency headers and Problem+JSON error envelopes.

### Key Activities

- Scaffold project structure, configure Java 21 toolchain, Spotless/Checkstyle, OWASP Dependency Check, and GitHub Actions pipeline.
- Provision local Docker Compose stack (PostgreSQL 16, Redis 7.2, Azurite Service Bus) with onboarding docs; wire Azure App Configuration and Key Vault references.
- Implement `LoyaltyBalanceAggregate`, repositories with optimistic locking, and idempotency ledger stored in Redis with 30-minute TTL.
- Build `/api/v1/loyalty/customers/{customerId}/balance` (read) and `/accruals` (admin accrual) endpoints with validation, ULID generation, and Problem+JSON responses.
- Author unit and slice tests covering controller validation, repository bootstrapping, idempotency filter, and migration smoke.

### Deliverables

- Source repo passing lint/unit/security stages with baseline OpenAPI 3.1 contract for balance and accrual endpoints.
- Liquibase migrations establishing ledger tables, audit columns, and outbox scaffolding; documentation for local setup.
- Feature flag placeholders (`FEAT_LOYALTY_TIER_ACCELERATION`, `SAFE_LOYALTY_FRAUD_RISK_CHECK`) and secrets sourcing guide.

### Exit Criteria

- CI pipeline green; manual smoke validates accrual endpoint creates journal entry and balance snapshot.
- Security baseline review approves managed identity usage, TLS defaults, and absence of raw PII in logs.
- Outbox schema, Redis cache scaffolding, and ULID generation ready for saga enablement in Phase 2.

## Phase 2 – Accrual, Redemption Saga & Event Publication

### Objectives

- Implement full accrual flow triggered by Sales events and redemption reservations from Payment Cart with transactional outbox publication.
- Stand up Azure Service Bus topics (`loyalty.ledger.v1`, `loyalty.redemption.v1`) and saga coordinator managing reservation lifecycle.
- Provide synchronous APIs for redemption initiation/cancellation and asynchronous consumers for order/payment events.

### Key Activities

- Extend schema with `points_reservation`, `tier_progress`, `checkout_saga`, and indexes for journal lookups and reservation expiration.
- Build `LedgerApplicationService`, `RedemptionSagaService`, and event consumers for `Order.Order.Completed`, `Payment.Payment.*`, `Cart.Cart.CheckedOut` with Resilience4j policies.
- Implement transactional outbox with `FOR UPDATE SKIP LOCKED`, HMAC signature headers, and Service Bus publisher partitioned by hashed `customerId`.
- Develop redemption endpoints returning reservation tokens, Problem+JSON error taxonomy, and contract tests (Spring Cloud Contract / AsyncAPI) for loyalty events.
- Add Testcontainers integration tests exercising accrual, redemption happy path, payment failure compensation, and outbox dispatch.
- Document runbook draft for redemption saga, DLQ handling, and reconciliation workflow.

### Deliverables

- Functional accrual and redemption saga emitting `Loyalty.Points.*` events; Service Bus topics/subscriptions provisioned for dev/test with schema validation.
- Integration and contract test suites demonstrating idempotent processing, reservation release, and signature compliance.
- Updated OpenAPI/AsyncAPI artifacts distributed to consuming teams (Payment Cart, Sales, Notification).

### Exit Criteria

- End-to-end integration test passes in CI; k6 smoke run achieves redemption p95 < 450 ms using mocked downstream services.
- Outbox dispatcher publishes events; mock consumers validate schema, correlation headers, and idempotency.
- Runbook draft covers saga stages, error taxonomy, and compensating actions; ops sign-off on initial procedures.

## Phase 3 – Tier Management, Expiration & Customer Engagement

### Objectives

- Introduce tier evaluation engine, Quartz-driven expiration jobs, and Notification integrations for alerts.
- Support bonus campaign multipliers, loyalty alerts, and RMA-driven adjustments with feature flag governance.
- Deliver operational tooling for projection rebuild, outbox replay, and ledger reconciliation.

### Key Activities

- Expand schema with `points_expiration`, `expiration_history`, tier thresholds, and campaign metadata; integrate Azure App Configuration flag refresh.
- Implement `TierApplicationService`, `ExpirationService`, and loyalty alert publisher (`Loyalty.Points.AlertIssued`, `Loyalty.Tier.Updated`), honoring feature flags.
- Build scheduled jobs for expiration warnings, bonus campaign application, and tier reevaluation; ensure idempotent job execution via advisory locks.
- Develop admin & support APIs (`/admin/v1/loyalty/replay-outbox`, `/rebuild-projection`, `/expiration/run`) with RBAC, `X-Admin-Reason`, and audit trails.
- Extend integration tests covering tier promotions/demotions, expiration batch, RMA adjustments, and admin tooling security.
- Document marketing playbooks, fraud safeguards, and customer messaging templates for campaigns and expirations.

### Deliverables

- Tier evaluation, expiration scheduling, and alerting workflows operating with feature flags, audit logging, and notification events.
- Operational tooling and runbooks for campaign toggles, expiration recovery, and ledger reconciliation.
- Updated OpenAPI/AsyncAPI specs reflecting tier, expiration, and alert endpoints/events.

### Exit Criteria

- Staging demo validates tier progression, expiration reminders, and RMA adjustments with downstream services; audit logs capture administrative actions.
- Compliance & marketing review approves tier thresholds, expiration notifications, and feature flag controls.
- Feature flag rollout plan documented with rollback steps and monitoring hooks for bonus campaigns.

## Phase 4 – Resilience, Observability & Chaos Engineering

### Objectives

- Harden resilience across Postgres, Redis, Service Bus, Notification, and Coupon integrations with retries, circuit breakers, and bulkheads.
- Instrument Micrometer metrics, OpenTelemetry traces, structured logging, Grafana/Azure Monitor dashboards, alerts, and synthetic probes.
- Validate DLQ replay, projection rebuild tooling, and chaos scenarios (payment latency spikes, Service Bus delays, Redis degradation).

### Key Activities

- Configure Resilience4j policies with jitter, Redis-based locks for reservation finalization, and fallback caches for balance reads.
- Emit metrics (`loyalty.points.accrual.latency.p95`, `loyalty.reservation.failure.rate`, `loyalty.outbox.backlog.count`, `loyalty.expiration.job.duration.p95`, `loyalty.tier.update.success_rate`), propagate correlation IDs, and enforce hashed logging.
- Build Grafana dashboards (`loyalty-ledger-overview`, `loyalty-expiration-ops`), Azure Monitor alerts, PagerDuty routes, and synthetic smoke scripts (checkout redemption, balance query).
- Implement DLQ replay CLI/API, automated projection rebuild scripts, and chaos harness (ToxiProxy scenarios) with documentation.
- Run chaos drills in staging, record outcomes, residual risks, and remediation backlog tasks.

### Deliverables

- Observability assets (dashboards, alerts, synthetic probes) versioned in repo; alert playbooks linked to runbooks.
- DLQ replay, projection rebuild, and chaos experiment tooling validated in staging with RBAC and audit controls.
- Chaos experiment reports confirming recovery within RTO/RPO targets and updated residual risk register.

### Exit Criteria

- Chaos drills meet recovery goals (Service Bus delay resolved ≤ 5 minutes, Redis degradation mitigated via fallback) and alerts fire/resolve as expected.
- Operations sign off on telemetry coverage, tooling usability, and runbooks; DLQ replay executed end-to-end in staging.
- Golden signal SLOs monitored and passing in staging environment with alert thresholds tuned.

## Phase 5 – Production Hardening, Compliance & Release Readiness

### Objectives

- Achieve GA readiness through load testing, security assessments, SOX/GDPR compliance validation, disaster recovery rehearsal, and progressive rollout governance.
- Finalize documentation, training, and cross-team onboarding for sustained operations.
- Close remaining ADR/spec obligations, capture residual risks with re-evaluation dates.

### Key Activities

- Execute load tests at 1.5× projected peak validating accrual latency < 450 ms p95, saga throughput, DB/Redis saturation, and cache hit ratios; tune HikariCP and thread pools.
- Conduct penetration test, threat modeling workshop, event signing rotation rehearsal, and remediate findings; update `SECURITY_EXCEPTIONS.md` with expiry dates for accepted risk.
- Validate PostgreSQL PITR, Redis snapshot restore, Service Bus failover; document DR runbook and quarterly drill cadence.
- Prepare release collateral: API/event consumer guides, observability how-to, feature flag rollout plan, marketing/support training deck, incident escalation matrix.
- Execute canary rollout (1% → 10% → 25% → 50% → 100%) with feature flags, capture telemetry before/after each step, and maintain rollback scripts.
- Compile production readiness dossier with approvals from product, security, compliance, finance, and operations stakeholders.

### Deliverables

- Production readiness report summarizing performance, security, DR tests, rollout plan, and residual risks with owners.
- Finalized runbooks (accrual latency, outbox backlog, expiration failure, DLQ growth, reservation failure) and training materials.
- Release notes and onboarding artifacts distributed to Payment Cart, Sales, Notification, Analytics, and Support teams.

### Exit Criteria

- All critical findings resolved; medium risks documented with mitigation timelines and owners.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback procedure validated during canary.
- Operations acceptance received; observability dashboards reflect live telemetry and analytics reconciliation variance < 0.5%.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, baseline OpenAPI published, Liquibase migrations applied, security baseline approved | Accrual/redemption saga implementation |
| G2 (→ Phase 3) | Accrual & redemption flows functional with outbox events, AsyncAPI contracts verified, runbook draft completed | Tier/expiration/customer engagement features |
| G3 (→ Phase 4) | Tier & expiration workflows validated in staging, admin tooling secured, compliance review passed | Resilience, observability, chaos initiatives |
| G4 (→ Phase 5) | Observability dashboards & alerts live, chaos drills successful, DLQ tooling approved by operations | Production hardening & rollout |
| Production Launch | Load/perf tests, pen test, DR rehearsal, rollout plan, stakeholder approvals finalized | General availability |

Dependencies include provisioned Azure Service Bus namespace, Payment Cart and Sales services emitting required events, Notification and Analytics consumers ready for `Loyalty.*` events, Key Vault-managed encryption keys, feature flag configuration in Azure App Configuration, fraud scoring service availability, and finance/compliance stakeholders for ledger reconciliation sign-off.

## References

- `design-docs/06-Point-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- `design-docs/06-Point-Service.md#11-observability-telemetry`
