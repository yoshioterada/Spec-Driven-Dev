# Disaster Recovery Runbook - AI Advise Service

## Overview

This runbook provides procedures for recovering the AI Advise Service from various disaster scenarios including data loss, service outages, and dependency failures.

## Recovery Time Objectives (RTO) & Recovery Point Objectives (RPO)

| Component | RTO | RPO | Priority |
|-----------|-----|-----|----------|
| PostgreSQL (Profile Data) | 2 hours | 15 minutes | P0 (Critical) |
| Redis (Cache) | 30 minutes | Real-time (acceptable loss) | P1 (High) |
| Service Bus (Events) | 1 hour | At-least-once delivery | P1 (High) |
| Azure OpenAI Integration | 15 minutes | N/A (Stateless) | P2 (Medium) |
| Application Instances | 10 minutes | N/A (Stateless) | P0 (Critical) |

## Disaster Scenarios & Recovery Procedures

### Scenario 1: PostgreSQL Database Failure

#### Symptoms

- Application errors: `Connection to database failed`
- Health check failures at `/actuator/health`
- Outbox dispatcher stopped
- All API endpoints returning 503

#### Recovery Procedure

#### Step 1: Assess Damage

```bash
# Check database availability
pg_isready -h <postgres-host> -p 5432

# Check replication lag (if applicable)
psql -h <postgres-host> -c "SELECT pg_last_wal_receive_lsn(), pg_last_wal_replay_lsn();"
```

#### Step 2: Activate Failover (if using HA setup)

```bash
# Promote standby to primary (Azure Database for PostgreSQL)
az postgres server replica stop --resource-group <rg> --name <standby-server>
az postgres server update --resource-group <rg> --name <standby-server> --replication-role None

# Update application configuration
kubectl set env deployment/ai-advise-service \
  SPRING_DATASOURCE_URL=jdbc:postgresql://<new-primary>:5432/aiadvise
```

**Step 3: Point-in-Time Recovery (PITR)**
If failover not available, restore from backup:

```bash
# Identify recovery point
az postgres server show-backup-information \
  --resource-group <rg> \
  --name <server-name>

# Restore to new server
az postgres server restore \
  --resource-group <rg> \
  --name <server-name>-restored \
  --restore-point-in-time "2025-01-15T10:30:00Z" \
  --source-server <original-server>

# Verify restoration
psql -h <server-name>-restored -U <admin> -d aiadvise -c "\dt aiadv.*"
```

#### Step 4: Validate Data Integrity

```sql
-- Check record counts
SELECT 'recommendation_profile' as table_name, COUNT(*) FROM aiadv.recommendation_profile
UNION ALL
SELECT 'behavior_event', COUNT(*) FROM aiadv.behavior_event
UNION ALL
SELECT 'outbox_message', COUNT(*) FROM aiadv.outbox_message WHERE status = 'PENDING';

-- Verify latest records
SELECT MAX(created_at) FROM aiadv.recommendation_profile;
SELECT MAX(created_at) FROM aiadv.recommendation_result;
```

#### Step 5: Resume Application

```bash
# Update connection string
kubectl set env deployment/ai-advise-service \
  SPRING_DATASOURCE_URL=jdbc:postgresql://<restored-server>:5432/aiadvise

# Restart application
kubectl rollout restart deployment/ai-advise-service

# Monitor startup
kubectl logs -f deployment/ai-advise-service --tail=100
```

#### Step 6: Verify Recovery

- Check health endpoint: `curl https://ai-advise-service/actuator/health`
- Verify outbox dispatcher resumed: Check logs for "OutboxDispatcherService started"
- Submit test recommendation request
- Monitor error rates and latency

#### Post-Recovery Actions

1. Document incident in post-mortem
2. Review and adjust backup frequency if RPO not met
3. Test failover procedure if not used
4. Update monitoring alerts based on detection time

---

### Scenario 2: Redis Cache Failure

#### Symptoms

