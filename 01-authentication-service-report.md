# Authentication Service Verification Results

## Environment Snapshot

- Runtime stack: Docker Compose (`docker-compose.dev.yml` + `docker-compose.auth-service.yml`) running Postgres, Redis, Keycloak 25.0.4, and the Spring Boot auth-service (Java 21).
- Current container status:
  - `docker compose -f docker/docker-compose.dev.yml -f docker/docker-compose.auth-service.yml ps`
  - All services healthy; auth-service exposed on `localhost:8080`, Keycloak on `localhost:8085`.
- Database schema check confirms `auth.session.user_id` widened to `VARCHAR(64)` (see `psql` output below), resolving the earlier constraint error encountered during token persistence.

Table "auth.session"

```table
    Column     |           Type           | Nullable | Default
---------------+--------------------------+----------+---------
 session_id    | character varying(26)    | not null |
 user_id       | character varying(64)    | not null |
 device_hash   | character varying(128)   | not null |
 scopes_json   | jsonb                    | not null |
 issued_at     | timestamp with time zone | not null |
 expires_at    | timestamp with time zone | not null |
 revoked       | boolean                  | not null | false
```

## PKCE Authorization Flow

1. Generated fresh PKCE material (`kc_pkce.json`, subsequently removed after validation):
   - Verifier length 64, SHA256 challenge `gSbB6bJ5rGq3lG32F92w_GE4mk_AZg_G84h87A8FXro`.
   - Correlated `state` / `nonce` persisted for traceability.
2. Built authorization URL (stored temporarily as `kc_authorization_url.txt`) and fetched the Keycloak login form with a dedicated cookie jar.
3. Submitted login credentials (`demo-user` / `demo-password`) via the captured form action (`kc_login_action_local.txt`, removed post-run).
4. Captured redirect headers (`kc_post_login_headers.txt`) and extracted a fresh authorization code (`kc_authorization_code.txt`).

Operational note: transient artifacts with the `kc_` / `auth_session_` prefixes were generated during the run for traceability. Sensitive cookies and full tokens were deleted after verification; regenerate them as needed when repeating the flow.

## Session Creation & Token Issuance

- Request payload (`auth_session_request.json`):
  - `code`: `0f9e6ba9-2cef-4990-bf76-ad5c721cbd43...`
  - `codeVerifier`: `dMXBLvwLOlyRtDzns0Iw-g0u3deBiZhFJBi9Q98029jORyPOMrEOd_c16iGa0ZXXVUja-stKMLJNzIKE`
  - `redirectUri`: `http://localhost:8080/oauth/callback`
- HTTP POST `http://localhost:8080/api/v1/auth/sessions`
  - Headers: `Content-Type: application/json`, unique `Idempotency-Key`.
  - Response: **201 Created** with cache-disabled headers.

Redacted token response (`auth_session_response_redacted.json`):

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiIsInR5cCIgOiAi...3M1uJOCdqpeptpjw",
  "refreshToken": "eyJhbGciOiJIUzUxMiIsInR5cCIgOiAi...Iv2VNclQTwCTNbzg",
  "tokenType": "Bearer",
  "expiresIn": 900,
  "scope": "openid profile email",
  "idToken": "eyJhbGciOiJSUzI1NiIsInR5cCIgOiAi...bCDB5csFAN5Yf-7w",
  "issuedAt": "2025-09-30T19:09:57.010785735Z"
}
```

- The ID token subject (`8948e5bd-0fbc-4660-8b71-c3b3b28eeff6`) matches the Keycloak user and the value stored in `auth.session.user_id`.
- No further SQL exceptions observed after widening the column; logs show successful OAuth exchange.

## Observations & Considerations

- `/api/v1/auth/sessions/self` returns `401` when invoked without a bearer token; future validation should include attaching the issued access token to confirm session listings.
- Recommend adding automated Flyway migration for the `user_id` column width adjustment to keep the schema consistent across environments.
- When re-running the flow, capture transient artifacts (`kc_*`, `auth_session_*`, `user_id.txt`) to seed regression scripts or Postman collections; ephemeral copies from this session were removed after verification.

## Next Steps

1. Exercise session refresh (`POST /api/v1/auth/sessions/refresh`) using the stored refresh token to verify rotation semantics.
2. Validate Redis outbox behavior once Service Bus integration toggles on (`AUTH_OUTBOX_SERVICE_BUS_ENABLED=true`).
3. Extend coverage with automated integration tests that perform the full PKCE round trip and assert DB persistence (guards against future schema regressions).
