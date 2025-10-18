# Redis Cache Rebuild Runbook

## Overview

This runbook provides procedures for rebuilding the Redis edge cache after a
Redis outage or data corruption event.

**RTO:** < 5 minutes  
**RPO:** 0 (cache data is ephemeral and can be regenerated)

## Symptoms

- Redis connection failures in health check
- Cache miss rate suddenly at 100%
- Redis cluster reports data loss
- Cache keys missing after failover

## Impact

- **Severity:** SEV2
- **User Impact:** Increased latency as all requests bypass cache
- **Downstream Impact:** Higher load on downstream services
- **Business Impact:** Temporary performance degradation

## Prerequisites

- kubectl access to production cluster
- Redis admin credentials
- Access to monitoring dashboards

## Procedure

### 1. Verify Redis Status

```bash
# Check Redis health
kubectl exec -it redis-master-0 -n ski-shop -- redis-cli ping
# Expected: PONG

# Check replication status
kubectl exec -it redis-master-0 -n ski-shop -- redis-cli INFO replication

# Verify cluster connectivity from BFF
kubectl logs -l app=frontend-bff -n ski-shop --tail=50 | grep "Redis"
```

### 2. Clear Stale Cache (if corrupted)

```bash
# Connect to Redis
kubectl exec -it redis-master-0 -n ski-shop -- redis-cli

# Clear edge cache namespace (preserves session data)
SCAN 0 MATCH edge:* COUNT 1000
# For each key: DEL <key>

# Or use bulk delete
redis-cli --scan --pattern 'edge:*' | xargs redis-cli del
```

### 3. Trigger Cache Warmup

```bash
# Execute cache warmup script
kubectl exec -it deployment/frontend-bff -n ski-shop -- npm run ops:cache-warmup

# Monitor warmup progress
kubectl logs -f deployment/frontend-bff -n ski-shop | grep "CACHE_WARMUP"
```

### 4. Verify Cache Population

```bash
# Check cache key count
kubectl exec -it redis-master-0 -n ski-shop -- redis-cli DBSIZE

# Check cache hit rate in Grafana
# Dashboard: Frontend Overview → Cache Hit Rate panel
# Expected: Rising from 0% to >70% within 5 minutes
```

### 5. Monitor Service Health

```bash
# Check BFF health endpoint
curl https://ski-shop.example.com/api/v1/common/health | jq '.dependencies.redis'
# Expected: {"status": "UP", "message": "Connected"}

# Check Prometheus metrics
# Query: rate(frontend_cache_hit_total[5m]) /
#        (rate(frontend_cache_hit_total[5m]) +
#         rate(frontend_cache_miss_total[5m]))
# Expected: >0.70 within 10 minutes
```

## Validation

- [ ] Redis cluster reports healthy status
- [ ] Cache hit rate returns to >70%
- [ ] Response times return to normal (p95 < 1200ms)
- [ ] No errors in BFF logs
- [ ] Downstream service load decreases

## Rollback

If cache rebuild fails:

```bash
# Enable cache bypass feature flag
kubectl exec -it deployment/frontend-bff -n ski-shop -- \
  npm run ops:flag-toggle --flag=SAFE_FRONTEND_BYPASS_CACHE --value=true

# This will bypass cache entirely until Redis is stable
```

## Post-Incident

1. Document root cause in incident report
2. Review Redis cluster sizing and failover configuration
3. Update cache warmup strategy if needed
4. Schedule Redis cluster health review

## Related Runbooks

- [Service Bus Failover](./service-bus-failover.md)
- [Circuit Breaker Reset](./circuit-breaker-reset.md)
- [Outbox Replay](./outbox-replay.md)

## Escalation

- **Primary:** On-call SRE
- **Secondary:** Engineering Lead
- **Emergency:** VP Engineering

## References

- Redis Cluster Documentation: [link]
- Cache Key Patterns: See `edge-cache.repository.ts`
- Monitoring Dashboard: Grafana "Frontend Overview"
