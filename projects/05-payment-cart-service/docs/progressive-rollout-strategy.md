# Progressive Rollout Strategy

## Overview

This document outlines the progressive rollout strategy for the Payment Cart Service Phase 5 production release.

## Rollout Stages

### Stage 1: Canary (1% Traffic) - Duration: 2 hours

**Objective**: Validate production behavior with minimal user impact

**Actions**:

```bash

# Deploy canary version

kubectl apply -f deployment/canary-deployment.yaml

# Route 1% traffic to canary

kubectl apply -f deployment/traffic-split-1pct.yaml

```text

**Success Criteria**:

- Error rate < 0.1%
- p95 latency < 350ms
- No increase in customer support tickets
- Zero critical errors in logs

**Monitoring**:

- Grafana dashboard: Payment Cart Service Overview
- Alerts: All green (no firing alerts)
- Custom metrics: checkout_success_rate > 99.9%

**Rollback Trigger**:

- Error rate > 1%
- p95 latency > 1000ms
- Critical application errors
- Customer-reported issues > 5

---

### Stage 2: Small Release (10% Traffic) - Duration: 4 hours

**Objective**: Expand release to larger audience while maintaining close monitoring

**Actions**:

```bash

# Scale canary to 10%

kubectl apply -f deployment/traffic-split-10pct.yaml

# Enable additional logging

curl -X POST http://payment-cart-service/actuator/loggers/com.skishop.platform.cart \

  -H "Content-Type: application/json" \
  -d '{"configuredLevel":"DEBUG"}'

```text

**Success Criteria**:

- All Stage 1 criteria maintained
- Saga failure rate < 1%
- Outbox dispatch lag < 5s
- Redis hit rate > 80%
- Database connection pool < 70% utilization

**Monitoring**:

- Database query performance
- Outbox event processing rate
- Circuit breaker states (all CLOSED)
- Payment gateway integration latency

**Rollback Trigger**:

- Any Stage 1 rollback trigger
- Saga failure rate > 2%
- Outbox lag > 15s
- Database connection pool > 90%

---

### Stage 3: Medium Release (25% Traffic) - Duration: 6 hours

**Objective**: Validate performance under significant load

**Actions**:

```bash

# Scale to 25%

kubectl apply -f deployment/traffic-split-25pct.yaml

# Disable DEBUG logging (if performance impact observed)

curl -X POST http://payment-cart-service/actuator/loggers/com.skishop.platform.cart \

  -H "Content-Type: application/json" \
  -d '{"configuredLevel":"INFO"}'

```text

**Success Criteria**:

- All previous criteria maintained
- Multi-tender checkout success rate > 99%
- Abandoned cart detection running smoothly
- Admin tooling functional (tested by ops team)

**Load Test Validation**:

```bash

# Run load test at current traffic level

cd loadtest
./run-loadtest.sh

```text

Expected: All thresholds pass

**Rollback Trigger**:

- Any previous rollback triggers
- Load test failures
- Multi-tender authorization failures > 1%

---

### Stage 4: Large Release (50% Traffic) - Duration: 8 hours

**Objective**: Approach full production load

**Actions**:

```bash

# Scale to 50%

kubectl apply -f deployment/traffic-split-50pct.yaml

# Verify autoscaling behavior

kubectl get hpa payment-cart-service-hpa -w

```text

**Success Criteria**:

- All previous criteria maintained
- HPA scaling working correctly (3-10 pods)
- No resource exhaustion (CPU, memory, connections)
- Payment reconciliation jobs completing successfully

**Stress Test**:

```bash

# Chaos engineering validation

curl -X POST http://payment-cart-service/api/v1/chaos/enable \

  -H "X-Admin-User: <release-team@example.com>"

curl -X POST http://payment-cart-service/api/v1/chaos/scenario/PAYMENT_LATENCY_SPIKE

# Monitor for 15 minutes, then disable

curl -X POST http://payment-cart-service/api/v1/chaos/disable

```text

Expected: Circuit breaker triggers, service degrades gracefully, recovers after chaos disabled

**Rollback Trigger**:

- Any previous rollback triggers
- Autoscaling not functioning
- Resource exhaustion
- Chaos test failures

---

### Stage 5: Full Release (100% Traffic) - Duration: 24 hours monitoring

