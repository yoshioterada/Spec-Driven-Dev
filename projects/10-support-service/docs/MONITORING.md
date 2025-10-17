# Grafana Dashboard Configuration - Support Service

This document describes the Grafana dashboards for monitoring the Support Service.

## Dashboard Overview

### 1. Service Health Dashboard

**Purpose**: Real-time service health and performance metrics

**Panels**:

#### Request Rate

- Metric: `http_server_requests_seconds_count`
- Visualization: Time series graph
- Time range: Last 1 hour
- Refresh: 10s

```promql
rate(http_server_requests_seconds_count{job="support-service"}[5m])
```

#### Latency

- Metrics: P50, P95, P99
- Visualization: Time series graph
- Alert threshold: P95 > 1200ms

```promql
# P50
histogram_quantile(0.50, rate(http_server_requests_seconds_bucket{job="support-service"}[5m]))

# P95
histogram_quantile(0.95, rate(http_server_requests_seconds_bucket{job="support-service"}[5m]))

# P99
histogram_quantile(0.99, rate(http_server_requests_seconds_bucket{job="support-service"}[5m]))
```

#### Error Rate

- Metric: `http_server_requests_seconds_count{status=~"5.."}`
- Visualization: Gauge
- Alert threshold: > 1%

```promql
sum(rate(http_server_requests_seconds_count{job="support-service",status=~"5.."}[5m])) / 
sum(rate(http_server_requests_seconds_count{job="support-service"}[5m])) * 100
```

#### Pod Status

- Metric: `kube_pod_status_phase`
- Visualization: Stat panel
- Show: Running, Pending, Failed pods

```promql
sum(kube_pod_status_phase{namespace="skishop-prod",pod=~"support-service-.*",phase="Running"})
```

#### CPU Usage

- Metric: `container_cpu_usage_seconds_total`
- Visualization: Time series graph
- Alert threshold: > 70%

```promql
rate(container_cpu_usage_seconds_total{namespace="skishop-prod",pod=~"support-service-.*"}[5m]) * 100
```

#### Memory Usage

- Metric: `container_memory_working_set_bytes`
- Visualization: Time series graph
- Alert threshold: > 80%

```promql
container_memory_working_set_bytes{namespace="skishop-prod",pod=~"support-service-.*"} / 
container_spec_memory_limit_bytes{namespace="skishop-prod",pod=~"support-service-.*"} * 100
```

### 2. Business Metrics Dashboard

**Purpose**: Track key business KPIs

**Panels**:

#### Cases Created (Hourly)

- Metric: `support_case_created_total`
- Visualization: Bar chart
- Time range: Last 24 hours

```promql
increase(support_case_created_total{job="support-service"}[1h])
```

#### Cases Closed (Hourly)

- Metric: `support_case_closed_total`
- Visualization: Bar chart
- Time range: Last 24 hours

```promql
increase(support_case_closed_total{job="support-service"}[1h])
```

#### Active Cases

- Metric: Custom query to database
- Visualization: Single stat
- Update: Every 5 minutes

```sql
SELECT COUNT(*) FROM support.support_case WHERE status IN ('OPEN', 'IN_PROGRESS', 'ESCALATED')
```

#### Case Resolution Time

- Metric: `support_case_resolution_time_seconds`
- Visualization: Time series graph
- Show: Average, P50, P95

```promql
histogram_quantile(0.50, rate(support_case_resolution_time_seconds_bucket{job="support-service"}[5m]))
```

#### SLA Breach Rate

- Metrics: `support_sla_breach_response_total`, `support_sla_breach_resolution_total`
- Visualization: Gauge
- Alert threshold: > 5%

```promql
(
  rate(support_sla_breach_response_total{job="support-service"}[1h]) + 
  rate(support_sla_breach_resolution_total{job="support-service"}[1h])
) / rate(support_case_created_total{job="support-service"}[1h]) * 100
```

#### Cases by Severity

- Metric: `support_case_created_total` by severity
- Visualization: Pie chart
- Time range: Last 24 hours

```promql
sum by (severity) (increase(support_case_created_total{job="support-service"}[24h]))
```

#### Cases by Category

- Metric: `support_case_created_total` by category
- Visualization: Bar chart
- Time range: Last 24 hours

```promql
sum by (category) (increase(support_case_created_total{job="support-service"}[24h]))
```

