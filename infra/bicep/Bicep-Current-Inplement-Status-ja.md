# 認証サービス基盤向け Bicep 移行計画

> **スコープ**: シェルベースのプロビジョニングスクリプト (`scripts/infra/1-4`)、ブートストラップ用の `.env.auth.dummy` 変数、および `tmp/auth-aks.env` を置き換え、PostgreSQL Flexible Server、仮想ネットワーク、AKS クラスター、クラスター内 Redis、マネージド ID、Azure AD 連携、Flux ベースの Spring Boot デプロイ、VPN (Point-to-Site) 設定補助アーティファクトを網羅した再現性のある Bicep ドリブンのデプロイメントへ移行する。

## 1. 目的と成功基準

- **Infrastructure as Code**: 現在 Bash スクリプトでプロビジョニングしているすべての Azure リソースを、パラメーター化された再利用可能テンプレートを備えた Bicep モジュールで記述する。
- **同等性と完全性**: スクリプトが作成・設定しているすべてのリソース/機能に対し、宣言的定義またはポストプロビジョニング自動化（デプロイスクリプト、Flux ブートストラップ等）を用意する。
- **冪等なデプロイ**: Bicep デプロイを再実行しても手動クリーンアップなしに所望状態へ収束すること。
- **運用入力の整備**: 環境変数ファイルを厳密に型付けされた Bicep パラメーターに置き換え、必要に応じて環境（dev/uat/prod）ごとのパラメーターファイルを分離する。
- **セキュリティとベストプラクティス**: マネージド ID、Key Vault シークレット、プライベートネットワーキングを活用し、Azure ランディングゾーン標準（命名、タグ付け、RBAC スコープ、診断設定）に準拠する。

## 2. 現行資産の棚卸しとギャップ

| スクリプト/ファイル | 現状の責務 | Bicep で求められるカバレッジ |
|-------------|------------------------|----------------------------|
| `1-create-auth-postgres-flexible.sh` | リソースグループ、仮想ネットワークとサブネット、プライベート DNS、PostgreSQL Flexible Server、ID 割り当て、Entra 管理者、AKS クラスター作成、フェデレーテッド資格情報、VNET ピアリング前提条件 | ネットワーキング、PostgreSQL、AKS、マネージド ID、DNS リンク、フェデレーテッド資格情報向け専用モジュール。SKU/HA/拡張を設定可能にすること |
| `2-configure-p2s-vpn-aad.sh` | Azure AD アプリ（サーバー/クライアント）の作成、AAD 認証対応の P2S VPN ゲートウェイ設定、クライアントパッケージ生成 | CLI コマンドを実行するデプロイスクリプトリソース（Graph には自動化 ID が必要）。出力は Storage/KeyVault へ格納し、前提条件を文書化 |
| `3-create-db-table.sh` | Entra トークンで接続し、データベース/スキーマ/権限/既定権限を作成 | `Microsoft.Resources/deploymentScripts` を用いた、マネージド ID 資格情報で動作するポストデプロイスクリプト（PowerShell/Bash） |
| `4-deploy-auth-service-to-aks.sh` | ACR の存在確認、AKS へのプル権限付与、必要に応じたイメージビルド&プッシュ、namespace/secret 設定、Flux オーバーレイ適用、Spring Boot アプリ & Redis デプロイ | ACR + ロール割り当て、マニフェストをブートストラップする Flux 設定（または Kubernetes 拡張による Helm リリース適用）、Kubernetes シークレット投入（拡張経由）、Redis Helm リリースの Bicep モジュール |
| `.env.auth.dummy` & `tmp/auth-aks.env` | 環境変数の提供 | Bicep パラメーターファイルと Key Vault シークレットへ変換 |

**解消すべき既知ギャップ:**

