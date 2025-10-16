# Authentication Service

This module hosts the Spring Boot service responsible for identity session management in the Ski Shop platform. The implementation now delivers the Phase 2 scope described in `design-docs/01-Authentication-Service.md` and `imple-plan/01-Authentication-Service-PLAN.md`.

## Phase 2 capabilities

- **PKCE login & refresh** – exchanges authorization codes with Azure Entra ID, persists sessions and refresh tokens, and rotates tokens with every refresh.
- **Session ledger & policies** – PostgreSQL-backed sessions enforce per-user caps, single-use refresh tokens, and Redis-backed blacklist/lock coordination.
- **Revocation & introspection** – authenticated callers can revoke sessions, list active sessions, and introspect issued tokens; revocations blacklist refresh tokens immediately.
- **Transactional outbox** – every session mutation enqueues `Identity.User.SessionEstablished` or `Identity.User.SessionRevoked` events that the dispatcher publishes to Azure Service Bus.
- **Problem+JSON taxonomy** – OAuth provider failures, validation errors, and throttling surfaces through structured RFC 7807 responses with trace metadata.
- **JWKS proxy** – the JWKS endpoint now caches upstream metadata and serves it for both Keycloak and Azure Entra ID with automatic fallback logic.

## Architecture highlights

- Spring Boot 3.5.x, Java 21, and virtual-thread friendly persistence adapters.
- OAuth 2.0 Resource Server security with optional audience enforcement and SAFE auth feature flag.
- Redis 7.2 for PKCE verifier, refresh token blacklist, and refresh token locks.
- Transactional outbox stored in PostgreSQL with a polling dispatcher pushing to Azure Service Bus topics.
- Observability wiring: structured logging, Micrometer metrics, and OpenTelemetry exporters pre-configured.

## Prerequisites

| Component | Default | Purpose |
| --- | --- | --- |
| Java | 21 | Runtime for Spring Boot |
| PostgreSQL | `localhost:5432` | Session ledger, refresh tokens, outbox |
| Redis | `localhost:6379` | Token blacklist, PKCE verifiers, refresh token locks |
| Azure Service Bus | `amqp://localhost:5672` | Publishes identity session events |
| Authorization Server | `AUTH_ISSUER_URI` / `AUTH_JWK_SET_URI` | Azure Entra ID / dev identity provider |

Database migrations are managed with Flyway. `V1__init_auth_schema.sql` ships with the module and is executed automatically on application startup provided the datasource is writable.

## Configuration

All critical settings are externalized. Override using environment variables or a profile-specific `application-*.yml`:

- `AUTH_PROVIDER` selects the active identity provider (`keycloak` default, `azureEntraID` opt-in).
- Keycloak-specific overrides: `AUTH_KEYCLOAK_ISSUER_URI`, `AUTH_KEYCLOAK_JWK_SET_URI`, `AUTH_KEYCLOAK_TOKEN_ENDPOINT`, `AUTH_KEYCLOAK_CLIENT_ID`, `AUTH_KEYCLOAK_CLIENT_SECRET`, `AUTH_KEYCLOAK_SCOPE`.
- Azure Entra ID overrides: `AUTH_AZURE_TENANT_ID`, `AUTH_AZURE_CLIENT_ID`, `AUTH_AZURE_CLIENT_SECRET`, `AUTH_AZURE_SCOPE`, `AUTH_AZURE_ISSUER_URI`, `AUTH_AZURE_JWK_SET_URI`, `AUTH_AZURE_TOKEN_ENDPOINT` (optional—falls back to tenant-specific default).
- Shared values: `AUTH_AUDIENCE` (expected `aud` claim), `AUTH_JWT_CLOCK_SKEW_SECONDS`, `REDIS_*`, and `SAFE_AUTH_ENFORCEMENT`.
- Database connectivity: choose between the classic `DB_*` secrets (local/dev) or the managed identity namespace `AUTH_DB_MI_*` (`docs/azure-postgres-managed-identity.md` covers the full setup).

When `AUTH_PROVIDER=keycloak`, the service uses the Keycloak endpoints above or falls back to local defaults (Docker Compose realm). Setting `AUTH_PROVIDER=azureEntraID` immediately switches the OAuth client, JWKS cache, and resource-server validation to Entra ID without restarting other services.

### Managed identity datasource

Set `AUTH_DB_MI_ENABLED=true` to activate the passwordless JDBC datasource. The remaining variables mirror the YAML defaults:

| Variable | Purpose |
| --- | --- |
| `AUTH_DB_MI_HOST` | Fully qualified Flexible Server host (`<name>.postgres.database.azure.com`). |
| `AUTH_DB_MI_NAME` | Database name (`auth_service`). |
| `AUTH_DB_MI_USER` | Azure AD role mapped to the managed identity (e.g., `authn-service-mi`). |
| `AUTH_DB_MI_CLIENT_ID` | User-assigned managed identity client ID (leave blank for system-assigned environments). |
| `AUTH_DB_MI_SCOPE` | Resource scope for token acquisition (defaults to `https://ossrdbms-aad.database.windows.net/.default`). |

`DB_PASSWORD` is ignored whenever managed identity is enabled; leave it unset in production to enforce passwordless access.

### Outbox dispatcher settings

The transactional outbox publishes identity session events to Azure Service Bus. Configure the dispatcher via the `auth.outbox` namespace (YAML) or the equivalent environment variables:

