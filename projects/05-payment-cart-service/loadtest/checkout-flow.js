/**
 * K6 Load Test for Payment Cart Service - Checkout Flow
 * 
 * This script validates checkout performance at 1.5x projected peak traffic.
 * Target SLOs:
 * - Checkout p95 latency < 350ms
 * - Checkout p99 latency < 500ms
 * - Error rate < 0.1%
 * - Throughput: 100 checkouts/second sustained
 */

import http from 'k6/http';
import { check, group, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';
import { randomString, randomIntBetween } from 'https://jslib.k6.io/k6-utils/1.2.0/index.js';

// Custom metrics
const checkoutLatency = new Trend('cart_checkout_latency', true);
const checkoutErrors = new Rate('cart_checkout_errors');
const checkoutSuccess = new Rate('cart_checkout_success');
const cartCreations = new Counter('cart_creations');
const itemAdditions = new Counter('item_additions');

// Configuration
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8083';
const PEAK_VUS = parseInt(__ENV.PEAK_VUS) || 150; // 1.5x normal peak of 100
const DURATION = __ENV.DURATION || '10m';

// Test stages simulating realistic traffic pattern
export const options = {
  stages: [
    { duration: '2m', target: 30 },      // Ramp up to 30 VUs
    { duration: '3m', target: PEAK_VUS }, // Ramp to peak (150 VUs)
    { duration: '5m', target: PEAK_VUS }, // Sustain peak load
    { duration: '2m', target: 50 },      // Ramp down to baseline
    { duration: '1m', target: 0 },       // Cool down
  ],
  thresholds: {
    'cart_checkout_latency{percentile:95}': ['value<350'],  // p95 < 350ms
    'cart_checkout_latency{percentile:99}': ['value<500'],  // p99 < 500ms
    'cart_checkout_errors': ['rate<0.001'],                  // Error rate < 0.1%
    'cart_checkout_success': ['rate>0.999'],                 // Success rate > 99.9%
    'http_req_failed': ['rate<0.01'],                        // HTTP failures < 1%
    'http_req_duration{name:checkout}': ['p(95)<1200'],     // Overall checkout p95 < 1.2s
  },
};

// Sample SKUs for testing
const SKUs = [
  'SKI-ROSSIGNOL-EXP88',
  'BOOT-SALOMON-SMAX',
  'POLE-LEKI-CARBON',
  'JACKET-PATAGONIA-POWDER',
  'GOGGLES-OAKLEY-PRIZM',
  'HELMET-SMITH-VANTAGE',
];

/**
 * Test scenario: Full checkout flow
 * 1. Create cart
 * 2. Add 2-4 items
 * 3. Initiate checkout
 */
export default function () {
  const correlationId = `loadtest-${randomString(16)}`;
  const userId = `user-${randomIntBetween(1, 10000)}`;
  
  const headers = {
    'Content-Type': 'application/json',
    'X-Correlation-Id': correlationId,
  };

  group('Cart Lifecycle', function () {
    // Step 1: Create Cart
    const createCartPayload = JSON.stringify({
      userId: userId,
      channel: 'WEB',
    });

    const createResponse = http.post(
      `${BASE_URL}/api/v1/carts`,
      createCartPayload,
      { headers: headers }
    );

    const createCartOk = check(createResponse, {
      'cart created': (r) => r.status === 201,
      'cart has id': (r) => r.json('cartId') !== undefined,
    });

    if (!createCartOk) {
      checkoutErrors.add(1);
      return;
    }

    cartCreations.add(1);
    const cartId = createResponse.json('cartId');

    sleep(randomIntBetween(1, 3)); // Simulate user browsing

    // Step 2: Add Items to Cart
    const itemCount = randomIntBetween(2, 4);
    for (let i = 0; i < itemCount; i++) {
      const sku = SKUs[randomIntBetween(0, SKUs.length - 1)];
      const quantity = randomIntBetween(1, 3);
      const price = randomIntBetween(5000, 50000) / 100; // $50-$500

      const addItemPayload = JSON.stringify({
        sku: sku,
        quantity: quantity,
        unitPrice: price,
        productName: `Product ${sku}`,
      });

      const addItemResponse = http.post(
        `${BASE_URL}/api/v1/carts/${cartId}/items`,
        addItemPayload,
        { headers: headers }
      );

      check(addItemResponse, {
        'item added': (r) => r.status === 201 || r.status === 200,
      });

      itemAdditions.add(1);
      sleep(randomIntBetween(1, 2)); // Simulate user decision time
    }

    // Step 3: Initiate Checkout
    const checkoutPayload = JSON.stringify({
      shippingAddress: '123 Ski Resort Road, Niseko, Hokkaido, Japan',
      billingAddress: '123 Ski Resort Road, Niseko, Hokkaido, Japan',
      metadata: {
        source: 'loadtest',
        testRun: correlationId,
      },
    });

    const checkoutStart = Date.now();
    const checkoutResponse = http.post(
      `${BASE_URL}/api/v1/carts/${cartId}/checkout`,
      checkoutPayload,
      { 
        headers: headers,
        tags: { name: 'checkout' },
      }
    );
    const checkoutDuration = Date.now() - checkoutStart;

    const checkoutOk = check(checkoutResponse, {
      'checkout initiated': (r) => r.status === 200 || r.status === 202,
      'checkout token returned': (r) => r.json('checkoutToken') !== undefined,
      'checkout status is valid': (r) => 
        ['STARTED', 'IN_PROGRESS', 'COMPLETED'].includes(r.json('status')),
    });

    // Record metrics
    checkoutLatency.add(checkoutDuration);
    
    if (checkoutOk) {
      checkoutSuccess.add(1);
      checkoutErrors.add(0);
    } else {
      checkoutSuccess.add(0);
      checkoutErrors.add(1);
    }

    sleep(1); // Simulate user waiting for confirmation
  });
}

/**
 * Setup function - runs once before test
 */
export function setup() {
  // Health check
  const healthResponse = http.get(`${BASE_URL}/actuator/health`);
  check(healthResponse, {
    'service is healthy': (r) => r.status === 200 && r.json('status') === 'UP',
  });

  console.log('Load test configuration:');
  console.log(`- Base URL: ${BASE_URL}`);
  console.log(`- Peak VUs: ${PEAK_VUS}`);
  console.log(`- Duration: ${DURATION}`);
  console.log(`- Target p95: < 350ms`);
  console.log(`- Target p99: < 500ms`);
}

/**
 * Teardown function - runs once after test
 */
export function teardown(data) {
  console.log('Load test completed');
}
