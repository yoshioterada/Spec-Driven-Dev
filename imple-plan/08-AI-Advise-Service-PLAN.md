# AI Advise Service Implementation Plan

This roadmap operationalizes the AI Advise Service defined in `design-docs/08-AI-Advise-Service.md`, aligned with platform guardrails from `design-docs/ski-shop-spec.md`, legacy conventions in `OLD/00-CONVENTIONS.md`, and ADRs covering event signing, anonymization, and virtual partitioning (`ADR-0004`, `ADR-0008`, `ADR-0009`). The plan sequences delivery from foundational ingestion through LangChain4j-assisted experiences, ensuring privacy, resilience, and observability targets are satisfied ahead of seasonal peaks.

## Guiding Principles

- **Privacy-first intelligence:** Hash identifiers everywhere outside PostgreSQL, redact prompts, and load secrets exclusively from Azure Key Vault; conversational features stay behind feature flags (`FEAT_RECO_CONCIERGE`, `SAFE_RECO_READ_ONLY_MODE`).
- **Outbox-backed consistency:** Persist profile, inference, and feedback mutations alongside transactional outbox to guarantee `Recommendation.*` events reach downstream consumers even under failure modes.
- **Vector-aware performance:** Treat vector store access, Redis projections, and LangChain4j pipelines as first-class dependencies with caching, fallback chains, and circuit breakers to keep p95 < 750 ms.
- **Guardrails and experimentation:** Bake in prompt injection defenses, sentiment classifiers, and progressive rollout with telemetry, enabling rapid but safe AI iteration.
- **Observability as contract:** Instrument golden signals (`recommendation.inference.latency`, `vector.cache.hit_ratio`, `outbox.backlog.count`) and wire runbooks/alerts before expanding beta audiences.

## Phase 1 – Service Bootstrap & Profile Ingestion Foundation

### Objectives

- Establish Spring Boot 3.5.x service skeleton with shared starters, Resilience4j defaults, security filters, and CI governance.
- Deliver baseline PostgreSQL schema (profiles, behavior events, outbox), Liquibase migrations, and Redis namespace scaffolding.
- Implement inbound event listeners for `Order.Order.Created` and `Inventory.Stock.Adjusted`, persisting feature deltas and outbox placeholders without LangChain4j integration yet.

### Key Activities

- Scaffold Maven module with BOM-managed dependencies (LangChain4j stubbed), Java 21 toolchain, Spotless/Checkstyle, OWASP dependency-check, Sonar gates, GitHub Actions workflow.
- Provision local Docker Compose (PostgreSQL 16, Redis 7.2, Azurite Service Bus) and developer onboarding doc covering Azure identity, App Configuration, Key Vault usage.
- Model `RecommendationProfile`, `BehaviorEvent`, repositories with optimistic locking; create Liquibase scripts (`V1__aiadv_core.sql`) applying ULID helpers, encrypted columns for embeddings, outbox table.
- Build Service Bus consumers (using virtual threads) for early events, storing feature updates and writing JSON audit logs (hashed customer IDs) via structured logging filters.
- Expose minimal admin endpoint `/internal/health/profile-cache` guarded by service principal to validate ingestion state; publish initial OpenAPI stub.
- Unit/slice tests covering repositories, event listeners, Liquibase application; document smoke instructions.

### Deliverables

- Running service skeleton with CI green, static analysis enforced, baseline OpenAPI 3.1 describing internal health endpoint.
- Liquibase migrations establishing `feature_profile`, `behavior_event`, `outbox_message` tables with encrypted fields and necessary indexes.
- Developer onboarding guide detailing local stack, secrets retrieval, and build/test workflow.

### Exit Criteria

- Manual Service Bus replay seeds sample order events; profiles persisted and visible via admin health endpoint.
- Security baseline review confirms RBAC stubs, TLS defaults, no raw PII in logs.
- Outbox table verified populated for simulated events, ready for dispatcher work in Phase 2.

## Phase 2 – Core Recommendation Engine & Synchronous API MVP

### Objectives

- Integrate LangChain4j 1.6.0 chains with Azure OpenAI vector store hybrid search and weather tool adapters, enabling checkout recommendation API.
- Implement transactional outbox dispatcher publishing `Recommendation.Suggestion.Generated` and `Recommendation.Model.InferenceLogged` events with HMAC signatures.
- Deliver first-class REST API `/api/v1/recommendations/checkout` with idempotency guard, Redis projection cache, and fallback to popular products when chains fail.

### Key Activities

