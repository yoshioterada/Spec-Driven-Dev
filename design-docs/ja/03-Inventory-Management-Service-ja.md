# 在庫管理サービス詳細設計仕様書

## 1. サービス概要

### 1.1 目的と責務範囲

在庫管理サービスは、オンライン／店舗チャネル全体で販売・レンタル可能な在庫の正規台帳です。
SKU 単位の在庫可用性、バンドル構成品の分解、安全在庫バッファ、TTL 付き予約、倉庫レベルの補充シグナルを管理します。
ストアフロント向けの可用性を投影として公開し、複数倉庫の調達ルールをサポートし、サーガを通じて取消しや期限切れフローをオーケストレーションします。
下流サービス向けに在庫予約・確定・解放・調整 API を提供し、Sales／Delivery／Analytics／Notification 向けに状態変化を伝播する不変イベントを発行します。
価格決定・決済オーケストレーション・注文フルフィルメント方針は境界外ですが、チェックアウトとフルフィルメントのワークフローを強整合に保つための統合ポイントを提供します。

### 1.2 アーキテクチャ原則

- SKU と倉庫ごとの集約ルートで在庫数量と予約ライフサイクルのソース・オブ・トゥルースを強制します。
- CQRS を適用し、低レイテンシな読み取りモデル（チャネル別可用性）と台帳状態を変更するコマンドワークフローを分離します。
- すべての `Inventory.*` イベントに対し、トランザクション・アウトボックス発行と冪等コンシューマで下流整合性を保証します。
- サービス間通信にはリトライ（ジッター付き）、サーキットブレーカー、バルクヘッドなどのレジリエンスパターンを組み込み、過剰販売リスク時には安全側へフォールバックします。
- 個人関連データを保護するため、PII 参照をマスクし、アクター識別子をハッシュ化し、ログ出力を業務キーに限定します。
- `FEAT_INV_PRIORITY_RULES` などのフィーチャーフラグで実験的な割当戦略を制御し、基本的な予約ルールを損なわないようにします。

### 1.3 テクノロジースタック

| 技術要素 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語／ランタイム | Java 21 (LTS) | 予約スイープでバーチャルスレッドを活用したサービス実装 |
| フレームワーク | Spring Boot 3.5.6 | REST コントローラ、構成、レジリエンス方針、Actuator |
| 永続化 | PostgreSQL 16（inventory スキーマ） | 在庫台帳、予約、バンドルマッピング、アウトボックス |
| キャッシュ | Redis 7.2 | ホット可用性投影、予約 TTL ウォッチドッグ、冪等性キー |
| メッセージング | Azure Service Bus Premium | `Inventory.*` イベント発行およびカタログ／注文ドメインイベント受信 |
| 検索投影 | Azure Cognitive Search / OpenSearch | イベントで更新される任意の正規化カタログ可用性インデックス |
| バッチ／スケジューリング | Spring Batch + Quartz | 予約期限スイープ、安全在庫監査、倉庫リコンサイル |
| 可観測性 | OpenTelemetry、Micrometer、Azure Monitor | トレース、メトリクス、構造化 JSON ログ |
| シークレット | Azure Key Vault + マネージド ID | DB／Service Bus／フィーチャーフラグ用の認証情報保管 |
| フィーチャーフラグ | Azure App Configuration | 割当ルール、バックオーダー切替、リコンサイル周期を制御 |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルド、CVE スキャン、段階的デリバリ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

コマンドハンドラは在庫集約を永続化し、同一トランザクション内でアウトボックスイベントを追記します。
専用ディスパッチャが、在庫／予約／補充といったセマンティクスで分類された Azure Service Bus トピックへステージ済みイベントを発行します。
Catalog／Sales Management／Delivery からの入力イベントで投影更新、予約確定、リバースロジスティクスを駆動します。
アーキテクチャは割当 TTL 内での予約確定を必須とし、最終的整合性を維持しながら過剰販売を防ぎます。

```mermaid
graph TD
  UI[Storefront / Admin UI] -->|Availability Query| API[Inventory Query Handlers]
  Sales[Sales Management Service] -->|Reserve/Confirm| Commands[Command Handlers]
  Commands --> Repo[PostgreSQL Ledger]
  Repo --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus Topics)]
  SB --> Delivery[Delivery Service]
  SB --> Analytics[Analytics Service]
  SB --> Notification[Notification Service]
  Catalog[Catalog Service] -->|Product Published| Consumers[Event Consumers]
  Delivery -->|Shipment Updates| Consumers
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保存データ |
| --- | --- | --- | --- |
| 在庫管理サービス | 在庫台帳 | 倉庫別 SKU 在庫、破損在庫、安全在庫 | `stock_item`、`stock_snapshot`、`safety_stock` |
| 在庫管理サービス | 予約台帳 | 待機／確定／解放予約（TTL とサーガ参照含む） | `reservation`、`reservation_history`、`reservation_outbox` |
| 在庫管理サービス | バンドル構成 | バンドルと構成品の割当比率 | `bundle`、`bundle_component` |
| 在庫管理サービス | アウトボックスログ | 発行待ちの耐久 `Inventory.*` イベント | `outbox_event` |
| Sales Management サービス | 注文台帳 | 注文行に紐付く予約 ID | プライベート注文テーブル |
| Delivery サービス | フルフィルメント投影 | 予約 ID を参照する配送進捗・梱包トラッキング | Delivery リードモデル |

### 2.3 イベント設計

#### 2.3.1 取り込みイベント（Incoming Events）

| イベント名 | 発生元 | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Catalog.Product.Published` | Catalog サービス | `productId`、`sku`、`attributes`、`bundleComponents?` | 在庫レコード初期化、バンドル紐付け、投影初期化 |
| `Catalog.Product.Updated` | Catalog サービス | `productId`、変更属性、廃止フラグ | 可用性投影更新、廃止 SKU のマーク |
| `Order.Order.Created` | Sales Management サービス | `orderId`、`orderLines`、`reservationRequests` | 行ごとに予約を試行し、成功／失敗イベントを発行 |
| `Order.Order.Canceled` | Sales Management サービス | `orderId`、`reservationIds`、取消理由 | 予約解放、利用可能在庫の増加 |
| `Order.Order.ShipmentPartiallyFulfilled` | Sales Management サービス | `orderId`、`reservationIds`、`shippedQty` | 残り予約数量を調整し、コミット済み在庫を追跡 |
| `Delivery.Shipment.Delivered` | Delivery サービス | `shipmentId`、`reservationIds`、`deliveredQty` | 予約をフルフィル済みにし、分析カウンタ更新 |
| `Return.RMA.Created` | Support サービス | `rmaId`、`reservationIds`、状態、再入庫可否 | 検品保留、再入庫ジョブをスケジュール |
| `FeatureFlag.Updated` | プラットフォーム設定 | `flagKey`、`value`、`changedAt` | 割当戦略や安全在庫閾値の再構成 |

