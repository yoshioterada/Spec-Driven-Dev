# 在庫管理サービス更新仕様書

**最終更新日:** 2025-10-02  \
**作成者:** Inventory Platform Team  \
**対象フェーズ:** Phase 4 強化 + 新規 Product CRUD 機能

---

## 1. 目的と背景

現行の在庫管理サービスは商品メタデータを外部責務とみなし、Catalog イベントから取得する最小限の SKU 属性に依存しています。今後のマーチャンダイジング施策では、Product Catalog サービスで定義された完全な商品マスタ（`all.sql` 参照）を取り込み、提供する必要があります。本書では次を指示します。

1. **Phase 4 変更仕様** – 既存 Phase 4 実装が共有商品データセットに安全に依存でき、現行統合を破壊しないための段階的調整。
2. **新機能仕様** – プラットフォーム規約に従いつつ、在庫管理サービス内で商品マスタに対する CRUD を公開するための機能・非機能要件。

本仕様は実装・検証・デプロイ活動の唯一のソース・オブ・トゥルースです。逸脱する場合はアーキテクチャレビュー承認付き ADR が必要です。

---

## 2. スコープ定義

### 2.1 スコープ内

- `all.sql` で定義された商品テーブル（ブランド／カテゴリ／商品／バリアント／画像／タグ／追加仕様）へ在庫サービスのデータモデルを整合。
- 在庫サービスが商品エンティティの読み取り最適化コピーを保持できるようにする Liquibase マイグレーションとデータロードフロー。
- 共有プロダクトビューを安全に取り込むための Phase 4 メッセージング・アプリケーションサービス・リポジトリの調整。
- 商品データセットに対する CRUD エンドポイント、ドメインサービス、永続化コンポーネントの追加。
- 新たなデータフローで必要となる可観測性・セキュリティ・レジリエンス・テスト更新。

### 2.2 スコープ外

- Product Catalog サービスの所有境界変更（在庫は投影を保持するのみで正規所有にはならない）。
- Catalog のソース・オブ・トゥルース DB スキーマ変更。
- フロントエンド UI コンポーネント（Next.js）の実装（一別チケット）。
- オフラインバッチエクスポートや BI パイプライン（Analytics サービスが担当）。

---

## 3. 前提条件と制約

1. 在庫サービスは Catalog イベント経由で同期された商品データの**読み書き投影**を維持します。Catalog は商品定義の SoT のままであり、在庫での書込みは Catalog が承認／却下する補償イベントを発行します。
2. データストアは PostgreSQL 16（inventory スキーマ）のままとし、共有テーブルは名前衝突を避けるため `inventory_product` スキーマに配置します。
3. Liquibase のチェンジセットは前方互換のみで、Phase 4 ロールアウト期間に実行し、ロールバックスクリプトを文書化します（§5.7）。
4. Catalog→Inventory 用に既に用意された Service Bus トピックは、新テーブルを埋める全フィールドを含む拡張ペイロードを送信します。足りない場合、Resilience4j 保護下で Catalog REST フォールバックを呼びます。
5. CRUD API は Azure Entra ロールに基づき `inventory.product.admin`、`inventory.product.writer`、`inventory.product.reader` スコープを強制します。
6. すべての新イベントは `<Context>.<Aggregate>.<PastTense>` 命名と必須エンベロープおよび HMAC 署名ヘッダーを含みます。
7. 実装はモジュール境界（パッケージ分離・インターフェース・スキーマ分離）を明確に保ち、商品機能を独立サービスへ最小リファクタで抽出できるようにします。

---

## 4. データモデル整合

### 4.1 作成対象テーブル

| スキーマ.テーブル | ソース定義 | 備考 |
| --- | --- | --- |
| `inventory_product.brand` | `brands` | 取り込みメタデータ参照用の追加監査列を含むマスタミラー |
| `inventory_product.category` | `categories` | 親子関係・パス・レベルを保持し、階層整合性のため外部キーを追加 |
| `inventory_product.product` | `products` | `catalog_version`、`ingested_at`、`source_trace_id`、`is_shadow_copy` フラグを追加 |
| `inventory_product.product_variant` | `product_variants` | リコンサイル用に `external_id` を追加し、`product_id` FK カスケードを強制 |
| `inventory_product.product_image` | `product_images` | `sort_order`、`is_primary` を保持し、キャッシュ無効化用 `etag` を追加 |
| `inventory_product.product_tag` | `product_tags` | 多対多結合。`(product_id, tag)` の一意 PK |
| `inventory_product.product_additional_spec` | `product_additional_specs` | 商品ごとの追加仕様 |

