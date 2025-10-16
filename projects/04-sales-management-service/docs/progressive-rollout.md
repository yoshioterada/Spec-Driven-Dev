# Progressive Rollout Plan - Sales Management Service

## Overview

This document outlines the strategy for safely rolling out the Sales Management Service to production using progressive deployment techniques. The goal is to minimize risk by gradually increasing traffic while monitoring for issues.

## Rollout Strategy

### Deployment Approach: Canary with Feature Flags

**Benefits:**

- Gradual traffic increase with quick rollback
- Feature flags provide fine-grained control
- A/B testing capability
- Independent feature vs deployment rollout

**Traffic Progression:**
1% → 5% → 10% → 25% → 50% → 100%

**Duration:**

- Each stage: Minimum 2 hours (monitor SLOs)
- Total rollout: 1-2 days for cautious approach
- Fast rollout: 6-12 hours if metrics perfect

## Pre-Rollout Checklist

### Code Quality

- [ ] All tests passing (unit, integration, contract)
- [ ] Code review approved by 2+ engineers
- [ ] Security scan passed (OWASP, SpotBugs)
- [ ] Performance test passed (k6 load test)
- [ ] API documentation updated (OpenAPI)

### Infrastructure

- [ ] Production database migrations tested in staging
- [ ] Azure resources provisioned (Service Bus, Key Vault, etc.)
- [ ] Secrets configured in Key Vault
- [ ] DNS/Traffic Manager configured
- [ ] Load balancer health checks configured
- [ ] Autoscaling policies configured (HPA)

### Observability

- [ ] Grafana dashboards deployed
- [ ] Alerts configured and tested
- [ ] Log aggregation working (Azure Monitor)
- [ ] Distributed tracing configured (OpenTelemetry)
- [ ] Synthetic monitoring configured

### DR & Operations

- [ ] Backup/restore tested in last 7 days
- [ ] Runbooks reviewed and updated
- [ ] On-call schedule confirmed
- [ ] Rollback plan documented and rehearsed
- [ ] Communication plan prepared

### Compliance

- [ ] Security review sign-off
- [ ] Privacy/GDPR review complete
- [ ] Audit logging verified
- [ ] Penetration test findings addressed

## Feature Flags

### Primary Flags

```yaml
# Feature Flags (Azure App Configuration)

# Operational Safety
SAFE_ORDER_WRITE_ENABLED: true          # Emergency kill switch for writes
SAFE_ORDER_FRAUD_CHECK: false           # Fraud detection (future)
SAFE_ORDER_MAX_LINE_ITEMS: 50           # Limit line items per order

# Feature Rollout
FEAT_ORDER_SPLIT_SHIP: false            # Split shipment feature
FEAT_ORDER_PREORDER: false              # Pre-order support
FEAT_ORDER_BACKORDER: true              # Backorder/procurement
FEAT_ORDER_GIFT_WRAP: false             # Gift wrapping (future)

# Observability
OPS_ORDER_TRACE_SAMPLE_RATE: 0.10       # 10% tracing
OPS_ORDER_METRICS_DETAIL: standard      # standard | detailed

# Circuit Breakers
CIRCUIT_PAYMENT_ENABLED: true           # Payment service circuit breaker
CIRCUIT_INVENTORY_ENABLED: true         # Inventory service circuit breaker
```

### Flag Management

**Enable a feature:**

```bash
az appconfig kv set \
  --name sales-appconfig \
  --key "FEAT_ORDER_SPLIT_SHIP" \
  --value "true" \
  --label production

# Application picks up change within 30 seconds (refresh interval)
```

**Emergency disable:**

```bash
# Disable all writes (SEV1 incident)
az appconfig kv set \
  --name sales-appconfig \
  --key "SAFE_ORDER_WRITE_ENABLED" \
  --value "false" \
  --label production

# Verify API returns 503 Service Unavailable
curl -X POST https://sales.skishop.com/api/v1/orders -i
```

## Rollout Stages

