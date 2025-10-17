# Point Service Operations Runbook

## Service Overview

**Service Name:** Point Service  
**Purpose:** Loyalty point accrual, redemption, expiration, and tier management  
**Technology:** Java 21, Spring Boot 3.5.6, PostgreSQL 16, Redis 7.2  
**Port:** 8086  
**Health Check:** `GET /actuator/health`

---

## Quick Reference

### Key Endpoints

- **Health**: `GET /actuator/health`
- **Metrics**: `GET /actuator/metrics`
- **Prometheus**: `GET /actuator/prometheus`
- **Balance Query**: `GET /api/v1/loyalty/customers/{id}/balance`

### Key Metrics

- `loyalty.points.accrual.latency` - Accrual operation timing
- `loyalty.reservation.failure.rate` - Redemption failures
- `loyalty.outbox.backlog.count` - Pending events
- `loyalty.balance.query.latency` - Query performance

### Critical Thresholds

- Accrual p95 latency > 450ms → **WARN**

- Redemption failure rate > 2% → **ALERT**

- Outbox backlog > 1000 → **ALERT**

- Database connection pool exhaustion → **CRITICAL**

---

## Common Operational Scenarios

### Scenario 1: Accrual Latency Spike

**Symptoms:**

- `loyalty.points.accrual.latency.p95` exceeds 450ms
- Customer complaints about slow checkout
- Increased database query time

**Investigation Steps:**

1. Check database connection pool

   ```bash
   curl http://localhost:8086/actuator/metrics/hikaricp.connections.active

```text

2. Review slow query log

   ```sql
   SELECT * FROM pg_stat_statements 
   WHERE query LIKE '%points_balance%' 
   ORDER BY mean_exec_time DESC LIMIT 10;

```text

3. Check for lock contention

   ```sql
   SELECT * FROM pg_locks WHERE NOT granted;

```text

4. Verify Redis cache hit rate

   ```bash
   curl http://localhost:8086/actuator/metrics/cache.gets

```text

**Resolution:**

- **Immediate**: Scale up database connections in HikariCP config
- **Short-term**: Add database read replicas for balance queries
- **Long-term**: Implement CQRS read model with Redis caching

**Escalation:** If latency > 1s for 10 minutes, page on-call engineer

---

### Scenario 2: Outbox Backlog Growth

**Symptoms:**

- `loyalty.outbox.backlog.count` increasing steadily
- Events not being published to Service Bus
- `OutboxDispatcher` log errors

**Investigation Steps:**

1. Check outbox table size

   ```sql
   SELECT status, COUNT(*) FROM outbox_event GROUP BY status;

```text

2. Check Service Bus connectivity

   ```bash

   # Review application logs for connection errors

   kubectl logs -f <pod-name> | grep "Service Bus"

```text

3. Identify stuck events

   ```sql
   SELECT * FROM outbox_event 
   WHERE status = 'PENDING' 
   AND retry_count >= 5 
   ORDER BY created_at LIMIT 20;

```text

**Resolution:**

- **Immediate**: Restart `OutboxDispatcher` (service restart)
- **Short-term**: Manually replay failed events using admin API
- **Long-term**: Increase dispatcher batch size and polling frequency

**Prevention:**

- Monitor Service Bus health
- Set up alerts for outbox backlog > 500

---

### Scenario 3: Reservation Failure Rate Spike

**Symptoms:**

- `loyalty.reservation.failure.rate` > 2%
- Increased 400/500 errors on redemption endpoint
- Payment service receiving insufficient balance errors

**Investigation Steps:**

1. Check balance synchronization

   ```sql
   SELECT customer_id, available_points, reserved_points 
   FROM points_balance 
   WHERE reserved_points > available_points;

```text

2. Review recent reservations

   ```sql
   SELECT * FROM points_reservation 
   WHERE status = 'ACTIVE' 
   AND created_at > NOW() - INTERVAL '1 hour'
   ORDER BY created_at DESC;

```text

