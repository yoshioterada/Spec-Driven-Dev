targetScope = 'resourceGroup'

// -----------------------------------------------------------------------------
// Global parameters
// -----------------------------------------------------------------------------
@description('Azure region for regionally scoped resources.')
param location string

@description('Azure subscription ID used by deployment scripts that run at subscription scope.')
param subscriptionId string

@description('Azure Active Directory tenant ID used for identity-enabled resources.')
param tenantId string

@description('Tags applied to all resources in this deployment.')
param tags object = {}

// -----------------------------------------------------------------------------
// Networking configuration
// -----------------------------------------------------------------------------
@description('Name of the virtual network that hosts AKS, PostgreSQL, and supporting services.')
param vnetName string

@description('CIDR address space for the virtual network (for example, 10.90.0.0/16).')
param vnetAddressPrefix string

@description('Name of the subnet dedicated to AKS worker nodes.')
param aksSubnetName string

@description('CIDR address range for the AKS subnet.')
param aksSubnetPrefix string

@description('Name of the subnet delegated to PostgreSQL Flexible Server.')
param dbSubnetName string

@description('CIDR address range for the PostgreSQL subnet.')
param dbSubnetPrefix string

@description('Whether to create the Gateway subnet used by the VPN gateway.')
param createGatewaySubnet bool = false

@description('CIDR range for the optional Gateway subnet. Ignored when createGatewaySubnet is false.')
param gatewaySubnetPrefix string = ''

@description('Private DNS zone name for the PostgreSQL private endpoint.')
param privateDnsZoneName string = 'privatelink.postgres.database.azure.com'

@description('Virtual network link name for the PostgreSQL private DNS zone.')
param privateDnsLinkName string = 'postgres-dns-link'

@description('Enable auto-registration within the private DNS link.')
param privateDnsRegistrationEnabled bool = false

// -----------------------------------------------------------------------------
// Managed identity configuration
// -----------------------------------------------------------------------------
@description('Name of the user-assigned managed identity used by workloads and scripts.')
param managedIdentityName string

// -----------------------------------------------------------------------------
// PostgreSQL Flexible Server configuration
// -----------------------------------------------------------------------------
@description('Name of the PostgreSQL Flexible Server.')
param postgresServerName string

@description('SKU name for the PostgreSQL server (for example, Standard_D2ds_v4).')
param postgresSkuName string

@description('Compute tier for the PostgreSQL server (for example, GeneralPurpose).')
param postgresTier string

@description('PostgreSQL engine version (for example, 16).')
param postgresVersion string

@description('Provisioned storage size in GiB for the PostgreSQL server.')
param postgresStorageSizeGB int = 128

@description('Enable storage auto-grow for the PostgreSQL server.')
param postgresStorageAutoGrow bool = true

@description('Backup retention period in days (7-35).')
param postgresBackupRetentionDays int = 7

@description('High availability mode (ZoneRedundant, SameZone, Disabled).')
param postgresHighAvailabilityMode string = 'ZoneRedundant'

@description('Primary availability zone for the PostgreSQL server. Leave empty for auto-selection.')
param postgresPrimaryAvailabilityZone string = ''

@description('Standby availability zone when HA is enabled. Leave empty for auto-selection.')
param postgresStandbyAvailabilityZone string = ''

@description('Administrative login name for PostgreSQL (required for creation).')
param postgresAdministratorLogin string

@description('Administrative password for the PostgreSQL server.')
@secure()
param postgresAdministratorPassword string

@description('Azure AD object ID configured as Microsoft Entra administrator for PostgreSQL.')
param aadAdministratorObjectId string

@description('Microsoft Entra principal name (UPN/service principal display name) for the database administrator.')
param aadAdministratorPrincipalName string

@description('Microsoft Entra principal type for the database administrator.')
@allowed([
  'User'
  'Group'
  'ServicePrincipal'
])
param aadAdministratorPrincipalType string = 'ServicePrincipal'

