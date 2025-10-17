/**
 * k6 Load Test for AI Advise Service - Feedback API
 * 
 * This script validates feedback ingestion performance:
 * - Target: 30 RPS sustained for 5 minutes
 * - SLO: p95 latency < 200ms
 * - Error rate < 1%
 * 
 * Run: k6 run feedback-load-test.js
 */

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Rate, Trend } from 'k6/metrics';

const feedbackLatency = new Trend('feedback_submission_latency');
const feedbackErrors = new Rate('feedback_submission_errors');

export const options = {
  stages: [
    { duration: '1m', target: 10 },
    { duration: '5m', target: 30 },
    { duration: '1m', target: 0 },
  ],
  thresholds: {
    'http_req_duration{name:feedback}': ['p95<200', 'p99<500'],
    'feedback_submission_errors': ['rate<0.01'],
  },
};

const BASE_URL = __ENV.BASE_URL || 'http://localhost:8080';

const sentiments = ['POSITIVE', 'NEUTRAL', 'NEGATIVE', 'VERY_NEGATIVE'];
const comments = [
  'Great recommendations!',
  'These items matched my needs perfectly',
  'Not relevant to what I was looking for',
  'Completely wrong suggestions',
  null, // No comment
];

export default function () {
  const recommendationId = `rec_01HQXYZ${Math.floor(Math.random() * 1000000)}`;
  const sentiment = sentiments[Math.floor(Math.random() * sentiments.length)];
  const comment = comments[Math.floor(Math.random() * comments.length)];

  const payload = {
    recommendationId: recommendationId,
    sentiment: sentiment,
    comments: comment,
    submittedVia: 'AUTOMATED_TEST',
  };

  const params = {
    headers: {
      'Content-Type': 'application/json',
      'Authorization': 'Bearer ' + (__ENV.ACCESS_TOKEN || 'test-token'),
    },
    tags: { name: 'feedback' },
  };

  const response = http.post(
    `${BASE_URL}/api/v1/recommendations/feedback`,
    JSON.stringify(payload),
    params
  );

  feedbackLatency.add(response.timings.duration);

  const success = check(response, {
    'status is 201': (r) => r.status === 201,
    'response has acknowledgement': (r) => {
      try {
        const body = JSON.parse(r.body);
        return body.status === 'RECEIVED';
      } catch {
        return false;
      }
    },
    'response time < 300ms': (r) => r.timings.duration < 300,
  });

  feedbackErrors.add(!success ? 1 : 0);

  sleep(Math.random() + 0.5); // 0.5-1.5 seconds
}
