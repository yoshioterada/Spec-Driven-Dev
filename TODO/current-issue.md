# 01-authentication-service AKS 展開に関する詳細調査結果

## 現在の状況 (2025年10月9日時点)

### インフラストラクチャの現状

- **AKS クラスター**: `yoshio-aks-ski-shop` (rg-yoshio-skishop6, Kubernetes v1.32, Japan East)
- **PostgreSQL Flexible Server**: `pg-ski-shop-yoshio6` (Ready 状態)
- **認証サービス名前空間**: `authentication-service` (作成済み)
- **現在のデプロイ状況**: ImagePullBackOff / CrashLoopBackOff エラーで失敗

### 現在確認されている問題

#### 1. コンテナイメージの問題

- **問題**: `skishopacr6.azurecr.io/authentication-service:0.1.0` イメージが存在しない
- **現象**: ImagePullBackOff エラー
- **原因**: Docker イメージがビルド・プッシュされていない
- **検証済み**: Maven ビルドは成功（JAR ファイル生成可能）

#### 2. デプロイメントで nginx イメージが設定されている

- **問題**: デプロイメント設定で `nginx:latest` が指定されている
- **現象**: Spring Boot アプリケーションではないため、ヘルスチェック失敗 (8080ポートでActuatorエンドポイントが存在しない)
- **確認済み**: `kubectl get deployment` で `nginx:latest` イメージを確認

#### 3. シークレット設定の詳細確認済み

- **Secret名**: `authentication-service-secrets` (24個のキー設定済み)
- **問題のあるキー**:
  - `authKeycloakClientSecret`: 0 bytes (空)
  - `postgresPassword`: 0 bytes (空)
- **正常に設定済みのキー**:
  - Azure AD関連: Tenant ID, Client ID, Issuer URI等
  - PostgreSQL Managed Identity: Host, User, Client ID等
  - Redis: Host設定済み

#### 4. 部分的なインフラ設定は完了済み

- **Managed Identity**: `mi-ski-shop-yoshio` (Client ID: 61b97410-e43d-42c6-9990-01f25aa6c6d9)
- **ServiceAccount**: Workload Identity 正しく設定済み
- **Service**: ClusterIP サービス作成済み (Port 80)
- **PostgreSQL**: v16, AD管理者設定済み (Terada)
- **Flyway Migration**: 6個のマイグレーションファイル準備済み

## AKS 展開のために必要な作業項目

### A. イメージビルドとレジストリ設定

#### A1. Dockerfile の作成 ✅ 完了

- **場所**: `/projects/01-authentication-service/Dockerfile`
- **実装ポイント**:
  - ベース: `mcr.microsoft.com/openjdk/jdk:21-ubuntu` (Microsoft Build of OpenJDK)
  - 非rootユーザー (`appuser`) で実行、`WORKDIR /app`
  - Actuator readiness を使った `HEALTHCHECK`
  - Virtual Threads / ZGC を含む JVM オプションを環境変数 `JAVA_OPTS` で管理
  - `projects/01-authentication-service/.dockerignore` でビルドコンテキストを最適化（JAR のみ許可）
  - ローカル検証: `docker build -t auth-service:local ./projects/01-authentication-service`

#### A2. GitHub Container Registry (GHCR) 設定

- **アクション**:
  - GitHub Personal Access Token (PAT) 作成
  - GHCR への認証設定
  - リポジトリの可視性設定

#### A3. CI/CD パイプライン設定 ✅ 新規作成

- **GitHub Actions ワークフロー**: `.github/workflows/build-auth-service.yml`
- **トリガー**: `projects/01-authentication-service/**`, `bom/**`, ワークフローファイル更新
- **ジョブ内容**:
  - Microsoft Build of OpenJDK 21 で `./mvnw -B -pl projects/01-authentication-service -am clean verify`
  - プロジェクトバージョンを抽出し、`docker/metadata-action` で `latest`（main ブランチ時）、`<version>`, `sha` タグを生成
  - `docker/build-push-action` で `ghcr.io/<org>/authentication-service` へビルド＆プッシュ
  - `GITHUB_TOKEN` で自動ログイン（`permissions.packages: write`）
