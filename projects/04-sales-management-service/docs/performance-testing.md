# Performance Testing Guide - Sales Management Service

## Overview

This document outlines the performance testing strategy, test scenarios, and expected results for the Sales Management Service. The goal is to validate service behavior under peak load conditions (1.5× projected peak) and ensure SLO compliance.

## Performance Targets (SLOs)

### API Latency Targets

- **Checkout (POST /api/v1/orders)**: p95 < 1200ms, p99 < 2000ms
- **Get Order (GET /api/v1/orders/{id})**: p95 < 200ms, p99 < 500ms
- **Timeline (GET /api/v1/orders/{id}/timeline)**: p95 < 300ms, p99 < 600ms
- **Admin Operations**: p95 < 500ms, p99 < 1000ms

### Throughput Targets

- **Peak Season (Nov-Feb)**: 500 orders/min sustained (8.3 orders/sec)
- **Test Load (1.5× peak)**: 750 orders/min (12.5 orders/sec)
- **Concurrent Users**: 1,000 active checkout sessions

### Resource Utilization Targets

- **CPU**: < 70% average, < 85% p95
- **Memory**: < 75% heap utilization
- **Database Connections**: < 80% pool capacity
- **Cache Hit Ratio**: > 85% for order reads

## Test Environment

### Infrastructure

- **Compute**: 3× app instances (2 CPU, 4GB RAM each)
- **Database**: PostgreSQL with 2 read replicas
- **Cache**: Redis cluster (3 nodes)
- **Message Bus**: Azure Service Bus (Standard tier)

### Test Tool: k6

```bash
# Install k6
brew install k6  # macOS
# or
wget https://github.com/grafana/k6/releases/download/v0.48.0/k6-v0.48.0-linux-amd64.tar.gz
tar -xzf k6-v0.48.0-linux-amd64.tar.gz
sudo mv k6 /usr/local/bin/
```

## Test Scenarios

### 1. Checkout Load Test

**File**: `perf/checkout-load-test.js`

```javascript
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const checkoutErrorRate = new Rate('checkout_errors');
const checkoutDuration = new Trend('checkout_duration', true);

export const options = {
    stages: [
        { duration: '2m', target: 50 },   // Ramp up to 50 VUs
        { duration: '5m', target: 100 },  // Ramp to 100 VUs
        { duration: '10m', target: 200 }, // Sustained 200 VUs (12.5/sec)
        { duration: '2m', target: 0 },    // Ramp down
    ],
    thresholds: {
        'http_req_duration{name:checkout}': ['p(95)<1200', 'p(99)<2000'],
        'checkout_errors': ['rate<0.01'], // < 1% error rate
        'http_req_failed': ['rate<0.01'],
    },
};

export default function () {
    const baseUrl = __ENV.BASE_URL || 'http://localhost:8084';
    const cartId = `cart-${__VU}-${__ITER}`;
    
    const payload = JSON.stringify({
        cartId: cartId,
        customerId: `cust-${__VU}`,
        lines: [
            {
                skuId: 'SKI-001',
                quantity: 2,
                unitPrice: { amount: 499.99, currency: 'USD' }
            }
        ],
        payment: {
            paymentIntentId: `pi-${cartId}`,
            amount: { amount: 999.98, currency: 'USD' },
            method: 'CREDIT_CARD'
        },
        shippingAddress: {
            street: '123 Main St',
            city: 'Denver',
            state: 'CO',
            zipCode: '80202',
            country: 'US'
        }
    });

    const params = {
        headers: {
            'Content-Type': 'application/json',
            'Idempotency-Key': `ik-${cartId}`,
        },
        tags: { name: 'checkout' },
    };

    const response = http.post(`${baseUrl}/api/v1/orders`, payload, params);
    
    const success = check(response, {
        'status is 201': (r) => r.status === 201,
        'response has orderId': (r) => JSON.parse(r.body).orderId !== undefined,
        'response time OK': (r) => r.timings.duration < 2000,
    });

    checkoutErrorRate.add(!success);
    checkoutDuration.add(response.timings.duration);

    sleep(1);
}
```

### 2. Read Operations Load Test

**File**: `perf/read-load-test.js`

