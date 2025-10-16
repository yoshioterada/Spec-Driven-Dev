/**
 * Point Service Load Test
 * 
 * This k6 script validates performance under 1.5× projected peak load.
 * 
 * Usage:
 *   k6 run --vus 100 --duration 10m load-test.js
 * 
 * SLO Targets:
 *   - Accrual p95 < 450ms
 *   - Redemption p95 < 500ms
 *   - Balance query p95 < 100ms
 *   - Error rate < 1%
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const accrualLatency = new Trend('accrual_latency');
const redemptionLatency = new Trend('redemption_latency');
const balanceQueryLatency = new Trend('balance_query_latency');
const errorRate = new Rate('error_rate');

// Configuration
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8086';
const ADMIN_TOKEN = __ENV.ADMIN_TOKEN || 'test-token';

// Load profile options
export const options = {
  stages: [
    { duration: '2m', target: 50 },   // Ramp up to 50 VUs
    { duration: '5m', target: 100 },  // Ramp up to 100 VUs (peak)
    { duration: '3m', target: 100 },  // Stay at peak
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    'http_req_duration{endpoint:accrual}': ['p(95)<450'],       // Accrual SLO
    'http_req_duration{endpoint:redemption}': ['p(95)<500'],    // Redemption SLO
    'http_req_duration{endpoint:balance}': ['p(95)<100'],       // Balance query SLO
    'http_req_failed': ['rate<0.01'],                           // Error rate < 1%
    'accrual_latency': ['p(95)<450'],
    'redemption_latency': ['p(95)<500'],
    'balance_query_latency': ['p(95)<100'],
    'error_rate': ['rate<0.01'],
  },
};

/**
 * Generate a random ULID-like customer ID for testing
 */
function generateCustomerId() {
  const timestamp = Date.now().toString(36);
  const random = Math.random().toString(36).substring(2, 15);
  return `01${timestamp}${random}`.substring(0, 26).toLowerCase();
}

/**
 * Generate a random order ID
 */
function generateOrderId() {
  return `ORDER-${Date.now()}-${Math.floor(Math.random() * 10000)}`;
}

/**
 * Main test scenario
 */
export default function () {
  const customerId = generateCustomerId();
  
  // Scenario 1: Balance Query (40% of traffic)
  if (Math.random() < 0.4) {
    testBalanceQuery(customerId);
  }
  // Scenario 2: Accrual (35% of traffic)
  else if (Math.random() < 0.75) {
    testAccrual(customerId);
  }
  // Scenario 3: Redemption (25% of traffic)
  else {
    testRedemption(customerId);
  }
  
  sleep(1); // 1 second think time between requests
}

/**
 * Test balance query endpoint
 */
function testBalanceQuery(customerId) {
  const start = Date.now();
  
  const response = http.get(
    `${BASE_URL}/api/v1/loyalty/customers/${customerId}/balance`,
    {
      tags: { endpoint: 'balance' },
    }
  );
  
  const duration = Date.now() - start;
  balanceQueryLatency.add(duration);
  
  const success = check(response, {
    'balance query status is 200 or 404': (r) => r.status === 200 || r.status === 404,
    'balance query has reasonable response time': (r) => r.timings.duration < 200,
  });
  
  if (!success) {
    errorRate.add(1);
  } else {
    errorRate.add(0);
  }
}

/**
 * Test point accrual endpoint
 */
function testAccrual(customerId) {
  const start = Date.now();
  
  const payload = JSON.stringify({
    points: Math.floor(Math.random() * 500) + 50, // 50-550 points
    reason: 'Load test purchase',
    referenceId: generateOrderId(),
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'X-Performed-By': 'load-test@skishop.com',
      'Authorization': `Bearer ${ADMIN_TOKEN}`,
    },
    tags: { endpoint: 'accrual' },
  };
  
  const response = http.post(
    `${BASE_URL}/api/v1/loyalty/customers/${customerId}/accruals`,
    payload,
    params
  );
  
  const duration = Date.now() - start;
  accrualLatency.add(duration);
  
  const success = check(response, {
    'accrual status is 200 or 201': (r) => r.status === 200 || r.status === 201,
    'accrual response has balance': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.availablePoints !== undefined;
      } catch {
        return false;
      }
    },
    'accrual has reasonable response time': (r) => r.timings.duration < 600,
  });
  
  if (!success) {
    errorRate.add(1);
  } else {
    errorRate.add(0);
  }
}

/**
 * Test redemption endpoint (reserve points)
 */
function testRedemption(customerId) {
  const start = Date.now();
  
  const payload = JSON.stringify({
    points: Math.floor(Math.random() * 300) + 100, // 100-400 points
    cartId: `CART-${Date.now()}-${Math.floor(Math.random() * 10000)}`,
    ttlSeconds: 1800,
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
    },
    tags: { endpoint: 'redemption' },
  };
  
  const response = http.post(
    `${BASE_URL}/api/v1/loyalty/customers/${customerId}/redemptions`,
    payload,
    params
  );
  
  const duration = Date.now() - start;
  redemptionLatency.add(duration);
  
  const success = check(response, {
    'redemption status is 200, 201, 400, or 404': (r) => 
      [200, 201, 400, 404].includes(r.status),
    'redemption has reasonable response time': (r) => r.timings.duration < 700,
  });
  
  if (!success && response.status !== 400) {
    // 400 is acceptable (insufficient balance)
    errorRate.add(1);
  } else {
    errorRate.add(0);
  }
}

/**
 * Setup function - runs once before tests
 */
export function setup() {
  console.log('Starting Point Service load test...');
  console.log(`Target: ${BASE_URL}`);
  console.log('Load profile: Ramp to 100 VUs over 12 minutes');
  console.log('SLO Thresholds:');
  console.log('  - Accrual p95 < 450ms');
  console.log('  - Redemption p95 < 500ms');
  console.log('  - Balance query p95 < 100ms');
  console.log('  - Error rate < 1%');
}

/**
 * Teardown function - runs once after tests
 */
export function teardown(data) {
  console.log('Load test completed!');
}
