# Support Service Deployment Guide

This guide provides step-by-step instructions for deploying the Support Service to production.

## Table of Contents

1. [Prerequisites](#prerequisites)
2. [Environment Configuration](#environment-configuration)
3. [Database Setup](#database-setup)
4. [Infrastructure Deployment](#infrastructure-deployment)
5. [Application Deployment](#application-deployment)
6. [Post-Deployment Verification](#post-deployment-verification)
7. [Rollback Procedures](#rollback-procedures)

## Prerequisites

### Required Tools

- Azure CLI (version 2.50+)
- kubectl (version 1.28+)
- Docker (version 24+)
- Java 21 JDK
- Maven 3.9+

### Required Permissions

- Azure Contributor role on target resource group
- AKS cluster admin access
- Azure Key Vault secrets officer
- Azure Service Bus data owner

### Pre-Deployment Checklist

- [ ] Production readiness checklist completed
- [ ] All stakeholder approvals obtained
- [ ] Rollback plan reviewed and understood
- [ ] On-call team notified
- [ ] Change management ticket created

## Environment Configuration

### 1. Azure Resources

Create the required Azure resources (if not already created):

```bash
# Set variables
RESOURCE_GROUP="rg-skishop-prod"
LOCATION="eastus"
AKS_CLUSTER="aks-skishop-prod"
ACR_NAME="acrskishopprod"
KEY_VAULT="kv-skishop-prod"

# Create resource group
az group create --name $RESOURCE_GROUP --location $LOCATION

# Create Azure Container Registry
az acr create --resource-group $RESOURCE_GROUP \
  --name $ACR_NAME --sku Premium

# Create AKS cluster
az aks create --resource-group $RESOURCE_GROUP \
  --name $AKS_CLUSTER \
  --node-count 3 \
  --enable-managed-identity \
  --attach-acr $ACR_NAME

# Create Key Vault
az keyvault create --resource-group $RESOURCE_GROUP \
  --name $KEY_VAULT \
  --location $LOCATION
```

### 2. Database Setup

#### PostgreSQL Database

```bash
# Create Azure Database for PostgreSQL
POSTGRES_SERVER="psql-skishop-support-prod"

az postgres flexible-server create \
  --resource-group $RESOURCE_GROUP \
  --name $POSTGRES_SERVER \
  --location $LOCATION \
  --admin-user supportadmin \
  --admin-password <SECURE_PASSWORD> \
  --sku-name Standard_D4ds_v4 \
  --tier GeneralPurpose \
  --version 16 \
  --storage-size 128 \
  --backup-retention 35

# Create database
az postgres flexible-server db create \
  --resource-group $RESOURCE_GROUP \
  --server-name $POSTGRES_SERVER \
  --database-name supportdb
```

#### Redis Cache

```bash
# Create Redis Cache
REDIS_CACHE="redis-skishop-support-prod"

az redis create \
  --resource-group $RESOURCE_GROUP \
  --name $REDIS_CACHE \
  --location $LOCATION \
  --sku Premium \
  --vm-size P1
```

### 3. Service Bus

```bash
# Create Service Bus namespace
SERVICE_BUS_NS="sb-skishop-prod"

az servicebus namespace create \
  --resource-group $RESOURCE_GROUP \
  --name $SERVICE_BUS_NS \
  --location $LOCATION \
  --sku Premium

# Create topics
az servicebus topic create \
  --resource-group $RESOURCE_GROUP \
  --namespace-name $SERVICE_BUS_NS \
  --name support.v1

# Create subscriptions
az servicebus topic subscription create \
  --resource-group $RESOURCE_GROUP \
  --namespace-name $SERVICE_BUS_NS \
  --topic-name support.v1 \
  --name notification-service
```

### 4. Secrets Management

Store secrets in Azure Key Vault:

```bash
# Database connection string
DB_CONNECTION_STRING="jdbc:postgresql://${POSTGRES_SERVER}.postgres.database.azure.com:5432/supportdb?sslmode=require"
az keyvault secret set --vault-name $KEY_VAULT \
  --name "support-db-connection-string" \
  --value "$DB_CONNECTION_STRING"

# Database password
az keyvault secret set --vault-name $KEY_VAULT \
  --name "support-db-password" \
  --value "<SECURE_PASSWORD>"

# Redis connection string
REDIS_KEY=$(az redis list-keys --resource-group $RESOURCE_GROUP \
  --name $REDIS_CACHE --query primaryKey -o tsv)
az keyvault secret set --vault-name $KEY_VAULT \
  --name "support-redis-connection-string" \
  --value "rediss://${REDIS_CACHE}.redis.cache.windows.net:6380?password=${REDIS_KEY}"

# Service Bus connection string
SB_CONNECTION_STRING=$(az servicebus namespace authorization-rule keys list \
  --resource-group $RESOURCE_GROUP \
  --namespace-name $SERVICE_BUS_NS \
  --name RootManageSharedAccessKey \
  --query primaryConnectionString -o tsv)
az keyvault secret set --vault-name $KEY_VAULT \
  --name "support-servicebus-connection-string" \
  --value "$SB_CONNECTION_STRING"
```

## Infrastructure Deployment

### 1. Build and Push Container Image

```bash
# Build the application
cd projects/10-support-service
../../mvnw clean package -DskipTests

# Build Docker image
docker build -t support-service:latest .

# Tag and push to ACR
az acr login --name $ACR_NAME
docker tag support-service:latest ${ACR_NAME}.azurecr.io/support-service:v1.0.0
docker push ${ACR_NAME}.azurecr.io/support-service:v1.0.0
```

### 2. Kubernetes Deployment

Create Kubernetes manifests in `deployment/k8s/`:

**deployment.yaml:**

```yaml
apiVersion: apps/v1
kind: Deployment
metadata:
  name: support-service
  namespace: skishop-prod
spec:
  replicas: 3
  selector:
    matchLabels:
      app: support-service
  template:
    metadata:
      labels:
        app: support-service
    spec:
      containers:
      - name: support-service
        image: acrskishopprod.azurecr.io/support-service:v1.0.0
        ports:
        - containerPort: 8090
        env:
        - name: SPRING_PROFILES_ACTIVE
          value: "prod"
        - name: JAVA_OPTS
          value: "-Xms512m -Xmx2048m -XX:+UseG1GC"
        resources:
          requests:
            memory: "1Gi"
            cpu: "500m"
          limits:
            memory: "2Gi"
            cpu: "2000m"
        livenessProbe:
          httpGet:
            path: /actuator/health/liveness
            port: 8090
          initialDelaySeconds: 60
          periodSeconds: 10
        readinessProbe:
          httpGet:
            path: /actuator/health/readiness
            port: 8090
          initialDelaySeconds: 30
          periodSeconds: 5
        volumeMounts:
        - name: secrets
          mountPath: "/mnt/secrets"
          readOnly: true
      volumes:
      - name: secrets
        csi:
          driver: secrets-store.csi.k8s.io
          readOnly: true
          volumeAttributes:
            secretProviderClass: "azure-kvname"
```

**service.yaml:**

```yaml
apiVersion: v1
kind: Service
metadata:
  name: support-service
  namespace: skishop-prod
spec:
  type: LoadBalancer
  selector:
    app: support-service
  ports:
  - protocol: TCP
    port: 80
    targetPort: 8090
```

**hpa.yaml:**

```yaml
apiVersion: autoscaling/v2
kind: HorizontalPodAutoscaler
metadata:
  name: support-service-hpa
  namespace: skishop-prod
spec:
  scaleTargetRef:
    apiVersion: apps/v1
    kind: Deployment
    name: support-service
  minReplicas: 3
  maxReplicas: 10
  metrics:
  - type: Resource
    resource:
      name: cpu
      target:
        type: Utilization
        averageUtilization: 70
  - type: Resource
    resource:
      name: memory
      target:
        type: Utilization
        averageUtilization: 80
```

Deploy to Kubernetes:

```bash
# Get AKS credentials
az aks get-credentials --resource-group $RESOURCE_GROUP --name $AKS_CLUSTER

# Create namespace
kubectl create namespace skishop-prod

# Apply manifests
kubectl apply -f deployment/k8s/deployment.yaml
kubectl apply -f deployment/k8s/service.yaml
kubectl apply -f deployment/k8s/hpa.yaml
```

## Application Deployment

### Progressive Rollout Strategy

#### Stage 1: Development Environment (Week 1)

```bash
# Deploy to dev
kubectl set image deployment/support-service \
  support-service=${ACR_NAME}.azurecr.io/support-service:v1.0.0 \
  -n skishop-dev

# Monitor for 24 hours
kubectl logs -f deployment/support-service -n skishop-dev
```

#### Stage 2: Test Environment (Week 2)

```bash
# Deploy to test
kubectl set image deployment/support-service \
  support-service=${ACR_NAME}.azurecr.io/support-service:v1.0.0 \
  -n skishop-test

# Run integration tests
./run-integration-tests.sh
```

#### Stage 3: Staging Environment (Week 3)

```bash
# Deploy to staging
kubectl set image deployment/support-service \
  support-service=${ACR_NAME}.azurecr.io/support-service:v1.0.0 \
  -n skishop-staging

# Run load tests
k6 run k6-tests/load-test.js
```

#### Stage 4: Production - Canary Deployment (Week 4-8)

**1% Traffic (Day 1-2):**

```bash
# Deploy canary with 1% traffic
kubectl apply -f deployment/k8s/canary-1percent.yaml

# Monitor golden signals
# - P95 latency < 1200ms
# - Error rate < 1%
# - No critical alerts
```

**10% Traffic (Day 3-5):**

```bash
# Increase to 10%
kubectl apply -f deployment/k8s/canary-10percent.yaml

# Continue monitoring
# - Validate metrics remain within SLO
# - Check DLQ depth
# - Review error logs
```

**25% Traffic (Day 6-9):**

```bash
# Increase to 25%
kubectl apply -f deployment/k8s/canary-25percent.yaml
```

**50% Traffic (Day 10-14):**

```bash
# Increase to 50%
kubectl apply -f deployment/k8s/canary-50percent.yaml
```

**100% Traffic (Day 15+):**

```bash
# Full rollout
kubectl set image deployment/support-service \
  support-service=${ACR_NAME}.azurecr.io/support-service:v1.0.0 \
  -n skishop-prod

# Remove canary deployment
kubectl delete -f deployment/k8s/canary-50percent.yaml
```

## Post-Deployment Verification

### 1. Health Checks

```bash
# Check pod status
kubectl get pods -n skishop-prod -l app=support-service

# Check health endpoint
SERVICE_IP=$(kubectl get service support-service -n skishop-prod -o jsonpath='{.status.loadBalancer.ingress[0].ip}')
curl http://${SERVICE_IP}/actuator/health

# Expected response:
# {"status":"UP"}
```

### 2. Smoke Tests

```bash
# Create a test case
curl -X POST http://${SERVICE_IP}/api/v1/support/cases \
  -H "Content-Type: application/json" \
  -d '{
    "userHash": "test-user",
    "category": "test",
    "severity": "LOW",
    "summary": "Smoke test case",
    "description": "This is a smoke test"
  }'

# Verify case was created
# Check logs for successful event publication
kubectl logs -l app=support-service -n skishop-prod | grep "Created support case"
```

### 3. Metrics Validation

```bash
# Check metrics endpoint
curl http://${SERVICE_IP}/actuator/metrics

# Verify custom metrics are present:
# - support.case.created.total
# - support.case.closed.total
# - support.ai.classification.count
```

### 4. Database Verification

```bash
# Connect to database
psql -h ${POSTGRES_SERVER}.postgres.database.azure.com \
  -U supportadmin -d supportdb

# Verify schema
\dt support.*

# Check case count
SELECT COUNT(*) FROM support.support_case;
```

## Rollback Procedures

### Quick Rollback (< 5 minutes)

If critical issues are detected:

```bash
# Rollback to previous version
kubectl rollout undo deployment/support-service -n skishop-prod

# Verify rollback
kubectl rollout status deployment/support-service -n skishop-prod

# Monitor for stability
kubectl logs -f deployment/support-service -n skishop-prod
```

### Feature Flag Rollback

```bash
# Disable AI features
az appconfig kv set --name appconfig-skishop-prod \
  --key FEAT_SUPPORT_AI_CLASSIFICATION \
  --value false \
  --yes

# The change will be picked up within 30 seconds due to config refresh
```

### Full Environment Rollback

```bash
# Switch back to blue environment
kubectl apply -f deployment/k8s/blue-green/blue-service.yaml

# Verify traffic is routed to blue
kubectl get service support-service -n skishop-prod

# Keep green environment running for investigation
# Remove after analysis is complete
```

## Monitoring and Alerts

### Key Dashboards

1. **Service Health Dashboard**
   - Request rate, latency, error rate
   - Pod status and resource utilization
   - Database connection pool metrics

2. **Business Metrics Dashboard**
   - Cases created/closed per hour
   - SLA breach rate
   - AI feature usage

3. **Cost Dashboard**
   - Azure resource costs
   - AI token usage
   - Database and Redis costs

### Alert Channels

- **Critical Alerts:** PagerDuty → On-call engineer
- **Warning Alerts:** Slack #support-service-alerts
- **Cost Alerts:** Email to finance team

## Support and Escalation

### Incident Response

1. **On-call Engineer** (Primary)
   - Email: <oncall@skishop.com>
   - Phone: +1-555-0100

2. **Engineering Lead** (Secondary)
   - Email: <eng-lead@skishop.com>
   - Phone: +1-555-0101

3. **Platform Team** (Escalation)
   - Slack: #platform-team
   - Email: <platform@skishop.com>

### Common Issues and Resolutions

See `docs/RUNBOOK.md` for detailed troubleshooting procedures.

## Appendix

### Environment Variables

| Variable | Description | Required |
|----------|-------------|----------|
| `SPRING_PROFILES_ACTIVE` | Active Spring profile | Yes |
| `FEAT_SUPPORT_AI_CLASSIFICATION` | Enable AI features | No |
| `SAFE_SUPPORT_READ_ONLY_MODE` | Emergency read-only mode | No |

### Resource Requirements

| Environment | Pods | CPU per Pod | Memory per Pod |
|-------------|------|-------------|----------------|
| Dev | 1 | 500m | 1Gi |
| Test | 2 | 500m | 1Gi |
| Staging | 3 | 1000m | 2Gi |
| Production | 3-10 | 1000m-2000m | 2Gi |

### Database Schema Version

Current schema version: `V1__support_core_schema.sql`

Migration history tracked in `flyway_schema_history` table.
