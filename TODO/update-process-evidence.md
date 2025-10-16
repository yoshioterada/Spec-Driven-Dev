## Phase 0 – Environment Inventory (2025-10-07)

| Timestamp (UTC) | Command | Purpose | Result |
| --- | --- | --- | --- |
| 2025-10-07T00:00:00Z | `ls docker` | Survey Docker-based local stack definitions supporting Keycloak to confirm current baseline. | Success – listed compose files and `keycloak` realm directory. |
| 2025-10-07T00:00:00Z | `ls infra/flux/authentication-service/base` | Identify existing Flux base manifests for authentication service ahead of Entra ID migration. | Success – confirmed presence of deployment, service, namespace, and kustomization manifests. |
| 2025-10-07T00:00:00Z | `sed -n '1,160p' infra/flux/authentication-service/base/deployment.yaml` | Inspect deployment manifest for Keycloak-specific environment variables and secret wiring. | Success – observed issuer/jwks secrets referencing current Keycloak configuration. |

> Note: No Azure CLI commands executed during Phase 0; cloud inventory occurs in subsequent phases once Entra ID resources are provisioned.

## Phase 1 – Entra ID Foundation (2025-10-07)

| Timestamp (UTC) | Command | Purpose | Result |
| --- | --- | --- | --- |
| 2025-10-07T02:37:30Z | `az version` | Confirm Azure CLI availability and version prior to provisioning. | Success – CLI 2.77.0 detected. |
| 2025-10-07T02:38:05Z | `az account show` | Verify logged-in subscription/tenant context. | Success – subscription `b0e96b0c-2a47-4b10-8993-a9e2d0802ee4`, tenant `c57d9695-ac08-414b-b870-edf23acd23d7`. |
| 2025-10-07T02:40:12Z | `az group create --name rg-yoshio-skishop --location japaneast --tags Project=SkiShop Environment=Dev Migration=EntraID` | Create mandated resource group to host all migration assets. | Success – resource group provisioned in `japaneast`. |
| 2025-10-07T02:41:28Z | `az ad app create --display-name "SkiShop Authentication Service" --sign-in-audience AzureADMyOrg --enable-id-token-issuance true --enable-access-token-issuance true` | Ensure authentication service app registration exists (idempotent). | Success – existing app reused (`appId` `1053c416-6989-416d-93fd-51f4886999bb`). |
| 2025-10-07T02:42:10Z | `az keyvault create --name kvskishopauthjpea01 --resource-group rg-yoshio-skishop --location japaneast --sku standard --enable-rbac-authorization true --tags ...` | Provision Key Vault for secret storage. | Success – vault URI `https://kvskishopauthjpea01.vault.azure.net/`. |
| 2025-10-07T02:43:03Z | `az monitor log-analytics workspace create --resource-group rg-yoshio-skishop --workspace-name law-skishop-auth-jpea --location japaneast --tags ...` | Create Log Analytics workspace for Entra diagnostics. | Success – workspace `law-skishop-auth-jpea` ready. |
| 2025-10-07T02:44:40Z | `az ad app credential reset --id 1053c416-6989-416d-93fd-51f4886999bb --display-name SkishopAuthServiceSecret --years 1 --query password -o tsv > /tmp/auth_client_secret.txt` | Rotate client credential while keeping secret off stdout. | Success – new credential captured to temp file. |
| 2025-10-07T02:45:06Z | `az role assignment create --assignee ddf84de4-4de3-4df8-93de-5fb0ae5f4c92 --role "Key Vault Secrets Officer" --scope /subscriptions/b0e96b0c-2a47-4b10-8993-a9e2d0802ee4/resourceGroups/rg-yoshio-skishop/providers/Microsoft.KeyVault/vaults/kvskishopauthjpea01` | Grant vault secret management rights to executing engineer. | Success – role assignment `84c2d526-1079-48e0-8dd3-9bda82c6bf1d` created. |
| 2025-10-07T02:45:12Z | `az keyvault secret set --vault-name kvskishopauthjpea01 --name AuthService-ClientSecret --file /tmp/auth_client_secret.txt --encoding ascii --query id -o tsv` | Store rotated client secret securely in Key Vault. | Success – secret persisted (ID redacted). |
| 2025-10-07T02:45:20Z | `shred -u /tmp/auth_client_secret.txt` | Remove temporary secret material post-upload. | Success – temp file securely deleted. |
| 2025-10-07T02:45:55Z | `az ad app update --id 1053c416-6989-416d-93fd-51f4886999bb --set "appRoles=[...]"` | Apply platform app roles (`Auth.Session.Read`, `Auth.Session.Admin`). | Success – roles visible via `az ad app show`. |
| 2025-10-07T02:56:35Z | `az ad group create --display-name "SkiShop Staff" --mail-nickname "skishopstaff"` | Create STAFF security group targeted by conditional access policy. | Success – group ID `50f816ff-ef2c-4cef-b8d4-005ad50c1960`. |
| 2025-10-07T02:57:36Z | `az ad group create --display-name "SkiShop Breakglass" --mail-nickname "skishopbreakglass"` | Provision break-glass exclusion group for conditional access policy. | Success – group ID `ddd461b6-d468-4880-8880-6c94673597a8`. |
| 2025-10-07T02:58:02Z | `az ad app create --display-name "SkiShop Frontend BFF" --sign-in-audience AzureADMyOrg --enable-id-token-issuance true --enable-access-token-issuance false` | Register BFF application to include in policy scope. | Success – appId `f31814e0-f13c-44cb-a410-e468ddba57c1`. |
| 2025-10-07T02:58:15Z | `az ad sp create --id f31814e0-f13c-44cb-a410-e468ddba57c1` | Instantiate service principal for BFF app (required for CA evaluation). | Success – service principal ID `1584c321-8450-4cac-ba4f-98eec5d92496`. |
| 2025-10-07T02:58:40Z | `az ad group member add --group "SkiShop Staff" --member-id ddf84de4-4de3-4df8-93de-5fb0ae5f4c92` | Seed STAFF group with engineering account for report-only monitoring. | Success – membership confirmed (no output on success). |
| 2025-10-07T03:00:19Z | `az rest --method post https://graph.microsoft.com/beta/identity/conditionalAccess/policies --body @/tmp/conditional_access_policy.json` | Create conditional access policy “SkiShop Staff MFA + Session Hardening” in report-only mode. | Success – policy ID `04eb6e92-088d-4232-86fa-355ab3c78011`. |
| 2025-10-07T03:01:09Z | `az rest --method patch https://graph.microsoft.com/beta/identity/conditionalAccess/policies/04eb6e92-088d-4232-86fa-355ab3c78011 --body @/tmp/conditional_access_policy_patch.json` | Update policy to limit client app types to browser & modern clients (align with session controls). | Success – `clientAppTypes` updated. |
| 2025-10-07T03:03:43Z | `az rest --method patch https://graph.microsoft.com/beta/identity/conditionalAccess/policies/04eb6e92-088d-4232-86fa-355ab3c78011 --body @/tmp/conditional_access_policy_patch.json` | Restore sign-in risk enforcement after session control adjustments. | Success – `signInRiskLevels` set to `medium/high`. |
| 2025-10-07T03:09:12Z | `export WORKSPACE_ID=$(az monitor log-analytics workspace show --resource-group rg-yoshio-skishop --workspace-name law-skishop-auth-jpea --query id -o tsv)` | Retrieve Log Analytics workspace resource ID for diagnostic routing. | Success – workspace ID cached in shell environment. |
| 2025-10-07T03:10:08Z | `az rest --method put https://management.azure.com/providers/Microsoft.aadiam/diagnosticSettings/skishop-aad-logs?api-version=2017-04-01-preview --body @/tmp/aad_diag_payload.json` | Enable Azure AD audit/sign-in logs export to Log Analytics. | Success – diagnostic setting `skishop-aad-logs` created. |
| 2025-10-07T03:11:02Z | `export KEYVAULT_ID=$(az keyvault show --name kvskishopauthjpea01 --query id -o tsv)` | Capture Key Vault resource ID for diagnostics configuration. | Success – key vault ID cached in shell environment. |
| 2025-10-07T03:11:45Z | `az monitor diagnostic-settings create --name skishop-kv-logs --resource "$KEYVAULT_ID" --workspace "$WORKSPACE_ID" --logs @/tmp/kv_logs.json --metrics @/tmp/kv_metrics.json` | Forward Key Vault audit & metrics data to Log Analytics workspace. | Success – diagnostic setting `skishop-kv-logs` created. |
| 2025-10-07T03:12:20Z | `az rest --method get https://management.azure.com/providers/Microsoft.aadiam/diagnosticSettings/skishop-aad-logs?api-version=2017-04-01-preview` | Validate Azure AD diagnostic setting status after configuration. | Success – logs confirmed enabled and targeting workspace. |
| 2025-10-07T03:26:32Z | `az monitor log-analytics query --workspace $WORKSPACE_RESOURCE_ID --analytics-query "SigninLogs \| limit 5"` | First validation attempt to confirm Entra sign-in log ingestion. | Failed – environment variable was not exported; CLI returned `PathNotFoundError`. |
| 2025-10-07T03:27:05Z | `az monitor log-analytics workspace show --resource-group rg-yoshio-skishop --workspace-name law-skishop-auth-jpea --query "{id:id,customerId:customerId}"` | Retrieve workspace resource ID and customer ID for subsequent queries. | Success – captured resource ID and GUID (`40b5bca7-8436-48dc-839a-fa8e3deb499f`). |
| 2025-10-07T03:27:45Z | `az monitor log-analytics query --workspace "/subscriptions/b0e96b0c-2a47-4b10-8993-a9e2d0802ee4/resourceGroups/rg-yoshio-skishop/providers/Microsoft.OperationalInsights/workspaces/law-skishop-auth-jpea" --analytics-query "SigninLogs \| limit 5"` | Retry sign-in log query using full resource ID. | Failed – Log Analytics query API expects workspace GUID; request returned `PathNotFoundError`. |
| 2025-10-07T03:28:10Z | `az monitor log-analytics query --workspace law-skishop-auth-jpea --resource-group rg-yoshio-skishop --analytics-query "SigninLogs \| limit 5"` | Attempt to scope query by workspace name and resource group. | Failed – CLI command does not accept `--resource-group`; returned argument error. |
| 2025-10-07T03:28:30Z | `az extension list` | Confirm `log-analytics` CLI extension version to rule out tooling gaps. | Success – extension present (`1.0.0b1`). |
| 2025-10-07T03:30:59Z | `az monitor log-analytics query --workspace "/subscriptions/b0e96b0c-2a47-4b10-8993-a9e2d0802ee4/resourceGroups/rg-yoshio-skishop/providers/Microsoft.OperationalInsights/workspaces/law-skishop-auth-jpea" --analytics-query "SigninLogs \| limit 5" --debug` | Capture REST diagnostics explaining repeated `PathNotFoundError`. | Failed – confirmed API was invoked with resource ID and rejected with 404. |
| 2025-10-07T03:31:35Z | `az monitor log-analytics query --workspace 40b5bca7-8436-48dc-839a-fa8e3deb499f --analytics-query "SigninLogs \| limit 5"` | Verify Entra sign-in log ingestion using workspace GUID per API expectation. | Success – command executed but returned empty array (no sign-in events ingested yet). |
| 2025-10-07T03:31:55Z | `az monitor log-analytics query --workspace 40b5bca7-8436-48dc-839a-fa8e3deb499f --analytics-query "AuditLogs \| limit 5"` | Check Azure AD audit log flow into workspace. | Success – executed with empty result set (ingestion pending). |
| 2025-10-07T03:32:20Z | `az monitor log-analytics query --workspace 40b5bca7-8436-48dc-839a-fa8e3deb499f --analytics-query "SigninLogs \| getschema"` | Confirm SigninLogs table schema is provisioned even without data. | Success – schema returned with expected columns. |
| 2025-10-07T03:33:10Z | `az monitor log-analytics query --workspace 40b5bca7-8436-48dc-839a-fa8e3deb499f --analytics-query "AzureDiagnostics \| where ResourceProvider == 'MICROSOFT.KEYVAULT' \| limit 5"` | Validate Key Vault diagnostics are streaming into Log Analytics. | Success – retrieved recent `VaultGet` events confirming ingestion. |
| 2025-10-07T04:46:18Z | `az extension add --name aks-preview` | Ensure Azure CLI has the preview extension required for AKS workload identity and managed identity commands. | Success – CLI reported extension already installed (`No stable version... The installed extension 'aks-preview' is in preview`). |

