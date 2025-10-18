/**
 * Delivery Service - Pickup Flow Load Test
 * 
 * This k6 script validates pickup reservation, check-in, and completion performance
 * under peak load conditions.
 * 
 * Usage:
 *   k6 run --vus 100 --duration 10m pickup-flow-load-test.js
 * 
 * SLO Targets:
 *   - Pickup reservation p95 < 800ms
 *   - Check-in p95 < 500ms
 *   - Completion p95 < 600ms
 *   - Error rate < 1%
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

// Custom metrics
const pickupReservationLatency = new Trend('pickup_reservation_latency');
const checkInLatency = new Trend('checkin_latency');
const completionLatency = new Trend('completion_latency');
const errorRate = new Rate('error_rate');
const successfulPickups = new Counter('successful_pickups');

// Configuration
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8089';
const AUTH_TOKEN = __ENV.AUTH_TOKEN || 'test-bearer-token';

// Load profile options
export const options = {
  stages: [
    { duration: '1m', target: 30 },   // Warm up
    { duration: '2m', target: 60 },   // Ramp to normal
    { duration: '2m', target: 100 },  // Ramp to peak
    { duration: '5m', target: 100 },  // Sustain at peak
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    'http_req_duration{endpoint:pickup_reservation}': ['p(95)<800'],
    'http_req_duration{endpoint:pickup_checkin}': ['p(95)<500'],
    'http_req_duration{endpoint:pickup_completion}': ['p(95)<600'],
    'http_req_failed': ['rate<0.01'],
    'pickup_reservation_latency': ['p(95)<800', 'p(99)<1000'],
    'checkin_latency': ['p(95)<500', 'p(99)<700'],
    'completion_latency': ['p(95)<600', 'p(99)<800'],
    'error_rate': ['rate<0.01'],
  },
};

/**
 * Generate a ULID-like ID
 */
function generateULID() {
  const timestamp = Date.now().toString(36).toUpperCase();
  const random = Math.random().toString(36).substring(2, 15).toUpperCase();
  return `01${timestamp}${random}`.substring(0, 26);
}

/**
 * Generate location ID (5 flagship stores)
 */
function generateLocationId() {
  const stores = ['STORE-TOKYO-01', 'STORE-OSAKA-01', 'STORE-SAPPORO-01', 
                  'STORE-NAGANO-01', 'STORE-NIIGATA-01'];
  return stores[Math.floor(Math.random() * stores.length)];
}

/**
 * Main test scenario - Full pickup flow
 */
export default function () {
  // 70% complete flow, 30% just check availability
  if (Math.random() < 0.7) {
    testCompletePickupFlow();
  } else {
    testPickupAvailability();
  }
  
  sleep(Math.random() * 3 + 1); // 1-4 seconds think time
}

/**
 * Test complete pickup flow: reserve -> check-in -> complete
 */
function testCompletePickupFlow() {
  const shipmentId = generateULID();
  const locationId = generateLocationId();
  
  // Step 1: Reserve pickup slot
  const reserved = testPickupReservation(shipmentId, locationId);
  
  if (!reserved) {
    return; // Stop if reservation failed
  }
  
  // Wait before check-in (simulating customer arrival)
  sleep(0.5);
  
  // Step 2: Check-in at location
  const checkedIn = testPickupCheckIn(shipmentId);
  
  if (!checkedIn) {
    return; // Stop if check-in failed
  }
  
  // Wait before completion (simulating locker access)
  sleep(0.3);
  
  // Step 3: Complete pickup
  testPickupCompletion(shipmentId);
}

/**
 * Test pickup reservation
 */
