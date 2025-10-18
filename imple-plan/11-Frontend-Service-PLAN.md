# Frontend Service (BFF) Implementation Plan

This plan converts the detailed specification in `design-docs/11-Frontend-Service.md` into a five-phase delivery roadmap. Each phase ends with verifiable outcomes that advance the service toward production readiness while respecting the platform priorities (Security > Data Integrity > Availability > Performance > Feature Velocity).

## Guiding Principles

- **Specification fidelity:** Activities reference explicit requirements from the design doc (API surface, caching, feature flags, event flows, observability) and the enterprise architecture guardrails.
- **Secure-by-default:** Token validation, PII masking, auditability, and zero-trust policies are introduced before exposing broad functionality.
- **Incremental value:** Every phase produces deployable functionality with automated validation, documentation, and operational artifacts.
- **Outbox & event discipline:** Any state change triggering cache invalidation or notifications must flow through the transactional outbox with signed events.
- **Operational readiness:** Resilience, observability, and runbooks mature alongside feature scope rather than becoming tail work.

## Phase 1 – Platform Scaffolding & Edge Security Baseline

### Objectives

- Establish the NestJS 11 (Fastify) codebase aligned with the shared Turborepo, BOM, linting, and testing conventions.
- Implement foundational security: Azure Entra ID token validation, correlation metadata propagation, and Entra scope enforcement guards.
- Deliver minimal but functional shell endpoints (`/api/v1/customer/home`, `/api/v1/common/health`) returning placeholder payloads and RFC7807 Problem+JSON errors to unblock contract evolution.

### Key Activities

- Generate project skeleton using platform template; configure `pnpm`, ESLint, Prettier, Jest, Pact, OpenAPI generation, and GitHub Actions workflow.
- Wire Fastify adapter, global interceptors for trace context, structured logging (PII hashed), and centralized exception filters.
- Configure Azure App Configuration + Key Vault integration for feature flags and secrets; stub `RedisEdgeClient` and Service Bus connectors with health checks.
- Implement authentication middleware validating RS256 tokens, scopes (`customer`, `staff`, `admin`), `Idempotency-Key` header presence, and ETag/coalescing hooks.
- Author basic OpenAPI 3.1 spec, Postman/VS Code REST collection, and CI pipeline stages (lint, unit tests, schema checks).

### Deliverables & Exit Criteria

- Repository with runnable NestJS service, lint/test pipeline green, health endpoint exposing dependency matrix.
- Token validation and error handling verified via automated tests and manual smoke through API Management.
- Documentation covering local dev workflow (Docker compose for Redis/Service Bus emulator) and security posture summary.

## Phase 2 – Customer Experience Aggregation & Edge Cache Foundations

### Objectives

- Implement customer-facing aggregation flows (`/api/v1/customer/home`, `/api/v1/customer/orders`, `/api/v1/customer/notifications/badges`, `/api/v1/customer/coupons/eligible`, `/api/v1/customer/sessions/invalidate`, `/api/v1/common/prefetch`, `/api/v1/customer/sessions/context`, `/api/v1/customer/sessions/heartbeat`).
- Establish Redis-backed edge cache, request coalescing locks, and persona-aware cache key computation with sanitization.
- Integrate downstream clients (Catalog, Inventory, Sales, Loyalty, Support, Delivery, AI Advise) with resilience defaults, schema validation (Zod), and tracing propagation.

### Key Activities

- Build customer controllers, application services, and domain services (`CustomerExperienceAppService`, `PersonaComposerDomainService`, `SessionLifecycleAppService`) covering the full customer/API utility surface defined in Sections 6.1 and 6.3 of the spec.
- Implement Redis repositories (`EdgeCacheRepository`, `PortalPreferenceRepository`) with TTL policies, version stamps, cache busting hooks, and locale-aware cache keys.
- Add transactional outbox schema and publisher skeleton for `Frontend.Session.Invalidated` and `Frontend.EdgeCache.Primed` events; ensure write paths persist outbox rows.
- Develop integration tests (Testcontainers Redis + pact stubs) validating aggregation, caching fallback, idempotent session invalidation, heartbeat extensions, and prefetch warming.
- Seed default portal preferences, Accept-Language propagation, English/Japanese localisation bundles, and feature flag checks for new UI elements (`FEAT_FRONTEND_EDGE_REVALIDATE`, `SAFE_FRONTEND_SESSION_STRICT`).
- Cross-check aggregated payloads against the screen catalogue (Sections 9.6–9.8) to confirm every widget and fallback path receives required fields, including AI advise fallbacks and loyalty/coupon data.

### Deliverables & Exit Criteria

- Customer endpoints returning composed payloads with successful downstream fan-out, cache hit/miss metrics, and fallback headers.
- Outbox populated for session invalidation flows; mock Service Bus consumer validates envelope schema.
- Test coverage for customer flows ≥ 80% statements; contract tests signed by frontend teams.

## Phase 3 – Corporate Admin Console, SSE, and Event Consumption

### Objectives

- Deliver corp admin endpoints (`/api/v1/admin/operations/dashboard`, `/api/v1/admin/cases/queues`, `/api/v1/admin/inventory/alerts`, `/api/v1/admin/sessions/revoke`, `/api/v1/admin/feature-flags/evaluate`) and shared SSE stream (`/api/v1/common/sse`).
- Implement Service Bus consumers for inbound events (`Identity.User.SessionRevoked`, `User.Profile.Updated`, `Campaign.Coupon.Issued`, `Support.Case.Assigned`, `Inventory.Stock.ReservationExpiring`).
- Provide badge updates, SSE broadcasting, dual-approval admin session revocation, and feature flag evaluation caching per persona/store.

