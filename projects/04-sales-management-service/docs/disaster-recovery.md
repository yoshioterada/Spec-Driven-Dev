# Disaster Recovery & Business Continuity Plan

## Overview

This document outlines disaster recovery (DR) procedures, backup strategies, and business continuity plans for the Sales Management Service. The goal is to ensure rapid recovery from failures while minimizing data loss and service downtime.

## Recovery Objectives

### RTO (Recovery Time Objective)

- **Critical (SEV1)**: 1 hour
  - Complete service outage
  - Database failure
  - Regional Azure outage

- **High (SEV2)**: 4 hours
  - Partial service degradation
  - Message broker outage
  - Cache failure

- **Medium (SEV3)**: 24 hours
  - Non-critical feature outage
  - Reporting/analytics issues

### RPO (Recovery Point Objective)

- **Database**: 5 minutes (continuous backup with PITR)
- **Events**: 0 (transactional outbox ensures no loss)
- **Cache**: Acceptable loss (rebuilt from database)

## Backup Strategy

### Database Backups

**PostgreSQL Automated Backups:**

- **Full Backup**: Daily at 02:00 UTC
- **Incremental Backup**: Every 6 hours
- **Transaction Log Backup**: Continuous (WAL archiving)
- **Retention**: 35 days

**Point-in-Time Recovery (PITR):**

```bash
# Restore to specific timestamp
az postgres flexible-server restore \
  --resource-group skishop-rg \
  --name sales-db-restored \
  --source-server sales-db-prod \
  --restore-time "2025-10-16T12:00:00Z"

# Restore to latest
az postgres flexible-server restore \
  --resource-group skishop-rg \
  --name sales-db-restored \
  --source-server sales-db-prod
```

**Backup Verification:**

- Weekly automated restore test
- Monthly full DR drill
- Verification checklist:
  - [ ] Restore completes successfully
  - [ ] Data integrity check (row counts match)
  - [ ] Application can connect
  - [ ] Sample queries return expected results

### Redis Backups

**Azure Cache for Redis:**

- **RDB Snapshots**: Every 6 hours
- **AOF (Append-Only File)**: Enabled for data durability
- **Retention**: 7 days

**Cache Invalidation:**

- Cache is ephemeral and can be rebuilt from database
- No critical data stored only in cache
- RPO: Acceptable loss (performance impact only)

### Event Store Backups

**Transactional Outbox:**

- Events persisted in PostgreSQL (included in DB backups)
- Service Bus messages retained for 7 days
- Event replay capability from outbox table

## Disaster Scenarios & Recovery Procedures

### Scenario 1: Database Failure

**Detection:**

- Database connection failures
- Health check fails
- Application errors

**Recovery Steps:**

1. **Assess Scope** (5 minutes)

   ```bash
   # Check database status
   az postgres flexible-server show \
     --resource-group skishop-rg \
     --name sales-db-prod
   
   # Review Azure health status
   az resource health list \
     --resource-type "Microsoft.DBforPostgreSQL/flexibleServers"
   ```

2. **Enable Read Replica** (10 minutes)

   ```bash
   # Promote read replica to primary
   az postgres flexible-server replica promote \
     --resource-group skishop-rg \
     --name sales-db-replica-eastus2
   ```

3. **Update Application Configuration** (10 minutes)

   ```yaml
   # Update connection string in Key Vault
   spring:
     datasource:
       url: jdbc:postgresql://sales-db-replica-eastus2.postgres.database.azure.com:5432/salesdb
   
   # Restart application pods
   kubectl rollout restart deployment/sales-management-service
   ```

4. **Verify Recovery** (10 minutes)

   ```bash
   # Check application health
   curl https://sales.skishop.com/actuator/health
   
   # Test order creation
   curl -X POST https://sales.skishop.com/api/v1/orders \
     -H "Content-Type: application/json" \
     -d @test-order.json
   
   # Verify database writes
   psql -h sales-db-replica-eastus2.postgres.database.azure.com \
     -U salesadmin -d salesdb \
     -c "SELECT COUNT(*) FROM order_header WHERE created_at > NOW() - INTERVAL '5 minutes';"
   ```

