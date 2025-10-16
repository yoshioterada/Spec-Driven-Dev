@description('Azure region where the deployment script will run.')
param location string

@description('Name of the deployment script resource.')
param scriptName string = 'aad-app-bootstrap'

@description('User-assigned managed identity resource ID used to execute the script with Microsoft Graph permissions.')
param managedIdentityResourceId string

@description('Existing storage account resource ID used to persist deployment script artifacts.')
param storageAccountResourceId string

@description('AAD application display name to create or update.')
param aadAppDisplayName string

@description('Desired identifier URI for the application. Leave empty to auto-generate api://<tenantId>/<displayName>.')
param aadAppIdentifierUri string = ''

@description('Optional audience/Scope used to populate default scope output. Defaults to identifier URI plus /.default when not provided.')
param aadAppDefaultScope string = ''

@description('Display name for the confidential client credential to be generated.')
param aadCredentialDisplayName string = 'auth-service-server'

@description('Validity period, in years, for the generated confidential client credential.')
@minValue(1)
@maxValue(3)
param aadCredentialValidityYears int = 1

@description('Optional JSON array for requiredResourceAccess definition (scopes/roles). Provide as string to avoid complex object serialization issues.')
param aadAppRequiredResourceAccessJson string = ''

@description('Optional comma-separated list of web redirect URIs to configure on the application.')
param aadAppWebRedirectUris string = ''

@description('Azure Tenant ID that hosts the Azure AD application.')
param tenantId string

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

var scriptContent = '''#!/usr/bin/env bash
set -euo pipefail

log() {
  printf '[%s] %s\n' "$(date -u '+%Y-%m-%dT%H:%M:%SZ')" "$*"
}

trap 'log "Script failed"' ERR

log "Starting Azure AD application bootstrap"
log "Logging in with managed identity"
az login --identity --allow-no-subscriptions >/dev/null

DISPLAY_NAME="${AAD_APP_DISPLAY_NAME}"
IDENTIFIER_URI="${AAD_APP_IDENTIFIER_URI}"
DEFAULT_SCOPE="${AAD_APP_DEFAULT_SCOPE}"
SECRET_NAME="${AAD_CREDENTIAL_DISPLAY_NAME}"
SECRET_YEARS="${AAD_CREDENTIAL_VALIDITY_YEARS}"
REQUIRED_ACCESS_JSON="${AAD_APP_REQUIRED_RESOURCE_ACCESS_JSON}"  # JSON text, may be empty
REDIRECT_URIS="${AAD_APP_WEB_REDIRECT_URIS}"  # comma-separated list
TENANT_ID="${TENANT_ID}"

if [[ -z "${IDENTIFIER_URI}" ]]; then
  SAFE_NAME=${DISPLAY_NAME// /-}
  IDENTIFIER_URI="api://${TENANT_ID}/${SAFE_NAME,,}"
  log "Identifier URI not supplied. Using fallback ${IDENTIFIER_URI}"
fi

if [[ -z "${DEFAULT_SCOPE}" ]]; then
  DEFAULT_SCOPE="${IDENTIFIER_URI%/.default}/.default"
fi

log "Resolving existing application"
APP_ID=$(az ad app list --display-name "${DISPLAY_NAME}" --query '[0].appId' -o tsv || true)
if [[ -z "${APP_ID}" ]]; then
  log "No existing application found. Creating new registration"
  APP_ID=$(az ad app create --display-name "${DISPLAY_NAME}" --sign-in-audience AzureADMyOrg --identifier-uris "${IDENTIFIER_URI}" --query appId -o tsv)
else
  log "Application already exists (appId=${APP_ID}). Ensuring identifier URI is present"
  az ad app update --id "${APP_ID}" --identifier-uris "${IDENTIFIER_URI}" >/dev/null
fi

if [[ -n "${REQUIRED_ACCESS_JSON}" ]]; then
  log "Applying requiredResourceAccess definition"
  tmp_req=$(mktemp)
  printf '%s' "${REQUIRED_ACCESS_JSON}" >"${tmp_req}"
  az ad app update --id "${APP_ID}" --required-resource-accesses @"${tmp_req}" >/dev/null
fi

if [[ -n "${REDIRECT_URIS}" ]]; then
  log "Updating web redirect URIs"
  IFS=',' read -ra redirect_array <<<"${REDIRECT_URIS}"
  az ad app update --id "${APP_ID}" --web-redirect-uris "${redirect_array[@]}" >/dev/null
fi

log "Ensuring client secret ${SECRET_NAME} valid for ${SECRET_YEARS} year(s)"
CLIENT_SECRET=$(az ad app credential reset --id "${APP_ID}" --display-name "${SECRET_NAME}" --years "${SECRET_YEARS}" --query password -o tsv)

OBJECT_ID=$(az ad app show --id "${APP_ID}" --query id -o tsv)
log "Application provisioning complete (objectId=${OBJECT_ID})"

cat <<EOF >"${AZ_SCRIPTS_OUTPUT_PATH}"
{
  "appId": "${APP_ID}",
  "clientSecret": "${CLIENT_SECRET}",
  "identifierUri": "${IDENTIFIER_URI}",
  "defaultScope": "${DEFAULT_SCOPE}",
  "objectId": "${OBJECT_ID}",
  "displayName": "${DISPLAY_NAME}"
}
EOF

log "Bootstrap script finished successfully"
'''

resource aadAppScript 'Microsoft.Resources/deploymentScripts@2023-08-01' = {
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
        name: 'AAD_APP_DISPLAY_NAME'
        value: aadAppDisplayName
      }
      {
        name: 'AAD_APP_IDENTIFIER_URI'
        value: aadAppIdentifierUri
      }
      {
        name: 'AAD_APP_DEFAULT_SCOPE'
        value: aadAppDefaultScope
      }
      {
        name: 'AAD_CREDENTIAL_DISPLAY_NAME'
        value: aadCredentialDisplayName
      }
      {
        name: 'AAD_CREDENTIAL_VALIDITY_YEARS'
        value: string(aadCredentialValidityYears)
      }
      {
        name: 'AAD_APP_REQUIRED_RESOURCE_ACCESS_JSON'
        value: aadAppRequiredResourceAccessJson
      }
      {
        name: 'AAD_APP_WEB_REDIRECT_URIS'
        value: aadAppWebRedirectUris
      }
      {
        name: 'TENANT_ID'
        value: tenantId
      }
    ]
    storageAccountSettings: {
      storageAccountName: storageAccount.name
      storageAccountKey: storageAccountKey
    }
  }
}

output appId string = aadAppScript.properties.outputs.appId
@secure()
output clientSecret string = aadAppScript.properties.outputs.clientSecret
output identifierUri string = aadAppScript.properties.outputs.identifierUri
output defaultScope string = aadAppScript.properties.outputs.defaultScope
output objectId string = aadAppScript.properties.outputs.objectId
output displayName string = aadAppScript.properties.outputs.displayName