### Stage 0: Pre-Prod Validation (Day 0)

**Environment**: Staging/Pre-Production

**Actions:**

1. Deploy to staging environment
2. Run full regression test suite
3. Execute smoke tests
4. Run load test (k6 at 1.5x peak)
5. Verify metrics and alerts
6. Test rollback procedure

**Go/No-Go Criteria:**

- [ ] All tests passing
- [ ] Load test p95 < 1200ms
- [ ] Error rate < 0.1%
- [ ] Alerts firing correctly
- [ ] Rollback works within 5 minutes

**Duration**: 4-8 hours

---

### Stage 1: Canary 1% (Day 1, 09:00)

**Traffic**: 1% of production traffic

**Actions:**

```bash
# Update traffic split
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 1 \
  --priority 1

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 99 \
  --priority 2
```

**Monitoring Focus:**

- Error rate (target < 1%)
- p95 latency (target < 1200ms)
- Order creation success rate
- Event publishing lag
- Circuit breaker state

**Metrics to Watch:**

```promql
# Error rate
rate(http_server_requests_total{status=~"5.."}[5m]) / 
rate(http_server_requests_total[5m]) < 0.01

# Checkout latency
histogram_quantile(0.95, 
  rate(order_checkout_latency_bucket[5m])) < 1200

# Orders created
rate(order_created_total[5m]) > 0

# Event lag
outbox_event_lag_seconds < 5
```

**Success Criteria:**

- [ ] Error rate < 1%
- [ ] p95 latency within 10% of baseline
- [ ] No circuit breakers open
- [ ] No customer complaints
- [ ] Outbox events publishing

**Duration**: Minimum 2 hours

**Rollback Trigger:**

- Error rate > 2%
- p95 latency > 1500ms
- Circuit breaker opens
- Data corruption detected

---

### Stage 2: Canary 5% (Day 1, 11:00)

**Traffic**: 5% of production traffic

**Actions:**

```bash
# Increase traffic to 5%
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 5

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 95
```

**Monitoring Focus:**

- Same as Stage 1
- Database connection pool usage
- Memory/CPU utilization
- Cache hit ratio

**Success Criteria:**

- [ ] Error rate < 1%
- [ ] p95 latency < 1200ms
- [ ] Resource utilization < 70%
- [ ] Cache hit ratio > 85%
- [ ] No database connection pool exhaustion

**Duration**: Minimum 2 hours

---

### Stage 3: Canary 10% (Day 1, 13:00)

**Traffic**: 10% of production traffic

**Actions:**

```bash
# Increase to 10%
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 10

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 90
```

**Monitoring Focus:**

- All previous metrics
- Payment service integration
- Inventory service integration
- Saga execution latency

**Success Criteria:**

- [ ] All Stage 2 criteria met
- [ ] Payment authorization success rate > 98%
- [ ] Inventory reservation success rate > 99%
- [ ] Saga execution p95 < 2000ms

**Duration**: Minimum 3 hours

---

### Stage 4: Canary 25% (Day 1, 16:00)

**Traffic**: 25% of production traffic

**Actions:**

```bash
# Increase to 25%
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 25

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 75
```

**Monitoring Focus:**

- Load on external dependencies
- Service Bus throughput
- Database query performance
- Cross-service correlation

**Success Criteria:**

- [ ] All Stage 3 criteria met
- [ ] Service Bus lag < 10 seconds
- [ ] Database slow query count unchanged
- [ ] No increase in dependency errors

**Duration**: Minimum 4 hours (includes overnight)

---

### Stage 5: Canary 50% (Day 2, 09:00)

**Traffic**: 50% of production traffic

**Actions:**

```bash
# Increase to 50%
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 50

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 50
```

**Monitoring Focus:**

- Business metrics (conversion rate, revenue)
- Customer support tickets
- Full-scale performance
- DR readiness

**Success Criteria:**