#### 2.3.2 発行イベント（Outgoing Events）

| イベント名 | 宛先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Inventory.Stock.Reserved` | トピック `inventory.reservation.v1` | `reservationId`、`sku`、`warehouseId`、`quantity`、`ttl`、`orderId` | 予約コミット成功後 |
| `Inventory.Stock.ReservationExpired` | トピック `inventory.reservation.v1` | `reservationId`、`reason`、`expiredAt`、`orderId` | 予約 TTL 失効時 |
| `Inventory.Stock.Confirmed` | トピック `inventory.reservation.v1` | `reservationId`、`confirmedQty`、`orderId`、`confirmationAt` | 注文確定または決済完了時 |
| `Inventory.Stock.Released` | トピック `inventory.reservation.v1` | `reservationId`、`releasedQty`、`reason`、`orderId` | Sales が取消または数量減少時 |
| `Inventory.Stock.Adjusted` | トピック `inventory.stock.v1` | `sku`、`warehouseId`、`delta`、`reason`、`actorHash` | 手動／自動の在庫調整時 |
| `Inventory.Stock.ReplenishmentSuggested` | トピック `inventory.planning.v1` | `sku`、`warehouseId`、`suggestedQty`、`leadTimeDays` | 安全在庫監査時 |
| `Inventory.Bundle.ComponentShortage` | トピック `inventory.bundle.v1` | `bundleId`、`componentSku`、`availableQty`、`requiredQty` | バンドル構成品不足時 |
| `Inventory.Returns.Restocked` | トピック `inventory.stock.v1` | `reservationId`、`sku`、`restockedQty`、`inspectionResult` | RMA 再入庫確認後 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

サービスはコマンドハンドラ、ドメイン集約、リポジトリ、アウトバウンドアダプタを組み合わせたヘキサゴナル構成を採用します。
コマンド側コントローラは REST リクエストと Service Bus コマンドを受け付け、冪等性ヘッダーを検証してアプリケーションサービスへ委譲します。
ドメインサービスは割当ポリシー、安全在庫計算、バンドル分解ロジックをカプセル化します。
インフラアダプタは PostgreSQL 永続化、Redis キャッシュ、アウトボックス発行、外部サービスクライアント（Catalog REST フォールバック）を担当します。
クエリサービスはコマンドトランザクションから独立した読み取りモデルを専用 REST エンドポイント経由で公開します。

```mermaid
graph TD
  Controller[REST Controllers] --> AppService[Application Services]
  SBConsumer[Service Bus Consumers] --> AppService
  AppService --> DomainService[Domain Services]
  DomainService --> Repo[Inventory Repositories]
  Repo --> Postgres[(PostgreSQL)]
  DomainService --> Cache[Redis Cache]
  AppService --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> Publisher[Service Bus Publisher]
  QueryController[Query Controllers] --> ProjectionRepo[Projection Repositories]
  ProjectionRepo --> Projections[(Read Models)]
```

### 3.2 コンポーネント連携

Sales Management からの予約コマンドは `Idempotency-Key` を伴い在庫コントローラを呼び出し、重複送信を防ぎます。
アプリケーションサービスは SKU 状態と安全在庫閾値を検証し、倉庫ごとの割当をドメインサービスへ委譲します。
成功した予約は台帳へ永続化され、可用数量を調整し、イベントをキューに追加します。
クエリコントローラは Redis バックの投影から倉庫横断の可用性を提供し、チャネルやスキルレベルなどのフィルタを受け付けます。
スケジュールジョブは Delivery 更新と照合し、部分出荷の台帳調整と残在庫イベントを発行します。

```mermaid
graph TD
  Sales -->|Reserve Request| REST[Inventory Reservation API]
  REST --> Validation[Validation & Idempotency]
  Validation --> Allocation[Allocation Domain Service]
  Allocation --> LedgerUpdate[Ledger Persistence]
  LedgerUpdate --> EventQueue[Outbox Append]
  EventQueue --> Publisher[Service Bus Publish]
  REST --> Response{Reservation Result}
  QueryClient[Storefront] --> QueryAPI[Availability API]
  QueryAPI --> Redis[(Redis Projection)]
  Redis --> QueryResponse{Availability View}
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

在庫エンティティは SKU レベルの集約、予約ステートマシン、バンドル構成を表現します。
各集約は楽観ロックのバージョン列、ULID、ドメインイベントをアウトボックスへ追加するフックを保持します。
履歴テーブルは証跡解析やキャパシティ計画を支える追記専用監査情報を保持します。

```mermaid
classDiagram
  class StockItem {
    +ULID id
    +String sku
    +String warehouseId
    +int onHandQty
    +int reservedQty
    +int safetyStock
    +boolean discontinued
    +ZonedDateTime updatedAt
    +int version
    +List<StockAdjustment> adjustments
    +String warehouseId
    +ULID orderId
    +int requestedQty
    +int confirmedQty
    +ReservationStatus status
    +ZonedDateTime expiresAt
    +int version
  }
  class Bundle {
    +ULID id
    +String bundleSku
    +String name
    +boolean active
  }
  class BundleComponent {
    +ULID id
    +String bundleSku
    +String componentSku
    +int quantityRatio
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +ZonedDateTime occurredAt
    +String traceId
    +OutboxStatus status
  }
  StockItem "1" -- "*" Reservation : reserves
  Bundle "1" -- "*" BundleComponent : contains
  StockItem "1" -- "*" OutboxEvent : raises
```

#### 4.1.2 サービスクラス

サービスクラスは割当戦略、予約ライフサイクル管理、補充分析といったビジネスルールをオーケストレートします。
永続化・メッセージング・外部参照のポートに依存することで、将来的なアダプター交換や単体テストが容易になります。

