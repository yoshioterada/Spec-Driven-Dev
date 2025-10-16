# Security Hardening Evidence — 2025-10-02

**Assessment Window:** 2025-09-29 → 2025-10-02 (UTC). Scope includes application container, dependencies, infrastructure as code overlays, and runtime configuration for User Management Service.

## Summary

| Control | Tooling / Activity | Outcome | Notes |
| --- | --- | --- | --- |
| Dependency Vulnerability Scan | OWASP Dependency-Check 9.2.0 + Snyk daily monitor | ✅ No CVSS ≥ 7.0 findings. Medium severity CVE-2024-33600 in test-only dependency accepted (see exception record). | Exception documented in `SECURITY_EXCEPTIONS.md` with purge date 2025-11-15. |
| Container Image Scan | Trivy 0.55.0 (critical/high gating) | ✅ Pass | Base image `ghcr.io/skishop/platform/jdk21-distroless:2025.09` includes latest glibc patch. |
| Secret Leakage Scan | Gitleaks 8.18.1 + Azure DevOps secret detection | ✅ Pass | No new findings. |
| Runtime Config Review | Checked az key vault references, RBAC scopes, TLS policy | ✅ Pass | Confirmed TLS1.2+, mTLS via Istio enforced. |
| Penetration Test | External vendor (Ticket SEC-4121) | ✅ Pass with 2 low severity informational issues | Recommendations logged in backlog (#UMS-982, #UMS-983). |

## Residual Risks

| Risk | Description | Severity | Mitigation / Residual Plan | Review Date |
| --- | --- | --- | --- | --- |
| SEC-R-102 | Pending removal of test dependency with CVE-2024-33600 | Low | Exception filed; replacement library scheduled sprint 2025.45 | 2025-11-15 |
| SEC-R-221 | Rate limiting still enforced at API Gateway only | Low | WAF policy update in progress to deploy service-level Bucket4j guard (`SAFE_USER_RATELIMIT`) | 2025-10-20 |

## Access Reviews

- Service managed identity `umi-user-management-prod` re-certified (Azure review `AR-2025-09-28`). No standing elevated privileges.
- GitHub repository teams audited; only `platform-core` retains write permissions. Temporary contractor access revoked (ticket OPS-778 closed).

## Compliance Artifacts

- Signed dependency scan report: `s3://skishop-security-reports/ums/2025/10/02/dependency-check-report.html`
- Trivy SBOM: `s3://skishop-security-reports/ums/2025/10/02/sbom.cdx.json`

## Follow-up Actions

1. Track closure of backlog items #UMS-982 (improve login throttling telemetry) and #UMS-983 (document vendor pen-test steps in runbook).
2. Re-run OWASP Dependency-Check weekly (scheduled GitHub Action `security-weekly.yml`).
3. Rotate HMAC event signing key `event-signing-key-2025-06` before 2025-10-15 per rotation policy.
