# Azure Entra ID + AKS 移行手順書

本書は、現在 Keycloak を前提としている認証サービスを Azure Entra ID（Azure AD）へ移行し、認証サービスを Azure Kubernetes Service (AKS) 上で運用するまでの手順を Phase ごとに整理したものです。対象は以下の成果物・サービスです。

- 認証サービス実装 [`projects/01-authentication-service`](projects/01-authentication-service)
- 付随するローカル開発スタック [`docker/docker-compose.auth-management.yml`](docker/docker-compose.auth-management.yml) および [`docker/keycloak/realm-skishop.json`](docker/keycloak/realm-skishop.json)
- FluxCD Kustomize マニフェスト [`infra/flux/authentication-service`](infra/flux/authentication-service)
- 他マイクロサービス（例: 在庫サービス [`projects/03-inventory-management-service`](projects/03-inventory-management-service)）の JWT バリデーション設定

---

## Phase 0 — 現状棚卸しとギャップ分析

### ゴール

- Keycloak 依存箇所の洗い出し
- Entra ID 連携に向けて不足している機能・設定の明確化
- 今後の変更範囲と影響範囲を可視化

### 0.1 コード & 設定の棚卸し

- デフォルト Issuer / JWKS URI  
  - 認証サービス: [`projects/01-authentication-service/src/main/resources/application.yml`](projects/01-authentication-service/src/main/resources/application.yml)  
    - `AUTH_ISSUER_URI` / `AUTH_JWK_SET_URI` のデフォルトが Keycloak (`http://localhost:8085/...`) を指している
  - 他サービス（例: 在庫サービス [`projects/03-inventory-management-service/src/main/resources/application.yml`](projects/03-inventory-management-service/src/main/resources/application.yml)）でも同様の既定値
- ローカル開発基盤：[`docker/docker-compose.auth-management.yml`](docker/docker-compose.auth-management.yml) に Keycloak コンテナと `realm-skishop.json` のプロビジョニング手順がハードコード
- JWKS API: [`projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/controller/JwksController`](projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/controller/JwksController.java) が未実装（ProblemDetail を返すスタブ）
- OAuth クライアント実装: [`AzureOAuthTokenClient`](projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/oauth/AzureOAuthTokenClient.java) は Entra ID 前提の処理を備えているが、ローカル実行（`docker-compose`）では Keycloak 固定値が環境変数として注入されている

### 0.2 影響範囲整理

- 構成変更: Keycloak コンテナ削除、Entra ID / API Management への接続情報追加
- Secrets: `AUTH_CLIENT_SECRET` などを Azure Key Vault へ移行、AKS では Managed Identity を利用
- テスト: Keycloak の Token 取得に依存しているレポートや検証スクリプトを Entra ID 用に置換
- Flux マニフェスト: [`infra/flux/authentication-service/base/deployment.yaml`](infra/flux/authentication-service/base/deployment.yaml) の環境変数・Secret 参照を Azure 用に拡充

### 0.3 ギャップ一覧

| 項目 | 現状 | 必要な対応 |
| --- | --- | --- |
| Issuer/JWKS | Keycloak 固定 | Entra ID テナントごとのエンドポイントへ変更（環境変数・Secret管理） |
| OAuth Client | Azure 実装あるが設定値不足 | `tenantId`, `clientId`, `scope` を環境から供給、Secret 管理を刷新 |
| JWKS キャッシュ | 未実装 | Entra ID のメタデータをフェッチ＋キャッシュする実装 |
| ローカル開発 | Keycloak コンテナ | Entra ID テストテナント or Microsoft Entra External ID (B2C) を利用、開発者向け設定ドキュメント更新 |
| CI/CD | Keycloak 前提の smoke/k6 | Entra ID を用いた E2E テストシナリオへ差し替え |
| Feature Flag | プロバイダ切替機構なし | `AUTH_PROVIDER` を導入し、Keycloak をデフォルトにしたまま Entra ID を選択可能にする |

---

## Phase 1 — Azure Entra ID 基盤整備

### ゴール

- Entra ID テナントに API / クライアントアプリ登録を完了
- スコープ・アプリロール・リダイレクト URI を整備
- Azure CLI / IaC による再現可能な設定手順を確立

### 1.1 前提準備

