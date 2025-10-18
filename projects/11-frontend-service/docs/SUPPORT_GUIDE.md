# Frontend Service (BFF) Support Guide

## Overview

This guide provides L1/L2 support teams with troubleshooting procedures for
common Frontend Service issues.

## Quick Links

- **Health Check:** `https://ski-shop.example.com/api/v1/common/health`
- **Metrics:** `https://ski-shop.example.com/metrics`
- **Grafana Dashboard:** [Frontend Overview](https://grafana.ski-shop.example.com/d/frontend-overview)
- **Logs:** Azure Log Analytics workspace
- **Alerts:** PagerDuty integration

## Common Issues

### 1. "Page Loading Slowly"

**Symptoms:**

- Customer reports slow page load times
- Dashboard widgets taking >3 seconds to load

**Diagnosis:**

```bash
# Check current latency
curl https://ski-shop.example.com/metrics | grep http_request_duration

# Look for p95 latency
# Expected: <1200ms for customer endpoints
```

**Resolution:**

1. Check cache hit rate in Grafana (should be >70%)
2. If cache hit rate is low, check Redis connectivity
3. If Redis is healthy, check downstream service status
4. If latency persists, escalate to on-call engineer

**Escalation:** If p95 > 2000ms for >10 minutes

---

### 2. "Can't See Notifications" (SSE Issues)

**Symptoms:**

- Real-time notifications not appearing
- Badge counts not updating
- Admin console shows "Connecting..." indefinitely

**Diagnosis:**

```bash
# Check SSE connection count
curl https://ski-shop.example.com/metrics | grep sse_active_connections

# Check for SSE errors in logs
# Azure Log Analytics query:
# traces 
# | where message contains "SSE" 
# | where severityLevel >= 3
```

**Resolution:**

1. Ask user to refresh the page
2. Check if SSE connection limit reached (max 5 per user)
   - If yes, user may have multiple tabs open
3. Check network connectivity (firewall/proxy blocking SSE)
4. If issue persists, restart user's browser

**Escalation:** If affecting multiple users

---

### 3. "Authentication Errors"

**Symptoms:**

- 401 Unauthorized errors
- "Invalid token" messages
- User can't access any pages

**Diagnosis:**

```bash
# Check authentication metrics
curl https://ski-shop.example.com/metrics | grep http_requests_total | grep 401

# Check recent auth failures
# Azure Log Analytics:
# traces
# | where customDimensions.statusCode == 401
# | order by timestamp desc
# | take 50
```

**Resolution:**

1. Ask user to log out and log back in
2. Clear browser cookies/cache
3. Check if user's session was revoked by admin
4. Verify Azure Entra ID is operational
5. Check if JWT signing keys were rotated recently

**Escalation:** If multiple users affected or Entra ID issue

---

## Monitoring Queries

### Grafana/Prometheus Queries

**Current Error Rate:**

```promql
rate(frontend_http_requests_total{status_code=~"5.."}[5m])
```

**Cache Hit Rate:**

```promql
rate(frontend_cache_hit_total[5m]) / 
(rate(frontend_cache_hit_total[5m]) + rate(frontend_cache_miss_total[5m]))
```

**Active SSE Connections:**

```promql
frontend_sse_active_connections
```

**Request Latency (p95):**

```promql
histogram_quantile(0.95, 
  rate(frontend_http_request_duration_seconds_bucket[5m]))
```

---

## Escalation Matrix

| Issue Type | Severity | First Contact | Escalation |
|------------|----------|---------------|------------|
| Slow performance | SEV3 | On-call SRE | Engineering Lead |
| Authentication errors | SEV2 | On-call Security | Security Team Lead |
| Service outage | SEV1 | On-call SRE | VP Engineering |
| Feature flag issue | SEV3 | On-call Engineer | Product Manager |
| Data inconsistency | SEV2 | On-call Engineer | Engineering Lead |

---

## Useful Commands

### Cache Operations

```bash
# Warm up cache
npm run ops:cache-warmup

# Purge specific user's cache
npm run ops:cache-purge --userId=<userId>

# Clear all cache (emergency)
npm run ops:cache-clear-all
```

### Feature Flags

```bash
# Check all flags
npm run ops:flag-status

# Toggle specific flag
npm run ops:flag-toggle --flag=FEAT_RECO_PERSONALIZED --value=false

# Rollback to safe mode
npm run ops:flag-safe-mode
```

---

**Last Updated:** 2025-10-18  
**Document Owner:** SRE Team