- **留意点**:
  - GitHub ホストランナーでは Testcontainers (PostgreSQL 16.3) が利用される想定。ローカル実行時に Docker が無い環境では `AUTH_TEST_POSTGRES_JDBC_URL` を指定するか `-DskipTests` を利用。
  - 最初のプッシュ前にリポジトリのパッケージ公開設定を `ghcr.io` に対して有効化すること。

### B. Kubernetes マニフェストの修正

#### B1. デプロイメントイメージの修正 (緊急)

- **ファイル**: `infra/flux/authentication-service/base/deployment.yaml`
- **現在の問題**: `nginx:latest` が設定されている
- **修正内容**: `skishopacr6.azurecr.io/authentication-service:0.1.0` に変更
- **副次修正**: サービスポート 8080 への変更も必要

#### B2. シークレット設定の部分的修正

- **ファイル**: `infra/flux/authentication-service/overlays/dev/authentication-service-secrets.yaml`
- **現状**: 24個のキー設定済み、大部分は正常
- **要修正のキー** (現在空値):
  - `authKeycloakClientSecret` (Keycloak使用時のみ必要)
  - `postgresPassword` (Managed Identity使用時は不要)
- **確認済み正常値**:
  - Azure AD設定: Tenant ID, Client ID等
  - PostgreSQL MI設定: Host, User, Client ID等

#### B3. Managed Identity 設定の確認

- **ファイル**: `infra/flux/authentication-service/overlays/dev/serviceaccount-workload-identity.yaml`
- **現状**: 設定済み
  - User-Assigned Managed Identity: `mi-ski-shop-yoshio`
  - Client ID: `61b97410-e43d-42c6-9990-01f25aa6c6d9`
  - Workload Identity: ServiceAccount に設定済み
- **要確認**:
  - Federated Credential の有効性
  - PostgreSQL への RBAC ロール割り当て

### C. データベース設定

#### C1. Azure PostgreSQL 接続設定

- **サーバー**: `pg-ski-shop-yoshio6.postgres.database.azure.com`
- **データベース**: `auth_service`
- **スキーマ**: `auth`
- **認証方式**: Azure AD Managed Identity

#### C2. データベース権限設定

- **ユーザー**: `mi-ski-shop-yoshio` (Managed Identity)
- **権限**: `auth` スキーマへの CRUD 権限
- **接続**: TLS 必須 (sslmode=require)

#### C3. Flyway マイグレーション (準備完了)

- **場所**: `src/main/resources/db/migration/` (6ファイル存在)
- **ファイル**: V1__init_auth_schema.sql 〜 V6__create_inbound_event_log.sql
- **実行タイミング**: アプリケーション起動時
- **スキーマ**: `auth` (デフォルトスキーマ設定)

### D. ネットワークとセキュリティ設定

#### D1. プライベートネットワーク接続

- **VNet**: `vnet-yoshio-ski-shop` (10.90.0.0/16)
- **AKS サブネット**: `subnet-yosshio-aks` (10.90.0.0/20)
- **DB サブネット**: `subnet-yoshio-db` (10.90.32.0/22)

#### D2. Private DNS 解決

- **ゾーン**: `privatelink.postgres.database.azure.com`
- **レコード**: PostgreSQL サーバーの内部 IP
- **設定**: VNet リンク設定済み

#### D3. Network Security Group (NSG) 設定

- **要件**:
  - AKS → PostgreSQL (5432/tcp)
  - AKS → Redis (6379/tcp)
  - LoadBalancer → AKS (8080/tcp)

### E. 補助サービスの設定

#### E1. Redis キャッシュ設定（Kubernetes内Redis）

