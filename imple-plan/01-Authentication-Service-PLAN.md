# Authentication Service Implementation Plan

This plan sequences the work required to deliver the Ski Shop Authentication Service described in `design-docs/01-Authentication-Service.md` and the platform baseline (`design-docs/ski-shop-spec.md`). The roadmap is split into five incremental phases that progressively introduce functional scope, resilience, and governance until the service meets production-readiness requirements.

## Guiding Principles

- **Security first:** Every phase enforces least privilege, encrypted storage, and auditability before expanding feature scope.
- **Incremental value:** Each phase results in deployable, supportable functionality that can run in lower environments with automated validation.
- **Specification alignment:** Activities are mapped to requirements in the Authentication Service spec, ski-shop platform architecture, and shared conventions (`OLD/00-CONVENTIONS.md`).
- **Definition of done:** Phases exit only when success criteria, automated tests, documentation, and governance artifacts are satisfied.

## Phase 1 – Platform Bootstrap & Entra Integration Readiness

### Objectives

- Establish project scaffolding aligned with the shared Maven BOM and platform starter.
- Wire baseline connectivity to Azure Entra ID (sandbox tenant) with configuration managed via Azure App Configuration and Key Vault references.
- Deliver the minimal API surface (`/api/v1/auth/sessions`, `/api/v1/auth/.well-known/jwks.json`) with stubbed responses for integration contract evolution.

### Key Activities

- Generate Spring Boot 3.5.6 service using platform archetype; ensure Java 21 toolchain, Spotless/Checkstyle, and OWASP dependency check configured.
- Configure application profiles (local, dev, test) with managed identity placeholders, secret resolution, and feature flag bootstrap (`SAFE_AUTH_ENFORCEMENT`).
- Implement controller stubs returning 501/Not Implemented but with proper schema contracts, OpenAPI documentation, and Problem+JSON error handling.
- Set up local developer loop: Docker Compose (PostgreSQL, Redis, Azurite Service Bus), GitHub Actions pipeline skeleton, and FluxCD manifests.
- Author initial unit tests validating controller wiring and configuration loading.

### Deliverables

- Source repository with platform starter integration, CI pipeline running lint + unit tests.
- OpenAPI 3.1 spec published with session and JWKS endpoints (stubbed).
- Infrastructure manifests for dev cluster with placeholder secrets.

### Exit Criteria

- CI pipeline green on lint/unit stages.
- Manual smoke test demonstrating stub endpoints reachable via API Management gateway.
- Security review confirms no secrets committed, managed identity placeholders ready.

## Phase 2 – Session Lifecycle & Token Issuance Core

### Objectives

- Implement the core authentication flows: PKCE code exchange, refresh tokens, and session ledger persistence.
- Introduce transactional outbox, event publication (`Identity.User.SessionEstablished`, `Identity.User.SessionRevoked`), and Redis caching for token blacklists.
- Enforce initial security controls: single-use refresh tokens, session cap per user, JWT validation middleware.

### Key Activities

- Integrate Spring Security OAuth2 client + Nimbus JOSE; implement PKCE code exchange against Entra sandbox.
- Model session, refresh token, and outbox entities; implement repositories with optimistic locking and ULID identifiers.
- Build `AuthCommandService` and `SessionPolicyDomainService` enforcing expiry and session cap logic.
- Implement outbox publisher with polling dispatcher (synchronous first) and Service Bus topic wiring in dev.
- Add unit/slice tests for command services, repository interactions (Testcontainers PostgreSQL/Redis), and event schema tests.
- Provide Postman/VSCode REST collection for login/refresh/revoke flows.

### Deliverables

- Functional login, refresh, revoke endpoints with persistence and outbox wiring.
- Service Bus topics (`identity.sessions.v1`, `identity.security.v1`) configured in dev/test subscriptions.
- Contract tests (Spring Cloud Contract/Pact) for session endpoints.

### Exit Criteria

- k6 smoke test hitting login/refresh passes with p95 latency < 300 ms in dev.
- Outbox dispatcher publishes events; downstream mock consumer confirms idempotent processing.
- Security pen-test (dynamic) shows no critical issues in core token flow.

## Phase 3 – MFA, Risk Controls & Administrative Tooling

### Objectives

- Deliver full MFA lifecycle (TOTP + FIDO2), recovery codes, and administrative session controls per specification.
- Implement anomaly detection hooks, rate limiting, and `Identity.User.AuthFailureDetected` event emission.
- Expose session introspection API and admin endpoints for forced logout with dual approval.

### Key Activities

- Extend schema with MFA tables, encrypted secret storage (pgcrypto/KMS envelope), backup code generation.
- Implement MFA enrolment/verification/delete endpoints with domain policies, feature flags, and audit logging.
- Integrate rate limiting (Resilience4j rate limiter + Redis) and account lockout thresholds.
- Produce admin endpoints for session listing and forced revocation; enforce dual-approval workflow and audit entries.
- Update notification integration to push security alerts; ensure Notification Service can consume events.
- Expand unit/component tests covering MFA flows, rate limiting, and admin controls; add negative-path security tests.

