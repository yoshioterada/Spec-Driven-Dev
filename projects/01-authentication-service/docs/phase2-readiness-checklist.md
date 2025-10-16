# Authentication Service Phase 2 Readiness Checklist

Use this checklist to capture evidence that the Phase 2 scope is production ready. Attach artefacts (links, screenshots, run outputs) in the evidence column before requesting the release review.

| # | Area | Verification Steps | Evidence | Owner | Status |
| --- | --- | --- | --- | --- | --- |
| 1 | PKCE login & refresh | Run the Postman/VS Code REST collection end-to-end against the target environment with a real Azure Entra authorization code. Verify 201/200/204 responses and token rotation. | [Example evidence](docs/evidence/phase2-smoke-example.md#pkce-login--refresh) | | ☐ |
| 2 | Automated smoke | Execute `docs/k6/auth-login-refresh-smoke.js` against the environment. Ensure thresholds pass (p95 < 300 ms) and archive the JSON summary. | [Example evidence](docs/evidence/phase2-smoke-example.md#automated-smoke-k6) | | ☐ |
| 3 | Session ledger | Query PostgreSQL (`auth_sessions` & `auth_outbox`) to confirm new sessions persisted and outbox records created. Attach SQL output. | [Example evidence](docs/evidence/phase2-smoke-example.md#session-ledger) | | ☐ |
| 4 | Event dispatch | Confirm `Identity.User.SessionEstablished` and `Identity.User.SessionRevoked` were delivered to the Service Bus topic (use Service Bus Explorer or telemetry). Include trace IDs. | [Example evidence](docs/evidence/phase2-smoke-example.md#event-dispatch) | | ☐ |
| 5 | SAFE enforcement | Demonstrate SAFE_AUTH_ENFORCEMENT flag behaviour (enabled in prod, optionally disabled in dev). Capture startup logs or configuration snapshot. | [Example evidence](docs/evidence/phase2-smoke-example.md#safe-enforcement) | | ☐ |
| 6 | Observability | Verify traces appear in OpenTelemetry backend and metrics in Prometheus/Grafana dashboard (`auth.session.create.latency.p95`, `auth.session.revocation.count`). Provide links or screenshots. | [Example evidence](docs/evidence/phase2-smoke-example.md#observability) | | ☐ |
| 7 | Contract alignment | Revalidate `openapi/authentication-service.v1.yaml` with Spectral and confirm consumers imported the updated contract. Record the lint run output. | [Example evidence](docs/evidence/phase2-smoke-example.md#contract-alignment) | | ☐ |
| 8 | Security review | Run `./mvnw -pl projects/01-authentication-service org.owasp:dependency-check-maven:check` and ensure no CVSS ≥7.0 findings remain. Attach report excerpt. | [Example evidence](docs/evidence/phase2-smoke-example.md#security-review) | | ☐ |
| 9 | Runbook update | Update operations wiki with Phase 2 flows, rollback plan, and contact matrix. Link to the page. | [Example evidence](docs/evidence/phase2-smoke-example.md#runbook-update) | | ☐ |
| 10 | Launch approval | Document sign-off from Architecture, Security, and Support leads. Include approval ticket references. | [Example evidence](docs/evidence/phase2-smoke-example.md#launch-approval) | | ☐ |

_Note: replace empty evidence cells with links to the team wiki, dashboards, or stored artefacts. Mark each status checkbox when complete (☑)._
