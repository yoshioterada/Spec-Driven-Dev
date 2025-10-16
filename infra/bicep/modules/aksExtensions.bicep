// Module: aksExtensions
// Purpose: Attach Azure Monitor Container Insights and Flux GitOps configuration to an existing AKS cluster.

@description('Name of the existing AKS managed cluster in the current resource group.')
param aksClusterName string


@description('Flag to enable the Azure Monitor Container Insights extension for the cluster.')
param enableAzureMonitor bool = true

@description('Resource ID of the Log Analytics workspace that stores Container Insights data.')
param logAnalyticsWorkspaceResourceId string

@description('Determines whether the azuremonitor-containers extension should auto-upgrade to the latest minor version.')
param monitorAutoUpgradeMinorVersion bool = true

@description('Release train for the azuremonitor-containers extension (Stable, Preview).')
@allowed([
  'Stable'
  'Preview'
])
param monitorReleaseTrain string = 'Stable'

@description('Optional version pin for the azuremonitor-containers extension. Leave empty to use the latest.')
param monitorExtensionVersion string = ''

@description('Custom configuration settings for the azuremonitor-containers extension.')
param monitorAdditionalConfigurationSettings object = {}

@description('Custom protected settings for the azuremonitor-containers extension (values remain encrypted in deployment history).')
@secure()
param monitorProtectedSettings object = {}

@description('Enable GitOps Flux configuration on the cluster.')
param enableFlux bool = true

@description('Name of the Flux configuration resource.')
param fluxConfigurationName string = 'auth-service'

@description('Namespace where the Flux configuration applies the manifests. Set to an empty string for cluster-scoped configuration.')
param fluxNamespace string = 'authentication-service'

@description('Flux configuration scope. Use "namespace" for namespace-scoped resources or "cluster" for cluster-wide reconciliation.')
@allowed([
  'namespace'
  'cluster'
])
param fluxScope string = 'namespace'

@description('Git repository URL that contains the Flux manifests.')
param fluxGitRepositoryUrl string

@description('Git branch to reconcile. Defaults to main.')
param fluxGitBranch string = 'main'

@description('Path within the Git repository that contains the Kustomization root.')
param fluxKustomizationPath string

@description('Sync interval (seconds) for the Git repository reconciliation.')
param fluxSyncIntervalInSeconds int = 300

@description('Timeout (seconds) for Git operations during reconciliation.')
param fluxGitTimeoutInSeconds int = 90

@description('Optional map of additional Flux kustomizations keyed by name.')
param fluxAdditionalKustomizations object = {}

@description('Optional map of additional values to merge into the primary Flux kustomization specification.')
param fluxPrimaryKustomizationOverrides object = {}

@description('Whether to suspend reconciliation. Set to true for one-off bootstraps.')
param fluxSuspend bool = false

@description('Enable deployment of image automation controllers for Flux (image-automation, image-reflector).')
param fluxInstallImageControllers bool = false

@description('Custom configuration settings for the Flux extension installation.')
param fluxExtensionConfigurationSettings object = {}

@description('Protected settings for the Flux extension (for example, Git tokens).')
@secure()
param fluxExtensionProtectedSettings object = {}

resource aks 'Microsoft.ContainerService/managedClusters@2025-07-02-preview' existing = {
  name: aksClusterName
}

var monitorConfigurationSettingsFinal = union({
  logAnalyticsWorkspaceResourceID: logAnalyticsWorkspaceResourceId
  'amalogs.useAADAuth': 'true'
}, monitorAdditionalConfigurationSettings)

var fluxPrimaryKustomization = {
  name: 'primary'
  path: fluxKustomizationPath
  prune: true
  retryIntervalInSeconds: 30
  syncIntervalInSeconds: fluxSyncIntervalInSeconds
  timeoutInSeconds: fluxGitTimeoutInSeconds
}

resource monitorExtension 'Microsoft.KubernetesConfiguration/extensions@2023-05-01' = if (enableAzureMonitor) {
  name: 'azuremonitor-containers'
  scope: aks
  properties: {
    extensionType: 'microsoft.azuremonitor.containers'
    autoUpgradeMinorVersion: monitorAutoUpgradeMinorVersion
    releaseTrain: monitorReleaseTrain
    version: empty(monitorExtensionVersion) ? null : monitorExtensionVersion
    configurationSettings: monitorConfigurationSettingsFinal
    configurationProtectedSettings: monitorProtectedSettings
  }
}

resource fluxExtension 'Microsoft.KubernetesConfiguration/extensions@2023-05-01' = if (enableFlux) {
  name: 'microsoft.flux'
  scope: aks
  properties: {
    extensionType: 'microsoft.flux'
    autoUpgradeMinorVersion: true
    releaseTrain: 'Stable'
    version: null
    configurationSettings: union({
      'microsoft.flux.installationMode': 'managed'
      'microsoft.flux.enableHelmController': 'true'
      'microsoft.flux.enableImageAutomationController': fluxInstallImageControllers ? 'true' : 'false'
    }, fluxExtensionConfigurationSettings)
    configurationProtectedSettings: fluxExtensionProtectedSettings
  }
}

resource fluxConfiguration 'Microsoft.KubernetesConfiguration/fluxConfigurations@2023-05-01' = if (enableFlux) {
  name: fluxConfigurationName
  scope: aks
  properties: {
    namespace: fluxScope == 'namespace' ? fluxNamespace : null
    scope: fluxScope
    sourceKind: 'GitRepository'
    suspend: fluxSuspend
    gitRepository: {
      url: fluxGitRepositoryUrl
      repositoryRef: {
        branch: fluxGitBranch
      }
      syncIntervalInSeconds: fluxSyncIntervalInSeconds
      timeoutInSeconds: fluxGitTimeoutInSeconds
    }
    kustomizations: union({
      primary: union(fluxPrimaryKustomization, fluxPrimaryKustomizationOverrides)
    }, fluxAdditionalKustomizations)
  }
  dependsOn: [
    fluxExtension
  ]
}

output azureMonitorExtensionName string = enableAzureMonitor ? monitorExtension.name : ''
output fluxConfigurationResourceId string = enableFlux ? fluxConfiguration.id : ''