- Extend schema with `recommendation_result`, `inference_ledger` columns, add Redis projection structures and caching TTL policies (5–15 s for inventory overlays).
- Implement `RecommendationApplicationService`, `RecommendationEngine`, tool ports for inventory, campaign, vector store, weather; wire Resilience4j timeouts (2.5 s) and circuit breakers per external dependency.
- Build LangChain4j prompt templates, guardrail evaluators, and fallback deterministic template chain; manage prompt assets in versioned storage.
- Implement `/api/v1/recommendations/checkout` REST controller validating scopes (`reco.recommend`), `Idempotency-Key`, and Problem+JSON taxonomy; produce OpenAPI example payloads.
- Develop outbox dispatcher using `FOR UPDATE SKIP LOCKED`, Micrometer metrics, Service Bus publisher with schema validation; define AsyncAPI for outgoing events.
- Create integration tests (Testcontainers: PostgreSQL, Redis, Service Bus, fake Azure OpenAI) covering checkout flow, fallback activation, outbox emission, event signature verification.
- Document runbook for vector store bootstrap, key rotation procedure, and fallback activation.

### Deliverables

- Synchronous checkout recommendation API returning ranked SKUs with justification codes, writing inference ledger, and emitting events.
- AsyncAPI contract and schema tests for `Recommendation.Suggestion.Generated` and `Recommendation.Model.InferenceLogged`.
- Grafana draft dashboard for inference latency and cache hit ratio (metrics emitted but not yet alerting).

### Exit Criteria

- Integration suite passes; checkout flow p95 < 750 ms in k6 smoke against sandbox dependencies.
- Events arrive in Service Bus dev topic with signature validation success; downstream stub consumers validate payload schema.
- Fallback chain triggers when LangChain4j disabled, maintaining API SLA and logging guardrail usage.

## Phase 3 – Conversational Concierge, Feedback Loop & Profile Governance

### Objectives

- Introduce conversational concierge API (`/api/v1/recommendations/conversation`) gated by `FEAT_RECO_CONCIERGE`, streaming LangChain4j responses with guardrail filters.
- Implement feedback ingestion (`/api/v1/recommendations/feedback`) with sentiment classification, profile adjustments, and `Recommendation.Feedback.Received` events.
- Provide staff-facing profile retrieval, retrain trigger endpoints, and administrative tooling for model version management.

### Key Activities

- Build streaming application service handling SSE / chunked responses, rate limiting (Bucket4j), session correlation, and token accounting metrics.
- Implement `FeedbackApplicationService`, `FeedbackClassifier`, persistence for `feedback_message`, sentiment thresholds, action-required flagging; integrate LangChain4j evaluators.
- Extend Service Bus consumers to process `Loyalty.Points.Accrued`, `Campaign.Coupon.Issued`, `Notification.Message.Delivered` events, updating feature weights and feedback loops.
- Deliver `/api/v1/recommendations/profiles/{customerHash}`, `/api/v1/recommendations/feedback`, `/api/v1/recommendations/profile-retrain`, `/api/v1/recommendations/models` endpoints abiding by RBAC scopes, audit logging, optimistic locking (`If-Match`).
- Implement outbox publisher for `Recommendation.Model.ProfileUpdated` and `Recommendation.Feedback.Received`, update AsyncAPI definitions and contract tests.
- Introduce CQRS read models (Redis + materialized views) for profile snapshots and telemetry; ensure projection rebuild jobs exist.
- Write component/integration tests for conversational flows, feedback ingestion, retrain scheduling, and event publication.
- Update documentation/runbooks on feature flag configuration, session limits, feedback escalation matrix.

### Deliverables

- Conversational concierge API in dark launch mode with guardrail enforcement and telemetry streaming.
- Feedback ingestion pipeline producing sentiment metrics and events, with admin APIs for retrain and model metadata.
- Updated OpenAPI/AsyncAPI artifacts shared with BFF, Notification, Analytics, Support teams.

### Exit Criteria

- Dark launch (≤1% traffic) demonstrates conversational flow stability; guardrails block injection attempts in synthetic tests.
- Feedback loop persists sentiment, updates profiles, emits events consumed by analytics stub; retrain endpoint schedules jobs with audit logs.
- Staff profile endpoint delivers projections with hashed identifiers, meeting privacy review checklist.

## Phase 4 – Resilience, Observability & Safety Automation

### Objectives

- Harden resilience around LangChain4j, vector store, Redis, Service Bus with circuit breakers, bulkheads, structured retries, and fallback feature flags.
- Complete observability stack: dashboards, alerts, synthetic probes, trace sampling rules, and logging redaction.
- Automate safety responses (negative feedback spikes, prompt injection detection) activating guard flags and notifying operations.

### Key Activities

