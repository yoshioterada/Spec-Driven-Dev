# Phase 2 Example Evidence Bundle

Use this bundle as a reference when filling in the readiness checklist. Replace the sample artefacts with links to the actual run outputs captured in your environment.

## PKCE login & refresh

- **Source**: Postman collection `docs/collections/phase2-auth-sessions.postman_collection.json`
- **Environment**: `dev-eastus`
- **Timestamp**: 2025-09-29T08:12:44Z
- **Result excerpt**:

```json
{
  "accessToken": "eyJhbGciOiJSUzI1NiIsInR5cCI6IkpXVCJ9...",
  "refreshToken": "0.AR8Asdf93_tOKEw...",
  "tokenType": "Bearer",
  "expiresIn": 3600,
  "scope": "openid profile offline_access",
  "issuedAt": "2025-09-29T08:12:44Z"
}
```

## Automated smoke (k6)

- **Command**: `k6 run docs/k6/auth-login-refresh-smoke.js --env AUTH_BASE_URL=https://auth.dev.skishop.dev --env AUTH_CODE=*** --env CODE_VERIFIER=***`
- **Summary**:

```text
checks.........................: 100.00% ✓ 8 ✗ 0
http_req_duration..............: avg=212.13ms min=178.44ms med=206.55ms max=268.02ms p(95)=268.02ms p(99)=268.02ms
create_session_duration........: avg=231.44ms min=231.44ms med=231.44ms max=231.44ms p(95)=231.44ms p(99)=231.44ms
refresh_session_duration.......: avg=198.51ms min=198.51ms med=198.51ms max=198.51ms p(95)=198.51ms p(99)=198.51ms
vus............................: 1       min=1     max=1
iterations.....................: 1       min=1     max=1
```

## Session ledger

- **SQL**:

```sql
select session_id, principal_id, status, issued_at, expires_at
from auth_sessions
order by issued_at desc
limit 3;
```

- **Result**:

| session_id                 | principal_id | status  | issued_at              | expires_at             |
| -------------------------- | ------------ | ------- | ---------------------- | ---------------------- |
| 01JB4Z4X1WCQEHZ7Z99KTRV5TT | user-123     | ACTIVE  | 2025-09-29 08:12:44+00 | 2025-09-29 09:12:44+00 |
| 01JB4Z4WZJXDESS9T9SZY6FZ8N | user-123     | REVOKED | 2025-09-28 17:04:11+00 | 2025-09-28 18:04:11+00 |

## Event dispatch

- **Service Bus topic**: `identity.session.v1`
- **Trace IDs**: `0f2c7d9b4d8338c7`, `2cdffca67180cc02`
- **Captured via**: Service Bus Explorer download (screenshot stored in `artifact://events/2025-09-29-session-events.png`).

## SAFE enforcement

- **Startup log excerpt**:

```text
2025-09-29T08:10:31.117Z  INFO ... FeatureFlagProperties - SAFE auth enforcement enabled=true, deviceFingerprintRequired=true
```

## Observability

- **Trace link**: `https://grafana.skishop.dev/d/identity-traces/trace?traceId=0f2c7d9b4d8338c7`
- **Dashboard**: `https://grafana.skishop.dev/d/auth-latency/authentication-latency?p95=0.21s`
- **Metrics snapshot**: `auth.session.create.latency.p95=0.24s`, `auth.session.revocation.count=1`

## Contract alignment

- **Spectral run**:

```bash
npx @stoplight/spectral-cli lint projects/01-authentication-service/openapi/authentication-service.v1.yaml
Linting results: 0 errors, 0 warnings, 0 hints
```

- **Consumer acknowledgement**: Shared in Slack `#platform-ordering` (message permalink `https://chat.skishop.dev/archives/C123456/p1695981822000`).

## Security review

- **Command**: `mvn -pl projects/01-authentication-service org.owasp:dependency-check-maven:check`
- **Outcome**: No vulnerabilities with CVSS ≥ 7.0. Report stored at `artifact://security/dependency-check-report-2025-09-29.html`.

## Runbook update

- **Wiki page**: `https://wiki.skishop.dev/display/ID/Authentication+Service+Phase+2`
- **Change summary**: Added rollback steps and escalation contacts (Ops ticket OPS-4821).

## Launch approval

- **Tickets**: ARCH-142, SEC-228, SUP-310 approved on 2025-09-29.
- **Sign-off document**: `https://wiki.skishop.dev/display/ID/Phase+2+Approval+Packet`.
