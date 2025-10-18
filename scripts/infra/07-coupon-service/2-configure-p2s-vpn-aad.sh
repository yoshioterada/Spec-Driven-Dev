#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

exec "${INFRA_DIR}/01-authentication-service/2-configure-p2s-vpn-aad.sh" "$@"