- Azure サブスクリプションと Entra ID テナント（例: `contoso.onmicrosoft.com`）
- Azure CLI 2.60+、`az login` 済
- Terraform or Bicep の採用可否決定（推奨: IaC で追跡）

### 1.2 アプリ登録 (Azure CLI 例)

```bash
TENANT_ID=$(az account show --query tenantId -o tsv)

# 認証サービス (機密クライアント / バックエンド API)
AUTH_APP_ID=$(az ad app create \
  --display-name "SkiShop Authentication Service" \
  --sign-in-audience AzureADMyOrg \
  --identifier-uris "api://skishop-auth-service" \
  --web-redirect-uris "https://api.skishop.dev/auth/callback" \
  --query appId -o tsv)

# API Scope (OAuth2 Permission) を追加
cat <<'JSON' > scope.json
[
  {
    "adminConsentDescription": "Allows managing SkiShop auth sessions",
    "adminConsentDisplayName": "Manage authentication sessions",
    "id": "REPLACE-WITH-UUID",
    "isEnabled": true,
    "type": "Admin",
    "value": "Auth.Manage"
  }
]
JSON

# UUID を生成して scope.json の `REPLACE-WITH-UUID` を置換
uuidgen | tr '[:upper:]' '[:lower:]' | xargs -I{} sed -i '' "s/REPLACE-WITH-UUID/{}/" scope.json

az ad app update \
  --id "$AUTH_APP_ID" \
  --set api.oauth2PermissionScopes=@scope.json \
  --set api.requestedAccessTokenVersion=2

# サービス プリンシパルを作成（マネージド ID 連携用）
az ad sp create --id "$AUTH_APP_ID"

# クライアント資格情報用シークレット
AUTH_CLIENT_SECRET=$(az ad app credential reset \
  --id "$AUTH_APP_ID" \
  --append \
  --display-name "auth-service-server" \
  --query password -o tsv)

rm scope.json
```

### 1.3 スコープとアプリロール

- `api://{AUTH_APP_ID}/.default` を API 既定スコープに設定
- 追加ロール例
  - `Auth.Session.Read`
  - `Auth.Session.Write`
  - `Auth.Session.Admin`
- カスタム クレーム:  
  - `roles` を有効化  
  - `ipaddr`, `auth_time`, `xms_cc` など条件付きアクセス用クレームの確認

### 1.4 フロントエンド / BFF アプリ登録

- SPA or BFF 用公開クライアントを登録し、PKCE + SPA リダイレクト URI を設定
- BFF から認証サービス API に委任権限を付与 (`Auth.Manage`)

### 1.5 運用要件

- 条件付きアクセス (MFA, デバイス準拠)
- トークン ライフサイクル（アクセストークン 10 分、リフレッシュ 14 日）を Entra ポリシーで調整
- 監査ログ / サインインログの保管 (Log Analytics, Sentinel 連携)

### 1.6 IaC 化

- Bicep/Terraform モジュールにアプリ登録、スコープ、アプリロール、サービスプリンシパル作成を取り込む
- PRD・STG のクライアント秘密情報は Key Vault へ格納
- `infra/bicep/phase1/main.bicep` を利用し、Log Analytics + Key Vault の構成・ガバナンスタグ・診断設定を一括反映
  - `az deployment group create` で `rg-yoshio-skishop-entraid-aks-new` へデプロイし、Workspace/Key Vault (`kv-yoshio-skishop-auth-jpea` などグローバル一意な名前) の ID を出力
  - 出力された Workspace ID は Azure AD 診断設定や Sentinel 連携に流用
  - Key Vault の RBAC 割当や Managed Identity 権限付与は後続 Phase でモジュール化（アウトボックス／サービスバスを含む）

### 1.7 条件付きアクセス ポリシー

- ポリシー名: `SkiShop Staff MFA + Session Hardening`
- 対象: `STAFF` グループ（Object ID `STAFF_GROUP_OBJECT_ID`）を包含、ブレークグラス アカウントを除外
- 対象アプリ: 認証サービス & BFF のアプリケーション (Object ID 指定)
- 許可制御: MFA を必須 (grantControls.builtInControls = `mfa`)
- セッション制御: サインイン頻度 12 時間、永続ブラウザ無効 (`persistentBrowser.mode = "never"`)
- リスク条件: サインイン リスク 中/高 を評価 (将来的に Identity Protection 指標を追加)
- 実装手順:
  1. `scripts/entra/phase1/create-conditional-access-policy.sh` を使用。Graph API (beta) で作成→初期は `report-only`。
  2. `POLICY_STATE=enabledForReportingButNotEnforced` で 48h モニタリング → 成功率/失敗率 KPI を確認。
  3. 監査完了後 `POLICY_STATE=enabled` で再実行し本番化（RBAC: Global Admin / Security Admin）。
  4. ポリシー適用前にサインインログのフィルタで影響ユーザーを可視化 (`Sign-in logs -> Conditional Access -> Report-only`)。

