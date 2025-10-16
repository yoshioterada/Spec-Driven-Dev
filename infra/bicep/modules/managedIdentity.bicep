@description('Location for the user-assigned managed identity.')
param location string

@description('Name of the user-assigned managed identity.')
param identityName string

@description('Tags to apply to the managed identity resource.')
param tags object = {}

resource identity 'Microsoft.ManagedIdentity/userAssignedIdentities@2023-01-31' = {
  name: identityName
  location: location
  tags: tags
}

output identityResourceId string = identity.id
output clientId string = identity.properties.clientId
output principalId string = identity.properties.principalId
