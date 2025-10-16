# Coupon Service Implementation Plan

This roadmap sequences delivery of the Coupon Service defined in `design-docs/07-Coupon-Service.md`, aligned with platform guardrails from `design-docs/ski-shop-spec.md`, legacy conventions in `OLD/00-CONVENTIONS.md`, and relevant ADRs (event signing, fraud safeguards, outbox governance). Each phase progresses the promotion engine from a minimal, verifiable slice to the full feature set required for seasonal peak campaigns.

## Guiding Principles

- **Deterministic rule engine:** Maintain versioned Drools definitions with checksum validation, ensuring reproducible evaluation across environments and rollbacks.
- **Ledger-grade accountability:** Treat coupon issuance, assignment, and redemption as financial records with immutable ledgers, transactional outbox publication, and reversible compensations.
- **Fraud-aware operations:** Enforce hashed IDs, rate limits, feature flags (`SAFE_COUPON_FRAUD_LOCK`, `FEAT_COUPON_STACKING_EXPERIMENT`), and auditing from the outset to contain abuse blast radius.
- **Event-first consistency:** Use schema-governed `Campaign.*` events, transactional outbox, and CQRS projections so downstream consumers stay synchronized without coupling to internal state.
- **Observability and resilience as features:** Instrument golden signals, enforce Resilience4j policies, and rehearse chaos scenarios to keep promotions reliable under peak load.

## Phase 1 – Service Bootstrap & Minimal Campaign Ledger

### Objectives

- Stand up Spring Boot 3.5.x service skeleton with Maven BOM, shared starters, security defaults, and CI governance.
- Deliver foundational PostgreSQL schema (campaigns, rule versions, outbox) and Liquibase migrations with ULIDs and forward-only scripts.
- Expose minimal campaign administration APIs (create, list) with Problem+JSON errors and RBAC stub integration.

### Key Activities

- Scaffold project structure, configure Java 21 toolchain, static analysis (Spotless, Checkstyle), OWASP dependency check, GitHub Actions pipeline.
- Provision local Docker Compose stack (PostgreSQL 16, Redis 7.2, Azurite Service Bus) with onboarding documentation; wire Azure App Configuration & Key Vault connectors.
- Implement `CampaignAggregate`, repositories with optimistic locking, baseline Drools engine bootstrap (no complex rules yet), and outbox table creation.
- Build `/api/v1/campaigns` (create & list) endpoints enforcing idempotency headers and `marketing_admin` RBAC roles; publish initial OpenAPI spec.
- Write unit/slice tests covering DTO validation, repository persistence, idempotency filter, and Liquibase smoke; document run instructions.

### Deliverables

- Service repository passing CI with baseline OpenAPI 3.1 describing campaign creation/listing.
- Liquibase migrations establishing `campaign`, `rule_version`, `outbox_event`, audit columns, ULID generation helpers.
- Initial runbook section for local developer setup, secrets management, and CI pipeline overview.

### Exit Criteria

- CI green; manual smoke call confirms campaign creation and retrieval.
- Security baseline review approves TLS defaults, managed identity usage, absence of raw coupon codes in logs.
- Outbox schema present and ready for publisher implementation in Phase 2.

## Phase 2 – Core Rule Engine, Issuance & Event Publication

### Objectives

- Implement rule lifecycle management (versioning, checksum), coupon issuance APIs, and transactional outbox publisher emitting `Campaign.Coupon.Issued` events.
- Integrate Drools evaluation for simple eligibility checks and Redis-backed rule cache invalidation.
- Establish Service Bus topics (`campaign.lifecycle.v1`, `campaign.rules.v1`) and publish schema-validated events.

### Key Activities

- Extend schema with `coupon`, `coupon_customer`, `coupon_redemption`, `campaign_budget`, and supporting indexes; configure encrypted columns for code hashes.
- Implement `CampaignApplicationService`, `RuleApplicationService`, `CouponApplicationService` handling issuance, assignment, and rule publishing with idempotent commands.
- Build `/api/v1/coupons` issuance, `/assign`, `/validate` (basic rule evaluation), and `/replay-outbox` admin API skeleton; enforce idempotency (Redis TTL 30 min) and Problem+JSON taxonomy.
- Implement transactional outbox dispatcher using `FOR UPDATE SKIP LOCKED`, HMAC signing headers, and Service Bus publisher with schema registry validation.
- Create AsyncAPI definitions for `Campaign.Coupon.Issued`, `Campaign.Rule.Versioned`; write contract tests for events and rule import.
- Add integration tests (Testcontainers) for issuance flow, rule version activation, cache invalidation, and outbox dispatch; document marketing admin happy path runbook.