### 1.8 監査ログ / サインインログ

- Log Analytics ワークスペース: `law-yoshio-skishop-auth`（Retention >= 180 日）
- Azure AD 診断設定: `/providers/Microsoft.aadiam/diagnosticSettings`
  - カテゴリ: `AuditLogs`, `SignInLogs`, `ProvisioningLogs`, `NonInteractiveUserSignInLogs`, `ServicePrincipalSignInLogs`, `RiskyUsers`, `RiskyServicePrincipals`, `UserRiskEvents`, `ServicePrincipalRiskEvents`
  - 実行スクリプト: `scripts/entra/phase1/configure-logs.sh`
  - 成功後に `AzureMonitor -> Logs` で `SigninLogs | where AppId == "1053c416-6989-416d-93fd-51f4886999bb"` を用いて動作確認
- Key Vault 診断設定: Bicep で `AuditEvent` / `AzurePolicyEvaluationDetails` / `AllMetrics` を Log Analytics へ送信
- 監査ガードレール:
  - Log Analytics ワークスペースで `auth_audit_retention_days` メトリクスを定義し、閾値 170 日で警告
  - Microsoft Sentinel (将来導入) で `Impossible travel`, `Legacy protocol usage` アラートを有効化
- 運用 Runbook:
  - 週次で `SigninLogs` の `Status.ErrorCode` 分布を確認し、MFA ポリシー影響を検証
  - 失敗が閾値 ( >2% ) を超えた場合はポリシーを `report-only` に戻し、対象ユーザーと端末状態を調査

---

## Phase 2 — コード & 設定変更

### ゴール

- Keycloak 実装を温存しつつ、Feature Flag (`AUTH_PROVIDER`) により Entra ID と Keycloak を安全に切り替え可能にする
- Entra ID 用の設定・ライブラリを追加しても既存ルートに破壊的変更を入れない
- プロバイダごとの JWKS/Token 取得処理を実装し、必要なキャッシュや監視を追加
- ローカル／テスト用設定を両プロバイダで再利用できるようリフレッシュ
- 変更点に対応したテスト・ドキュメント更新

### 2.1 設定ファイル修正

- [`projects/01-authentication-service/src/main/resources/application.yml`](projects/01-authentication-service/src/main/resources/application.yml)
  - 既定値は従来通り Keycloak を指し、Feature Flag で `AUTH_PROVIDER=azureEntraID` のときだけ Entra ID の値を読み込むよう条件付きプレースホルダを追加
  - Entra ID 用の新セクション (`auth.azure.*`) を追加し、`AUTH_TENANT_ID`／`AUTH_CLIENT_ID`／`AUTH_SCOPE` 等は環境変数で上書き
  - Keycloak 固有の `AUTH_TOKEN_ENDPOINT` は残しつつ、Entra ID 用に `AUTH_AZURE_TOKEN_ENDPOINT` を導入。Flag に応じてプロパティから参照先を切り替える
  - ローカル開発向け `application-local.yml` では `AUTH_PROVIDER=keycloak` をデフォルトとし、Entra ID を試験する際のみ上書き
- 他サービスでは即時の既定値変更は行わず、`AUTH_PROVIDER` に連動した条件分岐設定に差し替える（例: [`projects/03-inventory-management-service/src/main/resources/application.yml`](projects/03-inventory-management-service/src/main/resources/application.yml)）

### 2.2 JWKS コントローラ実装

