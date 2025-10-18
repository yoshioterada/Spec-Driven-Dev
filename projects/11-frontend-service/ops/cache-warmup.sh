#!/bin/bash
# Cache Warmup Script
# Warms up the Redis edge cache with commonly accessed endpoints

set -e

BASE_URL="${BASE_URL:-http://localhost:3000}"
JWT_TOKEN="${JWT_TOKEN:-dev-token}"
WARMUP_ENDPOINTS=(
  "/api/v1/customer/home"
  "/api/v1/customer/orders?page=1&limit=10"
  "/api/v1/customer/coupons/eligible"
  "/api/v1/customer/notifications/badges"
  "/api/v1/admin/operations/dashboard"
  "/api/v1/admin/cases/queues"
  "/api/v1/admin/inventory/alerts"
)

echo "=== Frontend BFF Cache Warmup ==="
echo "Base URL: $BASE_URL"
echo "Endpoints to warm: ${#WARMUP_ENDPOINTS[@]}"
echo ""

SUCCESS_COUNT=0
FAIL_COUNT=0

for endpoint in "${WARMUP_ENDPOINTS[@]}"; do
  echo "Warming: $endpoint"
  
  RESPONSE=$(curl -s -w "\n%{http_code}" \
    -H "Authorization: Bearer $JWT_TOKEN" \
    -H "X-Cache-Warmup: true" \
    "$BASE_URL$endpoint")
  
  HTTP_CODE=$(echo "$RESPONSE" | tail -n1)
  
  if [ "$HTTP_CODE" -ge 200 ] && [ "$HTTP_CODE" -lt 300 ]; then
    echo "  ✓ Success (HTTP $HTTP_CODE)"
    ((SUCCESS_COUNT++))
  else
    echo "  ✗ Failed (HTTP $HTTP_CODE)"
    ((FAIL_COUNT++))
  fi
  
  # Small delay to avoid overwhelming the service
  sleep 0.5
done

echo ""
echo "=== Warmup Complete ==="
echo "Success: $SUCCESS_COUNT"
echo "Failed: $FAIL_COUNT"
echo ""

# Check cache hit rate after warmup
echo "Checking cache metrics..."
curl -s "$BASE_URL/metrics" | grep -E "frontend_cache_(hit|miss)_total" | head -5

exit 0
