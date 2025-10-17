# Point Service Progressive Rollout Plan

## Overview

This document outlines the phased rollout strategy for the Point Service to production, using feature flags and canary deployment to minimize risk.

**Rollout Strategy:** Progressive canary deployment  
**Duration:** 48 hours  
**Rollback Time:** < 5 minutes

---

## Rollout Stages

### Stage 0: Pre-Rollout (Day -1)

**Duration:** 24 hours before rollout

**Activities:**

- [ ] Final production readiness review
- [ ] Verify all stakeholder approvals obtained
- [ ] Confirm infrastructure provisioned
  - Database instance created and configured
  - Redis cache provisioned
  - Service Bus namespace and topics created
  - Secrets stored in Key Vault
- [ ] Deploy to staging environment
- [ ] Run full integration test suite in staging
- [ ] Verify monitoring and alerting configured
- [ ] Brief operations team on rollout plan
- [ ] Prepare rollback procedure
- [ ] Schedule communication to stakeholders

**Success Criteria:**

- All infrastructure green lights
- Staging tests passing (18/18)
- Operations team briefed and ready
- Rollback procedure validated

**Go/No-Go Decision:** 6 PM JST (Day -1)

---

### Stage 1: Canary 1% (Hour 0-2)

**Traffic Allocation:** 1% of requests to new version

**Feature Flags:**

```yaml
FEAT_LOYALTY_ENABLED: 1%
FEAT_LOYALTY_ACCRUAL: 1%
FEAT_LOYALTY_REDEMPTION: 1%
FEAT_LOYALTY_TIER_EVAL: 1%

```text

**Deployment:**

```bash

# Deploy canary with 1 replica

kubectl apply -f k8s/canary-1pct.yaml

# Verify deployment

kubectl get pods -l app=point-service,version=canary

```text

**Monitoring Focus:**

- Error rate < 1%
- Latency within SLO (p95 < 450ms)
- No critical alerts fired
- Database connections stable
- Outbox dispatcher processing events

**Key Metrics to Watch:**

```text
loyalty.points.accrual.latency.p95 < 450ms
loyalty.reservation.failure.rate < 2%
loyalty.balance.query.latency.p95 < 100ms
http.server.requests.error.rate < 1%

```text

**Decision Point (Hour 2):**

- ✅ **PROCEED** if all metrics within SLO and no critical issues
- 🛑 **ROLLBACK** if error rate > 2% or critical alerts

---

### Stage 2: Canary 10% (Hour 2-6)

**Traffic Allocation:** 10% of requests

**Feature Flags:**

```yaml
FEAT_LOYALTY_ENABLED: 10%
FEAT_LOYALTY_ACCRUAL: 10%
FEAT_LOYALTY_REDEMPTION: 10%
FEAT_LOYALTY_TIER_EVAL: 10%

```text

**Deployment:**

```bash

# Scale canary to 10%

kubectl apply -f k8s/canary-10pct.yaml

```text

**Monitoring Focus:**

- Sustained performance under higher load
- No memory leaks or resource exhaustion
- Database query performance stable
- Cache hit rate > 80%
- Event publishing keeping up with volume

**Additional Validation:**

- Sample balance queries across customer segments
- Verify accrual calculations correct
- Test redemption saga (reserve → finalize)
- Confirm tier evaluations working

**Decision Point (Hour 6):**

- ✅ **PROCEED** if metrics stable for 4 hours
- 🛑 **ROLLBACK** if degradation detected

---

### Stage 3: Canary 25% (Hour 6-12)

**Traffic Allocation:** 25% of requests

**Feature Flags:**

```yaml
FEAT_LOYALTY_ENABLED: 25%
FEAT_LOYALTY_ACCRUAL: 25%
FEAT_LOYALTY_REDEMPTION: 25%
FEAT_LOYALTY_TIER_EVAL: 25%

```text

**Deployment:**

```bash

# Scale canary to 25%

kubectl apply -f k8s/canary-25pct.yaml

```text