- Idempotency checks failing
- Increased latency (cache misses)
- Application warnings: `RedisConnectionException`
- All recommendations succeed but slower

#### Recovery Procedure

#### Step 1: Assess Impact

```bash
# Check Redis availability
redis-cli -h <redis-host> -p 6379 ping

# Check connection count
redis-cli -h <redis-host> info clients

# Monitor application metrics
# - Cache hit ratio dropping
# - Latency increasing
```

#### Step 2: Redis Failover (Azure Cache for Redis Premium)

```bash
# Check replication status
az redis show --resource-group <rg> --name <redis-name>

# Trigger manual failover if needed
az redis force-reboot \
  --resource-group <rg> \
  --name <redis-name> \
  --reboot-type PrimaryNode
```

#### Step 3: Redis Restoration from Snapshot

```bash
# List available backups
az redis patch-schedule show \
  --resource-group <rg> \
  --name <redis-name>

# Restore from RDB backup
az redis import \
  --resource-group <rg> \
  --name <redis-name> \
  --files <blob-url-to-rdb-file>
```

**Step 4: Warm Cache (Optional)**
Since Redis stores ephemeral cache data, full restoration not critical:

- Application will rebuild cache on-demand
- Idempotency keys have 30-minute TTL (acceptable loss)
- Expect temporary latency increase

#### Step 5: Monitor Recovery

```bash
# Watch cache hit ratio recover
watch -n 5 'curl -s http://localhost:8080/actuator/prometheus | grep recommendation_cache'

# Check Redis memory usage
redis-cli -h <redis-host> info memory
```

---

### Scenario 3: Azure Service Bus Failure

#### Symptoms

- Outbox messages accumulating (backlog > 100)
- Events not reaching downstream consumers
- Service Bus connection errors in logs
- No impact on API availability (outbox pattern protects)

#### Recovery Procedure

#### Step 1: Verify Service Bus Status

```bash
# Check namespace status
az servicebus namespace show \
  --resource-group <rg> \
  --name <namespace> \
  --query provisioningState

# Check topic status
az servicebus topic show \
  --resource-group <rg> \
  --namespace-name <namespace> \
  --name recommendation.telemetry.v1
```

#### Step 2: Activate Geo-DR (if configured)

```bash
# Check DR pairing status
az servicebus georecovery-alias show \
  --resource-group <rg> \
  --namespace-name <primary-namespace> \
  --alias <dr-alias>

# Failover to secondary region
az servicebus georecovery-alias fail-over \
  --resource-group <rg> \
  --namespace-name <primary-namespace> \
  --alias <dr-alias>
```

**Step 3: Replay Outbox Messages**
Outbox pattern ensures no message loss:

```sql
-- Check pending messages
SELECT COUNT(*), MIN(created_at), MAX(created_at) 
FROM aiadv.outbox_message 
WHERE status = 'PENDING';

-- Outbox dispatcher will automatically retry
-- Monitor backlog metric: recommendation_outbox_backlog_count
```

#### Step 4: Manual Replay (if needed)

```bash
# Trigger manual outbox processing
curl -X POST http://localhost:8080/internal/admin/outbox/process \
  -H "Authorization: Bearer <admin-token>"

# Monitor processing
tail -f /var/log/ai-advise-service/application.log | grep OutboxDispatcher
```

---

### Scenario 4: Azure OpenAI Service Degradation

#### Symptoms

- High fallback usage rate (>50%)
- Circuit breaker open
- Increased latency or timeouts
- Recommendations still working (fallback mode)

#### Recovery Procedure

#### Step 1: Verify Service Health

```bash
# Check Azure OpenAI service status
az cognitiveservices account show \
  --resource-group <rg> \
  --name <openai-account> \
  --query provisioningState

# Test direct API call
curl -X POST https://<openai-endpoint>/openai/deployments/<deployment>/chat/completions?api-version=2024-02-15-preview \
  -H "Content-Type: application/json" \
  -H "api-key: ${AZURE_OPENAI_API_KEY}" \
  -d '{"messages":[{"role":"user","content":"test"}],"max_tokens":10}'
```