// -----------------------------------------------------------------------------
// Key Vault configuration
// -----------------------------------------------------------------------------
@description('Name of the Azure Key Vault used for secret management.')
param keyVaultName string

@description('SKU for the Key Vault (standard or premium).')
@allowed([
  'standard'
  'premium'
])
param keyVaultSkuName string = 'standard'

@description('Enable purge protection for the Key Vault.')
param keyVaultEnablePurgeProtection bool = true

@description('Soft-delete retention window for the Key Vault (7-90 days).')
param keyVaultSoftDeleteRetentionDays int = 90

@description('Public network access setting for the Key Vault.')
@allowed([
  'Enabled'
  'Disabled'
])
param keyVaultPublicNetworkAccess string = 'Enabled'

@description('Default action for Key Vault network ACLs.')
@allowed([
  'Allow'
  'Deny'
])
param keyVaultNetworkAclDefaultAction string = 'Allow'

@description('Optional list of IPv4 ranges permitted by Key Vault network ACLs.')
param keyVaultNetworkAclIpRules array = []

@description('Optional list of virtual network subnets permitted by Key Vault network ACLs.')
param keyVaultNetworkAclVirtualNetworkRules array = []

@description('Access policy entries for the Key Vault (objectId, optional applicationId, permissions).')
param keyVaultAccessPolicies array = []

// -----------------------------------------------------------------------------
// Storage account configuration
// -----------------------------------------------------------------------------
@description('Create a storage account for deployment scripts when true. When false, provide storageAccountResourceId.')
param createStorageAccount bool = false

@description('Name of the storage account to create when createStorageAccount is true.')
@maxLength(24)
param storageAccountName string = ''

@description('SKU for the storage account when createStorageAccount is true.')
@allowed([
  'Standard_LRS'
  'Standard_GRS'
  'Standard_RAGRS'
  'Standard_ZRS'
  'Premium_LRS'
  'Premium_ZRS'
])
param storageAccountSkuName string = 'Standard_LRS'

@description('Enable hierarchical namespace (Data Lake Storage Gen2) for the storage account.')
param storageAccountEnableHierarchicalNamespace bool = false

// -----------------------------------------------------------------------------
// Azure Container Registry configuration
// -----------------------------------------------------------------------------
@description('Name of the Azure Container Registry.')
param acrName string

@description('Registry SKU (Basic, Standard, Premium).')
@allowed([
  'Basic'
  'Standard'
  'Premium'
])
param acrSku string = 'Standard'

@description('Enable the admin user account on the registry.')
param acrAdminUserEnabled bool = false

@description('Public network access setting for the registry.')
@allowed([
  'Enabled'
  'Disabled'
])
param acrPublicNetworkAccess string = 'Enabled'

@description('Principals to grant AcrPull role assignments to.')
param acrPullPrincipals array = []

@description('Principals to grant AcrPush role assignments to.')
param acrPushPrincipals array = []

@description('Principals to grant AcrDelete role assignments to.')
param acrDeletePrincipals array = []

// -----------------------------------------------------------------------------
// AKS cluster configuration
// -----------------------------------------------------------------------------
@description('Name of the AKS managed cluster.')
param aksClusterName string

@description('DNS prefix for the AKS API server.')
param aksDnsPrefix string

@description('Desired Kubernetes version. Leave empty for the platform default.')
param kubernetesVersion string = ''

@description('System node pool name.')
param aksAgentPoolName string = 'default'

@description('Desired system node count.')
param aksNodeCount int = 2

@description('Virtual machine size for AKS nodes.')
param aksNodeVmSize string = 'Standard_D4s_v5'

@description('Operating system SKU for AKS nodes.')
@allowed([
  'Ubuntu'
  'CBLMariner'
])
param aksNodeOsSku string = 'Ubuntu'

@description('Maximum pods per node.')
param aksMaxPods int = 110

@description('Outbound type for AKS load balancer (loadBalancer or userDefinedRouting).')
@allowed([
  'loadBalancer'
  'userDefinedRouting'
])
param aksOutboundType string = 'loadBalancer'