**Objective**: Complete rollout to all traffic

**Actions**:

```bash

# Full rollout

kubectl apply -f deployment/production-deployment.yaml

# Remove canary deployment

kubectl delete deployment payment-cart-service-canary -n payment-cart

```text

**Success Criteria**:

- All previous criteria maintained for 24 hours
- Business metrics align with projections:
  - Checkout conversion rate within ±5% of baseline
  - Abandoned cart rate < 70%
  - Multi-tender adoption > 5% of checkouts
- No customer escalations

**Final Validation**:

```bash

# Run full load test at peak traffic

export PEAK_VUS=200
./loadtest/run-loadtest.sh

# Verify all operational metrics

curl http://payment-cart-service/actuator/metrics | jq

```text

**Post-Rollout**:

- Publish release notes
- Update documentation
- Conduct retrospective
- Celebrate! 🎉

---

## Rollback Procedure

### Quick Rollback (< 5 minutes)

```bash

# Immediate rollback to previous version

kubectl rollout undo deployment/payment-cart-service -n payment-cart

# Verify rollback

kubectl rollout status deployment/payment-cart-service -n payment-cart

# Check health

curl http://payment-cart-service/actuator/health

```text

### Traffic Shift Rollback (< 2 minutes)

```bash

# Shift all traffic to stable version

kubectl apply -f deployment/traffic-split-0pct.yaml

# This keeps new version deployed but sends no traffic

```text

### Full Rollback with Data Migration (if needed)

```bash

# If database schema changed

kubectl exec -it payment-cart-db-0 -- psql -U payment_cart_user payment_cart

# Run rollback migration

\i /migrations/rollback-phase5.sql

```text

---

## Monitoring Dashboard

During rollout, monitor:

### Golden Signals

- **Latency**: Checkout p95, p99
- **Traffic**: Requests per second
- **Errors**: Error rate, 5xx responses
- **Saturation**: CPU, memory, connection pools

### Business Metrics

- Checkout conversion rate
- Cart abandonment rate
- Multi-tender usage
- Recovery email effectiveness

### Infrastructure

- Pod count (HPA behavior)
- Database connections
- Redis hit rate
- Outbox dispatch lag

---

## Communication Plan

### Pre-Rollout (1 week before)

- Send release notes to stakeholders
- Notify customer support team
- Update status page with planned deployment window
- Schedule war room for rollout day

### During Rollout

- Slack channel: #payment-cart-rollout
- War room: Zoom link in calendar
- Status updates every 2 hours
- Incident escalation path activated

### Post-Rollout

- Success announcement in #general
- Metrics summary email to stakeholders
- Retrospective meeting scheduled
- Documentation updates published

---

## Stakeholder Approval

| Stakeholder | Role | Approval Status | Date |
|-------------|------|-----------------|------|
| Engineering Lead | Technical Review | ✅ Approved | 2025-10-16 |
| Product Manager | Business Impact | Pending | - |
| Security Team | Security Assessment | Pending | - |
| Operations | Runbook Review | Pending | - |
| Compliance | PCI Validation | Pending | - |

---

## Rollout Checklist

### Pre-Rollout

- [ ] All tests passing (unit, integration, load)
- [ ] Security scan completed (SAST, DAST)
- [ ] Dependency vulnerabilities reviewed
- [ ] Runbooks updated and reviewed
- [ ] Monitoring dashboards configured
- [ ] Alerts tested and validated
- [ ] Rollback procedure tested
- [ ] Customer support team trained
- [ ] Communication plan activated

### During Rollout

- [ ] Stage 1 (1%) success criteria met
- [ ] Stage 2 (10%) success criteria met
- [ ] Stage 3 (25%) success criteria met
- [ ] Stage 4 (50%) success criteria met
- [ ] Stage 5 (100%) deployed
- [ ] 24-hour soak test passed

### Post-Rollout

- [ ] Release notes published
- [ ] Metrics validated
- [ ] Customer support handoff complete
- [ ] Retrospective conducted
- [ ] Documentation updated
- [ ] Residual risks documented

---

## Revision History

| Date | Author | Changes |
|------|--------|---------|
| 2025-10-16 | Copilot | Initial rollout strategy |