5. **Post-Recovery** (30 minutes)
   - Root cause analysis
   - Restore original primary (if possible)
   - Update runbooks with lessons learned

**Total RTO:** ~1 hour

---

### Scenario 2: Regional Azure Outage

**Detection:**

- Azure status dashboard
- Multi-region health checks fail
- Customer reports

**Recovery Steps:**

1. **Activate DR Region** (20 minutes)

   ```bash
   # Failover traffic to secondary region
   az network traffic-manager endpoint update \
     --resource-group skishop-rg \
     --profile-name sales-tm-profile \
     --name sales-westus2 \
     --type azureEndpoints \
     --endpoint-status Enabled \
     --priority 1
   
   az network traffic-manager endpoint update \
     --resource-group skishop-rg \
     --profile-name sales-tm-profile \
     --name sales-eastus \
     --type azureEndpoints \
     --endpoint-status Disabled
   ```

2. **Verify DR Region Resources** (15 minutes)

   ```bash
   # Check application deployment
   kubectl get pods -n production --context westus2
   
   # Check database replica status
   az postgres flexible-server replica list \
     --resource-group skishop-rg-westus2 \
     --name sales-db-dr-westus2
   
   # Check Service Bus namespace
   az servicebus namespace show \
     --resource-group skishop-rg-westus2 \
     --name sales-sb-westus2
   ```

3. **Promote Database Replica** (15 minutes)

   ```bash
   # Promote DR database to standalone
   az postgres flexible-server replica promote \
     --resource-group skishop-rg-westus2 \
     --name sales-db-dr-westus2
   ```

4. **Update Configurations** (10 minutes)

   ```bash
   # Update Key Vault references to DR region
   az keyvault secret set \
     --vault-name sales-kv-westus2 \
     --name DatabaseConnectionString \
     --value "jdbc:postgresql://sales-db-dr-westus2..."
   
   # Restart pods to pick up new config
   kubectl rollout restart deployment/sales-management-service -n production --context westus2
   ```

5. **Verify End-to-End** (10 minutes)

   ```bash
   # Health checks
   curl https://sales.skishop.com/actuator/health
   
   # Create test order
   ./scripts/e2e-test.sh --region westus2
   
   # Verify events publishing
   az servicebus topic subscription show-messages \
     --resource-group skishop-rg-westus2 \
     --namespace-name sales-sb-westus2 \
     --topic-name order.lifecycle.v1 \
     --subscription-name analytics
   ```

**Total RTO:** ~1 hour 10 minutes

---

### Scenario 3: Service Bus Outage

**Detection:**

- Event publishing failures
- Outbox events in FAILED status
- Circuit breaker OPEN for Service Bus

**Recovery Steps:**

1. **Verify Outbox Preservation** (5 minutes)

   ```sql
   -- Check pending events
   SELECT status, COUNT(*) 
   FROM outbox_event 
   WHERE status IN ('PENDING', 'FAILED')
   GROUP BY status;
   ```

2. **Enable Service Bus Failover** (10 minutes)

   ```bash
   # Check paired namespace status
   az servicebus namespace show \
     --resource-group skishop-rg \
     --name sales-sb-secondary
   
   # Update connection string
   az keyvault secret set \
     --vault-name sales-kv \
     --name ServiceBusConnectionString \
     --value "Endpoint=sb://sales-sb-secondary..."
   ```

3. **Restart Outbox Dispatcher** (5 minutes)

   ```bash
   # Restart to pick up new connection string
   kubectl rollout restart deployment/sales-management-service
   
   # Force immediate dispatch
   curl -X POST http://localhost:8084/actuator/scheduledtasks/trigger \
     -H "Authorization: Bearer ${ADMIN_TOKEN}"
   ```