@description('Network policy for AKS (azure or calico).')
@allowed([
  'azure'
  'calico'
])
param aksNetworkPolicy string = 'azure'

@description('Enable Kubernetes RBAC.')
param aksEnableRbac bool = true

@description('Enable Azure RBAC for the Kubernetes API server.')
param aksEnableAzureRbac bool = true

@description('Enable Key Vault CSI driver integration for AKS.')
param aksEnableKeyVaultCsiDriver bool = true

@description('Secret rotation polling interval for the Key Vault CSI driver (for example, 2h).')
param aksKeyVaultRotationPollInterval string = '2h'

@description('Service CIDR for the AKS cluster.')
param aksServiceCidr string = '10.0.0.0/16'

@description('Cluster DNS service IP (must fall within the service CIDR).')
param aksDnsServiceIp string = '10.0.0.10'

// -----------------------------------------------------------------------------
// Log Analytics workspace configuration
// -----------------------------------------------------------------------------
@description('Name of the Log Analytics workspace used for monitoring.')
param logAnalyticsWorkspaceName string

@description('SKU for the Log Analytics workspace.')
param logAnalyticsSkuName string = 'PerGB2018'

@description('Retention period in days for Log Analytics data (30-730).')
param logAnalyticsRetentionInDays int = 30

@description('Optional daily ingestion quota (GB). Set to 0 for unlimited.')
param logAnalyticsDailyQuotaGb int = 0

@description('Enable public network access for ingestion endpoints.')
param logAnalyticsPublicNetworkAccessForIngestion bool = true

@description('Enable public network access for query endpoints.')
param logAnalyticsPublicNetworkAccessForQuery bool = true

@description('Provision the Container Insights solution within Log Analytics.')
param logAnalyticsEnableContainerInsightsSolution bool = true

// -----------------------------------------------------------------------------
// AKS extensions (Azure Monitor + Flux)
// -----------------------------------------------------------------------------
@description('Enable Azure Monitor Container Insights on the AKS cluster.')
param enableAzureMonitor bool = true

@description('Allow minor auto-upgrades for the azuremonitor-containers extension.')
param monitorAutoUpgradeMinorVersion bool = true

@description('Release train for the azuremonitor-containers extension (Stable or Preview).')
@allowed([
  'Stable'
  'Preview'
])
param monitorReleaseTrain string = 'Stable'

@description('Pin a specific version of the azuremonitor-containers extension. Leave empty for latest.')
param monitorExtensionVersion string = ''

@description('Additional configuration settings for the azuremonitor-containers extension.')
param monitorAdditionalConfigurationSettings object = {}

@description('Protected settings for the azuremonitor-containers extension.')
@secure()
param monitorProtectedSettings object = {}

@description('Enable GitOps (Flux) on the AKS cluster.')
param enableFlux bool = true

@description('Name of the Flux configuration resource for the application manifests.')
param fluxConfigurationName string = 'auth-service'

@description('Namespace reconciled by the primary Flux kustomization.')
param fluxNamespace string = 'authentication-service'

@description('Scope for the Flux configuration (namespace or cluster).')
@allowed([
  'namespace'
  'cluster'
])
param fluxScope string = 'namespace'

@description('Git repository URL containing the AKS workload manifests.')
param fluxGitRepositoryUrl string

@description('Git branch for Flux reconciliation.')
param fluxGitBranch string = 'main'

@description('Repository path that contains the primary Flux kustomization root.')
param fluxKustomizationPath string

@description('Sync interval (seconds) for Flux reconciliation.')
param fluxSyncIntervalInSeconds int = 300

@description('Timeout (seconds) for Git operations during Flux reconciliation.')
param fluxGitTimeoutInSeconds int = 90

@description('Additional Flux kustomizations to merge into the configuration.')
param fluxAdditionalKustomizations object = {}

@description('Overrides applied to the primary Flux kustomization definition.')
param fluxPrimaryKustomizationOverrides object = {}

@description('Suspend Flux reconciliation for the primary configuration.')
param fluxSuspend bool = false

