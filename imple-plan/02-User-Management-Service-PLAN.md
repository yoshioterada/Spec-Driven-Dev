# User Management Service Implementation Plan

This roadmap sequences the work required to implement the Ski Shop User Management Service described in `design-docs/02-User-Management-Service.md` while honoring the platform baseline in `design-docs/ski-shop-spec.md`. Each phase delivers deployable value, expands capabilities, and satisfies the service's security, privacy, and reliability obligations.

## Guiding Principles

- **Security and privacy first:** Enforce least privilege, encrypted storage, auditability, and data minimization before expanding scope.
- **Incremental hardening:** Add resilience controls, observability, and governance artifacts as functionality grows.
- **Specification alignment:** Map features to the service design spec, platform conventions, and ADR guardrails to preserve consistency.
- **Definition of done:** Exit each phase only when functional, testing, documentation, and operational criteria are complete.

## Phase 1 – Platform Bootstrap & Core Profile Ledger

### Objectives

- Establish service scaffolding aligned with the shared Maven BOM, platform starters, and governance pipelines.
- Deliver minimal profile CRUD APIs (`/api/v1/users`) supporting idempotent create, fetch with ETag, and update/delete stubs.
- Stand up PostgreSQL schema, Liquibase migrations, and Redis cache scaffolding with managed identities and secret management ready.

### Key Activities

- Generate Spring Boot 3.5.6 project using platform archetype; configure Java 21 toolchain, Spotless, Checkstyle, and dependency-check gates.
- Define Liquibase baseline migration for `profile`, `profile_contact`, and `outbox_event` tables with ULID identifiers and auditing columns.
- Implement controller stubs returning Problem+JSON envelopes, request validation, and idempotency header enforcement.
- Configure application profiles (local/dev/test) leveraging Azure App Configuration, Key Vault references, and feature flag placeholders (e.g., `FEAT_USER_PROFILE_PATCH`).
- Build local developer stack via Docker Compose (PostgreSQL, Redis, Azurite Service Bus) and provision CI pipeline stages (lint, unit tests).
- Write initial unit and slice tests covering controller wiring, request validation, and repository bootstrapping (Testcontainers PostgreSQL).

### Deliverables

- Source repository with platform starter integration, passing CI pipeline (lint/unit).
- OpenAPI 3.1 contract documenting profile endpoints and Problem+JSON errors.
- Liquibase migration scripts, Flyway checksum validation disabled, and database README for local onboarding.

### Exit Criteria

- CI pipeline green for lint and unit stages; no secrets committed.
- Manual smoke test showing stubbed profile endpoints reachable through API Management gateway.
- Security review approves baseline configuration (managed identities, secret placeholders, TLS configuration).

## Phase 2 – Role Lifecycle & Event-Driven Architecture

### Objectives

- Implement role assignment APIs with optional dual approval, optimistic locking, and audit trail support.
- Introduce transactional outbox publisher, Azure Service Bus topics (`user.profile.v1`, `user.role.v1`), and Redis idempotency ledger.
- Complete core profile mutation flows with optimistic locking, versioned DTOs, and hash-based audit snapshots.

### Key Activities

- Extend domain model with `role_assignment`, `role_approval`, audit tables, and relevant Liquibase migrations.
- Implement `ProfileCommandService`, `RoleAssignmentService`, and policy services enforcing RBAC guardrails and idempotency semantics.
- Develop REST endpoints for role grant, approval, revoke flows, including feature flag enforcement (`FEAT_USER_DUAL_APPROVAL_ROLE_GRANT`).
- Implement transactional outbox pattern with polling publisher (synchronous) and Service Bus topic wiring in dev/test environments.
- Add Testcontainers-based integration tests for repository locking, outbox persistence, and contract tests (Spring Cloud Contract/Pact) for profile and role APIs.
- Provide Postman/VS Code REST collection demonstrating create/update/delete profile and role flows with idempotency headers.

### Deliverables

- Functional profile and role APIs with persistence, optimistic locking, and event publication.
- Service Bus topics and subscriptions provisioned for downstream consumers (Notification, Authentication, Analytics).
- Contract test artifacts shared with consumer teams and stored in CI pipeline.

### Exit Criteria

- k6 smoke test for profile and role flows reaches p95 < 300 ms in dev environment.
- Outbox dispatcher publishes events; downstream mock consumer confirms idempotent processing and schema compliance.
- Internal security test validates RBAC flows and approval gates; no critical findings.

## Phase 3 – Consent, Preferences, & Privacy Controls

### Objectives

- Deliver communication preference APIs, consent policy enforcement, and notification bounce handling.
- Implement anonymization and logical deletion pipeline with Spring Batch, encrypted storage, and audit trail emission.
- Integrate rate limiting, abuse detection hooks, and notification event consumption (`Notification.ContactChannel.Bounced`).

### Key Activities

- Expand schema with `profile_preference`, `profile_consent`, anonymization metadata, and Vault-backed encryption keys.
- Implement preference endpoints with per-key validation, rate limiting (Resilience4j + Redis), and audit logging.
- Build anonymization job (Spring Batch + virtual threads) with reversible compensations, backup code generation, and `User.Profile.Anonymized` events.
- Consume Notification bounce events to mark unverified contact channels and schedule re-verification workflows.
- Extend automated tests (unit, component, integration) covering consent enforcement, anonymization, dual approval audits, and failure scenarios.
- Document support runbooks for anonymization requests, consent disputes, and bounce remediation.