### Key Activities

- Extend application layer with `AdminOperationsAppService`, SSE gateway, and badge update logic; enforce RBAC, per-store scoping, SSE connection limits (429 on breach), and dual-approval workflow for staff logout.
- Complete `SessionInvalidationConsumer` and event-driven cache invalidation strategy linking Redis versioning to inbound events.
- Publish additional events (`Frontend.Portal.BadgeUpdated`, `Frontend.Performance.Degraded`) from SSE success paths and fallback triggers; integrate with outbox dispatcher.
- Add component/integration tests for SSE throttling, event consumer idempotency, admin workflows, and audit logging.
- Update OpenAPI + AsyncAPI docs, SSE usage guide, and operations runbook for badge stream maintenance.

### Deliverables & Exit Criteria

- Admin console APIs and SSE stream verified against design doc acceptance criteria via Playwright API mode tests.
- Inbound events processed idempotently, confirm cache invalidation and SSE update propagation in dev environment.
- Audit logs and structured metrics emitted for admin actions, SSE connections, and badge updates.

## Phase 4 – Resilience, Observability, and Feature-Flag Governance

### Objectives

- Harden network resilience (timeouts, retries, circuit breakers, bulkheads) and implement fallback strategies (cached snapshots, skeleton payloads) for all endpoints.
- Finalize observability: OpenTelemetry traces, Micrometer metrics (via OTEL), structured logs, Grafana dashboards, alert thresholds (latency, fallback ratio, DLQ growth).
- Complete transactional outbox dispatcher (batching, `FOR UPDATE SKIP LOCKED`, DLQ replay CLI) and Service Bus publishing with HMAC signatures.

### Key Activities

- Apply Resilience4j policies per downstream client, configure jittered retry (100/300/700 ms), circuit breaker thresholds, and request coalescing toggles.
- Implement fallback decorators returning cached snapshots with freshness headers, skeleton responses, and Problem+JSON metadata when data integrity risk detected.
- Instrument service with metrics (`frontend.cache.hit.rate`, `frontend.sse.active_connections`, `frontend.badge.update.lag`, `frontend.outbox.backlog`), distributed traces, and structured logs (hash userId).
- Provision Grafana dashboards, Azure Monitor alerts, synthetic probes, and chaos experiments (Service Bus outage, Redis latency spike) with documented runbooks.
- Deliver configuration automation for feature flags (App Configuration) with rollout scripts, rollback plans, and telemetry hooks per flag (Section 11 policy).

### Deliverables & Exit Criteria

- Chaos test suite and resilience scenarios documented; fallback behaviour validated under induced failures.
- Observability artifacts reviewed with SRE: dashboards live, alerts dry-run verified, traces visible in Application Insights.
- Outbox dispatcher publishing to real Service Bus namespace with DLQ/RPO runbooks tested.

## Phase 5 – Production Hardening, Performance & Rollout Readiness

### Objectives

- Finalize compliance artifacts, performance testing, security review, and operational onboarding for GA release.
- Validate progressive rollout (feature flags + FluxCD), DR procedures, support tooling (`rebuild-edge-cache`, `replay-frontend-events`, `sse:purge`).
- Complete documentation (runbooks, ADRs, onboarding guides) and secure stakeholder sign-offs.

### Key Activities

- Execute load tests (1.5× peak traffic) covering home, orders, admin dashboard, SSE streams; ensure p95 latency < 400 ms, cache hit rate targets met.
- Conduct penetration test, threat modeling review, and update residual risk register with re-evaluation dates.
- Rehearse DR: Redis cache rebuild, outbox replay, Service Bus failover; document step-by-step runbooks and recovery SLAs.
- Perform canary rollout (1% → 10% → 25% → 50% → 100%) with telemetry gating; validate rollback switches for critical feature flags (`SAFE_FRONTEND_*`, `FEAT_RECO_*`).
- Finalize support collateral: incident response matrix, SSE troubleshooting, feature flag governance checklist, and training for Support/Operations teams.

### Deliverables & Exit Criteria

- Performance, security, and DR reports approved; no outstanding high-severity findings.
- Production readiness review sign-off from security, SRE, product, and support stakeholders.
- Feature flags documented with monitoring IDs; operational handover complete.

## Phase Transition Gates & Dependencies

| Gate | Evidence Required | Blocks Next Phase |
| --- | --- | --- |
| G1 (→ Phase 2) | CI pipeline green, security middleware operational, OpenAPI stub published | Customer aggregation stories |
| G2 (→ Phase 3) | Customer endpoints functional with cache + outbox, contract tests approved by frontend teams | Admin/SSE development |
| G3 (→ Phase 4) | Admin APIs and SSE live in dev, inbound events processed, audit logs confirmed | Resilience/observability backlog |
| G4 (→ Phase 5) | Resilience policies, observability dashboards, chaos drills, signed AsyncAPI | Production hardening tasks |
| Launch | Load/perf, pen test, DR rehearsal, feature flag rollout plan approved | GA deployment |

Dependencies span shared platform components (Redis cluster, Service Bus namespace, Azure App Configuration, Key Vault secrets), upstream service contracts (Authentication, Inventory, Sales, Support, etc.), and UI teams ready to consume BFF APIs.

## References

- `design-docs/11-Frontend-Service.md`
- `design-docs/ski-shop-spec.md`
- `.github/copilot-instructions.md` (enterprise guardrails)
