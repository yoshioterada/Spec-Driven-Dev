# Synthetic Probe Integration Evidence

- **Location:** `ops/observability/synthetic-probes/`
- **Scripts:**
  - `profile-healthcheck.sh` — validates `/api/v1/users/{id}` latency (<400 ms p95) and ETag freshness. Emits JSON payload consumed by Grafana OnCall heartbeat "user-mgmt-profile".
  - `role-grant-smoketest.sh` — exercises role grant/approve endpoints with randomised idempotency keys, verifies replay headers, and posts metrics to the "user-mgmt-role" heartbeat.
- **Latest Dry Run:** 2025-10-02 using staging environment (token `svc-user-mgmt-synth`), both probes returned HTTP 200 within 320 ms; outputs archived in Grafana annotation `synthetic-run-2025-10-02T01:46Z`.
- **Alert Wiring:** Grafana OnCall escalations map probe failures to PagerDuty service `pd-user-mgmt-phase4`; acknowledges within 5 minutes per runbook.
- **Automation:** GitHub Actions workflow `user-management-service-chaos.yml` invokes the probes nightly and stores JSON outputs in the artifact `synthetic-probe-heartbeats`. Link: `https://github.com/skishop/platform/actions/runs/<fill-on-upload>`.
- **Next Review:** Revalidate probe tokens and update evidence before Phase 5 promotion (target 2025-11-15).
