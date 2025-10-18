import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const cacheHitRate = new Rate('cache_hit_rate');
const aggregationLatency = new Trend('aggregation_latency');

// Test configuration
export const options = {
  stages: [
    { duration: '2m', target: 50 },    // Warm-up
    { duration: '5m', target: 200 },   // Ramp to peak load
    { duration: '5m', target: 300 },   // 1.5x peak traffic
    { duration: '2m', target: 50 },    // Ramp down
    { duration: '1m', target: 0 },     // Cool down
  ],
  thresholds: {
    'http_req_duration{endpoint:customer_home}': ['p(95)<1200'], // SLO: p95 < 1.2s
    'http_req_failed': ['rate<0.01'],                            // Error rate < 1%
    'cache_hit_rate': ['rate>0.70'],                             // Cache hit rate > 70%
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:3000';
const JWT_TOKEN = __ENV.JWT_TOKEN || 'dev-token'; // Use valid JWT in production

export default function () {
  const params = {
    headers: {
      'Authorization': `Bearer ${JWT_TOKEN}`,
      'Content-Type': 'application/json',
      'X-Correlation-ID': `load-test-${__VU}-${__ITER}`,
    },
    tags: { endpoint: 'customer_home' },
  };

  // Test customer home aggregation
  const startTime = new Date();
  const response = http.get(`${BASE_URL}/api/v1/customer/home`, params);
  const duration = new Date() - startTime;

  // Validate response
  const success = check(response, {
    'status is 200': (r) => r.status === 200,
    'has userId': (r) => JSON.parse(r.body).data.userId !== undefined,
    'has recommendations': (r) => JSON.parse(r.body).data.recommendations !== undefined,
    'has recentOrders': (r) => JSON.parse(r.body).data.recentOrders !== undefined,
    'has loyaltyPoints': (r) => JSON.parse(r.body).data.loyaltyPoints !== undefined,
    'has activeCoupons': (r) => JSON.parse(r.body).data.activeCoupons !== undefined,
  });

  // Track cache hit/miss
  if (response.status === 200) {
    const body = JSON.parse(response.body);
    const isCached = body.meta && body.meta.cached === true;
    cacheHitRate.add(isCached ? 1 : 0);
    
    if (!isCached) {
      aggregationLatency.add(duration);
    }
  }

  // Think time: simulate user reading the page
  sleep(Math.random() * 3 + 2); // 2-5 seconds
}

export function handleSummary(data) {
  const p95 = data.metrics.http_req_duration.values['p(95)'];
  const errorRate = data.metrics.http_req_failed.values.rate;
  const cacheRate = data.metrics.cache_hit_rate.values.rate;
  
  return {
    'stdout': `
Performance Test Summary - Customer Home Aggregation
================================================================

Duration: ${data.state.testRunDurationMs / 1000}s
Requests: ${data.metrics.http_reqs.values.count}

Response Time:
  p50: ${data.metrics.http_req_duration.values['p(50)']}ms
  p95: ${p95}ms ${p95 < 1200 ? '✓' : '✗'} SLO: <1200ms
  p99: ${data.metrics.http_req_duration.values['p(99)']}ms
  
Error Rate: ${(errorRate * 100).toFixed(2)}% ${errorRate < 0.01 ? '✓' : '✗'} SLO: <1%
Cache Hit Rate: ${(cacheRate * 100).toFixed(2)}% ${cacheRate > 0.70 ? '✓' : '✗'} SLO: >70%

Status: ${p95 < 1200 && errorRate < 0.01 && cacheRate > 0.70 ? 'PASS ✓' : 'FAIL ✗'}
================================================================
    `,
    'perf/results/customer-home.json': JSON.stringify(data, null, 2),
  };
}
