# Disaster Recovery Playbook

## Overview

This playbook covers disaster recovery procedures for the Payment Cart Service, including database recovery, service restoration, and data consistency validation.

## Recovery Time Objectives (RTO) and Recovery Point Objectives (RPO)

| Component | RTO | RPO | Strategy |
|-----------|-----|-----|----------|
| PostgreSQL Database | 15 minutes | 5 minutes | PITR + Streaming Replication |
| Redis Cache | 5 minutes | 15 minutes | Rebuild from DB |
| Service Instances | 10 minutes | 0 (stateless) | Redeploy |
| Azure Service Bus | 5 minutes | 0 (managed) | Automatic failover |

## Disaster Scenarios

### Scenario 1: Complete Database Loss

**Severity**: SEV1 - Complete service outage

#### Detection

- Database health check failing
- All checkout operations failing with connection errors
- PostgreSQL pods not running

#### Recovery Steps

### 1. Assess Scope

```bash

# Check database pod status

kubectl get pods -n payment-cart | grep postgres

# Check persistent volume status

kubectl get pv | grep payment-cart-db

# Review recent database backups

az postgres flexible-server backup list \

  --resource-group payment-cart-rg \
  --server-name payment-cart-db \
  --output table

```text

### 2. Initiate Point-in-Time Recovery

```bash

# Restore to 5 minutes before incident

RESTORE_TIME=$(date -u -d '5 minutes ago' +"%Y-%m-%dT%H:%M:%SZ")

az postgres flexible-server restore \

  --resource-group payment-cart-rg \
  --name payment-cart-db-restored \
  --source-server payment-cart-db \
  --restore-time "$RESTORE_TIME"

```text

**Expected Duration**: 10-15 minutes

### 3. Update Service Configuration

```bash

# Update connection string secret

kubectl create secret generic payment-cart-db-secret \

  --from-literal=jdbc-url="jdbc:postgresql://payment-cart-db-restored:5432/payment_cart" \
  --from-literal=username="payment_cart_user" \
  --from-literal=password="<NEW_PASSWORD>" \
  --dry-run=client -o yaml | kubectl apply -f -

# Restart service pods

kubectl rollout restart deployment/payment-cart-service -n payment-cart

```text

### 4. Verify Data Integrity

```bash

# Connect to restored database

kubectl exec -it payment-cart-db-restored-0 -n payment-cart -- psql -U payment_cart_user payment_cart

# Run validation queries

SELECT COUNT(*) FROM cart;
SELECT COUNT(*) FROM cart_line;
SELECT COUNT(*) FROM checkout_saga WHERE status IN ('IN_PROGRESS', 'STARTED');
SELECT COUNT(*) FROM outbox_event WHERE status = 'PENDING';

# Check for data loss window

SELECT MAX(created_at) FROM cart;
SELECT MAX(created_at) FROM checkout_saga;

```text

### 5. Replay Lost Transactions

```bash

# Identify carts created in data loss window

curl http://localhost:8083/api/v1/admin/carts/data-loss-window \

  -H "X-Admin-User: <oncall@example.com>" | jq

# Manual recovery may be needed for carts in 5-minute window

```text

#### Post-Recovery Actions

- Document data loss window (should be <5 minutes)
- Review backup frequency and adjust if needed
- Conduct postmortem on database failure cause
- Customer communication for affected transactions

---

### Scenario 2: Region-Wide Azure Outage

**Severity**: SEV1 - Complete service outage in primary region

#### Detection

- Azure region status shows outage
- All health checks failing
- Customer traffic not reaching service

#### Recovery Steps

### 1. Activate DR Region

```bash

# Verify DR region database is up-to-date

az postgres flexible-server geo-restore \

  --resource-group payment-cart-dr-rg \
  --name payment-cart-db-dr \
  --location eastus2 \
  --source-server payment-cart-db

# Check replication lag

az postgres flexible-server show \

  --resource-group payment-cart-dr-rg \
  --name payment-cart-db-dr \
  --query "replicationLag"

```text

**Expected Duration**: 20 minutes

### 2. Update Traffic Management

```bash

# Switch Traffic Manager to DR endpoint

az network traffic-manager endpoint update \

  --resource-group payment-cart-rg \
  --profile-name payment-cart-tm \
  --name primary-endpoint \
  --type azureEndpoints \
  --endpoint-status Disabled

az network traffic-manager endpoint update \

  --resource-group payment-cart-rg \
  --profile-name payment-cart-tm \
  --name dr-endpoint \
  --type azureEndpoints \
  --endpoint-status Enabled

```text

### 3. Deploy Service to DR Region

```bash

# Apply Kubernetes manifests to DR cluster

kubectl config use-context payment-cart-dr-cluster

kubectl apply -f k8s/dr/ \

  --namespace payment-cart

# Verify deployment

kubectl get deployments -n payment-cart
kubectl get pods -n payment-cart

```text

### 4. Validate Service Health

```bash

# Health check in DR region

curl https://payment-cart-dr.example.com/actuator/health

# Sample checkout test

# (same as in payment-gateway-degradation runbook)

```text

