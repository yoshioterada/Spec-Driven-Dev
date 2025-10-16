# Disaster Recovery Drill Evidence — 2025-09-30

**Exercise ID:** UMS-DR-20250930 (`SEV0 simulation`)

## Scenario

Simulated regional outage of primary Azure PostgreSQL flexible server (`ums-prod-east`). Objective: validate failover to warm standby in `centralus` within RTO 4h / RPO 1h and confirm application resumes processing with preserved idempotency and outbox replay.

## Timeline

| Timestamp (UTC) | Event |
| --- | --- |
| 2025-09-30T01:00 | Declared DR exercise; traffic drain initiated via Azure Front Door (SAFE_UMS_DR flag toggled). |
| 2025-09-30T01:05 | Primary database forced offline (script `ops/dr/failover/force_primary_offline.sh`). |
| 2025-09-30T01:08 | Kubernetes deployment scaled to zero in primary region; standby region deployment scaled to 6 pods. |
| 2025-09-30T01:24 | Standby Postgres promoted to primary; Liquibase status verified. |
| 2025-09-30T01:31 | Application pods healthy; synthetic probes green. |
| 2025-09-30T01:36 | Observability verified (metrics, traces, logs). |
| 2025-09-30T01:42 | User traffic restored (progressive 10% → 50% → 100% over 15 minutes). |
| 2025-09-30T01:55 | Exercise declared successful; retrospective scheduled. |

**Measured RTO:** 42 minutes (Target ≤ 240 minutes)  
**Measured RPO:** < 5 minutes (binlog replication caught up immediately; no data loss detected).

## Validation Checks

- Outbox replay queue drained automatically; no stuck messages (`DLQ size = 0`).
- Idempotency Redis cache persisted (Geo-Replicated); replayed POSTs returned HTTP 200 with cached responses.
- Audit log ledger reconciled across regions; hash chain intact.
- Chaos synthetic verifying login / role grant flows came back green at 01:33 UTC.

## Action Items

| ID | Description | Owner | Due |
| --- | --- | --- | --- |
| DR-A1 | Automate failback to original region with Infra-as-Code pipeline step | Platform SRE | 2025-10-10 |
| DR-A2 | Improve synthetic probe alerting thresholds to detect partial region brownouts faster | Observability Guild | 2025-10-07 |
| DR-A3 | Capture video walkthrough for future onboarding | Support Enablement | 2025-10-14 |

## Evidence Links

- Azure Monitor workbook export: `s3://skishop-dr-reports/ums/2025/09/30/failover-timeline.xlsx`
- Runbook checklist (signed): `Confluence UM-DR-Checklist-2025-09-30`
- Meeting recording: `stream://skishop/ops/UMS-DR-20250930`
