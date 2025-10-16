# Observability Assets – User Management Service

This directory captures source-controlled observability artefacts for the User Management Service.

## Structure

| Path | Purpose |
| --- | --- |
| `grafana/user-management-phase4.json` | Golden-signal dashboard (latency, error rate, cache fallback, DLQ size). Import into Grafana using the JSON model or sync via IaC. |
| `azure-monitor-alerts.json` | Canonical Azure Monitor metric alert definitions for SLO breaches and Service Bus health. Substitute subscription/resource group placeholders before applying. |
| `synthetic-probes/profile-healthcheck.sh` | Shell probe that validates the profile read path, latency SLO, and optional ETag freshness. |
| `synthetic-probes/role-grant-smoketest.sh` | Smoke test for role grant/revoke APIs validating idempotency and RBAC wiring. |

## Usage Guidelines

1. **Dashboards**
   - Import JSON via Grafana UI (`Dashboards → Import → Upload JSON`).
   - Update Prometheus datasource UID if different from `prometheus-primary`.
   - Pin dashboard UID `usermgmt-phase4` in on-call rotation documentation.

2. **Azure Monitor Alerts**
   - Use `az monitor metrics alert create --condition` to materialise rules.
   - Link to action groups `sre-oncall` (SEV2) and `app-oncall` (SEV3) as defined in the operations subscription.
   - Record applied alert ARM IDs in `docs/evidence/phase4/alerts.md`.

3. **Synthetic Probes**
   - Ensure tokens used belong to synthetic service principals with least privilege scopes.
   - Execute locally for smoke validation, then schedule via Grafana OnCall heartbeat.
   - Capture exit codes: `0` success, `>0` indicates remediation required.

4. **Version Control**
   - Update the JSON/harness files in tandem with code changes impacting metrics or contracts.
   - Record changelog entries in `docs/evidence/phase4/observability-changes.md` during release reviews.