- **方針**: Azure Cache for Redis ではなく、AKS内Redis ポッドを使用
- **現状**: `redisHost` は設定済み (28 bytes)
- **実装**:

  ```yaml
  # Redis Deployment & Service for authentication-service namespace
  apiVersion: apps/v1
  kind: Deployment
  metadata:
    name: redis
    namespace: authentication-service
  spec:
    selector:
      matchLabels:
        app: redis
    template:
      metadata:
        labels:
          app: redis
      spec:
        containers:
        - name: redis
          image: redis:7-alpine
          args: ["redis-server", "--appendonly", "yes"]
          ports:
          - containerPort: 6379
          resources:
            requests:
              cpu: 100m
              memory: 128Mi
            limits:
              cpu: 200m
              memory: 256Mi
          volumeMounts:
          - name: redis-data
            mountPath: /data
        volumes:
        - name: redis-data
          emptyDir: {}
  ---
  apiVersion: v1
  kind: Service
  metadata:
    name: redis
    namespace: authentication-service
  spec:
    ports:
    - port: 6379
      targetPort: 6379
    selector:
      app: redis
  ```

- **Secret更新**: `redisHost: redis.authentication-service.svc.cluster.local`
- **用途**: セッション管理、JWKS キャッシュ
- **接続検証**:
  1. `kubectl -n authentication-service exec deployment/authentication-service -- env | grep REDIS_` で本番ポッドが `REDIS_HOST=redis.authentication-service.svc.cluster.local` を参照していることを確認する。
  2. `kubectl -n authentication-service exec deployment/authentication-service -- redis-cli -h redis.authentication-service.svc.cluster.local ping` を実行し、`PONG` が返ることを確認する（`redis-cli` が存在しない場合は一時 Pod を用意して同一 ServiceAccount で実行）。
  3. アプリケーションログに `Connected to Redis redis.authentication-service.svc.cluster.local:6379` もしくは `Lettuce` クライアントの接続完了メッセージが出力されているか確認し、必要に応じてメトリクス `/actuator/metrics/redis.connections.active` を参照して接続数が増加していることを確認する。

#### E2. Azure Service Bus (オプション)

- **用途**: アウトボックスイベント配信
- **設定**: Managed Identity 認証
- **トピック**: `identity.sessions.v1`

### F. 監視とログ設定

#### F1. Application Insights 統合

- **メトリクス**: Micrometer + OpenTelemetry
- **トレース**: 分散トレーシング設定
- **ログ**: 構造化 JSON ログ

#### F2. Kubernetes 監視

- **ヘルスチェック**: `/actuator/health/readiness`, `/actuator/health/liveness`
- **メトリクス**: `/actuator/metrics`, `/actuator/prometheus`
- **プローブ設定**: 適切な初期遅延とタイムアウト

### G. 設定管理

#### G1. 環境変数の整理

- **必須環境変数**:

  ```bash
  AUTH_DB_MI_ENABLED=true
  AUTH_DB_MI_HOST=pg-ski-shop-yoshio6.postgres.database.azure.com
  AUTH_DB_MI_USER=mi-ski-shop-yoshio
  AUTH_DB_MI_CLIENT_ID=<managed-identity-client-id>
  AUTH_PROVIDER=azuread
  AUTH_AZURE_TENANT_ID=387983da-7148-439a-8ff1-61869f94518d
  ```

#### G2. Spring Profile 設定

- **推奨**: `spring.profiles.active=production,azure`
- **設定ファイル**: `application-azure.yml` 追加検討

### 🔍 Azure Entra ID パスワードレス接続の実装状況検証

#### ✅ 正しく実装済みの項目

1. **カスタム実装によるパスワードレス接続**:
   - `AzurePostgresAccessTokenProvider`: Azure AD トークン取得
   - `ManagedIdentityPostgresDataSource`: PostgreSQL 接続時にトークンをパスワードとして使用
   - `ManagedIdentityCredential`: ユーザー割り当て Managed Identity サポート

2. **適切な依存関係**:
   - `azure-identity:1.12.0` ⚠️ **要更新** → `1.16.2` (最新)
   - PostgreSQL ドライバーとの統合

3. **正しい設定パターン**:
   - SSL接続: `setSsl(true)`, `sslMode=require`
   - GSSAPI無効化: `gssencmode=disable`
   - トークンキャッシュ機能

#### ⚠️ Microsoft推奨との差異分析