```mermaid
classDiagram
  class InventoryAllocationService {
    +reserve(ReserveCommand) Reservation
    +confirm(ConfirmCommand) Reservation
    +release(ReleaseCommand) Reservation
    +expire(ExpireCommand) Reservation
  }
  class BundleAvailabilityService {
    +calculateAvailability(String bundleSku) AvailabilityResult
    +validateComponents(ReserveCommand) void
  }
  class SafetyStockService {
    +evaluateThresholds(String sku) SafetyStockResult
    +suggestReplenishment(String sku) ReplenishmentSuggestion
  }
  class ReservationSagaCoordinator {
    +startSaga(Reservation) void
    +handleOrderResponse(OrderReservationReply) void
  }
  InventoryAllocationService --> ReservationRepository
  InventoryAllocationService --> StockRepository
  InventoryAllocationService --> DomainEventPublisher
  BundleAvailabilityService --> StockRepository
  SafetyStockService --> StockRepository
  ReservationSagaCoordinator --> OutboxPublisher
```

### 4.2 シーケンス図

サービス間のシーケンスは、Sales／Inventory／Delivery ドメインを跨ぐ予約フローとフルフィルメント調整を示します。
サーガ調整により、失敗時には補償アクションがトリガーされ、在庫整合性と過剰販売防止が維持されます。

#### 4.2.1 Sales Management サービスとの連携

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Sales as Sales Management Service
  participant Inv as Inventory Management Service
  participant Bus as Azure Service Bus

  Cart->>Sales: Submit Checkout(orderDraft)
  Sales->>Inv: POST /api/v1/inventory/reservations (orderLines, Idempotency-Key)
  Inv->>Inv: Validate SKUs and safety stock
  Inv->>Inv: Persist reservation ledger (transaction + outbox)
  Inv->>Bus: Publish Inventory.Stock.Reserved
  Inv-->>Sales: 200 OK (reservationIds)
  Bus-->>Sales: Inventory.Stock.Reserved
  Sales->>Cart: Reservation confirmation & payment instructions
```

#### 4.2.2 Delivery サービスとの連携

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Inv as Inventory Management Service
  participant Delivery as Delivery Service
  participant Bus as Azure Service Bus

  Sales->>Inv: PATCH /api/v1/inventory/reservations/{id}/confirm
  Inv->>Bus: Publish Inventory.Stock.Confirmed
  Delivery-->>Bus: Subscribe to Inventory.Stock.Confirmed
  Delivery->>Delivery: Create shipment tasks
  Delivery->>Bus: Publish Delivery.Shipment.Delivered
  Bus-->>Inv: Delivery.Shipment.Delivered
  Inv->>Inv: Mark reservation fulfilled, adjust ledger
  Inv->>Bus: Publish Inventory.Returns.Restocked (if restock)
```

## 5. ER 図設計

データベーススキーマは在庫・予約・バンドル・履歴調整を分離し、明確な監査証跡と可用性／補充分析に適したクエリ性能を提供します。
二次投影は読み取りモデルを支援し、正規台帳は外部キーと楽観ロックで整合性を強制します。

### 5.1 データベース設計

```mermaid
erDiagram
  STOCK_ITEM ||--o{ RESERVATION : has
  STOCK_ITEM ||--o{ STOCK_ADJUSTMENT : records
  STOCK_ITEM ||--o{ SAFETY_STOCK : enforces
  BUNDLE ||--o{ BUNDLE_COMPONENT : includes
  RESERVATION ||--o{ RESERVATION_HISTORY : tracks
  RESERVATION ||--o{ RESERVATION_OUTBOX : emits
```

### 5.2 制約・インデックス設計

| テーブル | 制約／インデックス | 目的 |
| --- | --- | --- |
| `stock_item` | `PK_stock_item(id)`、`UK_stock_item_sku_wh(sku, warehouse_id)` | 倉庫ごとの SKU 一意性と高速ルックアップ |
| `stock_item` | `(sku, warehouse_id, discontinued)` の `IDX_stock_item_available` | 可用性クエリ高速化 |
| `reservation` | `PK_reservation(id)` | 主キー |
| `reservation` | `(order_id)` の `IDX_reservation_order` | 注文ごとの予約取得 |
| `reservation` | `(status, expires_at)` の `IDX_reservation_status_ttl` | TTL スイープ高速化 |
| `reservation_history` | `IDX_reservation_history_reservation` | 監査取得 |
| `bundle_component` | `PK_bundle_component(id)`、`IDX_bundle_component_bundle` | バンドル分解用 |
| `outbox_event` | `(status, created_at)` の `IDX_outbox_status_created` | ディスパッチャのポーリング最適化 |

## 6. RESTful API 設計

### 6.1 予約管理 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/inventory/reservations` | 注文行の予約を作成 | ボディ: `orderId`, `lines[]`、ヘッダー: `Idempotency-Key` | 201 予約サマリ |
| PATCH | `/api/v1/inventory/reservations/{reservationId}/confirm` | 割当予約数量を確定 | パス: `reservationId`、ボディ: `confirmedQty` | 200 更新済み予約 |
| PATCH | `/api/v1/inventory/reservations/{reservationId}/release` | 予約を部分／全解放 | パス: `reservationId`、ボディ: `releaseQty`, `reason` | 200 OK |
| GET | `/api/v1/inventory/reservations/{reservationId}` | 予約詳細を取得 | パス: `reservationId` | 200 予約オブジェクト |

### 6.2 在庫調整 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/inventory/stock-adjustments` | 手動／自動の在庫調整を記録 | ボディ: `sku`, `warehouseId`, `delta`, `reason`, `actor` | 201 調整レコード |
| GET | `/api/v1/inventory/stock-items/{sku}` | 倉庫横断の在庫サマリ取得 | パス: `sku`、クエリ: `channel?` | 200 可用性サマリ |
| PUT | `/api/v1/inventory/safety-stock/{sku}` | 安全在庫閾値を更新 | パス: `sku`、ボディ: `warehouseId`, `safetyStock` | 200 OK |
| GET | `/api/v1/inventory/replenishment-suggestions` | 補充提案を一覧 | クエリ: `warehouseId?`, `status?` | 200 提案リスト |

