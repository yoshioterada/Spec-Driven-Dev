# User Management Service Runbook

This runbook equips operations engineers with the day-two procedures for the User Management Service (profile ledger, preference throttling, privacy anonymisation, and notification bounce handling).

## Quick Reference

| Scenario | Primary Signals | First Steps | Escalation |
| --- | --- | --- | --- |
| Preference writes rejected | `user.preferences.rate_limit.rejected` spike, API 429 surge | Inspect rate limiter configuration and Redis counters | Product support for sustained volume or abuse investigation |
| Privacy anonymisation backlog | `user.anonymization.batch.duration` rising, `user.anonymization.queue.size` gauge > 50, `BATCH_JOB_EXECUTION` failures | Pause job via `privacy.batch.enabled=false`, inspect failing chunk logs | Data privacy lead & SRE |
| Bounce consumer stalled | Service Bus DLQ growth, `user.contact.bounce.handled` flat | Validate Service Bus connectivity & signatures, restart consumer | Notification platform team |
| Service Bus publish failures | `user.outbox.dispatch.failure` counter, DLQ size > 50, circuit breaker open (`resilience4j_circuitbreaker_state{name="outbox-publish"}`) | Run `ops/messaging/replay-dlq.sh --dry-run`, check Service Bus namespace health, toggle publisher safe mode | Messaging on-call, escalate to platform SRE if outage >15m |
| Regional outage / DR failover | Synthetic probes red, `user.outbox.dispatch.failure`, connection errors to primary Postgres | Execute DR procedure (see below), promote standby, validate app health | Platform SRE + incident commander |

## Production Rollout Checklist

Follow this sequence for any production deployment or progressive rollout:

1. **Pre-flight verification**
   - Confirm build version, Liquibase status, and feature flag posture (`FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` expected ON, `SAFE_USER_RATELIMIT` OFF unless throttling required).
   - Run synthetic probes located in `ops/observability/synthetic-probes/` and ensure successful exit codes.
   - Capture a baseline Grafana snapshot (`ums/perf-overview`) for comparison.
2. **Traffic shift**
   - Adjust Azure Front Door weights: 1% canary (30 min) → 10% (45 min) → 50% (60 min) → 100%.
   - Monitor golden signals: p95 latency < 1.2s, error rate < 1%, DLQ < 50, synthetic success ratio ≥ 0.98.
3. **Rollback triggers**
   - If any gate breaches guardrails for >5 minutes, halt rollout, execute `make ums-rollback`, and toggle mitigation flags.
   - When latency or error guardrails are approached (≥90% of threshold), pre-emptively enable `SAFE_USER_RATELIMIT` via App Configuration and monitor for stabilization.
   - Re-run `profile-healthcheck.sh` and `role-grant-smoketest.sh` synthetic probes after toggling rate limits or completing rollback, capturing outputs in incident notes.
4. **Post-deploy actions**
   - Verify audit ledger continuity, outbox queue drained, and anonymisation batch schedule intact.
   - Update production readiness evidence if new learnings emerge.

Reference: `docs/phase5-production-readiness-report.md` §6 for detailed rollout flow.

## Disaster Recovery Procedure (Regional)

Use this condensed SOP when the primary region is impaired or during scheduled DR drills:

1. Announce incident (`SEV1` if customer impact) and toggle `SAFE_UMS_DR` to drain traffic from affected region.
2. Scale down AKS deployment in primary region, promote standby Postgres (`az postgres flexible-server replica promote`).
3. Update configuration map/secret to point to standby connection string; restart pods in standby region.
4. Validate synthetic probes, Grafana dashboards, and check that DLQs remain empty.
5. Once stable, gradually restore traffic (10% → 50% → 100%).
6. Record RTO/RPO metrics and file follow-up tasks (`DR-A1`, `DR-A2`, `DR-A3`).

Detailed evidence and timeline: `docs/evidence/phase5/dr-failover-drill-2025-09-30.md`.

## Observability & Alert Maintenance

- Dashboards: `UMS / Golden Signals` (Grafana UID `ums-gs-01`) tracks latency, error, saturation, and outbox lag.
- Alert catalog (Grafana OnCall):
  - `UMS_GOLDEN_P95` → page SRE if p95 > 1.2s for 5m.
  - `UMS_DLQ_GROWTH` → Slack + ticket when DLQ > 50 for 3m.
  - `UMS_SYNTHETIC_FAILURE` → page Support L2 after 2 failed probes.
  - `UMS_AUTHZ_FAILURE_RATE` → warning when permission failures > 2%.