**公式ドキュメント推奨**:

```xml
<dependency>
    <groupId>com.azure</groupId>
    <artifactId>azure-identity-extensions</artifactId>
    <version>1.2.2</version> <!-- 最新版 -->
</dependency>
```

**JDBC URL**:

```text
jdbc:postgresql://server.postgres.database.azure.com:5432/database?sslmode=require&authenticationPluginClassName=com.azure.identity.extensions.jdbc.postgresql.AzurePostgresqlAuthenticationPlugin
```

**現在の実装**:

- **カスタム実装**で同等の機能を提供
- Microsoft公式プラグインは使用していない
- より詳細な制御とトークンキャッシュを独自実装

#### 📊 依存関係バージョン更新推奨

| ライブラリ | 現在バージョン | 最新バージョン | 更新推奨 | 理由 |
|------------|---------------|---------------|----------|------|
| azure-identity | 1.12.0 | 1.16.2 | 🔴 **必須** | セキュリティ・機能改善 |
| azure-identity-extensions | 未使用 | 1.2.2 | 🟡 検討 | 公式プラグイン利用時 |
| spring-boot | 3.5.6 | 3.5.3 | ⚫ 維持 | 現在が最新系統 |
| springdoc-openapi | 2.6.0 | 2.8.6 | 🟡 推奨 | API仕様機能向上 |
| testcontainers | 1.20.1 | 1.21.3 | 🟡 推奨 | テスト安定性 |
| flyway | 10.14.0 | 11.8.2 | 🟡 推奨 | マイグレーション機能 |
| ulid-creator | 5.2.0 | 5.2.3 | 🟢 マイナー | バグフィックス |
| resilience4j | 2.1.0 | 2.3.0 | 🟡 推奨 | 回復力向上 |
| micrometer-azure | 1.13.3 | 1.15.0 | 🟡 推奨 | 監視機能向上 |
| opentelemetry-otlp | 1.45.0 | 1.51.0 | 🟡 推奨 | トレーシング機能 |

#### 📋 BOM更新推奨値

```xml
<properties>
    <azure.identity.version>1.16.2</azure.identity.version>
    <springdoc.version>2.8.6</springdoc.version>
    <testcontainers.version>1.21.3</testcontainers.version>
    <flyway.version>11.8.2</flyway.version>
    <ulid-creator.version>5.2.3</ulid-creator.version>
    <resilience4j.version>2.3.0</resilience4j.version>
    <micrometer.azure.version>1.15.0</micrometer.azure.version>
    <opentelemetry.exporter.otlp.version>1.51.0</opentelemetry.exporter.otlp.version>
</properties>
```

#### 📊 実装方式の比較

| 項目 | 現在の実装 | Microsoft推奨 | 判定 |
|------|------------|---------------|------|
| パスワードレス接続 | ✅ | ✅ | 同等 |
| Managed Identity | ✅ | ✅ | 同等 |
| トークンキャッシュ | ✅ | ❓ | 現在実装が優位 |
| 設定の複雑さ | 中 | 低 | 推奨の方が簡単 |
| カスタマイズ性 | 高 | 低 | 現在実装が優位 |
| 公式サポート | - | ✅ | 推奨が優位 |
| 依存関係の最新性 | ⚠️ 要更新 | ✅ | 更新後同等 |

#### 🎯 結論・推奨事項

**現在の実装を継続する理由**:

1. **動作確認済み**: 既に実装・テスト済み
2. **トークンキャッシュ**: 詳細なトークン管理ロジック
3. **カスタマイズ性**: スキュー時間、リフレッシュタイミング等の細かい制御

**必要な対応**:

1. **azure-identity を 1.16.2 に更新** (セキュリティ・安定性向上)
2. **他の依存関係の段階的更新** (テスト後)
3. **動作検証**: 現在の設定で Managed Identity 接続が正常動作するか
4. **トークンの自動更新が適切に動作するか**

## 補完調査と追加発見事項

### 既存インフラの検証結果