- [`JwksController`](projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/controller/JwksController.java) を以下方針で実装
  - `AUTH_PROVIDER` を参照し、Keycloak の場合は既存のエンドポイント (`AUTH_JWK_SET_URI`) を透過的に返却、Entra ID の場合は Azure メタデータ (`/.well-known/openid-configuration`) から `jwks_uri` を解決
  - 署名キーのキャッシュ（Redis or Caffeine）＋ TTL (5 分) + ETag / Cache-Control 準拠。プロバイダごとにキャッシュキーを分離
  - 失敗時のフォールバック & メトリクス (`auth.jwks.fetch.latency`, `auth.jwks.fetch.failure_count`) をプロバイダラベル付きで記録
  - 例外時は Problem+JSON (type=`/problems/jwks-unavailable`, status=503) を返却し、Feature Flag を Keycloak へ戻すロールバック手順を Runbook に追記

### 2.3 OAuth クライアント調整

- [`AzureOAuthTokenClient`](projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/oauth/AzureOAuthTokenClient.java)
  - `scope` や `tokenEndpoint` を Feature Flag に応じて切り替え可能なファクトリに委譲し、Keycloak 用の既存ロジックは維持
  - `client_secret` を未設定＝マネージド ID を用いる場合の処理分岐は Entra ID 経路のみ有効化
  - 失敗ログに `correlation_id` (Entra 応答) を含めつつ、Keycloak 経路では従来のログフォーマットを保持
- [`OAuthClientProperties`](projects/01-authentication-service/src/main/java/com/skishop/platform/authentication/config/OAuthClientProperties.java)
  - プロバイダごとの設定セクションを追加し、`resolvedTokenEndpoint()` や `resolvedIssuerUri()` は `AUTH_PROVIDER` を参照してフェイルファスト
  - Feature Flag が未設定の場合は Keycloak をデフォルトとするセーフティを追加

### 2.4 ローカル開発戦略

- 選択肢A: Azure Developer Tenant + Public Preview の Entra External ID (B2C) を利用し、`AUTH_PROVIDER=azureEntraID` で検証
- 選択肢B: Keycloak をデフォルト (`AUTH_PROVIDER=keycloak`) とし、Entra ID を試験する際に `.env` で一時的に切り替える
- `docker-compose`:
  - Keycloak コンテナはそのまま残し、追加で Entra ID 接続に必要な環境変数テンプレートを `.env.sample` に追記
  - `AUTH_PROVIDER` の値を変更した場合でも DB / Redis などは共通利用できるよう設定ファイルを整理
- ドキュメント更新: [`projects/01-authentication-service/README.md`](projects/01-authentication-service/README.md) にプロバイダ切替手順とロールバック手順を追記

### 2.5 テスト更新

- 単体テスト
  - `AzureOAuthTokenClientTest` や `JwksControllerTest` で Keycloak/Entra ID 両経路の分岐をカバレッジ
- 契約 / 統合テスト
  - 既存の Keycloak シナリオを維持しつつ、Entra ID 用の Postman / k6 コレクションを追加。CI では Feature Flag を切り替えて2パターン実行
- セキュリティテスト
  - トークン検証（`aud`, `iss`, `roles`, `scp`）をプロバイダごとに検証
  - `SAFE_AUTH_ENFORCEMENT` と `AUTH_PROVIDER` の組み合わせで動作が破綻しないことを確認

### 2.6 備考

#### 2.6.1 再利用できる主なコード

- `com.skishop.platform.authentication.oauth.AzureOAuthTokenClient`：Entra ID とのトークン交換処理が実装済み。Feature Flag 経由でエンドポイントやスコープを挿し替えるだけで活用可能。
- `com.skishop.platform.authentication.config.OAuthClientConfiguration`／`OAuthClientProperties`：WebClient・Resilience4j 設定を流用し、プロバイダ別プロパティを結び付ければ改修量を最小化できる。
- `com.skishop.platform.authentication.config.SecurityConfig`：Resource Server 設定を維持しつつ、`issuer-uri`／JWK 解決を Flag 判定に合わせて切り替えるだけで対応可。
- `com.skishop.platform.authentication.AuthenticationServiceApplication`：`@EnableConfigurationProperties` に新プロパティを追加登録すれば既存の起動パスを壊さない。
- 既存テスト（例：`AzureOAuthTokenClientTest`）や Postman/k6 コレクション：Keycloak シナリオをベースに Entra ID の分岐テストを追加すれば再利用できる。

#### 2.6.2 追加・改修が必要なコード

