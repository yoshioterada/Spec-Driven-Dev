@description('Location for the Key Vault.')
param location string

@description('Name of the Key Vault.')
param keyVaultName string

@description('Azure AD tenant ID associated with the Key Vault.')
param tenantId string

@description('Key Vault SKU name (standard or premium).')
@allowed([
  'standard'
  'premium'
])
param skuName string = 'standard'

@description('Tags to apply to the Key Vault.')
param tags object = {}

@description('Enable purge protection (strongly recommended for production).')
param enablePurgeProtection bool = true

@description('Soft-delete retention in days (7-90).')
@minValue(7)
@maxValue(90)
param softDeleteRetentionDays int = 90

@description('Public network access setting (Enabled or Disabled).')
@allowed([
  'Enabled'
  'Disabled'
])
param publicNetworkAccess string = 'Enabled'

@description('Network ACL default action (Allow or Deny).')
@allowed([
  'Allow'
  'Deny'
])
param networkAclDefaultAction string = 'Allow'

@description('Optional list of IPv4 ranges allowed via network ACLs.')
param networkAclIpRules array = []

@description('Optional list of virtual network subnet resource IDs allowed via network ACLs.')
param networkAclVirtualNetworkRules array = []

@description('Access policy definitions (objectId, optional applicationId, permissions).')
param accessPolicies array = []

resource keyVault 'Microsoft.KeyVault/vaults@2023-02-01' = {
  name: keyVaultName
  location: location
  tags: tags
  properties: {
    tenantId: tenantId
    sku: {
      family: 'A'
      name: skuName
    }
    enablePurgeProtection: enablePurgeProtection
    enabledForDeployment: false
    enabledForDiskEncryption: false
    enabledForTemplateDeployment: false
    publicNetworkAccess: publicNetworkAccess
    softDeleteRetentionInDays: softDeleteRetentionDays
    networkAcls: {
      defaultAction: networkAclDefaultAction
      bypass: 'AzureServices'
      ipRules: [for ip in networkAclIpRules: {
        value: string(ip)
      }]
      virtualNetworkRules: [for subnetId in networkAclVirtualNetworkRules: {
        id: string(subnetId)
      }]
    }
    accessPolicies: [for policy in accessPolicies: union({
      objectId: policy.objectId
      tenantId: tenantId
      permissions: {
        keys: contains(policy, 'permissions') && contains(policy.permissions, 'keys') ? policy.permissions.keys : []
        secrets: contains(policy, 'permissions') && contains(policy.permissions, 'secrets') ? policy.permissions.secrets : []
        certificates: contains(policy, 'permissions') && contains(policy.permissions, 'certificates') ? policy.permissions.certificates : []
        storage: contains(policy, 'permissions') && contains(policy.permissions, 'storage') ? policy.permissions.storage : []
      }
    }, contains(policy, 'applicationId') ? {
      applicationId: policy.applicationId
    } : {})]
  }
}

output keyVaultId string = keyVault.id
output keyVaultUri string = keyVault.properties.vaultUri
