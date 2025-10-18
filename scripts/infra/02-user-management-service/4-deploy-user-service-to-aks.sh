#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export AUTH_NAMESPACE=${AUTH_NAMESPACE:-user-management-service}
export AUTH_REDIS_HOST=${AUTH_REDIS_HOST:-redis.user-management-service.svc.cluster.local}
export AUTH_FLUX_DIR=${AUTH_FLUX_DIR:-user-management-service}
export AUTH_SERVICEACCOUNT_NAME=${AUTH_SERVICEACCOUNT_NAME:-user-management-service}
export AUTH_DEPLOYMENT_NAME=${AUTH_DEPLOYMENT_NAME:-user-management-service}
export AUTH_CONTAINER_NAME=${AUTH_CONTAINER_NAME:-user-management-service}
export AUTH_SECRET_NAME=${AUTH_SECRET_NAME:-user-management-service-secrets}
export AUTH_PROJECT_DIR=${AUTH_PROJECT_DIR:-projects/02-user-management-service}
export AUTH_IMAGE_BASENAME=${AUTH_IMAGE_BASENAME:-user-management-service:0.1.1}
export AUTH_AUDIENCE=${AUTH_AUDIENCE:-https://api.skishop.dev/user}
export AUTH_AZURE_APP_DISPLAY_NAME=${AUTH_AZURE_APP_DISPLAY_NAME:-"SkiShop User Management Service"}
export AUTH_AZURE_IDENTIFIER_URI=${AUTH_AZURE_IDENTIFIER_URI:-api://skishop-user-service}
export AUTH_KEYCLOAK_CLIENT_ID=${AUTH_KEYCLOAK_CLIENT_ID:-skishop-user-service}

exec "${INFRA_DIR}/01-authentication-service/4-deploy-auth-service-to-aks.sh" "$@"
