# Phase 5 Follow-up Tracker — User Management Service

| Item | Description | Owner | Target Date | Status | Notes |
| --- | --- | --- | --- | --- | --- |
| #UMS-751 | Publish consumer contract tests and validate downstream subscribers for role events | Platform Engineering | 2025-10-31 | ☐ Open | Ensure Pact/contract artifacts stored in CI; update readiness report when closed. |
| #UMS-982 | Enhance login throttling telemetry (pen-test follow-up) | Observability Guild | 2025-10-20 | ☐ Open | Add Prometheus metrics + alert; link Grafana panel ID once live. |
| #UMS-983 | Document vendor pen-test procedures in runbook | Security Engineering | 2025-10-20 | ☐ Open | Append section to `docs/runbook.md` under Security Operations once drafted. |
| DR-A1 | Automate failback to primary region via IaC pipeline step | Platform SRE | 2025-10-10 | ☐ Open | Capture demo evidence post-automation and add to `docs/evidence/phase5/`. |
| DR-A2 | Tune synthetic probe alert thresholds for brownout detection | Observability Guild | 2025-10-07 | ☐ Open | Update Grafana OnCall config; attach screenshot to evidence repo. |
| DR-A3 | Record DR exercise walkthrough for onboarding | Support Enablement | 2025-10-14 | ☐ Open | Store recording link in evidence index and notify enablement channel. |
| SEC-R-221 | Deploy service-level Bucket4j guard behind `SAFE_USER_RATELIMIT` | Platform Engineering | 2025-10-20 | ☐ Open | Implement feature flag rollout plan, verify synthetic probes post-toggle. |

## Maintenance Checklist

- Review and update status weekly until all follow-ups complete.
- When an item closes, capture evidence link in the **Notes** column and reference the commit or ticket.
- Update `docs/phase5-production-readiness-report.md` and `docs/evidence/phase5/README.md` with any new artifacts produced while closing these items.