- AAD アプリケーションオブジェクトは ARM/Bicep で直接管理できないため、Microsoft Graph 権限を付与したマネージド ID でデプロイスクリプトを活用する必要がある。
- Redis は現在 Kubernetes マニフェストでデプロイしているため、GitOps モデルを維持するには Bicep から Flux もしくは Helm をブートストラップする必要がある。
- クライアントシークレットや DB 資格情報などのシークレットは Key Vault に配置し、AKS アドオンまたはワークロード ID 経由で参照することでプレーンテキスト環境変数を避ける。

## 3. 目標となる Bicep アーキテクチャ

```text
infra/bicep/
├── main.bicep                       # モジュールを統括するエントリーポイント
├── modules/
│   ├── resourceGroup.bicep
│   ├── networking.bicep             # VNet、サブネット、委任、DNS リンク
│   ├── postgres-flexible.bicep      # サーバー、設定、管理者、ID
│   ├── managedIdentity.bicep
│   ├── federatedCredential.bicep
│   ├── acr.bicep
│   ├── aks.bicep                    # AKS クラスター、ノードプール、アドオン
│   ├── aksExtensions.bicep          # Azure Monitor、GitOps/Flux など
│   ├── logAnalyticsWorkspace.bicep  # Container Insights/診断向けワークスペース
│   ├── redisHelm.bicep (デプロイスクリプトまたは Kubernetes 拡張を利用)
│   ├── vpnGateway.bicep             # P2S ゲートウェイ（VNet 設定を含む）
│   ├── keyVault.bicep               # AAD/DB 向けシークレットと MI アクセス
│   ├── deployment-script-aad.bicep  # AAD アプリ作成をカプセル化
│   └── deployment-script-dbinit.bicep
├── parameters/
│   ├── dev.json
│   ├── uat.json
│   └── prod.json
└── README.md (デプロイ手順)
```

### モジュールの責務

1. **resourceGroup**: 目的のリソースグループが未作成の場合のオプション作成/検証（既存の場合は `existing` キーワードで参照）。
2. **networking**: VNet、AKS サブネット（委任付き）、DB サブネット、必要に応じたゲートウェイサブネット、プライベートエンドポイント、プライベート DNS ゾーン + リンクを作成。CIDR ブロックはパラメーター化。
3. **postgres-flexible**: HA、ストレージ、`pg_stat_statements` 拡張、AAD 認証、サーバーパラメーターを備えたサーバーをデプロイし、プライベート DNS レコード向け FQDN/出力を提供。
4. **managedIdentity**: ワークロード向けユーザー割り当てマネージド ID をプロビジョニングし、プリンシパル/クライアント ID を出力。
5. **federatedCredential**: `Microsoft.ManagedIdentity/userAssignedIdentities/federatedIdentityCredentials` を用いて AKS ワークロード ID と整合させる。
6. **acr**: ACR を作成し、診断ログを付与、AKS ノードプールおよび MI へのプル権限を割り当て。
7. **aks**: RBAC、マネージド ID、aadProfile、Azure CNI、ネットワークプラグイン、Secret Store CSI ドライバー、OIDC イシューアを備えた AKS をデプロイ。
8. **aksExtensions**: Container Insights、Azure Policy、GitOps/Flux ブートストラップを構成し、リポジトリパス (`infra/flux/authentication-service`) を参照。
9. **logAnalyticsWorkspace**: Log Analytics ワークスペースをデプロイし、AKS/Container Insights と診断設定を接続。
10. **redisHelm**: `Microsoft.KubernetesConfiguration/fluxConfigurations` や GitOps 経由 HelmRelease を用いて Redis デプロイを確実化し、レプリカ数・永続化・リソース制限を渡す。
11. **vpnGateway**: VPN ゲートウェイと P2S 構成をセットアップし、AAD 設定用の出力をデプロイスクリプトに提供。
12. **keyVault**: Graph スクリプトで生成したクライアントシークレットなどを保管し、MI と AKS アドオン向けアクセス ポリシーを設定。
13. **deployment-script-aad**: マネージド ID で CLI コンテナーを実行し、Azure AD アプリとシークレットを作成/更新。出力は Key Vault パラメーターで参照。
14. **deployment-script-dbinit**: マネージド ID アクセストークンを用いて PostgreSQL 初期化を行い、DB/スキーマ/権限を作成。