#### Step 2: Check Quotas and Rate Limits

```bash
# Check current usage
az monitor metrics list \
  --resource <openai-resource-id> \
  --metric "TokenTransaction" \
  --start-time 2025-01-15T00:00:00Z
```

#### Step 3: Temporary Mitigation

```bash
# Disable Azure OpenAI integration (use fallback)
kubectl set env deployment/ai-advise-service AZURE_OPENAI_ENABLED=false

# Restart pods
kubectl rollout restart deployment/ai-advise-service
```

**Step 4: Alternative Endpoint**
If quota exhausted, switch to backup deployment:

```bash
kubectl set env deployment/ai-advise-service \
  AZURE_OPENAI_DEPLOYMENT=gpt-4o-mini-backup
```

---

### Scenario 5: Complete Regional Outage

#### Symptoms

- All Azure resources in region unavailable
- Multiple dependencies failing simultaneously
- Application instances unreachable

#### Recovery Procedure

**Step 1: Activate DR Site**
Assume multi-region deployment (Primary: East US, DR: West US):

```bash
# Switch traffic to DR region via Traffic Manager
az network traffic-manager endpoint update \
  --resource-group <rg> \
  --profile-name ai-advise-tm \
  --name east-us-endpoint \
  --type azureEndpoints \
  --endpoint-status Disabled

az network traffic-manager endpoint update \
  --resource-group <rg> \
  --profile-name ai-advise-tm \
  --name west-us-endpoint \
  --type azureEndpoints \
  --endpoint-status Enabled
```

#### Step 2: Verify DR Readiness

```bash
# Check DR database replication lag
psql -h <dr-postgres-host> -c "SELECT pg_last_wal_receive_lsn();"

# Verify application health in DR region
curl https://ai-advise-dr.westus.azurecontainer.io/actuator/health
```

#### Step 3: Resume Operations

- Monitor application startup in DR region
- Verify outbox dispatcher processing
- Check downstream event consumers receive events from DR region

#### Step 4: Data Synchronization (when primary recovers)

```sql
-- Identify records created during outage in DR region
SELECT * FROM aiadv.recommendation_profile 
WHERE created_at > '<outage-start-time>';

-- Export and merge back to primary (follow data reconciliation procedure)
```

---

## Testing & Validation

### Monthly DR Drill Schedule

1. **Week 1:** PostgreSQL PITR restoration test
2. **Week 2:** Redis failover test
3. **Week 3:** Service Bus replay test
4. **Week 4:** Full regional failover simulation

### Validation Checklist

- [ ] RTO met for scenario
- [ ] RPO met (data loss within acceptable limits)
- [ ] All API endpoints functional
- [ ] Metrics and monitoring operational
- [ ] Outbox processing resumed
- [ ] No data corruption detected
- [ ] Documentation updated with lessons learned

## Contact Information

### On-Call Rotation

- **Primary:** Check PagerDuty schedule
- **Secondary:** Check PagerDuty escalation policy

### Vendor Support

- **Azure Support:** 1-800-XXX-XXXX (Premier Support)
- **Database DBA Team:** <dba-oncall@company.com>
- **Network Operations:** <netops@company.com>

## Post-Disaster Review

Within 48 hours of incident resolution:

1. Conduct blameless post-mortem
2. Document timeline and decisions
3. Identify process improvements
4. Update runbook with new procedures
5. Review and adjust RTO/RPO targets
6. Schedule follow-up action items

## References

- [Azure Database for PostgreSQL PITR](https://docs.microsoft.com/azure/postgresql/)
- [Azure Cache for Redis Disaster Recovery](https://docs.microsoft.com/azure/redis-cache/)
- [Service Bus Geo-DR](https://docs.microsoft.com/azure/service-bus-messaging/service-bus-geo-dr)
