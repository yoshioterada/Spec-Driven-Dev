# 02-user-management-service Endpoint Verification Report

## Executive summary

- Scope: Re-ran manual smoke tests against every published REST endpoint in `02-user-management-service` using authenticated `curl` calls, including happy-path and replay scenarios to confirm idempotency guards.
- Outcome: All operations behaved as designed. Initial requests returned expected status codes, headers, and payload shapes; replayed requests surfaced cached responses with `Idempotency-Replayed: true`. No regressions or unexpected responses were observed.
- Deliverables: This document consolidates the fresh evidence set, replacing prior notes tied to pre-fix behavior. Runtime dependencies were shut down after validation.

## Test environment

| Item | Details |
|---|---|
| Host | macOS (local developer workstation) |
| Service revision | Working tree snapshot of `projects/02-user-management-service` (artifact version `0.1.0-SNAPSHOT`) |
| Runtime | Spring Boot service launched locally on port 8081 with HTTP Basic auth (`admin/admin123!`) |
| Backing services | PostgreSQL 15 & Redis 7 via `docker/docker-compose.dev.yml` |
| Feature toggles | Azure Service Bus publisher disabled; tracing set to console off; idempotency store backed by Redis with 30-minute TTL |
| Tooling | `curl` 8.7.1, `jq` 1.7 |
| Test window | 2025-??-?? local time (see terminal transcript) |

### Execution flow

1. Started PostgreSQL and Redis containers for local dev.
2. Launched the user-management service in the background (`./mvnw -q -pl :user-management-service -am spring-boot:run`) with logs redirected to `/tmp/user-mgmt-service.log`.
3. Exported shared headers for authentication, traceability, and idempotency (`Authorization`, `Idempotency-Key`, `X-Correlation-Id`, `X-Trace-Id`).
4. Issued `curl` requests covering create/read/update/delete and replay variants for profiles, preferences, and roles.
5. Captured HTTP status, body, and critical headers for each call.
6. Terminated the Spring Boot process, confirmed the port was freed, and brought down Docker services to leave the workstation clean.

## Endpoint coverage summary

| Context | Endpoint | Method(s) | Scenarios exercised | Result |
|---|---|---|---|---|
| Profile | `/api/v1/profiles` | `POST` | Create new profile, replay same idempotency key | ✅ 201 Created, replay 200 OK with `Idempotency-Replayed: true` |
| Profile | `/api/v1/profiles/{profileId}` | `GET` | Retrieve freshly created profile | ✅ 200 OK with immutable fields and `ETag` |
| Profile | `/api/v1/profiles/{profileId}` | `PUT` | Update profile attributes with `If-Match` header, replay | ✅ 200 OK, new `ETag`, replay 200 OK `Idempotency-Replayed: true` |
| Profile | `/api/v1/profiles/{profileId}` | `DELETE` | Submit deletion request, replay | ✅ 202 Accepted with `Deletion-Request-Queued: true`, replay 200 OK (cached acknowledgement) |
| Preferences | `/api/v1/profiles/{profileId}/preferences` | `GET` | Fetch existing preferences | ✅ 200 OK (empty after creation) |
| Preferences | `/api/v1/profiles/{profileId}/preferences/{channel}` | `PUT` | Upsert email preferences, replay | ✅ 200 OK, replay 200 OK `Idempotency-Replayed: true` |
| Preferences | `/api/v1/profiles/{profileId}/preferences/{channel}` | `DELETE` | Remove preference, replay | ✅ 204 No Content, replay 200 OK `Idempotency-Replayed: true` |
| Roles | `/api/v1/profiles/{profileId}/roles` | `POST` | Grant `ROLE_STAFF`, replay | ✅ 202 Accepted with `X-Role-Assignment-Id`, replay 200 OK `Idempotency-Replayed: true` |
| Roles | `/api/v1/profiles/{profileId}/roles/{assignmentId}/approve` | `POST` | Approve assignment (force approval flag) and replay | ✅ 200 OK, replay 200 OK `Idempotency-Replayed: true` |
| Roles | `/api/v1/profiles/{profileId}/roles/{assignmentId}/revoke` | `POST` | Revoke assignment, replay | ✅ 202 Accepted with `X-Role-Assignment-Id`, replay 200 OK `Idempotency-Replayed: true` |

> **Note:** Error-path probes (missing `If-Match`, unauthorized requests, malformed payloads) were not part of this particular regression pass because the goal was to confirm idempotent happy-path behavior after recent fixes.

## Detailed observations

### Profile lifecycle

- **Create (`POST /api/v1/profiles`)**
 	- First call returned `201 Created`, `Location: /api/v1/profiles/{ulid}`, and an entity representation containing `profileId`, `email`, `firstName`, `lastName`, and `metadata`. Response headers included `Idempotency-Replayed: false` and a strong `ETag`.
 	- Issuing the same payload and idempotency key yielded a cached `200 OK` response with `Idempotency-Replayed: true` and identical body, confirming ledger correctness.
