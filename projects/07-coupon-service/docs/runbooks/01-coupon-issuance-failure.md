# Runbook: Coupon Issuance Failure

## Symptoms

- High rate of 500 errors on `POST /api/v1/coupons`
- Metrics show `coupon.issuance.latency` p95 > 3s
- Campaign activation but no coupons issued

## Diagnosis Steps

### 1. Check Application Health

```bash
curl http://localhost:8087/admin/v1/coupons/health

```text

Expected: `200 OK` with pending event count

### 2. Review Recent Logs

```bash

# Filter for issuance errors

kubectl logs -l app=coupon-service --tail=100 | grep "Issuing coupon"

```text

### 3. Check Database Connectivity

```bash

# Verify PostgreSQL connection pool

kubectl exec -it <pod> -- curl localhost:8087/actuator/health/db

```text

### 4. Inspect Metrics

- `coupon.issued.total` - Should be incrementing
- `coupon.validation.failure.total{reason="*"}` - Check failure reasons
- `campaign.budget.exceeded.total` - Budget exhaustion?

## Common Causes & Resolutions

### Campaign Not Active

**Cause**: Campaign status is DRAFT or EXPIRED  
**Resolution**:

```bash

# Check campaign status

curl http://localhost:8087/api/v1/campaigns/{campaignId}

# Activate if needed (admin only)

```text

### Database Connection Pool Exhausted

**Cause**: HikariCP pool saturated  
**Resolution**:

1. Check `hikaricp.connections.active` metric
2. Increase pool size if needed: `spring.datasource.hikari.maximum-pool-size`
3. Restart affected pods

### Budget Exceeded

**Cause**: Campaign budget fully consumed  
**Resolution**:

1. Verify with: `SELECT remaining_budget FROM campaign WHERE id = ?`
2. Increase budget or create new campaign
3. Monitor `campaign.budget.exceeded.total` metric

### Code Generation Collision

**Cause**: Rare ULID collision  
**Resolution**: Automatic retry should handle; if persists, check random number generator entropy

## Escalation

- **Severity**: SEV2 (impacts new customer acquisition)
- **Escalate to**: Platform Team Lead
- **Slack channel**: #platform-incidents
- **On-call**: PagerDuty "Coupon Service" rotation

## Prevention

- Set alerts on `coupon.issuance.latency` p95 > 2s for 5 minutes
- Monitor campaign budget depletion rates
- Regular connection pool tuning based on load patterns
