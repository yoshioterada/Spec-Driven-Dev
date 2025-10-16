@description('Location for regional resources (e.g., virtual network).')
param location string

@description('Tags to apply to all networking resources.')
param tags object = {}

@description('Virtual network name.')
param vnetName string

@description('Address prefix for the virtual network (CIDR notation).')
param vnetAddressPrefix string

@description('Name of the AKS subnet.')
param aksSubnetName string

@description('Address prefix for the AKS subnet (CIDR notation).')
param aksSubnetPrefix string

@description('Name of the PostgreSQL subnet.')
param dbSubnetName string

@description('Address prefix for the PostgreSQL subnet (CIDR notation).')
param dbSubnetPrefix string

@description('Whether to create a gateway subnet.')
param createGatewaySubnet bool = false

@description('Address prefix for the optional gateway subnet (CIDR notation). Required when createGatewaySubnet is true.')
param gatewaySubnetPrefix string = ''

@description('Private DNS zone name used for Azure Database for PostgreSQL private endpoints.')
param privateDnsZoneName string = 'privatelink.postgres.database.azure.com'

@description('Virtual network link name for the PostgreSQL private DNS zone.')
param privateDnsLinkName string = 'postgres-dns-link'

@description('Whether virtual network link registration should be enabled.')
param privateDnsRegistrationEnabled bool = false

var gatewaySubnetName = 'GatewaySubnet'

resource vnet 'Microsoft.Network/virtualNetworks@2023-05-01' = {
  name: vnetName
  location: location
  tags: tags
  properties: {
    addressSpace: {
      addressPrefixes: [
        vnetAddressPrefix
      ]
    }
    subnets: concat(
      createGatewaySubnet ? [
        {
          name: gatewaySubnetName
          properties: {
            addressPrefix: gatewaySubnetPrefix
          }
        }
      ] : [],
      [
        {
          name: aksSubnetName
          properties: {
            addressPrefix: aksSubnetPrefix
            privateEndpointNetworkPolicies: 'Disabled'
          }
        }
        {
          name: dbSubnetName
          properties: {
            addressPrefix: dbSubnetPrefix
            delegations: [
              {
                name: 'postgres-delegation'
                properties: {
                  serviceName: 'Microsoft.DBforPostgreSQL/flexibleServers'
                }
              }
            ]
            privateEndpointNetworkPolicies: 'Disabled'
          }
        }
      ]
    )
  }
}

resource privateDnsZone 'Microsoft.Network/privateDnsZones@2020-06-01' = {
  name: privateDnsZoneName
  location: 'global'
  tags: tags
}

resource privateDnsZoneLink 'Microsoft.Network/privateDnsZones/virtualNetworkLinks@2020-06-01' = {
  parent: privateDnsZone
  name: privateDnsLinkName
  location: 'global'
  properties: {
    virtualNetwork: {
      id: vnet.id
    }
    registrationEnabled: privateDnsRegistrationEnabled
  }
}

output vnetId string = vnet.id
output aksSubnetId string = resourceId('Microsoft.Network/virtualNetworks/subnets', vnetName, aksSubnetName)
output dbSubnetId string = resourceId('Microsoft.Network/virtualNetworks/subnets', vnetName, dbSubnetName)
output privateDnsZoneId string = privateDnsZone.id
