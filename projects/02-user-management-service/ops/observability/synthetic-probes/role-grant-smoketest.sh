#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
role-grant-smoketest.sh - Exercises the role grant/revoke API surface.

Required environment variables:
  USER_MGMT_BASE_URL        Base URL of the service
  USER_MGMT_BEARER_TOKEN    OAuth2 bearer token with role.admin scope
  USER_MGMT_PROFILE_ID      Target profile ULID in the staging synthetic account set

Optional environment variables:
  USER_MGMT_ROLE            Role to grant/revoke (default: support)
  USER_MGMT_TIMEOUT         Total request timeout in seconds (default: 3)
EOF
}

if [[ "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

BASE_URL=${USER_MGMT_BASE_URL:-}
TOKEN=${USER_MGMT_BEARER_TOKEN:-}
PROFILE_ID=${USER_MGMT_PROFILE_ID:-}
ROLE=${USER_MGMT_ROLE:-support}
TIMEOUT=${USER_MGMT_TIMEOUT:-3}

if [[ -z "$BASE_URL" || -z "$TOKEN" || -z "$PROFILE_ID" ]]; then
  echo "[probe] Missing required environment variables" >&2
  usage
  exit 2
fi

IDEMP_KEY="synthetic-$(date -u +%Y%m%dT%H%M%SZ)-$RANDOM"
REQUEST_BODY=$(cat <<JSON
{
  "role": "${ROLE}",
  "requestedBy": "synthetic-probe",
  "comment": "automated smoke probe"
}
JSON
)

GRANT_STATUS=$(curl --silent --show-error --fail \
  --location "${BASE_URL}/api/v1/users/${PROFILE_ID}/roles" \
  --header "Authorization: Bearer ${TOKEN}" \
  --header "Content-Type: application/json" \
  --header "Idempotency-Key: ${IDEMP_KEY}" \
  --max-time "${TIMEOUT}" \
  --output /dev/null \
  --write-out "%{http_code}")

if [[ "$GRANT_STATUS" != "201" && "$GRANT_STATUS" != "202" ]]; then
  echo "[probe] Role grant failed with status ${GRANT_STATUS}" >&2
  exit 3
fi

REVOKE_STATUS=$(curl --silent --show-error --fail \
  --location --request DELETE "${BASE_URL}/api/v1/users/${PROFILE_ID}/roles/${ROLE}" \
  --header "Authorization: Bearer ${TOKEN}" \
  --max-time "${TIMEOUT}" \
  --output /dev/null \
  --write-out "%{http_code}")

if [[ "$REVOKE_STATUS" != "204" ]]; then
  echo "[probe] Role revoke failed with status ${REVOKE_STATUS}" >&2
  exit 4
fi

echo "[probe] OK role=${ROLE} grant_status=${GRANT_STATUS} revoke_status=${REVOKE_STATUS}"