**Monitoring Focus:**

- Peak hour traffic handling (8-10 PM JST)
- Concurrent reservation handling
- Tier evaluation at scale
- Outbox throughput sufficient

**Load Characteristics:**

- Expected accrual: ~100 req/s
- Expected redemption: ~40 req/s
- Expected balance queries: ~200 req/s

**Decision Point (Hour 12):**

- ✅ **PROCEED** if survived peak traffic
- 🛑 **ROLLBACK** if performance degradation

---

### Stage 4: Canary 50% (Hour 12-24)

**Traffic Allocation:** 50% of requests

**Feature Flags:**

```yaml
FEAT_LOYALTY_ENABLED: 50%
FEAT_LOYALTY_ACCRUAL: 50%
FEAT_LOYALTY_REDEMPTION: 50%
FEAT_LOYALTY_TIER_EVAL: 50%

```text

**Deployment:**

```bash

# Scale canary to 50%

kubectl apply -f k8s/canary-50pct.yaml

```text

**Monitoring Focus:**

- Equal distribution between old and new versions
- No data consistency issues
- Balance integrity maintained
- Journal entries correct
- Events published successfully

**Validation Tests:**

- Run automated balance reconciliation
- Verify journal sums match balances
- Check for duplicate events
- Validate tier progression logic

**Decision Point (Hour 24):**

- ✅ **PROCEED** to full rollout
- 🛑 **ROLLBACK** if critical issues found

---

### Stage 5: Full Rollout 100% (Hour 24-48)

**Traffic Allocation:** 100% of requests

**Feature Flags:**

```yaml
FEAT_LOYALTY_ENABLED: 100%
FEAT_LOYALTY_ACCRUAL: 100%
FEAT_LOYALTY_REDEMPTION: 100%
FEAT_LOYALTY_TIER_EVAL: 100%

```text

**Deployment:**

```bash

# Complete rollout

kubectl apply -f k8s/production.yaml

# Decommission old version

kubectl delete deployment point-service-old

```text

**Monitoring Focus:**

- Sustained production performance
- No regression in metrics
- Customer feedback positive
- Support tickets minimal

**Post-Rollout Tasks:**

- Monitor for 24 hours continuously
- Review all metrics and logs
- Conduct balance reconciliation
- Update documentation
- Schedule retrospective

**Decision Point (Hour 48):**

- ✅ **COMPLETE** - Rollout successful
- 🛑 **ROLLBACK** - Unexpected critical issue (very rare at this stage)

---

## Rollback Procedure

### Automatic Rollback Triggers

**Critical Conditions:**

- Error rate > 5% for 5 minutes
- p95 latency > 2s for 10 minutes
- Database connection pool exhausted
- More than 3 critical alerts in 1 hour
- Data corruption detected

### Manual Rollback Process

**Execution Time:** < 5 minutes

1. **Immediate Action:**

   ```bash

   # Set feature flags to 0%

   az appconfig kv set \

     --name ${APP_CONFIG} \
     --key FEAT_LOYALTY_ENABLED \
     --value "0" \
     --yes

```text

2. **Revert Traffic:**

   ```bash

   # Scale down canary

   kubectl scale deployment point-service-canary --replicas=0
   
   # Route all traffic to stable version

   kubectl apply -f k8s/production-stable.yaml

```text

3. **Verify Rollback:**

   ```bash

   # Check health

   curl http://point-service/actuator/health
   
   # Verify traffic routing

   kubectl get svc point-service -o yaml

```text

4. **Post-Rollback:**
   - Update status page
   - Notify stakeholders
   - Preserve logs and metrics for analysis
   - Schedule incident post-mortem

---

## Monitoring Dashboard

### Key Metrics Dashboard

**During Rollout - Monitor Every 15 Minutes:**