- [ ] All Stage 4 criteria met
- [ ] Conversion rate unchanged
- [ ] No increase in support tickets
- [ ] Revenue metrics normal
- [ ] Backup/restore working

**Duration**: Minimum 4 hours

---

### Stage 6: Full Rollout 100% (Day 2, 13:00)

**Traffic**: 100% of production traffic

**Actions:**

```bash
# Full rollout
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 100

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 0
  --endpoint-status Disabled
```

**Monitoring Focus:**

- Continuous monitoring for 24-48 hours
- Business KPIs
- Customer feedback

**Success Criteria:**

- [ ] All Stage 5 criteria met
- [ ] 24 hours of stable operation
- [ ] Business stakeholder sign-off

**Duration**: 24-48 hours before declaring success

---

## Rollback Procedures

### Immediate Rollback (< 5 minutes)

**Trigger Conditions:**

- Error rate > 5%
- p95 latency > 3000ms
- Data corruption detected
- Payment service completely failing
- SEV1 incident declared

**Procedure:**

```bash
# 1. Switch traffic back to stable version
az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-canary \
  --weight 0 \
  --endpoint-status Disabled

az network traffic-manager endpoint update \
  --resource-group skishop-rg \
  --profile-name sales-tm-profile \
  --name sales-stable \
  --weight 100 \
  --endpoint-status Enabled

# 2. Verify traffic shifted
curl -s https://sales.skishop.com/actuator/info | jq '.app.version'

# 3. Disable write operations via feature flag (if needed)
az appconfig kv set \
  --name sales-appconfig \
  --key "SAFE_ORDER_WRITE_ENABLED" \
  --value "false"

# 4. Monitor for recovery
watch -n 5 'curl -s https://sales.skishop.com/actuator/health | jq ".status"'
```

**Verification:**

- [ ] Error rate returns to baseline
- [ ] Traffic serving from stable version
- [ ] No ongoing customer impact

---

### Feature Rollback (Feature Flags)

**Scenario**: Specific feature causing issues

**Procedure:**

```bash
# Disable problematic feature
az appconfig kv set \
  --name sales-appconfig \
  --key "FEAT_ORDER_SPLIT_SHIP" \
  --value "false"

# Application picks up change within 30 seconds
# Verify feature disabled
curl -s https://sales.skishop.com/actuator/configprops | \
  grep "FEAT_ORDER_SPLIT_SHIP"
```

---

### Database Rollback

**Scenario**: Database migration needs rollback

**Procedure:**

```bash
# 1. Stop application
kubectl scale deployment/sales-management-service --replicas=0

# 2. Restore from backup (PITR)
az postgres flexible-server restore \
  --resource-group skishop-rg \
  --name sales-db-rollback \
  --source-server sales-db-prod \
  --restore-time "2025-10-16T08:00:00Z"  # Before migration

# 3. Update connection string
az keyvault secret set \
  --vault-name sales-kv \
  --name DatabaseConnectionString \
  --value "jdbc:postgresql://sales-db-rollback..."

# 4. Redeploy previous version
kubectl set image deployment/sales-management-service \
  sales-management-service=sales-service:v1.2.3

# 5. Scale up
kubectl scale deployment/sales-management-service --replicas=3
```

---

## Communication Plan

### Internal Communication (Slack)

**Before Rollout:**

```text
📢 **Sales Management Service Rollout Starting**

Starting progressive rollout of Sales Management Service v2.0.0

Timeline:
• 09:00 - Stage 1 (1%)
• 11:00 - Stage 2 (5%)  
• 13:00 - Stage 3 (10%)
• 16:00 - Stage 4 (25%)
• Tomorrow 09:00 - Stage 5 (50%)
• Tomorrow 13:00 - Stage 6 (100%)

Monitoring: https://grafana.skishop.com/sales-management
Runbook: https://wiki.skishop.com/sales-rollout

IC: @john-doe
```

**During Rollout (hourly updates):**

