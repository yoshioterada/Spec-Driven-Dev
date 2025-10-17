# Coupon Service Deployment Guide

## Overview

This guide covers deploying the Coupon Service to production environments (Azure Kubernetes Service).

## Prerequisites

### Infrastructure

- Azure Kubernetes Service (AKS) cluster
- Azure Database for PostgreSQL (Flexible Server)
- Azure Redis Cache
- Azure Service Bus namespace
- Azure Key Vault
- Azure Application Insights
- Azure Monitor

### Access Requirements

- Azure CLI installed and authenticated
- kubectl configured for target AKS cluster
- Azure RBAC roles: Contributor on resource group
- Key Vault access policy configured

## Pre-Deployment Checklist

### 1. Database Setup

```bash

# Run migrations

export DB_URL="jdbc:postgresql://<server>.postgres.database.azure.com:5432/<db>"
export DB_USER="<admin>@<server>"
export DB_PASSWORD="<from-keyvault>"

./mvnw liquibase:update -pl projects/07-coupon-service

```text

### 2. Key Vault Configuration

Required secrets:

- `coupon-service-db-password` - PostgreSQL password
- `coupon-service-redis-key` - Redis access key
- `coupon-service-servicebus-connection` - Service Bus connection string
- `coupon-service-jwt-signing-key` - JWT validation key

```bash

# Set secrets

az keyvault secret set --vault-name <vault> \

  --name coupon-service-db-password \
  --value "<password>"

```text

### 3. Service Bus Setup

```bash

# Create topic for coupon events

az servicebus topic create \

  --resource-group <rg> \
  --namespace-name <namespace> \
  --name coupon.campaign.v1

# Create subscriptions for consumers

az servicebus topic subscription create \

  --resource-group <rg> \
  --namespace-name <namespace> \
  --topic-name coupon.campaign.v1 \
  --name point-service-subscriber

```text

### 4. Feature Flags (Azure App Configuration)

```bash

# Enable progressive rollout flag

az appconfig feature set \

  --name <appconfig> \
  --feature coupon-service-enabled \
  --yes

# Set rollout percentage

az appconfig feature filter add \

  --name <appconfig> \
  --feature coupon-service-enabled \
  --filter-name Microsoft.Percentage \
  --filter-parameters '{"Value": 1}'

```text

## Build & Package

### 1. Build Docker Image

```bash

# From repository root

cd projects/07-coupon-service

# Build image

docker build -t <acr>.azurecr.io/coupon-service:v1.0.0 .

# Push to Azure Container Registry

az acr login --name <acr>
docker push <acr>.azurecr.io/coupon-service:v1.0.0

```text

### 2. Update Kubernetes Manifests

```yaml

# k8s/deployment.yaml

apiVersion: apps/v1
kind: Deployment
metadata:
  name: coupon-service
  namespace: ski-shop
spec:
  replicas: 3
  selector:
    matchLabels:
      app: coupon-service
  template:
    metadata:
      labels:
        app: coupon-service
    spec:
      containers:

      - name: coupon-service
        image: <acr>.azurecr.io/coupon-service:v1.0.0
        ports:

        - containerPort: 8087
        env:

        - name: SPRING_PROFILES_ACTIVE
          value: "production,resilience"

        - name: SPRING_DATASOURCE_URL
          valueFrom:
            secretKeyRef:
              name: coupon-service-secrets
              key: db-url

        - name: SPRING_DATASOURCE_PASSWORD
          valueFrom:
            secretKeyRef:
              name: coupon-service-secrets
              key: db-password

        - name: SPRING_REDIS_HOST
          value: "<redis>.redis.cache.windows.net"

        - name: SPRING_REDIS_PASSWORD
          valueFrom:
            secretKeyRef:
              name: coupon-service-secrets
              key: redis-password
        resources:
          requests:
            memory: "512Mi"
            cpu: "250m"
          limits:
            memory: "2Gi"
            cpu: "1000m"
        livenessProbe:
          httpGet:
            path: /actuator/health/liveness
            port: 8087
          initialDelaySeconds: 60
          periodSeconds: 10
        readinessProbe:
          httpGet:
            path: /actuator/health/readiness
            port: 8087
          initialDelaySeconds: 30
          periodSeconds: 5

```text

## Progressive Rollout Strategy

### Phase 1: Canary (1% traffic)

```bash

# Deploy canary

kubectl apply -f k8s/canary-deployment.yaml

# Monitor for 2 hours

# Check metrics:

# - coupon.validation.latency p95 < 1.2s

# - coupon.validation.failure.total increase < 1%

# - No SEV incidents

# If successful, proceed to Phase 2

```text

### Phase 2: 10% Traffic

```bash

# Update feature flag

az appconfig feature filter update \

  --name <appconfig> \
  --feature coupon-service-enabled \
  --filter-name Microsoft.Percentage \
  --filter-parameters '{"Value": 10}'

# Monitor for 4 hours

# Verify downstream integrations (Cart, Point services)

```text

