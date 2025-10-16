# Support Service Implementation Plan

This roadmap details the staged delivery of the Support Service defined in `design-docs/10-Support-Service.md`, grounded in the platform guardrails from `design-docs/ski-shop-spec.md`, canonical conventions in `OLD/00-CONVENTIONS.md`, and governing ADRs (`ADR-0001`, `ADR-0008`, `ADR-0009`). Each phase builds iteratively from a secure case ledger foundation to a fully resilient, AI-assisted support operations hub that satisfies seasonal peak demand and compliance requirements.

## Guiding Principles

- **Case ledger immutability:** Persist support cases, notes, attachments, and SLA timers atomically with transactional outbox guarantees so published `Support.*` events never diverge from the source of truth.
- **Security & privacy by design:** Hash user identifiers, encrypt sensitive note payloads, honour scoped Entra ID roles, and source all secrets through Azure Key Vault with audited rotations.
- **CQRS & idempotency discipline:** Separate command and query paths, enforce `Idempotency-Key`/ETag semantics, and back schedulers with Redis to protect against duplicate event delivery.
- **Feature-flagged AI & safety modes:** Roll out LangChain4j enrichment and automation behind `FEAT_SUPPORT_AI_CLASSIFICATION` while retaining `SAFE_SUPPORT_READ_ONLY_MODE` escape hatches with telemetry guardrails.
- **Observability as a contract:** Emit golden signals (`support.case.create.latency`, `support.outbox.dispatch.lag`, `support.sla.breach.rate`, `support.ai.chain.failure_rate`) and maintain end-to-end tracing across REST, Service Bus, and AI flows before expanding surface area.

## Phase 1 – Service Bootstrap & Case Ledger Foundation

### Objectives

- Stand up the Spring Boot 3.5.x service skeleton with platform starters, security filters, Resilience4j defaults, and CI/CD governance.
- Establish PostgreSQL schema for `support_case`, `support_case_note`, `support_case_attachment`, `support_case_sla_timer`, and `outbox_event` with ULIDs, encrypted columns, and forward-only Liquibase migrations.
- Implement core domain aggregates, repositories, and `CaseApplicationService.createCase` command path persisting cases and placeholder outbox rows (dispatcher deferred).
- Provide local developer environment (Docker Compose: PostgreSQL 16, Redis 7.2, Azurite Service Bus/Blob) plus onboarding documentation covering managed identity and secret bootstrap.

### Key Activities

- Scaffold Maven module pinned to the shared BOM; enable Spotless/Checkstyle, OWASP dependency check, Sonar gates, GitHub Actions build/test/security pipeline, and container image publishing.
- Model `SupportCase`, `CaseNote`, `CaseAttachment`, `CaseSLATimer` entities with optimistic locking and auditing; generate Liquibase scripts (`V1__support_core.sql`) applying ULID helpers, encrypted columns, indexes, and attachment size guards.
- Implement repositories, domain services, and application service for basic case creation triggered by internal REST endpoint (`POST /internal/support/cases`) using `Idempotency-Key` and Problem+JSON errors.
- Configure transactional outbox insertions within the case creation transaction; expose `/actuator/health`, `/actuator/info`, `/internal/health/outbox`, and structured logging filters hashing PII.
- Add unit and slice tests (JUnit 5, Testcontainers PostgreSQL) covering Liquibase migrations, repository behavior, idempotent case creation, and outbox persistence.
- Document local run instructions, secret retrieval (Key Vault references), and test execution in `docs/` onboarding notes.

### Deliverables

- Running Support Service skeleton with CI pipeline green, container image published to the dev registry, and baseline internal case creation endpoint.
- Liquibase migrations establishing support ledger tables, encrypted columns, indexes, and transactional outbox schema.
- Developer onboarding guide describing local stack prerequisites, secret management, and troubleshooting steps.

### Exit Criteria

- Sample case creation persists case, note placeholder, SLA timer stubs, and outbox row visible through the health endpoint with no PII leakage in logs.
- Security baseline review confirms Entra ID resource server wiring, TLS defaults, and secret externalization.
- Outbox rows are produced for future dispatch, with replay tooling stubbed for Phase 2 work.

## Phase 2 – Case APIs, SLA Scheduling & Event Publication MVP

### Objectives