> OAuth scope `Auth.Manage` and token version 2 were already present; updates validated via `az ad app show` (no changes required).



### Known Issues (Phase 1)

#### Issue1: `persistentBrowser.mode = "never"` を Graph API (beta) で設定できない

```text
Azure Entra ID への移行フェーズ1の一環として、条件付きアクセス ポリシー「SkiShop Staff MFA + Session Hardening」の永続ブラウザ無効化を Graph API (beta) で構成しようとしていますが、API の応答が一貫してエラーとなる事象が発生しています。以下に詳細を共有させてください。

■ 背景
- テナント ID: c57d9695-ac08-414b-b870-edf23acd23d7
- 対象ポリシー ID: 04eb6e92-088d-4232-86fa-355ab3c78011
- ポリシーは現在 report-only 状態で、サインイン頻度 12 時間の再認証を設定済みです。

■ 実施した操作
- CLI: az CLI 2.77.0
- コマンド例:
az rest --method patch
--url "https://graph.microsoft.com/beta/identity/conditionalAccess/policies/04eb6e92-088d-4232-86fa-355ab3c78011"
--headers '{"Content-Type":"application/json"}'
--body '{ "sessionControls": { "persistentBrowser": { "mode": "never", "isEnabled": true }, "signInFrequency": { "value": 12, "type": "hours", "isEnabled": true } } }'

- 追加で `clientAppTypes` や `signInRiskLevels` を変更したペイロードも複数パターン試行しました。

■ 期待した結果
- HTTP 200 が返り、ポリシーの `sessionControls.persistentBrowser.mode` が `never` に更新されること。

■ 実際の結果
- いずれの試行でも HTTP 400 エラー。
- グラフ API 応答例:

{ "error": { "code": "BadRequest", "message": "The server could not process the request because it is malformed or incorrect.", "innerError": { "message": "1032: ConditionalActionPolicy validation failed due to InvalidConditionsForPersistentBrowserSessionMode.", "date": "2025-10-07T03:02:13", "request-id": "a1bacd41-c80d-4487-8960-9491e6ed80d2" } } }

- レポート専用状態／サインインリスク条件の有無など複数パターンでも同じエラーとなり、API 側での制約を疑っています。

■ 既に試した回避策
- `clientAppTypes` を `["browser","mobileAppsAndDesktopClients"]` に限定。
- `signInRiskLevels` の条件を外した状態での PATCH。
- `persistentBrowser` セクションのみでの PATCH。
- いずれも結果は同じ (`InvalidConditionsForPersistentBrowserSessionMode`)。

■ 追加情報
- Graph API (beta) を利用しているため、バージョン差異に起因する制限の可能性があります。
- Azure Portal から直接設定する方法を検討していますが、移行自動化の観点で API を使いたい状況です。
```