### 6.3 バンドル可用性 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/inventory/bundles/{bundleSku}/availability` | 構成品在庫に基づくバンドル可用性計算 | パス: `bundleSku` | 200 バンドル可用性 |
| POST | `/api/v1/inventory/bundles` | バンドル構成の作成／更新 | ボディ: `bundleSku`, `components[]` | 201 / 200 |
| DELETE | `/api/v1/inventory/bundles/{bundleSku}` | バンドル非アクティブ化 | パス: `bundleSku` | 204 No Content |

### 6.4 投影・レポート API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/inventory/availability` | フィルタ付きの可用性集計クエリ | クエリ: `sku?`, `category?`, `warehouseId?`, `channel?` | 200 ページング投影 |
| GET | `/api/v1/inventory/reservations` | ステータス／TTL で予約を一覧 | クエリ: `status?`, `expiresBefore?`, `orderId?` | 200 ページングリスト |
| GET | `/api/v1/inventory/audit/adjustments` | 在庫調整の監査エクスポート | クエリ: `from`, `to`, `warehouseId?` | 200 CSV/JSON リンク |
| GET | `/actuator/inventory-metrics` | 可観測性スタック向けメトリクス | なし | 200 Prometheus 形式 |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 ReservationResource

Sales Management や Support から利用される予約ライフサイクル操作を公開します。
冪等性検証、スコープ（`inventory.reserve`）確認、アプリケーション層へのコマンド委譲、エラー時の Problem+JSON マッピングを実施します。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createReservation` | 注文行ごとに予約を作成 | `CreateReservationRequest` | `ResponseEntity<List<ReservationDto>>` | 在庫可用性検証、割当サービス呼び出し |
| `confirmReservation` | 予約数量を確定 | `reservationId`, `ConfirmReservationRequest` | `ResponseEntity<ReservationDto>` | ステータス `PENDING_CONFIRMATION` を確認し台帳更新 |
| `releaseReservation` | 予約数量を解放 | `reservationId`, `ReleaseReservationRequest` | `ResponseEntity<ReservationDto>` | 部分解放と理由記録 |
| `getReservation` | 予約詳細取得 | `reservationId` | `ResponseEntity<ReservationDto>` | 台帳のスナップショット返却 |

#### 7.1.2 StockAdjustmentResource

運用チーム向けに手動調整、安全在庫更新、補充提案クエリを処理します。
RBAC スコープ（`inventory.admin`）を強制し、監査コンプライアンスのためアクター識別子をハッシュ化してログ記録します。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `adjustStock` | 在庫調整の作成 | `StockAdjustmentRequest` | `ResponseEntity<StockAdjustmentDto>` | Δ を適用し監査履歴とイベントを記録 |
| `updateSafetyStock` | 安全在庫閾値更新 | `sku`, `SafetyStockRequest` | `ResponseEntity<StockItemDto>` | 警告再計算と台帳更新 |
| `listReplenishmentSuggestions` | 補充提案一覧 | `SuggestionFilter` | `ResponseEntity<Page<ReplenishmentSuggestionDto>>` | 計算済み投影をクエリ |
| `getStockItem` | 在庫サマリ取得 | `sku`, `channel?` | `ResponseEntity<StockSummaryDto>` | 投影キャッシュから読み取り、必要に応じ DB フォールバック |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 ReservationApplicationService

予約要求を調整し、Sales Management とのサーガ相関と並行制御を保証します。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `reserve` | 予約作成を処理 | `ReserveCommand` | `ReservationResult` | SKU 状態検証、割当サービス委譲、台帳永続化 |
| `confirm` | 予約確定を処理 | `ConfirmCommand` | `ReservationResult` | 確定数量更新とイベント発行 |
| `release` | 予約解放を処理 | `ReleaseCommand` | `ReservationResult` | 補償アクション適用とイベント発行 |
| `expire` | 予約期限切れ処理 | `ExpireCommand` | `ReservationResult` | スケジューラから呼び出し、在庫解放 |

#### 7.2.2 StockMaintenanceService

在庫水準、安全在庫閾値、補充ワークフローを維持管理します。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `adjustStock` | 手動／自動調整を適用 | `AdjustStockCommand` | `StockItem` | Δ 永続化、監査記録、`Stock.Adjusted` 発行 |
| `updateSafetyStock` | 安全在庫閾値更新 | `UpdateSafetyStockCommand` | `StockItem` | 最小閾値の検証とアラートスケジュール |
| `generateReplenishment` | 補充提案を生成 | `GenerateReplenishmentCommand` | `List<ReplenishmentSuggestion>` | 売上速度と安全在庫を分析 |

### 7.3 ドメインサービスクラス

#### 7.3.1 InventoryAllocationDomainService

倉庫優先度、安全在庫バッファ、バンドル分解を考慮した割当アルゴリズムをカプセル化します。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `allocate` | 倉庫横断で数量割当 | `AllocationRequest` | `AllocationResult` | 優先度適用、安全在庫遵守、複数倉庫への分割 |
| `validateBundle` | バンドル構成品の可用性確認 | `BundleAllocationRequest` | `void` | 構成品可用性を検証し不足時イベント発行 |
| `computeTTL` | 予約 TTL 算出 | `AllocationContext` | `Duration` | SLA ベース TTL を計算しフィーチャーフラグで上書き |

#### 7.3.2 SafetyStockDomainService

需要予測とリードタイムを用いて安全在庫計算と補充トリガーを管理します。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `calculateThreshold` | 安全在庫レベル算出 | `SafetyStockInput` | `SafetyStockResult` | 需要予測とサービスレベル目標を組み合わせ |
| `detectBreach` | 安全在庫逸脱を検知 | `StockItem` | `boolean` | 在庫不足をフラグし運用に通知 |
| `buildSuggestion` | 補充提案を生成 | `StockItem`, `SafetyStockResult` | `ReplenishmentSuggestion` | 計画トピック向けペイロードを構築 |

### 7.4 リポジトリクラス

#### 7.4.1 StockRepository

楽観ロックセマンティクスを持つ在庫台帳操作の永続化・クエリメソッドを提供します。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `findBySkuAndWarehouseForUpdate` | 在庫行を更新ロック | `sku`, `warehouseId` | `Optional<StockItem>` | `SELECT ... FOR UPDATE SKIP LOCKED` を使用 |
| `save` | 在庫アイテム保存 | `StockItem` | `StockItem` | バージョンチェック付きで書き込み |
| `findAvailableBySku` | 可用性集約を取得 | `sku` | `List<StockAvailabilityProjection>` | 投影を結合し結果をキャッシュ |

#### 7.4.2 ReservationRepository

サーガ調整用の予約集約と履歴記録を管理します。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 予約を永続化 | `Reservation` | `Reservation` | 集約と履歴を同一トランザクションで保存 |
| `findByIdForUpdate` | 予約行をロック | `reservationId` | `Optional<Reservation>` | 悲観的書き込みロック |
| `findExpiringReservations` | 期限接近予約を一覧 | `Instant threshold` | `List<Reservation>` | スケジュールスイープ用 |
| `findByOrderId` | 注文 ID で予約取得 | `orderId` | `List<Reservation>` | Sales リコンサイル支援 |

### 7.5 イベント処理クラス

#### 7.5.1 InventoryEventConsumer

Service Bus からのイベントを消費し、投影更新や内部処理をトリガーします。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onCatalogProductPublished` | カタログ公開イベント処理 | `CatalogProductPublished` | `void` | 在庫台帳と投影の初期化 |
| `onOrderCreated` | 新規注文イベント処理 | `OrderCreatedEvent` | `void` | 予約アプリケーションサービスへ委譲 |
| `onDeliveryShipmentDelivered` | 配送完了イベント処理 | `DeliveryShipmentDeliveredEvent` | `void` | 予約をフルフィル済みにし台帳更新 |

