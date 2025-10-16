#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
profile-healthcheck.sh - Synthetic probe for User Management profile lookup.

Required environment variables:
  USER_MGMT_BASE_URL       Base URL of the service (e.g. https://user-management.stg.skishop.com)
  USER_MGMT_BEARER_TOKEN   OAuth2 bearer token with profile.read scope
  USER_MGMT_PROFILE_ID     Known profile ULID used for health verification

Optional environment variables:
  USER_MGMT_TIMEOUT        Total request timeout in seconds (default: 2)
  USER_MGMT_EXPECTED_ETAG  Expected weak ETag value; validates cache freshness when set
EOF
}

if [[ "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

BASE_URL=${USER_MGMT_BASE_URL:-}
TOKEN=${USER_MGMT_BEARER_TOKEN:-}
PROFILE_ID=${USER_MGMT_PROFILE_ID:-}
TIMEOUT=${USER_MGMT_TIMEOUT:-2}
EXPECT_ETAG=${USER_MGMT_EXPECTED_ETAG:-}

if [[ -z "$BASE_URL" || -z "$TOKEN" || -z "$PROFILE_ID" ]]; then
  echo "[probe] Missing required environment variables" >&2
  usage
  exit 2
fi

TMP_RESPONSE=$(mktemp)
trap 'rm -f "$TMP_RESPONSE"' EXIT

read -r STATUS LATENCY < <(
  curl --silent --show-error --fail \
    --location "${BASE_URL}/api/v1/users/${PROFILE_ID}" \
    --header "Authorization: Bearer ${TOKEN}" \
    --header "Accept: application/json" \
    --max-time "${TIMEOUT}" \
    --write-out "%{http_code} %{time_total}" \
    --output "$TMP_RESPONSE"
)

if [[ "$STATUS" != "200" ]]; then
  echo "[probe] Unexpected HTTP status: ${STATUS}" >&2
  cat "$TMP_RESPONSE" >&2 || true
  exit 3
fi

if (( $(awk "BEGIN {print (${LATENCY} > 1.2)}") )); then
  echo "[probe] Latency threshold breached: ${LATENCY}s" >&2
  exit 4
fi

if [[ -n "$EXPECT_ETAG" ]]; then
  ETAG=$(grep -Fi 'ETag:' <(curl -sS -I \
    --header "Authorization: Bearer ${TOKEN}" \
    --header "Accept: application/json" \
    --max-time "${TIMEOUT}" \
    "${BASE_URL}/api/v1/users/${PROFILE_ID}" ) | awk '{print $2}' | tr -d '\r')
  if [[ "$ETAG" != "$EXPECT_ETAG" ]]; then
    echo "[probe] ETag mismatch: expected ${EXPECT_ETAG}, actual ${ETAG}" >&2
    exit 5
  fi
fi

echo "[probe] OK status=${STATUS} latency=${LATENCY}s"