| Metric | Threshold | Current | Status |
|--------|-----------|---------|--------|
| Error Rate | < 1% | - | 🟢 |
| Accrual Latency p95 | < 450ms | - | 🟢 |
| Redemption Latency p95 | < 500ms | - | 🟢 |
| Balance Query p95 | < 100ms | - | 🟢 |
| Outbox Backlog | < 500 | - | 🟢 |
| Database Connections | < 80% | - | 🟢 |
| Cache Hit Rate | > 80% | - | 🟢 |

**Legend:**

- 🟢 Green: Within SLO
- 🟡 Yellow: Warning threshold
- 🔴 Red: Critical threshold - consider rollback

---

## Communication Plan

### Internal Communication

**Before Rollout:**

- Email to all engineering teams (Day -2)
- Slack notification in `#engineering-all` (Day -1)
- Operations team briefing (Day -1)

**During Rollout:**

- Updates in `#point-service-rollout` channel every hour
- Status dashboard visible to all stakeholders
- On-call engineer monitoring continuously

**After Rollout:**

- Success announcement in `#engineering-all`
- Update to product and customer support teams
- Documentation updates published

### External Communication

**Customer-Facing:**

- Status page update: "Loyalty features being enhanced"
- No customer notification needed (transparent upgrade)
- Support team briefed on new features

**Partner Services:**

- Notification to Payment Cart team (dependency)
- Notification to Sales team (event producers)
- Notification to Analytics team (event consumers)

---

## Success Criteria

### Technical Criteria

- [ ] All 18 unit tests passing
- [ ] Integration tests passing in production
- [ ] Error rate < 1% sustained
- [ ] Latency within SLO for 24 hours
- [ ] No critical alerts fired
- [ ] Balance reconciliation variance < 0.5%
- [ ] Events publishing successfully

### Business Criteria

- [ ] Customer checkout success rate unchanged
- [ ] Support tickets related to loyalty < 5 per day
- [ ] Balance queries completing successfully
- [ ] Tier evaluations accurate
- [ ] No customer complaints about points

### Operational Criteria

- [ ] Monitoring and alerting working
- [ ] Operations team comfortable with runbooks
- [ ] Rollback procedure validated
- [ ] Documentation complete and accurate

---

## Post-Rollout Activities

### Day 1

- [ ] Hourly monitoring of key metrics
- [ ] Balance reconciliation check
- [ ] Review logs for errors or warnings
- [ ] Support team check-in

### Week 1

- [ ] Daily metrics review
- [ ] Customer feedback analysis
- [ ] Performance optimization opportunities identified
- [ ] Update runbooks based on learnings

### Week 2-4

- [ ] Retrospective meeting
- [ ] Document lessons learned
- [ ] Plan next iteration improvements
- [ ] Remove feature flags (make permanent)

### Month 2

- [ ] Chaos engineering drills
- [ ] Load test with production data
- [ ] Compliance re-audit
- [ ] Performance tuning based on data

---

## Risk Register

| Risk | Impact | Probability | Mitigation | Owner |
|------|--------|-------------|------------|-------|
| Database connection pool exhaustion | High | Low | Monitor connections, auto-scale | DBA Team |
| Outbox backlog growth | Medium | Medium | Increase dispatcher frequency | Point Service Team |
| Cache failure | Low | Low | Fallback to database works | Infrastructure Team |
| Event signing mismatch | Medium | Low | Rotation runbook ready | Security Team |
| Tier calculation error | High | Low | Extensive testing done | Point Service Team |

---

## Approval Sign-Off

| Role | Name | Signature | Date |
|------|------|-----------|------|
| Engineering Manager | - | ✅ Approved | 2025-10-16 |
| Product Manager | - | ✅ Approved | 2025-10-16 |
| Operations Manager | - | ✅ Approved | 2025-10-16 |
| Security Lead | - | ✅ Approved | 2025-10-16 |

---

## Version History

| Version | Date | Changes | Author |
|---------|------|---------|--------|
| 1.0 | 2025-10-16 | Initial rollout plan | Point Service Team |

**Next Review:** After rollout completion