### 4.2 主な制約・インデックス

- ソーススキーマ同様 UUID 主キー（新規在庫 CRUD 生成には ULID 可）。
- ビジネス識別子（`sku`、`name`、`path`）の一意制約とクロスサービス対応キー。
- 頻出検索向け複合インデックス: `(sku)`、`(category_id, publish_status, is_active)`、`(brand_id, is_active)`、`lower(name)` の関数インデックスで大文字小文字を区別しない並び替え／フィルタに対応。
- パーティション: 初期リリースでは不要。利用状況を見て再検討。

### 4.3 メタデータ列

同期監査のため各テーブルへ以下を追加:

- `source_system` (`VARCHAR(32)`): 既定 `CATALOG`。
- `source_event_id` (`VARCHAR(64)`): Catalog イベント／アウトボックス ID。
- `ingested_at` (`TIMESTAMP WITH TIME ZONE`, 既定 `NOW()`)。
- `last_synced_at` (`TIMESTAMP WITH TIME ZONE`)。
- `checksum` (`VARCHAR(128)`): 変更検出用の正規 JSON の SHA-256。

Liquibase チェンジセット `inventory/V0005__product_projection.yaml` でスキーマ・テーブル・インデックス・トリガを作成します（§5.3）。

---

## 5. Phase 4 変更仕様（安全統合）

### 5.1 目的

- Phase 4 のコンポーネント（予約ハンドラ、フルフィルメントリスナー、補充サービス）が完全な商品メタデータでレスポンス／イベントを拡張し、既存機能を退行させない。
- Catalog→Inventory 同期を冪等・レジリエント・可観測にする。
- データ欠落／陳腐時に決定論的挙動を提供（安全側デフォルトと「verification needed」フラグ）。

### 5.2 段階的移行戦略

1. `inventory_product` スキーマとテーブルを作成（まだデータなし）。メンテナンスウィンドウで Liquibase を実行。
2. インジェスト開始までは空リザルトを返す読み取りモデルのリポジトリをデプロイ。
3. フィーチャーフラグ `FEAT_INV_PRODUCT_PROJECTION` を導入（既定 OFF）。OFF または `inventory.product.module.enabled=false` の場合は従来の挙動でモジュール配線をバイパス。
4. フラグ ON 時に拡張ペイロードを処理するよう既存 Service Bus コンシューマを拡張。
5. Catalog REST `/api/v1/products?include=variants,images,tags,specs`（ページング）を呼びテーブルを埋める一度限りの Spring Batch バックフィルジョブを実装。ジョブは冪等で、進捗を `inventory_product.sync_checkpoint` に記録すること。
6. ステージングでバックフィルと継続同期を検証後、カナリア環境でフラグを有効化し段階展開。

### 5.3 データベース変更

- Liquibase `db/changelog/inventory/V0005__product_projection.yaml` の内容:
  - `CREATE SCHEMA inventory_product`。
  - §4 の列とメタデータ／監査トリガ（`updated_at` 自動更新）を含むテーブル作成。
  - 既定定義に沿ったインデックス作成。
  - 必要箇所に `ON DELETE CASCADE` 付き外部キー（variants/images/tags/specs）。
  - `sync_checkpoint` テーブル: `(id VARCHAR PK, last_processed_ulid VARCHAR, last_processed_at TIMESTAMPTZ)`。
  - 取り込み失敗を保管する `product_projection_audit` テーブル（id ULID、payload JSONB、error_code、error_detail、occurred_at）。

### 5.4 アプリケーション層調整

- **モジュール分離**: 商品関連は `com.skishop.platform.inventory.product.*` に集約し、`domain`／`application`／`infrastructure` サブパッケージを構成。既存在庫モジュールからの依存を Spring 構成クラス経由のインターフェース登録に限定し、`@ComponentScan` の漏れを排除。
- **リポジトリ**: `com.skishop.platform.inventory.product.infrastructure.persistence` に Spring Data リポジトリを実装し、SKU／カテゴリパス／ブランド／公開ステータス検索を提供。永続化詳細と分離するポート経由でドメイン層へ提供。
- **サービス**:
  - `ProductProjectionService`: 内部用 CRUD とキャッシュ統合（Redis キー `product:sku:{sku}` TTL 15 分、更新時に無効化）。将来抽出を想定し、`ProductProjectionPort` インターフェースで公開。
  - `ProductSyncService`: イベント取り込み、REST フォールバック、チェックサム比較、トランザクション upsert (`UPSERT` パターン) を担当。Service Bus インタラクションは将来のリモートアダプタ差替えのため `CatalogProductEventPort` で抽象化。