- Feature Flag 判定：`AUTH_PROVIDER` を解釈し、Keycloak をデフォルトとしつつ Entra ID へ切り替える `AuthProviderResolver`（仮称）を新設。
- プロバイダ別設定バインド：`auth.keycloak.*` と `auth.azure.*` をマッピングするプロパティクラスを追加し、`OAuthClientProperties` が参照できるようにする。
- JWKS フェッチサービス：`JwksController` から委譲する `JwksService`（キャッシュ・メトリクス・失敗時のロールバックを内包）を新規実装。
- トークン要求ファクトリ：`AzureOAuthTokenClient` へフォームデータやトークンエンドポイントを供給する `OAuthRequestFactory`（仮称）を導入し、プロバイダごとの差分を吸収。
- 設定ファイル／Flux ConfigMap：`application.yml`、`application-local.yml`、`infra/flux/.../deployment.yaml` などに `AUTH_PROVIDER` とプロバイダ別セクションを追加。
- テスト強化：Feature Flag 切替時のユニット・統合・契約テスト、k6 スクリプトの Entra ID バリエーションを追加し、CI で 2 ルート検証を行う。

#### 2.6.3 追加実装に推奨するパッケージ構成

- `com.skishop.platform.authentication.identity.provider`：`AuthProviderType`（enum）、`AuthProviderResolver`、`AuthProviderProperties` などプロバイダ判定ロジックを配置。
- `com.skishop.platform.authentication.config.provider`：Feature Flag とプロバイダ別設定を束ねるコンフィグレーション（`AuthProviderConfiguration`、`KeycloakProperties`、`AzureEntraProperties` など）を格納。
- `com.skishop.platform.authentication.jwks`：`JwksService`、キャッシュ制御、メトリクス計測クラスを配置し、`JwksController` から利用。
- `com.skishop.platform.authentication.oauth.factory`：フォームデータ生成やエンドポイント解決を行うファクトリ／ヘルパを配置し、`AzureOAuthTokenClient` からの依存を明確化。
- 既存パッケージ（`controller`, `config`, `oauth`, `support` など）は破壊的変更を避け、必要最小限の差し込みに留める。

---

## Phase 3 — インフラ (AKS / Flux / Secrets)

### ゴール

- AKS 上で動作するためのマニフェストとシークレット管理を更新
- Azure Key Vault / Secret Store CSI / Managed Identity を活用した安全な秘密情報取り扱い
- CI/CD パイプラインで AKS へのデプロイを自動化

### 3.1 シークレット管理刷新

- Managed Identity (Azure AD Workload Identity) を AKS に設定し、Entra ID 経路で必要となるシークレットのみを追加
- Azure Key Vault に以下を格納
  - `AUTH_CLIENT_SECRET`（Entra ID 用）
  - Service Bus 接続情報（必要なら）
  - DB / Redis パスワード（両プロバイダ共通）
- Secret Store CSI Driver マニフェスト追加
  - `infra/flux/authentication-service/base/deployment.yaml` に CSI ボリューム＋環境変数マッピングを実装し、`AUTH_PROVIDER` に応じてマウント対象 Secret を切り替え
  - フォールバックとして `authentication-service-secrets` Secret は local-dev と Keycloak 継続利用ケース向けに保持
- マネージド ID へのロール付与（例）:  

  ```bash
  AKS_MI_OBJECT_ID=$(az aks show -g "$RESOURCE_GROUP" -n "$AKS_NAME" --query identityProfile.kubeletidentity.objectId -o tsv)
  KV_ID=$(az keyvault show -g "$RESOURCE_GROUP" -n <key-vault-name> --query id -o tsv)
  az role assignment create --assignee-object-id "$AKS_MI_OBJECT_ID" --assignee-principal-type ServicePrincipal --role "Key Vault Secrets User" --scope "$KV_ID"
  SERVICEBUS_ID=$(az servicebus namespace show -g "$RESOURCE_GROUP" -n <servicebus-namespace> --query id -o tsv)
  az role assignment create --assignee-object-id "$AKS_MI_OBJECT_ID" --assignee-principal-type ServicePrincipal --role "Azure Service Bus Data Sender" --scope "$SERVICEBUS_ID"
  ```

### 3.2 Flux マニフェスト更新