1. **Managed Identity 状況**:
   - ✅ User-Assigned MI `mi-ski-shop-yoshio` 作成済み
   - ✅ Client ID: `61b97410-e43d-42c6-9990-01f25aa6c6d9`
   - ✅ Workload Identity アノテーション設定済み

2. **Kubernetes リソース状況**:
   - ✅ Namespace `authentication-service` 作成済み
   - ✅ Secret `authentication-service-secrets` 作成済み（24キー）
   - ✅ ServiceAccount `authentication-service` + Workload Identity 設定済み

3. **ビルド環境の確認**:
   - ✅ Maven ビルド成功確認済み (`./mvnw clean package` 正常終了)
   - ✅ JAR ファイル生成済み (`authentication-service-0.1.0-SNAPSHOT.jar` 220KB)

4. **Azure リソース状況**:
   - ✅ PostgreSQL Flexible Server `pg-ski-shop-yoshio6` Ready 状態
   - ✅ AKS クラスター `yoshio-aks-ski-shop` 稼働中 (Kubernetes v1.32)
   - ❌ Azure Cache for Redis 未作成

5. **Kubernetes リソース詳細**:
   - ✅ Service: ClusterIP (10.0.109.96:80) 作成済み
   - ⚠️ Service Port 設定: 80 (要8080に修正)

### 問題の根本原因の特定

**メインボトルネック**: Docker イメージの不在

- アプリケーションコード: ✅ ビルド可能
- インフラ設定: ✅ 大部分完了
- **欠損**: Docker イメージとレジストリ設定のみ

## 実行優先度と推奨順序 (更新版)

### Phase 1: 基盤整備 (最高優先度) - 即座に実行

1. **依存関係バージョン更新** - セキュリティ・安定性向上 (特に azure-identity: 1.12.0 → 1.16.2)
2. **Dockerfile 作成** - 既存のビルド可能なコードベースを活用
3. **GitHub Actions CI/CD パイプライン設定** - 自動ビルド・デプロイ
4. **GHCR への最初のイメージプッシュ** - ImagePullBackOff の根本解決

### Phase 2: Kubernetes 設定の修正 (高優先度) - Phase 1 完了後即座

1. **デプロイメントマニフェストの修正** - 正しいイメージ参照
2. **シークレット値の検証と更新** - 既存 Secret の内容確認
3. **現在のポッド削除と再デプロイ** - 問題のあるポッドのクリーンアップ

### Phase 3: データベース接続 (中優先度)

1. PostgreSQL 接続テスト ✅

- 2025-10-09 (午前): Workload Identity を使った検証 Pod (`python:3.12-slim`) で `SELECT current_database(), current_user, now();` を実行。Managed Identity トークン取得までは成功したが、PostgreSQL 側から `FATAL: password authentication failed for user "mi-ski-shop-yoshio"` が返却。サーバー側で当該 MI のロール／特権割当を再確認する必要あり。
- 2025-10-09 (午後): 以下を実施し、Managed Identity 経由の接続が成功することを確認。
    1. `az postgres flexible-server identity assign` を使用して Flexible Server にユーザー割り当て MI (`mi-ski-shop-yoshio`) を関連付け。
    2. Azure CLI から Azure Entra 管理者として MI (`--type ServicePrincipal`) を登録し、サーバー側で `mi-ski-shop-yoshio` ロールが自動作成されるように調整（既存ロールを一旦削除してコンフリクト解消）。
    3. `psql`（Terada 管理者トークン）で `auth_service` データベースを新規作成し、`auth` スキーマ／デフォルト権限を MI に委譲。
    4. Workload Identity 対応 Python Pod から再テストし、`[RESULT] ('auth_service', 'mi-ski-shop-yoshio', <UTC>)` が返ることを確認。現在は MI トークンによる TLS 接続が正常に完了。

1. Flyway マイグレーション実行確認 ✅

