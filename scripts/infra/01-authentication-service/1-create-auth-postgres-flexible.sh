#!/usr/bin/env bash
set -euox pipefail

usage() {
  cat <<'EOF'
Usage: create-auth-postgres-flexible.sh

Provisions an Azure Database for PostgreSQL Flexible Server, surrounding network resources,
user-assigned managed identity, and federated credential for the authentication-service workload.

Required environment variables:
  TENANT_ID:$TENANT_ID                    Azure AD tenant ID.
  SUBSCRIPTION_ID:$SUBSCRIPTION_ID              Azure subscription ID to target.
  LOCATION:$LOCATION                     Azure region (e.g. japaneast).
  RG_NAME:$RG_NAME                      Resource group name.
  VNET_NAME:$VNET_NAME                    Virtual network name.
  AKS_SUBNET_NAME:$AKS_SUBNET_NAME              Subnet for AKS worker nodes (delegated to Microsoft.ContainerService/managedClusters).
  DB_SUBNET_NAME:$DB_SUBNET_NAME               Subnet for PostgreSQL Flexible Server (delegated to Microsoft.DBforPostgreSQL/flexibleServers).
  AKS_NAME:$AKS_NAME                     Existing AKS cluster name.
  IDENTITY_NAME:$IDENTITY_NAME                User-assigned managed identity name (will be created if missing).
  DB_SERVER_NAME:$DB_SERVER_NAME               PostgreSQL Flexible Server name (must be globally unique).
  AAD_ADMIN_UPN:$AAD_ADMIN_UPN                UPN of an Entra ID user (used for psql provisioning commands and optional object ID lookup).
  DB_NAME:$DB_NAME                      Logical database to create for the authentication service (e.g. auth_service).
  DB_SCHEMA:$DB_SCHEMA                    Schema name to grant to the managed identity (e.g. auth).

Optional environment variables:
  VNET_ADDRESS_PREFIX:$VNET_ADDRESS_PREFIX          Default 10.90.0.0/16.
  AKS_SUBNET_PREFIX:$AKS_SUBNET_PREFIX            Default 10.90.0.0/20.
  DB_SUBNET_PREFIX:$DB_SUBNET_PREFIX             Default 10.90.32.0/22.
  DB_SKU_NAME:$DB_SKU_NAME                  Default standard_d2ds_v4.
  DB_STORAGE_SIZE_GB:$DB_STORAGE_SIZE_GB           Default 128.
  DB_VERSION:$DB_VERSION                   Default 16.
  DB_TIER:$DB_TIER                      Default GeneralPurpose.
  DB_HIGH_AVAILABILITY:$DB_HIGH_AVAILABILITY         Default ZoneRedundant.
  DB_EXTENSIONS:$DB_EXTENSIONS                Default pg_stat_statements.
  FEDERATED_CREDENTIAL_NAME:$FEDERATED_CREDENTIAL_NAME    Default auth-service-federated-cred.
  AKS_NODE_COUNT:$AKS_NODE_COUNT              Default 2.
  AKS_NODE_VM_SIZE:$AKS_NODE_VM_SIZE           Default Standard_D4s_v5.
  DB_ADMIN_TYPE:$DB_ADMIN_TYPE                Default User. Accepted values: User, Group, ServicePrincipal.
  DB_ADMIN_OBJECT_ID:$DB_ADMIN_OBJECT_ID          Optional explicit Entra object ID. Required if DB_ADMIN_TYPE != User.
  DB_ADMIN_DISPLAY_NAME:$DB_ADMIN_DISPLAY_NAME      Optional display name for the administrator (defaults to AAD_ADMIN_UPN for User type).
  VPN_GATEWAY_WAIT_TIMEOUT:$VPN_GATEWAY_WAIT_TIMEOUT    Seconds to wait for VPN gateway provisioning (default 3600).
  DNS_PROPAGATION_MAX_ATTEMPTS:$DNS_PROPAGATION_MAX_ATTEMPTS  Attempts to poll for service-generated A record (default 12).
  DNS_PROPAGATION_DELAY_SECONDS:$DNS_PROPAGATION_DELAY_SECONDS Seconds between DNS propagation checks (default 10).

The script requires Azure CLI (>=2.60) plus the aks-preview and rdbms-connect extensions.
EOF
}

