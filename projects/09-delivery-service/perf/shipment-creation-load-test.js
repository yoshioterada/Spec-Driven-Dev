/**
 * Delivery Service - Shipment Creation Load Test
 * 
 * This k6 script validates shipment creation performance under 1.5× projected peak load.
 * 
 * Usage:
 *   k6 run --vus 150 --duration 10m shipment-creation-load-test.js
 * 
 * SLO Targets (from Phase 5 Plan):
 *   - Shipment create p95 < 1200ms
 *   - Label generation p95 < 1500ms
 *   - Error rate < 1%
 *   - Idempotency working correctly
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

// Custom metrics
const shipmentCreateLatency = new Trend('shipment_create_latency');
const labelGenerationLatency = new Trend('label_generation_latency');
const errorRate = new Rate('error_rate');
const idempotencyHitRate = new Rate('idempotency_hit_rate');
const successfulCreations = new Counter('successful_creations');

// Configuration
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8089';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || 'test-bearer-token';

// Load profile options - 1.5x peak capacity
export const options = {
  stages: [
    { duration: '2m', target: 50 },   // Warm up
    { duration: '3m', target: 100 },  // Ramp to normal peak
    { duration: '3m', target: 150 },  // Ramp to 1.5x peak
    { duration: '4m', target: 150 },  // Sustain at 1.5x peak
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    'http_req_duration{endpoint:create_shipment}': ['p(95)<1200'],
    'http_req_duration{endpoint:generate_label}': ['p(95)<1500'],
    'http_req_failed': ['rate<0.01'],  // < 1% error rate
    'shipment_create_latency': ['p(95)<1200', 'p(99)<1500'],
    'label_generation_latency': ['p(95)<1500', 'p(99)<2000'],
    'error_rate': ['rate<0.01'],
  },
};

/**
 * Generate a ULID-like ID for testing
 */
function generateULID() {
  const timestamp = Date.now().toString(36).toUpperCase();
  const random = Math.random().toString(36).substring(2, 15).toUpperCase();
  return `01${timestamp}${random}`.substring(0, 26);
}

/**
 * Generate test shipment request payload
 */
function generateShipmentRequest() {
  return {
    orderId: generateULID(),
    packages: [
      {
        sku: `SKU-${Math.floor(Math.random() * 10000)}`,
        quantity: Math.floor(Math.random() * 3) + 1,
        handlingNotes: 'Fragile - Handle with care'
      }
    ],
    fulfillmentChannel: Math.random() > 0.7 ? 'PICKUP' : 'SHIP_TO_HOME',
    promisedDelivery: new Date(Date.now() + 3 * 24 * 60 * 60 * 1000).toISOString(),
    metadata: {
      priority: Math.random() > 0.8 ? 'EXPRESS' : 'STANDARD',
      customerTier: Math.random() > 0.9 ? 'VIP' : 'REGULAR'
    }
  };
}

/**
 * Main test scenario - Shipment creation with optional label generation
 */
export default function () {
  const idempotencyKey = generateULID();
  
  // 80% create new shipments, 20% test idempotency
  if (Math.random() < 0.8) {
    testShipmentCreation(idempotencyKey);
  } else {
    testIdempotency(idempotencyKey);
  }
  
  sleep(Math.random() * 2 + 1); // 1-3 seconds think time
}

/**
 * Test shipment creation endpoint
 */
function testShipmentCreation(idempotencyKey) {
  const payload = JSON.stringify(generateShipmentRequest());
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
      'Idempotency-Key': idempotencyKey,
    },
    tags: { endpoint: 'create_shipment' },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/shipments`,
    payload,
    params
  );
  const duration = Date.now() - start;
  
  shipmentCreateLatency.add(duration);
  
  const success = check(response, {
    'shipment create status is 201': (r) => r.status === 201,
    'shipment create has id': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.id !== undefined;
      } catch {
        return false;
      }
    },
    'shipment create latency < 2000ms': (r) => r.timings.duration < 2000,
  });
  
  if (success) {
    successfulCreations.add(1);
    errorRate.add(0);
    
    // 60% of shipments get label generated immediately
    if (Math.random() < 0.6) {
      try {
        const responseBody = JSON.parse(response.body);
        testLabelGeneration(responseBody.id);
      } catch (e) {
        console.error('Failed to parse response for label generation:', e);
      }
    }
  } else {
    errorRate.add(1);
  }
}

/**
 * Test label generation endpoint
 */
function testLabelGeneration(shipmentId) {
  const payload = JSON.stringify({
    carrierPreference: 'FEDEX',
    insurance: Math.random() > 0.5,
    signatureOption: Math.random() > 0.7 ? 'REQUIRED' : 'NOT_REQUIRED'
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
    },
    tags: { endpoint: 'generate_label' },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/shipments/${shipmentId}/labels`,
    payload,
    params
  );
  const duration = Date.now() - start;
  
  labelGenerationLatency.add(duration);
  
  const success = check(response, {
    'label generation status is 202': (r) => r.status === 202,
    'label generation latency < 2500ms': (r) => r.timings.duration < 2500,
  });
  
  if (!success) {
    errorRate.add(1);
  }
}

/**
 * Test idempotency - retry same request with same key
 */
function testIdempotency(idempotencyKey) {
  const payload = JSON.stringify(generateShipmentRequest());
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
      'Idempotency-Key': idempotencyKey,
    },
    tags: { endpoint: 'create_shipment_idempotent' },
  };
  
  // First request
  const response1 = http.post(`${BASE_URL}/api/v1/shipments`, payload, params);
  
  if (response1.status === 201) {
    // Retry with same key - should return same result
    const response2 = http.post(`${BASE_URL}/api/v1/shipments`, payload, params);
    
    const idempotencyWorks = check(response2, {
      'idempotent retry returns same status': (r) => r.status === response1.status,
      'idempotent retry has same shipment id': (r) => {
        try {
          const body1 = JSON.parse(response1.body);
          const body2 = JSON.parse(r.body);
          return body1.id === body2.id;
        } catch {
          return false;
        }
      },
    });
    
    if (idempotencyWorks) {
      idempotencyHitRate.add(1);
    } else {
      idempotencyHitRate.add(0);
    }
  }
}

/**
 * Setup function
 */
export function setup() {
  console.log('='.repeat(60));
  console.log('Starting Delivery Service - Shipment Creation Load Test');
  console.log('='.repeat(60));
  console.log(`Target: ${BASE_URL}`);
  console.log('Load profile: Ramp to 150 VUs (1.5× peak) over 14 minutes');
  console.log('\nSLO Thresholds:');
  console.log('  - Shipment create p95 < 1200ms');
  console.log('  - Shipment create p99 < 1500ms');
  console.log('  - Label generation p95 < 1500ms');
  console.log('  - Error rate < 1%');
  console.log('='.repeat(60));
}

/**
 * Teardown function
 */
export function teardown(data) {
  console.log('='.repeat(60));
  console.log('Load test completed!');
  console.log('='.repeat(60));
}
