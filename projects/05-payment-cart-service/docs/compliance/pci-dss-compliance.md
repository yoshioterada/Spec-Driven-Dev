# PCI-DSS Compliance Documentation

## Payment Cart Service

### Document Control

| Attribute | Value |
|-----------|-------|
| Version | 1.0 |
| Date | 2025-10-16 |
| Owner | Security Team |
| Reviewer | Compliance Officer |
| Next Review | 2026-04-16 |

---

## Executive Summary

The Payment Cart Service is designed to minimize PCI-DSS scope by:

1. **Never storing raw payment card data** - Only tokenized payment references
2. **Segregating payment processing** - External PCI-compliant payment gateway
3. **Implementing defense-in-depth** - Multiple layers of security controls
4. **Maintaining audit trails** - Comprehensive logging and monitoring

**PCI-DSS Scope**: This service is **OUT OF SCOPE** for full PCI-DSS SAQ D merchant requirements. The service qualifies for **SAQ A-EP** (E-commerce with Payment Page Hosted by Third Party) as it:

- Does not receive, process, or store cardholder data
- Uses tokenized payment references from PCI-compliant payment gateway
- Redirects customers to payment gateway for card data entry

---

## 1. Cardholder Data Handling

### 1.1 What We DO Store

✅ **Permitted Data** (No PCI restrictions):

- Payment gateway transaction IDs
- Payment authorization codes
- Tokenized payment references
- Payment method types (e.g., "credit_card", "gift_card")
- Last 4 digits of gift card numbers (with masking)
- Payment status and timestamps
- Cart total amounts

### 1.2 What We DO NOT Store

❌ **Prohibited Data** (PCI Requirement 3.2):

- Primary Account Number (PAN) - full credit card number
- Card Verification Value/Code (CVV/CVC)
- PIN data
- Magnetic stripe data
- Chip data

### 1.3 Data Storage Locations

**Database Tables**:

```sql

-- payment_allocation table

CREATE TABLE payment_allocation (
    id VARCHAR(36) PRIMARY KEY,
    cart_id VARCHAR(36) NOT NULL,
    payment_method VARCHAR(20) NOT NULL,  -- Type only, no PAN
    amount DECIMAL(12,2) NOT NULL,
    payment_token VARCHAR(255),            -- Gateway token, not PAN
    authorization_code VARCHAR(50),        -- Gateway auth code
    transaction_id VARCHAR(100),           -- Gateway transaction ID
    masked_number VARCHAR(20),             -- e.g., "****1234" for gift cards
    status VARCHAR(20) NOT NULL,
    authorized_at TIMESTAMP,
    created_at TIMESTAMP NOT NULL
);

```text

**Example Data**:

```json
{
  "paymentMethod": "CREDIT_CARD",
  "paymentToken": "tok_1NpJX72eZvKYlo2C8qYqYqYq",  // Stripe token
  "authorizationCode": "AUTH_123456",
  "transactionId": "pi_3NpJX82eZvKYlo2C1234abcd",
  "maskedNumber": null,  // No card number stored
  "amount": 199.99
}

```text

---

## 2. PCI-DSS Requirements Compliance

### Requirement 1: Install and maintain a firewall configuration

**Controls**:

- Network isolation via Kubernetes namespaces
- Service-to-service communication over TLS 1.3
- Ingress controller with WAF rules
- No direct internet access from pods

**Evidence**:

```yaml

# Network Policy

apiVersion: networking.k8s.io/v1
kind: NetworkPolicy
metadata:
  name: payment-cart-network-policy
spec:
  podSelector:
    matchLabels:
      app: payment-cart-service
  policyTypes:

  - Ingress
  - Egress
  ingress:

  - from:
    - namespaceSelector:
        matchLabels:
          name: api-gateway
  egress:

  - to:
    - namespaceSelector:
        matchLabels:
          name: payment-gateway  # PCI-compliant gateway only

```text

### Requirement 2: Do not use vendor-supplied defaults

**Controls**:

- All default passwords changed
- Kubernetes secrets for all credentials
- Azure Key Vault for sensitive configuration
- No hardcoded credentials in code or config

**Evidence**:

- Security scan results showing no default credentials
- Code review checklist item for credential management
- Automated secret scanning in CI/CD pipeline

### Requirement 3: Protect stored cardholder data

**Status**: ✅ **COMPLIANT** - We do not store cardholder data

**Controls**:

- Tokenization via payment gateway
- No PANappendix in database schema
- Database encryption at rest (Azure PostgreSQL TDE)
- Access controls on payment-related data

**Validation**:

```bash

# Database schema review - no PAN fields

psql payment_cart <<EOF
\d payment_allocation
\d cart_payment
SELECT column_name, data_type 
FROM information_schema.columns 
WHERE table_schema = 'public' 
  AND column_name ILIKE '%card%' OR column_name ILIKE '%pan%';
EOF

```text

### Requirement 4: Encrypt transmission of cardholder data

**Status**: ✅ **COMPLIANT** - All external communications over TLS 1.3

**Controls**:

- TLS 1.3 for all external API calls
- Payment gateway communication over HTTPS
- Certificate management via Azure Key Vault
- No SSLv2/v3, TLS 1.0/1.1 allowed

**Evidence**:

```yaml

# TLS Configuration

server:
  ssl:
    enabled: true
    protocol: TLS
    enabled-protocols: TLSv1.3
    ciphers:

      - TLS_AES_256_GCM_SHA384
      - TLS_AES_128_GCM_SHA256

```text

### Requirement 5 & 6: Protect against malware and secure systems

**Controls**:

- Container image scanning (Trivy, Snyk)
- Dependency vulnerability scanning (OWASP Dependency-Check)
- SAST scanning (SonarQube)
- Regular security updates
- Immutable infrastructure

**Evidence**:

- CI/CD pipeline includes security gates
- No HIGH/CRITICAL vulnerabilities in production
- Automated patching schedule

### Requirement 7 & 8: Restrict access and identify users

**Controls**:

- RBAC for all admin operations
- Azure AD authentication required
- Admin actions require X-Admin-User header
- Audit logging for all privileged operations
- No shared credentials

**Evidence**:

```java
// Admin endpoint security
@PostMapping("/admin/carts/{cartId}/recover")
public ResponseEntity<CartDetailDto> recoverCart(
    @PathVariable String cartId,
    @RequestHeader("X-Admin-User") String adminUser,
    @RequestHeader("X-Admin-Reason") String reason
) {
    auditLog.info("Cart recovery initiated by {}, reason: {}", adminUser, reason);
    // ... recovery logic
}

```text

### Requirement 9: Restrict physical access

**Status**: N/A - Cloud-native application, Azure responsible for physical security

**Controls**:

- Azure datacenter physical security (SOC 2, ISO 27001)
- No on-premises components
- Managed database service (Azure PostgreSQL)

### Requirement 10: Track and monitor access

**Controls**:

- Structured JSON logging with correlation IDs
- Audit trail for all cart and payment operations
- Azure Monitor log aggregation
- 90-day log retention
- Tamper-evident logs (write-once storage)

**Logged Events**:

- Cart creation, modification, checkout
- Payment authorization attempts
- Admin actions (recovery, saga restart)
- Authentication events
- Configuration changes

**Example Log Entry**:

```json
{
  "timestamp": "2025-10-16T12:00:00.000Z",
  "level": "INFO",
  "logger": "com.skishop.platform.cart.service.CartService",
  "message": "Cart checked out",
  "cartId": "01HQR8...",
  "userId": "hashed-user-id",
  "correlationId": "abc-123",
  "traceId": "xyz-789",
  "amount": 199.99,
  "paymentMethod": "CREDIT_CARD"
}

```text

### Requirement 11: Test security systems

**Controls**:

- Quarterly penetration testing
- Annual external vulnerability scan
- Continuous SAST/DAST scanning
- Chaos engineering tests

**Schedule**:

| Test Type | Frequency | Last Completed | Next Scheduled |
|-----------|-----------|----------------|----------------|
| Penetration Test | Quarterly | 2025-10-01 | 2026-01-01 |
| Vulnerability Scan | Annual | 2025-09-15 | 2026-09-15 |
| SAST | Per Commit | Continuous | Continuous |
| DAST | Weekly | 2025-10-14 | 2025-10-21 |

### Requirement 12: Maintain security policy

**Controls**:

- Information security policy published
- Security awareness training required
- Incident response plan documented
- Annual policy review

**Documents**:

- [Security Policy](./security-policy.md)
- [Incident Response Plan](../runbooks/incident-response.md)
- [Disaster Recovery](../runbooks/disaster-recovery.md)

---

## 3. Token Security

### 3.1 Payment Gateway Integration