- Schedule monthly alert review (first Thursday) to verify thresholds against latest traffic patterns.
- Maintain synthetic probes per `docs/evidence/phase5/observability-2025-10-02.md` and rerun whenever feature flags change critical flows.

## Preference Rate Limiter

1. **Signals & Metrics**
    - Micrometer counters exported to Prometheus:
       - `user.preferences.rate_limit.allowed`
       - `user.preferences.rate_limit.rejected`
    - Structured logs contain `Rate limit exceeded for profile ... (limiter: redis-rate-limiter)` warnings when throttling occurs.
2. **Operational Controls**
   - Feature toggle: set `USER_MANAGEMENT_PREFERENCE_RATE_LIMIT_ENABLED=false` in App Configuration for temporary suspension.
   - Adjust `USER_MANAGEMENT_PREFERENCE_RATE_LIMIT`, `USER_MANAGEMENT_PREFERENCE_RATE_WINDOW`, or `USER_MANAGEMENT_PREFERENCE_RATE_RETRY` for tuned behaviour (allow 5–10 minutes for refresh if using App Configuration watches).
3. **Redis Counter Maintenance**
   - To flush counters for a specific profile, run:

     ```bash
     redis-cli -h ${USER_MANAGEMENT_REDIS_HOST} -p ${USER_MANAGEMENT_REDIS_PORT} \
       KEYS 'usermgmt:ratelimit:preference:${PROFILE_ID}:*' | \
       xargs redis-cli -h ${USER_MANAGEMENT_REDIS_HOST} -p ${USER_MANAGEMENT_REDIS_PORT} DEL
     ```

   - Use cautiously—wiping all keys (`usermgmt:ratelimit:preference:*`) should be coordinated with product teams to avoid abuse windows.
4. **Abuse Investigation**
   - Capture the hashed user identifiers from logs and correlate with API Gateway rate-limit headers.
   - Provide the `Retry-After` value to customer support; it mirrors the configured `retry-after` window.

## Privacy Anonymisation Batch

1. **Scheduling Controls**
   - Toggle `USER_MANAGEMENT_PRIVACY_BATCH_ENABLED` to disable the scheduler. The job launcher respects the flag immediately.
   - Modify cadence via `USER_MANAGEMENT_PRIVACY_BATCH_INTERVAL` (ISO-8601 duration).
2. **Chunk Configuration**
   - `USER_MANAGEMENT_PRIVACY_CHUNK_SIZE` governs each page size (default 25). Increase cautiously to avoid long transactions.
3. **Schema & Metadata**
   - Spring Batch metadata tables (`BATCH_JOB_INSTANCE`, `BATCH_STEP_EXECUTION`, etc.) are provisioned through Liquibase change set `20251002-13`. The service runs with `spring.batch.jdbc.initialize-schema=never` by default. For disposable environments where Liquibase is skipped, override the property to `embedded` to auto-bootstrap.
4. **Backup Window**
   - Every anonymised profile generates a reversible snapshot stored in `profile_anonymization_backup` for `USER_MANAGEMENT_PRIVACY_BACKUP_RETENTION` (default 30 days).
   - Access backup via the `backup_code` recorded on the corresponding `profile_deletion_request`. Retrieval requires security approval and dual control.
   - Expired backups are cleaned by retention housekeeping (see Section “Compliance Tasks”).
   - Housekeeping script `ops/privacy/cleanup.sh` deletes rows where `expires_at < now()`. Run manually with `DATABASE_URL` or `USER_MANAGEMENT_DB_*` variables set, or schedule it as a Kubernetes CronJob. Example: `DATABASE_URL="postgres://user:pass@host:5432/user_management" ./ops/privacy/cleanup.sh`.
5. **Manual Trigger**
   - Execute a one-off run (from the deployed container or Kubernetes pod):

     ```bash
     java -jar app.jar \
       --spring.profiles.active=prod \
       --spring.batch.job.enabled=true \
       --spring.batch.job.name=profileAnonymizationJob \
       --job.parameters.runId=$(uuidgen)
     ```

   - Monitor execution rows in `BATCH_JOB_EXECUTION` and logs for chunk retries (`Retrying chunk ... attempt <n>`).
6. **Failure Handling**
   - If a chunk repeatedly fails, mark the offending `profile_deletion_request` rows with a diagnostic comment in `last_error` and escalate to data privacy.
   - Document incidents in the privacy operations Confluence space per governance guidelines.