function testPickupReservation(shipmentId, locationId) {
  const desiredTime = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString(); // Tomorrow
  
  const payload = JSON.stringify({
    shipmentId: shipmentId,
    locationId: locationId,
    desiredWindow: {
      start: desiredTime,
      end: new Date(Date.now() + 25 * 60 * 60 * 1000).toISOString()
    },
    customerPhone: '+81-90-1234-5678',
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
    },
    tags: { endpoint: 'pickup_reservation' },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/pickups/${shipmentId}/reserve`,
    payload,
    params
  );
  const duration = Date.now() - start;
  
  pickupReservationLatency.add(duration);
  
  const success = check(response, {
    'reservation status is 200 or 201': (r) => r.status === 200 || r.status === 201,
    'reservation has window info': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.window !== undefined || body.pickupWindow !== undefined;
      } catch {
        return false;
      }
    },
    'reservation latency < 1200ms': (r) => r.timings.duration < 1200,
  });
  
  if (!success) {
    errorRate.add(1);
  }
  
  return success;
}

/**
 * Test pickup check-in
 */
function testPickupCheckIn(shipmentId) {
  const payload = JSON.stringify({
    pickupCode: `CODE-${Math.floor(Math.random() * 100000)}`,
    deviceInfo: 'LoadTest/1.0'
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
    },
    tags: { endpoint: 'pickup_checkin' },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/pickups/${shipmentId}/check-in`,
    payload,
    params
  );
  const duration = Date.now() - start;
  
  checkInLatency.add(duration);
  
  const success = check(response, {
    'check-in status is 200': (r) => r.status === 200,
    'check-in latency < 800ms': (r) => r.timings.duration < 800,
  });
  
  if (!success) {
    errorRate.add(1);
  }
  
  return success;
}

/**
 * Test pickup completion
 */
function testPickupCompletion(shipmentId) {
  const payload = JSON.stringify({
    proofType: 'QR_SCAN',
    evidenceUrl: `https://evidence.example.com/${shipmentId}.jpg`,
    attendantIdHash: `ATT-${Math.floor(Math.random() * 1000)}`
  });
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': `Bearer ${AUTH_TOKEN}`,
    },
    tags: { endpoint: 'pickup_completion' },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/pickups/${shipmentId}/complete`,
    payload,
    params
  );
  const duration = Date.now() - start;
  
  completionLatency.add(duration);
  
  const success = check(response, {
    'completion status is 200': (r) => r.status === 200,
    'completion latency < 900ms': (r) => r.timings.duration < 900,
  });
  
  if (success) {
    successfulPickups.add(1);
    errorRate.add(0);
  } else {
    errorRate.add(1);
  }
}

/**
 * Test pickup availability check
 */
function testPickupAvailability() {
  const locationId = generateLocationId();
  const date = new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString().split('T')[0];
  
  const params = {
    headers: {
      'Authorization': `Bearer ${AUTH_TOKEN}`,
    },
    tags: { endpoint: 'pickup_availability' },
  };
  
  const response = http.get(
    `${BASE_URL}/api/v1/pickup-locations/${locationId}/availability?date=${date}`,
    params
  );
  
  check(response, {
    'availability status is 200': (r) => r.status === 200,
    'availability has slots info': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.slots !== undefined || body.availableSlots !== undefined;
      } catch {
        return false;
      }
    },
  });
}

/**
 * Setup function
 */
export function setup() {
  console.log('='.repeat(60));
  console.log('Starting Delivery Service - Pickup Flow Load Test');
  console.log('='.repeat(60));
  console.log(`Target: ${BASE_URL}`);
  console.log('Load profile: Ramp to 100 VUs over 12 minutes');
  console.log('\nSLO Thresholds:');
  console.log('  - Pickup reservation p95 < 800ms');
  console.log('  - Check-in p95 < 500ms');
  console.log('  - Completion p95 < 600ms');
  console.log('  - Error rate < 1%');
  console.log('='.repeat(60));
}

/**
 * Teardown function
 */
export function teardown(data) {
  console.log('='.repeat(60));
  console.log('Pickup flow load test completed!');
  console.log('='.repeat(60));
}
