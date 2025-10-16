# Bicep Migration Plan for Authentication Service Infrastructure

> **Scope**: Replace the shell-based provisioning scripts (`scripts/infra/1-4`), the `.env.auth.dummy` bootstrap variables, and `tmp/auth-aks.env` with a reproducible Bicep-driven deployment that covers PostgreSQL Flexible Server, the virtual network, AKS cluster, in-cluster Redis, managed identities, Azure AD integrations, Flux-based Spring Boot deployment, and VPN (Point-to-Site) configuration helper artifacts.

## 1. Objectives & Success Criteria

- **Infrastructure as Code**: All Azure resources currently provisioned by the bash scripts must be described in Bicep modules with parameterized, reusable templates.
- **Parity & Completeness**: Every resource/functionality the scripts create or configure must have an equivalent declarative definition or post-provision automation (deployment scripts, Flux bootstrap, etc.).
- **Idempotent Deployments**: Re-running the Bicep deployment should converge resources to the desired state without manual cleanup.
- **Operational Inputs**: Replace environment variable files with strongly typed Bicep parameters and, where appropriate, separate parameter files per environment (dev/uat/prod).
- **Security & Best Practices**: Use managed identities, Key Vault secrets, private networking, and adhere to Azure landing zone standards (naming, tagging, RBAC scoping, diagnostic settings).

## 2. Current Asset Inventory & Gaps

| Script/File | Responsibilities Today | Bicep Coverage Requirement |
|-------------|------------------------|----------------------------|
| `1-create-auth-postgres-flexible.sh` | Resource group, virtual network & subnets, private DNS, PostgreSQL Flexible Server, identity assignment, Entra admin, AKS cluster creation, federated credential, VNET peering prerequisites | Dedicated modules for networking, PostgreSQL, AKS, managed identity, DNS link, federated credential; support for configurable SKUs, HA, extensions |
| `2-configure-p2s-vpn-aad.sh` | Creates Azure AD apps (server/client), configures P2S VPN gateway for AAD auth, generates client package | Deployment script resource to run CLI commands (Graph requires automation identity); store outputs in Storage/KeyVault; document prerequisites |
| `3-create-db-table.sh` | Connects with Entra token to create database, schema, grants, default privileges | Post-deployment script (PowerShell/Bash) using managed identity credentials executed via `Microsoft.Resources/deploymentScripts` |
| `4-deploy-auth-service-to-aks.sh` | Ensures ACR, grants pull to AKS, optionally builds/pushes image, sets namespace/secret, renders Flux overlay, deploys Spring Boot app & Redis | Bicep modules for ACR + role assignments, Flux Configuration to bootstrap manifests (or Kubernetes extension to apply Helm release), Kubernetes secret population (via extension), Redis helm release |
| `.env.auth.dummy` & `tmp/auth-aks.env` | Provide environment variables | Convert to Bicep parameter files and key vault secrets |

**Known Gaps to Resolve:**

- AAD application objects are not directly manageable via ARM/Bicep; must leverage deployment scripts with managed identity granted Microsoft Graph permissions.
- Redis currently deployed via Kubernetes manifests; Bicep must bootstrap Flux or Helm to maintain GitOps model.
- Secrets (client secrets, DB credentials) should land in Key Vault and referenced via AKS add-on or workload identity rather than plain-text env.

## 3. Target Bicep Architecture

```text
infra/bicep/
├── main.bicep                       # Entry point orchestrating modules
├── modules/
│   ├── resourceGroup.bicep
│   ├── networking.bicep             # VNet, subnets, delegations, DNS links
│   ├── postgres-flexible.bicep      # Server, configuration, administrator, identity
│   ├── managedIdentity.bicep
│   ├── federatedCredential.bicep
│   ├── acr.bicep
│   ├── aks.bicep                    # AKS cluster, agent pools, addons
│   ├── aksExtensions.bicep          # Azure Monitor, GitOps/Flux, etc.
│   ├── logAnalyticsWorkspace.bicep  # Workspace for Container Insights / diagnostics
│   ├── redisHelm.bicep (using deployment script or kubernetes extension)
│   ├── vpnGateway.bicep             # P2S gateway with prerequisite vnet settings
│   ├── keyVault.bicep               # Secrets for AAD/DB, with MI access
│   ├── deployment-script-aad.bicep  # Encapsulates AAD app creation
│   └── deployment-script-dbinit.bicep
├── parameters/
│   ├── dev.json
│   ├── uat.json
│   └── prod.json
└── README.md (deployment instructions)
```