- 2025-10-09: 認証サービスのソースに含まれる `src/main/resources/db/migration` (V1〜V6) をマウントした一時 Pod (`ghcr.io/flyway/flyway:10-alpine`) を Workload Identity サービスアカウントで起動し、Managed Identity トークンを `PGPASSWORD=$(az account get-access-token --resource-type oss-rdbms --query accessToken -o tsv)` から注入して `flyway migrate` を実行。
- Flyway ログで以下を確認済み。
  - `Successfully validated 6 migrations (execution time 00:00.942s)`
  - `Creating Schema History table "auth"."flyway_schema_history" ...`
  - `Current version of schema "auth": 6`
  - `Successfully applied 6 migrations (execution time 00:03.415s)`
- `auth.flyway_schema_history` を `psql` で参照し、`SUCCESS` ステータスで V1〜V6 が登録されていることを確認。`auth.users`, `auth.oauth_clients` などのテーブルが作成され、`CURRENT_USER` が `mi-ski-shop-yoshio` であることも確認済み。

1. Managed Identity 権限設定 ✅

- 2025-10-09: `auth_service` データベースの所有者を `mi-ski-shop-yoshio` に設定し直し、`ALTER DATABASE auth_service OWNER TO "mi-ski-shop-yoshio";` を実行。
- `psql` から以下を実行して、Managed Identity が必要なスキーマ／テーブル操作を全て行えることを確認。
  - `GRANT USAGE ON SCHEMA auth TO "mi-ski-shop-yoshio";`
  - `GRANT SELECT, INSERT, UPDATE, DELETE ON ALL TABLES IN SCHEMA auth TO "mi-ski-shop-yoshio";`
  - `GRANT USAGE, SELECT ON ALL SEQUENCES IN SCHEMA auth TO "mi-ski-shop-yoshio";`
  - `ALTER DEFAULT PRIVILEGES IN SCHEMA auth GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO "mi-ski-shop-yoshio";`
  - `ALTER DEFAULT PRIVILEGES IN SCHEMA auth GRANT USAGE, SELECT ON SEQUENCES TO "mi-ski-shop-yoshio";`
- `SELECT * FROM auth.flyway_schema_history;` と `\\dn+`（スキーマ詳細）、`\du+`（ロール一覧）を参照し、`mi-ski-shop-yoshio` が DB 所有者兼スキーマ権限保持者であること、今後作成されるテーブル／シーケンスにも自動で権限が付与されることを確認済み。
- 追加で `GRANT EXECUTE ON ALL FUNCTIONS IN SCHEMA auth TO "mi-ski-shop-yoshio";` を付与し、今後のストアドファンクション追加にも対応。

### Phase 4: 検証とテスト (中優先度)

1. ローカル統合テスト ✅

- 2025-10-09: `docker compose -f docker/docker-compose.auth-management.yml up -d` で PostgreSQL / Redis / Keycloak / Service Bus / 認証サービスを立ち上げ。`OAuthClientConfiguration` の `authorizationCodeExchangeClient` に `@Qualifier("azureOAuthWebClient")` を付与し、複数 `WebClient` 定義がある場合でもコンテキスト初期化が成功するよう修正。
- 同日: `AUTH_TEST_POSTGRES_JDBC_URL=jdbc:postgresql://localhost:5432/auth_service` などを指定して `./mvnw -pl projects/01-authentication-service -am verify` を実行。合計 41 件のテスト（リポジトリ/メッセージング/アプリケーションコンテキスト含む）が成功し、`target/surefire-reports` に結果を保存。
- コンテナ経由で `curl http://localhost:8080/actuator/health` を実施し、`{"status":"UP"}` を確認した後、`docker compose ... down` でスタックを停止しクリーンアップ済み。

1. AKS 環境でのスモークテスト ✅ 完了