4. **Monitor Event Recovery** (10 minutes)

   ```bash
   # Watch outbox processing
   watch -n 5 'psql -h sales-db -U salesadmin -d salesdb \
     -c "SELECT status, COUNT(*) FROM outbox_event GROUP BY status;"'
   
   # Verify events in Service Bus
   az servicebus topic show \
     --resource-group skishop-rg \
     --namespace-name sales-sb-secondary \
     --name order.lifecycle.v1
   ```

**Total RTO:** ~30 minutes (degraded mode, events queued in outbox)

---

### Scenario 4: Data Corruption

**Detection:**

- Data integrity check failures
- Customer reports invalid order data
- Audit log anomalies

**Recovery Steps:**

1. **Identify Corruption Scope** (15 minutes)

   ```sql
   -- Find affected orders
   SELECT order_id, created_at, status, customer_id
   FROM order_header
   WHERE created_at BETWEEN '2025-10-16 10:00:00' AND '2025-10-16 12:00:00'
   AND (total_amount < 0 OR total_amount IS NULL);
   
   -- Check audit trail
   SELECT * FROM order_history
   WHERE order_id IN (SELECT order_id FROM affected_orders)
   ORDER BY occurred_at DESC;
   ```

2. **Stop Writes** (5 minutes)

   ```bash
   # Scale down application to prevent further corruption
   kubectl scale deployment/sales-management-service --replicas=0
   
   # Or disable write endpoints via feature flag
   az appconfig kv set \
     --name sales-appconfig \
     --key "SAFE_ORDER_WRITE_ENABLED" \
     --value "false"
   ```

3. **Restore from Backup** (30 minutes)

   ```bash
   # Create restore point just before corruption
   az postgres flexible-server restore \
     --resource-group skishop-rg \
     --name sales-db-restored \
     --source-server sales-db-prod \
     --restore-time "2025-10-16T09:55:00Z"
   ```

4. **Extract Valid Data** (20 minutes)

   ```sql
   -- Connect to restored database
   psql -h sales-db-restored...
   
   -- Export valid orders
   COPY (
     SELECT * FROM order_header
     WHERE created_at >= '2025-10-16 10:00:00'
     AND total_amount > 0
   ) TO '/tmp/valid_orders.csv' CSV HEADER;
   
   -- Export order lines
   COPY (
     SELECT ol.* FROM order_line ol
     JOIN order_header oh ON ol.order_id = oh.order_id
     WHERE oh.created_at >= '2025-10-16 10:00:00'
     AND oh.total_amount > 0
   ) TO '/tmp/valid_order_lines.csv' CSV HEADER;
   ```

5. **Merge Data** (30 minutes)

   ```sql
   -- Connect to production database
   psql -h sales-db-prod...
   
   -- Delete corrupted records
   DELETE FROM order_line
   WHERE order_id IN (SELECT order_id FROM corrupted_orders);
   
   DELETE FROM order_header
   WHERE order_id IN (SELECT order_id FROM corrupted_orders);
   
   -- Import valid data
   COPY order_header FROM '/tmp/valid_orders.csv' CSV HEADER;
   COPY order_line FROM '/tmp/valid_order_lines.csv' CSV HEADER;
   ```

6. **Verify and Resume** (20 minutes)

   ```sql
   -- Verify data integrity
   SELECT COUNT(*) FROM order_header WHERE total_amount < 0; -- Should be 0
   
   -- Check referential integrity
   SELECT COUNT(*) FROM order_line ol
   LEFT JOIN order_header oh ON ol.order_id = oh.order_id
   WHERE oh.order_id IS NULL; -- Should be 0
   ```

   ```bash
   # Re-enable writes
   kubectl scale deployment/sales-management-service --replicas=3
   
   # Verify health
   curl https://sales.skishop.com/actuator/health
   ```

**Total RTO:** ~2 hours

---

## Business Continuity

### Critical Dependencies