### Deliverables

- MFA enrolment guides, QR code generation pipeline, FIDO2 metadata support.
- Audit trail records for enrolment, revocation, admin overrides (pushed to Logging & Audit Service).
- Documentation for support operations (runbooks for MFA reset, forced logout).

### Exit Criteria

- Automated tests cover ≥ 85% statements for MFA domain logic.
- Compliance review validates MFA implementation meets platform policy; SOC2 control checklist updated.
- Demo in staging showing enrolment, verification, forced logout propagating to BFF cache.

## Phase 4 – Resilience, Observability & Cross-Service Integration

### Objectives

- Harden the service with retries, circuit breakers, chaos readiness, and full observability instrumentation.
- Complete asynchronous consumer handling for upstream events (`Identity.User.Created`, `Identity.User.Disabled`) and ensure idempotent processing.
- Deliver dashboards, alerts, and runbooks aligned with the Authentication Service spec.

### Key Activities

- Configure Resilience4j policies for Entra, Redis, and Service Bus adapters; add bulkhead isolation and fallback logic (e.g., cached JWKS).
- Implement background worker for outbox publication with `FOR UPDATE SKIP LOCKED`, DLQ replay CLI, and alert hooks for backlog growth.
- Instrument service with OpenTelemetry traces, Micrometer metrics (`auth.session.create.latency`, `auth.session.revocation.lag`, `auth.mfa.failure.rate`), and structured logging (hashed identifiers).
- Build Azure Monitor + Grafana dashboards, PagerDuty alert policies, and synthetic probes (session create, revocation, JWKS freshness).
- Integration tests verifying event consumption from User Management, propagation to Notification and Analytics stubs.
- Execute chaos experiments (ToxiProxy, Service Bus outage) and document mitigation steps.

### Deliverables

- Observability dashboards, alert runbooks, and synthetic monitor configurations.
- Automated chaos test suite referenced in CI (gated in nightly runs).
- DLQ replay tooling + operational scripts for session ledger reconciliation.

### Exit Criteria

- All golden-signal SLOs monitored with alert thresholds; dry-run alerts verified.
- Chaos drills demonstrate recovery within defined RTO (≤ 5 minutes for Service Bus disruption).
- Contract and integration test suites pass in staging with real Service Bus namespace.

## Phase 5 – Production Hardening, Compliance & Release Readiness

### Objectives

- Finalize production readiness: security audits, performance benchmarks, disaster recovery, documentation, and operational onboarding.
- Ensure all remaining specification items (feature flags, audit trails, governance artifacts) are complete and validated.
- Execute progressive rollout and post-deployment verification.

### Key Activities

- Conduct full performance load test (1.5× projected peak), ensure p95 < 400 ms, CPU < 70%, DB connection pool stable.
- Run penetration test, threat modeling review, and ensure remediation of findings; update risk register with residual risks + re-evaluation dates.
- Validate backup/restore for PostgreSQL and Redis caches; document DR runbook and monthly test cadence.
- Prepare release collateral: architecture decision log updates, API reference, support playbooks, onboarding checklist.
- Execute canary rollout (1% → 10% → 25% → 100%) with feature flags and monitor fallback ratios; capture production smoke test evidence.
- Handover to operations (KT session, runbook walkthrough, escalation matrix) and schedule first scheduled chaos drill.

### Deliverables

- Production readiness report summarizing tests, audit results, and residual risks.
- Finalized runbooks (incident response, DR, key rotation, feature flag toggles) stored in ops repo.
- Signed-off release notes and go-live checklist approved by security, operations, and product owners.

### Exit Criteria

- All blocking findings resolved; remaining medium/low risks documented with mitigation timeline.
- Progressive rollout completed without breaching SLOs or triggering SEV incidents.
- Operations sign-off received; monitoring dashboards verified in production with live traffic.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI pipeline green, stub contracts published, security lint clean | Phase 2 code freeze until completed |
| G2 (→ Phase 3) | Functional login/refresh + event publication, contract tests signed by BFF | MFA backlog stories |
| G3 (→ Phase 4) | MFA flows, rate limiting, admin controls, audit logs verified | Observability tasks |
| G4 (→ Phase 5) | Chaos tests, observability dashboards, alert dry-runs, integration consumers validated | Production rollout |
| Production Launch | Load test, pen test, DR rehearsal, operations handover approvals | GA release |

Dependencies include shared platform components (Maven BOM, security libraries), infrastructure readiness (Service Bus namespace, Key Vault secrets), and downstream consumers prepared to ingest identity events.

## References

- `design-docs/01-Authentication-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
