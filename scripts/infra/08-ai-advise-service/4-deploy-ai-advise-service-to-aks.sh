#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
INFRA_DIR=$(cd "${SCRIPT_DIR}/.." && pwd)

export AUTH_NAMESPACE=${AUTH_NAMESPACE:-ai-advise-service}
export AUTH_REDIS_HOST=${AUTH_REDIS_HOST:-redis.ai-advise-service.svc.cluster.local}
export AUTH_FLUX_DIR=${AUTH_FLUX_DIR:-ai-advise-service}
export AUTH_SERVICEACCOUNT_NAME=${AUTH_SERVICEACCOUNT_NAME:-ai-advise-service}
export AUTH_DEPLOYMENT_NAME=${AUTH_DEPLOYMENT_NAME:-ai-advise-service}
export AUTH_CONTAINER_NAME=${AUTH_CONTAINER_NAME:-ai-advise-service}
export AUTH_SECRET_NAME=${AUTH_SECRET_NAME:-ai-advise-service-secrets}
export AUTH_PROJECT_DIR=${AUTH_PROJECT_DIR:-projects/08-ai-advise-service}
export AUTH_IMAGE_BASENAME=${AUTH_IMAGE_BASENAME:-ai-advise-service:0.1.1}
export AUTH_AUDIENCE=${AUTH_AUDIENCE:-https://api.skishop.dev/ai-advise}
export AUTH_AZURE_APP_DISPLAY_NAME=${AUTH_AZURE_APP_DISPLAY_NAME:-"SkiShop AI Advise Service"}
export AUTH_AZURE_IDENTIFIER_URI=${AUTH_AZURE_IDENTIFIER_URI:-api://skishop-ai-advise-service}
export AUTH_KEYCLOAK_CLIENT_ID=${AUTH_KEYCLOAK_CLIENT_ID:-skishop-ai-advise-service}

exec "${INFRA_DIR}/01-authentication-service/4-deploy-auth-service-to-aks.sh" "$@"