require_env() {
  local var_name=$1
  if [[ -z "${!var_name:-}" ]]; then
    echo "ERROR: Environment variable ${var_name} must be set" >&2
    usage
    exit 1
  fi
}

ensure_extension() {
  local extension=$1
  if ! az extension show --name "${extension}" >/dev/null 2>&1; then
    echo "Installing Azure CLI extension: ${extension}" >&2
    az extension add --name "${extension}" >/dev/null
  fi
}

retry_command() {
  local max_attempts=$1
  local sleep_seconds=$2
  shift 2
  local attempt=1
  local delay=${sleep_seconds}
  while (( attempt <= max_attempts )); do
    if "$@"; then
      return 0
    fi
    if (( attempt == max_attempts )); then
      break
    fi
    echo "Command failed (attempt ${attempt}/${max_attempts}); retrying in ${delay}s..." >&2
    sleep "${delay}"
    attempt=$((attempt + 1))
    delay=$((delay * 2))
  done
  return 1
}

require_env TENANT_ID
require_env SUBSCRIPTION_ID
require_env LOCATION
require_env RG_NAME
require_env VNET_NAME
require_env AKS_SUBNET_NAME
require_env DB_SUBNET_NAME
require_env AKS_NAME
require_env IDENTITY_NAME
require_env DB_SERVER_NAME
require_env AAD_ADMIN_UPN
require_env DB_NAME
require_env DB_SCHEMA

VNET_ADDRESS_PREFIX=${VNET_ADDRESS_PREFIX:-10.90.0.0/16}
AKS_SUBNET_PREFIX=${AKS_SUBNET_PREFIX:-10.90.0.0/20}
DB_SUBNET_PREFIX=${DB_SUBNET_PREFIX:-10.90.32.0/22}
DB_SKU_NAME=${DB_SKU_NAME:-standard_d2ds_v4}
DB_STORAGE_SIZE_GB=${DB_STORAGE_SIZE_GB:-128}
DB_VERSION=${DB_VERSION:-16}
DB_TIER=${DB_TIER:-GeneralPurpose}
DB_HIGH_AVAILABILITY=${DB_HIGH_AVAILABILITY:-ZoneRedundant}
DB_EXTENSIONS=${DB_EXTENSIONS:-pg_stat_statements}
FEDERATED_CREDENTIAL_NAME=${FEDERATED_CREDENTIAL_NAME:-auth-service-federated-cred}
WORKLOAD_IDENTITY_SUBJECT=${WORKLOAD_IDENTITY_SUBJECT:-system:serviceaccount:authentication-service:authentication-service}
AKS_NODE_COUNT=${AKS_NODE_COUNT:-2}
AKS_NODE_VM_SIZE=${AKS_NODE_VM_SIZE:-Standard_D4s_v5}
DB_ADMIN_TYPE=${DB_ADMIN_TYPE:-ServicePrincipal}
DB_ADMIN_OBJECT_ID=${DB_ADMIN_OBJECT_ID:-${DB_ADMIN_GROUP_OBJECT_ID:-}}
DB_ADMIN_DISPLAY_NAME=${DB_ADMIN_DISPLAY_NAME:-}
VPN_GATEWAY_WAIT_TIMEOUT=${VPN_GATEWAY_WAIT_TIMEOUT:-3600}
DNS_PROPAGATION_MAX_ATTEMPTS=${DNS_PROPAGATION_MAX_ATTEMPTS:-12}
DNS_PROPAGATION_DELAY_SECONDS=${DNS_PROPAGATION_DELAY_SECONDS:-10}

ROLE_ASSIGNMENT_PRINCIPAL_ID=""

# az login --tenant "${TENANT_ID}"
# az account set --subscription "${SUBSCRIPTION_ID}"

ensure_extension rdbms-connect

################################################
echo "[1/9] Ensuring resource group ${RG_NAME} in ${LOCATION}"
az group create --name "${RG_NAME}" --location "${LOCATION}" >/dev/null

