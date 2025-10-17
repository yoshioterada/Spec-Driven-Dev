# Runbook: Fraud Spike Detection

## Symptoms

- `coupon.fraud.flagged.total` metric spiking
- Unusual validation request patterns
- Rate limit violations from specific IPs or customers
- Multiple coupon redemption attempts with similar patterns

## Diagnosis Steps

### 1. Check Fraud Metrics

```bash

# View fraud flags by reason

curl http://localhost:8087/actuator/prometheus | grep coupon_fraud_flagged

```text

### 2. Identify Problem Sources

```sql

-- Check recent redemptions by customer

SELECT customer_id, COUNT(*), SUM(discount_value)
FROM coupon_redemption
WHERE redeemed_at > NOW() - INTERVAL '1 hour'
GROUP BY customer_id
HAVING COUNT(*) > 5
ORDER BY COUNT(*) DESC;

```text

### 3. Review Rate Limit Violations

```bash

# Check Redis for rate limit keys

redis-cli --scan --pattern "ratelimit:*" | head -20

```text

### 4. Analyze Access Patterns

```bash
kubectl logs -l app=coupon-service --tail=500 | grep "Rate limit exceeded"

```text

## Common Fraud Patterns

### 1. Coupon Code Enumeration Attack

**Pattern**: Sequential validation attempts with varying codes  
**Detection**: High `coupon.validation.failure.total{reason="coupon_not_found"}`  
**Response**:

1. Identify attacking IP addresses from logs
2. Add IP to block list via API Gateway
3. Temporarily increase rate limits strictness

```bash

# Reduce customer rate limit temporarily

# Update: rateLimitService.checkCustomerRateLimit(customerId, 20, Duration.ofMinutes(1))

```text

### 2. Credential Stuffing

**Pattern**: Multiple failed validations from same source  
**Detection**: High failure rate with valid-looking codes  
**Response**:

1. Enable CAPTCHA for validation endpoints
2. Force password reset for compromised accounts
3. Review authentication logs

### 3. Budget Exploitation

**Pattern**: Rapid parallel redemption attempts to deplete campaign budget  
**Detection**: `campaign.budget.exceeded.total` spikes  
**Response**:

1. Verify optimistic locking is working
2. Review concurrent redemption logs
3. Add per-customer redemption limits if needed

### 4. Bulk Account Creation

**Pattern**: New accounts immediately redeeming high-value coupons  
**Detection**: Correlation between account age and coupon usage  
**Response**:

1. Coordinate with Identity service team
2. Implement account age requirement for high-value coupons
3. Review sign-up patterns

## Immediate Actions

### Block Suspicious IP

```bash

# Via API Gateway (example)

az network application-gateway waf-policy custom-rule create \

  --policy-name ski-shop-waf \
  --name block-fraud-ip \
  --priority 100 \
  --rule-type MatchRule \
  --action Block \
  --match-conditions "RemoteAddr IPMatch 192.0.2.1"

```text

### Temporarily Disable Campaign

```sql
UPDATE campaign 
SET status = 'PAUSED' 
WHERE id = '<suspicious-campaign-id>';

```text

### Force Rate Limit Reset

```bash
curl -X POST http://localhost:8087/admin/v1/coupons/rebuild-cache \

  -H "X-Admin-Reason: Clearing rate limits after fraud incident"

```text

## Investigation

### Collect Evidence

1. Extract relevant logs: `kubectl logs -l app=coupon-service --since=1h > fraud-incident.log`
2. Query affected coupons:

```sql
SELECT c.id, c.code_hash, cr.customer_id, cr.redeemed_at
FROM coupon c
JOIN coupon_redemption cr ON c.id = cr.coupon_id
WHERE cr.redeemed_at > NOW() - INTERVAL '1 hour'
  AND cr.status = 'CONFIRMED';

```text

1. Document timeline in incident report

### Revoke Fraudulent Coupons

```bash

for coupon_id in $(cat fraudulent-coupons.txt); do
  curl -X POST "http://localhost:8087/api/v1/coupons/$coupon_id/revoke" \

    -H "Authorization: Bearer $ADMIN_TOKEN" \
    -d '{"reason": "Fraudulent activity detected - Incident #12345"}'

done

```text

## Escalation

- **Severity**: SEV1 (if financial impact > $10K) or SEV2
- **Escalate to**: Security Team + Fraud Prevention Team
- **Slack channel**: #security-incidents
- **Required**: Incident report within 24 hours

## Prevention

- Implement behavioral analytics (future enhancement)
- Regular fraud pattern review meetings
- Automated anomaly detection on redemption patterns
- Coordinate with external fraud intelligence feeds
- Regular security awareness training for campaign managers

## Post-Incident

- Update fraud detection rules based on learnings
- Review and adjust rate limits
- Document new attack patterns
- Share intelligence with industry partners (if applicable)
