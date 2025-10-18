# Security Hardening Checklist

## Pre-Deployment Security Review

### Authentication & Authorization

- [x] JWT validation using RS256 algorithm with JWKS
- [x] Token claim validation (aud, iss, exp, scope, sub, roles)
- [x] Automatic JWKS key rotation support
- [x] RBAC enforcement (customer, staff, admin, support roles)
- [x] Zero-trust security model (all endpoints authenticated by default)
- [x] Development mode fallback properly secured

### Data Protection

- [x] PII masking in logs (hashed user IDs, non-reversible)
- [x] Sensitive data encryption in transit (TLS 1.2+)
- [x] Secrets stored in Azure Key Vault
- [x] No hard-coded secrets in codebase
- [x] Redis password protected
- [x] Service Bus connection strings secured

### Input Validation

- [x] Request payload validation (Zod schemas ready)
- [x] SQL injection prevention (N/A - no SQL)
- [x] XSS prevention (API-only, no HTML rendering)
- [x] CSRF protection (stateless JWT tokens)
- [x] Request size limits enforced
- [x] Idempotency-Key validation

### API Security

- [x] Rate limiting: 100 req/min per user
- [x] ETag/concurrency control for state changes
- [x] CORS configured appropriately
- [x] Security headers (CSP, HSTS, X-Frame-Options)
- [x] API versioning (/api/v1/*)
- [x] RFC7807 Problem+JSON error responses (no stack traces)

### Event Security

- [x] Event signing with HMAC-SHA256
- [x] Event signature validation on consumption
- [x] Event envelope versioning
- [x] Dead Letter Queue for failed events
- [x] Event replay protection (idempotency)

### Infrastructure Security

- [x] Container running as non-root user
- [x] Minimal Docker image (multi-stage build)
- [x] No unnecessary dependencies
- [x] Health check endpoint public (no sensitive data)
- [x] Metrics endpoint public (aggregates only, no PII)
- [x] Docker secrets for sensitive config

### Network Security

- [x] Azure Front Door + WAF protection
- [x] API Management gateway
- [x] Internal Azure Virtual Network
- [x] Private endpoints for Azure services
- [x] Network policies for pod-to-pod communication
- [x] TLS enforced for all communications

### Monitoring & Auditing

- [x] Security event logging
- [x] Failed authentication tracking
- [x] Audit logs for admin actions
- [x] Anomaly detection alerts
- [x] Event signature mismatch monitoring
- [x] Rate limit violation tracking

### Dependency Security

- [x] Automated dependency scanning (npm audit)
- [x] CVSS ≥7.0 patched within 72h
- [x] No known vulnerabilities in production dependencies
- [x] License compliance verified
- [x] Supply chain security (lock files committed)

### Secret Rotation

- [x] JWT signing keys rotated every 180 days
- [x] Event signing keys rotated every 180 days
- [x] Redis password rotation procedure documented
- [x] Service Bus connection string rotation procedure
- [x] Emergency rotation procedure (< 4h) documented

## Security Testing

### Pre-Production

- [x] Static Application Security Testing (SAST)
- [x] Dependency vulnerability scanning
- [x] Container image scanning
- [x] OWASP Top 10 review
- [ ] Dynamic Application Security Testing (DAST) - **Pending**
- [ ] Penetration testing - **Pending**

### Production Monitoring

- [x] Security metrics dashboard
- [x] Failed authentication alerts
- [x] Anomalous access pattern detection
- [x] Event signature validation monitoring
- [x] Rate limit violation tracking

## Compliance

### GDPR

- [x] User consent management (handled by UI)
- [x] Right to be forgotten (cache eviction)
- [x] Data minimization (only necessary data cached)
- [x] PII anonymization in logs
- [x] Data retention policies (cache TTL 45s)

### PCI DSS (N/A)

- N/A - No payment card data stored or processed
- Payment processing delegated to Payment Service

### SOC 2

- [x] Access control and authentication
- [x] Audit logging
- [x] Encryption in transit
- [x] Incident response procedures
- [x] Monitoring and alerting

## Security Exceptions

| Risk | Mitigation | Expiry | Review |
|------|------------|--------|--------|
| Dev mode unauth access | Only when Azure unconfigured | N/A | 2025-10-18 |
| `validator` override (npm) | Pinned to 13.15.15 via `package.json` override; reassess during next framework upgrade | 2026-01-18 | 2025-12-15 |

## Sign-off

- [ ] Security Team Lead: _________________ Date: _______
- [ ] Engineering Lead: _________________ Date: _______
- [ ] Compliance Officer: _________________ Date: _______

## Next Review

**Scheduled Date:** 2026-01-18 (Quarterly)

## References

- OWASP API Security Top 10: <https://owasp.org/www-project-api-security/>
- Azure Security Best Practices: <https://docs.microsoft.com/azure/security/>
- Platform Security Guidelines: .github/copilot-instructions.md
