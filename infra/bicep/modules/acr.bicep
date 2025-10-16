@description('Location for the Azure Container Registry.')
param location string

@description('Name of the Azure Container Registry.')
param acrName string

@description('SKU for the registry (Basic, Standard, Premium).')
@allowed([
  'Basic'
  'Standard'
  'Premium'
])
param skuName string = 'Standard'

@description('Tags to apply to the registry.')
param tags object = {}

@description('Enable the admin user (not recommended for production).')
param adminUserEnabled bool = false

@description('Allow public network access to the registry.')
@allowed([
  'Enabled'
  'Disabled'
])
param publicNetworkAccess string = 'Enabled'

@description('List of principals to grant AcrPull. Each item should provide principalId and optional principalType.')
param acrPullPrincipals array = []

@description('List of principals to grant AcrPush. Each item should provide principalId and optional principalType.')
param acrPushPrincipals array = []

@description('List of principals to grant AcrDelete. Each item should provide principalId and optional principalType.')
param acrDeletePrincipals array = []

var acrPullRoleDefinitionId = subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '7f951dda-4ed3-4680-a7ca-43fe172d538d')
var acrPushRoleDefinitionId = subscriptionResourceId('Microsoft.Authorization/roleDefinitions', '8311e382-0749-4cb8-b61a-304f252e45ec')
var acrDeleteRoleDefinitionId = subscriptionResourceId('Microsoft.Authorization/roleDefinitions', 'b903aa14-9c02-4bea-a1b6-5d63b3ddf0e8')

resource acr 'Microsoft.ContainerRegistry/registries@2023-06-01-preview' = {
  name: acrName
  location: location
  tags: tags
  sku: {
    name: skuName
  }
  properties: {
    adminUserEnabled: adminUserEnabled
    publicNetworkAccess: publicNetworkAccess
    policies: {
      exportPolicy: {
        status: 'Enabled'
      }
    }
  }
}

resource acrPullAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for principal in acrPullPrincipals: {
  name: guid(acr.id, principal.principalId, 'AcrPull')
  scope: acr
  properties: {
    roleDefinitionId: acrPullRoleDefinitionId
    principalId: principal.principalId
  principalType: principal.principalType ?? 'ServicePrincipal'
  }
}]

resource acrPushAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for principal in acrPushPrincipals: {
  name: guid(acr.id, principal.principalId, 'AcrPush')
  scope: acr
  properties: {
    roleDefinitionId: acrPushRoleDefinitionId
    principalId: principal.principalId
  principalType: principal.principalType ?? 'ServicePrincipal'
  }
}]

resource acrDeleteAssignments 'Microsoft.Authorization/roleAssignments@2022-04-01' = [for principal in acrDeletePrincipals: {
  name: guid(acr.id, principal.principalId, 'AcrDelete')
  scope: acr
  properties: {
    roleDefinitionId: acrDeleteRoleDefinitionId
    principalId: principal.principalId
  principalType: principal.principalType ?? 'ServicePrincipal'
  }
}]

output acrId string = acr.id
output loginServer string = acr.properties.loginServer