## 4. 移行ワークフロー

1. **準備**
   - Azure CLI 拡張機能（`aks-preview`、`rdbms-connect`、`k8s-configuration`）が GA か、REST API 相当があるか確認する。
   - デプロイスクリプト実行に必要な RBAC + Graph 権限（`Application.ReadWrite.All`、`AppRoleAssignment.ReadWrite.All`）を自動化用マネージド ID に割り当てる。
   - 既存の `.env` ファイルからすべての環境値を収集し、型と説明を付けた Bicep パラメーターへマッピングする（文字列、整数、CIDR など）。

2. **モジュール実装シーケンス**
   1. `networking.bicep` を作成し、破壊的変更がないことを `what-if` で確認。
   2. サブネットと ID を参照する `postgres-flexible.bicep` を追加し、サンドボックス RG で `az deployment sub create` を用いて作成テスト。
   3. `managedIdentity` と `federatedCredential` モジュールを実装し、`postgres-flexible` モジュールが管理者割当用 ID を利用できるようにする。
   4. `acr.bicep` と `aks.bicep` を同時に開発し、プル権限を接続。`existing` プリンシパル ID を利用した `roleAssignments` を含める。
   5. `logAnalyticsWorkspace.bicep` を作成し、診断用にワークスペース ID/顧客 ID を出力。
   6. `aksExtensions` を拡張し、Flux をデプロイして Container Insights をワークスペースに接続。スクリプト 4 で利用していた Git リポジトリ/ブランチを指定する。
   7. `deployment-script-dbinit` と `deployment-script-aad` を作成し、コンテナーイメージに必要なツール（`az`、`psql`）を備える。
   8. シークレット配信用に `keyVault` モジュールを追加。
   9. `vpnGateway.bicep` を構成して P2S ゲートウェイを生成し、AAD デプロイスクリプトと連携する出力を提供。
   10. Flux 値経由でクラスター内 Redis を再現する `redisHelm.bicep` を導入。

3. **パラメーター化とシークレット管理**
   - 一貫したタグ付けのために中央 `globalTags` オブジェクトを導入。
   - クライアントシークレットには `secureString` パラメーターを使用。デプロイスクリプトで生成した場合は Key Vault 参照を通じて取り込む。
   - `.env` の既定値を反映したパラメーターファイルを用意し、各環境変数をパラメーター名（例: `aksClusterName`, `postgresServerName`）へマッピング。

4. **検証戦略**
   - `bicep build` と `az deployment sub what-if` を反復実行。
   - 隔離したリソースグループでエンドツーエンドのデプロイを試行。
   - デプロイ後にスモークテストを実施：`kubectl get pods`、`curl actuator`、`psql` 接続、`redis-cli` ping。

5. **切り替え計画**
   - 検証用に並行リソースグループで Bicep デプロイを実施。
   - 妥当性確認後、シェルスクリプトを凍結し、README に Bicep が正規経路であることを明記。
   - CI/CD パイプラインを更新し、パラメーターファイル付きで `az deployment sub create` を実行するようにする。
   - 変更管理に従い、Bicep 移行完了後にシェルスクリプトをアーカイブまたは削除。

## 5. 詳細タスク分解（チェックリスト）

