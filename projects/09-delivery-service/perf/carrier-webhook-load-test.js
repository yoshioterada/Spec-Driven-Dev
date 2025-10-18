/**
 * Delivery Service - Carrier Webhook Ingestion Load Test
 * 
 * This k6 script validates carrier webhook processing performance
 * under high-volume tracking update scenarios.
 * 
 * Usage:
 *   k6 run --vus 80 --duration 10m carrier-webhook-load-test.js
 * 
 * SLO Targets:
 *   - Webhook processing p95 < 500ms
 *   - Error rate < 0.5%
 *   - No dropped webhooks
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend, Counter } from 'k6/metrics';

// Custom metrics
const webhookProcessingLatency = new Trend('webhook_processing_latency');
const errorRate = new Rate('error_rate');
const processedWebhooks = new Counter('processed_webhooks');

// Configuration
const BASE_URL = __ENV.BASE_URL || 'http://localhost:8089';

// Load profile options
export const options = {
  stages: [
    { duration: '1m', target: 20 },   // Warm up
    { duration: '2m', target: 50 },   // Ramp up
    { duration: '2m', target: 80 },   // Peak
    { duration: '5m', target: 80 },   // Sustain
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    'http_req_duration{endpoint:carrier_webhook}': ['p(95)<500'],
    'http_req_failed': ['rate<0.005'],  // < 0.5% error rate
    'webhook_processing_latency': ['p(95)<500', 'p(99)<800'],
    'error_rate': ['rate<0.005'],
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
 * Generate tracking number
 */
function generateTrackingNumber(carrier) {
  const prefix = {
    'FEDEX': 'FX',
    'UPS': 'UP',
    'DHL': 'DH',
    'YAMATO': 'YT',
    'SAGAWA': 'SG'
  };
  return `${prefix[carrier] || 'XX'}${Math.floor(Math.random() * 1000000000000)}`;
}

/**
 * Generate carrier webhook payload
 */
function generateWebhookPayload(carrier) {
  const trackingNumber = generateTrackingNumber(carrier);
  const shipmentId = generateULID();
  
  const statuses = {
    'FEDEX': ['PICKED_UP', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED'],
    'UPS': ['PICKUP', 'IN TRANSIT', 'OUT FOR DELIVERY', 'DELIVERED'],
    'YAMATO': ['荷物受付', '発送', '配達中', '配達完了'],
    'SAGAWA': ['集荷完了', '輸送中', '配達中', '配達完了'],
  };
  
  const carrierStatuses = statuses[carrier] || statuses['FEDEX'];
  const status = carrierStatuses[Math.floor(Math.random() * carrierStatuses.length)];
  
  return {
    carrier: carrier,
    trackingNumber: trackingNumber,
    shipmentId: shipmentId,
    status: status,
    timestamp: new Date().toISOString(),
    location: {
      city: 'Tokyo',
      postalCode: '100-0001'
    },
    metadata: {
      estimatedDelivery: new Date(Date.now() + 24 * 60 * 60 * 1000).toISOString(),
      scanType: 'AUTO'
    }
  };
}

/**
 * Generate HMAC signature (simplified for load testing)
 */
function generateSignature(payload, carrier) {
  // In real scenario, this would use actual HMAC-SHA256
  // For load testing, we use a simplified approach
  const secret = 'test-webhook-secret';
  const data = JSON.stringify(payload);
  return `sha256=${Math.random().toString(36).substring(2, 15)}`;
}

/**
 * Main test scenario - Send carrier webhook
 */
export default function () {
  const carriers = ['FEDEX', 'UPS', 'DHL', 'YAMATO', 'SAGAWA'];
  const carrier = carriers[Math.floor(Math.random() * carriers.length)];
  
  testCarrierWebhook(carrier);
  
  sleep(Math.random() * 0.5 + 0.1); // 0.1-0.6 seconds (webhooks arrive frequently)
}

/**
 * Test carrier webhook endpoint
 */
function testCarrierWebhook(carrier) {
  const payload = generateWebhookPayload(carrier);
  const signature = generateSignature(payload, carrier);
  
  const params = {
    headers: {
      'Content-Type': 'application/json',
      'X-Carrier-Signature': signature,
      'X-Carrier-Name': carrier,
      'X-Webhook-Id': generateULID(),
    },
    tags: { 
      endpoint: 'carrier_webhook',
      carrier: carrier
    },
  };
  
  const start = Date.now();
  const response = http.post(
    `${BASE_URL}/api/v1/webhooks/carrier/${carrier.toLowerCase()}`,
    JSON.stringify(payload),
    params
  );
  const duration = Date.now() - start;
  
  webhookProcessingLatency.add(duration);
  
  const success = check(response, {
    'webhook status is 200 or 202': (r) => r.status === 200 || r.status === 202,
    'webhook processing latency < 800ms': (r) => r.timings.duration < 800,
    'webhook returns acknowledgment': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.received === true || body.status === 'accepted';
      } catch {
        // If no body or parsing fails, check status code
        return r.status === 202;
      }
    },
  });
  
  if (success) {
    processedWebhooks.add(1);
    errorRate.add(0);
  } else {
    errorRate.add(1);
  }
}

/**
 * Setup function
 */
export function setup() {
  console.log('='.repeat(60));
  console.log('Starting Delivery Service - Carrier Webhook Load Test');
  console.log('='.repeat(60));
  console.log(`Target: ${BASE_URL}`);
  console.log('Load profile: Ramp to 80 VUs over 12 minutes');
  console.log('\nTesting carriers:');
  console.log('  - FedEx');
  console.log('  - UPS');
  console.log('  - DHL');
  console.log('  - Yamato Transport');
  console.log('  - Sagawa Express');
  console.log('\nSLO Thresholds:');
  console.log('  - Webhook processing p95 < 500ms');
  console.log('  - Error rate < 0.5%');
  console.log('='.repeat(60));
}

/**
 * Teardown function
 */
export function teardown(data) {
  console.log('='.repeat(60));
  console.log('Carrier webhook load test completed!');
  console.log('='.repeat(60));
}