#### 7.5.2 InventoryEventPublisher

アウトボックス発行ロジックをカプセル化し、イベントメタデータがプラットフォームのエンベロープ要件に準拠することを保証します。

| メソッド | 説明 | パラメータ | 戻り値 | イベント発行 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | 発行待ちイベントを送信 | なし | `void` | 未発行イベントを読み出し署名し Service Bus へ送信 |
| `publishEvent` | 単一ドメインイベントを送信 | `InventoryDomainEvent` | `void` | ペイロードをシリアライズしトレースヘッダー付与 |
| `markPublished` | イベントを発行済みに設定 | `eventId` | `void` | 再試行メタデータとともにアウトボックス状態を更新 |

## 8. 他マイクロサービスとの統合設計

### 8.1 統合アーキテクチャ

在庫サービスは Sales Management、Payment Cart、Delivery、Support、Analytics、Catalog と REST API および Service Bus トピックを通じて統合します。
同期通信は予約コマンドと可用性クエリに限定し、状態変化はスキーマ登録済みの `Inventory.*` イベントで伝播します。
サーガオーケストレーションにより、注文予約・決済承認・フルフィルメントを調整し、失敗時は補償アクションを実行します。

```mermaid
sequenceDiagram
  participant Sales
  participant Inventory
  participant Payment as Payment Cart
  participant Delivery
  participant Analytics

  Sales->>Inventory: Reserve items
  Inventory-->>Sales: Reservation IDs
  Sales->>Payment: Authorize payment
  Payment-->>Sales: Authorization result
  Sales->>Inventory: Confirm reservation
  Inventory->>Delivery: Inventory.Stock.Confirmed event
  Delivery-->>Inventory: Delivery.Shipment.Delivered event
  Inventory->>Analytics: Inventory.Stock.Adjusted / Reservation events
```

統合原則:

1. 分散ロックを避けるため非同期イベントと冪等コマンドを優先します。
2. 可観測性と重複排除のため `Idempotency-Key`、`traceparent`、`x-correlation-id` を付与します。
3. 処理前に JSON スキーマレジストリで受信ペイロードを検証します。
4. 決済や配送の失敗はその場でのロールバックではなくサーガ補償で処理します。
5. デプロイ前に REST 統合向け契約テスト（Spring Cloud Contract、Pact）を実施します。

### 8.2 イベント統合フロー

#### 8.2.1 チェックアウト予約処理の統合

```mermaid
flowchart TD
  A[Checkout Initiated] --> B[Sales Service emits Order.Order.Created]
  B --> C[Inventory reserves stock]
  C --> D[Inventory.Stock.Reserved event]
  D --> E[Payment Cart awaits reservation confirmation]
  E --> F[Payment Authorized]
  F --> G[Sales confirms order]
  G --> H[Inventory.Stock.Confirmed event]
```

#### 8.2.2 返品再入庫処理の統合

```mermaid
flowchart TD
  RMA[Return Created] --> Inspect[Inspection & Grading]
  Inspect --> Decision{Restockable?}
  Decision -- Yes --> Update[Inventory updates stock ledger]
  Update --> Event[Inventory.Returns.Restocked event]
  Event --> Analytics[Analytics & Notification consume]
  Decision -- No --> Dispose[Route to disposal / refurbishment]
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序の保証

- 同じ予約 ID に対するイベントは ULID を利用してコミット順序を保持します。
- アウトボックスディスパッチャは集約ごとに順次発行し、Service Bus では `reservationId` でパーティションキーを設定して順序を維持します。
- コンシューマは `eventId` と `reservationId` を冪等キーとして使用し、再試行時も重複処理を防ぎます。

#### 8.3.2 キャッシュ整合性管理

Redis は `inventory:sku:{sku}:channel:{channel}` といったキーでホット可用性投影を保持します。
キャッシュはコミット後に同期更新され、イベントコンシューマ経由でも非同期更新されるため、ドリフトを防止します。
キャッシュが欠落・陳腐化している場合、DB フォールバックで整合読み取りを提供します。

```mermaid
flowchart TD
  Commit[Ledger Commit] --> CacheUpdate[Update Redis Projection]
  CacheUpdate --> Publish[Publish Inventory.* Event]
  Publish --> Consumer[Projection Consumer]
  Consumer --> Rebuild[Rebuild Derived Caches/Search Index]
  Rebuild --> Validation[Run Consistency Checks]
