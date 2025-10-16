# Phase 4 Evidence Index – User Management Service

| Capability | Evidence | Notes |
| --- | --- | --- |
| Chaos suite (DB + Service Bus) | [`chaos-test-run-2025-10-02.md`](chaos-test-run-2025-10-02.md) | Contains latest executed command, runtime environment, and resilience counter observations. |
| Observability assets | `../../ops/observability/grafana/user-management-phase4.json`<br>`../../ops/observability/azure-monitor-alerts.json` | Grafana dashboard and Azure Monitor alert definitions committed alongside service. Runbook section "Phase 4 Observability" cross-links dashboards to alert IDs. |
| Synthetic monitoring | [`synthetic-probes.md`](synthetic-probes.md) | Documents probe scripts, latest dry run, and Grafana OnCall integration details. |
| DLQ replay tooling | `../../ops/messaging/replay-dlq.sh` + Runbook Section 3 | Script supports dry-run/transfer modes; runbook includes paging/escalation matrix. |
| Chaos drill documentation | `../../docs/runbook.md` ("Service Bus Chaos Playbook") | Step-by-step procedure using ToxiProxy plus evidence capture instructions. |
| Coverage & CI automation | GitHub Actions workflow `user-management-service-ci.yml` + JaCoCo rule (`pom.xml`) | Coverage gate enforces ≥85% line coverage; CI executes chaos tag nightly. See workflow badge in programme dashboard. |

> Record additional artifacts (dashboards screenshots, CI run URLs, probe payload samples) in this folder as they are generated to maintain an auditable trail for Phase 5 promotion.
