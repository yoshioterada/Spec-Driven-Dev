# Support Service Security Documentation

## Overview

This document outlines the security measures, controls, and best practices implemented in the Support Service.

## Authentication & Authorization

### JWT Token Validation

**Implementation**: RS256 signature validation with JWKS endpoint

**Validation Steps**:

1. Token signature verified using public key from JWKS
2. Issuer (`iss`) claim validated against trusted issuers
3. Audience (`aud`) claim validated
4. Expiration (`exp`) claim checked
5. Not-before (`nbf`) claim checked (if present)

**Token Structure**:

```json
{
  "sub": "user-id",
  "iss": "https://login.microsoftonline.com/tenant-id",
  "aud": "api://support-service",
  "exp": 1704067200,
  "roles": ["customer", "staff"],
  "scope": "support.read support.write"
}
```

### Role-Based Access Control (RBAC)

**Roles**:

- `customer`: Can create and view own cases
- `staff`: Can view and update all cases
- `admin`: Full access including case deletion
- `support`: Can view cases and add notes

**Role Mapping**:

| Endpoint | customer | staff | admin | support |
|----------|----------|-------|-------|---------|
| POST /api/v1/support/cases | ✓ | ✓ | ✓ | ✓ |
| GET /api/v1/support/cases/{id} | Own only | ✓ | ✓ | ✓ |
| GET /api/v1/support/cases | Own only | ✓ | ✓ | ✓ |
| POST /api/v1/support/cases/{id}/notes | Own only | ✓ | ✓ | ✓ |
| POST /api/v1/support/cases/{id}:assign | ✗ | ✓ | ✓ | ✓ |
| POST /api/v1/support/cases/{id}:escalate | ✗ | ✓ | ✓ | ✓ |
| POST /api/v1/support/cases/{id}:close | ✗ | ✓ | ✓ | ✓ |
| DELETE /api/v1/support/cases/{id} | ✗ | ✗ | ✓ | ✗ |

## Data Protection

### PII Masking

**Implementation**: All PII is hashed or masked in logs and metrics

**Masked Fields**:

- User identifiers (hashed with salt)
- Email addresses
- Phone numbers
- Addresses
- Payment information

**Example Log Entry**:

```json
{
  "timestamp": "2024-01-15T10:30:00Z",
  "level": "INFO",
  "message": "Case created",
  "caseId": "01HK7XXXXXXXXXXXXXXXXXXX",
  "userHash": "a1b2c3d4e5f6...",
  "category": "delivery-exception"
}
```

### Encryption

**At Rest**:

- Database: Transparent Data Encryption (TDE) enabled
- Redis: Encryption at rest enabled
- Blob Storage: Server-side encryption (SSE) with customer-managed keys

**In Transit**:

- TLS 1.3 for all external communication
- TLS 1.2 minimum for internal communication
- Certificate rotation every 90 days

### Data Retention

**Support Cases**: 7 years (compliance requirement)
**Audit Logs**: 7 years (compliance requirement)
**Application Logs**: 90 days
**Metrics**: 90 days

**Deletion Process**:

1. Logical delete (soft delete) with timestamp
2. Scheduled job anonymizes PII after 30 days
3. Physical deletion after retention period
4. Search index updated to remove references

## Secrets Management

### Azure Key Vault Integration

**Stored Secrets**:

- Database connection strings
- Redis connection strings
- Service Bus connection strings
- Signing keys for event validation
- Encryption keys for sensitive data
- Azure OpenAI API keys

**Access Control**:

- Managed Identity for pod authentication
- Key Vault access policies restrict to specific identities
- Secrets rotated every 180 days
- Emergency rotation procedure available (<4 hours)

**Secret Rotation Schedule**:

| Secret Type | Rotation Frequency | Last Rotated | Next Rotation |
|-------------|-------------------|--------------|---------------|
| Database Password | 180 days | TBD | TBD |
| Redis Password | 180 days | TBD | TBD |
| Signing Keys | 180 days | TBD | TBD |
| Encryption Keys | 365 days | TBD | TBD |

### Emergency Secret Rotation

**Scenario**: Secret compromised or suspected breach

**Procedure**:

1. Generate new secret
2. Add new secret to Key Vault (don't remove old yet)
3. Deploy application update to use new secret
4. Verify application works with new secret
5. Remove old secret from Key Vault
6. Document incident and review access logs

**Expected Duration**: < 4 hours

## Event Security

### Event Signing

**Purpose**: Ensure event integrity and authenticity

**Implementation**:

- Events signed with HMAC-SHA256
- Signature included in `X-Event-Signature` header
- Key ID included in `X-Event-Key-Id` header for rotation

**Event Envelope**:

```json
{
  "id": "01HK7...",
  "type": "Support.Case.Opened",
  "occurredAt": "2024-01-15T10:30:00Z",
  "producer": "support-service",
  "schemaVersion": "1.0",
  "correlationId": "abc123...",
  "traceId": "def456...",
  "payload": {...}
}
```

**Signature Verification**:

1. Retrieve signing key using `X-Event-Key-Id`
2. Calculate HMAC-SHA256 of event payload
3. Compare with `X-Event-Signature`
4. Reject event if signature doesn't match

### Event Content Filtering

**PII Redaction**: User identifiers hashed, sensitive fields removed before publishing

**Example**:

```json
// Before redaction
{
  "userId": "user@example.com",
  "email": "user@example.com",
  "phone": "+1-555-0100"
}

// After redaction
{
  "userHash": "a1b2c3d4e5f6..."
}
```

## API Security

### Rate Limiting

**Implementation**: Rate limiter per IP address and per user

**Limits**:

- Anonymous requests: 100 requests/minute
- Authenticated requests: 1000 requests/minute
- AI endpoints: 20 requests/minute per user
- Admin endpoints: 100 requests/minute

**Response**: HTTP 429 Too Many Requests with `Retry-After` header

### Input Validation

**Validation Rules**:

- Request size limited to 10MB
- Attachment size limited to 25MB
- String fields have max length limits
- Enum fields validated against allowed values
- SQL injection prevention through parameterized queries
- XSS prevention through output encoding

**Example Validation**:

```java
@NotBlank(message = "userHash is required")
@Size(max = 255)
String userHash;

@NotBlank(message = "category is required")
@Size(max = 100)
String category;

@NotNull(message = "severity is required")
Severity severity;
```

### CORS Configuration

**Allowed Origins**: Configured per environment

- Production: `https://support.skishop.com`
- Staging: `https://staging.skishop.com`
- Development: `http://localhost:3000`

**Allowed Methods**: GET, POST, PATCH, DELETE
**Allowed Headers**: Authorization, Content-Type, X-Request-ID
**Credentials**: Allowed
**Max Age**: 3600 seconds

## Vulnerability Management

### Dependency Scanning

**Tools**:

- OWASP Dependency Check (Maven plugin)
- Trivy (container scanning)
- GitHub Dependabot

**Schedule**: Daily scans in CI/CD pipeline

**SLA**:

- Critical (CVSS >= 9.0): Patch within 24 hours
- High (CVSS 7.0-8.9): Patch within 72 hours
- Medium (CVSS 4.0-6.9): Patch within 30 days
- Low (CVSS < 4.0): Address in next release

**Exception Process**:

1. Document in `SECURITY_EXCEPTIONS.md`
2. Include CVE ID, rationale, compensating controls
3. Set expiry date for review
4. Obtain security team approval

### Penetration Testing

**Frequency**: Annually + after major changes

**Scope**:

- API endpoints
- Authentication/authorization
- Data access controls
- AI prompt injection
- Event signature validation

**Last Test**: TBD
**Next Test**: TBD

## Incident Response

### Security Incident Classification

**P1 - Critical**:

- Active data breach
- Compromised credentials
- Service completely unavailable

**P2 - High**:

- Suspected data breach
- Authentication bypass
- Major vulnerability discovered

**P3 - Medium**:

- Minor vulnerability
- Suspicious activity detected
- Compliance issue

### Incident Response Procedure

1. **Detection** (0-15 minutes):
   - Alert triggered or suspicious activity reported
   - Security team notified
   - Initial assessment

2. **Containment** (15-60 minutes):
   - Isolate affected systems
   - Revoke compromised credentials
   - Enable additional logging
   - Preserve evidence

3. **Investigation** (1-4 hours):
   - Analyze logs and traces
   - Identify root cause
   - Assess impact and scope
   - Document findings

4. **Remediation** (4-24 hours):
   - Apply patches or fixes
   - Rotate secrets if needed
   - Restore from backups if necessary
   - Verify systems secure

5. **Recovery** (24-48 hours):
   - Return to normal operations
   - Monitor for recurrence
   - Update security controls

6. **Post-Incident** (Within 1 week):
   - Write incident report
   - Conduct postmortem
   - Implement preventive measures
   - Update documentation

### Communication Protocol

**Internal**:

- #security-incidents (Slack)
- <security-team@skishop.com>
- Weekly security review meeting

**External** (if customer data affected):

- Notify affected customers within 72 hours
- Report to regulatory authorities if required
- Public disclosure if significant breach

## Compliance

### Standards & Frameworks

**Implemented**:

- OWASP Top 10 protection
- CIS Benchmarks for containers
- NIST Cybersecurity Framework

**In Progress**:

- SOC 2 Type II
- ISO 27001

### Data Privacy

**GDPR Compliance**:

- Right to access: Users can request case data via support
- Right to erasure: Logical delete + anonymization after 30 days
- Right to portability: Export functionality available
- Data processing agreement with Azure

**Privacy Controls**:

- Data minimization: Only collect necessary data
- Purpose limitation: Data used only for support
- Storage limitation: 7-year retention policy
- Confidentiality: Encryption at rest and in transit

### Audit Logging

**Audit Events**:

- All case state changes
- Note additions
- Case assignments
- Access to sensitive data
- Configuration changes
- Failed authentication attempts

**Audit Log Format**:

```json
{
  "timestamp": "2024-01-15T10:30:00Z",
  "eventType": "CASE_CREATED",
  "actor": "user-hash-123",
  "resource": "support-case",
  "resourceId": "01HK7...",
  "action": "CREATE",
  "result": "SUCCESS",
  "beforeStateHash": null,
  "afterStateHash": "abc123...",
  "ip": "10.0.1.5",
  "traceId": "def456..."
}
```

**Audit Log Retention**: 7 years (compliance requirement)
**Audit Log Protection**: Write-only, immutable, encrypted

## Security Testing

### Automated Testing

**Tests Included**:

- Authentication bypass attempts
- Authorization checks for all endpoints
- SQL injection attempts
- XSS attempts
- CSRF protection
- Rate limiting enforcement
- Input validation

**Execution**: Every commit in CI/CD pipeline

### Manual Testing

**Activities**:

- Code review with security focus
- Threat modeling sessions
- Penetration testing (annual)
- Security architecture review

## Security Contacts

**Security Team**: <security@skishop.com>
**CISO**: <ciso@skishop.com>
**On-Call Security**: PagerDuty @security-oncall

**Report Security Issue**: <security-report@skishop.com>
**PGP Key**: Available at <https://skishop.com/security/pgp>

## Security Training

**Required Training**:

- Secure coding practices (annual)
- OWASP Top 10 (annual)
- Data privacy awareness (annual)
- Incident response procedures (annual)

**Engineering Team**: Completed TBD
**Operations Team**: Completed TBD