#### Failback Procedure (When Primary Region Recovers)

### 1. Sync Data from DR to Primary

```bash

# Dump DR database

kubectl exec -it payment-cart-db-dr-0 -n payment-cart -- \
  pg_dump -U payment_cart_user payment_cart > dr_backup.sql

# Restore to primary (after it's recovered)

kubectl exec -i payment-cart-db-0 -n payment-cart -- \
  psql -U payment_cart_user payment_cart < dr_backup.sql

```text

### 2. Switch Traffic Back

```bash

# Re-enable primary endpoint

az network traffic-manager endpoint update \

  --resource-group payment-cart-rg \
  --profile-name payment-cart-tm \
  --name primary-endpoint \
  --endpoint-status Enabled

# Disable DR endpoint

az network traffic-manager endpoint update \

  --resource-group payment-cart-rg \
  --profile-name payment-cart-tm \
  --name dr-endpoint \
  --endpoint-status Disabled

```text

---

### Scenario 3: Redis Cache Corruption

**Severity**: SEV2 - Degraded performance, not a complete outage

#### Detection

- Increased cache miss rate
- Inconsistent cart data between cache and database
- Redis health check failing

#### Recovery Steps

### 1. Isolate Corrupted Cache

```bash

# Stop writes to Redis

kubectl scale deployment redis-cart -n payment-cart --replicas=0

# Or disable cache in application

curl -X POST http://localhost:8083/api/v1/admin/config/disable-cache \

  -H "X-Admin-Reason: Redis corruption detected" \
  -H "X-Admin-User: <oncall@example.com>"

```text

### 2. Flush and Rebuild Cache

```bash

# Connect to Redis

kubectl exec -it redis-cart-0 -n payment-cart -- redis-cli

# Flush all keys (CAUTION: clears all data)

FLUSHALL

# Exit redis-cli

exit

# Trigger cache rebuild

curl -X POST http://localhost:8083/api/v1/admin/cache/rebuild \

  -H "X-Admin-Reason: Post-corruption rebuild" \
  -H "X-Admin-User: <oncall@example.com>"

```text

### 3. Re-enable Redis

```bash

# Scale Redis back up

kubectl scale deployment redis-cart -n payment-cart --replicas=1

# Or re-enable cache in application

curl -X POST http://localhost:8083/api/v1/admin/config/enable-cache \

  -H "X-Admin-Reason: Redis restored" \
  -H "X-Admin-User: <oncall@example.com>"

```text

### 4. Monitor Cache Health

```bash

# Watch cache hit rate recover

watch -n 5 'curl -s http://localhost:8083/actuator/prometheus | \
  grep cache_hit_rate'

```text

---

## DR Drill Schedule

| Drill Type | Frequency | Duration | Participants |
|------------|-----------|----------|--------------|
| Database PITR | Monthly | 2 hours | DBA, DevOps |
| Region Failover | Quarterly | 4 hours | All Engineering |
| Cache Rebuild | Monthly | 1 hour | DevOps |
| Full DR Rehearsal | Semi-annually | 8 hours | All teams |

## DR Drill Checklist

### Pre-Drill

- [ ] Schedule drill with all stakeholders
- [ ] Prepare test environment
- [ ] Notify customers (if using production-like data)
- [ ] Document current state (database size, record counts)
- [ ] Assign roles (commander, scribe, timekeepers)

### During Drill

- [ ] Record start time
- [ ] Follow runbook steps exactly
- [ ] Document deviations
- [ ] Track time for each step
- [ ] Capture any errors

### Post-Drill

- [ ] Verify data integrity
- [ ] Compare actual RTO/RPO to targets
- [ ] Debrief with team
- [ ] Update runbook with findings
- [ ] Create follow-up tasks for improvements

## Backup Validation

### Weekly Automated Checks

```bash

#!/bin/bash

# Validate latest backup

BACKUP_NAME=$(az postgres flexible-server backup list \

  --resource-group payment-cart-rg \
  --server-name payment-cart-db \
  --query "[0].name" -o tsv)

# Restore to test server

az postgres flexible-server restore \

  --resource-group payment-cart-test-rg \
  --name payment-cart-db-backup-test \
  --source-server payment-cart-db \
  --restore-time "$BACKUP_NAME"

# Run validation queries

# Delete test server after validation

```text

## Contact Information

| Role | Contact | Phone |
|------|---------|-------|
| Incident Commander | <oncall@example.com> | +1-555-0100 |
| Database Administrator | <dba@example.com> | +1-555-0101 |
| Azure Support | Premium Support Ticket | +1-800-AZURE |
| DevOps Lead | <devops-lead@example.com> | +1-555-0102 |

## Related Documents

- [Payment Gateway Degradation Runbook](./payment-gateway-degradation.md)
- [Azure Region Failover Guide](./azure-region-failover.md)
- [Data Integrity Validation](./data-integrity-validation.md)

## Revision History

| Date | Author | Changes |
|------|--------|---------|
| 2025-10-16 | Copilot | Initial version |
