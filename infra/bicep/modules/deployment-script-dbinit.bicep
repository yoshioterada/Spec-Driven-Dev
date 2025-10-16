@description('Azure region where the deployment script will run.')
param location string

@description('Name of the deployment script resource.')
param scriptName string = 'dbinit-bootstrap'

@description('User-assigned managed identity resource ID used to execute the script.')
param managedIdentityResourceId string

@description('Existing storage account resource ID used to persist deployment script artifacts.')
param storageAccountResourceId string

@description('Subnet resource ID that provides network access to the PostgreSQL private endpoint.')
param subnetResourceId string

@description('Azure subscription ID that hosts the PostgreSQL Flexible Server.')
param subscriptionId string

@description('Resource group containing the PostgreSQL Flexible Server.')
param postgresResourceGroupName string

@description('Name of the PostgreSQL Flexible Server to initialize.')
param postgresServerName string

@description('Logical database name to create on the server if absent.')
param databaseName string

@description('Schema name to ensure exists within the logical database.')
param databaseSchema string

@description('Azure AD role/identity name that should own the database and schema.')
param rolePrincipalName string

@description('Resource URI used when requesting Azure AD access tokens for PostgreSQL. Override for sovereign clouds if needed.')
param aadDatabaseResource string = ''

@description('Optional SQL statements to execute after baseline initialization. When empty, no additional SQL is run.')
param postDeploymentSql string = ''

@description('Optional flag to force script rerun by changing this tag value.')
param forceUpdateTag string = utcNow()

var storageAccountSegments = split(storageAccountResourceId, '/')
var storageAccountResourceGroupName = storageAccountSegments[4]
var storageAccountName = storageAccountSegments[length(storageAccountSegments) - 1]

resource storageAccount 'Microsoft.Storage/storageAccounts@2023-01-01' existing = {
  scope: resourceGroup(storageAccountResourceGroupName)
  name: storageAccountName
}

var storageAccountKey = storageAccount.listKeys().keys[0].value
var containerGroupName = toLower('${scriptName}-cg')
var defaultAadResource = 'https://ossrdbms-aad.${environment().suffixes.sqlServerHostname}'

