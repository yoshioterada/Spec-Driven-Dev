@description('Location for the PostgreSQL Flexible Server.')
param location string

@description('Tags to apply to the PostgreSQL resources.')
param tags object = {}

@description('Name of the PostgreSQL Flexible Server.')
param serverName string

@description('Azure subscription tenant ID used for Microsoft Entra integrations.')
param tenantId string

@description('SKU name for the server (e.g., Standard_D2ds_v4).')
param skuName string

@description('Tier for the server (e.g., GeneralPurpose).')
param tier string


@description('PostgreSQL version (e.g., 16).')
param version string

@description('Storage size in GiB.')
param storageSizeGB int

@description('Enable storage auto-grow.')
param storageAutoGrow bool = true

@description('Backup retention in days.')
@minValue(7)
@maxValue(35)
param backupRetentionDays int = 7

@description('High availability mode (e.g., ZoneRedundant, SameZone, Disabled).')
param highAvailabilityMode string = 'ZoneRedundant'

@description('Availability zone for the primary server. Leave empty for auto assignment.')
param availabilityZone string = ''

@description('Availability zone for the standby server when high availability is enabled.')
param standbyAvailabilityZone string = ''

@description('Delegated subnet resource ID for the server.')
param delegatedSubnetResourceId string

@description('Private DNS zone resource ID to associate with the server.')
param privateDnsZoneId string

@description('Administrator login for the server (required by platform during creation).')
@minLength(1)
param administratorLogin string

@description('Administrator login password for the server.')
@secure()
param administratorLoginPassword string

@description('User-assigned managed identity resource ID to associate with the server.')
param userAssignedIdentityId string

@description('Azure AD administrator object ID to configure on the server.')
param aadAdministratorObjectId string

@description('Azure AD administrator principal name (UPN or app display name).')
param aadAdministratorPrincipalName string

@description('Azure AD administrator principal type.')
@allowed([
  'User'
  'Group'
  'ServicePrincipal'
])
param aadAdministratorPrincipalType string = 'ServicePrincipal'

var storageAutoGrowSetting = storageAutoGrow ? 'Enabled' : 'Disabled'

resource server 'Microsoft.DBforPostgreSQL/flexibleServers@2025-06-01-preview' = {
  name: serverName
  location: location
  tags: tags
  sku: {
    name: skuName
  tier: tier
  }
  identity: {
    type: 'UserAssigned'
    userAssignedIdentities: {
      '${userAssignedIdentityId}': {}
    }
  }
  properties: {
    version: version
    availabilityZone: empty(availabilityZone) ? null : availabilityZone
    storage: {
      storageSizeGB: storageSizeGB
      autoGrow: storageAutoGrowSetting
    }
    backup: {
      backupRetentionDays: backupRetentionDays
    }
    highAvailability: {
      mode: highAvailabilityMode
      standbyAvailabilityZone: empty(standbyAvailabilityZone) ? null : standbyAvailabilityZone
    }
    network: {
      delegatedSubnetResourceId: delegatedSubnetResourceId
      privateDnsZoneArmResourceId: privateDnsZoneId
    }
    authConfig: {
      activeDirectoryAuth: 'Enabled'
      tenantId: tenantId
      passwordAuth: 'Enabled'
    }
    administratorLogin: administratorLogin
    administratorLoginPassword: administratorLoginPassword
    createMode: 'Default'
  }
}

resource aadAdministrator 'Microsoft.DBforPostgreSQL/flexibleServers/administrators@2025-06-01-preview' = if (!empty(aadAdministratorObjectId)) {
  parent: server
  name: aadAdministratorObjectId
  properties: {
    administratorType: 'ActiveDirectory'
    principalType: aadAdministratorPrincipalType
    principalName: aadAdministratorPrincipalName
    principalId: aadAdministratorObjectId
    tenantId: tenantId
  }
}

output serverId string = server.id
output fullyQualifiedDomainName string = server.properties.fullyQualifiedDomainName
output identityResourceId string = userAssignedIdentityId
