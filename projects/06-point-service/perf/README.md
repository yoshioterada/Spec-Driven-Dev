# Performance Testing

This directory contains load testing scripts for the Point Service.

## Prerequisites

Install k6:

```bash
# macOS
brew install k6

# Linux
sudo gpg -k
sudo gpg --no-default-keyring --keyring /usr/share/keyrings/k6-archive-keyring.gpg --keyserver hkp://keyserver.ubuntu.com:80 --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
echo "deb [signed-by=/usr/share/keyrings/k6-archive-keyring.gpg] https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
sudo apt-get update
sudo apt-get install k6

# Windows
choco install k6
```

## Running Load Tests

### Basic Load Test

Run with default configuration (local environment):

```bash
k6 run load-test.js
```

### Production-Like Load Test

Test at 1.5× projected peak load:

```bash
k6 run --vus 100 --duration 10m load-test.js
```

### Custom Configuration

Override base URL and duration:

```bash
k6 run --vus 50 --duration 5m -e BASE_URL=http://point-service.staging.skishop.com load-test.js
```

## Test Scenarios

The load test simulates realistic traffic patterns:

- **40% Balance Queries** - Read operations
- **35% Accruals** - Point addition (admin operations)
- **25% Redemptions** - Point reservations (checkout flow)

## SLO Thresholds

| Metric | Target | Description |
|--------|--------|-------------|
| Accrual p95 latency | < 450ms | 95th percentile for accrual operations |
| Redemption p95 latency | < 500ms | 95th percentile for redemption operations |
| Balance query p95 latency | < 100ms | 95th percentile for balance queries |
| Error rate | < 1% | Overall error rate across all operations |

## Interpreting Results

### Successful Test Run

```text
✓ accrual_latency........................: avg=285ms  min=120ms  med=260ms  max=890ms  p(90)=380ms p(95)=420ms
✓ redemption_latency......................: avg=320ms  min=150ms  med=290ms  max=1.1s   p(90)=420ms p(95)=480ms
✓ balance_query_latency...................: avg=42ms   min=15ms   med=38ms   max=180ms  p(90)=68ms  p(95)=85ms
✓ error_rate..............................: 0.32%
✓ http_req_duration.......................: avg=215ms  min=15ms   med=180ms  max=1.1s   p(90)=380ms p(95)=450ms
```

**Result:** ✅ All thresholds met, service performing within SLO.

### Failed Test Run

```text
✗ accrual_latency........................: avg=680ms  min=200ms  med=620ms  max=2.3s   p(90)=920ms p(95)=1.2s
✗ error_rate..............................: 3.5%
```

**Result:** ❌ Accrual latency and error rate exceed thresholds. Investigation needed.

## Troubleshooting

### High Latency

If latencies exceed thresholds:

1. Check database connection pool utilization
2. Review slow query log
3. Check for lock contention
4. Verify Redis cache hit rate
5. Check CPU/memory utilization

### High Error Rate

If error rate > 1%:

1. Review application logs for exceptions
2. Check database connectivity
3. Verify API authentication
4. Check for rate limiting
5. Review circuit breaker status

## Test Data Cleanup

The load test creates test customers with generated IDs. To clean up:

```sql
-- Delete test data (use with caution)
DELETE FROM points_balance WHERE customer_id LIKE '01%';
DELETE FROM points_journal WHERE customer_id LIKE '01%';
DELETE FROM tier_progress WHERE customer_id LIKE '01%';
```

**Warning:** Only run cleanup in test/staging environments!

## CI/CD Integration

Run as part of CI pipeline:

```bash
#!/bin/bash
set -e

echo "Running performance smoke test..."
k6 run --vus 10 --duration 2m load-test.js

if [ $? -eq 0 ]; then
  echo "✅ Performance test passed"
  exit 0
else
  echo "❌ Performance test failed"
  exit 1
fi
```

## Continuous Load Testing

For soak testing (extended duration):

```bash
# 2-hour sustained load
k6 run --vus 50 --duration 2h load-test.js

# Monitor for memory leaks, connection leaks, etc.
```

## Cloud Load Testing

Run from k6 Cloud for distributed load testing:

```bash
# Sign up at https://k6.io/cloud
k6 cloud login
k6 cloud load-test.js
```

## Performance Baselines

Document baseline performance after each major release:

| Version | Date | Accrual p95 | Redemption p95 | Balance p95 | Error Rate |
|---------|------|-------------|----------------|-------------|------------|
| 1.0.0 | 2025-10-16 | 285ms | 380ms | 45ms | 0.32% |

## References

- [k6 Documentation](https://k6.io/docs/)
- [Point Service Operations Runbook](../docs/OPERATIONS-RUNBOOK.md)
- [Phase 5 Readiness Checklist](../docs/phase5-readiness-checklist.md)