### 3. AI Operations Dashboard

**Purpose**: Monitor AI feature performance and usage

**Panels**:

#### AI Classification Requests

- Metric: `support_ai_classification_count`
- Visualization: Time series graph

```promql
rate(support_ai_classification_count{job="support-service"}[5m])
```

#### AI Summarization Requests

- Metric: `support_ai_summarization_count`
- Visualization: Time series graph

```promql
rate(support_ai_summarization_count{job="support-service"}[5m])
```

#### AI Failure Rate

- Metric: `support_ai_failure_count`
- Visualization: Gauge
- Alert threshold: > 2%

```promql
rate(support_ai_failure_count{job="support-service"}[5m]) / 
(
  rate(support_ai_classification_count{job="support-service"}[5m]) + 
  rate(support_ai_summarization_count{job="support-service"}[5m])
) * 100
```

#### AI Chain Latency

- Metric: `support_ai_chain_latency_seconds`
- Visualization: Time series graph
- Alert threshold: P95 > 3s

```promql
histogram_quantile(0.95, rate(support_ai_chain_latency_seconds_bucket{job="support-service"}[5m]))
```

#### AI Token Usage (Estimated)

- Metric: Custom metric tracking token consumption
- Visualization: Bar chart
- Show: Daily usage vs. budget

```promql
sum(increase(support_ai_token_usage_total{job="support-service"}[24h]))
```

#### AI Cost Tracking

- Metric: Derived from token usage
- Visualization: Single stat + trend
- Formula: tokens * cost_per_token

```promql
sum(increase(support_ai_token_usage_total{job="support-service"}[24h])) * 0.0001
```

### 4. Infrastructure Dashboard

**Purpose**: Monitor infrastructure and dependencies

**Panels**:

#### Database Connection Pool

- Metric: `hikaricp_connections_active`
- Visualization: Time series graph
- Alert threshold: > 20 (out of 25)

```promql
hikaricp_connections_active{pool="HikariPool-1"}
hikaricp_connections_idle{pool="HikariPool-1"}
hikaricp_connections_max{pool="HikariPool-1"}
```

#### Database Query Duration

- Metric: `hikaricp_connections_acquire_seconds`
- Visualization: Time series graph

```promql
histogram_quantile(0.95, rate(hikaricp_connections_acquire_seconds_bucket{pool="HikariPool-1"}[5m]))
```

#### Redis Connection Status

- Metric: `redis_connection_pool_active`
- Visualization: Stat panel

```promql
redis_connection_pool_active{job="support-service"}
```

#### Redis Hit Rate

- Metric: `cache_gets_total`, `cache_hits_total`
- Visualization: Gauge
- Target: > 80%

```promql
rate(cache_hits_total{cache="support",job="support-service"}[5m]) / 
rate(cache_gets_total{cache="support",job="support-service"}[5m]) * 100
```

#### Service Bus Message Count

- Metric: Azure Monitor metric
- Visualization: Time series graph
- Alert threshold: > 1000

```azuremonitor
Perf
| where ObjectName == "ServiceBusMessaging"
| where CounterName == "Messages"
| summarize avg(CounterValue) by bin(TimeGenerated, 5m)
```

#### Outbox DLQ Depth

- Metric: `support_outbox_dlq_size`
- Visualization: Gauge
- Alert threshold: > 50

```promql
support_outbox_dlq_size{job="support-service"}
```

#### Event Processing Lag

- Metric: `support_event_processing_lag_seconds`
- Visualization: Time series graph
- Alert threshold: > 5s

```promql
support_event_processing_lag_seconds{job="support-service"}
```

## Alert Rules

### Critical Alerts

#### High Error Rate

```yaml
alert: SupportServiceHighErrorRate
expr: |
  sum(rate(http_server_requests_seconds_count{job="support-service",status=~"5.."}[5m])) / 
  sum(rate(http_server_requests_seconds_count{job="support-service"}[5m])) > 0.01
for: 5m
labels:
  severity: critical
  service: support-service
annotations:
  summary: "Support Service error rate above 1%"
  description: "Error rate is {{ $value | humanizePercentage }} for the last 5 minutes"
```

#### High Latency