3. Check for expired reservations not cleaned up

   ```sql
   SELECT COUNT(*) FROM points_reservation 
   WHERE status = 'ACTIVE' 
   AND expires_at < NOW();

```text

**Resolution:**

- **Immediate**: Run reservation expiration job manually

  ```bash
  curl -X POST http://localhost:8086/admin/v1/loyalty/reservations/expire \

    -H "Authorization: Bearer ${ADMIN_TOKEN}"

```text

- **Short-term**: Investigate balance drift and run reconciliation
- **Long-term**: Implement proactive reservation monitoring

---

### Scenario 4: Tier Evaluation Delays

**Symptoms:**

- Customers not seeing tier upgrades
- `loyalty.tier.update.success_rate` declining
- Tier evaluation errors in logs

**Investigation Steps:**

1. Check tier progress table

   ```sql

   SELECT current_tier, COUNT(*) 
   FROM tier_progress 
   GROUP BY current_tier;

```text

2. Review tier evaluation logs

   ```bash
   kubectl logs <pod-name> | grep "TierApplicationService"

```text

3. Check for optimistic lock failures

   ```bash
   kubectl logs <pod-name> | grep "OptimisticLockException"

```text

**Resolution:**

- **Immediate**: Manually trigger tier evaluation for affected customers

  ```bash
  curl -X POST http://localhost:8086/api/v1/loyalty/customers/{id}/tiers/evaluate

```text

- **Short-term**: Review retry configuration for tier updates
- **Long-term**: Implement async tier evaluation with eventual consistency

---

### Scenario 5: Point Expiration Job Failure

**Symptoms:**

- Expired points not being deducted
- Customer balance includes expired points
- Scheduled job not running

**Investigation Steps:**

1. Check job execution status

   ```sql

   SELECT * FROM points_expiration 
   WHERE status = 'PENDING' 
   AND expiration_date < NOW();

```text

2. Review job scheduler logs

   ```bash
   kubectl logs <pod-name> | grep "ExpirationService"

```text

3. Check for database deadlocks

   ```sql
   SELECT * FROM pg_stat_activity 
   WHERE state = 'active' AND wait_event_type = 'Lock';

```text

**Resolution:**

- **Immediate**: Manually run expiration job

  ```bash
  curl -X POST http://localhost:8086/admin/v1/loyalty/expiration/run \

    -H "Authorization: Bearer ${ADMIN_TOKEN}"

```text

- **Short-term**: Review scheduled job configuration
- **Long-term**: Implement job execution monitoring and alerting

---

## Database Operations

### Backup & Restore

**Backup:**

```bash

pg_dump -h ${DB_HOST} -U ${DB_USER} -d point_service > backup.sql

```text

**Restore:**

```bash
psql -h ${DB_HOST} -U ${DB_USER} -d point_service < backup.sql

```text

### Point-in-Time Recovery (PITR)

```bash

# Stop service

kubectl scale deployment point-service --replicas=0

# Restore to specific timestamp

pg_restore --dbname=point_service --clean --if-exists \

  --create backup_file.dump

# Start service

kubectl scale deployment point-service --replicas=3

```text

### Common Queries

**Check balance integrity:**

```sql
SELECT 
  pb.customer_id,
  pb.available_points,
  pb.reserved_points,
  COALESCE(SUM(CASE WHEN pj.type = 'ACCRUAL' THEN pj.points ELSE 0 END), 0) AS total_accrued,
  COALESCE(SUM(CASE WHEN pj.type = 'DEDUCTION' THEN pj.points ELSE 0 END), 0) AS total_deducted
FROM points_balance pb
LEFT JOIN points_journal pj ON pb.customer_id = pj.customer_id
GROUP BY pb.customer_id, pb.available_points, pb.reserved_points
HAVING pb.available_points + pb.reserved_points != 
  COALESCE(SUM(CASE WHEN pj.type = 'ACCRUAL' THEN pj.points ELSE 0 END), 0) -
  COALESCE(SUM(CASE WHEN pj.type = 'DEDUCTION' THEN pj.points ELSE 0 END), 0);

```text

**Find customers with high balances:**