#################################################
echo "[2/9] Ensuring virtual network ${VNET_NAME}"
az network vnet create \
  --name "${VNET_NAME}" \
  --resource-group "${RG_NAME}" \
  --address-prefixes "${VNET_ADDRESS_PREFIX}" \
  --location "${LOCATION}" >/dev/null

#################################################
echo "[3/9] Ensuring subnets for AKS and PostgreSQL"
az network vnet subnet create \
  --vnet-name "${VNET_NAME}" \
  --name "${AKS_SUBNET_NAME}" \
  --resource-group "${RG_NAME}" \
  --address-prefixes "${AKS_SUBNET_PREFIX}" >/dev/null

az network vnet subnet create \
  --vnet-name "${VNET_NAME}" \
  --name "${DB_SUBNET_NAME}" \
  --resource-group "${RG_NAME}" \
  --address-prefixes "${DB_SUBNET_PREFIX}" \
  --delegations Microsoft.DBforPostgreSQL/flexibleServers >/dev/null

#################################################
echo "[4/9] Configuring private DNS zone"
az network private-dns zone create \
  --name privatelink.postgres.database.azure.com \
  --resource-group "${RG_NAME}" >/dev/null || true

az network private-dns link vnet create \
  --name postgres-dns-link \
  --resource-group "${RG_NAME}" \
  --zone-name privatelink.postgres.database.azure.com \
  --virtual-network "${VNET_NAME}" \
  --registration-enabled false >/dev/null || true

#################################################
echo "[5/9] Creating PostgreSQL Flexible Server ${DB_SERVER_NAME}"
az postgres flexible-server create \
  --name "${DB_SERVER_NAME}" \
  --resource-group "${RG_NAME}" \
  --location "${LOCATION}" \
  --tier "${DB_TIER}" \
  --sku-name "${DB_SKU_NAME}" \
  --storage-size "${DB_STORAGE_SIZE_GB}" \
  --version "${DB_VERSION}" \
  --high-availability "${DB_HIGH_AVAILABILITY}" \
  --vnet "${VNET_NAME}" \
  --subnet "${DB_SUBNET_NAME}" \
  --private-dns-zone privatelink.postgres.database.azure.com \
  --storage-auto-grow Enabled \
  --yes

az postgres flexible-server parameter set \
  --name require_secure_transport \
  --resource-group "${RG_NAME}" \
  --server-name "${DB_SERVER_NAME}" \
  --value ON >/dev/null

az postgres flexible-server parameter set \
  --name azure.extensions \
  --resource-group "${RG_NAME}" \
  --server-name "${DB_SERVER_NAME}" \
  --value "${DB_EXTENSIONS}" >/dev/null

#################################################
echo "[5a/9] Ensuring private DNS record entry for ${DB_SERVER_NAME}"
DNS_ZONE_RESOURCE_ID=$(az postgres flexible-server show \
  --resource-group "${RG_NAME}" \
  --name "${DB_SERVER_NAME}" \
  --query "network.privateDnsZoneArmResourceId" -o tsv 2>/dev/null || echo "")

if [[ -n "${DNS_ZONE_RESOURCE_ID}" && "${DNS_ZONE_RESOURCE_ID}" != "null" ]]; then
  DNS_ZONE_RG=$(echo "${DNS_ZONE_RESOURCE_ID}" | cut -d'/' -f5)
  DNS_ZONE_NAME=$(echo "${DNS_ZONE_RESOURCE_ID}" | cut -d'/' -f9)
else
  DNS_ZONE_RG="${RG_NAME}"
  DNS_ZONE_NAME="privatelink.postgres.database.azure.com"
fi

DNS_RECORD_NAME="${DB_SERVER_NAME}"
if az network private-dns record-set a show \
  --resource-group "${DNS_ZONE_RG}" \
  --zone-name "${DNS_ZONE_NAME}" \
  --name "${DNS_RECORD_NAME}" >/dev/null 2>&1; then
  echo "Private DNS record ${DNS_RECORD_NAME}.${DNS_ZONE_NAME} already exists; skipping creation."
