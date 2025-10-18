#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export DB_NAME=${DB_NAME:-ai_advise_service}
export DB_SCHEMA=${DB_SCHEMA:-ai_advise}
export FEDERATED_CREDENTIAL_NAME=${FEDERATED_CREDENTIAL_NAME:-ai-advise-service-federated-cred}
export WORKLOAD_IDENTITY_SUBJECT=${WORKLOAD_IDENTITY_SUBJECT:-system:serviceaccount:ai-advise-service:ai-advise-service}

exec "${INFRA_DIR}/01-authentication-service/1-create-auth-postgres-flexible.sh" "$@"