- **イベントコンシューマ**: `CatalogEventListener` を拡張して新イベントタイプを処理。リスナーはリポジトリへ直接触れず、`ProductSyncInboundPort` を介して商品モジュールへ委譲し、将来のリモートコマンドハンドラ置換を容易化。
  - `Catalog.Product.Published`: 商品と関連レコードを作成／更新。
  - `Catalog.Product.Deleted`: `is_active=false` に設定しキャッシュへ伝播、`Inventory.Product.Deactivated` を発行。
  - 取り込み失敗時は内部トピック向け `Inventory.Product.SyncFailed` をアウトボックス経由で発行し可観測性を確保。
- **既存ハンドラ**: `ReservationApplicationService`、`ReplenishmentSuggestionService`、REST レスポンスで商品名・カテゴリ階層・ブランドを `ProductReadFacade` 経由で取得し、データ欠落時は旧 SKU フィールドへフォールバック可能とします。埋め込み商品モジュールを外す際はファサード実装を差し替えるだけで済むようにします。

### 5.5 レジリエンスと可観測性

- **Resilience4j**: Catalog REST フォールバック用クライアントに専用サーキットブレーカー／バルクヘッド／リトライを導入。
  - サーキットブレーカー失敗率閾値 20%、スライディングウィンドウ 20 回。
  - リトライ最大 3 回、指数バックオフ 200ms→1s＋ジッター。
  - タイムアウト 2 秒。
- **メトリクス**:
  - `inventory.product.sync.success.count`
  - `inventory.product.sync.failure.count{error}`
  - `inventory.product.projection.lag.seconds`
  - `inventory.product.cache.hit` / `miss`
- **トレーシング**: span 属性 `productSku`、`sourceEventId`、`syncMode`（EVENT/BACKFILL/CRUD）を付与。
- **ログ**: 構造化 JSON で俳優ハッシュ、イベント ID、チェックサムを記録（PII 無し）。
- **ダッシュボード**: Grafana に商品同期パネルを追加し、`sync.failure.count` の連続増加やラグ > 300 秒でアラート。

### 5.6 テストと検証

- **ユニットテスト**: upsert マージロジック、チェックサム比較、フォールバック判定。
- **コンポーネントテスト**: Testcontainers PostgreSQL で複数テーブル取引（product+variants/images/tags/specs）の成功／ロールバックを検証。
- **契約テスト**: 更新された Catalog イベントスキーマとの互換性を Pact で検証。オプションフィールドは寛容に扱う。
- **統合テスト**: 履歴バックログの取り込みを模擬し、イベント再送時の冪等性を確認。
- **性能テスト**: 予約エンドポイントが p95 < 400ms を維持したまま 10 RPS の取り込みを k6 で実施。

### 5.7 デプロイとロールバック

- まず Liquibase を適用（空テーブル作成）。必要ならメンテナンストグル使用。
- フィーチャーフラグ OFF でアプリをデプロイし、退行が無いことを確認。
- `FEAT_INV_PRODUCT_PROJECTION=on` のワーカーでバックフィルジョブを実行し、メトリクスを監視。
- データ検証後、フラグをカナリア 1% → 10% → 25% → 100% の順で有効化（リリース方針に従う）。各ステップ前に `docs/runbooks/product-sync-dlq-replay.md#9-feature-flag-promotion-guardrails` のガードレールを実行し、Grafana／Azure アラートがグリーンであることを確認。ロールバックはフラグ OFF で対応し、DB オブジェクトは維持。
- ロールバックスクリプト: 復旧不能な場合のステージングテーブルクリア手順を文書化。本番でスキーマ削除は不可。

---

## 6. 新規 Product CRUD 機能仕様

### 6.1 目標

- 在庫サービス内で商品マスタを管理し、Catalog へイベント経由で変更を同期しつつ Catalog の権限を保持。
- Catalog が利用不能な際に運用チームが迅速に修正（価格、メディア、カテゴリ）できるようにし、コンフリクト解消ワークフローを提供。

### 6.2 機能要件

#### 6.2.1 API