### Module Responsibilities

1. **resourceGroup**: Optional creation or validation of target RG (skip if pre-existing via `existing` keyword).
2. **networking**: Create VNet, AKS subnet (with delegation), DB subnet, optional gateway subnet, private endpoints, private DNS zone + links. Parameters for CIDR blocks.
3. **postgres-flexible**: Deploy server with HA, storage, `pg_stat_statements` extension, AAD authentication enabled, server parameters. Emit FQDN/output for private DNS record.
4. **managedIdentity**: Provision user-assigned managed identity for workload; output principal/client IDs.
5. **federatedCredential**: Use `Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials` to align with AKS workload identity.
6. **acr**: Create ACR, attach diagnostic logs, assign pull role to AKS nodepool and MI.
7. **aks**: Provision AKS with RBAC, managed identity, aadProfile, Azure CNI, network plugin, secret store CSI driver, OIDC issuer.
8. **aksExtensions**: Configure Container Insights, Azure Policy, and GitOps/Flux bootstrap referencing repository path (`infra/flux/authentication-service`).
9. **logAnalyticsWorkspace**: Deploy Log Analytics workspace and connect it to AKS/Container Insights and diagnostic settings.
10. **redisHelm**: Use `Microsoft.KubernetesConfiguration/fluxConfigurations` or HelmRelease via GitOps to ensure Redis deployment; pass values (replica count, persistence, resource limits).
11. **vpnGateway**: Setup VPN gateway and P2S configuration; output for deployment script to configure AAD.
12. **keyVault**: Store secrets (client secret generated via Graph script) with access policies for MI and AKS add-on.
13. **deployment-script-aad**: Execute CLI container with managed identity to create/update Azure AD applications and secrets; outputs stored in Key Vault parameter.
14. **deployment-script-dbinit**: Run PostgreSQL initialization using managed identity access token to create DB/schema/grants.

## 4. Migration Workflow

1. **Preparation**
   - Confirm Azure CLI extensions (`aks-preview`, `rdbms-connect`, `k8s-configuration`) are GA or find REST API equivalents.
   - Assign automation managed identity with necessary RBAC + Graph permissions (Application.ReadWrite.All, AppRoleAssignment.ReadWrite.All) to execute deployment scripts.
   - Gather all environment values from existing `.env` files and map to Bicep parameters with descriptive names and types (strings, integers, CIDR).

2. **Module Authoring Sequence**
   1. Author `networking.bicep`; validate via `what-if` to confirm non-destructive operations.
   2. Add `postgres-flexible.bicep` referencing subnets, identity; test creation using `az deployment sub create` with sandbox RG.
   3. Implement `managedIdentity` and `federatedCredential` modules; ensure `postgres-flexible` module consumes the identity for admin assignment.
   4. Develop `acr.bicep` and `aks.bicep` together to wire pull permissions; include `roleAssignments` using `existing` principal IDs.
   5. Create `logAnalyticsWorkspace.bicep`; output workspace ID/customer ID for diagnostics.
   6. Extend `aksExtensions` to deploy Flux and connect Container Insights to the workspace; point to Git repo/branch used by script 4.
   7. Author `deployment-script-dbinit` and `deployment-script-aad`; ensure container images have required tools (`az`, `psql`).
   8. Add `keyVault` module for secret distribution.
   9. Configure `vpnGateway.bicep` to produce P2S gateway; integrate outputs with AAD deployment script.
   10. Introduce `redisHelm.bicep` (via Flux values) to replicate in-cluster Redis service.

