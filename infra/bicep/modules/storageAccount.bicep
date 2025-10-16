@description('Name of the storage account to create.')
@minLength(3)
@maxLength(24)
param storageAccountName string

@description('Azure region where the storage account will be deployed.')
param location string

@description('Tags applied to the storage account.')
param tags object = {}

@description('SKU for the storage account.')
@allowed([
  'Standard_LRS'
  'Standard_GRS'
  'Standard_RAGRS'
  'Standard_ZRS'
  'Premium_LRS'
  'Premium_ZRS'
])
param skuName string = 'Standard_LRS'

@description('Allow blob public access on the storage account.')
param allowBlobPublicAccess bool = false

@description('Specify whether shared key access is permitted.')
param allowSharedKeyAccess bool = true

@description('Minimum TLS version enforced for the storage account.')
@allowed([
  'TLS1_0'
  'TLS1_1'
  'TLS1_2'
])
param minimumTlsVersion string = 'TLS1_2'

@description('Enable hierarchical namespace (Data Lake Storage Gen2).')
param enableHierarchicalNamespace bool = false

resource storageAccount 'Microsoft.Storage/storageAccounts@2023-05-01' = {
  name: storageAccountName
  location: location
  tags: tags
  sku: {
    name: skuName
  }
  kind: 'StorageV2'
  properties: {
    allowBlobPublicAccess: allowBlobPublicAccess
    allowSharedKeyAccess: allowSharedKeyAccess
    supportsHttpsTrafficOnly: true
    minimumTlsVersion: minimumTlsVersion
    encryption: {
      services: {
        blob: {
          enabled: true
        }
        file: {
          enabled: true
        }
      }
      keySource: 'Microsoft.Storage'
    }
    isHnsEnabled: enableHierarchicalNamespace
    accessTier: 'Hot'
  }
}

output storageAccountResourceId string = storageAccount.id
output storageAccountName string = storageAccount.name
output primaryBlobEndpoint string = storageAccount.properties.primaryEndpoints.blob