@description('Install Flux image automation controllers.')
param fluxInstallImageControllers bool = false

@description('Additional configuration settings for the Flux extension installation.')
param fluxExtensionConfigurationSettings object = {}

@description('Protected settings (for example, Git tokens) for the Flux extension installation.')
@secure()
param fluxExtensionProtectedSettings object = {}

// -----------------------------------------------------------------------------
// Redis Helm configuration via Flux
// -----------------------------------------------------------------------------
@description('Deploy Redis via a dedicated Flux configuration.')
param provisionRedisFlux bool = true

@description('Git repository URL containing the Redis Helm release manifests.')
param redisGitRepositoryUrl string = ''

@description('Repository path pointing to the Redis Helm release manifests.')
param redisGitPath string = ''

@description('Flux configuration name dedicated to Redis deployment.')
param redisFluxConfigurationName string = 'redis-helm'

@description('Namespace where the Redis Flux configuration reconciles resources.')
param redisFluxNamespace string = 'authentication-service'

@description('Scope for the Redis Flux configuration.')
@allowed([
  'namespace'
  'cluster'
])
param redisFluxScope string = 'namespace'

@description('Git branch used by the Redis Flux configuration.')
param redisFluxGitBranch string = 'main'

@description('Sync interval (seconds) for the Redis Flux configuration.')
param redisFluxSyncIntervalInSeconds int = 300

@description('Timeout (seconds) for Git operations in the Redis Flux configuration.')
param redisFluxGitTimeoutInSeconds int = 90

@description('Retry interval (seconds) for Redis Flux reconciliation backoff.')
param redisFluxRetryIntervalInSeconds int = 30

@description('Suspend reconciliation for the Redis Flux configuration.')
param redisFluxSuspend bool = false

@description('Primary kustomization overrides for the Redis Flux configuration.')
param redisFluxPrimaryKustomizationOverrides object = {}

@description('Additional kustomizations merged into the Redis Flux configuration.')
param redisFluxAdditionalKustomizations object = {}

// -----------------------------------------------------------------------------
// VPN gateway configuration
// -----------------------------------------------------------------------------
@description('Provision the point-to-site VPN gateway.')
param deployVpnGateway bool = false

@description('Name of the VPN gateway resource.')
param vpnGatewayName string = ''

@description('Name of the public IP resource attached to the VPN gateway.')
param vpnPublicIpName string = ''

@description('VPN gateway SKU (VpnGw1-VpnGw5).')
@allowed([
  'VpnGw1'
  'VpnGw2'
  'VpnGw3'
  'VpnGw4'
  'VpnGw5'
])
param vpnSkuName string = 'VpnGw1'

@description('VPN gateway generation (Generation1 or Generation2).')
@allowed([
  'Generation1'
  'Generation2'
])
param vpnGatewayGeneration string = 'Generation1'

@description('Client address prefixes (CIDR) handed out to VPN clients.')
param vpnClientAddressPrefixes array = [
  '172.16.10.0/24'
]

@description('Protocols enabled for VPN clients.')
param vpnClientProtocols array = [
  'OpenVPN'
]

@description('Enable BGP on the VPN gateway.')
param vpnEnableBgp bool = false

@description('BGP ASN for the VPN gateway when BGP is enabled.')
param vpnBgpAsn int = 0

@description('BGP peering address for the VPN gateway. Leave empty to auto-generate.')
param vpnBgpPeeringAddress string = ''

@description('Availability zones assigned to the VPN gateway public IP.')
param vpnPublicIpZones array = []

@description('Enable diagnostic settings for the VPN gateway.')
param enableVpnDiagnostics bool = true

@description('Suffix appended to the VPN diagnostic setting name.')
param vpnDiagnosticNameSuffix string = 'diag'

@description('Retention in days for VPN diagnostic logs. Set to 0 to inherit workspace defaults.')
param vpnDiagnosticRetentionInDays int = 0

