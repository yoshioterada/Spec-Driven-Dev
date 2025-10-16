# Operations Runbook - Sales Management Service

## Overview

This runbook provides operational procedures for the Sales Management Service, including incident response, troubleshooting, and routine maintenance tasks.

## Quick Reference

### Service Endpoints

- Health: `GET /actuator/health`
- Metrics: `GET /actuator/metrics`
- Prometheus: `GET /actuator/prometheus`

### Key Metrics

- `order.checkout.latency` - Checkout operation latency (Target: p95 < 1200ms)
- `payment.authorization.failure.total` - Payment failures (Alert: > 2% for 10min)
- `inventory.reservation.failure.total` - Inventory failures
- `outbox.event.failed.total` - Failed event publications

## Incident Response

### SEV1: Checkout Outage

**Symptoms:**

- `/api/v1/orders` returning 500 errors
- `order.checkout.latency` p95 > 5000ms
- Zero order creation rate

**Initial Response:**

1. Check health endpoint: `curl http://localhost:8084/actuator/health`
2. Review recent logs for exceptions
3. Check database connectivity
4. Verify Redis availability
5. Check outbox event backlog

**Mitigation:**

- If database issue: Scale read replicas, check connection pool
- If Redis issue: Service degrades gracefully without cache
- If outbox backlog: Run DLQ replay (see below)

**Recovery Steps:**

1. Identify root cause from logs/metrics
2. Apply fix (restart, scale, config change)
3. Monitor recovery via Grafana dashboard
4. Verify end-to-end order creation

**Postmortem:** Required within 72 hours

---

### SEV2: Payment Authorization Lag

**Symptoms:**

- `payment.authorization.failure.total` > 2% for 10+ minutes
- Orders stuck in PAYMENT_PENDING status
- Circuit breaker to payment service OPEN

**Initial Response:**

1. Check circuit breaker status in logs
2. Verify payment service health
3. Review payment event lag metrics
4. Check Service Bus delivery metrics

**Mitigation:**

- Circuit breaker will auto-recover after 30s
- Manual intervention: Restart payment event consumers
- Check payment service status with team

**Recovery Steps:**

1. Wait for circuit breaker half-open transition
2. Monitor success rate of retries
3. If persistent: Escalate to payment team
4. Consider manual order compensation

---

### SEV3: Outbox Event Backlog

**Symptoms:**

- Growing number of PENDING outbox events
- Outbox dispatcher lag > 60 seconds
- Events not appearing in downstream services

**Initial Response:**

1. Check outbox status: `GET /api/v1/admin/outbox/status-counts`
2. Review outbox dispatcher logs
3. Check Service Bus connectivity
4. Verify event schema compatibility

**Mitigation:**

- Outbox dispatcher runs every 5 seconds automatically
- Max 5 retries before DLQ
- Events preserved in database

**Recovery Steps:**

1. For temporary issues: Wait for auto-recovery
2. For failed events: Run DLQ replay
3. For schema issues: Fix schema and replay
4. Monitor outbox metrics for recovery

## Operational Procedures

### DLQ Replay (Dead Letter Queue)

**When to use:**

- Events failed after max retries
- Service Bus was temporarily unavailable
- Event schema was temporarily incompatible

**Procedure:**

```bash
# Check failed event count
curl http://localhost:8084/api/v1/admin/outbox/failed

# Retry all failed events
curl -X POST http://localhost:8084/api/v1/admin/outbox/failed/retry-all

# Retry specific event
curl -X POST http://localhost:8084/api/v1/admin/outbox/failed/{eventId}/retry
```

**Monitoring:**

- Watch `outbox.event.published.total` metric
- Check Service Bus delivery confirmations
- Verify downstream service processing

---

### Saga Restart

**When to use:**

- Order stuck in intermediate state
- Payment authorized but not captured
- Inventory reserved but not confirmed

**Procedure:**

```bash
# View order timeline
curl http://localhost:8084/api/v1/orders/{orderId}/timeline

# Check current order status
curl http://localhost:8084/api/v1/orders/{orderId}

# Manual compensation steps:
# 1. Identify stuck state from timeline
# 2. Determine required action (release inventory, refund payment)
# 3. Use admin endpoints to trigger compensation
# 4. Verify state transition in timeline
```