7. **Observability & Dashboards**
   - Grafana dashboard `Privacy/User Management` (UID `PRIV-UM-001`) visualises:
      - `user.anonymization.batch.duration` (timer from `ProfileAnonymizationTasklet`)
      - `user.anonymization.queue.size` (gauge of pending deletion requests)
      - `user.anonymization.backup.active` (active escrow snapshots)
   - Sample PromQL:
      - `histogram_quantile(0.95, sum(rate(user_anonymization_batch_duration_seconds_bucket[5m])) by (le))`
      - `sum(user_anonymization_queue_size)`
      - `sum(user_anonymization_processed_total{result="failure"})`
   - Alert thresholds:
      - Batch duration p95 > 2 minutes for 3 consecutive runs → page Privacy SRE.
      - Queue size > 50 for 15 minutes → raise SEV2 per incident response.
      - Failure counter increment > 5 within 15 minutes → trigger Jira automation (`UM-ANON-ALERT`).

## Notification Bounce Processing

1. **Configuration Checklist**
   - Environment variables:
     - `AZURE_SERVICEBUS_ENABLED=true`
     - `AZURE_SERVICEBUS_NAMESPACE=<namespace>.servicebus.windows.net`
     - `AZURE_SERVICEBUS_CONNECTION_STRING` (SAS policy with Send on `user.profile.v1` / `user.role.v1` and Listen on `notification.contact.v1`).
     - `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_ENABLED=true` to activate the processor.
   - Reverify delay adjustable via `NOTIFICATION_CONTACT_BOUNCE_REVERIFY_DELAY` (defaults to 24h).
2. **Runtime Signals**
   - Counters: `user.contact.bounce.handled`, `user.contact.bounce.skipped`.
   - Logs tagged `Failed to process notification bounce message` indicate deserialisation or validation issues; investigate DLQ for malformed payloads.
3. **Service Bus Wiring Validation (when namespace is live)**
   - Confirm key ID & signature propagation:
     - Peek a message using Azure CLI:

       ```bash
       az servicebus topic subscription peek \
         --resource-group <rg> \
         --namespace-name <namespace> \
         --topic-name notification.contact.v1 \
         --name user-management \
         --max-message-count 1 \
         --query "[0].*"
       ```

     - Ensure application properties include `X-Event-Key-Id` that matches the active signing key in Key Vault and a populated `X-Event-Signature` (base64 HMAC-SHA256).
     - Verify signature using the shared secret (see security runbook). Reject unknown key IDs by toggling the consumer off until keys are rotated.
   - Validate network access: port 5671 (AMQP over TLS) must be reachable from the service subnet.
   - If processor fails to connect, restart the deployment and monitor `Error in notification bounce processor` logs for detailed stack traces.
4. **Consent & Audit Side Effects**
   - On bounce, marketing opt-in is revoked and recorded via two audit events (`PROFILE_CONTACT_BOUNCED`, `PROFILE_CONSENT_REVOKED`).
   - Use `SELECT * FROM profile_contact WHERE verification_required = true AND verification_due_at < now()` to identify accounts needing outreach.
5. **DLQ Recovery**
   - Messages abandoned more than 5 times flow to the DLQ. Replay after fixing the root cause:

     ```bash
     az servicebus topic subscription transfer-deadletter \
       --resource-group <rg> \
       --namespace-name <namespace> \
       --topic-name notification.contact.v1 \
       --subscription-name user-management
     ```

   - Track replays in Grafana via the `user.contact.bounce.handled` counter rebound.

## Session Activity Consumer

1. **Purpose**
   - Updates `profile_session_projection` when `Identity.User.SessionEstablished` or `Identity.User.AuthenticationFailed` events arrive.
   - Refreshes cache entries in Redis so profile reads can fall back during database incidents.
2. **Health Signals**
   - Metrics: `user.session.consumer.success`, `user.session.consumer.failure`, `user.profile.cache.events{event="fallback"}`.
   - Logs tagged `Session activity message missing ...` indicate validation rejection; tolerate occasional malformed payloads but investigate spikes.
3. **DLQ Handling**
   - Subscription: `identity.session.v1` (consumer group `user-management`). DLQ threshold: 20 messages → SEV2.
   - Replay via `./ops/messaging/replay-dlq.sh --topic identity.session.v1 --subscription user-management` (supports dry-run/peek for diagnostics).
4. **Runbook Actions**
   - Inspect failed payloads with `az servicebus topic subscription peek --dead-letter`. Ensure `type` field matches expected contract.
   - If deserialisation errors persist due to schema drift, pin consumer version with feature flag `SAFE_SESSION_CONSUMER_HARD_STOP` and coordinate with Authentication service.

## Outbox Publisher & Service Bus

1. **Monitoring**
   - Metrics: `user.outbox.dispatch.success`, `user.outbox.dispatch.failure` (Micrometer counters).
   - Alerts: DLQ size > 50 or high retry counts should page SRE.
