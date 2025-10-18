# Deployment and Rollback Procedures

**Service**: Delivery Service  
**Version**: 1.0.0  
**Last Updated**: 2025-10-17

## Table of Contents

1. [Pre-Deployment Checklist](#pre-deployment-checklist)
2. [Deployment Procedure](#deployment-procedure)
3. [Post-Deployment Validation](#post-deployment-validation)
4. [Rollback Procedure](#rollback-procedure)
5. [Emergency Procedures](#emergency-procedures)
6. [Deployment Environments](#deployment-environments)

---

## 1. Pre-Deployment Checklist

### 1.1 Code Readiness

- [ ] All tests passing in CI (unit, integration, contract)
- [ ] Code review approved by 2+ engineers
- [ ] Security scan completed (no HIGH/CRITICAL findings)
- [ ] Performance tests passed at 1.5× peak load
- [ ] Documentation updated (README, API docs, runbooks)
- [ ] Change log updated with release notes

### 1.2 Infrastructure Readiness

- [ ] Database migrations reviewed and tested
- [ ] Feature flags configured in App Configuration
- [ ] Secrets rotated in Key Vault (if needed)
- [ ] Monitoring dashboards updated
- [ ] Alerts configured and tested
- [ ] On-call engineer identified and available

### 1.3 Communication

- [ ] Deployment window announced (24h advance notice)
- [ ] Stakeholders notified (Product, Support, Marketing)
- [ ] Change ticket created and approved
- [ ] Rollback plan communicated to team

### 1.4 Backup & Verification

- [ ] Database backup completed and verified
- [ ] Redis snapshot taken
- [ ] Current production config exported
- [ ] Rollback artifacts prepared and accessible

---

## 2. Deployment Procedure

### 2.1 Development Environment

**Trigger**: Automatic on merge to `develop` branch

```bash
# Automated via GitHub Actions
git checkout develop
git pull origin develop
./mvnw clean package
docker build -t delivery-service:dev .
docker push registry.skishop.com/delivery-service:dev

# Deploy to dev AKS
kubectl apply -f k8s/dev/
kubectl rollout status deployment/delivery-service -n dev
```

**Validation**:

```bash
# Health check
curl https://delivery-dev.skishop.com/actuator/health

# Smoke test
curl -H "Authorization: Bearer $DEV_TOKEN" \
     https://delivery-dev.skishop.com/api/v1/shipments
```

### 2.2 Test Environment

**Trigger**: Manual promotion from dev

```bash
# Tag and promote
git tag -a v1.0.0-test -m "Test deployment"
git push origin v1.0.0-test

# Build and push
docker build -t delivery-service:v1.0.0-test .
docker push registry.skishop.com/delivery-service:v1.0.0-test

# Deploy to test AKS
kubectl apply -f k8s/test/
kubectl set image deployment/delivery-service \
  delivery-service=registry.skishop.com/delivery-service:v1.0.0-test \
  -n test

# Wait for rollout
kubectl rollout status deployment/delivery-service -n test
```

**Validation**:

```bash
# Run integration test suite
cd tests/integration
npm run test:test-env

# Verify event publishing
kubectl logs -f deployment/delivery-service -n test | grep "Fulfillment.Shipment"
```

### 2.3 Staging Environment

**Trigger**: Manual promotion after test validation

**Prerequisites**:

1. All test environment validations passed
2. Load tests executed successfully
3. DR drill completed within last 30 days

```bash
# Tag release candidate
git tag -a v1.0.0-rc1 -m "Staging deployment"
git push origin v1.0.0-rc1

# Build production-ready image
docker build -t delivery-service:v1.0.0-rc1 -f Dockerfile.prod .
docker push registry.skishop.com/delivery-service:v1.0.0-rc1

# Deploy to staging AKS
kubectl apply -f k8s/staging/

# Update image
kubectl set image deployment/delivery-service \
  delivery-service=registry.skishop.com/delivery-service:v1.0.0-rc1 \
  -n staging

# Monitor rollout
kubectl rollout status deployment/delivery-service -n staging --timeout=10m
```

**Validation**:

```bash
# Run production rehearsal tests
cd tests/load
k6 run --env BASE_URL=https://delivery-staging.skishop.com \
       --vus 150 --duration 15m \
       shipment-creation-load-test.js

# Verify all SLOs met
# Check Grafana dashboard: https://grafana.skishop.com/d/delivery-staging

# Test DR procedures
./scripts/test-failover-staging.sh
```

### 2.4 Production Environment

**Trigger**: Manual approval after staging validation

**Approval Required**:

- Engineering Lead
- Product Owner
- Operations Manager

#### 2.4.1 Pre-Production Steps

```bash
# Verify production readiness
./scripts/production-readiness-check.sh

# Create production tag
git tag -a v1.0.0 -m "Production release v1.0.0"
git push origin v1.0.0

# Build and scan production image
docker build -t delivery-service:v1.0.0 -f Dockerfile.prod .
trivy image delivery-service:v1.0.0
docker push registry.skishop.com/delivery-service:v1.0.0
```

#### 2.4.2 Progressive Rollout

#### Stage 1: Canary (1% traffic)

```bash
# Set feature flag for canary
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.rollout.percentage" \
  --value "1" \
  --label "production" \
  --yes

# Deploy canary
kubectl apply -f k8s/prod/canary/
kubectl rollout status deployment/delivery-service-canary -n prod

# Monitor for 24 hours
# Dashboard: https://grafana.skishop.com/d/delivery-prod-canary
```

**Canary Validation**:

```bash
# Check error rate
curl -s "https://prometheus.skishop.com/api/v1/query?query=rate(http_requests_failed{service='delivery-service'}[5m])" | jq '.data.result[0].value[1]'

# Should be < 0.01 (1%)

# Check latency p95
curl -s "https://prometheus.skishop.com/api/v1/query?query=histogram_quantile(0.95, rate(http_request_duration_seconds_bucket{service='delivery-service'}[5m]))" | jq '.data.result[0].value[1]'

# Should be < 1.2 (1200ms)
```

**Stage 2: 10% traffic** (after 24h canary success)

```bash
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.rollout.percentage" \
  --value "10" \
  --label "production" \
  --yes

# Scale up deployment
kubectl scale deployment/delivery-service --replicas=5 -n prod

# Monitor for 48 hours
```

**Stage 3: 25% traffic** (after 48h at 10%)

```bash
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.rollout.percentage" \
  --value "25" \
  --label "production" \
  --yes

kubectl scale deployment/delivery-service --replicas=10 -n prod
```

**Stage 4: 50% traffic** (after 48h at 25%)

```bash
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.rollout.percentage" \
  --value "50" \
  --label "production" \
  --yes

kubectl scale deployment/delivery-service --replicas=15 -n prod
```

**Stage 5: 100% traffic** (after 72h at 50%)

```bash
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.rollout.percentage" \
  --value "100" \
  --label "production" \
  --yes

# Remove canary deployment
kubectl delete deployment/delivery-service-canary -n prod

# Final scaling
kubectl scale deployment/delivery-service --replicas=20 -n prod
```

---

## 3. Post-Deployment Validation

### 3.1 Automated Checks

Run validation suite after each deployment stage:

```bash
#!/bin/bash
# scripts/post-deployment-validation.sh

set -e

echo "Running post-deployment validation..."

# Health check
echo "1. Health check..."
HEALTH=$(curl -s https://delivery.skishop.com/actuator/health | jq -r '.status')
if [ "$HEALTH" != "UP" ]; then
  echo "❌ Health check failed: $HEALTH"
  exit 1
fi
echo "✅ Health check passed"

# Metrics endpoint
echo "2. Metrics endpoint..."
METRICS=$(curl -s https://delivery.skishop.com/actuator/prometheus | grep -c "fulfillment_shipment")
if [ "$METRICS" -lt 5 ]; then
  echo "❌ Metrics not available"
  exit 1
fi
echo "✅ Metrics endpoint working"

# Create test shipment
echo "3. Create test shipment..."
RESPONSE=$(curl -s -X POST \
  -H "Authorization: Bearer $PROD_TOKEN" \
  -H "Content-Type: application/json" \
  -H "Idempotency-Key: test-$(uuidgen)" \
  -d '{"orderId":"TEST001","packages":[{"sku":"SKU-TEST","quantity":1}],"fulfillmentChannel":"SHIP_TO_HOME"}' \
  https://delivery.skishop.com/api/v1/shipments)

SHIPMENT_ID=$(echo $RESPONSE | jq -r '.id')
if [ "$SHIPMENT_ID" == "null" ] || [ -z "$SHIPMENT_ID" ]; then
  echo "❌ Failed to create test shipment"
  echo "Response: $RESPONSE"
  exit 1
fi
echo "✅ Test shipment created: $SHIPMENT_ID"

# Verify shipment retrieval
echo "4. Retrieve test shipment..."
RETRIEVED=$(curl -s -H "Authorization: Bearer $PROD_TOKEN" \
  https://delivery.skishop.com/api/v1/shipments/$SHIPMENT_ID)
if [ "$(echo $RETRIEVED | jq -r '.id')" != "$SHIPMENT_ID" ]; then
  echo "❌ Failed to retrieve shipment"
  exit 1
fi
echo "✅ Shipment retrieval working"

# Check synthetic probes
echo "5. Synthetic probes..."
PROBE_FAILURES=$(curl -s "https://prometheus.skishop.com/api/v1/query?query=rate(synthetic_probe_failures{service='delivery-service'}[5m])" | jq -r '.data.result[0].value[1]')
if [ "$(echo "$PROBE_FAILURES > 0" | bc)" -eq 1 ]; then
  echo "❌ Synthetic probes failing"
  exit 1
fi
echo "✅ Synthetic probes passing"

echo "✅ All post-deployment validations passed!"
```

### 3.2 Manual Verification

- [ ] Review Grafana dashboards for anomalies
- [ ] Check PagerDuty for any alerts
- [ ] Verify outbox dispatcher is processing events
- [ ] Confirm carrier webhook ingestion working
- [ ] Check Redis cache hit rate
- [ ] Verify database connection pool usage
- [ ] Review application logs for errors

### 3.3 Monitoring Period

**First 24 hours**: Continuous monitoring by on-call engineer
**First week**: Daily review of metrics and alerts
**First month**: Weekly review with stakeholders

---

## 4. Rollback Procedure

### 4.1 Rollback Decision Criteria

**Automatic Rollback Triggers**:

- Error rate > 2% sustained for 10 minutes
- p95 latency > 2× SLO for 10 minutes
- Health check failures > 3 consecutive
- Circuit breaker cascade (3+ breakers open simultaneously)
- Database connection pool exhaustion

**Manual Rollback Triggers**:

- Critical security vulnerability discovered
- Data corruption detected
- Stakeholder escalation

### 4.2 Feature Flag Rollback (< 5 minutes)

**Fastest rollback method** - disables new code without redeployment:

```bash
#!/bin/bash
# scripts/emergency-rollback.sh

set -e

echo "🚨 INITIATING EMERGENCY ROLLBACK..."

# Disable feature flag
echo "Disabling delivery service feature flag..."
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.feature.enabled" \
  --value "false" \
  --label "production" \
  --yes

# Verify flag updated
sleep 5
FLAG_VALUE=$(az appconfig kv show \
  --name skishop-prod-config \
  --key "delivery.feature.enabled" \
  --label "production" | jq -r '.value')

if [ "$FLAG_VALUE" == "false" ]; then
  echo "✅ Feature flag disabled successfully"
else
  echo "❌ Failed to disable feature flag"
  exit 1
fi

# Monitor for traffic shift
echo "Monitoring traffic shift (30 seconds)..."
sleep 30

# Verify error rate dropped
ERROR_RATE=$(curl -s "https://prometheus.skishop.com/api/v1/query?query=rate(http_requests_failed{service='delivery-service'}[5m])" | jq -r '.data.result[0].value[1]')
echo "Current error rate: $ERROR_RATE"

# Alert team
curl -X POST https://api.pagerduty.com/incidents \
  -H "Authorization: Token $PAGERDUTY_TOKEN" \
  -H "Content-Type: application/json" \
  -d '{
    "incident": {
      "type": "incident",
      "title": "Delivery Service - Emergency Rollback Executed",
      "service": {"id": "'"$PAGERDUTY_SERVICE_ID"'","type": "service_reference"},
      "urgency": "high",
      "body": {"type": "incident_body","details": "Feature flag rollback completed. Error rate: '"$ERROR_RATE"'"}
    }
  }'

echo "✅ Rollback completed. Monitor for 30 minutes before declaring stable."
```

**Execution Time**: 2-3 minutes

### 4.3 Deployment Rollback (< 15 minutes)

If feature flag rollback is insufficient:

```bash
#!/bin/bash
# scripts/deployment-rollback.sh

set -e

PREVIOUS_VERSION=${1:-v0.9.5}  # Last known good version

echo "🚨 ROLLING BACK DEPLOYMENT to $PREVIOUS_VERSION..."

# Rollback Kubernetes deployment
kubectl rollout undo deployment/delivery-service -n prod --to-revision=1

# OR rollback to specific version
kubectl set image deployment/delivery-service \
  delivery-service=registry.skishop.com/delivery-service:$PREVIOUS_VERSION \
  -n prod

# Wait for rollout
kubectl rollout status deployment/delivery-service -n prod --timeout=10m

# Verify pods are running
READY_PODS=$(kubectl get deployment delivery-service -n prod -o jsonpath='{.status.readyReplicas}')
DESIRED_PODS=$(kubectl get deployment delivery-service -n prod -o jsonpath='{.spec.replicas}')

if [ "$READY_PODS" -eq "$DESIRED_PODS" ]; then
  echo "✅ Rollback deployment complete: $READY_PODS/$DESIRED_PODS pods ready"
else
  echo "❌ Rollback incomplete: $READY_PODS/$DESIRED_PODS pods ready"
  exit 1
fi

# Run post-rollback validation
./scripts/post-deployment-validation.sh

echo "✅ Deployment rollback completed successfully"
```

**Execution Time**: 10-15 minutes

### 4.4 Database Rollback

**Only if database migration caused issues:**

```bash
#!/bin/bash
# scripts/database-rollback.sh

set -e

echo "🚨 INITIATING DATABASE ROLLBACK..."

# Connect to production database
export PGPASSWORD=$PROD_DB_PASSWORD
PSQL="psql -h prod-db.skishop.com -U delivery_admin -d delivery"

# Check current schema version
CURRENT_VERSION=$($PSQL -t -c "SELECT version FROM schema_version ORDER BY applied_at DESC LIMIT 1;")
echo "Current schema version: $CURRENT_VERSION"

# Rollback Liquibase migration
cd projects/09-delivery-service
./mvnw liquibase:rollback -Dliquibase.rollbackCount=1

# Verify rollback
NEW_VERSION=$($PSQL -t -c "SELECT version FROM schema_version ORDER BY applied_at DESC LIMIT 1;")
echo "Rolled back to schema version: $NEW_VERSION"

# Restart service to pick up schema changes
kubectl rollout restart deployment/delivery-service -n prod

echo "✅ Database rollback completed"
```

**⚠️ WARNING**: Database rollbacks are high-risk. Only execute with DBA approval.

### 4.5 Post-Rollback Actions

1. **Incident Report**: Create postmortem within 72 hours
2. **Root Cause Analysis**: Identify what went wrong
3. **Preventive Measures**: Update deployment checklist
4. **Communication**: Notify stakeholders of resolution
5. **Fix Forward**: Plan remediation deployment

---

## 5. Emergency Procedures

### 5.1 Service Outage

```bash
# Enable read-only mode
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.safe.read-only-mode" \
  --value "true" \
  --label "production" \
  --yes

# Check status
kubectl get pods -n prod | grep delivery-service
kubectl logs -f deployment/delivery-service -n prod --tail=100
```

### 5.2 Database Emergency

```bash
# Switch to read replica
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.database.failover" \
  --value "true" \
  --label "production" \
  --yes

# Promote replica to primary (if needed)
./runbooks/database-failover.md
```

### 5.3 Carrier Integration Failure

```bash
# Activate alternative carrier
az appconfig kv set \
  --name skishop-prod-config \
  --key "delivery.safe.alt-carrier" \
  --value "true" \
  --label "production" \
  --yes
```

---

## 6. Deployment Environments

| Environment | Purpose | Auto-Deploy | Approvals | URL |
|-------------|---------|-------------|-----------|-----|
| Development | Feature development | Yes (on PR merge) | None | <https://delivery-dev.skishop.com> |
| Test | Integration testing | Manual | Engineer | <https://delivery-test.skishop.com> |
| Staging | Production rehearsal | Manual | Tech Lead | <https://delivery-staging.skishop.com> |
| Production | Live customer traffic | Manual | Eng Lead + Product | <https://delivery.skishop.com> |

---

## Appendix

### A. Contact Information

**On-Call Engineer**: See PagerDuty rotation  
**Engineering Lead**: <eng-lead@skishop.com>  
**Operations Manager**: <ops-manager@skishop.com>  
**DBA On-Call**: <dba-oncall@skishop.com>

### B. Related Documentation

- [Production Readiness Report](./production-readiness-report.md)
- [DR Procedures](../../runbooks/complete-dr.md)
- [Monitoring Guide](../observability/monitoring-guide.md)
- [Troubleshooting Guide](../../runbooks/troubleshooting-guide.md)

### C. Revision History

| Version | Date | Author | Changes |
|---------|------|--------|---------|
| 1.0 | 2025-10-17 | Delivery Team | Initial version for Phase 5 |

---

**Last Reviewed**: 2025-10-17  
**Next Review**: 2025-11-17