1. **設計ドキュメント**
   - [x] 既存のネットワークおよび AKS マニフェストを確認し、ワークロードに必要な注釈/ラベルを整理 *(2025-10-10)*
     - Namespace: `authentication-service`。ServiceAccount は `azure.workload.identity/use: "true"` とクライアント ID を付与（オーバーレイ `serviceaccount-workload-identity.yaml`）。
     - Deployment ラベル: `app: authentication-service` と Pod ラベル `azure.workload.identity/use: "true"`。Readiness/Liveness プローブとリソース要求/制限を保持。
     - シークレット駆動の設定: コンテナーは `authentication-service-secrets` のキーで OIDC エンドポイント、マネージド ID 設定、Redis ホスト、PostgreSQL 資格情報を取得。デプロイオーバーレイでレプリカとプロバイダー既定値を調整。
     - Redis マニフェスト: namespace `authentication-service` に `app: redis` ラベルの単純 Deployment/Service。`emptyDir` ボリューム、TCP プローブ（ポート 6379、readiness 5s / liveness 15s）を実装。今後の Helm/Flux 値の基礎情報。
     - ネットワーク命名は `.env.auth.dummy`（例: `vnet-yoshio-ski-shop`、サブネット）から取得し、Bicep のネットワーキングモジュールでパラメータ化。
    - [x] Redis デプロイ仕様（namespace、Helm チャート版、永続化）を確認し、Flux 値へ反映 *(2025-10-10)*
       - 現在のマニフェストは namespace `authentication-service` に `redis:7-alpine` を Deployment/Service でそのままデプロイし、Helm リリースは未採用。
       - 永続化は `emptyDir` （エフェメラル）で単一レプリカ。TCP プローブはポート `6379`、初期遅延 Readiness 5 秒 / Liveness 15 秒。
       - 認証（AUTH）やパスワードは未設定。将来必要に応じて Helm 値で有効化や永続ボリュームを検討。