| Dependency | Impact if Down | Mitigation | Recovery |
|------------|----------------|------------|----------|
| PostgreSQL | Complete outage | Read replica promotion | 30 min |
| Azure Service Bus | Events queued | Outbox preserves events | 30 min |
| Redis Cache | Performance degradation | Graceful degradation | 15 min |
| Payment Service | Cannot create orders | Circuit breaker, queue | Manual |
| Inventory Service | Cannot reserve stock | Circuit breaker, queue | Manual |

### Degraded Mode Operations

**Redis Unavailable:**

- Application continues without cache
- Database queries increase
- Response time degrades (~2x)
- No data loss

**Service Bus Unavailable:**

- Events queued in outbox table
- Periodic retry attempts
- Manual DLQ replay after recovery
- No event loss (transactional outbox)

**Payment Service Unavailable:**

- New orders rejected with clear error
- Existing orders continue processing
- Circuit breaker prevents cascading failures

### Communication Plan

**Stakeholders:**

1. **Internal**: Engineering, Product, Support teams
2. **External**: Customers (via status page), Partners

**Incident Communication:**

**< 1 hour outage:**

- Internal Slack alert
- Update status page
- No customer email

**> 1 hour outage:**

- Internal Slack + email
- Status page update
- Customer email if data affected

**Data breach:**

- Immediate escalation to Security, Legal, PR
- Customer notification within 72 hours (GDPR)
- Follow incident response plan

### Status Page

**URL**: `https://status.skishop.com`

**Components:**

- Order Creation API
- Order Retrieval API
- Event Processing
- Admin Operations

**Incident Template:**

```markdown
**Investigating**: We are investigating reports of slow API responses.
**Update 10:15 UTC**: Identified database connection pool saturation. Scaling up.
**Resolved 10:45 UTC**: Issue resolved. All systems operational.
```

## DR Testing Schedule

### Monthly Drills

**First Monday of each month:**

- Database backup restore test
- Verify latest backup
- Restore to test environment
- Run smoke tests

**Checklist:**

- [ ] Backup restore completes
- [ ] Data integrity verified
- [ ] Application connects
- [ ] Sample queries work
- [ ] Document any issues

### Quarterly Drills

**Last Friday of quarter:**

- Full regional failover test
- Promote DR database
- Failover traffic
- Verify end-to-end functionality

**Checklist:**

- [ ] DR region activated
- [ ] Database promoted
- [ ] Traffic routed
- [ ] Events processing
- [ ] Metrics flowing
- [ ] Rollback completed
- [ ] Lessons documented

### Annual Drill

**Comprehensive DR exercise:**

- Simulate complete region outage
- Include all teams (Eng, Ops, Support)
- Test communication plan
- Full recovery from backups

**Checklist:**

- [ ] Incident declared
- [ ] Communication sent
- [ ] DR region activated
- [ ] All services recovered
- [ ] Verification tests pass
- [ ] Rollback to primary
- [ ] Post-mortem conducted

## Backup Verification Scripts

### Database Restore Test

```bash
#!/bin/bash
# scripts/dr-test-db-restore.sh

set -e

TIMESTAMP=$(date +%Y%m%d_%H%M%S)
RESTORE_NAME="sales-db-dr-test-${TIMESTAMP}"

echo "Starting DR test at ${TIMESTAMP}"

# 1. Get latest backup
echo "Finding latest backup..."
LATEST_BACKUP=$(az postgres flexible-server backup list \
  --resource-group skishop-rg \
  --server-name sales-db-prod \
  --query "[0].name" -o tsv)

echo "Latest backup: ${LATEST_BACKUP}"

# 2. Restore to test server
echo "Restoring database..."
az postgres flexible-server restore \
  --resource-group skishop-rg-test \
  --name ${RESTORE_NAME} \
  --source-server sales-db-prod \
  --restore-time $(date -u +"%Y-%m-%dT%H:%M:%SZ")

# 3. Wait for restore to complete
echo "Waiting for restore to complete..."
az postgres flexible-server wait \
  --resource-group skishop-rg-test \
  --name ${RESTORE_NAME} \
  --exists

# 4. Run verification queries
echo "Running verification queries..."
psql -h ${RESTORE_NAME}.postgres.database.azure.com \
  -U salesadmin -d salesdb \
  -c "SELECT COUNT(*) as order_count FROM order_header;" \
  -c "SELECT COUNT(*) as line_count FROM order_line;" \
  -c "SELECT MAX(created_at) as latest_order FROM order_header;"

# 5. Cleanup
echo "Cleaning up test server..."
az postgres flexible-server delete \
  --resource-group skishop-rg-test \
  --name ${RESTORE_NAME} \
  --yes

echo "DR test completed successfully at $(date +%Y%m%d_%H%M%S)"
```