- Tune Resilience4j policies per dependency, isolate thread pools (virtual thread ExecutorService) and bulkheads for inference vs feedback flows; add structured fallback metrics.
- Emit Micrometer metrics (`recommendation.inference.latency.p95`, `recommendation.vector.cache.hit_ratio`, `recommendation.chain.error.rate`, `recommendation.outbox.backlog.count`, `recommendation.feedback.negative_rate`, `recommendation.vector.drift.score`).
- Build Grafana dashboards (inference operations, conversational health, safety telemetry), Azure Monitor workbooks, Kusto queries; configure PagerDuty alerts per spec (latency, error rate, outbox backlog, drift, negative feedback).
- Implement synthetic probes (GitHub Actions, Azure Monitor) calling checkout/conversation endpoints with deterministic assertions; record results in runbook.
- Add automated safety responders: when guardrail flags or negative feedback breach thresholds, trigger `SAFE_RECO_READ_ONLY_MODE`, emit audit events, notify Teams channel.
- Run chaos drills (Toxiproxy) injecting latency/failures into Azure OpenAI, Redis, Service Bus; record recovery metrics, create residual risk register updates.
- Enhance logging with structured JSON including hashed IDs, chain metadata, token counts; integrate OpenTelemetry tracing with span attributes.

### Deliverables

- Committed dashboards, alert definitions, synthetic probe scripts, and chaos experiment reports.
- Safety automation service toggling feature flags, producing audit events, and documenting escalation workflow.
- Updated runbooks for inference latency, provider failure, outbox backlog, vector drift, safety breach scenarios.

### Exit Criteria

- Chaos drills meet recovery objectives (latency degradation resolved <15 min, outbox replay clears backlog <5 min).
- Alerting pipeline verified end-to-end (synthetic triggers fire PagerDuty/Teams notifications with correct metadata).
- Operations sign-off on observability coverage and safety automation; logs/traces validated for privacy compliance.

## Phase 5 – Production Hardening, Compliance & Progressive Rollout

### Objectives

- Validate performance, security, DR, and compliance readiness for GA rollout; finalize training and documentation for partner teams.
- Execute progressive rollout (1% → 10% → 25% → 50% → 100%) with rollback rehearsals, telemetry checkpoints, and cost monitoring.
- Close outstanding ADRs, residual risks, and governance tasks for AI operations.

### Key Activities

- Run load/performance tests at 1.5× projected peak (checkout + conversation concurrency) measuring latency, Redis/vector utilization, token budgets; tune HikariCP, executor sizing, cache TTLs.
- Conduct security assessments: penetration test, prompt-injection red-team, dependency scan, Key Vault rotation drill, event signing rotation; remediate and document exceptions with expiry in `SECURITY_EXCEPTIONS.md`.
- Rehearse disaster recovery: PostgreSQL PITR, Redis snapshot restore, Service Bus failover, vector store rehydration; update DR runbook and cadence.
- Prepare release collateral: API consumer guides, event schemas, observability how-to, feature flag rollout plan, support playbooks, compliance evidence binder.
- Execute progressive rollout with feature flag governance; collect telemetry before/after each step, run shadow mode analytics comparison, and rehearse rollback at 10% stage.
- Compile production readiness dossier capturing performance, security, DR, safety results, residual risk registry with review dates and owners.

### Deliverables

- Production readiness report signed by product, security, compliance, operations, and data science stakeholders.
- Finalized documentation set (runbooks, onboarding, experimentation guide, safety response matrix) and training sessions for Support, Marketing, Analytics.
- Release notes and feature flag governance artifacts stored in repo; residual risks tracked with mitigation timelines.

### Exit Criteria

- All critical findings resolved; medium risks documented with remediation commitments and tracking.
- Progressive rollout completes without SLO breach; rollback drill executed successfully; telemetry dashboards reflect live production metrics.

- Operations acceptance and analytics reconciliation variance <0.5% between inferred vs actual follow-up conversions.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, Liquibase baseline applied, ingestion events stored with outbox records, security baseline checklist signed | LangChain4j integration, API exposure |
| G2 (→ Phase 3) | Checkout API & outbox dispatcher passing integration tests, AsyncAPI contracts approved, fallback chain verified | Conversational concierge, feedback loop |
| G3 (→ Phase 4) | Conversational and feedback flows dark-launched, admin endpoints secured, telemetry dashboards draft ready | Resilience hardening, safety automation |
| G4 (→ Phase 5) | Observability assets live, chaos drills completed, alerting routes validated, safety automation tested | Production hardening & rollout |
| Production Launch | Load/perf, security, DR rehearsals passed; rollout plan + rollback script approved; residual risks documented | General availability |

Critical dependencies include Azure Service Bus topics (`recommendation.telemetry.v1`), vector store workspace and Cognitive Search index, Azure OpenAI deployments (GPT-4o-mini) with quota allocation, Redis enterprise namespace, Key Vault secrets/managed identity, Azure App Configuration feature flags, Inventory/Sales/Point/Coupon/Notification event availability, Analytics data lake ingestion, and corporate compliance approval for AI user experiences.

## References

- `design-docs/08-AI-Advise-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- ADRs: `ADR-0004-virtual-partitioning-strategy-hot-skus.md`, `ADR-0008-event-signing-rollout.md`, `ADR-0009-data-anonymization-strategy.md`
