#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export DB_NAME=${DB_NAME:-support_service}
export DB_SCHEMA=${DB_SCHEMA:-support}
export FEDERATED_CREDENTIAL_NAME=${FEDERATED_CREDENTIAL_NAME:-support-service-federated-cred}
export WORKLOAD_IDENTITY_SUBJECT=${WORKLOAD_IDENTITY_SUBJECT:-system:serviceaccount:support-service:support-service}

exec "${INFRA_DIR}/01-authentication-service/1-create-auth-postgres-flexible.sh" "$@"