3. **Parameterization & Secrets Handling**
   - Introduce central `globalTags` object to maintain consistent tagging.
   - Use `secureString` parameters for client secrets; if generated by deployment script, capture outputs through `keyVault` references.
   - Provide parameter files replicating `.env` defaults; map each environment variable to a parameter name (e.g., `aksClusterName`, `postgresServerName`).

4. **Validation Strategy**
   - Run `bicep build` & `az deployment sub what-if` iteratively.
   - Use an isolated resource group to execute end-to-end deployment.
   - After deployment, run smoke tests: `kubectl get pods`, `curl actuator`, `psql` connectivity, `redis-cli` ping.

5. **Cutover Plan**
   - Stage Bicep deployment in parallel resource group for validation.
   - Once validated, freeze shell scripts; document in README that Bicep is the canonical path.
   - Update CI/CD pipeline to call `az deployment sub create` with parameter files.
   - Archive or delete shell scripts after Bicep adoption (subject to change management).

## 5. Detailed Task Breakdown (Checklist)

1. **Design Documentation**
   - [x] Review existing network and AKS manifests to capture all annotations/labels required for workloads. *(2025-10-10)*
     - Namespace: `authentication-service`; ServiceAccount annotated with `azure.workload.identity/use: "true"` and client ID (overlay `serviceaccount-workload-identity.yaml`).
     - Deployment labels: `app: authentication-service` plus pod label `azure.workload.identity/use: "true"`; readiness/liveness probes and resource requests/limits must be preserved.
     - Secrets-driven configuration: container relies on `authentication-service-secrets` keys for OIDC endpoints, managed identity settings, Redis host, and PostgreSQL credentials; deployment overlay tweaks replicas and provider env defaults.
     - Redis manifests: standalone deployment/service with label `app: redis`, emptyDir volume, and TCP probes — informs Helm/Flux values for future module.
     - Network nomenclature sourced from `.env.auth.dummy` (e.g., `vnet-yoshio-ski-shop`, subnets) will be parameterized in Bicep networking module.
    - [x] Confirm Redis deployment specifics (namespace, Helm chart version, persistence) to translate into Flux values. *(2025-10-10)*
       - Current manifests deploy stock `redis:7-alpine` via raw Deployment/Service in namespace `authentication-service`; no Helm release yet.
       - Persistence uses `emptyDir` (ephemeral) with a single replica; health checks are TCP probes on port `6379` with initial delays (5s readiness / 15s liveness).
       - No authentication or password is configured; future Helm values must consider enabling AUTH and persistent volume if required.
