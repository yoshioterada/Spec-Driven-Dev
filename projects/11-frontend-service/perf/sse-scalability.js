import { check, sleep } from 'k6';
import http from 'k6/http';
import { Rate, Counter } from 'k6/metrics';

// Custom metrics
const connectionSuccess = new Rate('connection_success');
const messagesReceived = new Counter('messages_received');
const connectionErrors = new Counter('connection_errors');

// Test configuration: Validate 1000+ concurrent SSE connections
export const options = {
  stages: [
    { duration: '2m', target: 500 },   // Ramp to 500 connections
    { duration: '3m', target: 1000 },  // Ramp to 1000 connections
    { duration: '5m', target: 1500 },  // Peak at 1500 connections
    { duration: '2m', target: 500 },   // Ramp down
    { duration: '1m', target: 0 },     // Close all
  ],
  thresholds: {
    'connection_success': ['rate>0.95'],      // 95% connection success
    'connection_errors': ['count<50'],        // Max 50 connection errors
    'http_req_duration': ['p(95)<5000'],      // Connection time < 5s
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:3000';
const JWT_TOKEN = __ENV.JWT_TOKEN || 'dev-token';

export default function () {
  const url = `${BASE_URL}/api/v1/common/sse`;
  const params = {
    headers: {
      'Authorization': `Bearer ${JWT_TOKEN}`,
      'Accept': 'text/event-stream',
    },
    timeout: '60s',
  };

  const response = http.get(url, params);

  // Check if connection was successful
  const success = check(response, {
    'SSE connection status 200': (r) => r.status === 200,
    'content-type is text/event-stream': (r) => 
      r.headers['Content-Type'] && r.headers['Content-Type'].includes('text/event-stream'),
  });

  if (success) {
    connectionSuccess.add(1);
    // Count messages in response body
    const messages = (response.body.match(/data:/g) || []).length;
    messagesReceived.add(messages);
  } else {
    connectionErrors.add(1);
  }

  // Simulate user keeping connection open
  sleep(Math.random() * 10 + 5); // 5-15 seconds
}

export function handleSummary(data) {
  const successRate = data.metrics.connection_success.values.rate * 100;
  const totalErrors = data.metrics.connection_errors.values.count;
  const avgMessages = data.metrics.messages_received.values.count / data.metrics.vus_max.values.max;

  return {
    'stdout': `
SSE Scalability Test Summary
================================================================

Max Concurrent Connections: ${data.metrics.vus_max.values.max}
Connection Success Rate: ${successRate.toFixed(2)}% ${successRate > 95 ? '✓' : '✗'} SLO: >95%
Total Connection Errors: ${totalErrors} ${totalErrors < 50 ? '✓' : '✗'} SLO: <50
Average Messages per Connection: ${avgMessages.toFixed(1)}
Total Messages Received: ${data.metrics.messages_received.values.count}

Connection Time p95: ${data.metrics.http_req_duration.values['p(95)']}ms ${data.metrics.http_req_duration.values['p(95)'] < 5000 ? '✓' : '✗'} SLO: <5000ms

Status: ${successRate > 95 && totalErrors < 50 ? 'PASS ✓' : 'FAIL ✗'}
================================================================
    `,
    'perf/results/sse-scalability.json': JSON.stringify(data, null, 2),
  };
}