- [`infra/flux/authentication-service/base/deployment.yaml`](infra/flux/authentication-service/base/deployment.yaml)
  - `AUTH_PROVIDER` を ConfigMap / Feature Flag サービスから注入し、Keycloak をデフォルトとする
  - Entra ID のみ必要な `AUTH_ISSUER_URI`, `AUTH_JWK_SET_URI`, `AUTH_TENANT_ID`, `AUTH_CLIENT_ID`, `AUTH_SCOPE` を追加し、Keycloak 経路では未使用でもエラーにならないよう optional に設定
  - サービスバス設定 (`AUTH_OUTBOX_SERVICE_BUS_NAMESPACE`, `AUTH_OUTBOX_SERVICE_BUS_TOPIC`) は両プロバイダ共通で扱い、Entra ID 切替時のみ Managed Identity のロールを有効化
  - Pod Identity / Workload Identity 用アノテーションは Feature Flag が `azureEntraID` のときだけ overlay で適用
- Namespace / RBAC
  - `Managed Identity` が Key Vault / Service Bus にアクセスできる Role Assignment を IaC 化
- Ingress / API Management
  - TLS 証明書を Key Vault 経由で提供
  - `/api/v1/auth/*` を API Management で保護し、Entra ID の JWT バリデートポリシーを適用

### 3.3 AKS 構築（例）

```bash
RESOURCE_GROUP="rg-skishop-auth"
AKS_NAME="aks-skishop-prod"

az group create -n "$RESOURCE_GROUP" -l japaneast
az aks create \
  -g "$RESOURCE_GROUP" \
  -n "$AKS_NAME" \
  --enable-oidc-issuer \
  --enable-workload-identity \
  --node-count 3 \
  --enable-managed-identity

# Flux 設定 (GitOps)
flux bootstrap github \
  --owner=<github-org> \
  --repository=Spec-Driven-Dev \
  --path=infra/flux/authentication-service/overlays/prod \
  --personal
```

### 3.4 パイプライン更新

- GitHub Actions / Azure DevOps YAML に以下追加
  - `az login --federated-token` で Workload Identity 利用
  - `kubectl apply -k infra/flux/authentication-service/overlays/<env>`
- セキュリティゲート
  - `az account get-access-token --resource-type oss-rp` で AKS 連携検証
  - `kubectl get pods` でデプロイヘルス監視
  - `mvn -pl projects/01-authentication-service verify` を最低限実行

### 3.5 監視・ロギング

- Azure Monitor + Container Insights を有効化
- Entra ID サインインログとアプリログを Log Analytics に転送。Keycloak 運用時は現行ダッシュボードを維持し、切替時に比較可能なメトリクスを追加
- メトリクス: `auth.session.create.latency`, `auth.oauth.retry.count`, `auth.jwks.fetch.failure_count`（`provider` ラベル付き）

---

## Phase 4 — 連携サービス更新と総合検証

### ゴール

- Downstream サービス（在庫など）が Entra ID トークンを正しく検証できるようにする
- E2E シナリオで回帰テストを実施
- 運用 Runbook とドキュメント更新

### 4.1 連携サービス設定

- 在庫 / ユーザー管理サービスなどでも `AUTH_PROVIDER` を導入し、Keycloak を既定値とした上で Entra ID 切替に備える
- API Management でスコープ割当を行う際は Feature Flag と連動できるようポリシーを段階的に適用（プレビュー用のルートを追加し、既存ルートは Keycloak のまま）
- `Authorization` ヘッダに含まれる `roles`, `scp`, `tid` をプロバイダ別に検証する Spring Security 設定を見直す（Keycloak 用マッパーは維持）

### 4.2 テスト

- 単体：`mvn -pl projects/* test`
- 契約：OpenAPI / AsyncAPI の後方互換性検証
- 統合：Entra ID から取得した PKCE コードを用いたセッション確立 (Postman/k6)
- 負荷：k6 `docs/k6/auth-login-refresh-smoke.js` を Entra ID トークン前提にアップデートし実行
- Chaos：Service Bus 遅延、Entra ID トークン発行失敗を Resilience4j のリトライで吸収できるか検証

### 4.3 ドキュメント更新

- `README.md`、`docs/phase*-readiness-checklist` を両プロバイダ対応として改訂し、Feature Flag の切替手順とロールバック手順を明示
- 新しい Runbook（トークン失効、MFA 障害時の対応）を追加。Keycloak へ切り戻す際のチェックリストを併記
- サポートチーム向け FAQ：Entra ID 側アラート発生時と Keycloak 側アラート発生時の影響範囲を区別して記載