#### Issue2: Entra `SigninLogs` がまだワークスペースに着弾していない

```text
Azure AD の診断設定 (skishop-aad-logs) を有効化してから 15 分以内の検証で、Log Analytics ワークスペース (law-skishop-auth-jpea) に `SigninLogs` のデータがまだ取り込まれていない状況です。CLI から `SigninLogs | limit 5` および `AuditLogs | limit 5` を実行した結果、スキーマは返却されるもののデータは空配列となりました。

■ 影響
- ダッシュボード設計の前提となるサンプルデータが取得できず、フィルタや可視化項目の確認ができません。
- 条件付きアクセスの動作検証用レポート (Report-only) も Log Analytics ベースでの分析が行えません。

■ 想定される原因
- 診断設定有効化直後であり、イベントが転送されるまで最大 30 分程度の伝搬遅延がある可能性。
- 直近で対象ユーザーのサインイン操作を行っておらず、そもそもイベントが生成されていない可能性。

■ 対応方針
- 30 分後に再度 `SigninLogs | limit 5` を実行して状況を確認。
- 必要に応じて対象ユーザーでのテストサインインを実施し、イベントを生成する。
- データが取得できない状態が継続する場合は Azure サポートに問い合わせ。
```


### Remaining Task
- `infra/bicep/phase1/main.bicep` などの IaC 整備（現在は手動構築のためコード化が必要）。
- 条件付きアクセス ポリシーを `enabled` へ切り替える前の 48 時間レポート監視と承認取り付け。
- 永続ブラウザ無効化 (`persistentBrowser.mode = "never"`) の適用方法確認（Azure Portal 操作または Microsoft サポート調査）。
- BFF アプリ登録へのリダイレクト URI / 委任権限設定の確定と適用。
- `SigninLogs` の伝搬確認 (再実行予定時刻 + テストサインイン実施) とダッシュボード要件の洗い出し。


