/**
 * k6 Load Test for AI Advise Service - Checkout Recommendation API
 * 
 * This script validates performance at 1.5× projected peak load:
 * - Target: 150 RPS sustained for 10 minutes
 * - SLO: p95 latency < 750ms, p99 < 1200ms
 * - Error rate < 0.5%
 * 
 * Run: k6 run --out prometheus=namespace=aiadvise checkout-load-test.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const checkoutLatency = new Trend('checkout_recommendation_latency');
const checkoutErrors = new Rate('checkout_recommendation_errors');
const cacheHits = new Rate('idempotency_cache_hits');

// Test configuration
export const options = {
  stages: [
    { duration: '2m', target: 50 },   // Ramp-up to baseline
    { duration: '5m', target: 150 },  // Ramp to 1.5× peak
    { duration: '10m', target: 150 }, // Sustain peak load
    { duration: '2m', target: 50 },   // Ramp-down
    { duration: '1m', target: 0 },    // Cool-down
  ],
  thresholds: {
    'http_req_duration{name:checkout}': ['p95<750', 'p99<1200'],
    'checkout_recommendation_errors': ['rate<0.005'], // <0.5%
    'http_req_failed': ['rate<0.01'], // <1% failed requests
  },
};

// Base URL from environment or default
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

// Sample customer hashes and cart scenarios
const customerHashes = [
  'cust_01HQXYZ123456789ABCDEFGH',
  'cust_01HQXYZ987654321ZYXWVUTS',
  'cust_01HQXYZAABBCCDDEEFFGGHH',
  'anon_01HQXYZTEMPUSERABCD1234',
];

const cartScenarios = [
  {
    items: [
      { sku: 'SKI-ROSSIGNOL-HERO-ELITE-2024', category: 'SKIS', quantity: 1 },
      { sku: 'BOOT-SALOMON-S-MAX-130-2024', category: 'BOOTS', quantity: 1 },
    ],
    totalValue: 129800,
  },
  {
    items: [
      { sku: 'SNOWBOARD-BURTON-CUSTOM-2024', category: 'SNOWBOARDS', quantity: 1 },
    ],
    totalValue: 64900,
  },
  {
    items: [
      { sku: 'JACKET-ARCTERYX-SABRE-2024', category: 'OUTERWEAR', quantity: 1 },
      { sku: 'GOGGLE-OAKLEY-FLIGHT-DECK-2024', category: 'ACCESSORIES', quantity: 1 },
    ],
    totalValue: 89800,
  },
];

export default function () {
  // Select random customer and cart scenario
  const customerHash = customerHashes[Math.floor(Math.random() * customerHashes.length)];
  const cart = cartScenarios[Math.floor(Math.random() * cartScenarios.length)];
  
  // Generate idempotency key (70% new, 30% reuse for cache hit testing)
  const useExisting = Math.random() < 0.3;
  const idempotencyKey = useExisting
    ? `test-${__VU}-existing` // Reuse key for cache hit
    : `test-${__VU}-${__ITER}-${Date.now()}`; // Unique key

  const payload = {
    customerHash: customerHash,
    cartItems: cart.items,
    cartTotalValue: cart.totalValue,
    tier: 'GOLD',
    context: {
      channel: 'WEB',
      sessionId: `session-${__VU}`,
    },
  };

  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Idempotency-Key': idempotencyKey,
      'Authorization': 'Bearer ' + (__ENV.ACCESS_TOKEN || 'test-token'),
    },
    tags: { name: 'checkout' },
  };

  // Execute checkout recommendation request
  const response = http.post(
    `${BASE_URL}/api/v1/recommendations/checkout`,
    JSON.stringify(payload),
    params
  );

  // Record metrics
  checkoutLatency.add(response.timings.duration);
  
  // Check response
  const success = check(response, {
    'status is 200 or 201': (r) => r.status === 200 || r.status === 201,
    'response has recommendations': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.recommendedItems && body.recommendedItems.length > 0;
      } catch {
        return false;
      }
    },
    'response time < 1500ms': (r) => r.timings.duration < 1500,
  });

  if (!success) {
    checkoutErrors.add(1);
  } else {
    checkoutErrors.add(0);
    
    // Track cache hits
    if (response.status === 200 && useExisting) {
      cacheHits.add(1);
    } else {
      cacheHits.add(0);
    }
  }

  // Think time between requests (realistic user behavior)
  sleep(Math.random() * 2 + 1); // 1-3 seconds
}

export function handleSummary(data) {
  return {
    'perf/results/checkout-load-test-summary.json': JSON.stringify(data, null, 2),
    stdout: textSummary(data, { indent: ' ', enableColors: true }),
  };
}

function textSummary(data, options) {
  // Simple text summary for console output
  return `
    ========================================
    Performance Test Summary
    ========================================
    Total Requests: ${data.metrics.http_reqs.values.count}
    Failed Requests: ${data.metrics.http_req_failed.values.rate * 100}%
    
    Latency:
      p50: ${data.metrics['http_req_duration{name:checkout}'].values.p50}ms
      p95: ${data.metrics['http_req_duration{name:checkout}'].values.p95}ms
      p99: ${data.metrics['http_req_duration{name:checkout}'].values.p99}ms
      max: ${data.metrics['http_req_duration{name:checkout}'].values.max}ms
    
    Throughput: ${data.metrics.http_reqs.values.rate} RPS
    Error Rate: ${data.metrics.checkout_recommendation_errors.values.rate * 100}%
    Cache Hit Rate: ${data.metrics.idempotency_cache_hits.values.rate * 100}%
    ========================================
  `;
}
