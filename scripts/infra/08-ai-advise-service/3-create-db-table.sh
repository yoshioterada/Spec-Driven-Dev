#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export DB_NAME=${DB_NAME:-ai_advise_service}
export DB_SCHEMA=${DB_SCHEMA:-ai_advise}

exec "${INFRA_DIR}/01-authentication-service/3-create-db-table.sh" "$@"
