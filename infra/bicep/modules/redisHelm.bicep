@description('Name of the existing AKS managed cluster to configure.')
param aksClusterName string

@description('Flux configuration resource name dedicated to Redis Helm deployment.')
param fluxConfigurationName string = 'redis-helm'

@description('Namespace where Flux should reconcile the Redis Helm release. Leave empty when using cluster scope.')
param fluxNamespace string = 'authentication-service'

@description('Scope for the Flux configuration (namespace or cluster).')
@allowed([
  'namespace'
  'cluster'
])
param fluxScope string = 'namespace'

@description('Git repository URL containing the Redis HelmRelease manifests or overlays.')
param gitRepositoryUrl string

@description('Git branch to reconcile.')
param gitBranch string = 'main'

@description('Repository path (relative) that holds the Redis Helm release manifests.')
param gitPath string

@description('Sync interval in seconds for Git reconciliation.')
@minValue(30)
param gitSyncIntervalInSeconds int = 300

@description('Timeout in seconds for Git operations.')
@minValue(30)
param gitTimeoutInSeconds int = 90

@description('Retry interval in seconds for kustomization reconciliation.')
@minValue(10)
param retryIntervalInSeconds int = 30

@description('Whether to suspend reconciliation of the Flux configuration.')
param suspend bool = false

@description('Optional overrides for the primary kustomization definition.')
param primaryKustomizationOverrides object = {}

@description('Optional additional kustomizations to merge into the Flux configuration.')
param additionalKustomizations object = {}

resource aks 'Microsoft.ContainerService/managedClusters@2025-07-02-preview' existing = {
  name: aksClusterName
}

var primaryKustomization = {
  name: 'redis'
  path: gitPath
  prune: true
  timeoutInSeconds: gitTimeoutInSeconds
  syncIntervalInSeconds: gitSyncIntervalInSeconds
  retryIntervalInSeconds: retryIntervalInSeconds
}

resource redisFluxConfig 'Microsoft.KubernetesConfiguration/fluxConfigurations@2023-05-01' = {
  name: fluxConfigurationName
  scope: aks
  properties: {
    namespace: fluxScope == 'namespace' ? fluxNamespace : null
    scope: fluxScope
    sourceKind: 'GitRepository'
    suspend: suspend
    gitRepository: {
      url: gitRepositoryUrl
      repositoryRef: {
        branch: gitBranch
      }
      syncIntervalInSeconds: gitSyncIntervalInSeconds
      timeoutInSeconds: gitTimeoutInSeconds
    }
    kustomizations: union({
      redis: union(primaryKustomization, primaryKustomizationOverrides)
    }, additionalKustomizations)
  }
}
output fluxConfigurationResourceId string = redisFluxConfig.id
output fluxScopeEffective string = fluxScope
output fluxNamespaceEffective string = fluxScope == 'namespace' ? fluxNamespace : ''