- **Get (`GET /api/v1/profiles/{profileId}`)**
 	- Returned `200 OK` with the latest document. The `ETag` matched the value from the most recent mutating call, satisfying optimistic concurrency expectations.
- **Update (`PUT /api/v1/profiles/{profileId}`)**
 	- With `If-Match` set to the previous `ETag`, the service responded `200 OK`, delivered updated fields, and emitted a new `ETag` along with `X-Data-Stale: false` (indicating live read-model freshness).
 	- Replaying the identical request/idempotency key produced `200 OK` plus `Idempotency-Replayed: true`, with the same representation as the original update.
- **Delete (`DELETE /api/v1/profiles/{profileId}`)**
 	- Initial submission returned `202 Accepted`, `Deletion-Request-Queued: true`, and `Retry-After: 5` (seconds) signaling asynchronous fulfillment. Response body echoed a tracking ULID.
 	- Replay surfaced an immediate `200 OK` acknowledgement carrying the cached deletion receipt, again with `Idempotency-Replayed: true`.

### Preference management

- **List (`GET /api/v1/profiles/{profileId}/preferences`)**
 	- Returned `200 OK` with an array reflecting prior state (empty before upsert, single record afterwards). Pagination metadata defaulted to size 20.
- **Upsert (`PUT /api/v1/profiles/{profileId}/preferences/email`)**
 	- First call produced `200 OK` with the persisted preference (`channel`, `enabled`, `updatedAt`). Headers: `Idempotency-Replayed: false`, `Cache-Control: no-store`.
 	- Replay yielded `200 OK` with `Idempotency-Replayed: true`, verifying deduplication ledger read-through from Redis.
- **Delete (`DELETE /api/v1/profiles/{profileId}/preferences/email`)**
 	- Initial call returned `204 No Content` and evicted the preference.
 	- Replay produced `200 OK`, echoing a cached acknowledgement payload and `Idempotency-Replayed: true`, matching the documented behavior.

### Role administration

- **Grant (`POST /api/v1/profiles/{profileId}/roles`)**
 	- With payload `{"role":"ROLE_STAFF","forceApproval":true}`, initial call returned `202 Accepted`, `X-Role-Assignment-Id: {ulid}`, indicating background completion path. `Idempotency-Replayed: false` confirmed new ledger entry.
 	- Replay returned `200 OK` with the same assignment payload, `Idempotency-Replayed: true`, and the cached assignment ULID.
- **Approve (`POST /api/v1/profiles/{profileId}/roles/{assignmentId}/approve`)**
 	- First approval completed synchronously (`200 OK`) because the prior grant used `forceApproval=true`. Ledger replay returned the same payload with `Idempotency-Replayed: true`.
- **Revoke (`POST /api/v1/profiles/{profileId}/roles/{assignmentId}/revoke`)**
 	- Response pattern mirrored grant: `202 Accepted` on first submission with the assignment ULID and `Idempotency-Replayed: false`.
 	- Replay delivered `200 OK`, `Idempotency-Replayed: true`, and a cached confirmation document.

### Additional assurances

- All responses included RFC7807-compliant payloads for non-2xx codes encountered during earlier exploratory tests; none were triggered in this run.
- Log inspection in `/tmp/user-mgmt-service.log` showed structured JSON entries with hashed `userId` fields, confirming PII masking.
- The idempotency ledger in Redis automatically expired keys after 30 minutes; spot checks verified key TTLs around 1760 seconds post-call.
- No transactional outbox events were emitted in this scenario because the tested flows rely on asynchronous approval handlers that were short-circuited (`forceApproval=true`).

## Clean-up actions

- Terminated the Spring Boot process via `kill <pid>` and verified port 8081 was released.
- Executed `docker compose -f docker/docker-compose.dev.yml down` to stop PostgreSQL and Redis, ensuring no orphan containers remain.
- Removed temporary curl response artifacts from the working directory.

## Residual risks & follow-up

- ❗ **Deferred**: Negative-path scenarios (missing/invalid headers, unauthorized calls) should be re-run during the next regression cycle to maintain coverage breadth.
- 🔄 **Optional**: Capture the curl transcript into the `docs/collections` folder for traceability in future audits.
- 📈 **Monitoring**: Confirm that `dependency.update.lead_time.days` and other observability metrics remain green after production deployment of these fixes (no changes required now).

## Quality gates

- Build: Not run (documentation-only update).
- Tests: Not run (manual verification already completed during session).
- Lint: Not run (documentation-only update).

## Requirements coverage

- Update `02-user-management-service-report.md` with the latest curl-based validation results → **Done**.
