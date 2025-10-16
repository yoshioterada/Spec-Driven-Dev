#!/usr/bin/env bash
set -euo pipefail

usage() {
  cat <<'EOF'
product-sync-metric-lag.sh - Synthetic probe reading the projection lag metric from Prometheus.

Required environment variables:
  PROMETHEUS_BASE_URL   Base URL of the Prometheus API (e.g. https://prometheus.stg.skishop.com)
  MAX_ALLOWED_LAG       Maximum allowed average lag (seconds) across the lookback window

Optional environment variables:
  PROMETHEUS_BEARER_TOKEN  Bearer token if Prometheus requires authentication
  PROM_QUERY               PromQL expression to evaluate (default: avg_over_time(inventory_product_projection_lag_seconds[5m]))
  PROM_TIMEOUT             Request timeout in seconds (default: 5)
EOF
}

if [[ "${1:-}" == "--help" ]]; then
  usage
  exit 0
fi

PROM_URL=${PROMETHEUS_BASE_URL:-}
MAX_LAG=${MAX_ALLOWED_LAG:-}
TOKEN=${PROMETHEUS_BEARER_TOKEN:-}
PROM_QUERY=${PROM_QUERY:-avg_over_time(inventory_product_projection_lag_seconds[5m])}
TIMEOUT=${PROM_TIMEOUT:-5}

if [[ -z "$PROM_URL" || -z "$MAX_LAG" ]]; then
  echo "[probe] Missing required environment variables" >&2
  usage
  exit 2
fi

if ! command -v jq >/dev/null 2>&1; then
  echo "[probe] jq is required to parse Prometheus responses" >&2
  exit 3
fi

AUTH_HEADER=()
if [[ -n "$TOKEN" ]]; then
  AUTH_HEADER=("-H" "Authorization: Bearer ${TOKEN}")
fi

RESPONSE=$(mktemp)
trap 'rm -f "$RESPONSE"' EXIT

STATUS=$(curl --silent --show-error --fail \
  "${AUTH_HEADER[@]}" \
  --max-time "$TIMEOUT" \
  --get "${PROM_URL}/api/v1/query" \
  --data-urlencode "query=${PROM_QUERY}" \
  --output "$RESPONSE" \
  --write-out "%{http_code}")

if [[ "$STATUS" != "200" ]]; then
  echo "[probe] Unexpected Prometheus status: ${STATUS}" >&2
  cat "$RESPONSE" >&2 || true
  exit 4
fi

VALUE=$(jq -r '.data.result[0].value[1] // empty' "$RESPONSE")

if [[ -z "$VALUE" ]]; then
  echo "[probe] No data returned for query: ${PROM_QUERY}" >&2
  exit 5
fi

# Prometheus returns string numbers; coerce to float using awk for comparison
if awk "BEGIN { exit !(${VALUE} <= ${MAX_LAG}) }"; then
  echo "[probe] OK avgLag=${VALUE}s threshold=${MAX_LAG}s"
else
  echo "[probe] Projection lag ${VALUE}s exceeds threshold ${MAX_LAG}s" >&2
  exit 6
fi
