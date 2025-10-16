# Security Hardening Guide - Sales Management Service

## Overview

This document outlines security hardening measures, threat models, and compliance requirements for the Sales Management Service. Security follows a defense-in-depth approach with multiple layers of protection.

## Security Architecture

### Authentication & Authorization

#### JWT Validation (RS256)

- Token issuer: Azure Entra ID
- Algorithm: RS256 (RSA with SHA-256)
- Key rotation: Every 180 days
- JWKS endpoint cached with 1-hour TTL

**Required Claims:**

- `iss` (issuer): Validated against trusted issuer list
- `aud` (audience): Must match service identifier
- `exp` (expiration): Token must not be expired
- `sub` (subject): User identifier
- `roles`: Array of user roles

**RBAC Roles:**

- `customer` - Create and view own orders
- `staff` - View all orders, update shipments
- `admin` - All operations including procurement, DLQ replay
- `support` - View orders, create RMAs

### API Security

#### 1. Input Validation

**Jakarta Validation:**

```java
@Valid CreateOrderRequest
- @NotNull cartId, customerId
- @Size(min=1) lines
- @Valid on nested objects
```

**Sanitization:**

- SQL injection prevention via JPA/parameterized queries
- XSS prevention through JSON serialization
- Path traversal prevention in file operations

#### 2. Rate Limiting

**Implemented via Azure API Management:**

- Checkout: 100 requests/min per user
- Read operations: 300 requests/min per user
- Admin operations: 50 requests/min per admin

**Application-level (Resilience4j):**

```yaml
resilience4j.ratelimiter:
  instances:
    checkout:
      limitForPeriod: 10
      limitRefreshPeriod: 1s
      timeoutDuration: 0
```

#### 3. Idempotency Protection

- Idempotency-Key header required for mutating operations
- Keys stored in Redis with 30-minute TTL
- Prevents duplicate orders from client retries

### Data Protection

#### 1. Data at Rest

**Database Encryption:**

- PostgreSQL Transparent Data Encryption (TDE)
- Azure Managed Identity for key access
- Key rotation via Azure Key Vault

**Backup Encryption:**

- All backups encrypted with AES-256
- Stored in geo-redundant Azure Storage
- Access controlled via RBAC

#### 2. Data in Transit

**TLS Configuration:**

- Minimum TLS 1.2, prefer TLS 1.3
- Strong cipher suites only:
  - TLS_ECDHE_RSA_WITH_AES_256_GCM_SHA384
  - TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256
- HSTS header: `max-age=31536000; includeSubDomains`

**Certificate Management:**

- Certificates from trusted CA
- Automatic renewal via cert-manager (Kubernetes)
- 90-day rotation policy

#### 3. PII Protection

**Data Classification:**

- **PII**: Customer name, email, phone, address
- **SENSITIVE**: Payment details, order totals
- **PUBLIC**: Product SKUs, status

**Masking Strategy:**

```java
// Logging - hash PII
log.info("Order created userId={}", hashUserId(userId));

// Never log:
- Raw email addresses
- Phone numbers
- Street addresses
- Payment card data
```

**Anonymization on Deletion:**

1. Customer requests deletion
2. Expire loyalty points
3. Retain anonymized order aggregates (analytics)
4. Replace PII with placeholders:
   - email → `deleted-user-{hash}@example.com`
   - name → `ANONYMIZED`
   - address → NULL
5. Re-index search

### Secret Management

**Azure Key Vault Integration:**

```yaml
spring:
  cloud:
    azure:
      keyvault:
        secret:
          property-source-enabled: true
          property-sources:
            - endpoint: https://skishop-kv.vault.azure.net/
```

**Managed Secrets:**

- Database connection strings
- Redis connection strings
- Service Bus connection strings
- Event signing keys (HMAC)
- External API keys

**Secret Rotation:**

- Database passwords: 90 days
- API keys: 180 days
- Signing keys: 180 days (dual-key window)
- Emergency rotation: < 4 hours

**Prohibited:**

- Hardcoded secrets in code
- Secrets in environment variables (use Key Vault references)
- Secrets in logs
- Long-lived secrets > 180 days

### Event Security

#### Event Signing (HMAC-SHA256)

**Outbound Events:**

```java
String signature = HMAC-SHA256(eventPayload, signingKey);
headers.put("X-Event-Signature", signature);
headers.put("X-Event-Key-Id", currentKeyId);
```

**Inbound Events:**

```java
// Validate signature
String receivedSignature = headers.get("X-Event-Signature");
String keyId = headers.get("X-Event-Key-Id");
Key key = getSigningKey(keyId);
String computedSignature = HMAC-SHA256(eventPayload, key);

if (!constantTimeEquals(receivedSignature, computedSignature)) {
    log.warn("Event signature mismatch keyId={}", keyId);
    metrics.counter("event.signature.mismatch").increment();
    reject();
}
```

