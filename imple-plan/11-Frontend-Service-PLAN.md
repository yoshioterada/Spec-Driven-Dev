# Frontend Service (BFF) Implementation Plan

This roadmap sequences the delivery of the Frontend Service (BFF) defined in `design-docs/11-Frontend-Service.md`, aligned with the platform guardrails in `design-docs/ski-shop-spec.md`, historical conventions in `OLD/00-CONVENTIONS.md`, and pertinent ADRs (`ADR-0001`, `ADR-0004`, `ADR-0007`, `ADR-0008`, `ADR-0009`). Each phase incrementally expands capability from a secure aggregation shell to a fully resilient edge orchestration layer that safeguards downstream microservices during peak ski-season traffic.

## Guiding Principles

- **Zero-trust aggregation:** Revalidate Entra ID tokens, scopes, and geo/risk signals for every request; mask PII before caching or forwarding to downstream APIs.
- **Cache consistency & idempotency:** Leverage Redis edge caches, request coalescing, and transactional outbox patterns to keep aggregated payloads, session ledgers, and invalidation events consistent under failure.
- **Observability-first fan-out:** Propagate trace context across all downstream calls, emit golden signals (`frontend.edge.latency`, `frontend.cache.hit_ratio`, `frontend.outbox.dispatch.lag`, `frontend.fallback.rate`), and surface fallback usage as contract metrics.
- **Feature-flagged UX evolution:** Gate experimental behaviors behind `FEAT_FRONTEND_EDGE_REVALIDATE`, `SAFE_FRONTEND_BYPASS_CACHE`, and persona toggles with telemetry-based rollout and rollback hooks.
- **Operational safety:** Provide repair tooling (cache rebuild, SSE purge, outbox replay) with audit logging, dual control, and runbooks so Support and SRE teams can act during incidents without risking data integrity.

## Phase 1 – Service Bootstrap & Secure Aggregation Shell

### Objectives

- Establish NestJS 11 + Fastify service skeleton (Node.js 20) within the Turborepo, wired to shared lint/test scripts, container build, and GitHub Actions gates (lint, unit, OWASP dependency audit, Trivy scan).
- Provide baseline endpoints (`/api/v1/common/health`, `/internal/metrics`) with OpenAPI 3.1 scaffolding, structured logging, and Entra ID introspection stubs.
- Configure pnpm workspace, Docker Compose manifests (Redis edge namespace, Azurite Service Bus), managed identity bindings, and App Configuration/Key Vault bootstrap.
- Implement foundational security layers: JWT validation middleware, scope enforcement decorator, correlation-id propagation, log redaction filters.

### Key Activities

- Scaffold NestJS module with platform starter dependencies, ESLint/Prettier configs, pnpm scripts, and container image build (distroless base) published to dev registry.
- Author Terraform variables / Helm chart overlays for dev/test clusters, documenting required Azure resources (Redis Enterprise, Service Bus, Key Vault, App Config).
- Implement `AuthGuard`, correlation middleware, structured logging (pino) with hashed PII, and health endpoint that checks Redis connectivity and Key Vault secret resolution.
- Generate initial OpenAPI document via `@nestjs/swagger`, publish to docs storage, and set up Stoplight mock for Next.js teams.
- Stand up Jest unit tests for guards/middleware, Supertest smoke test for health endpoint, and configure Pact placeholder for future consumer contracts.
- Create developer onboarding guide covering local stack, secret retrieval, pnpm commands, and VS Code debug profiles.

### Deliverables

- Running BFF skeleton with CI pipeline green, container to dev registry, and health endpoint reflecting Redis/Key Vault readiness.
- OpenAPI stub documenting health/internal endpoints; Auth guard verifying JWT signature and scopes using mock keys.
- Developer onboarding documentation and local Docker Compose stack validated.

### Exit Criteria

- Health endpoint returns `200` with dependency matrix; CI includes lint + unit + container scan; no secrets in repository.
- Security review confirms token validation pipeline, log redaction, and App Config/Key Vault integration stubs.
- Redis connection verified locally and via automated smoke test; ready to ingest aggregation logic in Phase 2.

