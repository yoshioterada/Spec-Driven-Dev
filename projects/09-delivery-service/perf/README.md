# Delivery Service - Performance Testing Suite

This directory contains k6 load testing scripts for validating Delivery Service performance under 1.5× projected peak load as required by Phase 5.

## Test Scripts

### 1. Shipment Creation Load Test

**File**: `shipment-creation-load-test.js`

Tests shipment creation and label generation endpoints under peak load.

**SLO Targets**:

- Shipment create p95 < 1200ms
- Label generation p95 < 1500ms
- Error rate < 1%

**Usage**:

```bash
k6 run --vus 150 --duration 10m shipment-creation-load-test.js
```

**Environment Variables**:

- `BASE_URL`: Service base URL (default: `http://localhost:8089`)
- `AUTH_TOKEN`: Bearer token for authentication

### 2. Pickup Flow Load Test

**File**: `pickup-flow-load-test.js`

Tests complete pickup workflow including reservation, check-in, and completion.

**SLO Targets**:

- Pickup reservation p95 < 800ms
- Check-in p95 < 500ms
- Completion p95 < 600ms
- Error rate < 1%

**Usage**:

```bash
k6 run --vus 100 --duration 10m pickup-flow-load-test.js
```

### 3. Carrier Webhook Load Test

**File**: `carrier-webhook-load-test.js`

Tests carrier webhook ingestion performance under high-volume tracking updates.

**SLO Targets**:

- Webhook processing p95 < 500ms
- Error rate < 0.5%

**Usage**:

```bash
k6 run --vus 80 --duration 10m carrier-webhook-load-test.js
```

**Tested Carriers**:

- FedEx
- UPS
- DHL
- Yamato Transport (Japanese)
- Sagawa Express (Japanese)

## Prerequisites

1. **Install k6**:

   ```bash
   # macOS
   brew install k6
   
   # Ubuntu/Debian
   sudo gpg -k
   sudo gpg --no-default-keyring --keyring /usr/share/keyrings/k6-archive-keyring.gpg --keyserver hkp://keyserver.ubuntu.com:80 --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
   echo "deb [signed-by=/usr/share/keyrings/k6-archive-keyring.gpg] https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
   sudo apt-get update
   sudo apt-get install k6
   
   # Windows
   choco install k6
   ```

2. **Service Running**: Ensure the Delivery Service is running and accessible

3. **Database & Redis**: PostgreSQL and Redis must be running

4. **Authentication**: Configure valid bearer token if auth is enabled

## Running Tests

### Local Development

```bash
# Start dependencies
cd ../../docker
docker compose -f docker-compose.auth-management.yml up -d

# Run specific test
cd ../projects/09-delivery-service/perf
k6 run shipment-creation-load-test.js

# With custom configuration
BASE_URL=http://localhost:8089 AUTH_TOKEN=your-token k6 run shipment-creation-load-test.js
```

### Staging Environment

```bash
# Against staging environment (use appropriate token)
BASE_URL=https://delivery-staging.skishop.com \
AUTH_TOKEN=$STAGING_TOKEN \
k6 run --vus 150 --duration 15m shipment-creation-load-test.js
```

### Production Rehearsal

```bash
# Production-like load test (requires approval)
BASE_URL=https://delivery.skishop.com \
AUTH_TOKEN=$PROD_TOKEN \
k6 run --vus 200 --duration 20m shipment-creation-load-test.js
```

## Load Profiles

All tests follow a standard load profile pattern:

1. **Warm-up**: Gradual ramp to baseline load
2. **Normal Peak**: Ramp to expected peak load
3. **1.5× Peak**: Ramp to 150% of peak (validation target)
4. **Sustain**: Hold at peak for extended period
5. **Ramp Down**: Gradual reduction to zero

## Metrics & Thresholds

### Key Metrics Tracked

- **HTTP Request Duration**: Latency percentiles (p50, p95, p99)
- **Error Rate**: Percentage of failed requests
- **Throughput**: Requests per second
- **Success Rate**: Percentage of successful operations
- **Custom Domain Metrics**: Operation-specific latencies

### Threshold Violations

Tests will fail if any threshold is exceeded:

