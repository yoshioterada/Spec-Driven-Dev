import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

// Custom metrics
const caseCreationErrors = new Rate('case_creation_errors');
const caseCreationDuration = new Trend('case_creation_duration');

// Test configuration
export const options = {
  stages: [
    { duration: '2m', target: 50 },   // Ramp up to 50 users
    { duration: '5m', target: 50 },   // Stay at 50 users
    { duration: '2m', target: 100 },  // Ramp up to 100 users (1.5x peak)
    { duration: '5m', target: 100 },  // Stay at 100 users
    { duration: '2m', target: 0 },    // Ramp down
  ],
  thresholds: {
    'http_req_duration': ['p(95)<1200'],  // 95% of requests should be below 1200ms
    'http_req_failed': ['rate<0.01'],      // Error rate should be below 1%
    'case_creation_errors': ['rate<0.02'], // Case creation errors below 2%
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8090';

// Test data generators
function generateUserHash() {
  return `user-${Math.random().toString(36).substring(7)}`;
}

function getRandomSeverity() {
  const severities = ['CRITICAL', 'HIGH', 'MEDIUM', 'LOW'];
  return severities[Math.floor(Math.random() * severities.length)];
}

function getRandomCategory() {
  const categories = [
    'delivery-exception',
    'product-defect',
    'payment-issue',
    'inquiry',
    'order-cancellation'
  ];
  return categories[Math.floor(Math.random() * categories.length)];
}

export default function () {
  // Test 1: Create a support case
  const createPayload = JSON.stringify({
    userHash: generateUserHash(),
    category: getRandomCategory(),
    severity: getRandomSeverity(),
    summary: `Performance test case ${Date.now()}`,
    description: 'This is a performance test case to measure system throughput and response times.'
  });

  const createParams = {
    headers: {
      'Content-Type': 'application/json',
    },
  };

  const createResponse = http.post(
    `${BASE_URL}/api/v1/support/cases`,
    createPayload,
    createParams
  );

  const createSuccess = check(createResponse, {
    'case created': (r) => r.status === 201,
    'has case ID': (r) => JSON.parse(r.body).caseId !== undefined,
  });

  caseCreationErrors.add(!createSuccess);
  caseCreationDuration.add(createResponse.timings.duration);

  if (createSuccess) {
    const caseId = JSON.parse(createResponse.body).caseId;

    // Test 2: Retrieve the case (20% of the time)
    if (Math.random() < 0.2) {
      const getResponse = http.get(`${BASE_URL}/api/v1/support/cases/${caseId}`);
      
      check(getResponse, {
        'case retrieved': (r) => r.status === 200,
      });
    }

    // Test 3: Add a note (30% of the time)
    if (Math.random() < 0.3) {
      const notePayload = JSON.stringify({
        authorHash: 'agent-perf-test',
        visibility: 'INTERNAL',
        content: 'Performance test note added'
      });

      const noteResponse = http.post(
        `${BASE_URL}/api/v1/support/cases/${caseId}/notes`,
        notePayload,
        createParams
      );

      check(noteResponse, {
        'note added': (r) => r.status === 201,
      });
    }

    // Test 4: AI classification (10% of the time, if AI is enabled)
    if (Math.random() < 0.1) {
      const aiResponse = http.get(`${BASE_URL}/api/v1/support/cases/${caseId}/ai:classify`);
      
      check(aiResponse, {
        'AI classification completed': (r) => r.status === 200,
      });
    }
  }

  sleep(1); // Think time between iterations
}

export function handleSummary(data) {
  return {
    'performance-test-results.json': JSON.stringify(data, null, 2),
    stdout: textSummary(data, { indent: ' ', enableColors: true }),
  };
}

function textSummary(data, opts) {
  const { indent = '', enableColors = false } = opts || {};
  let output = '\n';
  
  output += `${indent}checks.........................: ${data.metrics.checks.values.passes}/${data.metrics.checks.values.passes + data.metrics.checks.values.fails}\n`;
  output += `${indent}http_req_duration..............: avg=${data.metrics.http_req_duration.values.avg.toFixed(2)}ms p(95)=${data.metrics.http_req_duration.values['p(95)'].toFixed(2)}ms\n`;
  output += `${indent}http_req_failed................: ${(data.metrics.http_req_failed.values.rate * 100).toFixed(2)}%\n`;
  output += `${indent}case_creation_errors...........: ${(data.metrics.case_creation_errors.values.rate * 100).toFixed(2)}%\n`;
  output += `${indent}case_creation_duration.........: avg=${data.metrics.case_creation_duration.values.avg.toFixed(2)}ms p(95)=${data.metrics.case_creation_duration.values['p(95)'].toFixed(2)}ms\n`;
  
  return output;
}