@description('Diagnostic log categories to enable for the VPN gateway.')
param vpnDiagnosticLogCategories array = [
  'GatewayDiagnosticLog'
  'TunnelDiagnosticLog'
  'RouteDiagnosticLog'
  'IKEDiagnosticLog'
  'P2SDiagnosticLog'
  'BandwidthDiagnosticLog'
]

@description('Diagnostic metric categories to enable for the VPN gateway.')
param vpnDiagnosticMetricCategories array = [
  'AllMetrics'
]

// -----------------------------------------------------------------------------
// Deployment script configuration (Azure AD bootstrap)
// -----------------------------------------------------------------------------
@description('Execute the Azure AD bootstrap deployment script.')
param runAadBootstrap bool = false

@description('Deployment script resource name for Azure AD bootstrap.')
param aadScriptName string = 'aad-app-bootstrap'

@description('Existing storage account resource ID used to persist deployment script artifacts when createStorageAccount is false.')
param storageAccountResourceId string = ''

@description('Display name for the Azure AD application registration.')
param aadAppDisplayName string = ''

@description('Identifier URI for the Azure AD application. Leave empty to auto-generate.')
param aadAppIdentifierUri string = ''

@description('Default scope identifier for the Azure AD application. Leave empty for api://.../.default.')
param aadAppDefaultScope string = ''

@description('Display name for the confidential client credential generated by the script.')
param aadCredentialDisplayName string = 'auth-service-server'

@description('Validity period (years) for the confidential client credential.')
param aadCredentialValidityYears int = 1

@description('JSON payload defining requiredResourceAccess (scopes/roles).')
param aadAppRequiredResourceAccessJson string = ''

@description('Comma-separated list of web redirect URIs for the Azure AD application.')
param aadAppWebRedirectUris string = ''

@description('Optional value that forces the Azure AD script to rerun when changed.')
param aadForceUpdateTag string = ''

// -----------------------------------------------------------------------------
// Deployment script configuration (PostgreSQL initialization)
// -----------------------------------------------------------------------------
@description('Execute the database initialization deployment script.')
param runDbInitScript bool = false

@description('Deployment script resource name for database initialization.')
param dbInitScriptName string = 'dbinit-bootstrap'

@description('Subnet resource ID providing network access for the database initialization script. Leave empty to reuse the AKS subnet.')
param dbInitSubnetResourceId string = ''

@description('Logical database name ensured by the initialization script.')
param dbInitDatabaseName string = ''

@description('Schema name ensured by the initialization script.')
param dbInitSchemaName string = ''

@description('Azure AD role or identity granted ownership within the database.')
param dbInitRolePrincipalName string = ''

@description('Override for the PostgreSQL AAD resource URI (sovereign clouds). Leave empty for default.')
param dbInitAadDatabaseResource string = ''

@description('Additional SQL executed after baseline schema provisioning.')
param dbInitPostDeploymentSql string = ''

@description('Optional value that forces the database initialization script to rerun when changed.')
param dbInitForceUpdateTag string = ''

// -----------------------------------------------------------------------------
// Assertions and derived values
// -----------------------------------------------------------------------------
var resourceGroupName = resourceGroup().name
var storageAccountResourceIdForScripts = createStorageAccount ? resourceId('Microsoft.Storage/storageAccounts', storageAccountName) : storageAccountResourceId

// -----------------------------------------------------------------------------
// Module deployments
// -----------------------------------------------------------------------------
module networking 'modules/networking.bicep' = {
  name: 'networking'
  params: {
    location: location
    tags: tags
    vnetName: vnetName
    vnetAddressPrefix: vnetAddressPrefix
    aksSubnetName: aksSubnetName
    aksSubnetPrefix: aksSubnetPrefix
    dbSubnetName: dbSubnetName
    dbSubnetPrefix: dbSubnetPrefix
    createGatewaySubnet: createGatewaySubnet
    gatewaySubnetPrefix: gatewaySubnetPrefix
    privateDnsZoneName: privateDnsZoneName
    privateDnsLinkName: privateDnsLinkName
    privateDnsRegistrationEnabled: privateDnsRegistrationEnabled
  }
}