## Phase 2 – Customer Experience APIs, Edge Cache & Session Ledger Foundation

### Objectives

- Deliver customer-facing aggregation endpoints: `GET /api/v1/customer/home`, `GET /api/v1/customer/orders`, `GET /api/v1/customer/notifications/badges`, `POST /api/v1/customer/sessions/invalidate` with RFC7807 error handling, `Idempotency-Key`, and persona-aware payloads.
- Implement Redis-backed edge cache repository, deterministic cache keys, request coalescing guards (NX locks), and sanitized payload storage.
- Stand up session ledger (Redis hashes) and transactional outbox table in PostgreSQL (shared infra) for `Frontend.Session.Invalidated` events.
- Build downstream HTTP client adapters (Inventory, Sales, Payment, AI Advise) with typed OpenAPI SDKs, 800 ms timeouts, and Resilience4j-equivalent policies (retry 100/300/700 ms + jitter, per-client circuit breakers).
- Provide integration tests (Testcontainers: Redis, Azurite Service Bus) validating customer home flow, cache miss/hit behavior, session invalidation publishing, and outbox dispatch.

### Key Activities

- Extend schema with `frontend_outbox` table (sequence ids, HMAC signature columns) and configure Knex migrations; wire TypeORM or Prisma for the outbox repository.
- Implement `CustomerPortalController`, `CustomerExperienceAppService`, `EdgeCacheRepository`, `SessionLifecycleAppService` skeleton with sanitized caching + outbox writes.
- Integrate Azure Service Bus publisher (using managed identity) to emit signed `Frontend.Session.Invalidated`; add AsyncAPI v1 catalogue for published events and consumer mock for Notification/Analytics.
- Build introspection client wrapper hitting Authentication service, with caching and fallback to JWKS validation if introspection unavailable.
- Write Jest + Supertest tests for controllers, contract tests for aggregator payloads, and k6 smoke scenario covering aggregated home route.
- Document API usage for Next.js teams, including sample responses, fallback headers, and idempotency guidelines.

### Deliverables

- Customer aggregation endpoints serving sanitized payloads with caching, coalescing, and idempotent session invalidation.
- Redis cache metrics (hit/miss, eviction) exposed via Prometheus and trace propagation across downstream HTTP calls.
- AsyncAPI catalogue for `Frontend.Session.Invalidated`; outbox dispatcher publishing events to Service Bus dev namespace.

### Exit Criteria

- End-to-end tests confirm cache hit ratio tracking, fallback on downstream timeout returns cached snapshot with `x-cache-fallback` header, and session invalidation event observed on Service Bus.
- OpenAPI/AsyncAPI artifacts reviewed by Next.js teams and Notification consumers; idempotency tests pass (duplicate POST returns same response).
- Operational runbook drafted for cache flush and outbox replay using new tooling endpoints.

## Phase 3 – Admin APIs, Event Ingestion & Real-Time Badge Flows

### Objectives

- Implement corporate admin endpoints: `GET /api/v1/admin/operations/dashboard`, `GET /api/v1/admin/cases/queues`, `GET /api/v1/admin/inventory/alerts`, `POST /api/v1/admin/sessions/revoke`, `GET /api/v1/admin/feature-flags/evaluate` with dual-authorization and persona scoping.
- Deliver SSE gateway (`/api/v1/common/sse`) broadcasting badge updates and session revocation signals with connection throttling and audit logging.
- Consume external events (`Identity.User.SessionRevoked`, `User.Profile.Updated`, `Support.Case.Assigned`, `Campaign.Coupon.Issued`, `Inventory.Stock.ReservationExpiring`) to drive cache invalidation, badge updates, and Edge cache priming.
- Expand event publication to include `Frontend.EdgeCache.Primed`, `Frontend.Portal.BadgeUpdated`, `Frontend.Performance.Degraded`, ensuring transactional outbox coverage and HMAC signatures.
- Enrich read projections (portal preferences, persona versions) and provide tooling to evict caches by persona/subject.

