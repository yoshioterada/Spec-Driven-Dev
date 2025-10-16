@description('Azure region for the Log Analytics workspace.')
param location string

@description('Name of the Log Analytics workspace to create.')
param workspaceName string

@description('Tags applied to all resources in this module.')
param tags object = {}

@description('Log Analytics SKU. PerGB2018 is the recommended default for production workloads.')
@allowed([
  'PerGB2018'
  'Free'
  'Standalone'
  'PerNode'
  'Standard'
  'Premium'
  'CapacityReservation'
  'Analytics'
  'PerGB2018WithDailyCap'
])
param skuName string = 'PerGB2018'

@description('Retention in days for data stored in the workspace (30-730).')
@minValue(30)
@maxValue(730)
param retentionInDays int = 30

@description('Optional daily ingestion quota in GB. Set to 0 for no cap.')
@minValue(0)
param dailyQuotaGb int = 0

@description('Enable public network access for ingestion endpoints.')
param publicNetworkAccessForIngestion bool = true

@description('Enable public network access for query endpoints.')
param publicNetworkAccessForQuery bool = true

@description('Provision the Container Insights solution linked to the workspace for Kubernetes monitoring.')
param enableContainerInsightsSolution bool = true

var workspacePropertiesBase = {
  sku: {
    name: skuName
  }
  retentionInDays: retentionInDays
  publicNetworkAccessForIngestion: publicNetworkAccessForIngestion ? 'Enabled' : 'Disabled'
  publicNetworkAccessForQuery: publicNetworkAccessForQuery ? 'Enabled' : 'Disabled'
}

var workspaceProperties = dailyQuotaGb > 0 ? union(workspacePropertiesBase, {
  workspaceCapping: {
    dailyQuotaGb: dailyQuotaGb
  }
}) : workspacePropertiesBase

resource logAnalyticsWorkspace 'Microsoft.OperationalInsights/workspaces@2022-10-01' = {
  name: workspaceName
  location: location
  tags: tags
  properties: workspaceProperties
}

resource containerInsightsSolution 'Microsoft.OperationsManagement/solutions@2015-11-01-preview' = if (enableContainerInsightsSolution) {
  name: 'ContainerInsights(${workspaceName})'
  location: location
  tags: tags
  plan: {
    name: 'ContainerInsights'
    publisher: 'Microsoft'
    product: 'OMSGallery/ContainerInsights'
    promotionCode: ''
  }
  properties: {
    workspaceResourceId: logAnalyticsWorkspace.id
  }
}

output workspaceId string = logAnalyticsWorkspace.id
output workspaceCustomerId string = logAnalyticsWorkspace.properties.customerId
output workspaceNameOutput string = logAnalyticsWorkspace.name
