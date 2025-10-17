# Disaster Recovery Runbook - Point Service

## Overview

This runbook provides procedures for recovering the Point Service from various disaster scenarios, including database failures, complete service outages, and data corruption.

**RTO (Recovery Time Objective):** 15 minutes  
**RPO (Recovery Point Objective):** 5 minutes

---

## Critical Data Assets

1. **points_balance** - Customer point balances
2. **points_journal** - Immutable transaction ledger
3. **tier_progress** - Customer tier information
4. **outbox_event** - Pending events for delivery
5. **points_reservation** - Active redemption reservations
6. **points_expiration** - Scheduled expirations

---

## Disaster Scenarios

### Scenario 1: Complete Database Failure

**Detection:**

- Health check fails
- All database queries timeout
- Connection pool exhausted

**Recovery Steps:**

1. **Assess the Situation** (2 minutes)

   ```bash

   # Check database status

   psql -h ${DB_HOST} -U ${DB_USER} -c "SELECT 1"
   
   # Check replication lag

   psql -h ${DB_HOST} -U ${DB_USER} -c "SELECT * FROM pg_stat_replication"

```text

2. **Initiate Failover to Replica** (3 minutes)

   ```bash

   # Promote read replica to primary

   az postgres flexible-server replica promote \

     --resource-group ${RESOURCE_GROUP} \
     --name ${REPLICA_NAME}
   
   # Update connection string in Key Vault

   az keyvault secret set \

     --vault-name ${VAULT_NAME} \
     --name DB-CONNECTION-STRING \
     --value "${NEW_CONNECTION_STRING}"

```text

3. **Restart Service** (2 minutes)

   ```bash

   # Rolling restart to pick up new connection string

   kubectl rollout restart deployment/point-service
   
   # Wait for all pods to be ready

   kubectl rollout status deployment/point-service

```text

4. **Verify Recovery** (3 minutes)

   ```bash

   # Check health endpoint

   curl http://point-service/actuator/health
   
   # Verify sample operations

   curl http://point-service/api/v1/loyalty/customers/test-id/balance

```text

5. **Post-Recovery Actions** (ongoing)
   - Monitor metrics for anomalies
   - Review transaction log for lost data
   - Create new read replica
   - Update status page

**Total Recovery Time:** ~10 minutes

---

### Scenario 2: Point-in-Time Recovery (PITR)

**Use Case:**

- Data corruption detected
- Accidental deletion
- Need to restore to specific timestamp

**Recovery Steps:**

1. **Determine Recovery Point** (5 minutes)

   ```sql

   -- Find last known good timestamp
   SELECT MAX(created_at) FROM points_journal 
   WHERE created_at < '${CORRUPTION_TIMESTAMP}';

```text

2. **Create Backup of Current State** (5 minutes)

   ```bash
   pg_dump -h ${DB_HOST} -U ${DB_USER} -d point_service \
     > backup_before_pitr_$(date +%Y%m%d_%H%M%S).sql

```text

3. **Stop Write Traffic** (2 minutes)

   ```bash

   # Scale service to zero

   kubectl scale deployment point-service --replicas=0

```text

4. **Perform PITR** (10 minutes)

   ```bash

   # Restore from backup to recovery timestamp

   az postgres flexible-server restore \

     --resource-group ${RESOURCE_GROUP} \
     --name ${SERVER_NAME} \
     --source-server ${SOURCE_SERVER} \
     --restore-point-in-time "${RECOVERY_TIMESTAMP}"

```text

5. **Validate Restored Data** (5 minutes)

   ```sql

   -- Check row counts
   SELECT 'points_balance' AS table_name, COUNT(*) FROM points_balance
   UNION ALL
   SELECT 'points_journal', COUNT(*) FROM points_journal
   UNION ALL
   SELECT 'tier_progress', COUNT(*) FROM tier_progress;
   
   -- Verify balance integrity
   SELECT * FROM points_balance 
   WHERE available_points < 0 OR reserved_points < 0;

```text

6. **Restart Service** (3 minutes)

   ```bash
   kubectl scale deployment point-service --replicas=3
   kubectl rollout status deployment/point-service

```text

7. **Replay Lost Transactions** (variable)
   - Identify transactions after recovery point
   - Manually replay from event log or source systems
   - Verify balance reconciliation

**Total Recovery Time:** ~30 minutes + replay time

---

### Scenario 3: Redis Cache Failure

**Detection:**

- Increased database load
- Cache hit rate drops to 0%
- Redis connection errors

**Recovery Steps:**

1. **Verify Fallback Working** (1 minute)

   ```bash

   # Service should fallback to database

   curl http://point-service/actuator/health

```text

2. **Restart Redis Instance** (3 minutes)

   ```bash

   # Azure Cache for Redis restart

   az redis restart \

     --resource-group ${RESOURCE_GROUP} \
     --name ${REDIS_NAME}

```text

3. **Monitor Cache Warming** (5 minutes)

   ```bash

   # Check cache hit rate recovery

   curl http://point-service/actuator/metrics/cache.gets | grep result

```text

4. **No Service Restart Required**
   - Service will automatically reconnect
   - Cache will warm up naturally with traffic

**Total Recovery Time:** ~5 minutes (no customer impact due to fallback)

---

### Scenario 4: Service Bus Outage

**Detection:**

- Outbox backlog growing
- Events not being published
- Service Bus connection errors

**Recovery Steps:**