2. **Signature Verification & Key Rotation**
   - Outgoing messages include HMAC headers `X-Event-Key-Id` and `X-Event-Signature`. Verify against the active signing key in Azure Key Vault.
   - Rotate keys by provisioning a new secret version, updating `security.keys.signing.active-key-id`, and allowing a dual-publish window before retiring the previous key.
3. **Namespace Failover**
   - If the publisher cannot reach Service Bus for >5 minutes, enable safe mode by setting `AZURE_SERVICEBUS_PUBLISHER_ENABLED=false`. Resume once the namespace is healthy and replay pending outbox rows.

### DLQ Replay Tooling

Use the script `ops/messaging/replay-dlq.sh` for consistent DLQ inspection and replay. The helper defaults to the `AZURE_SERVICEBUS_CONNECTION_STRING` export (automatically set when running against the local emulator). Pass an explicit connection string with `--connection-string` when operating against managed namespaces.

```bash
./ops/messaging/replay-dlq.sh \
   --topic user.profile.v1 \
   --subscription user-management-outbox \
   --max 100 \
   --verbose
```

- `--dry-run` abandons messages after inspection (no requeue).
- `--peek` surfaces up to N messages without locking them.
- `--verbose` prints body + application properties (redacted if binary).
- Install dependency once: `python3 -m pip install --user azure-servicebus`.
- Ensure `AZURE_SERVICEBUS_CONNECTION_STRING` points to the correct namespace (emulator or cloud). For the emulator, use the connection string emitted by the container logs (`UseDevelopmentEmulator=true`).

## Synthetic Probes

1. **Scripts**
   - Located in `ops/observability/synthetic-probes/`:
     - `profile-healthcheck.sh` — exercises `/api/v1/users/{id}` via cached ULID and validates latency budget.
     - `role-grant-smoketest.sh` — mocks role grant/revoke round-trip using feature flag safe mode.
2. **Execution**
   - Export `USER_MGMT_BASE_URL`, `USER_MGMT_BEARER_TOKEN`, and load a known profile ID (see vault secret `user-mgmt/synthetic/profileId`).
   - Scripts exit with non-zero status on latency breach (>1.2s p95) or unexpected HTTP codes.
3. **Scheduling**
   - Configured via Grafana OnCall heartbeat (every 5 minutes). Update `ops/observability/README.md` if cadence changes.
4. **Alert Routing**
   - Heartbeat miss >2 intervals pages Application SRE.
   - Failures create SEV2 incident referencing synthetic probe ID.

   ## Service Bus Chaos Playbook

   1. **Objective**
      - Validate outbox resilience and alerting when the Azure Service Bus namespace becomes unavailable.
   2. **Prerequisites**
      - Deploy ToxiProxy sidecar (`ghcr.io/shopify/toxiproxy:2.9.0`) in the staging namespace.
      - Route the User Management publisher through proxy `user-mgmt-sb-chaos` listening on `0.0.0.0:5671`.
   3. **Induce Outage**

      ```bash
      toxiproxy-cli toggle user-mgmt-sb-chaos --disable
      ```

       - Alternatively, inject downstream timeout:

          ```bash
          toxiproxy-cli toxic add user-mgmt-sb-chaos --name sb-timeout -t timeout -a timeout=1000 -d downstream
          ```

   4. **Success Criteria**
      - Circuit breaker `outbox-publish` opens within 3 retries.
      - `user.outbox.dispatch.failure` counter increments and Grafana alert `UM-Outbox-Failure` fires.
      - DLQ remains empty (events held in outbox table).
   5. **Recovery**

      ```bash
      toxiproxy-cli toggle user-mgmt-sb-chaos --enable
      toxiproxy-cli toxic remove user-mgmt-sb-chaos sb-timeout || true
      ```

      - Re-enable publisher via App Configuration if previously disabled.
      - Run `./ops/messaging/replay-dlq.sh --topic user.profile.v1 --subscription user-management-outbox --dry-run` to confirm zero backlog.
   6. **Documentation**
      - Record metrics snapshots (before/during/after) in `docs/evidence/phase4/chaos-service-bus.md`.
      - File follow-up issues for any manual steps or alert gaps.

## Incident Response

- Capture the anonymisation backup retention audit trail and ensure expired entries are purged weekly (script in `ops/privacy/cleanup.sh`).

- Follow platform SEV workflow (Section 13 of enterprise guardrails).
- Capture evidence: relevant logs (with hashed IDs), Service Bus message dumps, and configuration snapshots from App Configuration.
- File post-incident action items under the “User Management Service” Jira component.