2. **Module Implementation**
   - [x] Implement `networking.bicep` with parameters from `.env`. *(2025-10-10)*
     - Created `infra/bicep/modules/networking.bicep` to provision VNet, AKS & PostgreSQL subnets (with delegation), optional gateway subnet, and PostgreSQL private DNS zone/link; parameters map to existing `.env` values and support tagging.
    - [x] Implement `managedIdentity.bicep` and output IDs. *(2025-10-10)*
       - Added `infra/bicep/modules/managedIdentity.bicep` providing user-assigned identity creation with tag support; outputs expose resource ID, client ID, and principal ID for downstream modules (PostgreSQL admin, AKS workload identity, role assignments).
    - [x] Implement `postgres-flexible.bicep` (server, parameters, `Microsoft.Entra` admin resource). *(2025-10-10)*
       - Authored `infra/bicep/modules/postgres-flexible.bicep` to provision flexible server with delegated subnet + private DNS wiring, storage/HA options, TLS enforcement, Azure extensions, managed identity attachment, and Azure AD administrator configuration.
    - [x] Implement `keyVault.bicep` with access policies for MI + AKS. *(2025-10-10)*
       - Added `infra/bicep/modules/keyVault.bicep` supporting purge protection, network ACLs, and flexible access policy definitions (including workload identity principals) with outputs for vault URI and resource ID.
    - [x] Implement `acr.bicep` + role assignments. *(2025-10-10)*
       - Created `infra/bicep/modules/acr.bicep` to provision the registry with configurable SKU/public access and optional AcrPull/Push/Delete role assignments for principals (AKS managed identity, AKS kubelet identity, etc.).
   - [x] Implement `aks.bicep` (with OIDC, managed identity, secret store CSI). *(2025-10-10)*
      - Authored `infra/bicep/modules/aks.bicep` to deploy a system-assigned managed identity cluster using Azure CNI, RBAC enabled, workload identity + OIDC issuer, and optional Key Vault CSI driver settings. Network profile inputs now parameterize service CIDR, DNS service IP, and docker bridge CIDR to mirror script defaults. Build validated via `bicep build infra/bicep/modules/aks.bicep` with only expected preview-type warning for the 2024-04-01 API.
    - [x] Implement `aksExtensions.bicep` for Flux + Monitoring.
       - Added `infra/bicep/modules/aksExtensions.bicep` to configure Azure Monitor Container Insights (AAD-authenticated) and Flux GitOps with customizable repository scope and kustomizations; validated via `bicep build`.
    - [x] Implement `logAnalyticsWorkspace.bicep` and wire diagnostics/Container Insights.
       - Added `infra/bicep/modules/logAnalyticsWorkspace.bicep` to provision a configurable Log Analytics workspace with optional daily quota controls and Container Insights solution for AKS monitoring; verified via `bicep build`.
    - [x] Implement `deployment-script-aad.bicep` for Graph automation.
       - Added `infra/bicep/modules/deployment-script-aad.bicep` to encapsulate Azure CLI deployment script that provisions/updates the authentication app registration via managed identity. Script handles idempotent creation, optional requiredResourceAccess/redirect URI updates, regenerates confidential client secret, and returns outputs (appId, objectId, identifier URI, .default scope, secret) for downstream use. Validation completed with `bicep build infra/bicep/modules/deployment-script-aad.bicep`.
    - [x] Implement `deployment-script-dbinit.bicep` for schema creation.
       - Added `infra/bicep/modules/deployment-script-dbinit.bicep` leveraging an Azure CLI deployment script that installs the PostgreSQL client, signs in via managed identity, ensures database/schema creation, applies grants to the workload identity, and optionally executes post-deployment SQL. Supports sovereign cloud overrides for the token resource URI and VNet-injected execution. Build validated with `bicep build infra/bicep/modules/deployment-script-dbinit.bicep`.
    - [x] Implement `redisHelm.bicep` or GitOps values file.
       - Added `infra/bicep/modules/redisHelm.bicep` to provision a dedicated Flux configuration targeting the Redis Helm release path with customizable repository parameters and reconciliation cadence, assuming the Flux extension is already installed on the AKS cluster. Build validated via `bicep build infra/bicep/modules/redisHelm.bicep`.
       - Added Flux GitOps artifacts (`redis-helmrepository.yaml`, `redis-helmrelease.yaml`) to install the Bitnami Redis Helm chart with authentication disabled, ephemeral storage, and resource probes matching prior manifests. Updated base kustomization to consume the new Helm resources and retired the legacy static Deployment/Service definitions. Validated composition via `kubectl kustomize infra/flux/authentication-service/base`.
   - [x] Implement `vpnGateway.bicep` (gateway config, diagnostics).
      - Added `infra/bicep/modules/vpnGateway.bicep` to provision a VNet gateway with configurable client address pool, OpenVPN protocol, optional BGP settings, and Log Analytics diagnostic wiring. Validated via `bicep build`.