else
  echo "Waiting for service-generated private DNS A record to determine private IP..."
  SERVER_PRIVATE_IP=""
  dns_attempt=1
  while (( dns_attempt <= DNS_PROPAGATION_MAX_ATTEMPTS )); do
    SERVER_PRIVATE_IP=$(az network private-dns record-set list \
      --resource-group "${DNS_ZONE_RG}" \
      --zone-name "${DNS_ZONE_NAME}" \
      --query '[?aRecords].aRecords[].ipv4Address' -o tsv | head -n1)
    if [[ -n "${SERVER_PRIVATE_IP}" ]]; then
      break
    fi
    echo "Attempt ${dns_attempt}/${DNS_PROPAGATION_MAX_ATTEMPTS}: private IP not available yet; retrying in ${DNS_PROPAGATION_DELAY_SECONDS}s..." >&2
    sleep "${DNS_PROPAGATION_DELAY_SECONDS}"
    dns_attempt=$((dns_attempt + 1))
  done

  if [[ -z "${SERVER_PRIVATE_IP}" ]]; then
    echo "WARNING: Could not determine private IP for ${DB_SERVER_NAME}; manual DNS record creation may be required." >&2
  else
    echo "Adding private DNS record ${DNS_RECORD_NAME}.${DNS_ZONE_NAME} -> ${SERVER_PRIVATE_IP}"
    if ! retry_command 5 5 \
      az network private-dns record-set a add-record \
        --resource-group "${DNS_ZONE_RG}" \
        --zone-name "${DNS_ZONE_NAME}" \
        --record-set-name "${DNS_RECORD_NAME}" \
        --ipv4-address "${SERVER_PRIVATE_IP}" >/dev/null
    then
      echo "ERROR: Failed to add private DNS record for ${DB_SERVER_NAME}." >&2
      exit 1
    fi
  fi
fi

#################################################
echo "[6/9] Ensuring Microsoft Entra administrator"
if ! retry_command 5 5 az postgres flexible-server update \
  --resource-group "${RG_NAME}" \
  --name "${DB_SERVER_NAME}" \
  --microsoft-entra-auth Enabled >/dev/null; then
  echo "Failed to enable Microsoft Entra auth on server ${DB_SERVER_NAME} after retries." >&2
  exit 1
fi

MAX_AD_AUTH_CHECK_ATTEMPTS=${MAX_AD_AUTH_CHECK_ATTEMPTS:-5}
auth_check_attempt=1
auth_state=""
auth_tenant=""
while (( auth_check_attempt <= MAX_AD_AUTH_CHECK_ATTEMPTS )); do
  auth_state=$(az postgres flexible-server show \
    --resource-group "${RG_NAME}" \
    --name "${DB_SERVER_NAME}" \
    --query "authConfig.activeDirectoryAuth" -o tsv 2>/dev/null || echo "")
  auth_tenant=$(az postgres flexible-server show \
    --resource-group "${RG_NAME}" \
    --name "${DB_SERVER_NAME}" \
    --query "authConfig.tenantId" -o tsv 2>/dev/null || echo "")
  if [[ "${auth_state}" == "Enabled" ]]; then
    break
  fi
  echo "Microsoft Entra auth state is '${auth_state}' (attempt ${auth_check_attempt}/${MAX_AD_AUTH_CHECK_ATTEMPTS}); waiting for propagation..." >&2
  sleep $((5 * auth_check_attempt))
  auth_check_attempt=$((auth_check_attempt + 1))
done

if [[ "${auth_state}" != "Enabled" ]]; then
  echo "Warning: Microsoft Entra auth state is '${auth_state}' after ${MAX_AD_AUTH_CHECK_ATTEMPTS} attempts; continuing and letting admin creation retry." >&2
fi

if [[ -n "${auth_tenant}" && "${auth_tenant}" != "${TENANT_ID}" ]]; then
  echo "Warning: Microsoft Entra auth tenant (${auth_tenant}) differs from expected TENANT_ID (${TENANT_ID})." >&2
fi

#################################################
echo "[7/9] Ensuring AKS cluster ${AKS_NAME}"