- Expose public REST APIs (`POST /api/v1/support/cases`, `GET /api/v1/support/cases/{id}`, `PATCH /api/v1/support/cases/{id}`, `POST /api/v1/support/cases/{id}/notes`, `POST /api/v1/support/cases/{id}:assign`) with RBAC scopes, `Idempotency-Key`, `If-Match`, and Problem+JSON responses.
- Deliver Redis-backed SLA scheduling infrastructure (sorted-set timers + background tick handler) issuing response/resolution deadlines and emitting internal warnings.
- Implement Service Bus outbox dispatcher publishing signed `Support.Case.Opened`, `Support.Case.Assigned`, and `Support.Case.NoteAdded` events with AsyncAPI contracts and consumer contract tests.
- Produce initial CQRS projections (case summary cache, SLA countdowns) and expose read-side APIs for agent consoles with cursor pagination.

### Key Activities

- Extend schema with `support_case_timeline` view and SLA timer state columns; configure Redis Lua scripts for atomic timer enqueue/dequeue and idempotent tick processing.
- Build REST controllers enforcing Entra ID scopes (`support.read`, `support.write`), `Idempotency-Key`, `If-Match`, audit logging, and request validation; generate OpenAPI 3.1 spec and reference Problem+JSON examples.
- Implement Redis-backed `SLASchedulerService`, scheduled tick executor using virtual threads, and metrics `support.sla.timer.dispatch.count` + `support.sla.tick.latency`.
- Develop outbox dispatcher using `FOR UPDATE SKIP LOCKED`, Micrometer metrics, Service Bus publisher with schema validation, HMAC signing per `ADR-0008`, and retry policy (100/300/700 ms with jitter, max 5 attempts before DLQ).
- Add AsyncAPI definitions and contract tests for `Support.Case.*` events; integrate schema validation into CI and provide consumer mocks for Notification and Analytics services.
- Create Testcontainers suite (PostgreSQL, Redis, Azurite Service Bus) verifying API command flows, SLA timer firing, and event dispatch end-to-end; add smoke k6 script for case create/read.
- Update documentation with API usage guide, SLA configuration knobs, and event consumer expectations.

### Deliverables

- Fully functional Support Case CRUD + assignment + note APIs with documented contracts and idempotency guarantees.
- Redis-based SLA scheduler generating imminent breach warnings and publishing `Support.Case.SLABreachImminent/Support.Case.SLABreached` events to the outbox.
- AsyncAPI catalogue for published events and signed messages observed in Service Bus dev namespace; contract tests shared with downstream teams.

### Exit Criteria

- End-to-end tests confirm case creation triggers `Support.Case.Opened`, assignment updates publish `Support.Case.Assigned`, and note addition emits encrypted payload metadata with no PII in logs.
- SLA timers fire within ±1s jitter tolerance, logging metrics and posting `Support.Case.SLABreachImminent` once threshold met.
- OpenAPI/AsyncAPI artifacts versioned, reviewed, and approved by Notification, Analytics, and Workforce stakeholders.

## Phase 3 – Cross-Service Event Ingestion, Attachments & Escalation Workflows

### Objectives

- Consume Delivery, Returns, Payment, and Notification events to auto-create/update cases, manage escalations, and coordinate sagas without cross-service locks.
- Enable attachments workflow via SAS token negotiation with Azure Blob, enforcing checksum validation and antivirus hooks, and extend timeline projections.
- Deliver escalation, snooze/resume, closure, and Support-to-Delivery/Sales saga callbacks, publishing remaining events (`Support.Case.Escalated`, `Support.Case.Closed`, `Support.Case.SLABreach*`).
- Provide enriched read models (timeline, attachments, SLA state) for staff and customer portals with cursor pagination and caching.

### Key Activities

- Implement Service Bus listeners for `Fulfillment.Shipment.ExceptionRaised`, `Return.RMA.Created/Approved`, `Payment.Payment.RefundFailed`, `Order.Order.Cancelled`, `Notification.Message.DeadLettered`, ensuring schema validation, deduplication, and idempotent commands.
- Extend domain logic with escalation policies, queue routing, compensation hints, snooze/resume workflows, and closure outcomes; ensure audit log entries for every state transition per `ADR-0001`.
- Build attachment preparation endpoint generating SAS upload URLs, storing metadata with checksum, virus scan result, and retention policy; integrate Azure Blob client behind bulkhead/resilience policies.
- Enhance timeline projection service to combine relational data, attachments, SLA state, and ingestion provenance; back projections with Redis caches and invalidation strategy.
- Publish additional events with AsyncAPI updates and contract tests; ensure `Support.Case.SLABreachImminent/Breached` fire from scheduler path into outbox dispatcher.
- Add integration tests (Testcontainers + WireMock) covering cross-service event ingestion, attachment lifecycle, escalation to Delivery, case closure from Returns, and Notification DLQ retry.
- Update runbooks for escalation handling, attachment triage, DLQ replay, and saga troubleshooting.