### Key Activities

- Build `AdminPortalController`, `AdminOperationsAppService`, `SSEHubService`, request coalescing for admin routes, and SSE connection manager enforcing persona quotas.
- Implement Service Bus consumers for incoming events with schema validation (Zod), deduplication (Redis), and idempotent command dispatch; configure DLQ monitoring and replay CLI.
- Extend AsyncAPI catalogue for additional `Frontend.*` events and create Pact JS contracts for BFF↔Next.js SSE payloads.
- Add Playwright (API mode) tests simulating SSE client, event ingestion, and badge updates; integration tests verifying dual-approval admin session revocation writes outbox row and publishes event.
- Document feature flag governance for admin routes, SSE troubleshooting runbook, and event field definitions for downstream analytics.

### Deliverables

- Fully functional admin aggregation flows with SSE updates, dual-authorization session revocation, and persona-specific caches.
- Event ingestion pipeline synchronizing caches with upstream context changes, populating portal preferences and emitting `Frontend.EdgeCache.Primed/Frontend.Portal.BadgeUpdated`.
- Tooling endpoints/CLIs for cache eviction, SSE purge, and outbox replay with audit trails.

### Exit Criteria

- Synthetic events replayed into Service Bus update caches within <1s, SSE stream delivers badge updates to subscribers, and fallback path documented.
- Dual authorization logs stored for staff session revocation; security signs off on approval workflow.
- AsyncAPI catalogue approved by Support, Notification, and Analytics teams; integration tests green in CI.

## Phase 4 – Resilience, Performance, & Observability Hardening

### Objectives

- Tune resilience envelopes: request coalescing, per-route semaphores, circuit breakers, structured concurrency budgets, Redis Lua scripts for atomic TTL extension, and fallback strategies with skeleton responses.
- Expand observability: Micrometer/OpenTelemetry metrics, Application Insights dashboards, Grafana panels (latency, cache hit ratio, fallback rate, SSE connections), Kusto queries, PagerDuty/Teams alerts.
- Implement feature-flagged enhancements (`FEAT_FRONTEND_EDGE_REVALIDATE`, `SAFE_FRONTEND_BYPASS_CACHE`), prefetch orchestration (`/api/v1/common/prefetch`), and background cache warmers.
- Deliver repair tooling automation (CLI + authenticated APIs) for cache rebuild, SSE purge, persona sync, and outbox replay with dual-control enforcement and audit logging.
- Conduct chaos and load drills simulating downstream outages, Service Bus throttling, Redis failure, SSE surge; capture recovery metrics and update residual risk registry.

### Key Activities

- Instrument fan-out orchestrator with latency budgets (p95 400 ms), fallback counters, and `Frontend.Performance.Degraded` emission when thresholds exceeded.
- Build Grafana dashboards, Azure Monitor workbooks, synthetic probes (prefetch route, SSE heartbeat, session invalidation), and alert rules with runbook links.
- Integrate feature flag SDK, guard prefetch/coalescing behaviors, and document rollout + rollback steps with metrics to monitor.
- Implement CLI/REST repair suite with dual authorization, auditing, and rate limits; ensure logs hashed and stored per `ADR-0001/0009`.
- Run k6/Gatling load tests (home, dashboard, SSE) and Toxiproxy chaos tests (downstream latency spike, Redis outage) verifying fallback and alert triggers.

### Deliverables

- Observability assets, alerting, synthetic probes, and feature-flagged resilience improvements deployed and validated.
- Repair tooling available with documentation and security approval; dual-control enforcement verified.
- Chaos experiment reports with remediation actions and updated residual risk register entries.

### Exit Criteria

- Chaos drills demonstrate recovery within defined SLOs (fallback ratio <30% for <5 min, outbox backlog cleared <3 min, SSE recover <60 sec); synthetic probes green.
- Alerts routed to PagerDuty/Teams with on-call acknowledgment; dashboards reviewed by SRE/Support leadership.
- Feature flag dark launches executed with telemetry sign-off; rollback procedures tested.

## Phase 5 – Production Hardening, Compliance & Progressive Rollout

