# AI Advise Service - Alerting Rules

## Overview

This document defines alerting rules for the AI Advise Service based on SLO targets and operational thresholds.

## Critical Alerts (P1 - Immediate Response Required)

### 1. High Recommendation Latency

**Metric:** `recommendation.inference.latency`  
**Condition:** p95 > 750ms for 5 minutes  
**Threshold:** 750ms (SLO target)  
**Action:** Page on-call engineer  
**Runbook:** `runbooks/high-latency-runbook.md`

```yaml
- alert: HighRecommendationLatency
  expr: histogram_quantile(0.95, rate(recommendation_inference_latency_bucket[5m])) > 750
  for: 5m
  labels:
    severity: critical
    service: ai-advise-service
  annotations:
    summary: "Recommendation inference latency p95 exceeds SLO"
    description: "p95 latency is {{ $value }}ms, exceeds 750ms SLO for 5 minutes"
    runbook_url: "https://wiki/runbooks/ai-advise/high-latency"
```

### 2. High Error Rate

**Metric:** `recommendation.generation.total`  
**Condition:** Error rate > 2% for 10 minutes  
**Threshold:** 2% error rate  
**Action:** Page on-call engineer  
**Runbook:** `runbooks/high-error-rate-runbook.md`

```yaml
- alert: HighRecommendationErrorRate
  expr: |
    (
      rate(recommendation_generation_total{result="failure"}[10m]) 
      / rate(recommendation_generation_total[10m])
    ) > 0.02
  for: 10m
  labels:
    severity: critical
    service: ai-advise-service
  annotations:
    summary: "High error rate in recommendation generation"
    description: "Error rate is {{ $value | humanizePercentage }}, exceeds 2% threshold"
```

### 3. Outbox Backlog Critical

**Metric:** `recommendation.outbox.backlog.count`  
**Condition:** Backlog > 500 messages for 10 minutes  
**Threshold:** 500 messages  
**Action:** Page on-call engineer  
**Runbook:** `runbooks/outbox-backlog-runbook.md`

```yaml
- alert: OutboxBacklogCritical
  expr: recommendation_outbox_backlog_count > 500
  for: 10m
  labels:
    severity: critical
    service: ai-advise-service
  annotations:
    summary: "Critical outbox message backlog"
    description: "Outbox has {{ $value }} pending messages, exceeds 500 threshold"
    runbook_url: "https://wiki/runbooks/ai-advise/outbox-backlog"
```

### 4. Safety Threshold Breach

**Metric:** `recommendation.feedback.total`  
**Condition:** Negative feedback rate > 15% (1-hour window)  
**Threshold:** 15% negative sentiment  
**Action:** Page on-call + notify product team  
**Runbook:** `runbooks/safety-alert-runbook.md`

```yaml
- alert: HighNegativeFeedbackRate
  expr: |
    (
      rate(recommendation_feedback_total{sentiment=~"NEGATIVE|VERY_NEGATIVE"}[1h]) 
      / rate(recommendation_feedback_total[1h])
    ) > 0.15
  for: 5m
  labels:
    severity: critical
    service: ai-advise-service
    team: product
  annotations:
    summary: "High negative feedback rate detected"
    description: "Negative feedback rate is {{ $value | humanizePercentage }}, exceeds 15% safety threshold"
    action: "Safety automation may activate read-only mode"
```

## High Priority Alerts (P2 - Respond within 30 minutes)

### 5. Circuit Breaker Open

**Metric:** `resilience4j_circuitbreaker_state`  
**Condition:** Azure OpenAI circuit breaker open for 5 minutes  
**Action:** Investigate dependency health  
**Runbook:** `runbooks/circuit-breaker-runbook.md`

```yaml
- alert: AzureOpenAICircuitBreakerOpen
  expr: resilience4j_circuitbreaker_state{name="azureOpenAI"} == 1
  for: 5m
  labels:
    severity: high
    service: ai-advise-service
  annotations:
    summary: "Azure OpenAI circuit breaker is open"
    description: "Circuit breaker has been open for 5 minutes, fallback mode active"
```

### 6. High Fallback Usage

**Metric:** `recommendation.generation.total`  
**Condition:** Fallback rate > 50% for 15 minutes  
**Threshold:** 50% fallback usage  
**Action:** Investigate Azure OpenAI integration  