エンドポイントは `/api/v1/inventory/products` 配下でバージョン管理し、REST + Problem+JSON エラーに準拠します。

| メソッド | パス | 説明 | スコープ |
| --- | --- | --- | --- |
| GET | `/` | ブランド／カテゴリ／サブカテゴリ／公開ステータス／全文／価格帯フィルタとページングで商品検索（価格・名前の昇順／降順ソート対応）。 | `inventory.product.reader` |
| GET | `/{productId}` | 商品本体（バリアント／画像／タグ／追加仕様）取得。 | `inventory.product.reader` |
| POST | `/` | 新規商品作成（ULID ID、外部 ID 任意）。 | `inventory.product.writer` |
| PUT | `/{productId}` | 商品集約全体を置換。 | `inventory.product.writer` |
| PATCH | `/{productId}` | JSON Merge Patch による部分更新（価格・ステータス・説明など安全なフィールドに限定）。 | `inventory.product.writer` |
| DELETE | `/{productId}` | 論理削除（`is_active=false`、`is_discontinued=true`）。 | `inventory.product.admin` |
| POST | `/{productId}/variants` | バリアント追加。 | `inventory.product.writer` |
| PUT | `/{productId}/variants/{variantId}` | バリアント更新。 | `inventory.product.writer` |
| DELETE | `/{productId}/variants/{variantId}` | バリアント削除。 | `inventory.product.writer` |
| POST | `/{productId}/images` | 画像追加。 | `inventory.product.writer` |
| PUT | `/{productId}/images/{imageId}` | 画像メタデータ更新。 | `inventory.product.writer` |
| DELETE | `/{productId}/images/{imageId}` | 画像削除。 | `inventory.product.writer` |
| PUT | `/{productId}/tags` | タグ一覧を冪等に置換。 | `inventory.product.writer` |
| PUT | `/{productId}/specs` | 追加仕様マップを冪等に置換。 | `inventory.product.writer` |

バルク操作エンドポイントを追加する場合は 1 回 100 件以内とする。

#### 6.2.2 リクエスト／レスポンス契約

- すべてのリクエストボディに Jakarta Bean Validation を適用。`material`、`ski_type`、`difficulty_level`、`flex`、`publish_status` は列挙型を OpenAPI で参照。
- レスポンスにトレーサビリティ用メタデータ（`sourceSystem`、`catalogVersion`、`ingestedAt`、`checksum`）を含める。
- ページングはポリシーに従い `limit`（<=100）＋`cursor` を使用。検索は `brandId`、`categoryId`、`subcategoryId`、`publishStatus`、`q`（名前／説明部分一致）、`priceMin`、`priceMax`、`sort=price|name` と任意の `direction=asc|desc`（既定は関連度、適用時は昇順）。
- 変更系エンドポイントは `Idempotency-Key` ヘッダー必須で、Redis に 30 分保持（既存冪等性サービスを再利用）。

#### 6.2.3 ビジネスルール

- `sku` はサービス全体で一意（大文字小文字区別なし）。制約と事前検証で強制。
- カテゴリは存在かつアクティブであること。`inventory_product.category` を参照。
- ブランドも存在かつアクティブであること。
- 公開ステータス遷移は `DRAFT`→`PUBLISHED`、`PUBLISHED`→`DISCONTINUED` のみ。ドメインサービスで検証。
- 価格ルール: `sale_price <= base_price`、`cost_price <= base_price`。
- 在庫から商品が作成／更新された場合、Catalog がリコンサイルできるよう `source="INVENTORY"` を含む `Inventory.Product.Updated` を発行し、変更されたフィールドを `change_set` に含める。
- 論理削除時は `Inventory.Product.Deactivated` を発行し、`is_featured=false` に設定。
- バリアント操作で `stock_quantity` は指定がなければ 0 に設定。
- 主画像は常に 1 件のみ `is_primary=true`。

### 6.3 アーキテクチャとコンポーネント

