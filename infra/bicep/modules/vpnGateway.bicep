@description('Azure region for the VPN gateway resources.')
param location string

@description('Name of the virtual network gateway to create.')
param gatewayName string

@description('Name of the public IP address to associate with the gateway.')
param publicIpName string

@description('Resource ID of the virtual network that contains the GatewaySubnet.')
param virtualNetworkId string

@description('Tags to apply to all VPN gateway resources.')
param tags object = {}

@description('VPN gateway SKU (name and tier).')
@allowed([
  'VpnGw1'
  'VpnGw2'
  'VpnGw3'
  'VpnGw4'
  'VpnGw5'
])
param skuName string = 'VpnGw1'

@description('Gateway generation to deploy.')
@allowed([
  'Generation1'
  'Generation2'
])
param gatewayGeneration string = 'Generation1'

@description('VPN type for the gateway.')
@allowed([
  'PolicyBased'
  'RouteBased'
])
param vpnType string = 'RouteBased'

@description('Address prefixes handed out to VPN clients (CIDR blocks).')
param vpnClientAddressPrefixes array = [
  '172.16.10.0/24'
]

@description('Protocols enabled for VPN clients.')
param vpnClientProtocols array = [
  'OpenVPN'
]

@description('Whether to enable BGP on the gateway.')
param enableBgp bool = false

@description('Optional BGP ASN to configure when BGP is enabled. Ignored when enableBgp is false.')
@minValue(0)
param bgpAsn int = 0

@description('Optional BGP peering address on the Azure side. Ignored when enableBgp is false.')
param bgpPeeringAddress string = ''

@description('Optional diagnostic settings name suffix; the full name is derived from the gateway name.')
param diagnosticNameSuffix string = 'diag'

@description('Resource ID of the Log Analytics workspace for diagnostics. Leave empty to skip diagnostics.')
param logAnalyticsWorkspaceResourceId string = ''

@description('Retention in days for diagnostic logs. Set to 0 to inherit workspace defaults.')
@minValue(0)
param diagnosticRetentionInDays int = 0

@description('Categories to emit for diagnostic logs.')
param diagnosticLogCategories array = [
  'GatewayDiagnosticLog'
  'TunnelDiagnosticLog'
  'RouteDiagnosticLog'
  'IKEDiagnosticLog'
  'P2SDiagnosticLog'
  'BandwidthDiagnosticLog'
]

@description('Metric categories to emit.')
param diagnosticMetricCategories array = [
  'AllMetrics'
]

@description('Availability zones to pin the public IP. Provide an empty array for no zone pinning.')
param publicIpZones array = []

var gatewaySubnetId = '${virtualNetworkId}/subnets/GatewaySubnet'

resource publicIp 'Microsoft.Network/publicIPAddresses@2023-05-01' = {
  name: publicIpName
  location: location
  tags: tags
  sku: {
    name: 'Standard'
  }
  zones: publicIpZones
  properties: {
    publicIPAllocationMethod: 'Static'
    publicIPAddressVersion: 'IPv4'
  }
}

resource vpnGateway 'Microsoft.Network/virtualNetworkGateways@2023-05-01' = {
  name: gatewayName
  location: location
  tags: tags
  properties: {
    sku: {
      name: skuName
      tier: skuName
    }
    gatewayType: 'Vpn'
    vpnType: vpnType
    vpnGatewayGeneration: gatewayGeneration
    enableBgp: enableBgp
    activeActive: false
    ipConfigurations: [
      {
        name: 'vnetGatewayConfig'
        properties: {
          publicIPAddress: {
            id: publicIp.id
          }
          subnet: {
            id: gatewaySubnetId
          }
        }
      }
    ]
    vpnClientConfiguration: {
      vpnClientAddressPool: {
        addressPrefixes: vpnClientAddressPrefixes
      }
      vpnClientProtocols: vpnClientProtocols
    }
    bgpSettings: enableBgp ? {
      asn: bgpAsn == 0 ? null : bgpAsn
      bgpPeeringAddress: empty(bgpPeeringAddress) ? null : bgpPeeringAddress
    } : null
  }
}

resource vpnGatewayDiagnostics 'Microsoft.Insights/diagnosticSettings@2021-05-01-preview' = if (!empty(logAnalyticsWorkspaceResourceId)) {
  name: '${gatewayName}-${diagnosticNameSuffix}'
  scope: vpnGateway
  properties: {
    workspaceId: logAnalyticsWorkspaceResourceId
    logs: [for category in diagnosticLogCategories: {
      category: category
      enabled: true
      retentionPolicy: {
        enabled: diagnosticRetentionInDays > 0
        days: diagnosticRetentionInDays
      }
    }]
    metrics: [for category in diagnosticMetricCategories: {
      category: category
      enabled: true
      retentionPolicy: {
        enabled: diagnosticRetentionInDays > 0
        days: diagnosticRetentionInDays
      }
    }]
  }
}

output vpnGatewayId string = vpnGateway.id
output vpnGatewayName string = vpnGateway.name
output publicIpResourceId string = publicIp.id
output vpnClientAddressPool array = vpnClientAddressPrefixes
