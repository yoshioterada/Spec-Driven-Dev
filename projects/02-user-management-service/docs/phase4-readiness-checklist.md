# Phase 4 – Resilience, Observability & Cross-Service Integrations Readiness

> Updated: 2025-10-02

Use this checklist to verify the User Management Service satisfies the Phase 4 exit criteria before promoting to Phase 5.

## 1. Resilience Controls

- [x] Retry, circuit breaker, and bulkhead policies configured for profile reads, cache usage, and Service Bus outbox publishing (`application.yml`).
- [x] Idempotent cache fallback implemented and covered by automated tests (`ProfileReadResilienceChaosTest`).
- [x] Role assignment and session activity flows expose Micrometer timers and counters for success/failure tracking.
- [x] Outbox dispatcher uses `FOR UPDATE SKIP LOCKED`, bounded retries, and failure demotion to DLQ when retry budget is exhausted.

## 2. Observability & Alerting

- [x] Golden-signal Grafana dashboard stored in `ops/observability/grafana/user-management-phase4.json`.
- [x] Azure Monitor metric alerts and log-based diagnostics baselined in `ops/observability/azure-monitor-alerts.json`.
- [x] Synthetic probe scripts for profile lookup and role grant flows added under `ops/observability/synthetic-probes/`.
- [x] Logback JSON layouts include traceId/correlationId and redact hashed user identifiers.

## 3. Messaging & DLQ Operations

- [x] Session activity consumer tests (`SessionActivityMessageHandlerTest`) cover happy path and malformed payload handling.
- [x] Outbox chaos regression protects against Service Bus outages (`OutboxEventDispatcherChaosTest`).
- [x] DLQ replay tooling script (`ops/messaging/replay-dlq.sh`) published with dry-run/transfer support.
- [x] Runbook documents DLQ inspection, replay, and alert thresholds.

## 4. Chaos Engineering

- [x] Database connectivity chaos harness using ToxiProxy validated (`ProfileReadResilienceChaosTest`).
- [x] Service Bus outage drill documented with step-by-step ToxiProxy configuration (see runbook Section "Service Bus Chaos Playbook").
- [x] Chaos experiments tagged with `chaos` JUnit tag and included in nightly CI plan.

## 5. Documentation & Runbooks

- [x] Runbook updated with Phase 4 operational procedures (observability, DLQ replay, chaos drills, session consumer expectations).
- [x] README Quickstart updated with resilience testing and synthetic probe invocation instructions.
- [x] Phase 4 readiness checklist stored alongside earlier phases and cross-linked from programme documentation.

## 6. Evidence & Automation

- [x] CI workflow executes `ProfileReadResilienceChaosTest` and `OutboxEventDispatcherChaosTest` under the `chaos` suite.
- [x] JaCoCo report confirms >80% coverage for resilience/consumer packages.
- [x] Synthetic probe script integrated into Grafana OnCall heartbeat (documented).

> **Exit Decision:** All boxes must be checked. Record evidence (links to Grafana dashboards, alert screenshots, CI runs, probe outputs) in `docs/evidence/phase4/` before declaring Phase 4 complete.