```yaml
- alert: HighFallbackUsage
  expr: |
    (
      rate(recommendation_generation_total{fallback_used="true"}[15m]) 
      / rate(recommendation_generation_total[15m])
    ) > 0.50
  for: 15m
  labels:
    severity: high
    service: ai-advise-service
  annotations:
    summary: "High fallback recommendation usage"
    description: "{{ $value | humanizePercentage }} of recommendations using fallback mode"
```

### 7. Low Cache Hit Ratio

**Metric:** `recommendation.cache.access`  
**Condition:** Cache hit ratio < 20% for 20 minutes  
**Threshold:** 20% hit rate  
**Action:** Check Redis health  

```yaml
- alert: LowCacheHitRatio
  expr: |
    (
      rate(recommendation_cache_access_total{result="hit"}[20m]) 
      / rate(recommendation_cache_access_total[20m])
    ) < 0.20
  for: 20m
  labels:
    severity: high
    service: ai-advise-service
  annotations:
    summary: "Low cache hit ratio detected"
    description: "Cache hit ratio is {{ $value | humanizePercentage }}, below 20% threshold"
```

## Medium Priority Alerts (P3 - Respond within 2 hours)

### 8. Outbox Backlog Warning

**Metric:** `recommendation.outbox.backlog.count`  
**Condition:** Backlog > 100 messages for 15 minutes  
**Threshold:** 100 messages  

```yaml
- alert: OutboxBacklogWarning
  expr: recommendation_outbox_backlog_count > 100
  for: 15m
  labels:
    severity: warning
    service: ai-advise-service
  annotations:
    summary: "Elevated outbox message backlog"
    description: "Outbox has {{ $value }} pending messages"
```

### 9. Increased Profile Update Latency

**Metric:** `recommendation.profile.update.duration`  
**Condition:** p95 > 500ms for 20 minutes  
**Threshold:** 500ms  

```yaml
- alert: HighProfileUpdateLatency
  expr: histogram_quantile(0.95, rate(recommendation_profile_update_duration_bucket[20m])) > 500
  for: 20m
  labels:
    severity: warning
    service: ai-advise-service
  annotations:
    summary: "Profile update latency elevated"
    description: "Profile update p95 latency is {{ $value }}ms"
```

### 10. Action-Required Feedback Accumulation

**Metric:** `recommendation.feedback.total`  
**Condition:** > 25 action-required feedback items  
**Threshold:** 25 items  
**Action:** Notify support team  

```yaml
- alert: ActionRequiredFeedbackAccumulation
  expr: sum(recommendation_feedback_total{action_required="true"}) > 25
  for: 30m
  labels:
    severity: warning
    service: ai-advise-service
    team: support
  annotations:
    summary: "Multiple feedback items require action"
    description: "{{ $value }} feedback items flagged for staff review"
```

## Notification Channels

### PagerDuty

- **Critical (P1):** Immediate page to on-call engineer
- **High (P2):** Alert via PagerDuty app
- **Warning (P3):** Email notification

### Microsoft Teams

- **Channel:** `#ai-advise-alerts`
- **Severity:** All alerts posted with severity tag
- **Mentions:** Critical alerts mention @oncall

### Email

- **Recipients:** `ai-advise-ops@company.com`
- **Severity:** Warning and above
- **Format:** HTML with runbook links

## Alert Tuning History

| Date | Alert | Change | Reason |
|------|-------|--------|--------|
| 2025-01-15 | HighRecommendationLatency | Threshold 500ms → 750ms | Align with updated SLO |
| 2025-01-10 | HighNegativeFeedbackRate | Window 30m → 1h | Reduce alert noise |

## Testing

### Synthetic Alert Testing

Run monthly to verify alert delivery:

```bash
# Trigger test alert
curl -X POST http://localhost:9090/api/v1/alerts \
  -H 'Content-Type: application/json' \
  -d '[{
    "labels": {"alertname":"TestAlert","severity":"warning"},
    "annotations": {"summary":"Monthly alert test"}
  }]'
```

### Runbook Validation

Quarterly validation of all runbooks with on-call rotation.

## Escalation Policy

1. **P1 (Critical)** - Immediate page → If no response in 15min, escalate to senior engineer
2. **P2 (High)** - Alert on-call → If no ack in 30min, escalate to team lead
3. **P3 (Warning)** - Notification → Review in next business day

## Maintenance Windows

Alert suppression during planned maintenance:

- Window announced 24h in advance
- Alerts silenced via Alertmanager
- Synthetic probes disabled
- Post-maintenance verification checklist

## References

- [SLO Definitions](../docs/slo-definitions.md)
- [Runbooks](../runbooks/)
- [Grafana Dashboards](./grafana/)