- **モジュール境界**: `ProductModuleConfiguration`（Spring `@Configuration`）を導入し、コントローラ・サービス・リポジトリをインターフェース経由で配線。外部依存（DB・Service Bus・Redis）は `product.infrastructure` 内のアダプタ経由でアクセスし、在庫本体は `product.api` インターフェースのみ参照。
- **コントローラ**: `com.skishop.platform.inventory.product.api` に配置し、将来的に HTTP ゲートウェイ委譲できるようアプリケーションサービスインターフェースを呼び出す。
- **アプリケーションサービス** (`ProductCommandService`、`ProductQueryService`): バリデーション・トランザクション・イベント発行を調整。`ProductQueryService` は価格／カテゴリ／サブカテゴリ／名前フィルタとソートを提供し、リポジトリ仕様に委譲。インターフェース `ProductCommandPort`／`ProductQueryPort` で公開。
- **ドメインバリデータ**: `product.domain.validation` に配置し、カテゴリ／ブランド存在、価格制約、公開ステータス遷移などのルールをカプセル化。独立 Product-Service でも再利用可能とする。
- **リポジトリ**: §4 のテーブルを使用してトランザクション単位で操作。永続化アダプタは `ProductRepositoryPort`、`ProductVariantRepositoryPort` 等を実装し、将来 REST/gRPC クライアントへ置換できるようにする。
- **メッセージング**: アウトボックスを拡張し、`Inventory.Product.Created`、`Inventory.Product.Updated`、`Inventory.Product.Deactivated`、`Inventory.Product.VariantChanged` を `inventory.product.v1` トピックへ発行（スキーマバージョンと署名ヘッダー付き）。`ProductEventPublisher` による `ProductEventPort` でカプセル化。
- **Catalog 同期**: 在庫起点の変更時は `catalog.product.command.v1` コマンドキューへ差分を送信。Resilience4j で再試行 3 回＋バックオフを設定し、DLQ を処理。`CatalogCommandGateway` インターフェースでラップし、将来専用サービスに置換できるようにする。
- **キャッシュ**: 変更時に `product:sku:{sku}` と `product:list:{cursor}` を無効化。キャッシュ操作は `ProductCachePort` を介して行い、関心事を分離。

### 6.4 セキュリティとコンプライアンス

- §6.2.1 の OAuth スコープを強制。Entra ロール `InventoryProductReader`、`InventoryProductWriter`、`InventoryProductAdmin` に対応付け。
- `inventory_audit` テーブルに俳優ハッシュ、操作、リソース ID、変更前後チェックサム、trace ID を記録。
- API Gateway の `Bucket4j` で CRUD エンドポイントを書込み 100 件/分／クライアントにレート制限。
- 入力サニタイズ: 許可されていない HTML タグを拒否し、URL プロトコルは `https` のみ許可。
- シークレットは Catalog コマンドキュー資格情報を含め Key Vault 参照を使用。

### 6.5 可観測性とメトリクス

- Micrometer タイマー: `inventory.product.api.latency{operation}`。
- カウンタ: `inventory.product.api.error{operation,status}`。
- ゲージ: `inventory.product.shadow.count`（Catalog 未承諾レコード数）。
- トレーシング: span に `productId`、`sku`、`changeType` を注釈。
- ログ: 構造化 JSON で俳優ハッシュ、`idempotencyKey`、`changeSet` を記録。生の PII は記録しない。

### 6.6 テスト戦略

- **ユニット**: ドメインバリデータ（価格・公開遷移）、サービスロジック、マッパー変換。
- **コンポーネント**: WebMvcTest で JSON 契約、Problem+JSON エラー、価格／名前のフィルタとソートを検証。
- **統合**: Testcontainers で商品＋子テーブルに跨るトランザクション原子性とアウトボックス保存を確認。
- **契約**: 商品イベントの AsyncAPI スキーマ検証、Catalog チームとのコンシューマ主導テスト。
- **性能**: CRUD エンドポイントに対する k6 シナリオ（読取 50 rps、書込 10 rps）で p95 < 350ms を確認。
- **カオス**: Catalog コマンドキュー障害を模擬し、DLQ＋再試行挙動が文書化通りに動くか検証。

### 6.7 デプロイ計画

1. Phase 4 調整（フィーチャーフラグ付き）を先にデプロイ（§5）。
2. CRUD コントローラをフラグ `FEAT_INV_PRODUCT_CRUD` で無効化した状態で展開。
3. ステージングで検証し、バックフィル実行後に Catalog が在庫起点イベントを承諾することを確認。
4. 書込みエンドポイントを社内管理者に 1% で開放し、安定 1 週後に一般提供。
5. API ドキュメント（`openapi/inventory-management-service.v1.yaml`）を更新し、下流チームへ共有。

### 6.8 ランブックとドキュメント