```text
✅ **Stage 2 Complete** (5% traffic)

Metrics:
• Error rate: 0.02% ✅
• p95 latency: 987ms ✅
• Orders created: 847/hour ✅

Next stage (10%) at 13:00 UTC
```

**Rollback Alert:**

```text
🚨 **ROLLBACK IN PROGRESS** 

Rolling back Sales Management Service due to high error rate (3.2%)

ETA: 5 minutes
Status: https://status.skishop.com
```

### External Communication (Status Page)

**Planned Maintenance:**

```markdown
**Scheduled Maintenance - Sales Management Service Upgrade**

**When**: October 16, 2025 09:00-17:00 UTC
**Impact**: No expected downtime. Progressive rollout.
**What**: Deploying new order processing capabilities.

We will monitor closely and may pause if any issues detected.
```

**If Issues Occur:**

```markdown
**Investigating - Elevated Error Rates**

We are seeing higher than normal error rates on order creation. 
We have paused the rollout and are investigating.

Next update in 15 minutes.
```

### Stakeholder Communication

**Email to Business Stakeholders:**

```text
Subject: Sales Management Service Rollout - Day 2, 50% Complete

Team,

The Sales Management Service rollout is progressing well. We have 
reached 50% traffic with all metrics within acceptable ranges.

Current Status:
✅ Error rate: 0.05% (target <1%)
✅ p95 latency: 1,045ms (target <1,200ms)  
✅ Orders processed: 12,450 (no failures)

We will complete the rollout tomorrow at 13:00 UTC, pending 
final verification.

Dashboard: https://grafana.skishop.com/sales-management

Best,
Engineering Team
```

## Post-Rollout Activities

### Immediate (Within 24 hours)

- [ ] Monitor metrics for stability
- [ ] Review error logs
- [ ] Check customer support tickets
- [ ] Verify business metrics (conversion, revenue)
- [ ] Document any issues encountered

### Week 1

- [ ] Gradual feature flag rollout (split shipment, etc.)
- [ ] Performance optimization based on production data
- [ ] Review and tune autoscaling policies
- [ ] Adjust monitoring thresholds if needed

### Week 2

- [ ] Retrospective meeting
- [ ] Update documentation with production learnings
- [ ] Plan next feature release
- [ ] Review residual risk register

### Month 1

- [ ] Full load test with production traffic patterns
- [ ] Chaos engineering exercises
- [ ] Review SLO compliance
- [ ] Capacity planning based on actual usage

## Rollout Decision Matrix

| Metric | Green (Proceed) | Yellow (Hold) | Red (Rollback) |
|--------|----------------|---------------|----------------|
| Error Rate | < 0.5% | 0.5% - 2% | > 2% |
| p95 Latency | < 1200ms | 1200-1500ms | > 1500ms |
| Resource CPU | < 70% | 70-85% | > 85% |
| Memory | < 75% | 75-90% | > 90% |
| Circuit Breaker | Closed | Half-Open | Open |
| Support Tickets | +0-10% | +10-25% | > +25% |

## Lessons Learned Template

```markdown
# Rollout Retrospective - Sales Management Service v2.0.0

**Date**: 2025-10-18
**Participants**: Engineering, Product, Operations

## What Went Well

1. Canary deployment caught issue at 10% stage
2. Rollback worked flawlessly (< 3 minutes)
3. Communication to stakeholders was timely

## What Could Be Improved

1. Staging load test didn't catch database connection issue
2. Monitoring alert for X was too sensitive
3. Runbook step Y was unclear

## Action Items

| Action | Owner | Deadline | Status |
|--------|-------|----------|--------|
| Update load test to stress DB pool | @engineer | 2025-10-25 | Open |
| Tune monitoring threshold for X | @sre | 2025-10-20 | Done |
| Clarify runbook step Y | @sre | 2025-10-19 | Done |

## Metrics

- Total rollout duration: 28 hours
- Incidents: 0
- Rollbacks: 0
- Customer impact: None
- Support tickets: +2% (normal variance)
```

---

Last Updated: 2025-10-16
