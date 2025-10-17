# Payment Gateway Degradation Runbook

## Overview

This runbook provides step-by-step procedures for responding to payment gateway degradation or outages affecting the Payment Cart Service.

## Severity Classification

- **SEV1**: Payment gateway completely unavailable (100% failure rate)
- **SEV2**: Payment gateway degraded (>10% failure rate or >5s latency)
- **SEV3**: Intermittent payment issues (<10% failure rate)

## Detection

**Automated Alerts:**

- `PaymentAuthorizationFailureRateHigh` (>2% for 10m)
- `CheckoutLatencyCritical` (p95 >2.0s for 2m)
- `CircuitBreakerOpen` (payment circuit open for 2m)

**Symptoms:**

- Increased checkout failures in Grafana dashboard
- Circuit breaker state shows OPEN for payment gateway
- Customer reports of checkout failures
- Payment authorization timeout errors in logs

## Immediate Actions (First 5 Minutes)

### 1. Assess Impact

```bash

# Check current failure rate

curl http://localhost:8083/actuator/prometheus | grep payment_authorization_failures

# Check circuit breaker state

curl http://localhost:8083/actuator/health | jq '.components.circuitBreakers'

# Check active checkout sagas

curl http://localhost:8083/actuator/metrics/cart.saga.active | jq

```text

### 2. Enable Circuit Breaker Override (If Not Auto-Triggered)

```bash

# Manually force circuit open if needed

curl -X POST http://localhost:8083/actuator/circuitbreakers/payment/forceOpen

```text

### 3. Notify Stakeholders

- Escalate to payment team via PagerDuty
- Post incident in #incidents Slack channel
- Update status page with "Checkout Degraded" message

## Investigation Steps

### 1. Check Payment Gateway Status

```bash

# Ping payment gateway health endpoint

curl https://payment-gateway.example.com/health

# Review gateway status dashboard

# URL: https://payment-provider.example.com/dashboard

```text

### 2. Review Recent Deployments

```bash

# Check recent deployments to payment cart service

kubectl get deployments -n payment-cart -o wide

# Check rollout history

kubectl rollout history deployment/payment-cart-service -n payment-cart

```text

### 3. Analyze Logs

```bash

# Search for payment authorization errors

kubectl logs -n payment-cart deployment/payment-cart-service \

  --since=30m | grep "PaymentAuthorizationException"

# Check for timeout patterns

kubectl logs -n payment-cart deployment/payment-cart-service \

  --since=30m | grep "TimeoutException.*payment"

```text

### 4. Check Metrics

Review Grafana dashboard panels:

- Payment Authorization Success Rate (should be >98%)
- Payment Authorization Latency (p95 should be <500ms)
- Active Circuit Breakers

## Mitigation Options

### Option 1: Wait for Circuit Breaker Recovery (SEV3)

If failure rate is low and circuit breaker is functioning:

- Monitor circuit breaker state transitions
- Wait for automatic recovery (circuit moves to HALF_OPEN after 30s)
- Verify health check success before allowing traffic

**Timeline**: 1-2 minutes

### Option 2: Increase Circuit Breaker Thresholds (SEV2)

Temporarily relax thresholds during known gateway maintenance:

```bash

# Update application.yml via ConfigMap

kubectl edit configmap payment-cart-config -n payment-cart

# Change:

resilience4j:
  circuitbreaker:
    instances:
      payment:
        failure-rate-threshold: 30  # Increase from 10%
        wait-duration-in-open-state: 60s  # Increase from 30s

# Restart pods to apply

kubectl rollout restart deployment/payment-cart-service -n payment-cart

```text

**Timeline**: 2-3 minutes

### Option 3: Enable Fallback Payment Processing (SEV1/SEV2)

If gateway is down but checkout must continue:

```bash

# Enable fallback mode (queues payment intents for later processing)

curl -X POST http://localhost:8083/api/v1/admin/config/enable-payment-fallback \

  -H "X-Admin-Reason: Payment gateway outage - SEV1" \
  -H "X-Admin-User: <oncall@example.com>"

```text

**Note**: This allows checkouts to complete with PENDING payment status.

Payments must be processed later via batch reconciliation.

**Timeline**: 1 minute

### Option 4: Rollback Recent Deployment (SEV1)

If issue started after recent deployment:

```bash

# Rollback to previous version

kubectl rollout undo deployment/payment-cart-service -n payment-cart

# Monitor rollback progress

kubectl rollout status deployment/payment-cart-service -n payment-cart

# Verify health

curl http://payment-cart-service.payment-cart.svc.cluster.local:8083/actuator/health

```text

**Timeline**: 3-5 minutes

## Recovery Verification

### 1. Monitor Success Rate

```bash

# Watch payment success rate recover

watch -n 5 'curl -s http://localhost:8083/actuator/prometheus | \
  grep payment_authorization_successes'

```text

### 2. Check Circuit Breaker State

```bash

# Verify circuit is CLOSED

curl http://localhost:8083/actuator/health | \
  jq '.components.circuitBreakers.details.payment.state'

```text

### 3. Validate Sample Checkout

```bash

# Create test cart

CART_ID=$(curl -X POST http://localhost:8083/api/v1/carts \

  -H "Content-Type: application/json" \
  -d '{"userId":"test-user","channel":"WEB"}' | jq -r '.cartId')

# Add item

curl -X POST http://localhost:8083/api/v1/carts/${CART_ID}/items \

  -H "Content-Type: application/json" \
  -d '{"sku":"TEST-SKU","quantity":1,"unitPrice":100,"productName":"Test"}'

# Attempt checkout

curl -X POST http://localhost:8083/api/v1/carts/${CART_ID}/checkout \

  -H "Content-Type: application/json" \
  -d '{"shippingAddress":"Test","billingAddress":"Test"}'

```text

Expected: HTTP 200/202 with valid checkout token

## Post-Incident Actions

### 1. Process Queued Payments (If Fallback Was Used)

```bash

# List pending payment intents

curl http://localhost:8083/api/v1/admin/payments/pending | jq

# Trigger batch reconciliation

curl -X POST http://localhost:8083/api/v1/admin/payments/reconcile \

  -H "X-Admin-Reason: Processing payments from SEV1 incident ${INCIDENT_ID}" \
  -H "X-Admin-User: <oncall@example.com>"

```text

### 2. Restore Normal Circuit Breaker Configuration

If thresholds were relaxed, restore original values:

```bash
kubectl edit configmap payment-cart-config -n payment-cart

# Revert to original thresholds

kubectl rollout restart deployment/payment-cart-service -n payment-cart

```text

### 3. Document Incident

- Create postmortem ticket
- Document root cause
- Identify preventive actions
- Update runbook with lessons learned

### 4. Customer Communication

- Send recovery notification if customers were notified
- Apologize for any abandoned checkouts
- Offer support for failed transactions

## Escalation Path

1. **L1**: On-call engineer → Payment team on-call
2. **L2**: Engineering manager → Payment gateway vendor support
3. **L3**: CTO → Executive escalation

## Related Runbooks

- [Outbox Event Replay](./outbox-event-replay.md)
- [Checkout Saga Restart](./checkout-saga-restart.md)
- [Database Connection Pool Exhaustion](./database-connection-pool.md)

## Contacts

- Payment Team: <payment-team@example.com>
- Payment Gateway Support: <support@payment-gateway.example.com>
- Incident Commander: +1-555-0100

## Revision History

| Date | Author | Changes |
|------|--------|---------|
| 2025-10-16 | Copilot | Initial version |
