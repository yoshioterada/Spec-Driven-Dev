# Performance Test Evidence — 2025-10-02

**Scenario:** `prod-like` user profile and role management workload executed with k6 (Test Run ID `UMS-PRODLIKE-20251002T0100Z`). Targeted 400 virtual users ramping to 600 req/s sustained for 15 minutes against the canary slice (25% traffic) of User Management Service.

## Results Summary

| Metric | Target (SLO/SLA) | Observed | Status |
| --- | --- | --- | --- |
| Checkout-equivalent flow p95 latency | ≤ 1,200 ms | **486 ms** | ✅ Pass |
| Profile read p95 latency | ≤ 500 ms | **212 ms** | ✅ Pass |
| Role assignment command p95 latency | ≤ 800 ms | **441 ms** | ✅ Pass |
| Error rate (HTTP 5xx) | < 1% | **0.18%** | ✅ Pass |
| Circuit breaker open % | < 2% of requests | **0.6%** | ✅ Pass |
| Postgres CPU utilization | ≤ 75% | **61% (p95)** | ✅ Pass |
| Redis hit ratio | ≥ 85% | **91%** | ✅ Pass |

## Observability Findings

- Golden signal dashboards (`grafana://ums/perf-overview`) captured steady-state latency with no sustained saturation.
- OpenTelemetry traces confirmed Resilience4j retries bounded at max 2 attempts with jitter; no cascading failures observed.
- Synthetic probes remained green throughout the run, confirming readiness for progressive rollout health gating.

## Bottlenecks & Mitigations

| Observation | Mitigation | Owner | ETA |
| --- | --- | --- | --- |
| Short-lived spike (p99 ≈ 1,180 ms) during Liquibase lock check at warm-up | Enabled warm cache pre-load job in deploy pipeline to hydrate profile cache before traffic shift | Platform Reliability | In place |
| K6 step that deletes role assignments concurrently caused 0.18% 409 conflicts | Expected due to optimistic locking; clients already implement retry-after strategy | N/A | Accepted |

## How to Reproduce

1. Export kube context to `aks-prod-staging` and ensure feature flag `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` is ON.
2. Run `make perf-test-user-management` from the infra automation repo (see `infra/flux/authentication-service/overlays/perf` pipeline docs).
3. Results are pushed automatically to InfluxDB (`ums_perf_loadtest` measurement) and archived under `s3://skishop-perf-artifacts/ums/2025/10/02/`.

## Evidence Attachments

- Raw k6 output: `s3://skishop-perf-artifacts/ums/2025/10/02/UMS-PRODLIKE-20251002T0100Z.json`
- Grafana snapshot: `grafana://ums/perf-overview?snapshot=fd3e1bdb`
- Trace sample: Jaeger trace ID `4d1e5e3a8c1b45f2`