### Deliverables

- Issuance and rule publication workflows producing events consumed by Payment Cart/Notification stubs.
- Redis rule cache with invalidation hooks; Drools engine executing versioned DSL with unit coverage.
- Updated OpenAPI/AsyncAPI artifacts delivered to downstream teams (Payment Cart, Notification, Analytics).

### Exit Criteria

- Integration tests pass in CI; k6 smoke (coupon issuance + validation) meets p95 < 300 ms on mocked dependencies.
- Events published to Service Bus dev namespace validated for schema compatibility and signature headers.
- Runbook updates cover rule deployment, cache warm-up, and outbox monitoring.

## Phase 3 – Redemption, Budget Control & External Event Handling

### Objectives

- Implement redemption confirmation, budget reservation/release, and processing of external events (`Cart.Cart.CheckedOut`, `Order.Order.Canceled`, `Loyalty.Points.Accrued`).
- Provide comprehensive validation APIs for checkout (combinability, stack limits, cart hash), and admin tooling for revocation and cache rebuild.
- Introduce Quartz/Spring Batch jobs for campaign activation, sunset, expiration, and reconciliation.

### Key Activities

- Extend domain services (`BudgetDomainService`, `FraudGuardService`) to enforce campaign budgets, per-customer limits, and fraud detection with feature flag overrides.
- Build redemption endpoints and event consumers writing to `coupon_redemption`, emitting `Campaign.Coupon.Redeemed`, `Campaign.Coupon.Revoked`, `Campaign.Coupon.Expired`, and `Campaign.Budget.Depleted` events.
- Implement CQRS read projections (materialized views + Redis) for high-volume validation queries; ensure eventual consistency via outbox events.
- Integrate Quartz jobs for campaign activation/deactivation, expiration sweeps, redemption reconciliation; use advisory locks to enforce idempotent jobs.
- Harden admin APIs (`/admin/v1/coupons/rebuild-cache`, `/replay-outbox`) with RBAC, audit logging, and `X-Admin-Reason` header; document support runbooks.
- Expand integration tests for redemption, budget exhaustion, cancellation compensations, expiration batch, and revocation scenarios.

### Deliverables

- Fully functional checkout validation and redemption pipeline consuming Payment Cart events and producing redemption lifecycle events.
- Budget monitoring with alert thresholds, revocation tooling, and reconciliation jobs.
- Updated documentation for support/marketing, including fraud response playbooks and budget management guides.

### Exit Criteria

- Staging validation with Payment Cart integration demonstrating redemption success, cancellation reversal, and expiration job outputs.

- Analytics and finance stakeholders sign off on ledger accuracy and budget enforcement.
- Feature flag rollout plans for advanced stacking/fraud controls documented with rollback steps.

## Phase 4 – Resilience, Observability & Fraud Response

### Objectives

- Harden resilience for Drools evaluation, Redis cache, Service Bus dispatch, Notification callbacks, and external integrations with retries, circuit breakers, bulkheads.
- Instrument metrics, traces, structured logs, Grafana/Azure Monitor dashboards, alerts, and synthetic probes for coupon issuance/validation flows.
- Implement fraud detection hooks, rate limiting, and chaos experiments to validate operational readiness.

### Key Activities

- Configure Resilience4j policies (retry with jitter, circuit breakers, timeouts) around rule evaluation, Service Bus publisher, Notification webhooks, and Payment Cart queries; isolate thread pools/bulkheads.
- Emit metrics (`coupon.validation.latency.p95`, `coupon.redemption.failure.rate`, `coupon.rule.cache.hit_ratio`, `coupon.outbox.backlog.count`, `campaign.budget.depletion.rate`, `coupon.fraud.flagged.count`), propagate `traceId`, hash identifiers in logs.
- Build Grafana dashboards (`coupon-validation`, `campaign-budget-ops`, `fraud-monitoring`), Azure Monitor alerts, and PagerDuty/SMS routes; add synthetic probes validating coupon issuance & redemption.
- Implement rate limiting (Redis leaky bucket) per IP/customer, fraud flag triggers feeding `SAFE_COUPON_FRAUD_LOCK` feature flag; document incident runbooks.
- Execute chaos drills (Service Bus delay, Drools slowdown, Redis outage) in staging using ToxiProxy; capture residual risks and remediation tasks.

