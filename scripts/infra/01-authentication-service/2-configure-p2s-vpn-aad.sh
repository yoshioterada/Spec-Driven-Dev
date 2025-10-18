#!/usr/bin/env bash
set -euo pipefail

require_env() {
  local var_name=$1
  if [[ -z "${!var_name:-}" ]]; then
    echo "ERROR: Environment variable ${var_name} must be set" >&2
    exit 1
  fi
}

new_tmp_file() {
  local tmp
  tmp=$(mktemp)
  TMP_FILES+=("${tmp}")
  printf '%s' "${tmp}"
}

sanitize_identifier_uri() {
  local candidate=$1
  if [[ -z "${candidate}" ]]; then
    echo ""
    return
  fi
  if [[ "${candidate}" =~ ^api://[A-Za-z0-9.-]+$ ]]; then
    echo "${candidate}"
  else
    echo ""
  fi
}

generate_uuid() {
  if command -v uuidgen >/dev/null 2>&1; then
    uuidgen | tr 'A-Z' 'a-z'
  else
    python - <<'PY'
import uuid
print(uuid.uuid4())
PY
  fi
}

cleanup() {
  local status=$?
  if [[ ${#TMP_FILES[@]} -gt 0 ]]; then
    rm -f "${TMP_FILES[@]}" 2>/dev/null || true
  fi
  return ${status}
}

trap cleanup EXIT

declare -a TMP_FILES=()

require_env TENANT_ID
require_env SUBSCRIPTION_ID
require_env RG_NAME
require_env AKS_NAME

DB_SERVER_NAME=${DB_SERVER_NAME:-}
AAD_ADMIN_UPN=($(az ad user list --query "[].id" -o tsv))

P2S_VPN_GATEWAY_NAME=${P2S_VPN_GATEWAY_NAME:-"${AKS_NAME}-p2s-gw"}
P2S_SERVER_APP_NAME=${P2S_SERVER_APP_NAME:-"${AKS_NAME}-p2s-server"}
P2S_CLIENT_APP_NAME=${P2S_CLIENT_APP_NAME:-"${AKS_NAME}-p2s-client"}
P2S_SERVER_IDENTIFIER_URI=${P2S_SERVER_IDENTIFIER_URI:-}
P2S_CLIENT_REDIRECT_URI=${P2S_CLIENT_REDIRECT_URI:-"https://login.microsoftonline.com/common/oauth2/nativeclient"}
P2S_SERVER_SECRET_NAME=${P2S_SERVER_SECRET_NAME:-"AzureVpnGatewaySecret"}
P2S_SERVER_SECRET_VALIDITY_YEARS=${P2S_SERVER_SECRET_VALIDITY_YEARS:-2}
P2S_VPN_PACKAGE_PATH=${P2S_VPN_PACKAGE_PATH:-""}

if ! az account show >/dev/null 2>&1; then
  echo "ERROR: Run 'az login' before executing this script." >&2
  exit 1
fi

az account set --subscription "${SUBSCRIPTION_ID}" >/dev/null

if ! az network vnet-gateway show --resource-group "${RG_NAME}" --name "${P2S_VPN_GATEWAY_NAME}" >/dev/null 2>&1; then
  echo "ERROR: VPN gateway ${P2S_VPN_GATEWAY_NAME} not found in resource group ${RG_NAME}." >&2
  exit 1
fi

echo "[1/6] Ensuring Azure AD server application ${P2S_SERVER_APP_NAME}"
SERVER_APP_APPID=$(az ad app list --display-name "${P2S_SERVER_APP_NAME}" --query "[0].appId" -o tsv 2>/dev/null || true)
SERVER_APP_OBJECT_ID=""
tmp_identifier_uri="api://$(generate_uuid)"
if [[ -z "${SERVER_APP_APPID}" ]]; then
  echo "Creating server application ${P2S_SERVER_APP_NAME}"
  server_json=$(az ad app create \
    --display-name "${P2S_SERVER_APP_NAME}" \
    --sign-in-audience AzureADMyOrg \
    --identifier-uris "${tmp_identifier_uri}" \
    -o json)
  SERVER_APP_APPID=$(python -c 'import json,sys; print(json.load(sys.stdin)["appId"])' <<<"${server_json}")
  SERVER_APP_OBJECT_ID=$(python -c 'import json,sys; print(json.load(sys.stdin)["id"])' <<<"${server_json}")
else
  SERVER_APP_OBJECT_ID=$(az ad app list --display-name "${P2S_SERVER_APP_NAME}" --query "[0].id" -o tsv)
  echo "Server application already exists (appId=${SERVER_APP_APPID})."
fi

existing_identifier=$(az ad app show --id "${SERVER_APP_OBJECT_ID}" --query "identifierUris[0]" -o tsv 2>/dev/null || echo "")
if [[ -z "${P2S_SERVER_IDENTIFIER_URI}" ]]; then
  P2S_SERVER_IDENTIFIER_URI=$(sanitize_identifier_uri "${existing_identifier}")
fi

if [[ -z "${P2S_SERVER_IDENTIFIER_URI}" ]]; then
  P2S_SERVER_IDENTIFIER_URI="api://${SERVER_APP_APPID}"
fi

P2S_SERVER_IDENTIFIER_URI=$(sanitize_identifier_uri "${P2S_SERVER_IDENTIFIER_URI}")
if [[ -z "${P2S_SERVER_IDENTIFIER_URI}" ]]; then
  echo "WARNING: Provided P2S_SERVER_IDENTIFIER_URI is invalid. Falling back to api://${SERVER_APP_APPID}." >&2
  P2S_SERVER_IDENTIFIER_URI="api://${SERVER_APP_APPID}"
fi

az ad sp create --id "${SERVER_APP_APPID}" >/dev/null 2>&1 || true
az ad app update --id "${SERVER_APP_OBJECT_ID}" --set "identifierUris=['${P2S_SERVER_IDENTIFIER_URI}']" >/dev/null

ensure_server_scope() {
  local api_file
  api_file=$(new_tmp_file)
  az ad app show --id "${SERVER_APP_OBJECT_ID}" --query api -o json > "${api_file}"
  VPN_SCOPE_ID=$(python - "${api_file}" <<'PY'
import json, sys, uuid
path = sys.argv[1]
with open(path) as fh:
    api = json.load(fh)
api["requestedAccessTokenVersion"] = 1
scopes = api.setdefault("oauth2PermissionScopes", [])
scope = None
for entry in scopes:
    if entry.get("value") == "user_impersonation":
        scope = entry
        break
if scope is None:
    scope = {
        "adminConsentDescription": "Allow the Azure VPN client to access the VPN gateway.",
        "adminConsentDisplayName": "Access Azure VPN gateway",
        "id": str(uuid.uuid4()),
        "isEnabled": True,
        "type": "User",
        "userConsentDescription": "Allow the Azure VPN client to sign you in.",
        "userConsentDisplayName": "Access Azure VPN gateway",
        "value": "user_impersonation"
    }
    scopes.append(scope)
with open(path, 'w') as fh:
    json.dump({"api": api}, fh)
print(scope["id"])
PY
  )
  VPN_SCOPE_ID=$(printf '%s' "${VPN_SCOPE_ID}" | tr -d '\r')
  az rest \
    --method PATCH \
    --uri "https://graph.microsoft.com/v1.0/applications/${SERVER_APP_OBJECT_ID}" \
    --headers Content-Type=application/json \
    --body @"${api_file}" >/dev/null
}

ensure_server_scope

ensure_server_pre_authorization() {
  local current_api_file patch_file
  current_api_file=$(new_tmp_file)
  patch_file=$(new_tmp_file)
  az ad app show --id "${SERVER_APP_OBJECT_ID}" --query api -o json > "${current_api_file}"
  python - "${current_api_file}" "${VPN_SCOPE_ID}" "${P2S_CLIENT_APP_NAME}" > "${patch_file}" <<'PY'
import json
import subprocess
import sys

path, scope_id, client_display = sys.argv[1:4]
azure_builtin_client = "c632b3df-fb67-4d84-bdcf-b95ad541b5c8"
with open(path) as fh:
  api = json.load(fh) or {}

known_clients = set(api.get("knownClientApplications") or [])
known_clients.add(azure_builtin_client)

pre_auth = api.get("preAuthorizedApplications") or []

def ensure_entry(app_id: str):
  if not app_id:
    return
  for entry in pre_auth:
    if entry.get("appId") == app_id:
      perms = set(entry.get("delegatedPermissionIds") or [])
      perms.add(scope_id)
      entry["delegatedPermissionIds"] = sorted(perms)
      break
  else:
    pre_auth.append({
      "appId": app_id,
      "delegatedPermissionIds": [scope_id]
    })

ensure_entry(azure_builtin_client)

client_app_id = ""
if client_display:
  try:
    client_app_id = subprocess.check_output([
      'az','ad','app','list','--display-name',client_display,'--query','[0].appId','-o','tsv'
    ]).decode().strip()
  except Exception:
    client_app_id = ""
ensure_entry(client_app_id)

payload = {
  "api": {
    "oauth2PermissionScopes": api.get("oauth2PermissionScopes") or [],
    "knownClientApplications": sorted(known_clients),
    "preAuthorizedApplications": pre_auth
  }
}
print(json.dumps(payload))
PY

  az rest \
  --method PATCH \
  --uri "https://graph.microsoft.com/v1.0/applications/${SERVER_APP_OBJECT_ID}" \
  --headers Content-Type=application/json \
  --body @"${patch_file}" >/dev/null
}

ensure_server_pre_authorization

ensure_client_app() {
  echo "[2/6] Ensuring Azure AD client application ${P2S_CLIENT_APP_NAME}"
  CLIENT_APP_APPID=$(az ad app list --display-name "${P2S_CLIENT_APP_NAME}" --query "[0].appId" -o tsv 2>/dev/null || true)
  CLIENT_APP_OBJECT_ID=""
  if [[ -z "${CLIENT_APP_APPID}" ]]; then
    echo "Creating client application ${P2S_CLIENT_APP_NAME}"
    client_json=$(az ad app create \
      --display-name "${P2S_CLIENT_APP_NAME}" \
      --sign-in-audience AzureADMyOrg \
      --public-client true \
      --public-client-redirect-uris "${P2S_CLIENT_REDIRECT_URI}" \
      -o json)
    CLIENT_APP_APPID=$(python -c 'import json,sys; print(json.load(sys.stdin)["appId"])' <<<"${client_json}")
    CLIENT_APP_OBJECT_ID=$(python -c 'import json,sys; print(json.load(sys.stdin)["id"])' <<<"${client_json}")
  else
    CLIENT_APP_OBJECT_ID=$(az ad app list --display-name "${P2S_CLIENT_APP_NAME}" --query "[0].id" -o tsv)
    echo "Client application already exists (appId=${CLIENT_APP_APPID})."
  fi
  az ad sp create --id "${CLIENT_APP_APPID}" >/dev/null 2>&1 || true
}

ensure_client_app

ensure_client_redirect() {
  if [[ -z "${P2S_CLIENT_REDIRECT_URI}" ]]; then
    return
  fi
  local public_client_file patch_file
  public_client_file=$(new_tmp_file)
  patch_file=$(new_tmp_file)
  az ad app show --id "${CLIENT_APP_OBJECT_ID}" --query publicClient -o json > "${public_client_file}"
  python - "${public_client_file}" "${P2S_CLIENT_REDIRECT_URI}" > "${patch_file}" <<'PY'
import json
import sys

path, redirect_uri = sys.argv[1], sys.argv[2]
with open(path) as fh:
    data = json.load(fh) or {}
redirects = set(data.get("redirectUris") or [])
redirects.add(redirect_uri)
payload = {"publicClient": {"redirectUris": sorted(redirects)}}
print(json.dumps(payload))
PY
  az rest \
    --method PATCH \
    --uri "https://graph.microsoft.com/v1.0/applications/${CLIENT_APP_OBJECT_ID}" \
    --headers Content-Type=application/json \
    --body @"${patch_file}" >/dev/null
}

ensure_client_redirect

configure_client_permissions() {
  echo "[3/6] Configuring delegated permissions for ${P2S_CLIENT_APP_NAME}"
  local existing_permissions permissions_file
  existing_permissions=$(new_tmp_file)
  permissions_file=$(new_tmp_file)
  az ad app show --id "${CLIENT_APP_OBJECT_ID}" --query requiredResourceAccess -o json > "${existing_permissions}"
  python - "${existing_permissions}" "${SERVER_APP_APPID}" "${VPN_SCOPE_ID}" > "${permissions_file}" <<'PY'
import json
import sys

path, server_app_id, scope_id = sys.argv[1:4]
with open(path) as fh:
    data = json.load(fh) or []

for entry in data:
    if entry.get("resourceAppId") == server_app_id:
        scopes = entry.setdefault("resourceAccess", [])
        if not any(item.get("id") == scope_id for item in scopes):
            scopes.append({"id": scope_id, "type": "Scope"})
        break
else:
    data.append({
        "resourceAppId": server_app_id,
        "resourceAccess": [{"id": scope_id, "type": "Scope"}]
    })

print(json.dumps({"requiredResourceAccess": data}))
PY
  az rest \
    --method PATCH \
    --uri "https://graph.microsoft.com/v1.0/applications/${CLIENT_APP_OBJECT_ID}" \
    --headers Content-Type=application/json \
    --body @"${permissions_file}" >/dev/null
  if ! az ad app permission add --id "${CLIENT_APP_APPID}" --api "${SERVER_APP_APPID}" --api-permissions "${VPN_SCOPE_ID}=Scope" >/dev/null 2>&1; then
    echo "Warning: unable to add delegated permission (it may already exist)." >&2
  fi
  if ! az ad app permission admin-consent --id "${CLIENT_APP_APPID}" >/dev/null 2>&1; then
    echo "Warning: admin consent was not granted automatically. Grant consent manually for ${P2S_CLIENT_APP_NAME}." >&2
  fi
}

configure_client_permissions

echo "[4/6] Creating secret ${P2S_SERVER_SECRET_NAME} for ${P2S_SERVER_APP_NAME}"
VPN_SERVER_APP_SECRET=$(az ad app credential reset \
  --id "${SERVER_APP_APPID}" \
  --display-name "${P2S_SERVER_SECRET_NAME}" \
  --years "${P2S_SERVER_SECRET_VALIDITY_YEARS}" \
  --query password -o tsv)
SECRET_EXPIRY=$(az ad app show --id "${SERVER_APP_OBJECT_ID}" --query "passwordCredentials[?displayName=='${P2S_SERVER_SECRET_NAME}'] | [-1].endDateTime" -o tsv)

AZURE_VPN_ISSUER="https://sts.windows.net/${TENANT_ID}/"
AUDIENCE="${SERVER_APP_APPID}"
AZURE_VPN_TENANT="https://login.microsoftonline.com/${TENANT_ID}"

echo "[5/6] Updating VPN gateway ${P2S_VPN_GATEWAY_NAME} for Azure AD authentication"
az network vnet-gateway update \
  --resource-group "${RG_NAME}" \
  --name "${P2S_VPN_GATEWAY_NAME}" \
  --set vpnClientConfiguration.aad_tenant="${AZURE_VPN_TENANT}" \
        vpnClientConfiguration.aad_audience="${AUDIENCE}" \
        vpnClientConfiguration.aad_issuer="${AZURE_VPN_ISSUER}" >/dev/null

aad_enabled=$(az network vnet-gateway show \
  --resource-group "${RG_NAME}" \
  --name "${P2S_VPN_GATEWAY_NAME}" \
  --query "contains(properties.vpnClientConfiguration.vpnAuthenticationTypes, 'AAD')" -o tsv 2>/dev/null || echo "false")
if [[ "${aad_enabled}" != "true" ]]; then
  az network vnet-gateway update \
    --resource-group "${RG_NAME}" \
    --name "${P2S_VPN_GATEWAY_NAME}" \
    --add vpnClientConfiguration.vpn_authentication_types AAD >/dev/null
fi

echo "[6/6] Generating AAD-enabled VPN client package"
VPN_PACKAGE_URL=$(az network vnet-gateway vpn-client generate \
  --resource-group "${RG_NAME}" \
  --name "${P2S_VPN_GATEWAY_NAME}" \
  --processor-architecture Amd64 \
  -o tsv)

if [[ -n "${P2S_VPN_PACKAGE_PATH}" ]]; then
  echo "Downloading VPN client package to ${P2S_VPN_PACKAGE_PATH}"
  curl -sSL "${VPN_PACKAGE_URL}" -o "${P2S_VPN_PACKAGE_PATH}"
fi

cat <<EOF

Azure AD applications configured:
  Server app : ${P2S_SERVER_APP_NAME}
  Server appId: ${SERVER_APP_APPID}
  Client app : ${P2S_CLIENT_APP_NAME}
  Client appId: ${CLIENT_APP_APPID}
  Scope ID   : ${VPN_SCOPE_ID}

Secret details:
  Secret name : ${P2S_SERVER_SECRET_NAME}
  Expires on  : ${SECRET_EXPIRY}
  Secret value: ${VPN_SERVER_APP_SECRET}
  NOTE: Store this secret securely; it will not be shown again.

VPN gateway configuration:
  Gateway name : ${P2S_VPN_GATEWAY_NAME}
  Audience     : ${AUDIENCE}
  Issuer       : ${AZURE_VPN_ISSUER}

VPN client package:
  SAS URL      : ${VPN_PACKAGE_URL}
EOF


curl -sSL "${VPN_PACKAGE_URL}" -o ./DOWNLOADED_VPN_PROFILE/vpn-profile.zip


verification_hint="Run a connectivity check inside the VNet (e.g., ping a private IP)."
if [[ -n "${DB_SERVER_NAME}" ]]; then
  db_user_hint="${AAD_ADMIN_UPN:-<aad-upn>}"
  verification_hint="psql --host \"${DB_SERVER_NAME}.postgres.database.azure.com\" --username \"${db_user_hint}\" --dbname postgres --command 'SELECT 1'"
fi

echo "\nNext steps:\n"
echo "1. Downloaded the zip file as ${P2S_VPN_PACKAGE_PATH} and Unzip and Import the VPN profile into Azure VPN Client.\n  "
echo "2. Connect and verify private connectivity (${verification_hint})."