provider_state=$(az provider show --namespace Microsoft.ContainerService --query "registrationState" -o tsv 2>/dev/null || echo "Unknown")
if [[ "${provider_state}" != "Registered" ]]; then
  echo "Registering resource provider Microsoft.ContainerService (current state: ${provider_state})." >&2
  az provider register --namespace Microsoft.ContainerService >/dev/null
  attempt=1
  while true; do
    provider_state=$(az provider show --namespace Microsoft.ContainerService --query "registrationState" -o tsv 2>/dev/null || echo "Unknown")
    if [[ "${provider_state}" == "Registered" ]]; then
      break
    fi
    if (( attempt >= 30 )); then
      echo "ERROR: Microsoft.ContainerService provider registration did not reach 'Registered' after ${attempt} attempts." >&2
      exit 1
    fi
    echo "Microsoft.ContainerService provider state is '${provider_state}' (attempt ${attempt}/30); waiting 10s..." >&2
    sleep 10
    attempt=$((attempt + 1))
  done
fi

echo "Microsoft.ContainerService provider state is '${provider_state}'."

AKS_SUBNET_ID=$(az network vnet subnet show \
  --resource-group "${RG_NAME}" \
  --vnet-name "${VNET_NAME}" \
  --name "${AKS_SUBNET_NAME}" \
  --query id -o tsv)

aks_delegations=$(az network vnet subnet show \
  --resource-group "${RG_NAME}" \
  --vnet-name "${VNET_NAME}" \
  --name "${AKS_SUBNET_NAME}" \
  --query 'delegations[].serviceName' -o tsv 2>/dev/null || true)

if [[ -n "${aks_delegations}" ]]; then
  if grep -q "Microsoft.ContainerService/managedClusters" <<< "${aks_delegations}"; then
    echo "Removing Microsoft.ContainerService/managedClusters delegation from AKS subnet ${AKS_SUBNET_NAME}." >&2
    az network vnet subnet update \
      --resource-group "${RG_NAME}" \
      --vnet-name "${VNET_NAME}" \
      --name "${AKS_SUBNET_NAME}" \
      --remove delegations >/dev/null
    AKS_SUBNET_ID=$(az network vnet subnet show \
      --resource-group "${RG_NAME}" \
      --vnet-name "${VNET_NAME}" \
      --name "${AKS_SUBNET_NAME}" \
      --query id -o tsv)
  fi
fi

if ! az aks show --resource-group "${RG_NAME}" --name "${AKS_NAME}" >/dev/null 2>&1; then
  echo "Creating AKS cluster ${AKS_NAME}."
  if ! az aks create \
    --resource-group "${RG_NAME}" \
    --name "${AKS_NAME}" \
    --location "${LOCATION}" \
    --enable-managed-identity \
    --enable-oidc-issuer \
    --enable-workload-identity \
    --network-plugin azure \
    --vnet-subnet-id "${AKS_SUBNET_ID}" \
    --nodepool-name default \
    --node-count "${AKS_NODE_COUNT}" \
    --node-vm-size "${AKS_NODE_VM_SIZE}" \
    --generate-ssh-keys \
    --ssh-access disabled >/dev/null; then
    echo "ERROR: Failed to create AKS cluster ${AKS_NAME}." >&2
    exit 1
  fi
else
  echo "AKS cluster ${AKS_NAME} already exists; skipping creation."
fi

#################################################
echo "[8/9] Creating user-assigned managed identity ${IDENTITY_NAME}"
az identity create \
  --name "${IDENTITY_NAME}" \
  --resource-group "${RG_NAME}" \
  --location "${LOCATION}" >/dev/null || true

IDENTITY_CLIENT_ID=$(az identity show -g "${RG_NAME}" -n "${IDENTITY_NAME}" --query clientId -o tsv)
IDENTITY_PRINCIPAL_ID=$(az identity show -g "${RG_NAME}" -n "${IDENTITY_NAME}" --query principalId -o tsv)

az aks update \
  --resource-group "${RG_NAME}" \
  --name "${AKS_NAME}" \
  --enable-oidc-issuer \
  --enable-workload-identity >/dev/null