---

## Phase 5 — カットオーバー & 運用

### ゴール

- 本番トラフィックを Keycloak から Entra ID へ切り替え
- ロールバック戦略と監視体制を用意
- Keycloak 関連リソースの廃止

### 5.1 カットオーバー手順

1. STG 環境で `AUTH_PROVIDER=azureEntraID` を 1 週間以上安定稼働させ、Keycloak 経路は `AUTH_PROVIDER=keycloak` で並行稼働（データ整合性を比較）
2. 本番で Feature Flag を段階的に切替：Blue/Green デプロイで新 Pod に `AUTH_PROVIDER=azureEntraID` を注入し、旧 Pod は Keycloak のまま
3. API Management の認証ポリシーを Canary ルートで Entra ID に切替し、問題無ければ全量リリース
4. 5 分モニタリング：`auth.session.create` 5xx、`OAuthProviderException` レート、Service Bus DLQ、Keycloak 側メトリクスの減少を監視
5. 正常確認後、Keycloak 経路を段階的に無効化（Flag を戻せる状態で 24 時間待機）

### 5.2 ロールバック

- Feature Flag を `AUTH_PROVIDER=keycloak` に戻し、Flux/CI で即時反映
- API Management ポリシーを旧設定に戻し、Entra ID 用のルールは “disabled” のまま保持
- Keycloak Realm / Docker Compose は常に最新状態を維持し、切り戻し時に追加オペレーションが不要なようバックアップを日次取得

### 5.3 Keycloak 廃止作業（任意）

- Entra ID 運用が 90 日以上安定し、切り戻しリスクが許容可能になった段階で実施
- Docker Compose / Terraform から Keycloak 関連定義を削除する場合は別ブランチでレビューを受け、Rollback 手順を明記
- `docker/keycloak/realm-skishop.json` などは `archive/` へ移動し、いつでも復元できるよう Azure Blob 等に保存
- 監査ログにカットオーバー記録 (`Audit.Security.EventLogged`) と Keycloak 廃止判断の根拠を残す

### 5.4 運用ポリシー

- Entra ID 条件付きアクセスのレビュー (四半期)
- App Secret ローテーション (180 日ポリシー、Managed Identity へ移行を促進)
- 残存リスク（Entra ID 障害時のバックアップ戦略）を文書化し、再評価日を設定

---

## 付録

### A. 変数まとめ

| 環境変数 | 説明 | 取得元 |
| --- | --- | --- |
| `AUTH_TENANT_ID` | Entra ID テナント ID | `az account show --query tenantId` |
| `AUTH_CLIENT_ID` | 認証サービス アプリ登録 | `az ad app show --id <APP_ID>` |
| `AUTH_CLIENT_SECRET` | アプリ資格情報 | Key Vault Secret |
| `AUTH_SCOPE` | `api://skishop-auth-service/Auth.Manage offline_access openid profile`<br>（クライアント クレデンシャル利用時は `api://<APP_ID>/.default`） | Entra ID アプリ登録 |
| `AUTH_ISSUER_URI` | `https://login.microsoftonline.com/<TENANT_ID>/v2.0` | 固定値 (テナント差し替え) |
| `AUTH_JWK_SET_URI` | `https://login.microsoftonline.com/<TENANT_ID>/discovery/v2.0/keys` | 固定値 |
| `AUTH_AUDIENCE` | API Management 発行の Audience | API 定義に合わせる |
| `AUTH_PROVIDER` | 利用する認証プロバイダ（`keycloak` / `azureEntraID`） | Feature Flag / App Configuration |

### B. 検証チェックリスト

- [ ] `mvn -pl projects/01-authentication-service verify` が成功
- [ ] Flux が最新マニフェストを同期 (`flux reconcile kustomization authentication-service`)
- [ ] AKS Pod が Managed Identity で Key Vault にアクセスできる
- [ ] Entra ID サインインログに認証サービスのトークン交換が記録されている
- [ ] API Management で JWT 署名検証ポリシーが Entra ID 向けに更新済み
- [ ] 監査イベント `Identity.User.Login` が Service Bus へ正しく publish されている

---

以上が Keycloak→Azure Entra ID および AKS への移行計画です。各 Phase 完了時点で設計レビューとセキュリティレビューを実施し、残存リスクを記録・承認してください。