**Key Rotation:**

1. Generate new key, store in Key Vault
2. Add key to active keys (dual signing)
3. Wait 48 hours (propagation window)
4. Remove old key from active keys
5. Purge old key after 30 days

### Audit Logging

**Required Fields:**

- `timestamp` (ISO8601 UTC)
- `actor` (userId or "system")
- `action` (CREATE_ORDER, UPDATE_STATUS, etc.)
- `resourceType` (ORDER, SHIPMENT, etc.)
- `resourceId` (orderId, shipmentId, etc.)
- `beforeHash` (SHA-256 of previous state)
- `afterHash` (SHA-256 of new state)
- `ipAddress` (hashed)
- `traceId` (correlation)

**Example:**

```json
{
  "timestamp": "2025-10-16T12:00:00Z",
  "actor": "user-abc123",
  "action": "ORDER_STATUS_CHANGED",
  "resourceType": "ORDER",
  "resourceId": "01k7pf52genzkbp3mrr3ppk9b0",
  "beforeHash": "a3f2c1...",
  "afterHash": "b8e4d2...",
  "ipAddress": "hashed-ip",
  "traceId": "trace-xyz"
}
```

**Retention:**

- Audit logs: 7 years (compliance)
- Application logs: 90 days
- Metrics: 13 months

## Threat Model

### STRIDE Analysis

| Threat | Mitigation | Residual Risk |
|--------|-----------|---------------|
| **Spoofing** | JWT validation, mutual TLS | LOW - Compromised signing keys |
| **Tampering** | HMAC signatures, TLS, audit logs | LOW - Database compromise |
| **Repudiation** | Audit logs, event signatures | VERY LOW |
| **Information Disclosure** | TLS, PII masking, encryption at rest | MEDIUM - Insider threat |
| **Denial of Service** | Rate limiting, circuit breakers, autoscaling | MEDIUM - DDoS attacks |
| **Elevation of Privilege** | RBAC, principle of least privilege | LOW - RBAC misconfiguration |

### Attack Surface

**External:**

- REST API endpoints (HTTPS only)
- Actuator endpoints (restricted to internal network)

**Internal:**

- Service Bus consumers (signature validation)
- Database connections (credentials from Key Vault)
- Redis connections (TLS, password auth)

### Threat Scenarios

#### 1. Compromised Customer Account

**Attack:** Attacker gains access to customer JWT

**Impact:** View/modify that customer's orders

**Mitigation:**

- Short token expiry (1 hour)
- Token revocation via Entra ID
- Audit logging of all actions
- Anomaly detection (unusual order patterns)

**Residual Risk:** MEDIUM - Token valid until expiry

---

#### 2. SQL Injection

**Attack:** Malicious input in order creation

**Impact:** Database compromise

**Mitigation:**

- JPA with parameterized queries
- Input validation (@Valid annotations)
- Principle of least privilege (DB user limited permissions)

**Residual Risk:** VERY LOW - No raw SQL

---

#### 3. Event Replay Attack

**Attack:** Re-send captured event messages

**Impact:** Duplicate order processing

**Mitigation:**

- Event signature validation
- Idempotency via cartId uniqueness
- Event timestamps checked (reject old events)

**Residual Risk:** LOW - Requires signature forgery

---

#### 4. Insider Threat

**Attack:** Malicious employee accesses customer data

**Impact:** PII disclosure

**Mitigation:**

- RBAC with least privilege
- Audit logging of all data access
- PII hashing in logs
- Quarterly access reviews

**Residual Risk:** MEDIUM - Admin access needed for operations

---

#### 5. DDoS Attack

**Attack:** Flood API with requests

**Impact:** Service unavailable

**Mitigation:**

- Azure Front Door WAF
- Rate limiting (API Management + application)
- Circuit breakers prevent cascade
- Autoscaling (horizontal pod autoscaler)

**Residual Risk:** MEDIUM - Large-scale DDoS may impact

## Security Controls

### Preventive Controls

- [x] JWT validation on all endpoints
- [x] Input validation with Jakarta Validation
- [x] SQL injection prevention (JPA)
- [x] TLS 1.2+ enforcement
- [x] Secrets in Key Vault (no hardcoded)
- [x] Rate limiting
- [x] RBAC enforcement
- [x] Event signature validation

### Detective Controls

- [x] Audit logging of all mutations
- [x] Security event alerts (failed auth, signature mismatch)
- [x] Anomaly detection metrics
- [x] Quarterly access reviews
- [x] Dependency vulnerability scanning (OWASP)

### Corrective Controls

- [x] Incident response playbook
- [x] Token revocation capability
- [x] Secret emergency rotation procedure
- [x] Database PITR (point-in-time recovery)
- [x] Circuit breakers for cascading failures