module workloadIdentity 'modules/managedIdentity.bicep' = {
  name: 'managedIdentity'
  params: {
    location: location
    identityName: managedIdentityName
    tags: tags
  }
}

module keyVault 'modules/keyVault.bicep' = {
  name: 'keyVault'
  params: {
    location: location
    keyVaultName: keyVaultName
    tenantId: tenantId
    skuName: keyVaultSkuName
    tags: tags
    enablePurgeProtection: keyVaultEnablePurgeProtection
    softDeleteRetentionDays: keyVaultSoftDeleteRetentionDays
    publicNetworkAccess: keyVaultPublicNetworkAccess
    networkAclDefaultAction: keyVaultNetworkAclDefaultAction
    networkAclIpRules: keyVaultNetworkAclIpRules
    networkAclVirtualNetworkRules: keyVaultNetworkAclVirtualNetworkRules
    accessPolicies: keyVaultAccessPolicies
  }
}

module storageAccount 'modules/storageAccount.bicep' = if (createStorageAccount) {
  name: 'storageAccount'
  params: {
    location: location
    tags: tags
    storageAccountName: storageAccountName
    skuName: storageAccountSkuName
    enableHierarchicalNamespace: storageAccountEnableHierarchicalNamespace
  }
}

module postgres 'modules/postgres-flexible.bicep' = {
  name: 'postgres'
  params: {
    location: location
    tags: tags
    serverName: postgresServerName
    tenantId: tenantId
    skuName: postgresSkuName
    tier: postgresTier
    version: postgresVersion
    storageSizeGB: postgresStorageSizeGB
    storageAutoGrow: postgresStorageAutoGrow
    backupRetentionDays: postgresBackupRetentionDays
    highAvailabilityMode: postgresHighAvailabilityMode
    availabilityZone: postgresPrimaryAvailabilityZone
    standbyAvailabilityZone: postgresStandbyAvailabilityZone
    delegatedSubnetResourceId: networking.outputs.dbSubnetId
    privateDnsZoneId: networking.outputs.privateDnsZoneId
    administratorLogin: postgresAdministratorLogin
    administratorLoginPassword: postgresAdministratorPassword
    userAssignedIdentityId: workloadIdentity.outputs.identityResourceId
    aadAdministratorObjectId: aadAdministratorObjectId
    aadAdministratorPrincipalName: aadAdministratorPrincipalName
    aadAdministratorPrincipalType: aadAdministratorPrincipalType
  }
}

module acr 'modules/acr.bicep' = {
  name: 'acr'
  params: {
    location: location
    acrName: acrName
    skuName: acrSku
    tags: tags
    adminUserEnabled: acrAdminUserEnabled
    publicNetworkAccess: acrPublicNetworkAccess
    acrPullPrincipals: acrPullPrincipals
    acrPushPrincipals: acrPushPrincipals
    acrDeletePrincipals: acrDeletePrincipals
  }
}

module aks 'modules/aks.bicep' = {
  name: 'aks'
  params: {
    location: location
    clusterName: aksClusterName
    dnsPrefix: aksDnsPrefix
    kubernetesVersion: kubernetesVersion
    agentPoolName: aksAgentPoolName
    nodeCount: aksNodeCount
    nodeVmSize: aksNodeVmSize
    nodeOsSku: aksNodeOsSku
    maxPods: aksMaxPods
    vnetSubnetId: networking.outputs.aksSubnetId
    outboundType: aksOutboundType
    networkPolicy: aksNetworkPolicy
    loadBalancerSku: 'standard'
    tags: tags
    enableRbac: aksEnableRbac
    enableAzureRbac: aksEnableAzureRbac
    enableKeyVaultCsiDriver: aksEnableKeyVaultCsiDriver
    keyVaultRotationPollInterval: aksKeyVaultRotationPollInterval
    serviceCidr: aksServiceCidr
    dnsServiceIp: aksDnsServiceIp
  }
}