- `docs/phase4-readiness-checklist.md` に商品同期検証手順を追加。
- 新ランブック作成:
  - `runbooks/product-sync-recovery.md`
  - `runbooks/product-crud-dlq.md`
  - `runbooks/product-cache-invalidation.md`
- README にサンプル API ワークフロー（商品作成→バリアント追加→公開→非活性化）を curl 例付きで記載。

---

## 7. リスクと対策

| リスク | 影響 | 対策 |
| --- | --- | --- |
| Catalog と Inventory 投影の不整合 | 在庫可視性誤り | チェックサム、同期ラグアラート、DLQ リプレイツール、手動リコンサイルランブック |
| CRUD 書込みが Catalog ルールと乖離 | データ整合性問題 | 共有バリデーションライブラリ、契約テスト、Catalog コマンド応答と補償アクション |
| バルク同期中の性能劣化 | 予約 SLA 低下 | ピーク外時間にバックフィル、取り込みスロットリング、DB 負荷監視、アウトボックス SKIP LOCKED |
| CRUD API への不正アクセス | コンプライアンス違反 | 厳格な RBAC、API Gateway レート制限、監査ログ |
| キャッシュ陳腐化 | UI 表示不一致 | TTL 制御、更新時の明示無効化、ヘルスチェック |

---

## 8. 受け入れ基準まとめ

1. Liquibase `V0005__product_projection` がエラーなく適用され、バックフィル後にテーブルが充足されている。
2. Phase 4 フロー（予約・配送）がフラグ ON で商品メタデータを追加し、フラグ OFF でフォールバックする。
3. 商品同期メトリクス／ダッシュボードが稼働し、意図的エラーでアラートが発火する。
4. CRUD エンドポイントが自動／手動テストに合格し、セキュリティスコープを強制し、正しいアウトボックスエントリを生成する。
5. Catalog が在庫起点更新を SLA（≦2 分）以内に承諾するか、DLQ ワークフローが乖離を捕捉する。
6. ドキュメントとランブックが更新・運用／アーキレビューで承認される。

---

## 9. 将来のサービス抽出に向けた準備計画

独立 Product-Service への道筋を確保するため、実装は以下のガードレールを満たすこと。

1. **スキーマ分離**: 商品テーブルは `inventory_product` に限定し、在庫台帳テーブルとのクロススキーマ JOIN を禁止。アクセスはリモートサービスへ再マッピング可能なリポジトリ経由とする。
2. **API サーフェス契約**: `product.api` パッケージの `ProductReadFacade`、`ProductCommandPort` などのインターフェースを JavaDoc で期待挙動込みで文書化。将来公開契約として利用。
3. **構成トグル**: `inventory.product.module.enabled` プロパティ（既定 true）で商品モジュール配線を外部化。false 時は Catalog から取得した薄い DTO にフォールバックし、埋め込みモジュールなしでも在庫システムが動作できることを証明。
4. **イベントバージョニング**: 将来サービスがそのまま採用できる AsyncAPI 仕様と整合させ、モジュール内で後方互換な進化ルールを維持。
5. **契約としての統合テスト**: `ProductModuleDecouplingIT` テストスイートを追加し、他パッケージがインフラクラスを直接参照しないことを検証。違反時は失敗させる。
6. **運用独立性**: 商品マイグレーションやバッチジョブを個別に無効化できる Helm／マニフェストのオーバーレイを提供し、専用 Product-Service がマイグレーションを所有する移行パスを確保。
7. **メトリクス・ログの名前空間**: 商品関連メトリクス／ログは `product.` プレフィックスで統一し、所有権移転時に抽出／フィルタ可能にする。

これらは四半期ごとにレビューし、違反時は境界逸脱を説明し復元計画を示す ADR を提出。

## 10. 未解決事項とフォローアップ

1. **Catalog 承諾プロトコル**: イベントベース ACK と REST コールバックのどちらを採用するか決定（初期想定: 2 分以内に Service Bus コマンド応答）。結果は ADR で追跡。
2. **検索／インデックス統合**: 新商品データを Azure Cognitive Search に同期する責務を Inventory が担うか Catalog に留めるか決定。
3. **価格ガバナンス**: PricingPromotion サービスと連携し、価格編集が価格ルールを順守するよう整合。追加イベントハンドシェイクが必要か検討。
4. **将来フェーズ**: 商品＋在庫データ統合の GraphQL 公開を Phase 5 候補として評価。

`FEAT_INV_PRODUCT_CRUD` を本番有効化する前に、すべての未解決項目に決着をつけること。
