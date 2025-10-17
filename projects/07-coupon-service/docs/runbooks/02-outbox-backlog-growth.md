# Runbook: Outbox Event Backlog Growth

## Symptoms

- `coupon.outbox.backlog.count` gauge increasing
- Events not being delivered to downstream services
- Metrics show outbox events stuck in PENDING status

## Diagnosis Steps

### 1. Check Outbox Status

```sql
SELECT status, COUNT(*) 
FROM outbox_event 
GROUP BY status;

```text

### 2. Check Failed Events

```sql
SELECT id, event_type, retry_count, error_message, created_at
FROM outbox_event 
WHERE status = 'FAILED'
ORDER BY created_at DESC
LIMIT 20;

```text

### 3. Verify Service Bus Connectivity

```bash

# Check if Service Bus is reachable

kubectl logs -l app=coupon-service --tail=50 | grep "Publishing event"

```text

### 4. Review Dispatcher Logs

```bash
kubectl logs -l app=coupon-service --tail=100 | grep "OutboxEventDispatcher"

```text

## Common Causes & Resolutions

### Service Bus Connection Failure

**Cause**: Azure Service Bus connectivity issues  
**Resolution**:

1. Verify network connectivity to Service Bus
2. Check Service Bus namespace status in Azure Portal
3. Verify connection string in Key Vault
4. Circuit breaker may be open - wait for recovery

### Event Payload Too Large

**Cause**: Event exceeds Service Bus message size limit (256KB)  
**Resolution**:

1. Identify large events: `SELECT id, LENGTH(payload) FROM outbox_event WHERE status = 'FAILED'`
2. Review event schema - may need to reference data instead of embedding
3. Update event producers to use references for large data

### Retry Exhaustion

**Cause**: Events failed after 5 retry attempts  
**Resolution**:

1. Review `error_message` in failed events
2. Fix root cause (schema mismatch, permission issue, etc.)
3. Replay failed events:

```bash
curl -X POST http://localhost:8087/admin/v1/coupons/replay-outbox \

  -H "X-Admin-Reason: Replaying after Service Bus recovery"

```text

### Dispatcher Not Running

**Cause**: Scheduled task disabled or pod crash-looping  
**Resolution**:

1. Check pod status: `kubectl get pods -l app=coupon-service`
2. Verify scheduler is enabled: `spring.task.scheduling.enabled=true`
3. Check for thread exhaustion in metrics

## Emergency Actions

### Immediate Backlog Reduction

```bash

# Increase batch size temporarily (requires restart)

# Set environment variable: OUTBOX_BATCH_SIZE=50

kubectl set env deployment/coupon-service OUTBOX_BATCH_SIZE=50

```text

### Manual Event Replay (Admin Only)

```bash
curl -X POST http://localhost:8087/admin/v1/coupons/replay-outbox \

  -H "X-Admin-Reason: Manual replay during incident #12345" \
  -H "Authorization: Bearer $ADMIN_TOKEN"

```text

## Escalation

- **Severity**: SEV2 (downstream services not receiving updates)
- **Escalate to**: Integration Team + Service Bus SME
- **Slack channel**: #platform-incidents
- **Impact**: Cart service won't reflect coupon redemptions, Point service won't process bonuses

## Prevention

- Alert when `coupon.outbox.backlog.count` > 100 for 10 minutes
- Monitor Service Bus health metrics
- Regular disaster recovery drills for Service Bus failover
- Implement event payload size validation before publishing