```

| 項目 | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| `availableQty` | 予約コミット／解放直後 | 台帳とキャッシュ値を比較 |
| `safetyStock` | 安全在庫更新後 | Redis の閾値が DB と一致するか確認 |
| `bundleAvailability` | 構成品変化後 | バンドルサービスで再計算し負値が無いことを検証 |

### 8.4 統合エラー処理

#### 8.4.1 エラーハンドリング戦略

- 一時的な Service Bus 発行失敗は指数バックオフ付きで最大 3 回リトライし、失敗時は DLQ に送ります。
- ビジネスバリデーション失敗（廃止 SKU など）は Problem+JSON を添えて `inventory.reservation.dlq` に送信し手動調査を促します。
- 構造化監査ログ（`ts`、`level`、`service`、`traceId`、`reservationId`、`errorCode`）を俳優ハッシュ付きで出力します。
- 下流の失敗シグナルを受けた場合は補償イベント（`Inventory.Stock.Released`）を発行します。

戦略ポイント:

- プラットフォームのエラー分類を維持し、RFC7807 レスポンスへ対応付けます。
- DLQ サイズを監視し、バックログが閾値（50 メッセージ）を超えたらアラートを出します。
- Catalog や Sales 依存が障害となった場合はサーキットブレーカーで波及障害を防ぎます。

#### 8.4.2 データ修復／リカバリ機能

在庫サービスは予約リコンサイル、投影再構築、アウトボックス再処理を安全に実行する運用タスクを提供します。

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutbox(eventIdRange)` | 未送信イベントを再送 | 管理 CLI またはスケジュールジョブ |
| `rebuildProjection(sku)` | Redis 投影を DB から再構築 | RBAC 制御された管理 API |
| `reconcileReservation(orderId)` | 予約と注文状態を突合 | 管理 API でサーガチェックを起動 |
| `adjustForDiscrepancy(sku, warehouseId, delta)` | 誤差を補正 | 管理 API／CLI |

```mermaid
flowchart TD
  Start[Detection of Anomaly] --> Identify[Identify affected SKUs]
  Identify --> Action{Action Type}
  Action -- Outbox Gap --> Replay[Replay Outbox]
  Action -- Projection Drift --> Rebuild[Rebuild Projection]
  Action -- Quantity Mismatch --> Adjust[Adjustment Command]
  Replay --> Verify[Run Consistency Checks]
  Rebuild --> Verify
  Adjust --> Verify
  Verify --> End[Close Incident]
```

## 9. 具体的な運用統合シナリオ

### 9.1 シーズン在庫の新規セットアップ

サービスはピークシーズン前に SKU 追加、倉庫割当、安全在庫定義を一括オンボーディングできます。

#### 9.1.1 初期在庫セットアップ

```mermaid
flowchart TD
  CatalogImport[Catalog Upload Completed] --> Publish[Catalog.Product.Published]
  Publish --> Init[Inventory seeds stock_item entries]
  Init --> Safety[Set safety stock baseline]
  Safety --> Audit[Record audit logs]
```

詳細手順:

1. Catalog サービスが新 SKU 用の `Catalog.Product.Published` を発行します。
2. Inventory コンシューマが `stock_item`、`bundle_component`、既定の `safety_stock` を作成します。
3. 運用 API で `stock-adjustments` エンドポイントを呼び出し初期在庫を設定します。
4. `Inventory.Stock.Adjusted` を発行し、Analytics／Notification に通知します。

#### 9.1.2 既存商品の在庫追加

```mermaid
flowchart TD
  Receive[Receive shipment at warehouse] --> Scan[Scan SKU and quantity]
  Scan --> Adjust[POST /stock-adjustments]
  Adjust --> Ledger[Update ledger & history]
  Ledger --> Event[Emit Inventory.Stock.Adjusted]
  Event --> Notify[Analytics & Delivery projections update]
```

詳細手順:

1. 倉庫システムが入荷情報で `POST /stock-adjustments` を呼び出します。
2. Inventory が調整を永続化し、投影を更新し、イベントを登録します。
3. Analytics がイベントを消費してダッシュボードを更新し、Notification がマーチャンダイジングへ通知します。
4. 安全在庫サービスが入荷量と予測を比較し閾値を再計算します。

### 9.2 予約ライフサイクル運用

ピークシーズン中は、多数の予約・期限切れ・解放を過剰販売なしで処理する必要があります。

#### 9.2.1 高並行予約シナリオ

```mermaid
flowchart TD
  Start[Concurrent checkout requests] --> Throttle[Apply rate limiting per user]
  Throttle --> Reserve[Reserve stock with Idempotency-Key]
  Reserve --> TTL[Persist expiration TTL]
  TTL --> Monitor[Scheduler monitors expiring reservations]
  Monitor --> Expire[Expire stale reservations]
  Expire --> Release[Emit Inventory.Stock.ReservationExpired]
  Release --> UpdateCache[Update Redis projections]
```

詳細手順:

1. Sales サービスが Redis カウンタでユーザー単位の予約リトライを制限します。
2. Inventory は `SELECT ... FOR UPDATE SKIP LOCKED` を使いデッドロックなくリクエストを検証します。
3. 予約は TTL とサーガ相関 ID を保持します。
4. スケジュールジョブが TTL 超過予約を期限切れにし、在庫解放とイベント発行を実施します。
5. ストアフロントの可用性更新はキャッシュ更新によりサブ秒で反映されます。

### 9.3 他サービスとの統合

在庫サービスは返品処理や配送確定で Support／Delivery と連携します。

#### 9.3.1 返品再入庫シナリオ

```mermaid
flowchart TD
  Support[Support Service approves RMA] --> Event[Return.RMA.Created]
  Event --> Hold[Inventory holds quantity for inspection]
  Hold --> Inspect[Inspection results from warehouse]
  Inspect --> Decision{Restockable?}
  Decision -- Yes --> Restock[Adjust stock ledger]
  Restock --> Publish[Inventory.Returns.Restocked]
  Publish --> UpdateAnalytics[Analytics updates restock metrics]
  Decision -- No --> Scrap[Notify disposal workflow]
```

詳細手順:

1. Support サービスが予約参照付きで `Return.RMA.Created` を発行します。
2. Inventory は数量をホールドし、二重計上を防ぎます。
3. 倉庫の検品結果が管理 API 経由で反映されます。
4. 再入庫可能なら台帳調整とイベント発行、不可の場合は `Inventory.Stock.Adjusted` で廃棄を記録します。

### 9.4 倉庫障害復旧シナリオ