**Gateway**: Stripe (PCI-DSS Level 1 Service Provider)

**Token Flow**:

```text
Customer → Frontend → Stripe Checkout (PCI Scope)
                          ↓
                    Payment Token Created
                          ↓
Frontend → Payment Cart Service (Token Only, OUT OF PCI SCOPE)
                          ↓
                    Store Token + Transaction ID

```text

**Token Example**:

- Stripe: `tok_1NpJX72eZvKYlo2C8qYqYqYq`
- Transaction ID: `pi_3NpJX82eZvKYlo2C1234abcd`

### 3.2 Gift Card Masking

**Requirement**: PCI-DSS 3.3 - Mask PAN when displayed

**Implementation**:

```java
public static String maskGiftCardNumber(String cardNumber) {
    if (cardNumber == null || cardNumber.length() < 4) {
        return "****";
    }
    String last4 = cardNumber.substring(cardNumber.length() - 4);
    return "****" + last4;
}

```text

**Storage**:

```sql

-- Only masked version stored

INSERT INTO payment_allocation (masked_number) 
VALUES ('****1234');  -- Never store full number

```text

---

## 4. Segregation of Duties

| Role | Access | Restrictions |
|------|--------|--------------|
| Developer | Read code, deploy to dev/test | No production DB access, no production secrets |
| DevOps | Deploy to production | Read-only DB access, emergency break-glass only |
| DBA | Database admin | No application code access |
| Security | Audit logs, security tools | No operational access |
| Support | Read-only cart/checkout data | No payment token access, no DB access |

---

## 5. Compensating Controls

None required - all PCI-DSS requirements met through standard controls.

---

## 6. Residual Risks

| Risk | Mitigation | Acceptance | Review Date |
|------|------------|------------|-------------|
| Payment gateway outage | Circuit breaker, fallback mode | Accepted - gateway SLA 99.99% | 2026-04-16 |
| Token replay attack | Token used once, tracked in DB | Accepted - gateway prevents duplicate use | 2026-04-16 |

---

## 7. Evidence Collection

**Automated Evidence**:

- Daily database schema exports (no PAN fields)
- Weekly dependency scan reports
- Monthly penetration test reports
- Continuous audit log samples

**Storage**: Azure Blob Storage (immutable, 7-year retention)

**Retrieval**:

```bash

# Download evidence package

az storage blob download \

  --account-name compliance-evidence \
  --container-name pci-dss \
  --name payment-cart-service/2025-Q4/evidence.zip

```text

---

## 8. Attestation

**QSA Statement**: (Pending external assessment)

**Internal Assessment**:

- Service Owner: [Signature Pending]
- Security Lead: [Signature Pending]
- Compliance Officer: [Signature Pending]

**Assessment Date**: 2025-10-16  
**Next Assessment**: 2026-04-16 (6 months)

---

## 9. Change Control

**Process**: Any change affecting PCI scope requires:
1. Security impact assessment
2. Compliance review
3. QSA notification (if applicable)
4. Evidence update

**Recent Changes**: None - initial implementation

---

## 10. References

- [PCI-DSS v4.0 Requirements](https://www.pcisecuritystandards.org/)
- [Azure PCI-DSS Blueprint](https://docs.microsoft.com/en-us/azure/compliance/)
- [Stripe PCI Compliance](https://stripe.com/docs/security/pci-compliance)
- [Payment Cart Service Specification](../../design-docs/05-Payment-Cart-Service.md)

---

## Appendix A: SAQ A-EP Justification

**Why SAQ A-EP applies**:

1. ✅ All payment page functions are hosted by Stripe (third-party PCI-compliant provider)
2. ✅ Payment Cart Service does not receive cardholder data
3. ✅ Each element of payment page is sourced from Stripe's domain
4. ✅ Merchant (Ski Shop) does not have ability to capture or store cardholder data

**Exclusions from full SAQ D**:

- Requirements 3.1, 3.2, 3.3, 3.4 (cardholder data protection) - N/A, no CHD stored
- Requirements 8.2.3, 8.2.4, 8.2.5 (password complexity) - Covered by Azure AD
- Requirement 9 (physical security) - Azure responsibility

**Remaining Requirements**: Primarily focused on network security, access control, logging, and incident response - all implemented.

---

**Document Classification**: CONFIDENTIAL  
**Distribution**: Security Team, Compliance, Auditors Only