**Validation:**

- Order history shows compensation event
- Downstream services reflect changes
- Customer sees correct status

---

### Procurement Task Escalation

**When to use:**

- Procurement task stuck in PENDING > 48 hours
- Vendor not responding
- Expected ship date passed

**Procedure:**

```bash
# List pending tasks
curl http://localhost:8084/api/v1/procurement-tasks

# View specific order tasks
curl http://localhost:8084/api/v1/procurement-tasks/order/{orderId}

# Assign vendor
curl -X POST "http://localhost:8084/api/v1/procurement-tasks/{taskId}/assign-vendor?vendorId=V123&expectedShipDate=2025-11-01T00:00:00Z"

# Mark completed when received
curl -X POST http://localhost:8084/api/v1/procurement-tasks/{taskId}/complete
```

**Escalation Path:**

1. Check vendor communication logs
2. Contact vendor via established channel
3. If no response in 24h: Escalate to procurement manager
4. Consider alternate vendor if critical

---

### Performance Degradation

**Symptoms:**

- Checkout latency p95 > 1200ms (SLO breach)
- Saga execution p95 > 2000ms
- High database query time

**Investigation:**

1. Check database slow query log
2. Review recent deployment changes
3. Check cache hit ratio in Redis
4. Verify index usage in queries
5. Review connection pool metrics

**Mitigation:**

- Scale horizontally if CPU/memory constrained
- Add database read replicas if read-heavy
- Warm cache if cold start issue
- Review query execution plans

---

## Routine Maintenance

### Daily Tasks

- Review outbox failed event count
- Check SLO compliance (p95 latency)
- Monitor payment failure rate
- Review procurement task backlog

### Weekly Tasks

- Analyze slow query logs
- Review Grafana dashboards
- Check for dependency updates
- Test DLQ replay procedure

### Monthly Tasks

- Chaos testing exercises
- Review and update runbooks
- Capacity planning review
- Performance testing

---

## Troubleshooting Guide

### High Memory Usage

- Check for connection leaks
- Review cache size configuration
- Monitor JVM heap metrics
- Consider increasing pod limits

### Database Connection Pool Exhausted

- Check for long-running transactions
- Review connection timeout settings
- Scale connection pool if needed
- Identify slow queries

### Redis Connection Failures

- Service degrades gracefully
- Check Redis cluster health
- Verify network connectivity
- Review Redis logs

---

## Monitoring & Alerts

### Golden Signals

**Latency:**

- Target: p95 < 1200ms for checkout
- Alert: p95 > 1500ms for 5 minutes

**Traffic:**

- Monitor: Order creation rate
- Alert: 50% drop sustained for 10 minutes

**Errors:**

- Target: Error rate < 1%
- Alert: Error rate > 2% for 5 minutes

**Saturation:**

- Monitor: Database connections, memory, CPU
- Alert: > 80% for 10 minutes

### Dashboard Links

- Grafana: `http://grafana/d/sales-order-lifecycle`
- Prometheus: `http://prometheus:9090`
- Logs: Azure Monitor / Log Analytics

---

## Contact Information

**On-Call Rotation:**

- Primary: Platform Team
- Secondary: Order Management Team
- Escalation: Engineering Manager

**Service Dependencies:**

- Payment Service Team
- Inventory Service Team
- Delivery Service Team
- Platform Infrastructure Team

---

## Change Management

**Deployment Process:**

1. Review change in staging
2. Progressive rollout: 1% → 10% → 50% → 100%
3. Monitor SLO during rollout
4. Rollback criteria: Error rate > 2% or latency > 2x baseline

**Feature Flags:**

- Split shipment: `FEAT_ORDER_SPLIT_SHIP`
- Fraud check: `SAFE_ORDER_FRAUD_CHECK`

**Rollback Procedure:**

1. Disable feature flag if flag-controlled
2. Otherwise: Blue-green switch to previous version
3. Verify metrics return to baseline
4. Post-incident review

---

Last Updated: 2025-10-16