1. **Verify Events Being Stored** (2 minutes)

   ```sql
   SELECT status, COUNT(*) FROM outbox_event GROUP BY status;

```text

2. **Wait for Service Bus Recovery** (variable)
   - Events are persisted in database
   - No immediate action required
   - Monitor Azure Service Bus status page

3. **Resume Event Publishing** (automatic)

   ```bash

   # OutboxDispatcher will automatically resume

   # Monitor recovery

   curl http://point-service/actuator/metrics/loyalty.outbox.backlog.count

```text

4. **Manual Replay if Needed** (if backlog > 10,000)

   ```bash
   curl -X POST http://point-service/admin/v1/loyalty/replay-outbox \

     -H "Authorization: Bearer ${ADMIN_TOKEN}"

```text

**Total Recovery Time:** Automatic, no data loss

---

### Scenario 5: Complete Data Center Outage

**Detection:**

- All services in region unreachable
- Health checks failing across the board

**Recovery Steps:**

1. **Activate DR Site** (10 minutes)

   ```bash

   # Promote secondary region database to primary

   az postgres flexible-server geo-restore \

     --resource-group ${DR_RESOURCE_GROUP} \
     --name ${DR_SERVER_NAME} \
     --source-server ${SOURCE_SERVER}

```text

2. **Update DNS** (5 minutes)

   ```bash

   # Point traffic to DR region

   az network traffic-manager endpoint update \

     --resource-group ${RESOURCE_GROUP} \
     --profile-name ${PROFILE_NAME} \
     --name ${ENDPOINT_NAME} \
     --type azureEndpoints \
     --target-resource-id ${DR_RESOURCE_ID}

```text

3. **Deploy Service in DR Region** (10 minutes)

   ```bash

   # Deploy using blue-green deployment

   kubectl apply -f k8s/dr-deployment.yaml
   kubectl rollout status deployment/point-service

```text

4. **Verify Service Health** (5 minutes)

   ```bash

   # Check all endpoints

   ./scripts/smoke-test.sh ${DR_ENDPOINT}

```text

5. **Communicate Status** (ongoing)
   - Update status page
   - Notify stakeholders
   - Monitor recovery metrics

**Total Recovery Time:** ~30 minutes

---

## Recovery Validation Checklist

After any recovery procedure, validate the following:

### Functional Validation

- [ ] Health endpoint returns 200 OK
- [ ] Sample balance query succeeds
- [ ] Sample accrual succeeds
- [ ] Sample redemption succeeds
- [ ] Event publishing working
- [ ] Tier evaluation working

### Data Integrity Validation

- [ ] Balance = Journal sum for sample customers
- [ ] No negative balances
- [ ] Active reservations valid
- [ ] Pending expirations scheduled
- [ ] Outbox backlog reasonable

### Performance Validation

- [ ] Latency within SLO (p95 < 450ms)
- [ ] Error rate < 1%
- [ ] Database connection pool healthy
- [ ] Cache hit rate > 80%

### Monitoring Validation

- [ ] Metrics being exported
- [ ] Alerts configured and active
- [ ] Dashboards displaying data
- [ ] Logs being collected

---

## Backup Strategy

### Database Backups

**Full Backup:**

- Frequency: Daily at 2 AM JST
- Retention: 30 days
- Storage: Azure Blob Storage (GRS)

**Transaction Log Backup:**

- Frequency: Every 5 minutes
- Retention: 7 days
- Enables PITR within 5-minute RPO

**Backup Validation:**

- Weekly restore test to staging environment
- Monthly full DR drill

### Configuration Backups

**Application Config:**

```bash

# Backup Key Vault secrets

az keyvault secret backup \

  --vault-name ${VAULT_NAME} \
  --name ${SECRET_NAME} \
  --file backup_${SECRET_NAME}.blob

```text

**Infrastructure as Code:**

- All infrastructure defined in Bicep/Terraform
- Version controlled in Git
- Automated deployment via CI/CD

---

## Communication Plan

### During Incident

**Internal Communication:**

1. Create incident channel in Slack: `#incident-YYYY-MM-DD-point-service`
2. Update every 15 minutes with status
3. Involve stakeholders:
   - Engineering Manager (immediate)
   - Product Manager (within 30 minutes)
   - Customer Support (if customer-facing)

**External Communication:**

1. Update status page within 5 minutes of detection
2. Send notification to affected customers if > 30 minute outage
3. Post-mortem shared within 72 hours

### Post-Incident

**Required Artifacts:**

- Timeline of events
- Root cause analysis
- Action items with owners
- Prevention measures

---

## Testing & Drills

### Quarterly DR Drill

**Schedule:** First Saturday of each quarter, 2-4 AM JST

**Drill Scenarios:**

1. Q1: Database failover
2. Q2: PITR recovery
3. Q3: Complete data center failover
4. Q4: Comprehensive disaster scenario

**Success Criteria:**

- RTO < 15 minutes achieved
- RPO < 5 minutes validated
- All validation checks passed
- Team coordination effective

---

## Contact Information

### On-Call Rotation

- **PagerDuty**: Point Service Escalation Policy
- **Slack**: `#point-service-ops`

### Key Contacts

- **Database Team**: `<dba-team@skishop.com>`
- **Infrastructure Team**: `<infrastructure@skishop.com>`
- **Security Team**: `<security@skishop.com>`

---

## Version History

| Version | Date | Changes | Author |
|---------|------|---------|--------|
| 1.0 | 2025-10-16 | Initial DR runbook | Point Service Team |

**Next Review Date:** 2026-01-16