var scriptContent = '''#!/usr/bin/env bash
set -euo pipefail

log() {
  printf '[%s] %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$*"
}

fail() {
  log "ERROR: $*"
  exit 1
}

trap 'fail "Deployment script failed"' ERR

log "Starting PostgreSQL database initialization"

if ! command -v psql >/dev/null 2>&1; then
  log "postgresql-client not found. Installing via apt-get"
  export DEBIAN_FRONTEND=noninteractive
  apt-get update -y >/dev/null
  apt-get install -y postgresql-client >/dev/null
fi

log "Logging in with managed identity"
az login --identity --allow-no-subscriptions >/dev/null
az account set --subscription "${AZ_SUBSCRIPTION_ID}"

SERVER_FQDN="${POSTGRES_SERVER_NAME}.postgres.database.azure.com"
DB_HOST="${SERVER_FQDN}"
DB_PORT=5432

RESOURCE_URI="${AAD_DATABASE_RESOURCE:-${AAD_DATABASE_RESOURCE_DEFAULT}}"

log "Resolving Azure AD admin for server ${POSTGRES_SERVER_NAME}"
ADMIN_OBJECT_ID=$(az postgres flexible-server microsoft-entra-admin list \
  --resource-group "${POSTGRES_RESOURCE_GROUP}" \
  --server-name "${POSTGRES_SERVER_NAME}" \
  --query '[0].objectId' -o tsv || true)

if [[ -z "${ADMIN_OBJECT_ID}" ]]; then
  fail "No Azure AD administrator configured for server ${POSTGRES_SERVER_NAME}."
fi

PGUSER=$(az postgres flexible-server microsoft-entra-admin show \
  --resource-group "${POSTGRES_RESOURCE_GROUP}" \
  --server-name "${POSTGRES_SERVER_NAME}" \
  --object-id "${ADMIN_OBJECT_ID}" \
  --query name -o tsv)

log "Acquiring access token for Azure AD authentication"
ACCESS_TOKEN=$(az account get-access-token --resource "${RESOURCE_URI}" --query accessToken -o tsv)
if [[ -z "${ACCESS_TOKEN}" ]]; then
  fail "Failed to acquire access token for PostgreSQL."
fi
export PGPASSWORD="${ACCESS_TOKEN}"

log "Ensuring database ${DATABASE_NAME} and role ${ROLE_PRINCIPAL_NAME} exist"
psql "host=${DB_HOST} port=${DB_PORT} dbname=postgres user=${PGUSER} sslmode=require" \
  --set ON_ERROR_STOP=1 \
  -v db_name="${DATABASE_NAME}" \
  -v role_name="${ROLE_PRINCIPAL_NAME}" <<'SQL'
DO
$$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_database WHERE datname = :'db_name') THEN
    EXECUTE format('CREATE DATABASE %I', :'db_name');
  END IF;
END$$;

DO
$$
BEGIN
  IF NOT EXISTS (SELECT 1 FROM pg_roles WHERE rolname = :'role_name') THEN
    EXECUTE format('CREATE ROLE %I WITH LOGIN IN ROLE azure_ad_user', :'role_name');
  END IF;
END$$;

EXECUTE format('ALTER DATABASE %I OWNER TO %I', :'db_name', :'role_name');
SQL

log "Applying schema grants in database ${DATABASE_NAME}"
psql "host=${DB_HOST} port=${DB_PORT} dbname=${DATABASE_NAME} user=${PGUSER} sslmode=require" \
  --set ON_ERROR_STOP=1 \
  -v db_name="${DATABASE_NAME}" \
  -v schema_name="${DATABASE_SCHEMA}" \
  -v role_name="${ROLE_PRINCIPAL_NAME}" <<'SQL'
CREATE SCHEMA IF NOT EXISTS :'schema_name';

DO
$$
BEGIN
  EXECUTE format('ALTER SCHEMA %I OWNER TO %I', :'schema_name', :'role_name');
  EXECUTE format('GRANT CONNECT ON DATABASE %I TO %I', :'db_name', :'role_name');
  EXECUTE format('GRANT USAGE ON SCHEMA %I TO %I', :'schema_name', :'role_name');
  EXECUTE format('GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA %I TO %I', :'schema_name', :'role_name');
  EXECUTE format('GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA %I TO %I', :'schema_name', :'role_name');
  EXECUTE format('GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA %I TO %I', :'schema_name', :'role_name');
  EXECUTE format('ALTER DEFAULT PRIVILEGES IN SCHEMA %I GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO %I', :'schema_name', :'role_name');
  EXECUTE format('ALTER DEFAULT PRIVILEGES IN SCHEMA %I GRANT USAGE, SELECT ON SEQUENCES TO %I', :'schema_name', :'role_name');
  EXECUTE format('ALTER DEFAULT PRIVILEGES IN SCHEMA %I GRANT EXECUTE ON FUNCTIONS TO %I', :'schema_name', :'role_name');
  EXECUTE format('ALTER ROLE %I SET search_path TO %I, public', :'role_name', :'schema_name');
END$$;
SQL

if [[ -n "${POST_DEPLOYMENT_SQL}" ]]; then
  log "Executing additional post-deployment SQL statements"
  printf '%s\n' "${POST_DEPLOYMENT_SQL}" | \
    psql "host=${DB_HOST} port=${DB_PORT} dbname=${DATABASE_NAME} user=${PGUSER} sslmode=require" --set ON_ERROR_STOP=1
fi

cat <<EOF >"${AZ_SCRIPTS_OUTPUT_PATH}"
{
  "databaseName": "${DATABASE_NAME}",
  "schemaName": "${DATABASE_SCHEMA}",
  "rolePrincipal": "${ROLE_PRINCIPAL_NAME}",
  "server": "${SERVER_FQDN}",
  "loginMode": "AzureAD"
}
EOF

log "Database initialization completed successfully"
'''

resource dbInitScript 'Microsoft.Resources/deploymentScripts@2023-08-01' = {
  name: scriptName
  location: location
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${managedIdentityResourceId}': {}
    }
  }
  kind: 'AzureCLI'
  properties: {
    azCliVersion: '2.62.0'
    timeout: 'PT30M'
    retentionInterval: 'P1D'
    cleanupPreference: 'OnSuccess'
    forceUpdateTag: forceUpdateTag
    scriptContent: scriptContent
    environmentVariables: [
      {
        name: 'AZ_SUBSCRIPTION_ID'
        value: subscriptionId
      }
      {
        name: 'POSTGRES_RESOURCE_GROUP'
        value: postgresResourceGroupName
      }
      {
        name: 'POSTGRES_SERVER_NAME'
        value: postgresServerName
      }
      {
        name: 'DATABASE_NAME'
        value: databaseName
      }
      {
        name: 'DATABASE_SCHEMA'
        value: databaseSchema
      }
      {
        name: 'ROLE_PRINCIPAL_NAME'
        value: rolePrincipalName
      }
      {
        name: 'AAD_DATABASE_RESOURCE'
        value: aadDatabaseResource
      }
      {
        name: 'AAD_DATABASE_RESOURCE_DEFAULT'
        value: defaultAadResource
      }
      {
        name: 'POST_DEPLOYMENT_SQL'
        value: postDeploymentSql
      }
    ]
    storageAccountSettings: {
      storageAccountName: storageAccount.name
      storageAccountKey: storageAccountKey
    }
    containerSettings: {
      containerGroupName: containerGroupName
      subnetIds: [
        {
          id: subnetResourceId
        }
      ]
    }
  }
}

output databaseName string = dbInitScript.properties.outputs.databaseName
output schemaName string = dbInitScript.properties.outputs.schemaName
output rolePrincipal string = dbInitScript.properties.outputs.rolePrincipal
output server string = dbInitScript.properties.outputs.server
output loginMode string = dbInitScript.properties.outputs.loginMode