### Deliverables

- Observability assets (dashboards, alerts, synthetic probes) committed to repo; playbooks for fraud incidents, outbox backlog, cache failure.

- Fraud controls (rate limiting, flag-driven lock) verified with runbook for marketing/support toggles.
- Chaos experiment reports demonstrating recovery within SLOs and updating residual risk registry.

### Exit Criteria

- Chaos drills meet recovery objectives (Service Bus delay resolved ≤5 minutes, Redis outage fallback triggers cached projections) and alerts fire/resolve.
- Operations sign off on telemetry coverage, runbook usability, and fraud response readiness; DLQ replay executed successfully in staging.

- Golden signal SLOs monitored and passing in staging with tuned thresholds.

## Phase 5 – Production Hardening, Compliance & Progressive Launch

### Objectives

- Achieve GA readiness through load testing, security assessments, compliance validation (SOX/GDPR), disaster recovery rehearsal, and progressive rollout governance.
- Finalize documentation, training, and cross-team onboarding for marketing, support, finance, and analytics stakeholders.
- Close outstanding ADR/spec items, catalog residual risks with re-evaluation dates.

### Key Activities

- Execute load tests at 1.5× peak validating rule evaluation latency (<250 ms p95), redemption throughput, DB/Redis saturation, and rate-limit behavior; tune HikariCP, Drools thread pools, and cache TTL.
- Conduct penetration test, threat modeling workshop, coupon code brute-force simulation, event signing rotation rehearsal; remediate findings and document any temporary security exceptions with expiry.
- Validate PostgreSQL PITR, Redis snapshot restore, Service Bus failover; document DR runbook and quarterly drill cadence.
- Prepare release collateral: API/event consumer guides, observability how-to, feature flag rollout plan, fraud escalation matrix, marketing campaign checklist.
- Execute canary rollout (1% → 10% → 25% → 50% → 100%) with feature flag gating; capture telemetry before/after each step, maintain rollback scripts, and run shadow analytics reconciliation.
- Compile production readiness dossier with approvals from product, security, compliance, finance, and operations.

### Deliverables

- Production readiness report summarizing performance, security, DR tests, rollout plan, and residual risks with owners.

- Finalized runbooks (coupon issuance failure, rule cache miss storm, budget exhaustion, fraud spike, DLQ growth) and training materials.
- Release notes and onboarding artifacts distributed to Payment Cart, Point, Notification, Analytics, and Support teams.

### Exit Criteria

- All critical findings resolved; medium risks documented with mitigation timelines and accountable owners.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback drill executed during canary.
- Operations acceptance received; analytics reconciliation variance <0.5%, and dashboards reflect live telemetry.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, baseline OpenAPI published, Liquibase migrations applied, security baseline sign-off | Rule engine integration, issuance workflows |
| G2 (→ Phase 3) | Rule lifecycle + issuance functional with outbox events, AsyncAPI contracts verified, runbook draft completed | Redemption, budget, external event handling |
| G3 (→ Phase 4) | Redemption & budget enforcement validated in staging, admin tooling secured, compliance review passed | Resilience, observability, fraud response |
| G4 (→ Phase 5) | Observability dashboards & alerts live, chaos drills successful, fraud controls signed off | Production hardening & rollout |
| Production Launch | Load/perf tests, pen test, DR rehearsal, rollout plan, stakeholder approvals finalized | General availability |

Key dependencies include Azure Service Bus namespace with schema registry, Pricing Promotion service producing rule updates, Payment Cart checkout integration, Point Service bonus-point listener readiness, Notification campaign templates, Analytics data lake ingestion pipelines, Key Vault-managed secrets, feature flag configuration in Azure App Configuration, and fraud intelligence feeds.

## References

- `design-docs/07-Coupon-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- ADRs: `ADR-0006-multi-capture-orchestration-strategy`, `ADR-0007-multi-gateway-routing-and-failover`, `ADR-0008-event-signing-rollout`