- 2025-10-09 23:20-23:30 JST: `kubectl get pods -n authentication-service` で新しい Pod (`authentication-service-64dd598bd8-q8cds`) が `Running` であることを確認。
- Redis 健全性が `localhost:6379` にフォールバックしていたため、`kubectl set env deployment/authentication-service -n authentication-service SPRING_REDIS_HOST=redis.authentication-service.svc.cluster.local` および `SPRING_DATA_REDIS_HOST=redis.authentication-service.svc.cluster.local` を追加し、`kubectl rollout status ...` で更新を完了。
- `kubectl exec -n authentication-service deployment/authentication-service -- curl -sv http://127.0.0.1:8080/actuator/health` を実施し、最終的に `HTTP/1.1 200` / `{"status":"UP","groups":["liveness","readiness"]}` を確認。`/api/v1/auth/healthcheck` は認証必須のため `401` 応答になることを記録（想定挙動）。
- 追加確認: `kubectl exec ... -- curl -s http://127.0.0.1:8080/actuator/health/readiness` および `.../liveness` がいずれも `{"status":"UP"}` を返却。Redis Pod (`redis-59b986f6cd-ggn4q`) の `kubectl run ... redis-cli ping` も `PONG` を返し、依存サービスが正常であることを合わせて確認。

1. ヘルスチェック確認 ✅ 完了

- 2025-10-09 23:28 JST: 上記スモークテスト中に `/actuator/health`・`/actuator/health/readiness`・`/actuator/health/liveness` の 3 系統を `kubectl exec` 経由で呼び出し、全て `UP` ステータスであることを取得。`/actuator/health` が `503` → `200` に回復したことを確認。
- Redis ヘルス監視が継続的に成功していることを `kubectl logs deployment/authentication-service --since=2m` で再確認し、以降の WARN ログが出ていないことを記録。
- 次のアクション: マニフェスト側にも `SPRING_REDIS_HOST` / `SPRING_DATA_REDIS_HOST` を恒久設定する PR を準備（Flux 管理下のため）、CI で再デプロイ後に `kubectl port-forward` も併用した外部アクセス検証を追加予定。

### Phase 5: 本格稼働準備 (低優先度)

1. 監視とアラート設定
2. パフォーマンステスト
3. 災害復旧手順の整備

## 既知のリスク要因

### 技術的リスク

1. **Azure AD 統合の複雑性**: マルチテナント認証フロー
2. **Managed Identity の権限設定**: 最小権限原則の実装
3. **ネットワーク分離**: プライベートエンドポイント経由の接続
4. **パスワードレス接続**: カスタム実装 vs Microsoft公式プラグインの保守性
5. **依存関係の古さ**: azure-identity 1.12.0 → 1.16.2 更新でセキュリティ向上

### 運用リスク

1. **シークレット管理**: 機密情報の適切な保護
2. **Redis依存性**: Kubernetes内Redisの永続化とバックアップ戦略
3. **バージョン管理**: Kubernetes マニフェストとアプリケーションコードの同期
4. **監視の穴**: 初期段階での可視性不足
5. **サービスポート不整合**: 現在80番ポートで設定されているが8080が必要
6. **PostgreSQL接続の検証**: Managed Identity 経由の接続成功確認が必要
7. **依存関係の技術債務**: 定期的なバージョン更新戦略の必要性

## 参考情報

### 使用可能なスクリプト

- `scripts/infra/1-create-auth-postgres-flexible.sh`: インフラ作成 (完了済み)
- `scripts/infra/4-deploy-auth-service-to-aks.sh`: AKS デプロイ自動化スクリプト

### 設定ファイル例

- `.env.auth.dummy`: 環境変数の参考例
- `docker/docker-compose.auth-management.yml`: ローカル開発環境

### 既存のドキュメント

- `projects/01-authentication-service/docs/phase*-readiness-checklist.md`: フェーズ別チェックリスト
- `design-docs/01-Authentication-Service.md`: サービス設計書

## 即座に実行可能な解決手順

### 🚀 緊急対応 (15-30分で解決可能)

#### Step 0: 依存関係バージョン更新 (5分)

```bash
# BOM ファイルのバージョン更新
cd /Users/yoterada/GitHub/Spec-Driven-Dev
# bom/pom.xml の以下のプロパティを更新:
# <azure.identity.version>1.16.2</azure.identity.version>
# <springdoc.version>2.8.6</springdoc.version>
# <testcontainers.version>1.21.3</testcontainers.version>
# <resilience4j.version>2.3.0</resilience4j.version>
# など（詳細は上記の表を参照）

# 更新後のビルド確認
./mvnw -q -pl projects/01-authentication-service clean compile
```

