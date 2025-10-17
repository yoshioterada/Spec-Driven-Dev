# Sales Management Service - Admin Operations Runbook

## Overview

This runbook provides operational procedures for Sales Management Service administrators.

**Service:** Sales Management Service  
**Version:** 1.0.0  
**Last Updated:** 2025-10-16  
**Spec Reference:** §6.4, §5.2

## Table of Contents

- [Access Control](#access-control)
- [Common Operations](#common-operations)
- [Incident Response](#incident-response)
- [Monitoring & Alerts](#monitoring-alerts)
- [Troubleshooting](#troubleshooting)

## Access Control

### Required Permissions

Admin operations require `SCOPE_sales.admin` authority in JWT token.

**Example JWT Claims:**

```json
{
  "scp": "sales.admin sales.read",
  "roles": ["admin"]
}

```text

### Endpoints

All admin endpoints are protected with `@PreAuthorize("hasAuthority('SCOPE_sales.admin')")`:

- `POST /api/v1/admin/outbox/retry` - Retry failed events
- `GET /api/v1/admin/outbox/failed` - List failed events
- `DELETE /api/v1/admin/outbox/{id}` - Remove DLQ event
- `GET /api/v1/procurement-tasks` - View procurement tasks

## Common Operations

### 1. Retry Failed Outbox Events

**Use Case:** Events stuck in DLQ due to transient failures

**Command:**

```bash
curl -X POST https://api.skishop.com/api/v1/admin/outbox/retry \

  -H "Authorization: Bearer ${ADMIN_TOKEN}" \
  -H "Content-Type: application/json" \
  -d '{"eventIds": ["event-123", "event-456"]}'

```text

**Expected Response:**

```json
{
  "retriedCount": 2,
  "failedCount": 0
}

```text

**Audit Trail:** Emits `Audit.Security.EventLogged` with:
- `actor`: JWT sub claim (hashed)
- `action`: "RETRY_OUTBOX_EVENTS"
- `resource_type`: "outbox_event"
- `ip`: Request IP address
- `trace_id`: Current trace ID

### 2. View Failed Events

**Use Case:** Investigate DLQ events

**Command:**

```bash
curl -X GET https://api.skishop.com/api/v1/admin/outbox/failed \

  -H "Authorization: Bearer ${ADMIN_TOKEN}"

```text

**Expected Response:**

```json
[
  {
    "id": "event-123",
    "eventType": "Order.Order.Created",
    "status": "FAILED",
    "retryCount": 5,
    "lastError": "Connection timeout",
    "createdAt": "2025-10-16T10:00:00Z"
  }
]

```text

### 3. Remove DLQ Event

**Use Case:** Permanently remove invalid/corrupted event

**Command:**

```bash
curl -X DELETE https://api.skishop.com/api/v1/admin/outbox/event-123 \

  -H "Authorization: Bearer ${ADMIN_TOKEN}"

```text

**⚠️ Warning:** This permanently deletes the event. Ensure proper approval before execution.

**Audit Trail:** Records deletion with before/after hashes.

## Incident Response

### SEV1: Checkout Outage

**Symptoms:**

- `order.created.total` metric flat
- Multiple 500 errors on `/api/v1/orders`
- Cart checkout events not processing

**Immediate Actions:**

1. Check service health: `GET /actuator/health`
2. Review recent deployments
3. Check Redis connectivity
4. Check Service Bus connectivity
5. Review logs for exceptions

**Escalation:**

- On-call: <ops-team@skishop.com>
- Slack: #incident-response

### SEV2: Inventory Sync Lag

**Symptoms:**

- `inventory.reservation.latency.p95` > 5s
- Orders stuck in WAITING_FOR_INVENTORY

**Investigation:**

1. Check `order.checkout.event.lag` metric
2. Review InventoryEventConsumer logs
3. Check Service Bus message backlog
4. Verify inventory service health

**Mitigation:**

- Increase consumer concurrency (if CPU allows)
- Enable circuit breaker for inventory calls
- Consider manual reservation confirmation

### SEV3: Notification Delay

**Symptoms:**

- Customer emails delayed
- `notification.delivery.lag` metric high

**Investigation:**

1. Check outbox dispatcher status
2. Review failed event count
3. Check notification service health

**Mitigation:**

- Retry failed notifications via admin API
- Check DLQ for stuck events

## Monitoring & Alerts

### Key Metrics

| Metric | Threshold | Alert |
|--------|-----------|-------|
| `order.checkout.latency.p95` | > 1200ms | 5 min |
| `payment.authorization.failure_rate` | > 2% | 10 min |
| `inventory.reservation.latency.p95` | > 5000ms | 5 min |
| `order.created.error_rate` | > 1% | 5 min |
| `outbox.dlq.size` | > 50 | immediate |

### Dashboards

- **Order Lifecycle:** grafana.skishop.com/d/order-lifecycle
- **Payment Flow:** grafana.skishop.com/d/payment-flow
- **Event Processing:** grafana.skishop.com/d/event-processing

### Log Queries (Kibana)

**Failed Order Creations:**

```text
service:sales-management-service AND level:ERROR AND message:"Order creation failed"

```text

**Payment Failures:**

```text
service:sales-management-service AND event.type:"Payment.Payment.Failed"

```text

**Compensation Executions:**

```text
service:sales-management-service AND action:"compensate"

```text

## Troubleshooting

### Issue: Orders Stuck in PAYMENT_PENDING

**Diagnostic Steps:**

1. Check payment service health
2. Review saga state: Query `order_saga` table
3. Check for circuit breaker open state
4. Review payment event processing logs

**Resolution:**

- If payment service down: Wait for recovery, saga will retry
- If circuit breaker open: Reset via actuator endpoint
- If event lost: Manual saga event trigger (contact engineering)

### Issue: Duplicate Orders

**Diagnostic Steps:**

1. Check `order.idempotency.duplicate` metric
2. Review Redis connectivity
3. Check for missing `Idempotency-Key` headers

**Resolution:**

- Verify client sends `Idempotency-Key` header
- Check Redis TTL configuration (should be 30 min)
- Review application logs for idempotency service errors

### Issue: High Memory Usage

**Diagnostic Steps:**

1. Check heap usage: `/actuator/metrics/jvm.memory.used`
2. Review Redis connection pool
3. Check for memory leaks in saga state machines

**Resolution:**

- Restart service if OOM imminent
- Increase heap size if consistently high
- Review saga state machine cleanup

## Emergency Contacts

- **On-Call Engineer:** <ops-team@skishop.com>
- **Platform Team:** <platform-team@skishop.com>
- **Security Team:** <security@skishop.com>

## Audit Log Access

All admin operations are logged with:

- **Actor Hash:** SHA-256 of user ID
- **Action:** Operation performed
- **Resource:** Affected resource
- **IP Address:** Source IP
- **Before/After Hash:** State changes

**Query Audit Logs:**

```text
index:audit-logs AND service:sales-management-service AND actor_hash:${USER_HASH}

```text

## References

- Design Specification: `design-docs/04-Sales-Management-Service.md`
- API Documentation: `openapi/order.yaml`
- Metrics Guide: `docs/METRICS.md`
- Security Policy: `docs/SECURITY.md`