### Event Replay Test

```bash
#!/bin/bash
# scripts/dr-test-event-replay.sh

set -e

echo "Testing event replay from outbox..."

# 1. Check pending events
echo "Checking pending events..."
PENDING_COUNT=$(psql -h sales-db-prod... -t -c \
  "SELECT COUNT(*) FROM outbox_event WHERE status='PENDING';")

echo "Pending events: ${PENDING_COUNT}"

# 2. Trigger manual replay
echo "Triggering manual replay..."
curl -X POST http://sales-admin.skishop.com/api/v1/admin/outbox/failed/retry-all \
  -H "Authorization: Bearer ${ADMIN_TOKEN}"

# 3. Wait and verify
sleep 30

# 4. Check processed events
PROCESSED_COUNT=$(psql -h sales-db-prod... -t -c \
  "SELECT COUNT(*) FROM outbox_event WHERE status='PUBLISHED' AND updated_at > NOW() - INTERVAL '1 minute';")

echo "Processed events: ${PROCESSED_COUNT}"

if [ ${PROCESSED_COUNT} -eq ${PENDING_COUNT} ]; then
  echo "Event replay test PASSED"
else
  echo "Event replay test FAILED: Expected ${PENDING_COUNT}, got ${PROCESSED_COUNT}"
  exit 1
fi
```

## Post-Incident Review

### Required Within 72 Hours

1. **Timeline**: Detailed incident timeline with timestamps
2. **Root Cause**: Technical root cause analysis
3. **Impact**: Customer impact assessment, data loss calculation
4. **Response**: Evaluation of response effectiveness
5. **Action Items**: SMART action items with owners and deadlines

### Template

```markdown
# Post-Incident Review - [Incident Name]

**Date**: 2025-10-16
**Duration**: 10:00 UTC - 11:30 UTC (90 minutes)
**Severity**: SEV1
**Incident Commander**: John Doe

## Summary
Brief description of what happened.

## Timeline
- 10:00 UTC: First alert received
- 10:05 UTC: Incident declared, IC assigned
- 10:15 UTC: Root cause identified
- 10:30 UTC: Mitigation applied
- 11:00 UTC: Service restored
- 11:30 UTC: Incident closed

## Root Cause
Technical explanation of root cause.

## Impact
- Orders affected: 237
- Customers affected: 189
- Revenue impact: $12,450
- Data loss: None

## What Went Well
1. Alert fired within 1 minute
2. Backup restore worked flawlessly
3. Communication timely

## What Went Wrong
1. Runbook outdated
2. Manual steps took too long
3. Missing monitoring for X

## Action Items
| Action | Owner | Deadline | Status |
|--------|-------|----------|--------|
| Automate failover | Platform | 2025-10-30 | Open |
| Update runbook | SRE | 2025-10-20 | Open |
| Add monitoring for X | Dev | 2025-10-25 | Open |
```

## Contact Information

**On-Call:**

- Primary: Platform SRE rotation
- Secondary: Engineering Manager
- Escalation: VP Engineering

**Emergency Contacts:**

- Database Team: <db-oncall@skishop.com>
- Security Team: <security@skishop.com>
- Azure Support: +1-800-XXX-XXXX (Priority 1)

---

Last Updated: 2025-10-16