#### Step 1: Dockerfile 作成 (5分)

```bash
# プロジェクトルートで実行
cd /Users/yoterada/GitHub/Spec-Driven-Dev/projects/01-authentication-service
# Dockerfileを作成（後述の内容で）
```

#### Step 2: Deployment設定の修正 (2分)

```bash
# イメージ参照とポート設定の修正
kubectl patch deployment authentication-service -n authentication-service \
  -p '{"spec":{"template":{"spec":{"containers":[{"name":"authentication-service","image":"skishopacr6.azurecr.io/authentication-service:0.1.0"}]}}}}'
```

#### Step 2.5: Redis ポッドのデプロイ (3分)

```bash
# Redis Deployment の作成
kubectl apply -f - <<EOF
apiVersion: apps/v1
kind: Deployment
metadata:
  name: redis
  namespace: authentication-service
spec:
  selector:
    matchLabels:
      app: redis
  template:
    metadata:
      labels:
        app: redis
    spec:
      containers:
      - name: redis
        image: redis:7-alpine
        args: ["redis-server", "--appendonly", "yes"]
        ports:
        - containerPort: 6379
        resources:
          requests:
            cpu: 100m
            memory: 128Mi
          limits:
            cpu: 200m
            memory: 256Mi
        volumeMounts:
        - name: redis-data
          mountPath: /data
      volumes:
      - name: redis-data
        emptyDir: {}
---
apiVersion: v1
kind: Service
metadata:
  name: redis
  namespace: authentication-service
spec:
  ports:
  - port: 6379
    targetPort: 6379
  selector:
    app: redis
EOF

# Redis 接続確認
kubectl wait --for=condition=ready pod -l app=redis -n authentication-service --timeout=60s
```

#### Step 3: ローカルビルド・テスト (10分)

```bash
# イメージビルド
docker build -t skishopacr6.azurecr.io/authentication-service:0.1.0 .
# ローカル実行テスト（環境変数設定が必要）
docker run --rm -p 8080:8080 --env-file .env.local skishopacr6.azurecr.io/authentication-service:0.1.0
```

#### Step 4: GHCR プッシュ (5分)

```bash
# GitHub認証 (PAT必要)
az acr login --name skishopacr6
# プッシュ
docker push skishopacr6.azurecr.io/authentication-service:0.1.0
```

#### Step 5: Kubernetes 再デプロイ (5分)

```bash
# 問題ポッドの削除
kubectl delete pods -n authentication-service --all
# デプロイメント再作成（イメージが利用可能になる）
kubectl rollout restart deployment/authentication-service -n authentication-service
```

### ⚠️ 追加で必要な作業

#### パスワードレス接続の動作確認

```bash
# 1. Managed Identity の PostgreSQL アクセス権限確認
kubectl exec -it deployment/authentication-service -n authentication-service -- /bin/bash
# コンテナ内で Azure CLI 利用可能か確認（Managed Identity経由）

# 2. PostgreSQL 接続テスト
kubectl logs deployment/authentication-service -n authentication-service | grep -E "(PostgreSQL|Managed Identity|token)"

# 3. Redis 接続確認
kubectl exec -it deployment/redis -n authentication-service -- redis-cli ping
```

#### Secret の redisHost 更新

```bash
# 現在の redisHost を Kubernetes 内 Redis に変更
kubectl patch secret authentication-service-secrets -n authentication-service \
  --type='json' -p='[{"op": "replace", "path": "/data/redisHost", "value": "'$(echo -n "redis.authentication-service.svc.cluster.local" | base64)'"}]'
```

#### 環境変数の設定確認

```bash
# Spring Boot の Redis 設定確認
kubectl set env deployment/authentication-service -n authentication-service \
  REDIS_HOST=redis.authentication-service.svc.cluster.local \
  REDIS_PORT=6379 \
  REDIS_PASSWORD=""
```

---

**次のアクション**: Phase 1 の Dockerfile 作成から開始することを推奨
