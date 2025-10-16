#!/bin/bash
#
# Load Test Runner for Payment Cart Service
# Executes various load test scenarios and generates reports

set -e

# Configuration
BASE_URL="${BASE_URL:-http://localhost:8083}"
OUTPUT_DIR="${OUTPUT_DIR:-./loadtest-results}"
TIMESTAMP=$(date +%Y%m%d_%H%M%S)
RESULTS_FILE="${OUTPUT_DIR}/loadtest_${TIMESTAMP}.json"

# Colors for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
NC='\033[0m' # No Color

echo -e "${GREEN}Payment Cart Service Load Test Runner${NC}"
echo "========================================"
echo

# Create output directory
mkdir -p "${OUTPUT_DIR}"

# Function to run a test scenario
run_test() {
  local test_name=$1
  local test_file=$2
  local peak_vus=$3
  
  echo -e "${YELLOW}Running: ${test_name}${NC}"
  echo "Test file: ${test_file}"
  echo "Peak VUs: ${peak_vus}"
  echo "Base URL: ${BASE_URL}"
  echo

  k6 run \
    --out json="${RESULTS_FILE}" \
    --summary-export="${OUTPUT_DIR}/summary_${TIMESTAMP}.json" \
    -e BASE_URL="${BASE_URL}" \
    -e PEAK_VUS="${peak_vus}" \
    "${test_file}"
  
  local exit_code=$?
  
  if [ $exit_code -eq 0 ]; then
    echo -e "${GREEN}✓ ${test_name} PASSED${NC}"
  else
    echo -e "${RED}✗ ${test_name} FAILED${NC}"
    return 1
  fi
  
  echo
}

# Function to check if service is healthy
check_health() {
  echo "Checking service health..."
  
  response=$(curl -s -o /dev/null -w "%{http_code}" "${BASE_URL}/actuator/health")
  
  if [ "$response" -eq 200 ]; then
    echo -e "${GREEN}✓ Service is healthy${NC}"
    return 0
  else
    echo -e "${RED}✗ Service is not healthy (HTTP ${response})${NC}"
    return 1
  fi
}

# Main test execution
main() {
  # Pre-flight checks
  echo "Pre-flight checks:"
  echo "-----------------"
  
  if ! command -v k6 &> /dev/null; then
    echo -e "${RED}✗ k6 is not installed. Please install from https://k6.io${NC}"
    exit 1
  fi
  echo -e "${GREEN}✓ k6 is installed${NC}"
  
  if ! check_health; then
    echo -e "${RED}Cannot proceed with unhealthy service${NC}"
    exit 1
  fi
  
  echo
  echo "Starting load tests..."
  echo "---------------------"
  echo
  
  # Run checkout flow test at 1.5x peak
  run_test \
    "Checkout Flow @ 1.5x Peak" \
    "./loadtest/checkout-flow.js" \
    150
  
  echo
  echo "========================================"
  echo -e "${GREEN}All load tests completed${NC}"
  echo "Results saved to: ${OUTPUT_DIR}"
  echo
  echo "Summary:"
  echo "--------"
  cat "${OUTPUT_DIR}/summary_${TIMESTAMP}.json" | jq '.metrics | {
    checkout_p95: .cart_checkout_latency.values["p(95)"],
    checkout_p99: .cart_checkout_latency.values["p(99)"],
    success_rate: .cart_checkout_success.values.rate,
    error_rate: .cart_checkout_errors.values.rate,
    http_req_duration_p95: .http_req_duration.values["p(95)"]
  }'
}

# Run main function
main