```javascript
import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
    stages: [
        { duration: '2m', target: 100 },
        { duration: '5m', target: 500 },  // High read load
        { duration: '2m', target: 0 },
    ],
    thresholds: {
        'http_req_duration{name:getOrder}': ['p(95)<200', 'p(99)<500'],
        'http_req_duration{name:getTimeline}': ['p(95)<300', 'p(99)<600'],
    },
};

// Shared array of order IDs to read (populated from prior checkout test)
const orderIds = ['order-1', 'order-2', 'order-3']; // In real test, load from file

export default function () {
    const baseUrl = __ENV.BASE_URL || 'http://localhost:8084';
    const orderId = orderIds[Math.floor(Math.random() * orderIds.length)];

    // Get order
    const getResponse = http.get(`${baseUrl}/api/v1/orders/${orderId}`, {
        tags: { name: 'getOrder' },
    });
    check(getResponse, {
        'get order status 200': (r) => r.status === 200,
    });

    sleep(0.5);

    // Get timeline
    const timelineResponse = http.get(`${baseUrl}/api/v1/orders/${orderId}/timeline`, {
        tags: { name: 'getTimeline' },
    });
    check(timelineResponse, {
        'get timeline status 200': (r) => r.status === 200,
    });

    sleep(1);
}
```

### 3. Spike Test

**File**: `perf/spike-test.js`

```javascript
import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
    stages: [
        { duration: '1m', target: 100 },
        { duration: '30s', target: 500 }, // Sudden spike
        { duration: '2m', target: 500 },  // Sustained
        { duration: '1m', target: 100 },
        { duration: '1m', target: 0 },
    ],
    thresholds: {
        'http_req_duration': ['p(95)<2000'], // Relaxed during spike
        'http_req_failed': ['rate<0.05'],     // Allow 5% errors during spike
    },
};

export default function () {
    const baseUrl = __ENV.BASE_URL || 'http://localhost:8084';
    const cartId = `cart-spike-${__VU}-${__ITER}`;
    
    const payload = JSON.stringify({
        cartId: cartId,
        customerId: `cust-${__VU}`,
        lines: [
            {
                skuId: 'SKI-001',
                quantity: 1,
                unitPrice: { amount: 299.99, currency: 'USD' }
            }
        ],
        payment: {
            paymentIntentId: `pi-${cartId}`,
            amount: { amount: 299.99, currency: 'USD' },
            method: 'CREDIT_CARD'
        }
    });

    const params = {
        headers: {
            'Content-Type': 'application/json',
            'Idempotency-Key': `ik-${cartId}`,
        },
    };

    http.post(`${baseUrl}/api/v1/orders`, payload, params);
    sleep(1);
}
```

### 4. Soak Test (Stability)

**File**: `perf/soak-test.js`

```javascript
import http from 'k6/http';
import { check, sleep } from 'k6';

export const options = {
    stages: [
        { duration: '2m', target: 100 },
        { duration: '2h', target: 100 },  // Sustained 2 hours
        { duration: '2m', target: 0 },
    ],
    thresholds: {
        'http_req_duration': ['p(95)<1200'],
        'http_req_failed': ['rate<0.01'],
    },
};

export default function () {
    const baseUrl = __ENV.BASE_URL || 'http://localhost:8084';
    const cartId = `cart-soak-${__VU}-${Date.now()}`;
    
    const payload = JSON.stringify({
        cartId: cartId,
        customerId: `cust-${__VU}`,
        lines: [
            {
                skuId: 'SKI-002',
                quantity: 1,
                unitPrice: { amount: 599.99, currency: 'USD' }
            }
        ],
        payment: {
            paymentIntentId: `pi-${cartId}`,
            amount: { amount: 599.99, currency: 'USD' },
            method: 'CREDIT_CARD'
        }
    });

    const params = {
        headers: {
            'Content-Type': 'application/json',
            'Idempotency-Key': `ik-${cartId}`,
        },
    };

    const response = http.post(`${baseUrl}/api/v1/orders`, payload, params);
    check(response, {
        'status is 201': (r) => r.status === 201,
    });

    sleep(Math.random() * 5 + 2); // 2-7 seconds
}
```

## Running Tests

### Local Execution

```bash
# Checkout load test
k6 run perf/checkout-load-test.js

# With custom base URL
k6 run --env BASE_URL=https://staging.skishop.com perf/checkout-load-test.js

# Output to InfluxDB for visualization
k6 run --out influxdb=http://localhost:8086/k6 perf/checkout-load-test.js

# Cloud execution (k6 Cloud)
k6 cloud perf/checkout-load-test.js
```

### CI/CD Integration

