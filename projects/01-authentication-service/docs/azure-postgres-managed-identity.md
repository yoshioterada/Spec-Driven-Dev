# Azure PostgreSQL Flexible Server (Managed Identity Integration)

This guide extends Phase 2 by provisioning Azure Database for PostgreSQL Flexible Server and wiring the Authentication Service to connect without a password using Azure Entra ID workload identities.

> **Important:** Kubernetes pods cannot directly assume an AKS *system-assigned* managed identity. Azure’s best practice is to create a **user-assigned managed identity** and federate it to the workload via [Azure AD Workload Identity](https://learn.microsoft.com/azure/aks/workload-identity-overview). The steps below follow that pattern while still allowing the Java code to operate without secrets.

## 1. Prerequisites

- Azure CLI ≥ 2.60 with the `aks-preview` and `rdbms-connect` extensions (`az extension add --name aks-preview` / `az extension add --name rdbms-connect`).
- An AKS cluster created with `--enable-managed-identity`. Run `az aks update --enable-oidc-issuer --enable-workload-identity` if OIDC isn’t enabled yet.
- Permissions to create resource groups, identities, and networking resources in the target subscription.

Set the working variables:

```bash
export SUBSCRIPTION_ID="<subscription-id>"
export LOCATION="japaneast"
export RG_NAME="rg-skishop-auth-prod"
export VNET_NAME="vnet-skishop-auth"
export AKS_SUBNET_NAME="snet-aks"
export DB_SUBNET_NAME="snet-auth-db"
export AKS_NAME="aks-skishop-prod"
export IDENTITY_NAME="mi-authentication-service"
export DB_SERVER_NAME="pg-flex-auth-$(openssl rand -hex 3)"
export DB_ADMIN_GROUP_OBJECT_ID="<entra-group-object-id-for-db-admins>"
az account set --subscription "$SUBSCRIPTION_ID"
```

## 2. Networking & DNS

> **Shortcut:** Instead of running the individual commands below, you can execute `scripts/infra/create-auth-postgres-flexible.sh`. The script is idempotent, validates required environment variables, and provisions networking, PostgreSQL, and the managed identity in one pass. See [Appendix A](#appendix-a-automation-script) for details.

```bash
az group create --name "$RG_NAME" --location "$LOCATION"

az network vnet create \
  --name "$VNET_NAME" \
  --resource-group "$RG_NAME" \
  --address-prefixes 10.90.0.0/16 \
  --location "$LOCATION"

az network vnet subnet create \
  --vnet-name "$VNET_NAME" \
  --name "$AKS_SUBNET_NAME" \
  --resource-group "$RG_NAME" \
  --address-prefixes 10.90.0.0/20 \
  --delegations Microsoft.ContainerService/managedClusters

az network vnet subnet create \
  --vnet-name "$VNET_NAME" \
  --name "$DB_SUBNET_NAME" \
  --resource-group "$RG_NAME" \
  --address-prefixes 10.90.32.0/22 \
  --delegations Microsoft.DBforPostgreSQL/flexibleServers

az network private-dns zone create \
  --name privatelink.postgres.database.azure.com \
  --resource-group "$RG_NAME"

az network private-dns link vnet create \
  --name postgres-dns-link \
  --resource-group "$RG_NAME" \
  --zone-name privatelink.postgres.database.azure.com \
  --virtual-network "$VNET_NAME" \
  --registration-enabled false
```

## 3. Provision PostgreSQL Flexible Server

```bash
az postgres flexible-server create \
  --name "$DB_SERVER_NAME" \
  --resource-group "$RG_NAME" \
  --location "$LOCATION" \
  --tier GeneralPurpose \
  --sku-name standard_d2ds_v4 \
  --storage-size 128 \
  --version 16 \
  --high-availability ZoneRedundant \
  --vnet "$VNET_NAME" \
  --subnet "$DB_SUBNET_NAME" \
  --private-dns-zone privatelink.postgres.database.azure.com \
  --storage-auto-grow Enabled \
  --yes

az postgres flexible-server update \
  --resource-group "$RG_NAME" \
  --name "$DB_SERVER_NAME" \
  --microsoft-entra-auth Enabled

> Enabling Microsoft Entra authentication can take several seconds to propagate. The automation script polls for the state before proceeding with administrator creation.

az postgres flexible-server parameter set \
  --name require_secure_transport \
  --resource-group "$RG_NAME" \
  --server-name "$DB_SERVER_NAME" \
  --value ON

az postgres flexible-server parameter set \
  --name azure.extensions \
  --resource-group "$RG_NAME" \
  --server-name "$DB_SERVER_NAME" \
  --value "pg_stat_statements"

az postgres flexible-server microsoft-entra-admin create \
  --resource-group "$RG_NAME" \
  --server-name "$DB_SERVER_NAME" \
  --display-name "Skishop DB Admins" \
  --object-id "$DB_ADMIN_GROUP_OBJECT_ID" \
  --type Group
```

Create the application database and grant roles using an Azure AD admin (replace `<aad-admin-upn>` with a member of the admin group):

```bash
export PGHOST="$DB_SERVER_NAME.postgres.database.azure.com"
export PGDATABASE="postgres"
export PGUSER="<aad-admin-upn>"
export PGSSLMODE="require"
export PGPASSWORD="" # Azure AD auth ignores this placeholder

psql "host=$PGHOST dbname=$PGDATABASE user=$PGUSER sslmode=require" <<'SQL'
CREATE DATABASE auth_service;
\connect auth_service;
CREATE SCHEMA IF NOT EXISTS auth;
CREATE ROLE "authn-service-mi" WITH LOGIN IN ROLE azure_ad_user;
GRANT CONNECT ON DATABASE auth_service TO "authn-service-mi";
GRANT USAGE ON SCHEMA auth TO "authn-service-mi";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA auth TO "authn-service-mi";
ALTER DEFAULT PRIVILEGES IN SCHEMA auth GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "authn-service-mi";
SQL
```

## 4. Create the Workload Identity

```bash
az identity create \
  --name "$IDENTITY_NAME" \
  --resource-group "$RG_NAME" \
  --location "$LOCATION"

IDENTITY_CLIENT_ID=$(az identity show -g "$RG_NAME" -n "$IDENTITY_NAME" --query clientId -o tsv)
IDENTITY_OBJECT_ID=$(az identity show -g "$RG_NAME" -n "$IDENTITY_NAME" --query principalId -o tsv)

az aks update \
  --resource-group "$RG_NAME" \
  --name "$AKS_NAME" \
  --enable-oidc-issuer \
  --enable-workload-identity

OIDC_ISSUER=$(az aks show -g "$RG_NAME" -n "$AKS_NAME" --query "oidcIssuerProfile.issuerUrl" -o tsv)

az identity federated-credential create \
  --name auth-service-federated-cred \
  --identity-name "$IDENTITY_NAME" \
  --resource-group "$RG_NAME" \
  --issuer "$OIDC_ISSUER" \
  --subject "system:serviceaccount:authentication-service:authentication-service" \
  --audience api://AzureADTokenExchange

# Grant database access to the managed identity
az postgres flexible-server microsoft-entra-admin list --resource-group "$RG_NAME" --server-name "$DB_SERVER_NAME"

psql "host=$PGHOST dbname=auth_service user=$PGUSER sslmode=require" <<SQL
CREATE ROLE "${IDENTITY_NAME}" WITH LOGIN IN ROLE azure_ad_user;
GRANT CONNECT ON DATABASE auth_service TO "${IDENTITY_NAME}";
GRANT USAGE ON SCHEMA auth TO "${IDENTITY_NAME}";
GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA auth TO "${IDENTITY_NAME}";
ALTER ROLE "${IDENTITY_NAME}" SET search_path TO auth,public;
SQL
```

> Replace `${IDENTITY_NAME}` in the SQL block with the display name of the managed identity. Azure maps the name automatically when the identity exchanges an access token.

### Appendix A. Automation script

`scripts/infra/create-auth-postgres-flexible.sh` wraps all provisioning steps. Before running it, export the same environment variables defined in the prerequisites section (plus optional tuning such as `AKS_NODE_COUNT` or `AKS_NODE_VM_SIZE`) and mark the script as executable. The helper will also create the AKS cluster if it is not present yet and enable OIDC/workload identity automatically:

```bash
chmod +x scripts/infra/create-auth-postgres-flexible.sh
scripts/infra/create-auth-postgres-flexible.sh
```

The script will echo the managed identity client ID and database connection metadata that must be copied into the Flux dev overlay secret (`authDbMiHost`, `authDbMiName`, `authDbMiUser`, `authDbMiClientId`).

## 5. Configure Flux Manifests

Update the dev overlay secret with the generated host, database, and user values:

```yaml
# infra/flux/authentication-service/overlays/dev/authentication-service-secrets.yaml
authDbMiHost: "${DB_SERVER_NAME}.postgres.database.azure.com"
authDbMiName: "auth_service"
authDbMiUser: "${IDENTITY_NAME}"
authDbMiClientId: "${IDENTITY_CLIENT_ID}"
```

Annotate the ServiceAccount so Workload Identity injects a token for the managed identity:

```yaml
# infra/flux/authentication-service/overlays/dev/serviceaccount-workload-identity.yaml
apiVersion: v1
kind: ServiceAccount
metadata:
  name: authentication-service
  namespace: authentication-service
  annotations:
    azure.workload.identity/client-id: "${IDENTITY_CLIENT_ID}"
    azure.workload.identity/use: "true"
```

Add the patch to `kustomization.yaml` and reapply via Flux. The deployment picks up the new environment variables:

| Variable | Purpose |
| --- | --- |
| `AUTH_DB_MI_ENABLED=true` | Activates managed identity datasource configuration. |
| `AUTH_DB_MI_HOST` / `AUTH_DB_MI_NAME` / `AUTH_DB_MI_USER` | Target database connection metadata. |
| `AUTH_DB_MI_CLIENT_ID` | Required for Azure AD Workload Identity to resolve the user-assigned identity. Leave blank when using system-assigned identity in other compute environments. |

## 6. Application Settings

The Spring profile automatically switches to the managed identity datasource when `AUTH_DB_MI_ENABLED=true`. All other JDBC properties are ignored. Confirm the following are **not** set in production:

- `DB_PASSWORD`
- `spring.datasource.username`
- `spring.datasource.password`

For rollback, set `AUTH_DB_MI_ENABLED=false` and reintroduce the conventional username/password secrets.

## 7. Verification

1. Deploy the updated manifests and wait for rollout completion.
2. Inspect the pod logs:

   ```bash
   kubectl -n authentication-service logs deploy/authentication-service | grep "managed identity"
   ```

   You should see `Initializing HikariDataSource for Azure PostgreSQL flexible server via managed identity`.

3. Run Flyway info:

   ```bash
   kubectl -n authentication-service exec deploy/authentication-service -- \
     java -jar app.jar --spring.main.web-application-type=none --spring.shell.interactive.enabled=false --flyway.info
   ```

   All migrations should be applied without password prompts.

4. Optional – generate a token manually to confirm the identity resolves:

   ```bash
   az login --identity --username "$IDENTITY_CLIENT_ID"
   az account get-access-token --resource https://ossrdbms-aad.database.windows.net/.default
   ```

   The token should parse with the subject set to the managed identity principal.

## 8. Residual Risk & Monitoring

- **Residual risk:** Azure AD token issuance latency spikes could increase connection acquisition time. Mitigation: Hikari pool pre-warms 3 connections at startup; alerts fire if `db.connection.acquire.time.p95` exceeds 500 ms for 5 minutes.
- **Monitoring:** Enable Azure Monitor metric alert `ActiveConnections` and `ConnectionsFailed` on the flexible server. Add a Grafana panel for `jdbc.connections.active` and `jdbc.connections.acquire.millis.max` using Micrometer metrics.
- **Re-evaluation:** Track token refresh success in the application logs; revisit configuration after the first month of production traffic.

With these steps the Authentication Service operates against Azure Database for PostgreSQL using Azure AD tokens—no passwords required, and credentials rotate automatically with the managed identity lifecycle.