OIDC_ISSUER=$(az aks show -g "${RG_NAME}" -n "${AKS_NAME}" --query "oidcIssuerProfile.issuerUrl" -o tsv)

az identity federated-credential create \
  --name "${FEDERATED_CREDENTIAL_NAME}" \
  --identity-name "${IDENTITY_NAME}" \
  --resource-group "${RG_NAME}" \
  --issuer "${OIDC_ISSUER}" \
  --subject "${WORKLOAD_IDENTITY_SUBJECT}" \
  --audience api://AzureADTokenExchange >/dev/null || true

cat <<EOF
Managed identity client ID: ${IDENTITY_CLIENT_ID}
Managed identity principal ID: ${IDENTITY_PRINCIPAL_ID}
OIDC issuer: ${OIDC_ISSUER}
EOF

IDENTITY_RESOURCE_ID=$(az identity show -g "${RG_NAME}" -n "${IDENTITY_NAME}" --query id -o tsv)

echo "[8a/9] Assigning user-assigned managed identity to PostgreSQL Flexible Server"
if [[ -z "${IDENTITY_RESOURCE_ID}" ]]; then
  echo "ERROR: Unable to resolve resource ID for managed identity ${IDENTITY_NAME}" >&2
  exit 1
fi

retry_command 5 5 az postgres flexible-server identity assign \
  --resource-group "${RG_NAME}" \
  --name "${DB_SERVER_NAME}" \
  --identity "${IDENTITY_RESOURCE_ID}" >/dev/null

DB_ADMIN_OBJECT_ID=${DB_ADMIN_OBJECT_ID:-${IDENTITY_PRINCIPAL_ID}}
DB_ADMIN_DISPLAY_NAME=${DB_ADMIN_DISPLAY_NAME:-${IDENTITY_NAME}}
DB_ADMIN_TYPE=${DB_ADMIN_TYPE:-ServicePrincipal}

if [[ -z "${DB_ADMIN_OBJECT_ID}" ]]; then
  echo "ERROR: Unable to determine object ID for managed identity administrator." >&2
  exit 1
fi

echo "[8b/9] Configuring Microsoft Entra administrator (${DB_ADMIN_DISPLAY_NAME})"
existing_admin_ids=$(az postgres flexible-server microsoft-entra-admin list \
  --resource-group "${RG_NAME}" \
  --server-name "${DB_SERVER_NAME}" \
  --query '[].objectId' -o tsv 2>/dev/null || true)

admin_already_configured=false
if [[ -n "${existing_admin_ids}" ]]; then
  while IFS= read -r existing_oid; do
    [[ -z "${existing_oid}" ]] && continue
    if [[ "${existing_oid}" == "${DB_ADMIN_OBJECT_ID}" ]]; then
      echo "Managed identity already registered as Microsoft Entra administrator." >&2
      admin_already_configured=true
      break
    fi
    echo "Removing non-matching Microsoft Entra administrator (objectId=${existing_oid})." >&2
    retry_command 5 5 az postgres flexible-server microsoft-entra-admin delete \
      --resource-group "${RG_NAME}" \
      --server-name "${DB_SERVER_NAME}" \
      --object-id "${existing_oid}" >/dev/null || true
  done <<< "${existing_admin_ids}"
fi

if [[ "${admin_already_configured}" != "true" ]]; then
  if ! retry_command 5 5 az postgres flexible-server microsoft-entra-admin create \
    --resource-group "${RG_NAME}" \
    --server-name "${DB_SERVER_NAME}" \
    --display-name "${DB_ADMIN_DISPLAY_NAME}" \
    --object-id "${DB_ADMIN_OBJECT_ID}" \
    --type "${DB_ADMIN_TYPE}" >/dev/null; then
    echo "Failed to configure managed identity as Microsoft Entra administrator." >&2
    exit 1
  fi
fi

