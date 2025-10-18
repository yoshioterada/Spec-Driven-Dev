#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export DB_NAME=${DB_NAME:-sales_management_service}
export DB_SCHEMA=${DB_SCHEMA:-sales}
export FEDERATED_CREDENTIAL_NAME=${FEDERATED_CREDENTIAL_NAME:-sales-service-federated-cred}
export WORKLOAD_IDENTITY_SUBJECT=${WORKLOAD_IDENTITY_SUBJECT:-system:serviceaccount:sales-management-service:sales-management-service}

exec "${INFRA_DIR}/01-authentication-service/1-create-auth-postgres-flexible.sh" "$@"