```yaml
# .github/workflows/performance-test.yml
name: Performance Tests
on:
  schedule:
    - cron: '0 2 * * 0'  # Weekly Sunday 2 AM
  workflow_dispatch:

jobs:
  perf-test:
    runs-on: ubuntu-latest
    steps:
      - uses: actions/checkout@v3
      - name: Install k6
        run: |
          sudo apt-key adv --keyserver hkp://keyserver.ubuntu.com:80 --recv-keys C5AD17C747E3415A3642D57D77C6C491D6AC1D69
          echo "deb https://dl.k6.io/deb stable main" | sudo tee /etc/apt/sources.list.d/k6.list
          sudo apt-get update
          sudo apt-get install k6
      
      - name: Run checkout load test
        run: k6 run --out json=results.json perf/checkout-load-test.js
        env:
          BASE_URL: ${{ secrets.STAGING_URL }}
      
      - name: Check thresholds
        run: |
          if grep -q '"failed":true' results.json; then
            echo "Performance thresholds failed"
            exit 1
          fi
```

## Performance Tuning Checklist

### Application Tuning

- [ ] **HikariCP Connection Pool**
  - minimumIdle: 10
  - maximumPoolSize: 50
  - connectionTimeout: 30000ms
  - maxLifetime: 1800000ms (30 min)

- [ ] **JVM Settings**

  ```bash
  -Xms2g -Xmx2g
  -XX:+UseG1GC
  -XX:MaxGCPauseMillis=200
  -XX:+HeapDumpOnOutOfMemoryError
  ```

- [ ] **Thread Pools**
  - Tomcat max threads: 200
  - Async executor pool: 50
  - Outbox dispatcher threads: 5

### Database Tuning

- [ ] **Indexes Verified**
  - order_header(customer_id)
  - order_header(cart_id) - unique
  - order_line(order_id, sku_id)
  - outbox_event(status, created_at)
  - order_history(order_id, occurred_at)

- [ ] **Query Optimization**
  - EXPLAIN ANALYZE all major queries
  - Ensure index usage (no seq scans on large tables)
  - Connection pooling tuned

### Cache Tuning

- [ ] **Redis Configuration**
  - maxmemory-policy: allkeys-lru
  - maxmemory: 2gb
  - Eviction working as expected

- [ ] **Cache Keys & TTLs**
  - order:summary:{orderId}: 300s
  - order:timeline:{orderId}: 60s
  - High hit ratio verified (> 85%)

## Results Analysis

### Key Metrics to Monitor

1. **Response Time Percentiles**
   - p50, p95, p99 for each endpoint
   - Compare against SLO targets

2. **Throughput**
   - Requests per second sustained
   - Peak vs average

3. **Error Rate**
   - HTTP 4xx/5xx percentage
   - Specific error types

4. **Resource Utilization**
   - CPU usage patterns
   - Memory heap utilization
   - Database connection pool saturation
   - Cache hit/miss ratio

5. **Database Performance**
   - Query execution time
   - Connection wait time
   - Lock contention

### Sample Analysis

```bash
# Extract p95 latency from k6 output
cat results.json | jq '.metrics.http_req_duration.values["p(95)"]'

# Calculate throughput
cat results.json | jq '.metrics.http_reqs.values.count / .state.testRunDurationMs * 1000'

# Error rate
cat results.json | jq '.metrics.http_req_failed.values.rate'
```

## Acceptance Criteria

Performance test passes if:

1. **Latency SLOs Met**
   - Checkout p95 < 1200ms
   - Read operations p95 < 200ms
   - No degradation over soak test duration

2. **Throughput Achieved**
   - Sustained 750 orders/min (1.5× peak)
   - No circuit breakers tripped
   - Outbox lag < 5 seconds

3. **Resource Within Limits**
   - CPU < 85% p95
   - Memory < 75% heap
   - Database connections < 80% pool

4. **Stability Demonstrated**
   - 2-hour soak test passes
   - No memory leaks observed
   - Error rate < 1%

## Troubleshooting

### High Latency

1. Check database query performance
2. Verify cache hit ratio
3. Review circuit breaker status
4. Check external service latency

### High Error Rate

1. Review application logs
2. Check database connection pool
3. Verify circuit breaker thresholds
4. Review retry policies

### Memory Issues

1. Heap dump analysis
2. Check for connection leaks
3. Review cache eviction policy
4. Monitor GC pause times

## References

- [k6 Documentation](https://k6.io/docs/)
- [Performance Testing Best Practices](https://k6.io/docs/testing-guides/running-large-tests/)
- Operations Runbook: `docs/operations-runbook.md`
- SLO Definitions: `docs/phase4-readiness-checklist.md`

---

Last Updated: 2025-10-16
