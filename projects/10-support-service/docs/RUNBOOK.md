# Support Service Operations Runbook

This runbook provides operational procedures for managing the Support Service in production.

## Table of Contents

1. [Service Overview](#service-overview)
2. [Monitoring and Alerting](#monitoring-and-alerting)
3. [Common Operations](#common-operations)
4. [Troubleshooting](#troubleshooting)
5. [Incident Response](#incident-response)
6. [Maintenance Procedures](#maintenance-procedures)

## Service Overview

### Service Components

- **API Server**: REST endpoints for case management
- **Event Listener**: Consumes events from other services
- **Outbox Dispatcher**: Publishes events to Service Bus
- **AI Service**: Provides case classification and summarization
- **Database**: PostgreSQL for persistent storage
- **Cache**: Redis for performance optimization

### Key Metrics

- **P95 Latency**: < 1200ms (target)
- **Error Rate**: < 1% (target)
- **Availability**: 99.9% (target)
- **Case Creation Rate**: ~100 cases/minute (peak)

### Dependencies

- PostgreSQL database
- Redis cache
- Azure Service Bus
- Azure Key Vault
- Azure OpenAI (optional, for AI features)

## Monitoring and Alerting

### Key Dashboards

#### 1. Service Health Dashboard

**URL**: `https://grafana.skishop.com/d/support-health`

**Metrics**:

- Request rate (requests/second)
- P50, P95, P99 latency
- Error rate (%)
- Active pods
- CPU and memory utilization

#### 2. Business Metrics Dashboard

**URL**: `https://grafana.skishop.com/d/support-business`

**Metrics**:

- Cases created per hour
- Cases closed per hour
- Average case resolution time
- SLA breach rate
- AI feature usage

#### 3. Infrastructure Dashboard

**URL**: `https://grafana.skishop.com/d/support-infra`

**Metrics**:

- Database connection pool
- Redis hit rate
- Service Bus message throughput
- Outbox DLQ depth

### Alert Response

#### Critical Alerts

#### Alert: High Error Rate

- **Trigger**: Error rate > 1% for 5 minutes
- **Impact**: Users cannot create or access cases
- **Response**:
  1. Check service logs: `kubectl logs -l app=support-service -n skishop-prod --tail=100`
  2. Check recent deployments: `kubectl rollout history deployment/support-service -n skishop-prod`
  3. If related to recent deployment, initiate rollback
  4. Check database connectivity
  5. Escalate if not resolved in 10 minutes

#### Alert: High Latency

- **Trigger**: P95 latency > 1200ms for 5 minutes
- **Impact**: Degraded user experience
- **Response**:
  1. Check pod resource utilization
  2. Check database slow queries
  3. Check Redis connection status
  4. Scale pods if CPU/memory high: `kubectl scale deployment support-service --replicas=5 -n skishop-prod`
  5. Investigate slow operations in traces

#### Alert: Database Connection Pool Exhaustion

- **Trigger**: Available connections < 5
- **Impact**: Service cannot process requests
- **Response**:
  1. Check for connection leaks in logs
  2. Restart pods to reset connections: `kubectl rollout restart deployment/support-service -n skishop-prod`
  3. Review database queries for long-running transactions
  4. Consider increasing pool size if needed

#### Alert: DLQ Size Exceeded

- **Trigger**: Outbox DLQ size > 50
- **Impact**: Events not being published, affecting downstream services
- **Response**:
  1. Check DLQ messages: Run DLQ replay procedure
  2. Investigate why events failed
  3. Fix underlying issue
  4. Replay messages from DLQ

#### Warning Alerts

#### Alert: AI Failure Rate High

- **Trigger**: AI failure rate > 2% for 10 minutes
- **Impact**: AI features degraded, fallback to rule-based
- **Response**:
  1. Check AI service connectivity
  2. Verify Azure OpenAI quota not exceeded
  3. Review AI service logs for errors
  4. Consider disabling AI temporarily if persistent

#### Alert: Event Ingestion Lag

- **Trigger**: Event processing lag > 5 seconds
- **Impact**: Cases not created promptly from external events
- **Response**:
  1. Check Service Bus message count
  2. Verify event listener is running
  3. Check for backpressure in event processing
  4. Scale pods if needed

## Common Operations

### 1. Viewing Logs

```bash
# View recent logs
kubectl logs -l app=support-service -n skishop-prod --tail=100

# Follow logs
kubectl logs -f -l app=support-service -n skishop-prod

# View logs from specific pod
kubectl logs support-service-7d8f9b6c-xk2m9 -n skishop-prod

# Search for specific case
kubectl logs -l app=support-service -n skishop-prod | grep "caseId=01HK7..."
```

### 2. Checking Service Health

```bash
# Get service status
kubectl get deployment support-service -n skishop-prod

# Check pod health
kubectl get pods -l app=support-service -n skishop-prod

# Check detailed pod status
kubectl describe pod support-service-7d8f9b6c-xk2m9 -n skishop-prod

# Check health endpoint
SERVICE_IP=$(kubectl get service support-service -n skishop-prod -o jsonpath='{.status.loadBalancer.ingress[0].ip}')
curl http://${SERVICE_IP}/actuator/health
```

### 3. Scaling the Service

```bash
# Manual scale up
kubectl scale deployment support-service --replicas=5 -n skishop-prod

# Manual scale down
kubectl scale deployment support-service --replicas=3 -n skishop-prod

# Check HPA status
kubectl get hpa support-service-hpa -n skishop-prod

# Update HPA limits
kubectl patch hpa support-service-hpa -n skishop-prod -p '{"spec":{"maxReplicas":15}}'
```

### 4. Database Operations

```bash
# Connect to database
psql -h psql-skishop-support-prod.postgres.database.azure.com \
  -U supportadmin -d supportdb

# Check active connections
SELECT count(*) FROM pg_stat_activity WHERE datname = 'supportdb';

# Check slow queries
SELECT pid, now() - query_start AS duration, query
FROM pg_stat_activity
WHERE state = 'active' AND now() - query_start > interval '5 seconds';

# Kill long-running query (if needed)
SELECT pg_terminate_backend(pid);
```

### 5. Cache Operations

```bash
# Connect to Redis
redis-cli -h redis-skishop-support-prod.redis.cache.windows.net \
  -p 6380 --tls -a <PASSWORD>

# Check cache stats
INFO stats

# Check keyspace
INFO keyspace

# Clear specific key pattern (use with caution)
SCAN 0 MATCH "cart:*" COUNT 100
# Then delete keys as needed
```

## Troubleshooting

### Issue: Cases Not Being Created

**Symptoms**: POST requests to `/api/v1/support/cases` return 500 errors

**Diagnosis**:

1. Check application logs for errors
2. Verify database connectivity
3. Check database connection pool

**Resolution**:

```bash
# Check logs
kubectl logs -l app=support-service -n skishop-prod | grep ERROR

# Check database connectivity
kubectl exec -it support-service-7d8f9b6c-xk2m9 -n skishop-prod -- \
  curl http://localhost:8090/actuator/health

# If database connection issue, restart pods
kubectl rollout restart deployment/support-service -n skishop-prod
```

### Issue: High Memory Usage

**Symptoms**: Pods approaching memory limit, frequent OOM kills

**Diagnosis**:

1. Check pod memory usage
2. Review heap dump if available
3. Check for memory leaks

**Resolution**:

```bash
# Check memory usage
kubectl top pods -l app=support-service -n skishop-prod

# Get heap dump (if pod still running)
kubectl exec support-service-7d8f9b6c-xk2m9 -n skishop-prod -- \
  jcmd 1 GC.heap_dump /tmp/heapdump.hprof

# Increase memory limits if needed
kubectl patch deployment support-service -n skishop-prod -p \
  '{"spec":{"template":{"spec":{"containers":[{"name":"support-service","resources":{"limits":{"memory":"4Gi"}}}]}}}}'
```

### Issue: Event Processing Delayed

**Symptoms**: Cases not being created from external events

**Diagnosis**:

1. Check Service Bus message count
2. Verify event listener is running
3. Check event processing logs

**Resolution**:

```bash
# Check Service Bus queue depth
az servicebus queue show --resource-group rg-skishop-prod \
  --namespace-name sb-skishop-prod \
  --name support-events \
  --query messageCount

# Check event listener logs
kubectl logs -l app=support-service -n skishop-prod | grep "Processing.*event"

# Scale up if backlog is large
kubectl scale deployment support-service --replicas=10 -n skishop-prod
```

### Issue: AI Features Not Working

**Symptoms**: AI classification requests timeout or return errors

**Diagnosis**:

1. Check feature flag status
2. Verify Azure OpenAI connectivity
3. Check AI service logs

**Resolution**:

```bash
# Check feature flag
az appconfig kv show --name appconfig-skishop-prod \
  --key FEAT_SUPPORT_AI_CLASSIFICATION

# Check AI logs
kubectl logs -l app=support-service -n skishop-prod | grep "AI classification"

# Temporarily disable AI if needed
az appconfig kv set --name appconfig-skishop-prod \
  --key FEAT_SUPPORT_AI_CLASSIFICATION \
  --value false --yes
```

## Incident Response

### Incident Severity Levels

- **SEV1**: Complete service outage (cannot create cases)
- **SEV2**: Degraded performance (high latency, partial failures)
- **SEV3**: Minor issues (single feature degraded)

### Response Procedures

#### SEV1 - Complete Outage

1. **Immediate Actions** (0-5 minutes):
   - Acknowledge incident in PagerDuty
   - Post incident in #incidents Slack channel
   - Check service status: `kubectl get pods -n skishop-prod`
   - Check recent deployments: `kubectl rollout history deployment/support-service -n skishop-prod`

2. **Diagnosis** (5-15 minutes):
   - Review application logs
   - Check database connectivity
   - Check infrastructure health (AKS, Service Bus, Redis)
   - Identify root cause

3. **Mitigation** (15-30 minutes):
   - If deployment-related: Initiate rollback
   - If database issue: Restore from backup if needed
   - If infrastructure issue: Engage Azure support
   - Enable read-only mode if write path is broken

4. **Recovery Verification** (30-45 minutes):
   - Run smoke tests
   - Verify metrics return to normal
   - Monitor for 15 minutes
   - Post all-clear in incident channel

5. **Post-Incident** (Within 72 hours):
   - Write incident report
   - Schedule postmortem meeting
   - Create action items for prevention
   - Update runbook with learnings

## Maintenance Procedures

### 1. DLQ Replay Procedure

When messages accumulate in the Dead Letter Queue:

```bash
# View DLQ messages
az servicebus queue message browse \
  --resource-group rg-skishop-prod \
  --namespace-name sb-skishop-prod \
  --queue-name support-events-dlq \
  --max-count 10

# Manual replay (if safe to do so)
# 1. Fix underlying issue first
# 2. Re-queue messages from DLQ
# 3. Monitor for successful processing
```

### 2. Database Backup and Restore

**Backup** (automated daily):

```bash
# Verify backup exists
az postgres flexible-server backup list \
  --resource-group rg-skishop-prod \
  --server-name psql-skishop-support-prod

# Manual backup trigger
az postgres flexible-server backup create \
  --resource-group rg-skishop-prod \
  --server-name psql-skishop-support-prod
```

**Restore** (if needed):

```bash
# Restore to point in time
az postgres flexible-server restore \
  --resource-group rg-skishop-prod \
  --name psql-skishop-support-restore \
  --source-server psql-skishop-support-prod \
  --restore-time "2024-01-15T10:30:00Z"
```

### 3. Secret Rotation

**Rotate database password**:

```bash
# 1. Generate new password
NEW_PASSWORD=$(openssl rand -base64 32)

# 2. Update in database
az postgres flexible-server update \
  --resource-group rg-skishop-prod \
  --name psql-skishop-support-prod \
  --admin-password "$NEW_PASSWORD"

# 3. Update Key Vault
az keyvault secret set --vault-name kv-skishop-prod \
  --name "support-db-password" \
  --value "$NEW_PASSWORD"

# 4. Restart pods to pick up new secret
kubectl rollout restart deployment/support-service -n skishop-prod
```

### 4. SLA Timer Reset

If SLA timers need to be reset for a case:

```sql
-- Connect to database
psql -h psql-skishop-support-prod.postgres.database.azure.com \
  -U supportadmin -d supportdb

-- Update SLA timer for specific case
UPDATE support.support_case_sla_timer
SET due_at = NOW() + INTERVAL '4 hours',
    status = 'ACTIVE'
WHERE case_id = '01HK7XXXXXXXXXXXXXXXXXXX'
  AND sla_type = 'RESPONSE';
```

### 5. Projection Rebuild

If search projection gets out of sync:

```bash
# 1. Clear existing projection
# 2. Trigger rebuild job (implement rebuild endpoint)
curl -X POST http://${SERVICE_IP}/actuator/rebuild-projection \
  -H "X-Admin-Token: <ADMIN_TOKEN>"

# 3. Monitor rebuild progress
kubectl logs -f -l app=support-service -n skishop-prod | grep "Rebuild"
```

## Emergency Procedures

### Enable Read-Only Mode

If write path is broken but reads are working:

```bash
az appconfig kv set --name appconfig-skishop-prod \
  --key SAFE_SUPPORT_READ_ONLY_MODE \
  --value true --yes

# This allows:
# - GET requests to work
# - POST/PUT/PATCH/DELETE return 503 Service Unavailable
```

### Complete Service Shutdown

Only in extreme circumstances:

```bash
# Scale to 0 replicas
kubectl scale deployment support-service --replicas=0 -n skishop-prod

# Update status page
# Notify stakeholders
# Investigate and fix issue
# Scale back up when ready
```

## Contact Information

### On-Call Rotation

| Week | Primary | Secondary |
|------|---------|-----------|
| Current | Check PagerDuty | Check PagerDuty |

### Escalation Path

1. **On-Call Engineer** (Primary)
2. **Engineering Lead** (Secondary)
3. **Platform Team** (Infrastructure issues)
4. **Database Team** (Database issues)
5. **Security Team** (Security incidents)

### Communication Channels

- **Incidents**: #incidents (Slack)
- **Service Alerts**: #support-service-alerts (Slack)
- **Team Channel**: #support-service-team (Slack)
- **Email**: <support-service-team@skishop.com>
