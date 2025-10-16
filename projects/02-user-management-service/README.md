# User Management Service

The User Management Service is the system of record for customer and staff profiles within the Ski Shop e-commerce platform. It owns profile lifecycle operations, RBAC role assignments, consent preferences, and anonymization workflows.

## Phase Status

> **Phase 5 – Production Readiness (Completed 2025-10-02)**
>
> Performance, security, observability, and DR gates passed. See `docs/phase5-production-readiness-report.md` and evidence under `docs/evidence/phase5/` for load test metrics, security scan summaries, DR drill outcomes, and alert/on-call verification.
>
> **Phase 4 – Resilience & Observability Hardening (Completed 2025-09-24)**
>
> Chaos experiments validate cache fallback and Service Bus disruption handling. Synthetic probes and structured logging improvements are documented in `docs/evidence/phase4/`.
>
> **Phase 3 – Consent, Preferences & Privacy Controls (Completed)**
>
> Preference, consent, and anonymisation capabilities are in-service with Redis-backed rate limiting, AES-GCM encrypted storage, reversible backup snapshots, and signed Service Bus events. Compliance evidence captured in `docs/compliance/phase3-privacy-review.md`.
>
> **Phase 2 – Role Lifecycle & Event-Driven Architecture (Completed)**
>
> Role lifecycle APIs under `/api/v1/users/{userId}/roles` provide idempotent grant/approve/revoke flows with transactional outbox publication. Contract test automation is tracked as BAU follow-up (#UMS-751).
>
> **Phase 1 – Platform Bootstrap & Core Profile Ledger (Completed)**
>
> `/api/v1/users` endpoints support idempotent profile creation, optimistic concurrency updates, and Problem+JSON errors. Liquibase manages schema evolution, and the transactional outbox is seeded for downstream event publication.

## Service Highlights

- **Create profile (`POST /api/v1/users`)** – Requires `Idempotency-Key`; returns `201 Created` + `Location`, `ETag`, and `Idempotency-Replayed` headers. Duplicate keys replay the original response with `200 OK`.
- **Fetch profile (`GET /api/v1/users/{userId}`)** – Returns the latest profile representation, including weak ETag.
- **Update profile (`PUT /api/v1/users/{userId}`)** – Requires `If-Match` ETag. Validates optimistic concurrency and surfaces `428`/`412` Problem+JSON responses on header issues or version conflicts.
- **Validation & Errors** – All validation failures and business conflicts emit typed Problem+JSON payloads (see OpenAPI contract).
- **Persistence** – Liquibase change log provisions `profile`, `profile_contact`, `outbox_event`, and `profile_creation_request` tables with necessary indexes and constraints.
- **Role lifecycle** – `POST /api/v1/users/{userId}/roles` grants roles with Redis-backed idempotency caching, dual-approval enforcement via `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT`, and response headers (`X-Role-Assignment-Id`, `X-Role-Approval-Required`, `X-Role-Granted-At`) that expose lifecycle metadata.
  The request body accepts `forceApproval=true` to opt into the approval workflow even when the flag is disabled (handy for audit drills in lower environments).
  `POST /api/v1/users/{userId}/roles/{role}` approves elevated roles, while `DELETE /api/v1/users/{userId}/roles/{role}` revokes assignments.
  Each flow writes transactional outbox records (`User.RoleAssignment.*`) and surfaces replay-safe `Idempotency-Replayed` headers.
- **Privacy & Consent** – Preference updates and contact channels are encrypted at rest (AES-GCM via `EncryptedStringAttributeConverter`), rate-limited with Redis, and publish signed Service Bus events.
  The anonymisation batch uses Spring Batch virtual threads, generates backup codes for reversible restores, exports Micrometer metrics (duration, queue depth), and persists encrypted snapshots in `profile_anonymization_backup` with retention housekeeping (`ops/privacy/cleanup.sh`).

## Local Development

### Prerequisites

- Java 21
- Docker Desktop (required for Testcontainers-backed tests and the local service dependencies stack)

### Start local dependencies

Bring up PostgreSQL, Redis, and the Service Bus emulator tailored for this service:

```bash
docker compose -f ../../docker/docker-compose.user-management.yml up -d
```

The compose file exposes the dependencies on the following default ports:

- PostgreSQL → `localhost:5433`
- Redis → `localhost:6380`
- Service Bus emulator → AMQP `localhost:5673`, management plane `http://localhost:9451`

When finished, stop the stack with:

```bash
docker compose -f ../../docker/docker-compose.user-management.yml down
```

### Run the Service

```bash
../../mvnw spring-boot:run -pl :user-management-service
```

Tailor connection details via environment variables (e.g. `USER_MANAGEMENT_DB_HOST=localhost`, `USER_MANAGEMENT_DB_PORT=5433`).

#### Authentication for local/dev

HTTP endpoints are secured with HTTP Basic by default. The local configuration ships with the following credentials (override via environment variables as needed):

| Property/Env | Default | Notes |
| --- | --- | --- |
| `USER_MANAGEMENT_SECURITY_ENABLED` | `true` | Set to `false` to disable all authentication (test-only). |
| `USER_MANAGEMENT_SECURITY_BASIC_USERNAME` | `admin` | Username for local testing. |
| `USER_MANAGEMENT_SECURITY_BASIC_PASSWORD` | `admin123!` | Password; can be provided as a Spring Security encoded value (e.g., `{bcrypt}...`). |
| `USER_MANAGEMENT_SECURITY_BASIC_ROLES` | `ADMIN` | Comma-separated list of roles assigned to the user. |

Example request:

```bash
curl -u admin:admin123! "http://localhost:8081/api/v1/users/{userId}"
```

### Execute Verification

```bash
../../mvnw -pl :user-management-service -am verify
```

Integration scenarios use Testcontainers with PostgreSQL 16 + Redis 7. The shared `AbstractIntegrationTest` base class centralises container lifecycle management and ensures databases are cleaned between tests.

> **Heads-up:** Testcontainers requires a working Docker daemon. If Docker is not available locally the integration suite will fail to initialise (`Could not find a valid Docker environment`). Start Docker Desktop (or configure `TESTCONTAINERS_HOST_OVERRIDE`) before executing the test target.
>
> 💡 **Optional speed-up:** Testcontainers warns when container reuse is disabled. To keep the PostgreSQL container warm between test runs, create `~/.testcontainers.properties` with:
>
> ```properties
> testcontainers.reuse.enable=true
> ```
>
> Restart your terminal so the override is picked up.

### Resilience Testing (Chaos Suite)

Run the chaos-tagged experiments (database outage fallback and Service Bus disruption) from the repository root so the BOM participates in the reactor build:

```bash
./mvnw -pl projects/02-user-management-service -am -Dgroups=chaos test
```

The suite provisions PostgreSQL, Redis, and ToxiProxy containers automatically. Expect transient PostgreSQL I/O exceptions in the logs—those validate that Resilience4j fallbacks and cache replay paths activate. Results and command transcripts should be archived under `docs/evidence/phase4/` for audit (see latest `chaos-test-run-*.md`).

### Synthetic Probe Smoke Tests

Synthetic monitor scripts live in `ops/observability/synthetic-probes/` and mirror the Grafana OnCall heartbeats. To run them locally:

1. Export a valid bearer token and target base URL (staging or dev) plus a synthetic profile ULID:

 ```bash
 export USER_MGMT_BASE_URL="https://dev.api.skishop.example"
 export USER_MGMT_BEARER_TOKEN="$(security find-generic-password -a user-mgmt-synthetic -w)"
 export USER_MGMT_PROFILE_ID="01HX..."
 ```

1. Execute the probes:

 ```bash
 ./ops/observability/synthetic-probes/profile-healthcheck.sh
 ./ops/observability/synthetic-probes/role-grant-smoketest.sh
 ```

Both scripts emit structured JSON with latency and status codes, which Grafana OnCall ingests in production. Capture sample outputs in `docs/evidence/phase4/synthetic-probes.md` when rehearsing failover scenarios.

## Configuration Reference

> Centralised defaults live in `src/main/resources/application.yml`. Override via environment variables or config server (Azure App Configuration) per environment.

### Preference Rate Limiter (`preferences.rate-limiter`)

| Property | Default | Env override | Purpose |
| --- | --- | --- | --- |
| `enabled` | `true` | `USER_MANAGEMENT_PREFERENCE_RATE_LIMIT_ENABLED` | Toggle enforcement of per-profile preference write throttling. |
| `limit` | `20` | `USER_MANAGEMENT_PREFERENCE_RATE_LIMIT` | Maximum mutations allowed per sliding window. |
| `window` | `PT1M` | `USER_MANAGEMENT_PREFERENCE_RATE_WINDOW` | Duration of the rolling window applied to the counter. |
| `retry-after` | `PT30S` | `USER_MANAGEMENT_PREFERENCE_RATE_RETRY` | Hint surfaced to clients via `Retry-After` when the limiter blocks a request. |
| `redis-key-prefix` | `usermgmt:ratelimit:preference:` | — | Namespace applied to Redis keys; adjust only if multiple environments share the same Redis instance. |

### Privacy Batch Scheduler (`privacy.batch`)

| Property | Default | Env override | Purpose |
| --- | --- | --- | --- |
| `enabled` | `true` | `USER_MANAGEMENT_PRIVACY_BATCH_ENABLED` | Master switch that halts the anonymization job without redeploying. |
| `chunk-size` | `25` | `USER_MANAGEMENT_PRIVACY_CHUNK_SIZE` | Number of deletion requests processed per page. |
| `max-retries` | `3` | `USER_MANAGEMENT_PRIVACY_MAX_RETRIES` | Retry ceiling applied when a chunk fails. |
| `schedule-interval` | `PT15M` | `USER_MANAGEMENT_PRIVACY_BATCH_INTERVAL` | Delay between scheduled anonymization runs. |

Spring Batch metadata tables (the `BATCH_*` family) are now provisioned by Liquibase change set `20251002-13`. The application keeps `spring.batch.jdbc.initialize-schema=never`; if you need the legacy auto-init behaviour for an ad-hoc environment, temporarily override the property to `embedded`.

### Contact Bounce Handling & Service Bus (`notification.contact-bounce`, `azure.servicebus.*`)

| Property | Default | Env override | Purpose |
| --- | --- | --- | --- |
| `notification.contact-bounce.reverify-delay` | `PT24H` | `NOTIFICATION_CONTACT_BOUNCE_REVERIFY_DELAY` | Period before re-verifying a channel that bounced. |
| `azure.servicebus.enabled` | `true` | `AZURE_SERVICEBUS_ENABLED` | Hard-disable all Service Bus interactions (useful in local/dev). |
| `azure.servicebus.fully-qualified-namespace` | — | `AZURE_SERVICEBUS_NAMESPACE` | Namespace used by both outbox publisher and bounce consumer. |
| `azure.servicebus.connection-string` | — | `AZURE_SERVICEBUS_CONNECTION_STRING` | SAS connection string granting send/receive on required topics. |
| `azure.servicebus.topics.profile` | `user.profile.v1` | `AZURE_SERVICEBUS_TOPIC_PROFILE` | Outgoing profile events topic. |
| `azure.servicebus.topics.role` | `user.role.v1` | `AZURE_SERVICEBUS_TOPIC_ROLE` | Outgoing role events topic. |
| `azure.servicebus.publisher.enabled` | `true` | `AZURE_SERVICEBUS_PUBLISHER_ENABLED` | Enables the outbox dispatcher loop. |
| `azure.servicebus.publisher.batch-size` | `50` | `AZURE_SERVICEBUS_PUBLISHER_BATCH_SIZE` | Number of events fetched per poll. |
| `azure.servicebus.publisher.poll-interval` | `PT5S` | `AZURE_SERVICEBUS_PUBLISHER_POLL_INTERVAL` | Delay between outbox polls. |
| `azure.servicebus.publisher.max-retries` | `5` | `AZURE_SERVICEBUS_PUBLISHER_MAX_RETRIES` | Maximum attempts before an event is marked failed. |
| `azure.servicebus.retry.max-attempts` | `3` | `AZURE_SERVICEBUS_PUBLISHER_MAX_ATTEMPTS` | Circuit breaker retry attempts for publisher transport errors. |
| `azure.servicebus.retry.initial-backoff` | `PT0.1S` | `AZURE_SERVICEBUS_PUBLISHER_INITIAL_BACKOFF` | Initial exponential backoff for transient failures. |
| `azure.servicebus.retry.max-backoff` | `PT2S` | `AZURE_SERVICEBUS_PUBLISHER_MAX_BACKOFF` | Backoff ceiling. |
| `azure.servicebus.notification-bounce.enabled` | `false` | `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_ENABLED` | Controls whether the Service Bus processor subscribes to notification bounce events. |
| `azure.servicebus.notification-bounce.topic` | `notification.contact.v1` | `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_TOPIC` | Bounce topic name as provisioned in Azure. |
| `azure.servicebus.notification-bounce.subscription` | `user-management` | `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_SUBSCRIPTION` | Subscription created for the service. |
| `azure.servicebus.notification-bounce.max-concurrent-calls` | `2` | `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_MAX_CONCURRENT` | Parallel message handler invocations. |
| `azure.servicebus.notification-bounce.prefetch-count` | `10` | `AZURE_SERVICEBUS_NOTIFICATION_BOUNCE_PREFETCH` | Prefetch window for the bounce processor. |

Refer to `ContactBounceProperties`, `AzureServiceBusProperties`, and `NotificationBounceConsumerProperties` for additional programmatic defaults.

## Operations Runbook

Operational playbooks for rate limiting, privacy anonymization, Service Bus bounce ingestion, production rollout, DR failover, and observability upkeep live in [`docs/runbook.md`](docs/runbook.md). Highlights:

- Metric dashboards, alert thresholds, and synthetic probe maintenance.
- Production rollout checklist with canary gating and rollback triggers.
- Disaster recovery procedure covering regional failover (RTO/RPO targets, promotion steps).
- Steps to validate Service Bus signatures and key IDs once the managed namespace is live.
- Recovery procedures for outbox or bounce-processing failures.

## Evidence & Production Readiness Artifacts

- `docs/phase5-readiness-checklist.md` — Exit criteria tracking for Phase 5.
- `docs/phase5-production-readiness-report.md` — Consolidated performance, security, DR, and release plan summary.
- `docs/evidence/phase5/` — Detailed supporting evidence (performance test, security review, DR drill, observability posture).
- `docs/evidence/phase4/` — Chaos test transcripts and synthetic probe documentation.
- `docs/phase5-followup-tracker.md` — Active follow-up items (tickets #UMS-751, #UMS-982, #UMS-983, DR-A1–A3, rate-limiting rollout) with owners, due dates, and evidence notes.

## Project Structure

- `src/main/java` – Application entry point, REST controller, exception handlers, domain services, and persistence adapters.
- `src/main/resources` – Baseline configuration (`application.yml`), Liquibase changelog, and logging setup (`logback-spring.xml`).
- `src/test/java` – Shared Testcontainers base, context smoke test, and MockMvc integration tests covering idempotency, validation, and concurrency flows.
- `openapi/user-management-service.v1.yaml` – OpenAPI 3.1 contract describing profile and role APIs plus Problem+JSON schemas.
- `docs/` – Readiness checklist and evidence for phased delivery.
- `docs/compliance/phase3-privacy-review.md` – Compliance review summary, evidence links, and residual risk register entries for Phase 3.
- `ops/privacy/cleanup.sh` – Bash utility to purge expired anonymisation backups (suitable for CronJob scheduling).

## API Overview

### Profile Ledger

- `POST /api/v1/users` – Idempotent profile creation (`Idempotency-Key` header required).
- `GET /api/v1/users/{userId}` – Retrieve profile with weak ETag header support.
- `PUT /api/v1/users/{userId}` – Update profile guarded by `If-Match` optimistic concurrency.

### Role Lifecycle

- `POST /api/v1/users/{userId}/roles` – Grant role. Requires `Idempotency-Key`. Returns:
  - `201 Created` when the role is immediately active (non-elevated) with `X-Role-Granted-At` header.
  - `202 Accepted` when dual approval is required. Response headers include `X-Role-Approval-Expires-At` to drive reviewer SLAs.
  - `200 OK` on replay (`Idempotency-Replayed: true`).
  - Set `forceApproval=true` in the payload to force the dual-approval path even if `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` is disabled (useful for rehearsals and targeted testing).
- `POST /api/v1/users/{userId}/roles/{role}` – Approve pending elevated role requests. Requires `Idempotency-Key`. Returns `204 No Content` on first approval, `200 OK` on replay. Headers echo `X-Role-Assignment-Id` for audit traceability.
- `DELETE /api/v1/users/{userId}/roles/{role}` – Revoke role assignment idempotently. Requires `Idempotency-Key`. Returns `204 No Content` on first revocation, `200 OK` when the request was already processed.

All role APIs store idempotency keys for 30 minutes (configurable) and publish transactional outbox events (`User.RoleAssignment.Granted`, `User.RoleAssignment.Approved`, `User.RoleAssignment.Revoked`). Contracts are described in `openapi/user-management-service.v1.yaml`.

#### Example: Grant an ADMIN role requiring approval

```bash
curl -X POST "http://localhost:8080/api/v1/users/01HX4JJEK9F7Q2V0R2B2J3P5EK/roles" \
 -H "Content-Type: application/json" \
 -H "Idempotency-Key: grant-admin-01" \
 -d '{
    "role": "ADMIN",
    "requestedBy": "svc-user-admin",
    "requestedByRole": "SUPPORT",
    "comment": "Grant admin access for seasonal ops"
   }'
```

If dual approval is active the call responds `202 Accepted` with headers:

- `X-Role-Assignment-Id`: ULID for the assignment (use for subsequent approval/revocation calls).
- `X-Role-Approval-Required: true`
- `X-Role-Approval-Expires-At`: ISO-8601 expiry for the pending approval window.

To approve the assignment:

```bash
curl -X POST "http://localhost:8080/api/v1/users/01HX4JJEK9F7Q2V0R2B2J3P5EK/roles/ADMIN" \
 -H "Content-Type: application/json" \
 -H "Idempotency-Key: approve-admin-01" \
 -d '{
    "approverId": "ops-lead-01",
    "approverRole": "ADMIN"
   }'
```

Replays of either request must reuse the original `Idempotency-Key` and will return `200 OK` with `Idempotency-Replayed: true` while preserving the original payload.

Recommended actor metadata (`requestedBy`, `approverId`, `actorId`) is validated for presence and length, and all flows emit transactional outbox events named `User.RoleAssignment.*`.

### Feature Flags

- `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` (default `false`) toggles dual-approval enforcement for `ADMIN` and `SUPPORT` grants. Enable per environment via `features.FEAT_USER_DUAL_APPROVAL_ROLE_GRANT=true`.

## Operational Notes

- **Idempotency storage** – `profile_creation_request` table captures request hashes to guarantee replay semantics for up to 30 minutes (configurable future enhancement via TTL job).
- **Optimistic concurrency** – Weak ETags map to the numeric `version` column. Clients must present the last observed version via `If-Match` to update profiles.
- **Transactional outbox** – `outbox_event` records are created within the profile/role transactions. The scheduler locks pending events, publishes to `user.profile.v1` or `user.role.v1`, and tracks retry/failed state with exponential backoff defaults.
- **Observability** – Structured JSON logging is enabled with hashed user identifiers; OpenTelemetry wiring will be added during the observability phase.

## Continuous Integration

- GitHub Actions workflow: [user-management-service-ci](../../.github/workflows/user-management-service-ci.yml)
  - Triggered on pull requests and pushes affecting the module or shared BOM.
  - Runs `./mvnw -pl :user-management-service -am verify` on Temurin JDK 21 with Maven cache enabled.

Consult `imple-plan/02-User-Management-Service-PLAN.md` for upcoming milestones (Phase 2+).