module logAnalytics 'modules/logAnalyticsWorkspace.bicep' = {
  name: 'logAnalytics'
  params: {
    location: location
    workspaceName: logAnalyticsWorkspaceName
    tags: tags
    skuName: logAnalyticsSkuName
    retentionInDays: logAnalyticsRetentionInDays
    dailyQuotaGb: logAnalyticsDailyQuotaGb
    publicNetworkAccessForIngestion: logAnalyticsPublicNetworkAccessForIngestion
    publicNetworkAccessForQuery: logAnalyticsPublicNetworkAccessForQuery
    enableContainerInsightsSolution: logAnalyticsEnableContainerInsightsSolution
  }
}

module aksExtensions 'modules/aksExtensions.bicep' = {
  name: 'aksExtensions'
  dependsOn: [
    aks
  ]
  params: {
    aksClusterName: aksClusterName
    enableAzureMonitor: enableAzureMonitor
    logAnalyticsWorkspaceResourceId: logAnalytics.outputs.workspaceId
    monitorAutoUpgradeMinorVersion: monitorAutoUpgradeMinorVersion
    monitorReleaseTrain: monitorReleaseTrain
    monitorExtensionVersion: monitorExtensionVersion
    monitorAdditionalConfigurationSettings: monitorAdditionalConfigurationSettings
    monitorProtectedSettings: monitorProtectedSettings
    enableFlux: enableFlux
    fluxConfigurationName: fluxConfigurationName
    fluxNamespace: fluxNamespace
    fluxScope: fluxScope
    fluxGitRepositoryUrl: fluxGitRepositoryUrl
    fluxGitBranch: fluxGitBranch
    fluxKustomizationPath: fluxKustomizationPath
    fluxSyncIntervalInSeconds: fluxSyncIntervalInSeconds
    fluxGitTimeoutInSeconds: fluxGitTimeoutInSeconds
    fluxAdditionalKustomizations: fluxAdditionalKustomizations
    fluxPrimaryKustomizationOverrides: fluxPrimaryKustomizationOverrides
    fluxSuspend: fluxSuspend
    fluxInstallImageControllers: fluxInstallImageControllers
    fluxExtensionConfigurationSettings: fluxExtensionConfigurationSettings
    fluxExtensionProtectedSettings: fluxExtensionProtectedSettings
  }
}

module redisFlux 'modules/redisHelm.bicep' = if (provisionRedisFlux) {
  name: 'redisFlux'
  dependsOn: [
    aksExtensions
  ]
  params: {
    aksClusterName: aksClusterName
    fluxConfigurationName: redisFluxConfigurationName
    fluxNamespace: redisFluxNamespace
    fluxScope: redisFluxScope
    gitRepositoryUrl: redisGitRepositoryUrl
    gitBranch: redisFluxGitBranch
    gitPath: redisGitPath
    gitSyncIntervalInSeconds: redisFluxSyncIntervalInSeconds
    gitTimeoutInSeconds: redisFluxGitTimeoutInSeconds
    retryIntervalInSeconds: redisFluxRetryIntervalInSeconds
    suspend: redisFluxSuspend
    primaryKustomizationOverrides: redisFluxPrimaryKustomizationOverrides
    additionalKustomizations: redisFluxAdditionalKustomizations
  }
}

module vpnGateway 'modules/vpnGateway.bicep' = if (deployVpnGateway) {
  name: 'vpnGateway'
  params: {
    location: location
    gatewayName: vpnGatewayName
    publicIpName: vpnPublicIpName
    virtualNetworkId: networking.outputs.vnetId
    tags: tags
    skuName: vpnSkuName
    gatewayGeneration: vpnGatewayGeneration
    vpnType: 'RouteBased'
    vpnClientAddressPrefixes: vpnClientAddressPrefixes
    vpnClientProtocols: vpnClientProtocols
    enableBgp: vpnEnableBgp
    bgpAsn: vpnBgpAsn
    bgpPeeringAddress: vpnBgpPeeringAddress
    diagnosticNameSuffix: vpnDiagnosticNameSuffix
    logAnalyticsWorkspaceResourceId: enableVpnDiagnostics ? logAnalytics.outputs.workspaceId : ''
    diagnosticRetentionInDays: vpnDiagnosticRetentionInDays
    diagnosticLogCategories: vpnDiagnosticLogCategories
    diagnosticMetricCategories: vpnDiagnosticMetricCategories
    publicIpZones: vpnPublicIpZones
  }
}