### Deliverables

- Fully functional preference and consent APIs with backing policy enforcement.
- Anonymization job, scheduling configuration, and operational dashboards highlighting job duration and backlog.
- Updated OpenAPI specification and event schemas reflecting new consent and anonymization fields.

### Exit Criteria

- Automated test coverage ≥ 85% for consent and anonymization domain logic with mutation testing baseline recorded.
- Compliance review confirms GDPR/SOC2 privacy controls implemented; residual risks documented with follow-up dates.
- Demo in staging showing anonymization execution, event publication, and downstream Notification cache invalidation.

## Phase 4 – Resilience, Observability & Cross-Service Integrations

### Objectives

- Harden resilience with retries, circuit breakers, bulkheads, and chaos testing across database, Redis, and Service Bus interactions.
- Implement asynchronous consumers for Authentication events (`Identity.User.SessionEstablished`, auth failure signals) updating projections.
- Deliver observability stack: Micrometer metrics, OpenTelemetry traces, structured logging, dashboards, alerts, and runbooks.

### Key Activities

- Configure Resilience4j policies (retry, circuit breaker, rate limiter) with platform default envelopes; add fallback caching for profile reads.
- Implement background outbox worker using `FOR UPDATE SKIP LOCKED`, DLQ replay tooling, and alert hooks for backlog thresholds.
- Instrument service with Micrometer metrics (`user.profile.update.latency`, `user.role.grant.failure_rate`, `user.anonymization.job_duration`) and tracing; propagate correlation IDs across REST and messaging.
- Build Grafana dashboards, Azure Monitor alerts, PagerDuty escalation policies, and synthetic probes for profile lookup and role grant flows.
- Integrate Authentication event consumer updating last-auth timestamps with throttled writes and verifying idempotency.
- Execute chaos experiments (database latency, Service Bus unavailability) with ToxiProxy and document mitigation steps.

### Deliverables

- Observability dashboards, alert policies, and synthetic monitoring scripts stored in ops repo.
- DLQ replay CLI/tooling with runbooks for event backlog, plus automated chaos suite integrated into nightly CI job.
- Updated onboarding documentation covering resilience configuration, tracing, and troubleshooting.

### Exit Criteria

- Chaos drills demonstrate recovery within defined RTO (≤ 5 minutes for broker outage); alerts fire and auto-close per runbooks.
- All golden-signal SLOs monitored with alert thresholds; dry-run confirmations captured.
- Contract and integration test suites pass in staging with real Service Bus and Authentication integration enabled.

## Phase 5 – Production Hardening, Compliance & Release Readiness

### Objectives

- Finalize performance, security, compliance, and operational readiness for production launch.
- Execute progressive rollout, validate DR plans, and ensure operations onboarding is complete.
- Close remaining specification items (feature flag governance, ADR updates, documentation, training).

### Key Activities

- Run full performance benchmark (1.5× projected peak) validating p95 API latency < 350 ms, CPU < 70%, DB pool stability, and cache hit ratios.
- Conduct penetration test, threat modeling review, and remediate findings; update risk register with residual risks and re-evaluation dates.
- Test backup/restore, failover procedures for PostgreSQL, Redis, and Service Bus; document DR runbooks and monthly validation schedule.
- Prepare release collateral: architecture decision updates, API reference, consumer integration guides, support playbooks, and KT materials.
- Execute canary rollout (1% → 10% → 25% → 100%) with feature flags and monitor fallback ratios; capture production smoke test and rollback evidence.
- Hand off to operations with training sessions, escalation matrix, and scheduled chaos/DR drills.

### Deliverables

- Production readiness report summarizing load tests, security audits, DR rehearsals, and residual risk acceptances.
- Finalized runbooks (incident response, data deletion/anonymization, rate limiting adjustments, DLQ replay) approved by operations.
- Release notes and go-live checklist signed by security, compliance, operations, and product stakeholders.

### Exit Criteria

- All blocking findings resolved; medium/low risks tracked with target remediation dates.
- Progressive rollout completes without SEV incidents or SLO breaches; rollback plan validated.
- Operations sign-off received; dashboards and alerts verified under live traffic.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI green, Liquibase migrations validated, OpenAPI published, security baseline approved | Role lifecycle development |
| G2 (→ Phase 3) | Functional profile/role flows with events, contract tests signed off, outbox dispatcher stable | Consent and anonymization backlog |
| G3 (→ Phase 4) | Preference/consent APIs, anonymization job, compliance review accepted | Resilience and observability tasks |
| G4 (→ Phase 5) | Chaos tests, observability dashboards, Authentication integration validated | Production hardening and rollout |
| Production Launch | Load/perf tests, pen test, DR rehearsal, ops handover approvals | General availability release |

Dependencies include shared platform components (Maven BOM, policy libraries), infrastructure readiness (Service Bus namespace, Key Vault secrets, Azure Monitor workspaces), and downstream consumers prepared to ingest `user.*` events.

## References

- `design-docs/02-User-Management-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
