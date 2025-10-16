# Observability & On-Call Readiness Evidence — 2025-10-02

## Dashboards & Metrics

- **Grafana**
  - `UMS / Golden Signals` dashboard (ID `ums-gs-01`) refreshed with new panels:
    - `user.profile.latency.p95`
    - `user.role_assignment.latency.p95`
    - `user.event.outbox.lag.p95`
    - `dependency.postgres.connection_pool.utilization`
  - Alert rules synced to Grafana OnCall: `UMS_GOLDEN_P95`, `UMS_DLQ_GROWTH`, `UMS_REDIS_HIT_DROP`.
- **Prometheus Rules**
  - Added `ums:event_outbox_lag_seconds:histogram_quantile` recording rule for SLO evaluation.
  - Synthetic probe SLA tracked via `ums.synthetic_probe.success_ratio` (5m window).

## Alerting & Incident Response

| Alert | Trigger | Target Response | Status |
| --- | --- | --- | --- |
| `UMS_GOLDEN_P95` | p95 latency > 1.2s for 5m | Page SRE on-call | ✅ Enabled |
| `UMS_DLQ_GROWTH` | DLQ size > 50 for 3m | Slack + ticket OPS-PROD | ✅ Enabled |
| `UMS_AUTHZ_FAILURE_RATE` | Permission failures > 2% 10m | Slack warn | ✅ Enabled |
| `UMS_SYNTHETIC_FAILURE` | Synthetic probes fail 2 consecutive checks | Page Support L2 | ✅ Enabled |

## Logging & Tracing

- Structured logging validated with anonymized user hash (`userIdHash`) and trace correlation. Sample stored in Log Analytics query `UserManagement/SampleTrace20251002`.
- OpenTelemetry collector exports to Azure Monitor & Tempo; sampling set to 100% for checkout-like flows, 15% baseline elsewhere.

## On-Call Run-through

- Playbook `docs/runbook.md` sections 2–6 reviewed; updates include DR section cross-links and synthetic probe SOP.
- PagerDuty rotation `UMS-Primary` updated; October roster confirmed.
- Escalation path tested on 2025-10-01 via synthetic `UMS_GOLDEN_P95` alert (ticket SEV3-DRILL-2025-10-01 closed after 8m acknowledgement).

## Follow-ups

1. Automate runbook drift detection by enabling `Docs as Code` pipeline (Backlog #OBS-220).
2. Add histogram buckets for `user.profile.latency` to improve tail visualization (Backlog #OBS-219).