### Deliverables

- Automated event ingestion pipeline keeping support ledger synchronized with Delivery, Returns, Payment, and Notification contexts.
- Attachment management workflow with SAS issuance, checksum enforcement, and metadata persistence; documented retention and redaction processes.
- Complete Support event catalog published with schema validation and consumer contract tests for the expanded set (`Opened`, `Assigned`, `NoteAdded`, `Escalated`, `SLABreachImminent`, `SLABreached`, `Closed`).

### Exit Criteria

- Synthetic events from Delivery/Returns/Payment trigger correct case lifecycle transitions and publish downstream events with matching correlation IDs.
- Attachments upload successfully via SAS URLs, pass checksum/virus validation, and appear in timeline projections without exposing raw PII.
- Saga callbacks to Delivery/Sales executed idempotently with compensation logic verified in integration tests and runbooks signed off by operations.

## Phase 4 – AI Assistance, Search Projection, Resilience & Observability Hardening

### Objectives

- Activate LangChain4j pipelines for classification, summarization, and reply suggestions behind `FEAT_SUPPORT_AI_CLASSIFICATION`, with prompt redaction, rate limits, and cost telemetry.

- Stand up Azure Cognitive Search projection for case history lookup and AI retrieval-augmented prompts, with privacy-aware indexing and purge workflows.
- Harden resilience envelopes (Resilience4j per adapter, bulkheads, circuit breakers, rate limiting) and enrich observability (dashboards, alerts, synthetic probes, trace sampling) per platform standards.
- Deliver repair tooling (DLQ replay, projection rebuild, SLA reset) with dual-control authorization and audit logging.

### Key Activities

- Implement `CaseAIService` orchestrating LangChain4j chains across dedicated executors, prompting with redacted data, storing inference metadata, and emitting `Support.Case.AISummaryGenerated`; add fallback heuristics when flag disabled.
- Integrate Azure OpenAI credentials via Key Vault, enforce token budgeting, add monitoring metrics (`support.ai.chain.latency`, `support.ai.token.usage`, `support.ai.chain.failure_rate`), and surface guardrail violations to App Insights dashboards.
- Build search projection pipeline exporting case summaries to Azure Cognitive Search with field-level redaction, incremental updates, and purge-on-redaction jobs; provide staff query API with throttling.
- Tune Resilience4j policies for Service Bus, Blob, OpenAI, Redis, and Postgres resources; add bulkheads for AI executors and event ingestion; configure circuit breaker thresholds and fallback flows (e.g., queue-based manual triage).
- Create Grafana dashboards, Azure Monitor workbooks, and alert rules for key metrics (case create latency, outbox lag, SLA breach rate, AI failure rate, DLQ depth); wire synthetic probes for API and scheduler heartbeat.
- Implement DLQ replay CLI/API, projection rebuild scripts, SLA reset tooling with dual-authorization and audit logging per `ADR-0009` privacy requirements; document usage and guardrails.
- Conduct chaos drills (Toxiproxy) simulating OpenAI latency spikes, Service Bus throttling, Redis outage; capture recovery metrics and update residual risk register with review dates.

### Deliverables

- AI assistance features available behind feature flags with monitoring, budget enforcement, and redaction guarantees; fallback path documented.
- Search projection and staff lookup API operational with privacy controls and purge automation tied to redaction events.
- Observability assets (dashboards, alerts, probes) and repair tooling deployed, validated through chaos exercises and operations sign-off.

### Exit Criteria

- Feature flag dark launch demonstrates AI suggestions on ≤10% of staging traffic with latency <1.5s p95 and zero privacy violations; rollback path validated.
- Chaos exercises show recovery within defined SLOs (outbox backlog cleared <5 min, AI fallback engages automatically, SLA scheduler resumes within 2 min) and residual risk entries updated.
- DLQ replay and projection rebuild tools audited, with dual-control enforcement verified and logs passing security review.

