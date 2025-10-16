# Authentication Service Infrastructure (Bicep)

This directory contains the declarative Azure infrastructure for the Ski Shop authentication service. All resources previously provisioned via shell scripts (`scripts/infra/1-4`) are modeled as Bicep modules and composed through `main.bicep`.

## Prerequisites

Before deploying, ensure the following:

- **Azure CLI 2.61+** with the Bicep CLI component installed (`az bicep upgrade`).
- **Azure subscription access** with the ability to create resource-group scoped resources (Owner or Contributor + User Access Administrator) and assign Microsoft Entra administrators to PostgreSQL.
- **Microsoft Graph permissions** for the automation identity if you plan to run the Azure AD bootstrap script (requires `Application.ReadWrite.All` and `AppRoleAssignment.ReadWrite.All`).
- **Storage account for deployment scripts**. `deployment-script-aad.bicep` and `deployment-script-dbinit.bicep` require a storage account in the target subscription to persist script artifacts. Set `createStorageAccount=true` (with a globally unique `storageAccountName`) to let the template provision one, or supply an existing resource ID via `storageAccountResourceId`.
- **Flux Git repository access**. The AKS GitOps integration assumes read access to `https://github.com/yoterada/Spec-Driven-Dev.git` (update if you fork).

## Directory layout

```text
infra/bicep/
├── main.bicep                 # Root orchestration template
├── modules/                   # Reusable modules (networking, AKS, PostgreSQL, Key Vault, etc.)
└── parameters/
    └── dev.json               # Sample environment parameter file (copy per environment)
```

## Parameterization

1. **Copy the sample parameter file**:

   ```bash
   cp infra/bicep/parameters/dev.json infra/bicep/parameters/<env>.json
   ```

2. **Review required values**:
   - `postgresAdministratorLogin` and `postgresAdministratorPassword` are placeholders; supply secure credentials (override on the CLI or via Key Vault references).
   - `keyVaultName`, `logAnalyticsWorkspaceName`, and DNS prefixes use sample naming conventions—adjust to match your naming standards.
   - Optional toggles:
     - `runAadBootstrap` executes the Azure AD application provisioning script.
     - `runDbInitScript` creates the database/schema and assigns permissions via managed identity.
     - `provisionRedisFlux` installs the Redis Helm release through Flux.
     - `deployVpnGateway` provisions the P2S VPN gateway; set related parameters (`vpnPublicIpName`, `vpnClientAddressPrefixes`, etc.).

- `createStorageAccount` provisions a storage account for deployment scripts. When enabled, also set `storageAccountName`/`storageAccountSkuName`; otherwise provide `storageAccountResourceId`.

1. **Secure parameters**: avoid storing production secrets in plain JSON. Instead, override on the command line:

   ```bash
   az deployment group create \
     --resource-group <rg> \
     --template-file infra/bicep/main.bicep \
     --parameters @infra/bicep/parameters/<env>.json \
     --parameters postgresAdministratorPassword="$(openssl rand -base64 32)"
   ```

   or reference a Key Vault secret using `[reference()]` if you have an existing vault.

## Validation workflow

1. **Login and select the subscription**:

   ```bash
   az login
   az account set --subscription <subscription-id>
   ```

2. **Syntax check**:

   ```bash
   bicep build infra/bicep/main.bicep
   ```

   > _Note_: `postgre-flexible.bicep` currently emits `administratorType/principalId` warnings due to an Azure API spec issue (tracked upstream). These are safe to ignore until the type definitions are corrected.
3. **What-if preview**:

   ```bash
   az deployment group what-if \
     --resource-group <rg> \
     --template-file infra/bicep/main.bicep \
     --parameters @infra/bicep/parameters/<env>.json
   ```

## Deployment

Execute the deployment against the target resource group (the template’s `targetScope` is `resourceGroup`):

```bash
az deployment group create \
  --resource-group <rg> \
  --template-file infra/bicep/main.bicep \
  --parameters @infra/bicep/parameters/<env>.json \
  --parameters postgresAdministratorPassword=<secure-password>
```

- When `createStorageAccount` is `false`, providing `storageAccountResourceId` is mandatory if `runAadBootstrap` or `runDbInitScript` is `true`.
- When `createStorageAccount` is `true`, ensure the supplied `storageAccountName` is globally unique (3–24 lowercase alphanumeric characters). The template computes the resource ID for dependent deployment scripts automatically.
- To re-run deployment scripts, bump the relevant `aadForceUpdateTag` or `dbInitForceUpdateTag` parameter so the script re-executes.
- When enabling `runAadBootstrap`, grant the user-assigned managed identity defined by `managedIdentityName` the required Microsoft Graph application permissions.

## Post-deployment tasks

- **Verify outputs**:

  ```bash
  az deployment group show \
    --resource-group <rg> \
    --name <deployment-name> \
    --query "properties.outputs"
  ```

- **Flux reconciliation**: confirm GitOps status via `kubectl get kustomizations -A` or Azure Portal > Kubernetes cluster > GitOps.
- **VPN client package**: if the VPN gateway was provisioned, run the legacy script `scripts/infra/2-configure-p2s-vpn-aad.sh` or modern equivalent to register Azure AD applications and generate the VPN profile (the deployment does not produce the client package automatically).
- **Key Vault secrets**: populate application secrets (e.g., Azure AD client secret) into the deployed vault and ensure the AKS workload identity has the necessary access policy.

## Cleanup

To remove all resources created by the Bicep deployment:

```bash
az group delete --name <rg> --yes --no-wait
```

Ensure that any shared resources (storage accounts, identities, Key Vaults) are not in use elsewhere before deleting the resource group.
