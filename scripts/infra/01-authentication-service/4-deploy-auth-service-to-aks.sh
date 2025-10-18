#!/usr/bin/env bash
set -euox pipefail

usage() {
  cat <<'EOF'
Usage: 4-deploy-auth-service-to-aks.sh [--env-file path] [--help]

Deploys the Authentication Service onto a target AKS cluster using the Flux
manifests shipped with this repository. The script renders a temporary
Kustomize overlay, injects Azure AD / managed identity configuration, applies
the Kubernetes secret, and waits for rollout completion. Runs are idempotent,
so invoking the script again re-applies the manifests with the latest values.

The helper also provisions (or reuses) an Azure Container Registry in the same
resource group, grants the AKS cluster pull permissions, and optionally builds
and pushes the container image when AUTH_BUILD_IMAGE/AUTH_PUSH_IMAGE are
enabled.

Required environment variables (export or provide via --env-file):
  TENANT_ID                     Azure AD tenant ID
  SUBSCRIPTION_ID               Azure subscription ID
  RG_NAME                       Resource group containing AKS/identity resources
  AKS_NAME                      AKS cluster name (e.g. yoshio-aks-ski-shop)
  DB_SERVER_NAME                Azure PostgreSQL Flexible Server name (without FQDN)
  IDENTITY_NAME                 User-assigned managed identity name
  AUTH_AUDIENCE                 OAuth audience expected by the service
  AUTH_AZURE_CLIENT_ID          Azure AD confidential client ID
  AUTH_AZURE_CLIENT_SECRET      Secret for the confidential client (stored in k8s secret)
  AUTH_AZURE_SCOPE              OAuth scope used when acquiring tokens

Optional environment variables (defaults shown in brackets):
  AUTH_NAMESPACE                Kubernetes namespace [authentication-service]
  AUTH_ACR_NAME                 Azure Container Registry name [skishopacr6]
  AUTH_ACR_SKU                  Azure Container Registry SKU [Standard]
  AUTH_ACR_LOCATION             Azure Container Registry location [resource group location]
  AUTH_IMAGE                    Container image [<ACR>.azurecr.io/authentication-service:0.1.1]
  AUTH_BUILD_IMAGE              If "true", build image via Spring Boot buildpack [false]
  AUTH_PUSH_IMAGE               When building, push the image to the registry [true]
  AUTH_REPLICAS                 Deployment replicas [2]
  AUTH_REDIS_HOST               Redis hostname [redis.authentication-service.svc.cluster.local]
  AUTH_DB_MI_SCOPE              Azure AD scope for PostgreSQL [https://ossrdbms-aad.database.windows.net/.default]
  AUTH_DB_MI_NAME               Target database name [auth_service]
  AUTH_DB_MI_USER               Database role mapped to managed identity [IDENTITY_NAME]
  AUTH_DB_MI_HOST               Fully qualified PostgreSQL host [DB_SERVER_NAME + .postgres.database.azure.com]
  AUTH_AZURE_APP_DISPLAY_NAME   Display name of the Azure AD app registration [SkiShop Authentication Service]
  AUTH_AZURE_IDENTIFIER_URI     Identifier URI of the Azure AD app registration [api://skishop-auth-service]
  AUTH_AZURE_AUTO_CREATE_APP    If "true", create the Azure AD app automatically when missing [true]
  AUTH_AZURE_CREDENTIAL_YEARS   Validity (years) for auto-generated client secret [1]
  AUTH_AZURE_CREDENTIAL_NAME    Display name for auto-generated client secret [auth-service-server]
  AUTH_KEYCLOAK_ISSUER          Optional fallback issuer (unused in Azure mode)
  AUTH_KEYCLOAK_JWKS_URI        Optional fallback JWKS URI
  AUTH_KEYCLOAK_TOKEN_ENDPOINT  Optional fallback token endpoint
  AUTH_KEYCLOAK_CLIENT_ID       Optional fallback client id
  AUTH_KEYCLOAK_CLIENT_SECRET   Optional fallback secret
  AUTH_KEYCLOAK_SCOPE           Optional fallback scopes [openid profile email]
  AUTH_POSTGRES_USER            Legacy username required by base manifest [auth_user]
  AUTH_POSTGRES_PASSWORD        Legacy password (unused when MI enabled) [empty]
  AUTH_ISSUER_URI               Override Azure issuer URI [derived from TENANT_ID]
  AUTH_JWK_SET_URI              Override Azure JWKS URI [derived from TENANT_ID]
  AUTH_AZURE_ISSUER_URI         Override Azure issuer env [AUTH_ISSUER_URI]
  AUTH_AZURE_JWK_SET_URI        Override Azure JWKS env [AUTH_JWK_SET_URI]
  AUTH_ROLLOUT_TIMEOUT          Rollout wait timeout [300s]
  AUTH_BUILD_EXTRA_ARGS         Additional mvnw arguments for build-image goal

Flags:
  --env-file path               Source the specified file before processing (format: export VAR=value)
  -h, --help                    Show this help text and exit
EOF
}

log() {
  printf '[%s] %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$*" >&2
}

escape_graph_literal() {
  local value=$1
  local escaped=${value//\'/\'\'}
  printf '%s' "${escaped}"
}

ensure_scope_string() {
  local source=$1
  if [[ -z "${source}" ]]; then
    echo ""
    return
  fi
  if [[ "${source}" == *"/.default" ]]; then
    echo "${source}"
  else
    echo "${source}/.default"
  fi
}

create_auth_azure_app_registration() {
  if [[ "${AUTH_AZURE_AUTO_CREATE_APP}" != "true" ]]; then
    return 1
  fi

  local display_name="${AUTH_AZURE_APP_DISPLAY_NAME}"
  local identifier_uri="${AUTH_AZURE_IDENTIFIER_URI}"

  log "Azure AD app registration not found; attempting auto-creation for ${display_name}"

  local create_identifier="${identifier_uri}"
  local created_app_id=""

  set +x
  if [[ -n "${create_identifier}" ]]; then
    created_app_id=$(az ad app create \
      --display-name "${display_name}" \
      --sign-in-audience AzureADMyOrg \
      --identifier-uris "${create_identifier}" \
      --query appId -o tsv 2>/dev/null || true)
  else
    created_app_id=$(az ad app create \
      --display-name "${display_name}" \
      --sign-in-audience AzureADMyOrg \
      --query appId -o tsv 2>/dev/null || true)
  fi
  set -x

  if [[ -z "${created_app_id}" ]]; then
    local fallback_identifier="api://${TENANT_ID}/${display_name// /-}"
    log "Primary identifier URI ${identifier_uri} was unavailable; retrying with ${fallback_identifier}"
    set +x
    created_app_id=$(az ad app create \
      --display-name "${display_name}" \
      --sign-in-audience AzureADMyOrg \
      --identifier-uris "${fallback_identifier}" \
      --query appId -o tsv 2>/dev/null || true)
    set -x
    if [[ -z "${created_app_id}" ]]; then
      log "Automatic Azure AD app creation failed; configure AUTH_AZURE_CLIENT_ID manually"
      return 1
    fi
    identifier_uri="${fallback_identifier}"
    AUTH_AZURE_IDENTIFIER_URI="${identifier_uri}"
  fi

  AUTH_AZURE_CLIENT_ID="${created_app_id}"
  log "Created Azure AD app registration (clientId=${AUTH_AZURE_CLIENT_ID})"

  if [[ -z "${AUTH_AZURE_SCOPE:-}" ]]; then
    AUTH_AZURE_SCOPE=$(ensure_scope_string "${identifier_uri:-api://${AUTH_AZURE_CLIENT_ID}}")
    log "Defaulted AUTH_AZURE_SCOPE to ${AUTH_AZURE_SCOPE}"
  fi

  if [[ -z "${AUTH_AZURE_CLIENT_SECRET:-}" ]]; then
    log "Generating Azure AD client credential ${AUTH_AZURE_CREDENTIAL_NAME} (valid ${AUTH_AZURE_CREDENTIAL_YEARS} year(s))"
    set +x
    local generated_secret
    generated_secret=$(az ad app credential reset \
      --id "${AUTH_AZURE_CLIENT_ID}" \
      --display-name "${AUTH_AZURE_CREDENTIAL_NAME}" \
      --years "${AUTH_AZURE_CREDENTIAL_YEARS}" \
      --query password -o tsv 2>/dev/null || true)
    set -x
    if [[ -z "${generated_secret}" ]]; then
      log "Failed to generate client secret automatically; set AUTH_AZURE_CLIENT_SECRET manually"
    else
      AUTH_AZURE_CLIENT_SECRET="${generated_secret}"
      log "Generated Azure AD client secret and stored it in AUTH_AZURE_CLIENT_SECRET for this execution (not printed)"
    fi
  fi

  return 0
}

discover_auth_azure_parameters() {
  if [[ -n "${AUTH_AZURE_CLIENT_ID:-}" ]]; then
    return
  fi

  local identifier_uri="${AUTH_AZURE_IDENTIFIER_URI:-}"
  local display_name="${AUTH_AZURE_APP_DISPLAY_NAME:-}"
  local discovered=""

  if [[ -n "${identifier_uri}" ]]; then
    log "Attempting to resolve Azure AD application via identifier URI ${identifier_uri}"
    discovered=$(az ad app list --identifier-uri "${identifier_uri}" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    if [[ -z "${discovered}" ]]; then
      discovered=$(az ad sp show --id "${identifier_uri}" --query appId -o tsv 2>/dev/null || true)
    fi
  fi

  if [[ -z "${discovered}" && -n "${identifier_uri}" ]]; then
    local escaped_identifier
    escaped_identifier=$(escape_graph_literal "${identifier_uri}")
    if [[ -n "${escaped_identifier}" ]]; then
      log "Attempting Graph filter lookup for identifier URI ${identifier_uri}"
      discovered=$(az ad app list --filter "identifierUris/any(c:c eq '${escaped_identifier}')" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    fi
  fi

  if [[ -z "${discovered}" && -n "${display_name}" ]]; then
    log "Attempting to resolve Azure AD application via display name ${display_name}"
    discovered=$(az ad app list --display-name "${display_name}" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    if [[ -z "${discovered}" ]]; then
      local escaped_display
      escaped_display=$(escape_graph_literal "${display_name}")
      log "Attempting Graph filter lookup for display name ${display_name}"
      discovered=$(az ad app list --filter "displayName eq '${escaped_display}'" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    fi
  fi

  if [[ -z "${discovered}" && -n "${display_name}" ]]; then
    log "Attempting to resolve Azure AD service principal via display name ${display_name}"
    discovered=$(az ad sp list --display-name "${display_name}" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    if [[ -z "${discovered}" ]]; then
      local escaped_sp_display
      escaped_sp_display=$(escape_graph_literal "${display_name}")
      discovered=$(az ad sp list --filter "displayName eq '${escaped_sp_display}'" --all --query "[0].appId" -o tsv 2>/dev/null || true)
    fi
  fi

  if [[ -z "${discovered}" && -n "${identifier_uri}" ]]; then
    local escaped_identifier_sp
    escaped_identifier_sp=$(escape_graph_literal "${identifier_uri}")
    log "Attempting to resolve Azure AD service principal via identifier URI ${identifier_uri}"
    discovered=$(az ad sp list --filter "servicePrincipalNames/any(c:c eq '${escaped_identifier_sp}')" --query "[0].appId" -o tsv 2>/dev/null || true)
  fi

  if [[ -z "${discovered}" ]]; then
    local audience="${AUTH_AUDIENCE:-}"
    if [[ "${audience}" == api://* ]]; then
      log "Attempting to resolve Azure AD application via audience ${audience}"
      discovered=$(az ad app list --identifier-uri "${audience}" --all --query "[0].appId" -o tsv 2>/dev/null || true)
      if [[ -z "${discovered}" ]]; then
        local escaped_audience
        escaped_audience=$(escape_graph_literal "${audience}")
        discovered=$(az ad app list --filter "identifierUris/any(c:c eq '${escaped_audience}')" --all --query "[0].appId" -o tsv 2>/dev/null || true)
        if [[ -z "${discovered}" ]]; then
          discovered=$(az ad sp list --filter "servicePrincipalNames/any(c:c eq '${escaped_audience}')" --all --query "[0].appId" -o tsv 2>/dev/null || true)
        fi
      fi
    fi
  fi

  discovered=$(printf '%s' "${discovered}")
  if [[ -n "${discovered}" ]]; then
    AUTH_AZURE_CLIENT_ID="${discovered}"
    log "Resolved AUTH_AZURE_CLIENT_ID=${AUTH_AZURE_CLIENT_ID} from Azure AD application metadata"
  else
    if create_auth_azure_app_registration; then
      return
    fi
    log "Unable to auto-resolve AUTH_AZURE_CLIENT_ID from Azure AD; provide it via environment variable or existing secret"
    log "TIP: 確認コマンド -> az ad app list --filter \"displayName eq 'SkiShop Authentication Service'\" --all"
    log "TIP: 未登録の場合は次で作成してください -> az ad app create --display-name 'SkiShop Authentication Service' --sign-in-audience AzureADMyOrg --identifier-uris api://skishop-auth-service"
    log "TIP: 作成後は az ad app credential reset --id <appId> でクライアントシークレットを取得し、AUTH_AZURE_CLIENT_ID / AUTH_AZURE_CLIENT_SECRET を設定してください"
  fi

  if [[ -z "${AUTH_AZURE_SCOPE:-}" ]]; then
    local scope_source=""
    if [[ -n "${AUTH_AZURE_IDENTIFIER_URI:-}" ]]; then
      scope_source="${AUTH_AZURE_IDENTIFIER_URI}"
    elif [[ -n "${AUTH_AZURE_CLIENT_ID:-}" ]]; then
      scope_source="api://${AUTH_AZURE_CLIENT_ID}"
    fi
    if [[ -n "${scope_source}" ]]; then
      local base_scope="${scope_source%/.default}"
      AUTH_AZURE_SCOPE="${base_scope}/.default"
      log "Defaulting AUTH_AZURE_SCOPE to ${AUTH_AZURE_SCOPE}"
    fi
  fi
}

ensure_acr() {
  if az acr show --name "${AUTH_ACR_NAME}" --resource-group "${RG_NAME}" >/dev/null 2>&1; then
    log "Azure Container Registry ${AUTH_ACR_NAME} already exists in ${RG_NAME}"
  else
    log "Creating Azure Container Registry ${AUTH_ACR_NAME} (${AUTH_ACR_LOCATION}, SKU=${AUTH_ACR_SKU})"
    az acr create \
      --resource-group "${RG_NAME}" \
      --name "${AUTH_ACR_NAME}" \
      --sku "${AUTH_ACR_SKU}" \
      --location "${AUTH_ACR_LOCATION}" \
      --admin-enabled false >/dev/null
  fi

  AUTH_ACR_LOGIN_SERVER=$(az acr show --name "${AUTH_ACR_NAME}" --resource-group "${RG_NAME}" --query loginServer -o tsv)
  [[ -n "${AUTH_ACR_LOGIN_SERVER}" ]] || fatal "Unable to resolve login server for ${AUTH_ACR_NAME}"

  if [[ -z "${AUTH_IMAGE:-}" ]]; then
  AUTH_IMAGE="${AUTH_ACR_LOGIN_SERVER}/${AUTH_IMAGE_BASENAME}"
    log "Defaulting AUTH_IMAGE to ${AUTH_IMAGE}"
  fi

  log "Ensuring AKS cluster ${AKS_NAME} is attached to ${AUTH_ACR_NAME} for image pulls"
  az aks update -n "${AKS_NAME}" -g "${RG_NAME}" --attach-acr "${AUTH_ACR_NAME}" >/dev/null
}


fatal() {
  printf 'ERROR: %s\n' "$*" >&2
  exit 1
}

require_env() {
  local var_name=$1
  if [[ -z "${!var_name:-}" ]]; then
    fatal "Environment variable ${var_name} must be set"
  fi
}

check_cli() {
  local binary=$1
  command -v "${binary}" >/dev/null 2>&1 || fatal "Required CLI '${binary}' is not installed or not on PATH"
}

ENV_FILE=""
while [[ $# -gt 0 ]]; do
  case "$1" in
    --env-file)
      [[ $# -lt 2 ]] && fatal "--env-file requires a path argument"
      ENV_FILE="$2"
      shift 2
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    *)
      fatal "Unknown argument: $1"
      ;;
  esac
done

if [[ -n "${ENV_FILE}" ]]; then
  [[ -f "${ENV_FILE}" ]] || fatal "Env file not found: ${ENV_FILE}"
  # shellcheck disable=SC1090
  source "${ENV_FILE}"
fi

require_env TENANT_ID
require_env SUBSCRIPTION_ID
require_env RG_NAME
require_env AKS_NAME
require_env DB_SERVER_NAME
require_env IDENTITY_NAME
check_cli az
check_cli kubectl

AUTH_NAMESPACE=${AUTH_NAMESPACE:-authentication-service}
AUTH_ACR_NAME=${AUTH_ACR_NAME:-skishopacr6}
AUTH_ACR_SKU=${AUTH_ACR_SKU:-Standard}
AUTH_ACR_LOCATION=${AUTH_ACR_LOCATION:-}
AUTH_BUILD_IMAGE=${AUTH_BUILD_IMAGE:-false}
AUTH_PUSH_IMAGE=${AUTH_PUSH_IMAGE:-true}
AUTH_REPLICAS=${AUTH_REPLICAS:-2}
AUTH_REDIS_HOST=${AUTH_REDIS_HOST:-redis.authentication-service.svc.cluster.local}
if [[ -z "${AUTH_AUDIENCE:-}" ]]; then
  log "AUTH_AUDIENCE not provided; defaulting to https://api.skishop.dev/auth"
fi
AUTH_AUDIENCE=${AUTH_AUDIENCE:-https://api.skishop.dev/auth}
AUTH_DB_MI_SCOPE=${AUTH_DB_MI_SCOPE:-https://ossrdbms-aad.database.windows.net/.default}
AUTH_DB_MI_NAME=${AUTH_DB_MI_NAME:-auth_service}
AUTH_DB_MI_HOST=${AUTH_DB_MI_HOST:-${DB_SERVER_NAME}.postgres.database.azure.com}
AUTH_DB_MI_USER=${AUTH_DB_MI_USER:-${IDENTITY_NAME}}
AUTH_AZURE_APP_DISPLAY_NAME=${AUTH_AZURE_APP_DISPLAY_NAME:-"SkiShop Authentication Service"}
AUTH_AZURE_IDENTIFIER_URI=${AUTH_AZURE_IDENTIFIER_URI:-api://skishop-auth-service}
AUTH_AZURE_AUTO_CREATE_APP=${AUTH_AZURE_AUTO_CREATE_APP:-true}
AUTH_AZURE_CREDENTIAL_YEARS=${AUTH_AZURE_CREDENTIAL_YEARS:-1}
AUTH_AZURE_CREDENTIAL_NAME=${AUTH_AZURE_CREDENTIAL_NAME:-auth-service-server}
AUTH_KEYCLOAK_ISSUER=${AUTH_KEYCLOAK_ISSUER:-https://keycloak.example.com/realms/ski-shop}
AUTH_KEYCLOAK_JWKS_URI=${AUTH_KEYCLOAK_JWKS_URI:-https://keycloak.example.com/realms/ski-shop/protocol/openid-connect/certs}
AUTH_KEYCLOAK_TOKEN_ENDPOINT=${AUTH_KEYCLOAK_TOKEN_ENDPOINT:-https://keycloak.example.com/realms/ski-shop/protocol/openid-connect/token}
AUTH_KEYCLOAK_CLIENT_ID=${AUTH_KEYCLOAK_CLIENT_ID:-skishop-auth-service}
AUTH_KEYCLOAK_CLIENT_SECRET=${AUTH_KEYCLOAK_CLIENT_SECRET:-}
AUTH_KEYCLOAK_SCOPE=${AUTH_KEYCLOAK_SCOPE:-openid profile email}
AUTH_POSTGRES_USER=${AUTH_POSTGRES_USER:-auth_user}
AUTH_POSTGRES_PASSWORD=${AUTH_POSTGRES_PASSWORD:-}
AUTH_ROLLOUT_TIMEOUT=${AUTH_ROLLOUT_TIMEOUT:-300s}
AUTH_BUILD_EXTRA_ARGS=${AUTH_BUILD_EXTRA_ARGS:-}
AUTH_ISSUER_URI=${AUTH_ISSUER_URI:-https://login.microsoftonline.com/${TENANT_ID}/v2.0}
AUTH_JWK_SET_URI=${AUTH_JWK_SET_URI:-https://login.microsoftonline.com/${TENANT_ID}/discovery/v2.0/keys}
AUTH_AZURE_ISSUER_URI=${AUTH_AZURE_ISSUER_URI:-${AUTH_ISSUER_URI}}
AUTH_AZURE_JWK_SET_URI=${AUTH_AZURE_JWK_SET_URI:-${AUTH_JWK_SET_URI}}
AUTH_FLUX_DIR=${AUTH_FLUX_DIR:-authentication-service}
AUTH_SECRET_NAME=${AUTH_SECRET_NAME:-authentication-service-secrets}
AUTH_SERVICEACCOUNT_NAME=${AUTH_SERVICEACCOUNT_NAME:-authentication-service}
AUTH_DEPLOYMENT_NAME=${AUTH_DEPLOYMENT_NAME:-authentication-service}
AUTH_CONTAINER_NAME=${AUTH_CONTAINER_NAME:-authentication-service}
AUTH_PROJECT_DIR=${AUTH_PROJECT_DIR:-projects/01-authentication-service}
AUTH_IMAGE_BASENAME=${AUTH_IMAGE_BASENAME:-authentication-service:0.1.1}

if [[ "${AUTH_BUILD_IMAGE}" == "true" ]]; then
  check_cli docker
fi

if ! az account show >/dev/null 2>&1; then
  fatal "Azure CLI is not logged in. Run 'az login' first."
fi

log "Setting Azure subscription to ${SUBSCRIPTION_ID}"
az account set --subscription "${SUBSCRIPTION_ID}"

RG_LOCATION=$(az group show --name "${RG_NAME}" --query location -o tsv)
[[ -n "${RG_LOCATION}" ]] || fatal "Unable to resolve location for resource group ${RG_NAME}"
if [[ -z "${AUTH_ACR_LOCATION}" ]]; then
  AUTH_ACR_LOCATION="${RG_LOCATION}"
fi
AUTH_ACR_LOGIN_SERVER=""

discover_auth_azure_parameters

REPO_ROOT=$(cd "$(dirname "${BASH_SOURCE[0]}")/../.." && pwd)
BASE_SOURCE="${REPO_ROOT}/infra/flux/${AUTH_FLUX_DIR}/base"
OVERLAY_SOURCE="${REPO_ROOT}/infra/flux/${AUTH_FLUX_DIR}/overlays/dev"

[[ -d "${BASE_SOURCE}" ]] || fatal "Base manifests not found at ${BASE_SOURCE}"
[[ -d "${OVERLAY_SOURCE}" ]] || fatal "Overlay manifests not found at ${OVERLAY_SOURCE}"

if [[ -z "${IDENTITY_CLIENT_ID:-}" ]]; then
  log "Fetching client ID for managed identity ${IDENTITY_NAME}"
  IDENTITY_CLIENT_ID=$(az identity show --name "${IDENTITY_NAME}" --resource-group "${RG_NAME}" --query clientId -o tsv)
fi
[[ -n "${IDENTITY_CLIENT_ID}" ]] || fatal "Unable to resolve client ID for managed identity ${IDENTITY_NAME}"

if [[ -z "${IDENTITY_PRINCIPAL_ID:-}" ]]; then
  IDENTITY_PRINCIPAL_ID=$(az identity show --name "${IDENTITY_NAME}" --resource-group "${RG_NAME}" --query principalId -o tsv)
fi

ensure_acr

log "Ensuring kubectl context for AKS cluster ${AKS_NAME}"
az aks get-credentials --resource-group "${RG_NAME}" --name "${AKS_NAME}" --overwrite-existing >/dev/null
# upgrade kubectl CLI to latest version
az aks install-cli --install-location /usr/local/bin/kubectl --client-version latest


ensure_namespace() {
  if ! kubectl get namespace "${AUTH_NAMESPACE}" >/dev/null 2>&1; then
    log "Creating namespace ${AUTH_NAMESPACE}"
    kubectl create namespace "${AUTH_NAMESPACE}"
  fi
}

ensure_namespace

resolve_from_secret() {
  local __var_name=$1
  local __secret_key=$2
  local current_value=${!__var_name:-}
  if [[ -n "${current_value}" ]]; then
    return
  fi
  if ! kubectl -n "${AUTH_NAMESPACE}" get secret "${AUTH_SECRET_NAME}" >/dev/null 2>&1; then
    return
  fi
  local secret_data
  secret_data=$(kubectl -n "${AUTH_NAMESPACE}" get secret "${AUTH_SECRET_NAME}" -o jsonpath="{.data.${__secret_key}}" 2>/dev/null || true)
  if [[ -z "${secret_data}" ]]; then
    return
  fi
  local decoded
  if ! decoded=$(printf '%s' "${secret_data}" | base64 --decode 2>/dev/null); then
    return
  fi
  log "Resolved ${__var_name} from existing ${AUTH_SECRET_NAME}"
  printf -v "${__var_name}" '%s' "${decoded}"
}

require_or_resolve() {
  local __var_name=$1
  local __secret_key=$2
  resolve_from_secret "${__var_name}" "${__secret_key}"
  if [[ -z "${!__var_name:-}" ]]; then
  fatal "Environment variable ${__var_name} must be set or ${AUTH_SECRET_NAME}.${__secret_key} must exist"
  fi
}

require_or_resolve AUTH_AZURE_CLIENT_ID authAzureClientId
require_or_resolve AUTH_AZURE_CLIENT_SECRET authAzureClientSecret
require_or_resolve AUTH_AZURE_SCOPE authAzureScope

create_or_update_secret() {
  log "Applying Kubernetes secret ${AUTH_SECRET_NAME}"
  local -a secret_cmd=(
    kubectl -n "${AUTH_NAMESPACE}" create secret generic "${AUTH_SECRET_NAME}"
    --from-literal=authIssuerUri="${AUTH_ISSUER_URI}"
    --from-literal=authJwkSetUri="${AUTH_JWK_SET_URI}"
    --from-literal=authAudience="${AUTH_AUDIENCE}"
    --from-literal=authKeycloakIssuerUri="${AUTH_KEYCLOAK_ISSUER}"
    --from-literal=authKeycloakJwkSetUri="${AUTH_KEYCLOAK_JWKS_URI}"
    --from-literal=authKeycloakTokenEndpoint="${AUTH_KEYCLOAK_TOKEN_ENDPOINT}"
    --from-literal=authKeycloakClientId="${AUTH_KEYCLOAK_CLIENT_ID}"
    --from-literal=authKeycloakClientSecret="${AUTH_KEYCLOAK_CLIENT_SECRET}"
    --from-literal=authKeycloakScope="${AUTH_KEYCLOAK_SCOPE}"
    --from-literal=authAzureTenantId="${TENANT_ID}"
    --from-literal=authAzureClientId="${AUTH_AZURE_CLIENT_ID}"
    --from-literal=authAzureClientSecret="${AUTH_AZURE_CLIENT_SECRET}"
    --from-literal=authAzureScope="${AUTH_AZURE_SCOPE}"
    --from-literal=authAzureIssuerUri="${AUTH_AZURE_ISSUER_URI}"
    --from-literal=authAzureJwkSetUri="${AUTH_AZURE_JWK_SET_URI}"
    --from-literal=authDbMiHost="${AUTH_DB_MI_HOST}"
    --from-literal=authDbMiName="${AUTH_DB_MI_NAME}"
    --from-literal=authDbMiUser="${AUTH_DB_MI_USER}"
    --from-literal=authDbMiClientId="${IDENTITY_CLIENT_ID}"
    --from-literal=authDbMiScope="${AUTH_DB_MI_SCOPE}"
    --from-literal=postgresHost="${AUTH_DB_MI_HOST}"
    --from-literal=postgresUser="${AUTH_POSTGRES_USER}"
    --from-literal=postgresPassword="${AUTH_POSTGRES_PASSWORD}"
    --from-literal=redisHost="${AUTH_REDIS_HOST}"
    --dry-run=client -o yaml
  )
  "${secret_cmd[@]}" | kubectl apply -f -
}

render_and_apply_manifests() {
  local work_dir
  work_dir=$(mktemp -d)
  trap 'rm -rf "${work_dir}"' RETURN

  local flux_tmp="${work_dir}/infra/flux/${AUTH_FLUX_DIR}"
  mkdir -p "${flux_tmp}"
  cp -R "${BASE_SOURCE}" "${flux_tmp}/base"

  local overlay_dir="${flux_tmp}/overlays/dev"
  mkdir -p "${overlay_dir}"
  cp "${OVERLAY_SOURCE}/managed-identity-env.yaml" "${overlay_dir}/managed-identity-env.yaml"
  python - "${overlay_dir}/managed-identity-env.yaml" "${AUTH_NAMESPACE}" <<'PY'
import sys
from pathlib import Path

path = Path(sys.argv[1])
namespace = sys.argv[2]
text = path.read_text(encoding="utf-8")
path.write_text(text.replace("{{NAMESPACE}}", namespace), encoding="utf-8")
PY

  local ns_file="${flux_tmp}/base/namespace.yaml"
  if [[ -f "${ns_file}" ]]; then
  python - "${ns_file}" "${AUTH_NAMESPACE}" <<'PY'
import sys
from pathlib import Path

path = Path(sys.argv[1])
namespace = sys.argv[2]
lines = path.read_text(encoding="utf-8").splitlines()
updated = []
for line in lines:
  if line.strip().startswith("name:"):
    indent = line[: line.index("n")]
    updated.append(f"{indent}name: {namespace}")
  else:
    updated.append(line)
path.write_text("\n".join(updated) + "\n", encoding="utf-8")
PY
  fi

  cat <<EOF > "${overlay_dir}/serviceaccount-workload-identity.yaml"
apiVersion: v1
kind: ServiceAccount
metadata:
  name: ${AUTH_SERVICEACCOUNT_NAME}
  namespace: ${AUTH_NAMESPACE}
  annotations:
    azure.workload.identity/use: "true"
    azure.workload.identity/client-id: "${IDENTITY_CLIENT_ID}"
EOF

  cat <<EOF > "${overlay_dir}/auth-provider.yaml"
apiVersion: apps/v1
kind: Deployment
metadata:
  name: ${AUTH_DEPLOYMENT_NAME}
spec:
  template:
    spec:
      containers:
        - name: ${AUTH_CONTAINER_NAME}
          env:
            - name: AUTH_PROVIDER
              value: "azureEntraID"
            - name: SPRING_REDIS_HOST
              value: "${AUTH_REDIS_HOST}"
            - name: SPRING_DATA_REDIS_HOST
              value: "${AUTH_REDIS_HOST}"
EOF

  cat <<EOF > "${overlay_dir}/image-override.yaml"
apiVersion: apps/v1
kind: Deployment
metadata:
  name: ${AUTH_DEPLOYMENT_NAME}
spec:
  template:
    spec:
      containers:
        - name: ${AUTH_CONTAINER_NAME}
          image: ${AUTH_IMAGE}
EOF

  cat <<EOF > "${overlay_dir}/replica-patch.json"
[
  {
    "op": "replace",
    "path": "/spec/replicas",
    "value": ${AUTH_REPLICAS}
  }
]
EOF

  cat <<EOF > "${overlay_dir}/kustomization.yaml"
apiVersion: kustomize.config.k8s.io/v1beta1
kind: Kustomization
namespace: ${AUTH_NAMESPACE}
resources:
  - ../../base
patchesJson6902:
  - target:
      group: apps
      version: v1
      kind: Deployment
      name: ${AUTH_DEPLOYMENT_NAME}
      namespace: ${AUTH_NAMESPACE}
    path: replica-patch.json
patches:
  - path: managed-identity-env.yaml
    target:
      group: apps
      version: v1
      kind: Deployment
      name: ${AUTH_DEPLOYMENT_NAME}
      namespace: ${AUTH_NAMESPACE}
    options:
      allowNameChange: false
  - path: serviceaccount-workload-identity.yaml
    target:
      version: v1
      kind: ServiceAccount
      name: ${AUTH_SERVICEACCOUNT_NAME}
      namespace: ${AUTH_NAMESPACE}
    options:
      allowNameChange: false
  - path: auth-provider.yaml
    target:
      group: apps
      version: v1
      kind: Deployment
      name: ${AUTH_DEPLOYMENT_NAME}
      namespace: ${AUTH_NAMESPACE}
    options:
      allowNameChange: false
  - path: image-override.yaml
    target:
      group: apps
      version: v1
      kind: Deployment
      name: ${AUTH_DEPLOYMENT_NAME}
      namespace: ${AUTH_NAMESPACE}
    options:
      allowNameChange: false
EOF

  log "Applying manifests to namespace ${AUTH_NAMESPACE}"
  kubectl apply -k "${overlay_dir}"
}

if [[ "${AUTH_BUILD_IMAGE}" == "true" ]]; then
  log "Building container image ${AUTH_IMAGE}"
  ./mvnw -pl "${AUTH_PROJECT_DIR}" -am spring-boot:build-image \
    -DskipTests \
    -Dspring-boot.build-image.imageName="${AUTH_IMAGE}" \
    ${AUTH_BUILD_EXTRA_ARGS}
  if [[ "${AUTH_PUSH_IMAGE}" == "true" ]]; then
    log "Logging into Azure Container Registry ${AUTH_ACR_NAME}"
    az acr login --name "${AUTH_ACR_NAME}" >/dev/null
    log "Pushing image ${AUTH_IMAGE}"
    docker push "${AUTH_IMAGE}"
  else
    log "Skipping docker push because AUTH_PUSH_IMAGE is set to false"
  fi
else
  log "Skipping image build stage (AUTH_BUILD_IMAGE=false)"
fi

ensure_namespace
create_or_update_secret
render_and_apply_manifests

log "Waiting for rollout of deployment/${AUTH_DEPLOYMENT_NAME}"
if ! kubectl -n "${AUTH_NAMESPACE}" rollout status deployment/${AUTH_DEPLOYMENT_NAME} --timeout="${AUTH_ROLLOUT_TIMEOUT}"; then
  fatal "Deployment rollout did not succeed within ${AUTH_ROLLOUT_TIMEOUT}"
fi

log "Current pod status:"
kubectl -n "${AUTH_NAMESPACE}" get pods

log "Authentication Service deployment completed successfully"