module aadBootstrap 'modules/deployment-script-aad.bicep' = if (runAadBootstrap) {
  name: 'aadBootstrap'
  params: {
    location: location
    scriptName: aadScriptName
    managedIdentityResourceId: workloadIdentity.outputs.identityResourceId
  storageAccountResourceId: storageAccountResourceIdForScripts
    aadAppDisplayName: aadAppDisplayName
    aadAppIdentifierUri: aadAppIdentifierUri
    aadAppDefaultScope: aadAppDefaultScope
    aadCredentialDisplayName: aadCredentialDisplayName
    aadCredentialValidityYears: aadCredentialValidityYears
    aadAppRequiredResourceAccessJson: aadAppRequiredResourceAccessJson
    aadAppWebRedirectUris: aadAppWebRedirectUris
    tenantId: tenantId
    forceUpdateTag: empty(aadForceUpdateTag) ? guid(workloadIdentity.outputs.identityResourceId, aadAppDisplayName) : aadForceUpdateTag
  }
  dependsOn: createStorageAccount ? [storageAccount] : []
}

var resolvedDbInitSubnetId = empty(dbInitSubnetResourceId) ? networking.outputs.aksSubnetId : dbInitSubnetResourceId

module dbInit 'modules/deployment-script-dbinit.bicep' = if (runDbInitScript) {
  name: 'dbInit'
  params: {
    location: location
    scriptName: dbInitScriptName
    managedIdentityResourceId: workloadIdentity.outputs.identityResourceId
  storageAccountResourceId: storageAccountResourceIdForScripts
    subnetResourceId: resolvedDbInitSubnetId
    subscriptionId: subscriptionId
    postgresResourceGroupName: resourceGroupName
    postgresServerName: postgresServerName
    databaseName: dbInitDatabaseName
    databaseSchema: dbInitSchemaName
    rolePrincipalName: dbInitRolePrincipalName
    aadDatabaseResource: dbInitAadDatabaseResource
    postDeploymentSql: dbInitPostDeploymentSql
    forceUpdateTag: empty(dbInitForceUpdateTag) ? guid(postgres.outputs.serverId, dbInitDatabaseName) : dbInitForceUpdateTag
  }
  dependsOn: createStorageAccount ? [storageAccount] : []
}

// -----------------------------------------------------------------------------
// Outputs
// -----------------------------------------------------------------------------
output managedIdentityResourceId string = workloadIdentity.outputs.identityResourceId
output managedIdentityPrincipalId string = workloadIdentity.outputs.principalId
output postgresServerId string = postgres.outputs.serverId
output postgresFullyQualifiedDomainName string = postgres.outputs.fullyQualifiedDomainName
output aksClusterId string = aks.outputs.clusterId
output aksOidcIssuerUrl string = aks.outputs.oidcIssuerUrl
output keyVaultId string = keyVault.outputs.keyVaultId
output keyVaultUri string = keyVault.outputs.keyVaultUri
output logAnalyticsWorkspaceId string = logAnalytics.outputs.workspaceId
output acrId string = acr.outputs.acrId
output acrLoginServer string = acr.outputs.loginServer
output storageAccountResourceIdOutput string = storageAccountResourceIdForScripts
output redisFluxConfigurationId string = provisionRedisFlux ? redisFlux!.outputs.fluxConfigurationResourceId : ''
output vpnGatewayId string = deployVpnGateway ? vpnGateway!.outputs.vpnGatewayId : ''
output vpnGatewayPublicIpId string = deployVpnGateway ? vpnGateway!.outputs.publicIpResourceId : ''