2. **モジュール実装**
   - [x] `.env` のパラメーターを取り込む `networking.bicep` を実装 *(2025-10-10)*
     - `infra/bicep/modules/networking.bicep` を作成し、VNet、AKS & PostgreSQL サブネット（委任付き）、オプションのゲートウェイサブネット、PostgreSQL プライベート DNS ゾーン/リンクをプロビジョニング。パラメーターは既存 `.env` とタグに対応。
    - [x] `managedIdentity.bicep` を実装し ID を出力 *(2025-10-10)*
       - `infra/bicep/modules/managedIdentity.bicep` を追加し、タグ対応のユーザー割り当てマネージド ID を提供。出力としてリソース ID、クライアント ID、プリンシパル ID を公開（PostgreSQL 管理者、AKS ワークロード ID、ロール割り当てで利用）。
    - [x] `postgres-flexible.bicep`（サーバー、パラメーター、`Microsoft.Entra` 管理者リソース）を実装 *(2025-10-10)*
       - `infra/bicep/modules/postgres-flexible.bicep` を作成し、委任サブネット + プライベート DNS 連携、ストレージ/HA オプション、TLS 強制、Azure 拡張、マネージド ID 添付、Azure AD 管理者設定を備えた Flexible Server をプロビジョニング。
    - [x] MI と AKS 用アクセス ポリシーを持つ `keyVault.bicep` を実装 *(2025-10-10)*
       - `infra/bicep/modules/keyVault.bicep` を追加し、パージ保護、ネットワーク ACL、柔軟なアクセス ポリシー定義（ワークロード ID を含む）をサポート。Vault URI とリソース ID を出力。
    - [x] `acr.bicep` + ロール割り当てを実装 *(2025-10-10)*
       - `infra/bicep/modules/acr.bicep` を作成し、SKU/パブリックアクセスを設定可能なレジストリをプロビジョニング。AKS マネージド ID、AKS kubelet ID などへの AcrPull/AcrPush/AcrDelete 割り当てをオプション提供。
   - [x] OIDC、マネージド ID、Secret Store CSI 対応の `aks.bicep` を実装 *(2025-10-10)*
      - `infra/bicep/modules/aks.bicep` を作成し、Azure CNI、RBAC、有効化されたワークロード ID + OIDC イシューア、オプションの Key Vault CSI ドライバー設定を備えたシステム割り当て MI クラスターをデプロイ。ネットワークプロファイルはサービス CIDR、DNS サービス IP、Docker ブリッジ CIDR をパラメータ化し、スクリプト既定値と一致。`bicep build infra/bicep/modules/aks.bicep` で検証（2024-04-01 API のプレビュー警告のみ）。
    - [x] Flux + Monitoring 用 `aksExtensions.bicep` を実装。
       - `infra/bicep/modules/aksExtensions.bicep` を追加し、Azure Monitor Container Insights（AAD 認証）と Flux GitOps を構成。リポジトリ範囲とカスタマイゼーションをカスタマイズ可能。`bicep build` で検証。
    - [x] `logAnalyticsWorkspace.bicep` を実装し、診断/Container Insights を接続。
       - `infra/bicep/modules/logAnalyticsWorkspace.bicep` を追加し、日次クォータ制御オプションと AKS 監視向け Container Insights ソリューションを備えたワークスペースをプロビジョニング。`bicep build` で検証。
    - [x] Graph 自動化向け `deployment-script-aad.bicep` を実装。
       - `infra/bicep/modules/deployment-script-aad.bicep` を追加し、マネージド ID で認証サインインアプリ登録をプロビジョニング/更新する Azure CLI デプロイスクリプトをカプセル化。再作成なしの冪等性、`requiredResourceAccess`/リダイレクト URI オプション更新、機密クライアントシークレット再生成、出力（appId、objectId、識別子 URI、`.default` スコープ、シークレット）を下流で利用。`bicep build infra/bicep/modules/deployment-script-aad.bicep` で検証完了。
    - [x] スキーマ作成向け `deployment-script-dbinit.bicep` を実装。
       - `infra/bicep/modules/deployment-script-dbinit.bicep` を追加し、PostgreSQL クライアントをインストール、マネージド ID でサインイン、DB/スキーマ作成、ワークロード ID への権限付与、任意のポストデプロイ SQL 実行を行う Azure CLI デプロイスクリプトを追加。主権クラウド用のトークンリソース URI オーバーライドや VNet 注入実行をサポート。`bicep build` で検証。
    - [x] `redisHelm.bicep` または GitOps 値ファイルを実装。
       - `infra/bicep/modules/redisHelm.bicep` を追加し、Redis Helm リリースパスを対象とする専用 Flux 構成をプロビジョニング。Flux 拡張が AKS に既にインストールされていることを前提に、リポジトリパラメーターとリコンシリエーション間隔をカスタマイズ可能。`bicep build infra/bicep/modules/redisHelm.bicep` で検証。
       - Flux GitOps アーティファクト（`redis-helmrepository.yaml`、`redis-helmrelease.yaml`）を追加し、Bitnami Redis Helm チャートを認証無効・エフェメラルストレージ・既存プローブに合わせてインストール。ベースの kustomization を更新し、旧来の Deployment/Service 定義を廃止。`kubectl kustomize infra/flux/authentication-service/base` で構成を検証。
   - [x] `vpnGateway.bicep`（ゲートウェイ設定、診断）を実装。
      - `infra/bicep/modules/vpnGateway.bicep` を追加し、クライアントアドレスプール、OpenVPN プロトコル、オプションの BGP 設定、Log Analytics 診断配線を備えた VNet ゲートウェイをプロビジョニング。`bicep build` で検証。
3. **ルート構成**
   - [x] `main.bicep` を作成し、モジュールを統合、出力を受け渡し、依存関係を制御。
      - `infra/bicep/main.bicep` を追加し、共有パラメーター、任意の機能トグル、デプロイスクリプト再実行用の決定論的 force-update タグで全モジュールを構成。`bicep build infra/bicep/main.bicep` で検証。
      - デプロイスクリプト用ストレージアカウントの任意プロビジョニングフロー（`createStorageAccount` トグル）を追加し、専用モジュールと依存関係を配線。テンプレート内でリソース ID を導出し、持ち込み/テンプレート作成の両方をサポート。
   - [x] `.env.auth.dummy` と `auth-aks.env` の値を反映した `parameters/dev.json` を作成 *(2025-10-10)*
   - [x] デプロイ手順を `infra/bicep/README.md` に文書化 *(2025-10-10)*
4. **テストと検証**
   - [x] `az deployment sub what-if` を実行 *(2025-10-10)*
   - [ ] テストサブスクリプションでフルデプロイを実施
   - [ ] AKS ワークロード（Redis + Spring Boot）を actuator と Readiness で検証
   - [ ] P2S VPN の AAD 認証とパッケージダウンロードを検証
   - [ ] データベーススキーマ作成とマネージド ID 権限を確認