```sql
SELECT customer_id, available_points + reserved_points AS total_points
FROM points_balance
ORDER BY total_points DESC
LIMIT 20;

```text

---

## Cache Operations

### Redis Health Check

```bash
redis-cli -h ${REDIS_HOST} -p ${REDIS_PORT} PING

```text

### Clear Cache

```bash
redis-cli -h ${REDIS_HOST} -p ${REDIS_PORT} FLUSHDB

```text

### Check Cache Keys

```bash
redis-cli -h ${REDIS_HOST} -p ${REDIS_PORT} KEYS "loyalty:*"

```text

---

## Event Operations

### Replay Failed Events

```bash
curl -X POST http://localhost:8086/admin/v1/loyalty/replay-outbox \

  -H "Authorization: Bearer ${ADMIN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d '{
    "fromDate": "2025-10-15T00:00:00Z",
    "toDate": "2025-10-16T23:59:59Z",
    "maxRetries": 5
  }'

```text

### Check Event Backlog

```bash
curl http://localhost:8086/actuator/metrics/loyalty.outbox.backlog.count

```text

---

## Monitoring & Alerts

### Key Dashboards

1. **Loyalty Ledger Overview**
   - Accrual/redemption rates
   - Latency percentiles
   - Error rates
   - Active reservations

2. **Loyalty Expiration Ops**
   - Expiration job duration
   - Points expired per day
   - Notification delivery rate

3. **Database Health**
   - Connection pool utilization
   - Query performance
   - Lock contention

### Alert Thresholds

| Metric | Warning | Critical | Action |
|--------|---------|----------|--------|
| Accrual latency p95 | > 450ms | > 1000ms | Check database, scale up |
| Reservation failure rate | > 2% | > 5% | Investigate balance sync |
| Outbox backlog | > 500 | > 1000 | Check Service Bus, replay events |
| Error rate | > 1% | > 5% | Review logs, check dependencies |
| Database connections | > 80% | > 95% | Scale connection pool |

---

## Incident Response

### Severity Levels

- **SEV1 (Critical)**: Service down, data loss risk, checkout blocked
- **SEV2 (High)**: Degraded performance, partial outage, workaround available
- **SEV3 (Medium)**: Non-critical feature impaired, batch job failed
- **SEV4 (Low)**: Minor issue, cosmetic problem, documentation gap

### Escalation Path

1. **Level 1**: On-call engineer (responds within 15 minutes)
2. **Level 2**: Service owner (responds within 30 minutes)
3. **Level 3**: Engineering manager (responds within 1 hour)
4. **Level 4**: VP Engineering (major outage only)

### Communication Channels

- **Slack**: `#point-service-ops`
- **PagerDuty**: Point Service Escalation Policy
- **Status Page**: Update for customer-facing issues

---

## Maintenance Windows

### Planned Maintenance

- **Database Maintenance**: Every Saturday 2-4 AM JST
- **Service Updates**: Rolling deployment, no downtime
- **Cache Flush**: As needed, coordinate with operations

### Pre-Maintenance Checklist

- [ ] Notify stakeholders 48 hours in advance
- [ ] Create rollback plan
- [ ] Backup database
- [ ] Test in staging environment
- [ ] Prepare monitoring dashboard
- [ ] Have rollback script ready

### Post-Maintenance Validation

- [ ] Verify health endpoint returns 200
- [ ] Check key metrics (latency, error rate)
- [ ] Validate sample accrual and redemption
- [ ] Confirm event publishing working
- [ ] Review logs for errors

---

## Contact Information

### Service Owners

- **Primary**: Point Service Team (`<point-service-team@skishop.com>`)
- **On-Call**: Via PagerDuty rotation
- **Slack**: `#point-service-support`

### Dependencies

- **Database**: PostgreSQL Team
- **Cache**: Redis/Infrastructure Team
- **Messaging**: Service Bus/Platform Team
- **Monitoring**: Observability Team

---

## Runbook Version

**Version:** 1.0  
**Last Updated:** 2025-10-16  
**Next Review:** 2026-01-16
