import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';

export const options = {
  vus: 1,
  iterations: 1,
  thresholds: {
    http_req_duration: ['p(95)<300'],
    checks: ['rate>0.99'],
    create_session_duration: ['p(95)<300'],
    refresh_session_duration: ['p(95)<300']
  }
};

const baseUrl = __ENV.AUTH_BASE_URL || 'http://localhost:8080';
const clientId = __ENV.CLIENT_ID || '00000000-0000-0000-0000-000000000000';
const authCode = __ENV.AUTH_CODE;
const codeVerifier = __ENV.CODE_VERIFIER;
const redirectUri = __ENV.REDIRECT_URI || 'https://app.localhost/callback';
const scopes = __ENV.SCOPES || 'openid profile offline_access';
const userId = __ENV.USER_ID || '00000000000000000000000000';
const deviceFingerprint = __ENV.DEVICE_FINGERPRINT || 'k6-smoke-device';

if (!authCode || !codeVerifier) {
  throw new Error('AUTH_CODE and CODE_VERIFIER environment variables are required.');
}

const createDuration = new Trend('create_session_duration');
const refreshDuration = new Trend('refresh_session_duration');

function idempotencyKey() {
  return `k6-${Math.random().toString(36).substring(2, 12)}`;
}

export default function () {
  const createRes = http.post(
    `${baseUrl}/api/v1/auth/sessions`,
    JSON.stringify({
      clientId,
      code: authCode,
      codeVerifier,
      redirectUri,
      scopes
    }),
    {
      headers: {
        'Content-Type': 'application/json',
        'Idempotency-Key': idempotencyKey(),
        'X-Device-Fingerprint': deviceFingerprint
      }
    }
  );
  createDuration.add(createRes.timings.duration);
  check(createRes, {
    'create session -> 201': (res) => res.status === 201
  });

  const createPayload = tryParse(createRes.body, 'create session');
  const accessToken = createPayload.accessToken;
  const refreshToken = createPayload.refreshToken;

  check({ accessToken, refreshToken }, {
    'tokens issued': (tokens) => Boolean(tokens.accessToken) && Boolean(tokens.refreshToken)
  });

  const refreshRes = http.post(
    `${baseUrl}/api/v1/auth/sessions/refresh`,
    JSON.stringify({ refreshToken }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${accessToken}`
      }
    }
  );
  refreshDuration.add(refreshRes.timings.duration);
  check(refreshRes, {
    'refresh session -> 200': (res) => res.status === 200
  });

  const refreshPayload = tryParse(refreshRes.body, 'refresh session');
  const rotatedAccessToken = refreshPayload.accessToken || accessToken;

  const listRes = http.get(`${baseUrl}/api/v1/auth/sessions/self`, {
    headers: {
      Authorization: `Bearer ${rotatedAccessToken}`,
      'X-Authenticated-User': userId
    }
  });
  check(listRes, {
    'list sessions -> 200': (res) => res.status === 200
  });
  const listPayload = tryParse(listRes.body, 'list sessions');
  const sessionId = listPayload.sessions && listPayload.sessions.length > 0 ? listPayload.sessions[0].sessionId : null;

  check({ sessionId }, {
    'session id captured': (ctx) => !!ctx.sessionId
  });

  const revokeRes = http.del(`${baseUrl}/api/v1/auth/sessions/${sessionId}`, null, {
    headers: {
      Authorization: `Bearer ${rotatedAccessToken}`,
      'X-Authenticated-User': userId
    }
  });
  check(revokeRes, {
    'revoke session -> 204': (res) => res.status === 204
  });

  const introspectRes = http.post(
    `${baseUrl}/api/v1/auth/sessions/introspect`,
    JSON.stringify({ token: rotatedAccessToken }),
    {
      headers: {
        'Content-Type': 'application/json',
        Authorization: `Bearer ${rotatedAccessToken}`
      }
    }
  );
  check(introspectRes, {
    'introspect -> 200': (res) => res.status === 200
  });

  sleep(1);
}

function tryParse(body, context) {
  if (!body) {
    throw new Error(`Empty response during ${context} flow.`);
  }
  try {
    return JSON.parse(body);
  } catch (err) {
    throw new Error(`Failed to parse JSON during ${context}: ${err}`);
  }
}