5. **運用化**
   - [ ] ランブック / current-issue を更新
   - [ ] シェルスクリプト廃止タイムラインを提案
   - [ ] Bicep デプロイを CI/CD（GitHub Actions または Azure Pipelines）へ統合

## 6. リスクと緩和策

| リスク | 影響 | 緩和策 |
|------|--------|------------|
| Bicep からの AAD アプリ作成 | 中 | マネージド ID + Graph 権限付きデプロイスクリプトを使用し、リトライロジックを組み込む |
| Flux ブートストラップのドリフト | 高 | 既存 Git リポジトリのリビジョンを参照し、新シークレットソースと整合していることを確認 |
| データベース初期化の順序 | 中 | `postgres-flexible` とマネージド ID 割り当て完了後にスクリプトを実行するよう dependOn を設定 |
| VPN ゲートウェイ再設定のダウンタイム | 高 | ピーク外に実施し、既存ゲートウェイ構成を保持したロールバック手順を文書化 |
| シークレットローテーションの整合 | 中 | シークレットを Key Vault で管理し、ワークロード ID 連携を組み込む |

## 7. 次のアクション

1. 上記シーケンスに従い `networking.bicep` と関連モジュールの作成を開始する。
2. 実装前にステークホルダーと計画レビューを実施する。

---

**ステータス:** 計画策定完了。Bicep モジュール実装に進む承認待ち。

## 8. 検証アップデート (2025-10-10)

### モジュール境界レビュー

- スクリプト `1-4`、`.env.auth.dummy`、`tmp/auth-aks.env` が作成するすべてのリソースを既存のモジュール分割でカバーしていることを確認。
- Azure Monitor/Container Insights アドオンに必要な Log Analytics ワークスペースをプロビジョニングする `logAnalyticsWorkspace.bicep`（もしくは `aksExtensions.bicep` 内拡張）が必要と判明し、モジュール一覧とチェックリストに追加。
- 追加で必要な Azure リソースは存在せず、診断設定は新ワークスペースモジュールを参照する予定。

### 必要な識別子インベントリ

| 用途 | パラメーター / 出力 | ソース | 現在値 |
|---------|--------------------|--------|---------------|
| テナント ID | `tenantId` | `.env.auth.dummy` / `tmp/auth-aks.env` | `387983da-7148-439a-8ff1-61869f94518d` |
| サブスクリプション ID | `subscriptionId` | `.env.auth.dummy` / `tmp/auth-aks.env` | `acc75193-eb5a-48e1-b9a7-401e1a2bde7e` |
| リソースグループ名 | `rgName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `rg-yoshio-skishop6` |
| AKS クラスター マネージド ID (ユーザー割り当て) | `identityName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `mi-ski-shop-yoshio` |
| データベース管理者オブジェクト ID | `dbAdminObjectId` | `.env.auth.dummy` | `ddf84de4-4de3-4df8-93de-5fb0ae5f4c92` |
| AKS クラスター名 | `aksClusterName` | `.env.auth.dummy` / `tmp.auth-aks.env` | `yoshio-aks-ski-shop` |
| PostgreSQL サーバー名 | `postgresServerName` | `.env.auth.dummy` / `tmp/auth-aks.env` | `pg-ski-shop-yoshio6` |
| Azure AD 管理者 UPN | `aadAdminUpn` | `.env.auth.dummy` | `yoterada_microsoft.com#EXT#@caglobaldemos2512.onmicrosoft.com` |
| マネージド ID 表示名 | `identityDisplayName` | スクリプト `1-create-auth-postgres-flexible.sh` | `Terada Yoshio` |

> **補足:** 実装中に追加で識別子が必要になった場合（例: Flux リポジトリのサービス プリンシパル、VPN ゲートウェイ オブジェクト ID）には、本表に追記すること。