## Compliance

### GDPR

**Right to Access:**

- GET /api/v1/orders?customerId={id} returns all orders
- Timeline provides complete history

**Right to Erasure:**

- Anonymization procedure (see Data Protection)
- Retain anonymized aggregates for analytics

**Right to Portability:**

- JSON export of customer orders via API

**Privacy by Design:**

- PII masking in logs
- Encryption at rest and in transit
- Minimal data collection

### PCI DSS (Payment Card Data)

**Scope:**

- Service does NOT store card numbers or CVV
- Only stores payment intent IDs from payment service
- Payment details handled by PCI-compliant Payment Service

**Compliance:**

- Network segmentation
- Audit logging
- Access controls
- Encryption

## Security Testing

### 1. Static Analysis (SAST)

**Tools:**

- SpotBugs with FindSecBugs plugin
- OWASP Dependency Check
- Checkstyle security rules

**CI Integration:**

```yaml
- name: OWASP Dependency Check
  run: ./mvnw org.owasp:dependency-check-maven:check
  
- name: SpotBugs
  run: ./mvnw spotbugs:check
```

**Thresholds:**

- CVSS ≥ 7.0 fails build
- Critical/blocker findings fail build

### 2. Dynamic Analysis (DAST)

**Tools:**

- OWASP ZAP (Zed Attack Proxy)
- Burp Suite Professional

**Scans:**

- SQL injection
- XSS
- CSRF
- Insecure authentication
- Sensitive data exposure

**Schedule:**

- Weekly automated scans in staging
- Penetration test before production release

### 3. Penetration Testing

**Scope:**

- API endpoints
- Authentication/authorization
- Event handling
- Admin endpoints

**Frequency:**

- Annual comprehensive test
- After major changes

**Findings:**

- Critical: Fix within 48 hours
- High: Fix within 1 week
- Medium: Fix within 30 days
- Low: Backlog with owner

## Security Checklist (Production Release)

### Pre-Release

- [ ] All CVSS ≥ 7.0 vulnerabilities remediated
- [ ] Penetration test completed, findings addressed
- [ ] Security review sign-off
- [ ] Secrets audit (no hardcoded secrets)
- [ ] TLS configuration verified (1.2+ only)
- [ ] RBAC permissions reviewed
- [ ] Audit logging tested
- [ ] PII masking verified in logs
- [ ] Rate limiting configured
- [ ] WAF rules deployed

### Post-Release

- [ ] Security monitoring alerts configured
- [ ] Incident response plan tested
- [ ] Secret rotation schedule documented
- [ ] Quarterly access review scheduled
- [ ] Vulnerability scanning automated
- [ ] Security training completed

## Incident Response

### Security Incident Types

**SEV-CRITICAL:**

- Data breach (PII exposure)
- Compromised signing keys
- SQL injection exploit

**SEV-HIGH:**

- Authentication bypass
- Unauthorized data access
- DDoS attack

**SEV-MEDIUM:**

- Failed authentication patterns
- Event signature mismatches
- Vulnerability disclosure

### Response Procedure

1. **Detection**: Alert fires or incident reported
2. **Containment**:
   - Revoke compromised tokens/keys
   - Block malicious IPs
   - Scale down if DDoS
3. **Investigation**:
   - Review audit logs
   - Check access patterns
   - Identify root cause
4. **Remediation**:
   - Patch vulnerability
   - Rotate compromised secrets
   - Notify affected users if PII breach
5. **Recovery**:
   - Restore from backup if needed
   - Verify integrity
   - Resume normal operations
6. **Post-Incident**:
   - Root cause analysis
   - Update security controls
   - Document lessons learned

### Notification Requirements

**Data Breach (GDPR):**

- Notify DPA within 72 hours
- Notify affected individuals without undue delay
- Document breach details

**PCI DSS:**

- Notify payment brands
- Notify acquiring bank
- Forensic investigation

## Security Exceptions

**File**: `SECURITY_EXCEPTIONS.md`

| Exception | Risk | Justification | Mitigation | Expiry | Owner |
|-----------|------|---------------|------------|--------|-------|
| Example: Allow HTTP for health checks | LOW | Kubernetes liveness probes | Restrict to internal network | 2026-01-01 | Platform Team |

**Review:**

- Quarterly review of all exceptions
- Auto-reminder 7 days before expiry
- Re-justify or remediate

## References

- [OWASP Top 10](https://owasp.org/www-project-top-ten/)
- [OWASP API Security](https://owasp.org/www-project-api-security/)
- [Azure Security Baseline](https://docs.microsoft.com/en-us/security/benchmark/azure/)
- [PCI DSS](https://www.pcisecuritystandards.org/)
- [GDPR](https://gdpr.eu/)

---

Last Updated: 2025-10-16