## Phase 2 – コード & 設定変更 (2025-10-07)

| Timestamp (UTC) | Command | Purpose | Result |
| --- | --- | --- | --- |
| 2025-10-07T04:18:06Z | `./mvnw -pl projects/01-authentication-service -am test` | Regression test the authentication-service module after implementing the dual-provider resolver, JWKS service, and Flux manifest updates. | Failed – build aborted because embedded Postgres (via `PostgresTestContainer`) could not initialize `initdb` on the current macOS runner; identical issue observed before this change. |
| 2025-10-07T04:19:17Z | `./mvnw -pl projects/01-authentication-service -am test -Dtest=AzureOAuthTokenClientTest,JwksControllerTest` | Execute focused tests covering the new OAuth request factory delegation and JWKS controller behavior. | Success – verifies provider toggle logic and Problem+JSON handling while broader suite remains blocked on database dependency. |
| 2025-10-07T05:18:10Z | `printf 'AUTH_PROVIDER=KEYCLOAK\nAUTH_KEYCLOAK_ISSUER=https://keycloak.example.com/realms/ski-shop\nAUTH_KEYCLOAK_JWKS_URI=https://keycloak.example.com/realms/ski-shop/protocol/openid-connect/certs\nAUTH_DB_MI_ENABLED=false\nAUTH_DB_HOST=localhost\nAUTH_DB_PORT=5432\nAUTH_DB_NAME=auth_service\nAUTH_DB_USER=auth_user\nAUTH_DB_PASSWORD=ChangeMe123\nAUTH_DB_MI_CLIENT_ID=00000000-0000-0000-0000-000000000000\nAUTH_CACHE_REDIS_URI=redis://localhost:6379/0\nAUTH_LOG_LEVEL=INFO\n' > .env.auth.dummy` | Create dummy environment variable file recommended for local SkiShop Auth Service usage without embedding real secrets. | Success – `.env.auth.dummy` staged with sanitized defaults. |
| 2025-10-07T05:18:18Z | `export $(grep -v '^#' .env.auth.dummy | xargs)` | Load the dummy environment variables into the shell session to emulate recommended configuration. | Success – environment variables exported for current session. |
| 2025-10-07T05:18:25Z | `env | grep '^AUTH_'` | Verify that the dummy Auth Service environment variables are active. | Success – output shows the sanitized values plus existing Entra app metadata. |