### Phase 3: 25% Traffic

```bash

# Update feature flag to 25%

# Monitor for 6 hours

# Run load test to verify 1.5x peak capacity

```text

### Phase 4: 50% Traffic

```bash

# Update feature flag to 50%

# Monitor for 12 hours

# Verify budget enforcement under load

```text

### Phase 5: 100% Traffic

```bash

# Update feature flag to 100%

# Monitor for 24 hours

# Declare general availability

```text

## Rollback Procedures

### Immediate Rollback (< 5 minutes)

```bash

# Disable feature flag

az appconfig feature set \

  --name <appconfig> \
  --feature coupon-service-enabled \
  --no

# Or scale to previous version

kubectl rollout undo deployment/coupon-service

```text

### Database Rollback

```bash

# Rollback last migration (if schema change)

./mvnw liquibase:rollback -Dliquibase.rollbackCount=1 \

  -pl projects/07-coupon-service

```text

## Monitoring Setup

### 1. Grafana Dashboards

Import dashboards from `docs/grafana/`:

- `coupon-validation-dashboard.json`
- `campaign-budget-ops-dashboard.json`
- `fraud-monitoring-dashboard.json`

### 2. Alerts

```yaml

# Alert rules (Prometheus)

groups:

- name: coupon-service
  rules:

  - alert: HighValidationLatency
    expr: histogram_quantile(0.95, coupon_validation_latency_seconds_bucket) > 1.2
    for: 5m
    labels:
      severity: warning
    annotations:
      summary: "Validation latency p95 exceeded threshold"
      
  - alert: OutboxBacklogGrowing
    expr: coupon_outbox_backlog_count > 100
    for: 10m
    labels:
      severity: critical
    annotations:
      summary: "Outbox backlog exceeds threshold"

```text

## Post-Deployment Validation

### 1. Smoke Tests

```bash

# Health check

curl https://api.skishop.com/coupon/actuator/health

# Create test campaign (admin)

curl -X POST https://api.skishop.com/coupon/api/v1/campaigns \

  -H "Authorization: Bearer $ADMIN_TOKEN" \
  -H "Content-Type: application/json" \
  -d @test-campaign.json

# Validate test coupon

curl -X POST https://api.skishop.com/coupon/api/v1/coupons/validate \

  -H "Authorization: Bearer $USER_TOKEN" \
  -H "Content-Type: application/json" \
  -d @test-validation.json

```text

### 2. Integration Tests

- Verify Cart service can validate coupons
- Verify Order cancellations trigger redemption reversals
- Verify Point service receives coupon redeemed events
- Check analytics pipeline ingesting events

### 3. Performance Validation

```bash

# Run k6 load test

k6 run --vus 100 --duration 5m perf/validation-test.js

```text

## Troubleshooting

### Pods Not Starting

1. Check logs: `kubectl logs -l app=coupon-service`
2. Verify secrets: `kubectl get secret coupon-service-secrets`
3. Check database connectivity
4. Review resource limits

### High Memory Usage

1. Check heap dump: `kubectl exec <pod> -- jcmd 1 GC.heap_dump /tmp/heap.hprof`
2. Review HikariCP pool settings
3. Check for memory leaks in custom code

### Slow Response Times

1. Check database query performance
2. Review Redis cache hit ratios
3. Verify circuit breakers not open
4. Check Service Bus latency

## Maintenance

### Regular Tasks

- **Daily**: Review error logs and metrics
- **Weekly**: Check outbox backlog, verify alerts firing correctly
- **Monthly**: Rotate signing keys, review rate limits, chaos engineering drill
- **Quarterly**: Disaster recovery drill, security scan, dependency updates

### Scaling Guidelines

- Scale horizontally when CPU > 70% sustained
- Increase database connection pool if connections maxed
- Add Redis read replicas for cache-heavy workloads
- Review and adjust rate limits based on traffic patterns

## Security

### Secrets Rotation

```bash

# Rotate database password

az postgres flexible-server update \

  --resource-group <rg> \
  --name <server> \
  --admin-password <new-password>

# Update Key Vault

az keyvault secret set --vault-name <vault> \

  --name coupon-service-db-password \
  --value "<new-password>"

# Restart pods to pickup new secret

kubectl rollout restart deployment/coupon-service

```text

### Certificate Management

- JWT signing certificates rotated every 180 days
- TLS certificates auto-renewed via cert-manager
- Service Bus connection strings reviewed quarterly

## Support Contacts

- **Platform Team**: <platform-team@skishop.com>
- **Security Team**: <security@skishop.com>
- **On-Call**: PagerDuty "Coupon Service" rotation
- **Slack**: #coupon-service-support

## References

- [Runbook: Coupon Issuance Failure](runbooks/01-coupon-issuance-failure.md)
- [Runbook: Outbox Backlog Growth](runbooks/02-outbox-backlog-growth.md)
- [Runbook: Fraud Spike Detection](runbooks/03-fraud-spike-detection.md)
- [API Documentation](API.md)
