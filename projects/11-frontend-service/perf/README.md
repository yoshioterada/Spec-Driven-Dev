# Performance Tests

This directory contains k6 load test scripts for the Frontend Service (BFF).

## Prerequisites

- [k6](https://k6.io/) installed
- Service running locally or accessible endpoint
- Valid JWT token for authentication

## Running Tests

### Customer Home Aggregation Test

Tests the main customer home page aggregation with 4 downstream services.

```bash
k6 run perf/customer-home.js
```

**With custom configuration:**

```bash
k6 run perf/customer-home.js \
  --env BASE_URL=https://ski-shop.example.com \
  --env JWT_TOKEN=<your-token>
```

### SSE Scalability Test

Tests SSE connection scalability up to 1500+ concurrent connections.

```bash
k6 run perf/sse-scalability.js
```

### All Tests

Run all performance tests:

```bash
./perf/run-all-tests.sh
```

## Test Scenarios

| Test | Load Profile | SLO | Duration |
|------|--------------|-----|----------|
| `customer-home.js` | 50 → 300 VUs | p95 < 1200ms | 15 min |
| `sse-scalability.js` | 500 → 1500 VUs | Success >95% | 13 min |
| `admin-dashboard.js` | 20 → 100 VUs | p95 < 800ms | 12 min |
| `order-pagination.js` | 30 → 150 VUs | p95 < 800ms | 10 min |
| `cache-effectiveness.js` | 100 VUs | Hit rate >70% | 10 min |

## Results

Test results are saved to `perf/results/` directory in JSON format.

## Metrics

Each test tracks:

- Request latency (p50, p95, p99)
- Error rate
- Throughput
- Custom metrics (cache hit rate, connection success, etc.)

## Troubleshooting

**401 Unauthorized:**

- Ensure JWT_TOKEN is valid and not expired
- Check token has required scopes

**Connection Refused:**

- Verify service is running
- Check BASE_URL is correct

**Thresholds Failing:**

- Review service logs for errors
- Check downstream service health
- Verify Redis connectivity
