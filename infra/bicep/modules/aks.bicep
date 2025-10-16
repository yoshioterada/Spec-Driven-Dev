@description('Location for the AKS cluster.')
param location string

@description('Name of the AKS managed cluster.')
param clusterName string

@description('DNS prefix for the API server FQDN.')
param dnsPrefix string

@description('Kubernetes version (leave empty to use default latest).')
param kubernetesVersion string = ''

@description('Name of the system node pool.')
param agentPoolName string = 'default'

@description('Node count for the system pool.')
@minValue(1)
param nodeCount int = 2

@description('VM size for node pool instances.')
param nodeVmSize string = 'Standard_D4s_v5'

@description('Operating system SKU for nodes (Ubuntu or CBLMariner).')
@allowed([
  'Ubuntu'
  'CBLMariner'
])
param nodeOsSku string = 'Ubuntu'

@description('Maximum pods per node.')
@minValue(30)
param maxPods int = 110

@description('Virtual network subnet resource ID for the node pool.')
param vnetSubnetId string

@description('Outbound type for the cluster load balancer.')
@allowed([
  'loadBalancer'
  'userDefinedRouting'
])
param outboundType string = 'loadBalancer'

@description('Network policy to apply (azure or calico).')
@allowed([
  'azure'
  'calico'
])
param networkPolicy string = 'azure'

@description('Load balancer SKU.')
@allowed([
  'standard'
])
param loadBalancerSku string = 'standard'

@description('Tags to apply to the AKS cluster.')
param tags object = {}

@description('Enable Kubernetes RBAC (recommended).')
param enableRbac bool = true

@description('Enable Azure RBAC for Kubernetes API.')
param enableAzureRbac bool = true

@description('Enable Azure Key Vault Secrets Provider CSI driver.')
param enableKeyVaultCsiDriver bool = true

@description('Rotation poll interval for Key Vault secrets provider (e.g., 2h).')
param keyVaultRotationPollInterval string = '2h'

@description('Service CIDR for the cluster network profile (e.g., 10.0.0.0/16).')
param serviceCidr string = '10.0.0.0/16'

@description('DNS service IP within the service CIDR.')
param dnsServiceIp string = '10.0.0.10'

resource aks 'Microsoft.ContainerService/managedClusters@2025-07-02-preview' = {
  name: clusterName
  location: location
  tags: tags
  identity: {
    type: 'SystemAssigned'
  }
  sku: {
    name: 'Base'
    tier: 'Free'
  }
  properties: {
    dnsPrefix: dnsPrefix
    kubernetesVersion: empty(kubernetesVersion) ? null : kubernetesVersion
    enableRBAC: enableRbac
    networkProfile: {
      networkPlugin: 'azure'
      networkPolicy: networkPolicy
      loadBalancerSku: loadBalancerSku
      outboundType: outboundType
      serviceCidr: serviceCidr
      dnsServiceIP: dnsServiceIp
    }
    oidcIssuerProfile: {
      enabled: true
    }
    agentPoolProfiles: [
      {
        name: agentPoolName
        count: nodeCount
        vmSize: nodeVmSize
        osType: 'Linux'
        osSKU: nodeOsSku
        mode: 'System'
        type: 'VirtualMachineScaleSets'
        enableNodePublicIP: false
        maxPods: maxPods
        vnetSubnetID: vnetSubnetId
        orchestratorVersion: empty(kubernetesVersion) ? null : kubernetesVersion
      }
    ]
    addonProfiles: enableKeyVaultCsiDriver ? {
      azureKeyvaultSecretsProvider: {
        enabled: true
        config: {
          useSecretRotation: 'true'
          rotationPollInterval: keyVaultRotationPollInterval
        }
      }
    } : {}
    autoUpgradeProfile: {
      upgradeChannel: 'none'
    }
    securityProfile: {
      workloadIdentity: {
        enabled: true
      }
    }
    aadProfile: enableAzureRbac ? {
      managed: true
      enableAzureRBAC: true
      adminGroupObjectIDs: []
    } : null
  }
}

output clusterId string = aks.id
output oidcIssuerUrl string = aks.properties.oidcIssuerProfile.issuerURL
