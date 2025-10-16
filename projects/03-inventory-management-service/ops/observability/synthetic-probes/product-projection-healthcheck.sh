#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
product-projection-healthcheck.sh - Synthetic probe for Inventory product projection API.

Required environment variables:
  INVENTORY_BASE_URL    Base URL of the Inventory Management Service (e.g. https://inventory.stg.skishop.com)
  INVENTORY_SKU         Known SKU expected to be present in the projection store

Optional environment variables:
  INVENTORY_BEARER_TOKEN   OAuth2 bearer token with read scope (if the API is protected)
  INVENTORY_TIMEOUT        Total request timeout in seconds (default: 2)
  INVENTORY_MAX_SYNC_LAG   Maximum allowed sync lag in seconds (requires jq; default: not enforced)
EOF
}

if [[ "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

BASE_URL=${INVENTORY_BASE_URL:-}
SKU=${INVENTORY_SKU:-}
TOKEN=${INVENTORY_BEARER_TOKEN:-}
TIMEOUT=${INVENTORY_TIMEOUT:-2}
MAX_LAG=${INVENTORY_MAX_SYNC_LAG:-}

if [[ -z "$BASE_URL" || -z "$SKU" ]]; then
  echo "[probe] Missing required environment variables" >&2
  usage
  exit 2
fi

HEADERS=()
if [[ -n "$TOKEN" ]]; then
  HEADERS+=("-H" "Authorization: Bearer ${TOKEN}")
fi

TMP_BODY=$(mktemp)
trap 'rm -f "$TMP_BODY"' EXIT

read -r STATUS LATENCY < <(
  curl --silent --show-error --fail \
    --location "${BASE_URL}/api/v1/inventory/stock-items/${SKU}" \
    --header "Accept: application/json" \
    "${HEADERS[@]}" \
    --max-time "${TIMEOUT}" \
    --write-out "%{http_code} %{time_total}" \
    --output "$TMP_BODY"
)

if [[ "$STATUS" != "200" ]]; then
  echo "[probe] Unexpected HTTP status: ${STATUS}" >&2
  cat "$TMP_BODY" >&2 || true
  exit 3
fi

grep -q '"sku"' "$TMP_BODY" || {
  echo "[probe] SKU field missing in response" >&2
  exit 4
}

grep -q "\"sku\":\"${SKU}\"" "$TMP_BODY" || {
  echo "[probe] Response does not contain expected SKU ${SKU}" >&2
  exit 5
}

if [[ -n "$MAX_LAG" ]]; then
  if ! command -v jq >/dev/null 2>&1; then
    echo "[probe] jq is required to validate sync lag" >&2
    exit 6
  fi
  LAST_SYNCED=$(jq -r '.projection.lastSyncedAt // .lastSyncedAt // empty' "$TMP_BODY")
  if [[ -z "$LAST_SYNCED" ]]; then
    echo "[probe] Unable to determine lastSyncedAt field from response" >&2
    exit 7
  fi
  LAST_SYNC_EPOCH=$(date -u -d "$LAST_SYNCED" +%s 2>/dev/null || true)
  NOW_EPOCH=$(date -u +%s)
  if [[ -z "$LAST_SYNC_EPOCH" ]]; then
    echo "[probe] Failed to parse lastSyncedAt timestamp" >&2
    exit 8
  fi
  LAG=$(( NOW_EPOCH - LAST_SYNC_EPOCH ))
  if (( LAG > MAX_LAG )); then
    echo "[probe] Sync lag ${LAG}s exceeds threshold ${MAX_LAG}s" >&2
    exit 9
  fi
fi

echo "[probe] OK status=${STATUS} latency=${LATENCY}s"