```mermaid
flowchart TD
  Detect[Monitor detects warehouse outage] --> Flag[Set warehouse status = DEGRADED]
  Flag --> Notify[Emit Inventory.Warehouse.CapacityDegraded event]
  Notify --> Allocation[Allocation service rebalances to alternate warehouses]
  Allocation --> Safety[Safety stock recalculation]
  Safety --> ManualOps[Ops console prompts for manual confirmation]
  ManualOps --> Restore{Warehouse restored?}
  Restore -- Yes --> Normalize[Clear degraded flag, resume normal routing]
  Restore -- No --> Replenish[Trigger emergency replenishment & cross-dock]
  Replenish --> Normalize
```

詳細手順:

1. キャリアテレメトリや WMS Webhook で倉庫停止が検知されると `SEV2` アラートが発火します。
2. 管理コマンドで対象倉庫を `DEGRADED` に設定し、割当ウェイトを 0 にして `Inventory.Warehouse.CapacityDegraded` を発行します。
3. 割当ドメインサービスが更新済み優先テーブルを参照し、安全在庫を尊重しながら他倉庫へ再割当します。
4. リコンサイルジョブは影響倉庫の新規予約を停止しつつ、既存予約の期限切れ処理を継続します。
5. 倉庫復旧後にフラグ解除、`rebuildProjection` 実行、`inventory.reservation.latency.p95` を 15 分監視してインシデントをクローズします。

リスク対策と残余リスク:

- **対策**: `SAFE_INV_DISABLE_WAREHOUSE` フラグで手動切替を制御し、監査ログにアクターハッシュと理由を記録。冪等管理 API で状態揺れを防止。
- **残余リスク**: 代替倉庫にバンドル構成品が不足する場合がある。四半期ごとの交差ドック計画レビューで軽減。

### 9.5 フラッシュセール時のサージ対策

```mermaid
flowchart TD
  Promo[Promotion Flag Enabled] --> Warmup[Warm cache & prefetch projections]
  Warmup --> Throttle[Dynamic rate limit + queue depth checks]
  Throttle --> Reserve[Reservation API]
  Reserve --> Autoscale[Autoscale workers & dispatcher]
  Autoscale --> Observe[Observe metrics inventory.reservation.latency.p95]
  Observe --> Adjust{Latency within SLO?}
  Adjust -- No --> Backpressure[Return 429 with retry hints]
  Adjust -- Yes --> Continue[Maintain throughput]
```

プレイブック要素:

1. `FEAT_INV_PRIORITY_RULES` や `SAFE_INV_BACKPRESSURE` が有効になると、上位 SKU の投影をプリフェッチして初動のキャッシュミスを回避します。
2. Redis Lua スクリプトでアカウント別予約並行数と動的 TTL（15 分→5 分など）を制御し、在庫の循環速度を高めます。
3. REST レイヤーは 429 レスポンスに `Retry-After` ヘッダーを付与し、消費サービスに 100ms→300ms→700ms の bounded リトライポリシーを通知します。
4. アウトボックスディスパッチャは `inventory.outbox.backlog` を指標に HPA でスケールし、5k msg/分超でも遅延なく発行します。
5. セール後は `stock_item.available_qty` の変化を分析投影と比較し、1% 超の乖離があれば `reconcileReservation` ランブックを実行します。

### 9.6 まとめ

在庫管理サービスは、REST とイベントドリブン統合を通じて Sales／Delivery／Support／Catalog／Analytics と連携し、正確な在庫状態を維持します。
予約サーガ、安全在庫分析、返品再入庫ワークフローにより、顧客可用性の精度と運用チームの制御性を両立します。

## 10. 併行制御と競合対処

### 10.1 同時リクエスト制御設計

在庫コマンドはトランザクション内で SKU・倉庫単位の在庫行を `SELECT ... FOR UPDATE SKIP LOCKED` でロックし、デッドロックを回避します。
Redis に保存する冪等キーで重複予約リクエストがオリジナル結果を再利用できるようにします。
バーチャルスレッドにより、予約期限スイープで高い並行性を保ちつつスレッド枯渇を防ぎます。
楽観ロックが競合を検知した場合、アプリケーションサービスでリトライループ（指数バックオフ＋ジッター）を実施します。

#### 10.1.1 責務分離原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Inventory Management | 在庫台帳整合性、予約ライフサイクル | 悲観ロック＋楽観ロック |
| Sales Management | 注文オーケストレーション、サーガ調整 | 予約 ID を利用し、409 衝突時にリトライ |
| Delivery サービス | 配送ステータス、再入庫トリガー | イベントを消費し配送確定を提供 |
| Support サービス | 返品承認 | イベントを発行し数量調整は在庫に委譲 |

#### 10.1.2 実装アプローチ

予約数量は影響する `stock_item` 行をまとめてロックし、部分コミットを防ぎます。
`OptimisticLockingFailureException` を捕捉した場合、指数バックオフとジッターで再試行します。
Redis Lua スクリプトでキャッシュ更新をアトミックに実行し、レースコンディションを防止します。

```mermaid
flowchart TD
  Request[Incoming Command] --> Lock[Lock stock rows]
  Lock --> Update[Apply ledger updates]
  Update --> Commit{Commit success?}
  Commit -- Yes --> CacheSync[Update Redis]
  CacheSync --> Publish[Append Outbox Event]
  Commit -- No (Conflict) --> Retry[Apply retry with backoff]
  Retry --> Lock
```

#### 10.1.3 DB レベル制御

バンドル可用性計算でスラッシングを防ぐため PostgreSQL アドバイザリロックを利用します。
テーブルにはバージョン列と `updated_at` を持たせ、トリガで監査履歴を捕捉します。

##### テーブル拡張

JSONB 列で季節フラグなどの追加属性を保持し、部分インデックスでクエリ性能を確保します。
利用可能数量（`on_hand_qty - reserved_qty`）は生成列として定義し、クエリを単純化します。

```sql
ALTER TABLE stock_item
  ADD COLUMN available_qty GENERATED ALWAYS AS (on_hand_qty - reserved_qty) STORED,
  ADD COLUMN metadata JSONB DEFAULT '{}'::jsonb,
  ADD COLUMN updated_by_hash CHAR(64) NOT NULL;
```

##### 原子的更新クエリパターン

負の可用性が発生しないよう条件付き更新を行います。

```sql
UPDATE stock_item
   SET reserved_qty = reserved_qty + :reserveQty,
       available_qty = on_hand_qty - (reserved_qty + :reserveQty),
       updated_at = NOW(),
       version = version + 1
 WHERE id = :stockItemId
   AND (on_hand_qty - reserved_qty) >= :reserveQty;
```