- SLO violations (latency or error rate)
- Resource exhaustion
- Timeout occurrences

## Performance Tuning

Based on test results, tune these configurations:

### Application Configuration

**`application-production.yaml`**:

```yaml
spring:
  datasource:
    hikari:
      maximum-pool-size: 50
      minimum-idle: 10
      connection-timeout: 5000
  
  data:
    redis:
      lettuce:
        pool:
          max-active: 50
          max-idle: 20

delivery:
  resilience:
    carrier:
      timeout: 3000ms
      bulkhead-max-concurrent: 50
    redis:
      timeout: 500ms
```

### Database Tuning

```sql
-- PostgreSQL connection tuning
ALTER SYSTEM SET max_connections = '200';
ALTER SYSTEM SET shared_buffers = '2GB';
ALTER SYSTEM SET effective_cache_size = '6GB';
ALTER SYSTEM SET work_mem = '32MB';
```

### Redis Tuning

```conf
# redis.conf
maxclients 10000
maxmemory 2gb
maxmemory-policy allkeys-lru
```

## Monitoring During Tests

Monitor these metrics during load tests:

1. **Application Metrics** (Grafana):
   - `fulfillment.shipment.create.latency`
   - `fulfillment.carrier.api.failure_rate`
   - `fulfillment.outbox.dispatch.lag`

2. **System Metrics**:
   - CPU utilization (< 70%)
   - Memory usage (< 80%)
   - Database connections (< max pool)
   - Redis connections (< max clients)

3. **Database Metrics**:
   - Connection pool usage
   - Query latency
   - Lock waits
   - Transaction throughput

## Troubleshooting

### High Latency

1. Check database connection pool size
2. Review slow query logs
3. Verify Redis cache hit rate
4. Check carrier API response times
5. Review circuit breaker states

### High Error Rate

1. Check application logs for exceptions
2. Verify auth token validity
3. Review rate limiter configurations
4. Check database connection errors
5. Verify outbox dispatcher health

### Memory Issues

1. Review heap dump
2. Check Redis memory usage
3. Verify cache TTL configurations
4. Review connection pool settings

## CI/CD Integration

### GitHub Actions

```yaml
name: Performance Test
on:
  schedule:
    - cron: '0 2 * * 0'  # Weekly on Sunday 2 AM
  workflow_dispatch:

jobs:
  load-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v3
      - name: Setup k6
        run: |
          sudo apt-get update
          sudo apt-get install k6
      - name: Run load tests
        run: |
          cd projects/09-delivery-service/perf
          k6 run --out json=results.json shipment-creation-load-test.js
      - name: Upload results
        uses: actions/upload-artifact@v3
        with:
          name: k6-results
          path: results.json
```

## Report Interpretation

### Successful Test

```text
✓ shipment create status is 201
✓ shipment create latency < 2000ms
✓ label generation status is 202

checks.........................: 100.00% ✓ 15000  ✗ 0
http_req_duration..............: avg=450ms  p95=850ms  p99=1100ms
http_req_failed................: 0.00%
shipment_create_latency........: avg=420ms  p95=820ms  p99=1050ms
```

### Failed Test

```text
✗ shipment create latency < 2000ms
  ↳  98% — ✓ 14700  ✗ 300

http_req_duration..............: avg=1250ms  p95=2100ms  p99=3500ms
http_req_failed................: 2.00%
```

**Action**: Investigate latency spikes, check database/Redis performance

## Phase 5 Validation Checklist

- [ ] All 3 load test scripts execute successfully
- [ ] SLO thresholds met at 1.5× peak load
- [ ] Error rate < 1% sustained for 10+ minutes
- [ ] Resource utilization within acceptable limits
- [ ] No memory leaks detected
- [ ] Circuit breakers functioning correctly
- [ ] Idempotency working under load
- [ ] Database connection pool sized appropriately
- [ ] Redis cache performance validated
- [ ] Carrier webhook processing scales linearly

## References

- [k6 Documentation](https://k6.io/docs/)
- [Phase 5 Implementation Plan](../docs/phase5-implementation-plan.md)
- [Delivery Service Spec](../../../design-docs/09-Delivery-Service.md)
- [Observability Dashboard](../observability/delivery-service-dashboard.json)