## Phase 5 – Production Hardening, Compliance & Progressive Rollout

### Objectives

- Validate performance (1.5× peak load), security, compliance, and disaster recovery readiness; finalize runbooks and training for Support, Delivery, and Operations teams.
- Execute progressive rollout (dev → test → stage → prod, 1% → 10% → 25% → 50% → 100%) with telemetry checkpoints, rollback rehearsals, and cost monitoring for AI usage and storage.
- Close residual risks, dependency check exceptions, and governance tasks (AI fairness review, data retention evidence, feature flag lifecycle) prior to GA.

### Key Activities

- Run k6/Gatling load tests on case creation, note addition with attachments, SLA scheduler, AI summarization, and event ingestion at 1.5× projected peak; tune HikariCP, executor pools, Redis TTLs, and OpenAI rate limits.
- Conduct security and compliance assessments: penetration test, threat modeling (prompt injection, blob SAS abuse), OWASP dependency check, Trivy scans, Key Vault rotation drill, event signing rotation rehearsal, and privacy review for redaction workflows.
- Rehearse disaster recovery scenarios: PostgreSQL PITR restore, Redis snapshot recovery, Service Bus failover, Cognitive Search re-index, AI feature flag shutdown; update DR runbook and RTO/RPO evidence.
- Prepare release collateral: API consumer guide, event schema catalogue, observability handbook, AI usage policy, escalation matrix, support agent training modules, and compliance evidence binder.
- Execute progressive rollout with feature flag governance, synthetic probes, and rollback drills at 10% and 50% checkpoints; monitor golden signals, AI cost, and DLQ depth.
- Compile production readiness report summarizing performance, security, DR, AI safeguards, and residual risks with owners and review dates; obtain approvals from product, security, compliance, operations, and finance.

### Deliverables

- Production readiness dossier, runbooks, training assets, and release notes distributed to cross-functional stakeholders.
- Successful progressive rollout completing at 100% traffic with rollback rehearsal artifacts and telemetry baselines captured.
- Updated residual risk registry and `SECURITY_EXCEPTIONS.md` (if needed) with mitigation owners and expiry dates.

### Exit Criteria

- All critical and high security findings resolved; medium risks documented with remediation timelines and monitoring in place.
- Load, security, and DR tests meet SLO/RTO/RPO targets; observability dashboards show steady-state metrics within thresholds post-rollout.
- Operations sign-off recorded, AI usage monitored within budget, and governance artefacts archived for audit.

## Phase Transition Gates & Dependencies

| Gate | Required Evidence | Blocks Released Work |
| --- | --- | --- |
| G1 (→ Phase 2) | CI pipeline green, Liquibase baseline applied, internal case creation writing outbox rows, security baseline checklist approved | Public APIs, SLA infrastructure, outbox dispatcher |
| G2 (→ Phase 3) | REST APIs & SLA scheduler passing integration tests, signed `Support.Case.*` events observed in Service Bus, Redis projections operational | Cross-service ingestion, attachments, escalation workflows |
| G3 (→ Phase 4) | Event ingestion + escalation flows validated in staging, attachment pipeline approved by security, AsyncAPI catalogue signed off by consumers | AI rollout, search projection, resilience/observability hardening |
| G4 (→ Phase 5) | AI features dark launched with guardrails, observability dashboards live, chaos drills completed, repair tooling audited | Performance/security/DR validation, progressive rollout |
| Production Launch | Load/security/DR tests passed, rollout/rollback plan approved, governance sign-offs (security, compliance, finance) recorded, residual risks documented | General availability |

Critical dependencies: Azure Service Bus topics/subscriptions & schema registry, Redis enterprise namespace, Azure Blob storage account with malware scanning, Azure Cognitive Search service, Azure OpenAI resource & quotas, Key Vault secrets & managed identity, App Configuration feature flags, Delivery/Returns/Payment/Notification event contracts, Notification retry DLQ, Analytics ingestion pipelines, and staffed operations/support teams for escalation coverage.

## References

- `design-docs/10-Support-Service.md`
- `design-docs/ski-shop-spec.md`
- `OLD/00-CONVENTIONS.md`
- ADRs: `ADR-0001-dual-hash-revocation-strategy.md`, `ADR-0008-event-signing-rollout.md`, `ADR-0009-data-anonymization-strategy.md`