## 11. 可観測性・テレメトリ・アラート

### 11.1 ログとトレーシング

- **構造化 JSON ログ**: `ts`、`level`、`service="inventory"`、`traceId``spanId``reservationId``sku``warehouseId``userHash``msg`。俳優 ID やオペレーター入力コメントは塩付きハッシュで PII 漏洩を防ぎます。
- **トレーシング**: OpenTelemetry が REST／Service Bus を跨いで `traceparent`／`tracestate` を伝播。予約・割当フローは 100% サンプリング、バックグラウンドジョブは 25%（`SAFE_INV_BACKPRESSURE` 有効時は強制サンプル）。
- **保持期間**: Azure Monitor に 30 日保存し、週次でコールドストレージへ 12 か月分エクスポートしポストモーテム／コンプライアンスに備えます。

### 11.2 メトリクスとダッシュボード

| メトリクス | 種別 | 目的 | SLO／アラート閾値 |
| --- | --- | --- | --- |
| `inventory.reservation.latency.p95` | ヒストグラム | チェックアウト健全性 | SLO 350ms、5 分間 750ms 超でアラート |
| `inventory.reservation.ttl.expired.count` | カウンタ | 予約リーク検知 | 毎分 200 超でアラート |
| `inventory.stock.adjustment.delta` | ゲージ | 倉庫リコンサイル | 安全在庫の 3% 超変化で警告 |
| `inventory.outbox.backlog` | ゲージ | アウトボックス健康度 | 500 件超でアラート |
| `inventory.cache.hit_ratio` | ゲージ | Redis 投影効率 | 10 分間 0.80 未満でアラート |

Grafana ダッシュボードは倉庫キャパシティ、安全在庫消化、フィーチャーフラグ状態と重ね合わせ、Runbook や Service Bus DLQ Explorer へのリンクを提供します。

### 11.3 アラートとカオス検証

- Azure Monitor は重大アラートを PagerDuty へ連携し、`SEV1`（過剰販売リスク）は当番 SRE、`SEV2`（倉庫障害）は運用・配送チームへ通知します。
- 各アラートにはトレースサンプル、直近デプロイ SHA、推奨ランブック（`replayOutbox`、`rebuildProjection`、`adjustForDiscrepancy`）を含めます。
- 月次カオス実験（Service Bus 遅延、Redis エビクション）で 2 分以内にアラートが発火し、補償オートメーション（バックプレッシャー、サーキットブレーカー）が想定通り動作することを検証します。

## 12. セキュリティとコンプライアンス

### 12.1 認証・認可

- REST API は Azure Entra ID JWT のスコープ `inventory.reserve`、`inventory.admin`、`inventory.read` を検証し、Spring Security のメソッドレベルアノテーションで最小特権を適用します。
- Service Bus コンシューマはエンベロープ署名（`X-Event-Signature`、`X-Event-Key-Id`）と相関メタデータを検証し、未知のキー ID は WARN ログ＋DLQ エスカレーションします。
- 管理操作（在庫調整、倉庫無効化）は `FEAT_INV_DUAL_APPROVAL` フラグで二重承認を要求し、承認は監査台帳に記録します。

### 12.2 データ保護とプライバシー

- PostgreSQL は TDE、管理者専用テーブルの行レベルセキュリティ、オペレータ備考欄のカラムマスキングを使用します。
- Redis ネームスペースには派生数量とハッシュ化識別子（`inventory:sku:{sku}`）のみ保存し、生の顧客データは保持しません。キーは設定 TTL で自動失効します。
- 秘密情報と証明書は Managed Identity 経由で Azure Key Vault から取得し、Spring Cloud Azure のシークレットリフレッシュで 90 日毎ローテーションしてもダウンタイムを生じさせません。

### 12.3 監査性と規制遵守

- すべてのコマンド側変更で `inventory_audit` に `actor_hash`、`action`、`before_hash`、`after_hash`、`trace_id`、`occurred_at` を記録し、SOC2 Type II 証跡を確保します。
- スキーママイグレーションは前方互換のみで、補償手順をドキュメント化した Liquibase チェンジログにチケット参照とレビュー署名を添付します。
- 四半期ごとに Entra ID グループとサービス RBAC を照合し、ドリフト修正を Identity サービス経由で自動化します。

## 13. テストと品質保証

### 13.1 テストカバレッジ方針

- **ユニットテスト**: 複数倉庫割当、バンドル分解、TTL 計算などの割当ヒューリスティクスを JUnit 5／AssertJ で検証。
- **コンポーネントテスト**: `@WebMvcTest` で Problem+JSON エラー、冪等キー再利用、サージ時レート制限ヘッダーを確認。
- **契約テスト**: Pact と Spring Cloud Contract で REST／イベントペイロードがコンシューマ期待に準拠しているか CI で検証。
- **統合テスト**: Testcontainers で PostgreSQL／Redis／Azure Service Bus エミュレータを起動し、予約スイープ、DLQ リプレイ、バンドル不足をシナリオ検証。
- **性能・カオステスト**: k6 で 1.5 倍ピークの予約スループットを測定し、Toxiproxy で Redis レイテンシ注入してサーキットブレーカー挙動を確認。

### 13.2 CI/CD 品質ゲート

- パイプラインで SpotBugs、OWASP Dependency Check、Checkstyle、Pitest を実行し、失敗時はデプロイをブロック。
- `mvn -q dependency:tree` と BOM ドリフトチェックで未管理バージョンの混入を防止。
- ステージングで合成カナリアがエンドツーエンド予約フローを実行し、エラー率 <1% かつ `inventory.reservation.latency.p95` SLO 遵守を確認してから本番昇格。

### 13.3 リリース準備チェックリスト

1. `FEAT_INV_PRIORITY_RULES`、`SAFE_INV_BACKPRESSURE`、`SAFE_INV_DISABLE_WAREHOUSE` などのフラグが意図した対象に適用され、ダッシュボードが掲示されていることを確認します。
2. ロールアウト前に Service Bus DLQ が空であること、アウトボックスバックログが 100 未満であることを確認し、未解決なら解消します。
3. 予約作成／確定／解放と在庫調整のスモークテストを実施し、結果と更新された Runbook のリンクをリリースチケットに添付します。