### Objectives

- Validate performance at 1.5× projected peak, security posture (penetration test, dependency review), privacy controls (PII masking, App Config audits), and disaster recovery drills.
- Prepare operational collateral: API consumer guides, SSE runbooks, feature flag lifecycle docs, cache governance policy, on-call training, and cost monitoring (Redis, OpenAI usage).
- Execute progressive rollout (dev → test → stage → prod, 1% → 10% → 25% → 50% → 100%) with rollback rehearsals and analytics baselines compared against Next.js telemetry.
- Close outstanding ADR actions, dependency exceptions (`SECURITY_EXCEPTIONS.md`), audit evidence for cache retention + event signatures, and align budgets for AI/Redis consumption.

### Key Activities

- Run load tests (checkout surge, admin dashboard, SSE fan-out) at 1.5× peak; tune Fastify worker count, Node heap limits, Redis pool, and Service Bus batch sizes.
- Conduct security assessments: penetration test, threat modeling (session hijack, SSE abuse), npm audit, license scan, Key Vault rotation drill, Service Bus key rotation, App Config flag review.
- Execute DR rehearsals: Redis snapshot restore, Service Bus regional failover, outbox replay, SSE reconnection, Next.js rollback coordination.
- Produce production readiness dossier (performance, security, DR, feature flags, residual risks) and run training sessions for Support, Marketing, and Operations teams.
- Roll out progressively with telemetry checkpoints; perform rollback drill at 10% traffic; monitor `frontend.edge.latency`, `frontend.cache.hit_ratio`, `frontend.fallback.rate`, `frontend.session.revocation.lag`.
- Update residual risk registry, finalize compliance binder (PII masking, log hashing, session retention policy), and capture approvals from product, security, compliance, finance.

### Deliverables

- Production readiness report, runbooks, training materials, and release notes distributed to cross-functional teams.
- Completed rollout with telemetry baselines, rollback rehearsal evidence, and cost monitoring dashboards.
- Updated residual risk registry and `SECURITY_EXCEPTIONS.md` (if applicable) with owners and expiry dates.

### Exit Criteria

- Load/security/DR tests meet targets; no critical findings open; medium risks timeboxed with mitigation plans.
- Progressive rollout completes without SEV incidents; rollback rehearsed; monitoring confirms steady-state SLO compliance.
- Operations acceptance recorded; governance and compliance artefacts archived for audit.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI pipeline green, health endpoint live, security baseline checklist passed, local stack documented | Customer aggregation, cache/session ledger, outbox dispatcher |
| G2 (→ Phase 3) | Customer APIs + cache/session ledger passing integration tests, `Frontend.Session.Invalidated` events observed in Service Bus, OpenAPI reviewed | Admin flows, event ingestion, SSE broadcasting |
| G3 (→ Phase 4) | Admin APIs/SSE working in staging, event ingestion validated, AsyncAPI catalogue signed off, tooling endpoints secured | Resilience tuning, observability assets, feature flag rollout |
| G4 (→ Phase 5) | Chaos & load drills completed, observability dashboards + alerts live, repair tooling audited | Performance/security/DR validation, progressive rollout |
| Production Launch | Load/security/DR certifications, rollout/rollback plan approved, governance sign-offs recorded, residual risks documented | General availability |

Critical dependencies: Turborepo mono-repo alignment, Azure Front Door/API Management policies, Redis Enterprise namespace, Azure Service Bus topics/subscriptions, Authentication introspection API, downstream service OpenAPI contracts, Key Vault secrets, App Configuration feature flags, Next.js client integration, Analytics dashboards, Notification consumption of `Frontend.*` events, and staffed operations/on-call coverage.

## References

- `design-docs/11-Frontend-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- ADRs: `ADR-0001-dual-hash-revocation-strategy.md`, `ADR-0004-virtual-partitioning-strategy-hot-skus.md`, `ADR-0007-multi-gateway-routing-and-failover.md`, `ADR-0008-event-signing-rollout.md`, `ADR-0009-data-anonymization-strategy.md`