MAX_ADMIN_CONFIRM_ATTEMPTS=${MAX_ADMIN_CONFIRM_ATTEMPTS:-12}
admin_confirm_attempt=1
while (( admin_confirm_attempt <= MAX_ADMIN_CONFIRM_ATTEMPTS )); do
  admin_state=$(az postgres flexible-server microsoft-entra-admin show \
    --resource-group "${RG_NAME}" \
    --server-name "${DB_SERVER_NAME}" \
    --object-id "${DB_ADMIN_OBJECT_ID}" \
    --query objectId -o tsv 2>/dev/null || true)
  if [[ "${admin_state}" == "${DB_ADMIN_OBJECT_ID}" ]]; then
    echo "Managed identity administrator confirmed after ${admin_confirm_attempt} attempt(s)."
    break
  fi
  if (( admin_confirm_attempt == MAX_ADMIN_CONFIRM_ATTEMPTS )); then
    echo "ERROR: Managed identity administrator did not appear after ${admin_confirm_attempt} attempts." >&2
    exit 1
  fi
  echo "Waiting for managed identity administrator to become available (attempt ${admin_confirm_attempt}/${MAX_ADMIN_CONFIRM_ATTEMPTS})..." >&2
  sleep 10
  admin_confirm_attempt=$((admin_confirm_attempt + 1))
done

#################################################
echo "[8/9] Additional step: VPN into the VNet and ensure connectivity to the PostgreSQL Flexible Server before proceeding."

az network vnet show --resource-group "$RG_NAME" --name "$VNET_NAME" --query "{addressSpace:addressSpace.addressPrefixes, subnets:subnets[].{name:name, prefix:addressPrefix}}"
az network vnet subnet create --resource-group "$RG_NAME" --vnet-name "$VNET_NAME" --name GatewaySubnet --address-prefixes 10.90.48.0/27
az network vnet subnet show --resource-group "$RG_NAME" --vnet-name "$VNET_NAME" --name GatewaySubnet
az network public-ip create --resource-group "$RG_NAME" --name "${AKS_NAME}-vpn-pip" --sku Standard --allocation-method Static
sleep 15
if [[ -z "${ROLE_ASSIGNMENT_PRINCIPAL_ID}" ]]; then
  ROLE_ASSIGNMENT_PRINCIPAL_ID=$(az ad signed-in-user show --query id -o tsv 2>/dev/null || echo "")
fi
if [[ -z "${ROLE_ASSIGNMENT_PRINCIPAL_ID}" && -n "${AAD_ADMIN_UPN}" ]]; then
  ROLE_ASSIGNMENT_PRINCIPAL_ID=$(az ad user show --id "${AAD_ADMIN_UPN}" --query id -o tsv 2>/dev/null || echo "")
fi
if [[ -n "${ROLE_ASSIGNMENT_PRINCIPAL_ID}" ]]; then
  az role assignment create --assignee "${ROLE_ASSIGNMENT_PRINCIPAL_ID}" --role "Network Contributor" --scope "$(az group show -g "$RG_NAME" --query id -o tsv)"
else
  echo "Warning: Unable to determine principal for Network Contributor role assignment; skip manual step." >&2
fi

echo "Provisioning the VPN gateway typically takes 30-40 minutes. Please wait..."
az network vnet-gateway create --resource-group "$RG_NAME" --name "${AKS_NAME}-p2s-gw" --public-ip-address "${AKS_NAME}-vpn-pip" --vnet "$VNET_NAME" --gateway-type Vpn --vpn-type RouteBased --sku VpnGw1
az network vnet-gateway update --resource-group "$RG_NAME" --name "${AKS_NAME}-p2s-gw" --address-prefixes "172.16.10.0/24" --client-protocol OpenVPN

echo "Finished Script Execution. Next steps:"
echo ""
echo "  1. Run scripts/infra/configure-p2s-vpn-aad.sh (reuse the same environment variables) to register Azure AD server/client applications, configure the VPN gateway, and regenerate the Azure VPN client package."
echo "  2. Import the downloaded VPN profile into Azure VPN Client, connect, and verify access to ${DB_SERVER_NAME}.postgres.database.azure.com (psql --host "${DB_SERVER_NAME}.postgres.database.azure.com" --username "${AAD_ADMIN_UPN}" --dbname postgres --command 'SELECT 1')."