```yaml
alert: SupportServiceHighLatency
expr: |
  histogram_quantile(0.95, rate(http_server_requests_seconds_bucket{job="support-service"}[5m])) > 1.2
for: 5m
labels:
  severity: critical
  service: support-service
annotations:
  summary: "Support Service P95 latency above 1200ms"
  description: "P95 latency is {{ $value | humanizeDuration }} for the last 5 minutes"
```

#### Database Connection Pool Exhaustion

```yaml
alert: SupportServiceDatabasePoolExhausted
expr: hikaricp_connections_active{pool="HikariPool-1"} > 23
for: 2m
labels:
  severity: critical
  service: support-service
annotations:
  summary: "Support Service database connection pool near exhaustion"
  description: "Active connections: {{ $value }} out of 25"
```

#### DLQ Size Exceeded

```yaml
alert: SupportServiceDLQSizeExceeded
expr: support_outbox_dlq_size{job="support-service"} > 50
for: 5m
labels:
  severity: critical
  service: support-service
annotations:
  summary: "Support Service DLQ size exceeded threshold"
  description: "DLQ contains {{ $value }} messages"
```

### Warning Alerts

#### AI Failure Rate High

```yaml
alert: SupportServiceAIFailureRateHigh
expr: |
  rate(support_ai_failure_count{job="support-service"}[10m]) / 
  (rate(support_ai_classification_count{job="support-service"}[10m]) + 
   rate(support_ai_summarization_count{job="support-service"}[10m])) > 0.02
for: 10m
labels:
  severity: warning
  service: support-service
annotations:
  summary: "Support Service AI failure rate above 2%"
  description: "AI failure rate is {{ $value | humanizePercentage }}"
```

#### Event Ingestion Lag

```yaml
alert: SupportServiceEventIngestionLag
expr: support_event_processing_lag_seconds{job="support-service"} > 5
for: 5m
labels:
  severity: warning
  service: support-service
annotations:
  summary: "Support Service event processing lag above 5 seconds"
  description: "Processing lag is {{ $value | humanizeDuration }}"
```

#### SLA Breach Rate High

```yaml
alert: SupportServiceSLABreachRateHigh
expr: |
  (rate(support_sla_breach_response_total{job="support-service"}[1h]) + 
   rate(support_sla_breach_resolution_total{job="support-service"}[1h])) / 
  rate(support_case_created_total{job="support-service"}[1h]) > 0.05
for: 1h
labels:
  severity: warning
  service: support-service
annotations:
  summary: "Support Service SLA breach rate above 5%"
  description: "SLA breach rate is {{ $value | humanizePercentage }}"
```

## Dashboard JSON Export

Dashboard JSON files can be exported and stored in:

- `deployment/monitoring/grafana-dashboards/`

Files:

- `service-health-dashboard.json`
- `business-metrics-dashboard.json`
- `ai-operations-dashboard.json`
- `infrastructure-dashboard.json`

## Alert Manager Configuration

Alerts are routed through Alert Manager to appropriate channels:

```yaml
route:
  receiver: 'default'
  group_by: ['alertname', 'service']
  group_wait: 10s
  group_interval: 10s
  repeat_interval: 12h
  routes:
  - match:
      severity: critical
      service: support-service
    receiver: 'pagerduty-support-service'
    continue: true
  - match:
      severity: warning
      service: support-service
    receiver: 'slack-support-service-alerts'

receivers:
- name: 'pagerduty-support-service'
  pagerduty_configs:
  - service_key: '<PAGERDUTY_KEY>'
    description: '{{ .CommonAnnotations.summary }}'

- name: 'slack-support-service-alerts'
  slack_configs:
  - api_url: '<SLACK_WEBHOOK>'
    channel: '#support-service-alerts'
    title: '{{ .CommonAnnotations.summary }}'
    text: '{{ .CommonAnnotations.description }}'
```

## Usage

### Import Dashboards

```bash
# Using Grafana API
curl -X POST http://grafana:3000/api/dashboards/db \
  -H "Content-Type: application/json" \
  -H "Authorization: Bearer <API_TOKEN>" \
  -d @service-health-dashboard.json
```

### Configure Data Sources

1. Prometheus for application metrics
2. Azure Monitor for Azure-specific metrics
3. PostgreSQL for direct database queries

### Set Up Alerts

1. Configure Alert Manager
2. Add notification channels
3. Test alert routing
4. Document escalation procedures