3. **Root Composition**
   - [x] Author `main.bicep` to orchestrate modules, pass outputs, enforce dependencies.
      - Added `infra/bicep/main.bicep` to compose all modules with shared parameters, optional feature toggles, and deterministic script force-update tags. Validated via `bicep build infra/bicep/main.bicep`.
      - Added optional provisioning flow for deployment-script storage accounts (`createStorageAccount` toggle) with dedicated module, dependency wiring, and parameter guidance. Effective resource ID is now derived within the template to support both bring-your-own and template-created accounts.
   - [x] Create `parameters/dev.json` replicating `.env.auth.dummy` and `auth-aks.env` values. *(2025-10-10)*
   - [x] Document deployment steps in `infra/bicep/README.md`. *(2025-10-10)*
4. **Testing & Validation**
   - [x] Run `az deployment sub what-if`. *(2025-10-10)*
   - [ ] Execute full deployment in test subscription.
   - [ ] Validate AKS workload (Redis + Spring Boot) via actuator + readiness.
   - [ ] Verify P2S VPN AAD auth and package download.
   - [ ] Confirm database schema creation and MI permissions.
5. **Operationalization**
   - [ ] Update runbooks / current-issue tracking.
   - [ ] Propose deprecation timeline for shell scripts.
   - [ ] Integrate Bicep deployment into CI/CD (GitHub Actions or Azure Pipelines).

## 6. Risk & Mitigation

| Risk | Impact | Mitigation |
|------|--------|------------|
| AAD app creation via Bicep | Medium | Use deployment scripts with managed identity + Graph permissions; include retry logic |
| Flux bootstrap drift | High | Reference existing Git repo revision; ensure manifests align with new secret sources |
| Database initialization ordering | Medium | dependOn `postgres-flexible` and managed identity assignment before running script |
| VPN gateway reconfiguration downtime | High | Perform outside peak hours; document rollback (retain existing gateway config) |
| Secret rotation alignment | Medium | Store secrets in Key Vault; integrate with workload identity |

## 7. Next Actions

1. Begin authoring `networking.bicep` and supporting modules following the sequence above.
2. Schedule review of plan with stakeholders before implementing.

---

**Status:** Planning complete. Awaiting approval to proceed with Bicep module implementation.

## 8. Validation Updates (2025-10-10)

### Module boundary review

- Confirmed current module breakdown covers all resources created by scripts `1-4`, `.env.auth.dummy`, and `tmp/auth-aks.env`.
- Identified need for a dedicated `logAnalyticsWorkspace.bicep` (or extension within `aksExtensions.bicep`) to provision a Log Analytics workspace required by the Azure Monitor/Container Insights add-on. Added to module inventory and checklist items dependent on monitoring.
- No additional Azure resources beyond those already captured are required; diagnostic settings will reference the new workspace module where applicable.

### Required identifier inventory

| Purpose | Parameter / Output | Source | Current Value |
|---------|--------------------|--------|---------------|
| Tenant ID | `tenantId` | `.env.auth.dummy` / `tmp/auth-aks.env` | `387983da-7148-439a-8ff1-61869f94518d` |
| Subscription ID | `subscriptionId` | `.env.auth.dummy` / `tmp/auth-aks.env` | `acc75193-eb5a-48e1-b9a7-401e1a2bde7e` |
| Resource group name | `rgName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `rg-yoshio-skishop6` |
| AKS cluster managed identity (user-assigned) | `identityName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `mi-ski-shop-yoshio` |
| Database admin object ID | `dbAdminObjectId` | `.env.auth.dummy` | `ddf84de4-4de3-4df8-93de-5fb0ae5f4c92` |
| AKS cluster name | `aksClusterName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `yoshio-aks-ski-shop` |
| PostgreSQL server name | `postgresServerName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `pg-ski-shop-yoshio6` |
| Azure AD admin UPN | `aadAdminUpn` | `.env.auth.dummy` | `yoterada_microsoft.com#EXT#@caglobaldemos2512.onmicrosoft.com` |
| Managed identity display name | `identityDisplayName` | Script `1-create-auth-postgres-flexible.sh` | `Terada Yoshio` |

> **Note:** Additional IDs discovered during implementation (e.g., Flux repository service principal, VPN gateway object IDs) should extend this table as they surface.