| Property | Description |
| --- | --- |
| `auth.outbox.batch-size` | Maximum number of events drained per polling cycle (default `100`). |
| `auth.outbox.dispatch-interval` | Polling cadence (default `PT5S`). |
| `auth.outbox.service-bus.enabled` | Set to `true` to activate Service Bus publishing. |
| `auth.outbox.service-bus.topic-name` | Destination topic name, e.g. `identity.sessions.v1`. |
| `auth.outbox.service-bus.fully-qualified-namespace` | Required when using managed identity (e.g. `my-namespace.servicebus.windows.net`). |
| `auth.outbox.service-bus.connection-string` | Optional connection string override. Required when managed identity is disabled or when targeting the local emulator. |
| `auth.outbox.service-bus.managed-identity-enabled` | Defaults to `true`. Set to `false` when supplying a connection string. |

When `managed-identity-enabled` remains `true`, the service uses `DefaultAzureCredential` to authenticate—ensure the pod identity or developer environment has `Azure Service Bus Data Sender` rights on the target topic. For local testing against the emulator, set `managed-identity-enabled=false` and provide the AMQP connection string exposed by the container.

Feature flag values are mapped through `auth.feature-flags` and logged at startup.

## Running Locally

```bash
./mvnw -pl projects/01-authentication-service spring-boot:run
```

The API will listen on `http://localhost:8080`. Session endpoints are fully functional; only the JWKS endpoint remains stubbed with a `501` response.

### Spin up platform dependencies

From the repository root:

```bash
docker compose -f docker/docker-compose.dev.yml up -d
```

Services exposed:

| Service | Endpoint | Purpose |
| --- | --- | --- |
| PostgreSQL 16 | `localhost:5432` | Session ledger persistence |
| Redis 7.2 | `localhost:6379` | PKCE verifier cache, token blacklist |
| Azure Storage (Azurite) | `http://localhost:10000` | Placeholder for blob/queue storage |
| Azure Service Bus Emulator | `amqp://localhost:5672` | Local topic testing |

Shut down with:

```bash
docker compose -f docker/docker-compose.dev.yml down -v
```

## Testing

```bash
./mvnw -pl projects/01-authentication-service test
```

Repository tests for PostgreSQL repositories rely on Testcontainers. They now support a fallback to an externally managed database by exporting `AUTH_TEST_POSTGRES_JDBC_URL`, `AUTH_TEST_POSTGRES_USERNAME`, and `AUTH_TEST_POSTGRES_PASSWORD` (for example, pointing at the Docker Compose PostgreSQL instance). When these variables are absent, Testcontainers spins up an ephemeral PostgreSQL 16 container; if Docker is unavailable the tests are skipped with guidance to configure the fallback. CI always runs the full suite through `.github/workflows/authentication-service-ci.yml`.

Contract validation is handled in the `spec-governance` workflow, which merges all OpenAPI fragments and lints them with Spectral.

## API Contract

The current OpenAPI specification is published at `projects/01-authentication-service/openapi/authentication-service.v1.yaml`. It documents the Phase 2 session endpoints, required headers, response schemas, and Problem+JSON errors. Import the file into your preferred API client (e.g., Postman, Insomnia) or serve it locally via:

```bash
npx @redocly/cli preview-docs projects/01-authentication-service/openapi/authentication-service.v1.yaml
```

Client assets live under `projects/01-authentication-service/docs`:

- `collections/phase2-auth-sessions.postman_collection.json` – ready-to-run login → refresh → revoke flow using local defaults.
- `collections/phase2-auth-sessions.http` – VS Code REST Client file mirroring the Postman flow.
- `k6/auth-login-refresh-smoke.js` – k6 script that exercises login and refresh and asserts p95 latency under 300 ms.

## Smoke tests (Phase 2)

1. Start local dependencies (`docker-compose`) and run the application.
2. Obtain a valid PKCE authorization code from Azure Entra ID and populate the Postman or VS Code REST collection variables (`authCode`, `codeVerifier`, `redirectUri`, `enrollmentScopes`).
3. Run the requests in order: **Create Session**, **Refresh Session**, **List Sessions**, **Revoke Session**. All responses should be successful (`201`, `200`, `200`, `204`).
4. Execute the k6 smoke script:

```bash
k6 run projects/01-authentication-service/docs/k6/auth-login-refresh-smoke.js \
    --env AUTH_BASE_URL=http://localhost:8080 \
    --env AUTH_CODE=$(pbpaste) \
    --env CODE_VERIFIER=<pkce-code-verifier> \
    --env REDIRECT_URI=https://app.localhost/callback
```

The script asserts the login and refresh flow completes with p95 latency under 300 ms and publishes a summary to stdout. Archive the output alongside downstream event validation evidence for the Phase 2 readiness checklist.

## Security & Governance Checklist

- ✅ No secrets committed; all credentials resolved via environment variables or Kubernetes secrets.
- ✅ Managed identity placeholders documented in Flux manifests (`infra/flux/authentication-service`).
- ✅ SAFE auth enforcement flag defaults to strict mode, with explicit override required for relaxed local testing.
- ✅ Dependency scanning enforced through the Maven build (`mvn -q org.owasp:dependency-check-maven:check` executed in CI).
- ✅ OpenAPI contract, Postman/REST collections, and k6 scripts versioned alongside code for consumer alignment.
