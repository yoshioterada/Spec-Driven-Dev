# Delivery サービス 詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

Delivery サービスはパーセル配送、店舗受け取り、スキーチューン持ち込み、サードパーティ物流パートナーまで全販売チャネルの出荷実行をオーケストレーションする。Sales Management から受け取るフルフィルメント意図を配送可能な出荷に変換し、キャリアラベルを発行し、倉庫のウェーブピッキングを調整し、配送完了証明に至るまでマイルストーンを追跡する。サービスは正規の出荷台帳を維持し、顧客向けステータスの運用投影をキャッシュし、Notification・Analytics・Support ドメインを同期させるテレメトリイベントを発行する。価格設定、在庫所有、支払い回収は各境界づけられたコンテキストに委譲され、Delivery は繁忙期の需要急増や悪天候下でも信頼性ある実行に注力する。

### 1.2 アーキテクチャ原則

- トランザクション・アウトボックス付きサービス単位のデータベース分離を徹底し、出荷更新とイベント発行をアトミックに成功させる。
- 出荷状態を更新するコマンドハンドラとリアルタイム追跡ウィジェットを駆動するリードモデルを分離し CQRS を適用する。
- Sales Management とのサガ連携を組み込み、部分出荷・バックオーダー・代替品をデッドロックなく調整する。
- リトライ＋ジッター、サーキットブレーカ、バルクヘッド付きの強靭なアダプタでキャリアおよび倉庫 API を統合する。
- スコープ付き Entra ID トークン、ハッシュ化顧客識別子、Key Vault 管理のキャリア資格情報によりセキュリティ体制を強化する。
- フィーチャーフラグ（`FEAT_FULFILL_LOCKER`, `SAFE_FULFILL_ALT_CARRIER`）の背後で実験的なルーティングやロッカー施策を統制し、テレメトリでガードレールを設ける。

### 1.3 技術スタック

| 技術分類 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 & ランタイム | Java 21 (LTS) | キャリア I/O 向けバーチャルスレッドを活用した出荷オーケストレーション |
| フレームワーク | Spring Boot 3.5.6 | REST エンドポイント、Resilience4j ポリシー、アクチュエータ |
| 永続化 | PostgreSQL 16 (delivery スキーマ) | 出荷アグリゲート、梱包アイテム、受け取り枠、アウトボックス |
| キャッシュ | Redis 7.2 | 出荷投影キャッシュ、冪等性キー、レート制御 |
| メッセージング | Azure Service Bus Premium | オーダー／在庫イベントの消費と `Fulfillment.*` テレメトリの発行 |
| ワークフロー | Spring Statemachine + Temporal 互換オーケストレータ | 複数出荷サガとリトライの調整 |
| 外部連携 | キャリア API、Azure Maps、倉庫 WMS | ラベル発行、ルーティング、ドックスケジューリング |
| 可観測性 | OpenTelemetry, Micrometer, Azure Monitor, Grafana | レイテンシ、キャリアエラー、トレース相関 |
| フィーチャーフラグ & シークレット | Azure App Configuration, Azure Key Vault | プログラム切替、キャリア API キー、Webhook シークレット |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | ビルド、依存性スキャン、段階的デリバリ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

Sales と Inventory からのインバウンドイベントが出荷コマンドハンドラをトリガし、同一トランザクション境界内でアグリゲートを永続化しアウトボックス行をキューする。Redis 投影はストアフロントへ低レイテンシなステータスフィードを提供し、強靭なアダプタがキャリア／ロッカー／倉庫 API にアクセスする。自律ディスパッチャが Azure Service Bus に `Fulfillment.*` イベントを発行し、下流サービスの整合性を保つ。サガコーディネータが部分出荷と受け取り準備を整合させ、Resilience4j ポリシーがパートナー障害から中核を防御する。

```mermaid
graph TD
  subgraph Inbound Topics
    OrderTopic[Azure Service Bus<br/>Order topic] -->|Order.Shipment.Requested| CmdHandler
    InventoryTopic[Azure Service Bus<br/>Inventory topic] -->|Inventory.Allocation.Confirmed| CmdHandler
    PaymentTopic[Azure Service Bus<br/>Payment topic] -->|Payment.Payment.Captured| CmdHandler
  end
  CmdHandler -->|Persist shipment & outbox| PG[(PostgreSQL delivery)]
  PG --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Fulfillment.* events| FulfillmentTopic[Azure Service Bus<br/>Fulfillment topic]
  CmdHandler --> Cache[Redis Shipment Cache]
  CmdHandler --> Routing[Routing Domain Service]
  Routing --> CarrierAdaptor[Carrier API Adapter]
  Routing --> LockerAdaptor[Locker/Store Pickup API]
  FulfillmentTopic --> Analytics[Analytics / Notification / Support]
```

### 2.2 データ所有権と分離設計

| サービス | データ所有権 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| Delivery Service | 出荷／梱包／ルーティング／受け取り台帳 | キャリア予約、マイルストーン追跡、受け取りスケジュール | `shipment`, `package_item`, `carrier_booking`, `pickup_window`, `shipment_event`, `outbox_message` |
| Sales Management Service | 注文アグリゲート | 元注文、品目割当、顧客のフルフィルメント希望 | `order`, `order_shipment_plan` |
| Inventory Management Service | 在庫台帳 | アロケーション確定、バックオーダー信号、倉庫在庫 | `inventory_item`, `stock_reservation` |
| Notification Service | 顧客メッセージ状態 | 出荷イベントに紐づくメール／SMS／Webhook ライフサイクル | `message_send`, `channel_status` |
| Support Service | ケース & SLA トラッキング | 配送例外と再出荷のエスカレーション | `support_case`, `sla_timer` |

### 2.3 イベント設計

#### 2.3.1 受信イベント（インカミング）

| イベント名 | ソース | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Order.Shipment.Requested` | Sales Management | オーダー ULID、ライン構成、フルフィルメントチャネル、約束日時、住所ハッシュ | 出荷アグリゲート作成、梱包割当、ルーティングサガ開始 |
| `Inventory.Allocation.Confirmed` | Inventory Management | 予約 ID、倉庫 ID、ピックウェーブ枠、在庫ステータス | ピッキングタスク解放、出荷準備マイルストーン更新 |
| `Payment.Payment.Captured` | Payment Cart | 支払いインテント ID、回収ステータス、不正フラグ | 出荷解放の可否更新、必要なら不正審査保留付与 |
| `Order.Shipment.Cancelled` | Sales Management | 出荷参照、キャンセル理由、再入庫指示 | 出荷をキャンセル状態へ遷移、逆物流ワークフロー起動 |
| `Notification.Message.DeadLettered` | Notification Service | メッセージ ID、チャネル、失敗詳細 | 再送信フラグを立て、アラートカウンタを増加 |
| `Support.Case.Escalated` | Support Service | ケース ID、出荷 ID、エスカレーション理由 | 例外ホールド適用、運用ダッシュボードに通知 |

#### 2.3.2 発行イベント（アウトゴーイング）

| イベント名 | 宛先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Fulfillment.Shipment.Created` | Sales, Inventory, Notification | 出荷 ULID、キャリア選定、受け取り枠、初期ステータス | 出荷永続化直後 |
| `Fulfillment.Shipment.LabelGenerated` | Warehouse WMS, Notification, Analytics | ラベル ID、追跡番号、SLA カウント開始 | ラベル発行確定後 |
| `Fulfillment.Shipment.Picked` | Sales, Inventory, Analytics | 出荷 ULID、ピックウェーブ、ピッカー ID ハッシュ、アイテム数 | 倉庫ピック確定時 |
| `Fulfillment.Shipment.InTransit` | Notification, Support, Analytics | 追跡マイルストーン、ETA、キャリアステータスコード | キャリアハンドオフ確認時 |
| `Fulfillment.Shipment.Delivered` | Sales, Point, Notification | 配送完了時刻、署名ハッシュ、配送品質スコア | 配送証明検証後 |
| `Fulfillment.Shipment.ExceptionRaised` | Support, Notification, Analytics | 例外種別、是正期限、補償ヒント | 遅延／破損／失敗報告時 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

サービスはヘキサゴナル構成を採用し、REST コントローラとイベントリスナが入力をアプリケーションコマンドに変換し、アプリケーションサービスがドメインサービスを調整する。ドメインサービスはルーティング、受け取り、マイルストーン遷移を施行し、永続化アダプタが PostgreSQL・Redis・アウトボックスアクセスを抽象化する。統合アダプタはキャリア／ロッカー／倉庫 API を隔離し、可観測性・セキュリティ・フィーチャーフラグは共有スタータで横断的に適用される。

```mermaid
graph TD
  Ingress[REST Controllers<br/>Event Listeners] --> AppServices[Application Services]
  AppServices --> Domain[Domain Services & Aggregates]
  Domain -->|Ports| PersistenceAdapters[PostgreSQL / Redis Ports]
  Domain --> IntegrationAdapters[Carrier & Locker API Ports]
  PersistenceAdapters --> Datastores[(PostgreSQL / Redis)]
  IntegrationAdapters --> External[Carrier APIs / WMS / Maps]
  AppServices --> OutboxPublisher[Outbox Publisher]
  OutboxPublisher --> ServiceBus[Azure Service Bus]
  Platform[Security, Telemetry, Feature Flags] -.-> Ingress
  Platform -.-> AppServices
  Platform -.-> Domain
```

### 3.2 コンポーネント間連携

コマンドコントローラは Entra ID スコープと冪等性ヘッダを検証してから出荷アプリケーションサービスへ委譲する。ドメインサービスはルーティング戦略を計算し、キャリアラベル予約を要求し、Azure Maps の移動時間を用いて受け取り枠をスケジュールする。結果はリポジトリを介して永続化され、Redis 投影を更新し、アウトボックスメッセージをキューする。イベントリスナはキャリア Webhook を内部イベントに反映し、マイルストーン更新と Notification のファンアウトをトリガする。バーチャルスレッドで高スループットのラベル生成を実現しつつ、各キャリアアダプタを専用バルクヘッドに隔離する。

```mermaid
graph TD
  Client -->|POST /shipments| ShipmentController
  ShipmentController --> Validator[Request Validator]
  Validator --> ShipmentAppSvc[ShipmentApplicationService]
  ShipmentAppSvc --> RoutingSvc[RoutingDomainService]
  RoutingSvc --> CarrierPort[CarrierBookingPort]
  CarrierPort --> CarrierAPI[Carrier API]
  ShipmentAppSvc --> Repo[ShipmentRepository]
  Repo --> Postgres[(PostgreSQL delivery)]
  ShipmentAppSvc --> CacheUpdater[ProjectionUpdater]
  CacheUpdater --> Redis
  Repo --> OutboxTbl[Outbox Table]
  OutboxTbl --> Dispatcher
  Dispatcher -->|Fulfillment.*| ServiceBus
  ServiceBus --> NotificationSvc
  CarrierWebhook --> EventListener
  EventListener --> ShipmentAppSvc
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

出荷エンティティはフルフィルメント状態、キャリア情報、受け取りコミットメントを保持する。`Shipment` は梱包アイテムを集約し、ステータス遷移と SLA カウンタを管理する。`PackageItem` は SKU・数量・ハンドリング要件を記録する。`CarrierBooking` はラベルメタデータ、コスト、ハンドオフ時刻を保持する。`PickupWindow` は店舗／ロッカーの受け取り枠とキャパシティをモデル化する。エンティティは無効遷移や過剰予約を防ぎつつマイルストーンを進めるメソッドを提供する。

```mermaid
classDiagram
  class Shipment {
    +ULID id
    +ULID orderId
    +ShipmentStatus status
    +FulfillmentChannel channel
    +Instant promisedDelivery
    +List<PackageItem> packages
    +CarrierBooking booking
    +PickupWindow pickup
    +advanceStatus(target, occurredAt)
    +applyException(type, detail)
    +assignPickup(window)
  }
  class PackageItem {
    +ULID id
    +String sku
    +int quantity
    +String handlingNotes
  }
  class CarrierBooking {
    +ULID id
    +String carrierCode
    +String trackingNumber
    +BigDecimal cost
    +Instant labelIssuedAt
    +Instant handoffAt
  }
  class PickupWindow {
    +ULID id
    +String locationId
    +Instant start
    +Instant end
    +int capacity
    +reserveSlot()
  }
  Shipment "1" o-- "*" PackageItem : contains
  Shipment "1" --> "1" CarrierBooking : optional
  Shipment "1" --> "0..1" PickupWindow : optional
```

#### 4.1.2 サービスクラス

サービスクラスはオーケストレーションロジックを施行する。`ShipmentApplicationService` はコマンド処理、ドメイン検証、キャッシュ更新、アウトボックス投入を調整する。`RoutingDomainService` は倉庫・キャリア・受け取り候補をヒューリスティック、天候データ、フィーチャーフラグに基づいて評価する。`CarrierBookingService` はリトライとサーキットブレーカ付きでキャリア API を抽象化する。`MilestoneProjectionService` は Redis にリードモデルを投影する。

```mermaid
classDiagram
  class ShipmentApplicationService {
    +createShipment(command)
    +generateLabel(shipmentId)
    +markInTransit(trackingEvent)
    +completeDelivery(proof)
  }
  class RoutingDomainService {
    +selectCarrier(options)
    +computePromisedDate(input)
    +choosePickupSlot(preference)
  }
  class CarrierBookingService {
    +bookLabel(shipment)
    +cancelBooking(bookingId)
    +track(trackingNumber)
  }
  class MilestoneProjectionService {
    +refreshProjection(shipment)
    +cachePickupAvailability(locationId)
  }
  ShipmentApplicationService --> RoutingDomainService
  ShipmentApplicationService --> CarrierBookingService
  ShipmentApplicationService --> MilestoneProjectionService
```

### 4.2 シーケンス図

出荷オーケストレーションは複数サービスとキャリアに連携する。1 つ目は支払い回収後の標準パーセル出荷、2 つ目はロッカー統合を伴う店舗受け取り準備を示す。

#### 4.2.1 パーセル出荷フルフィルメントシーケンス

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery as Delivery Service
  participant Carrier
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested
  Delivery->>Delivery: Persist shipment & outbox
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Delivery->>Carrier: Create label (REST)
  Carrier-->>Delivery: Label confirmed + tracking
  Delivery->>Delivery: Update ledger & enqueue label event
  Delivery-->>Notification: Fulfillment.Shipment.LabelGenerated
  Carrier-->>Delivery: Tracking webhook (In transit)
  Delivery-->>Notification: Fulfillment.Shipment.InTransit
  Carrier-->>Delivery: Delivery confirmation webhook
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Delivery-->>Notification: Fulfillment.Shipment.Delivered
```

#### 4.2.2 店舗受け取り準備シーケンス

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery as Delivery Service
  participant Locker as Locker API
  participant Inventory
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested (Pickup)
  Delivery->>Inventory: Confirm allocation slot
  Inventory-->>Delivery: Inventory.Allocation.Confirmed
  Delivery->>Locker: Reserve pickup locker slot
  Locker-->>Delivery: Slot reserved
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Delivery-->>Notification: Fulfillment.Shipment.Picked (Ready for pickup)
  Customer->>Delivery: Check-in (QR scan)
  Delivery->>Locker: Release locker
  Locker-->>Delivery: Open confirmation
  Delivery-->>Notification: Fulfillment.Shipment.Delivered (Pickup complete)
```

## 5. ER 図設計

リレーショナルモデルは出荷アグリゲート、梱包構成、キャリア予約、受け取りコミットメント、イベント履歴を分離保持する。外部キーで参照整合性を保ち、楽観ロックフィールドで同時更新を支援する。アウトボックスと投影テーブルを併存させることで、境界を跨がずに CQRS を実現する。監査列はコンプライアンス審査での追跡性を確保する。

### 5.1 データベース設計

```mermaid
erDiagram
  SHIPMENT ||--o{ PACKAGE_ITEM : contains
  SHIPMENT ||--o| CARRIER_BOOKING : uses
  SHIPMENT ||--o| PICKUP_WINDOW : scheduled
  SHIPMENT ||--o{ SHIPMENT_EVENT : logs
  SHIPMENT {
    ULID id PK
    ULID order_id
    varchar status
    varchar fulfillment_channel
    timestamptz promised_delivery
    timestamptz created_at
    timestamptz updated_at
    int version
    boolean fraud_hold
  }
  PACKAGE_ITEM {
    ULID id PK
    ULID shipment_id FK
    varchar sku
    int quantity
    varchar handling_notes
  }
  CARRIER_BOOKING {
    ULID id PK
    ULID shipment_id FK
    varchar carrier_code
    varchar tracking_number
    numeric cost
    timestamptz label_issued_at
    timestamptz handoff_at
  }
  PICKUP_WINDOW {
    ULID id PK
    ULID shipment_id FK
    varchar location_id
    timestamptz start_at
    timestamptz end_at
    int reserved_slots
  }
  SHIPMENT_EVENT {
    ULID id PK
    ULID shipment_id FK
    varchar event_type
    jsonb payload
    timestamptz occurred_at
  }
  OUTBOX_MESSAGE {
    ULID id PK
    varchar event_type
    jsonb payload
    timestamptz occurred_at
    timestamptz locked_at
    varchar status
  }
```

### 5.2 データベース制約・インデックス設計

| テーブル | 制約／インデックス | 目的 |
| --- | --- | --- |
| `shipment` | `UNIQUE (order_id, fulfillment_channel, created_at::date)` | チャネル／日単位での重複出荷作成禁止 |
| `shipment` | `INDEX (status, promised_delivery)` | SLA 監視やダッシュボードフィルタの高速化 |
| `package_item` | `FK (shipment_id) REFERENCES shipment(id) ON DELETE CASCADE` | 出荷キャンセル時の参照整合性維持 |
| `carrier_booking` | `UNIQUE (tracking_number)` | 追跡番号の一意性確保 |
| `pickup_window` | `CHECK (reserved_slots <= 50)` | ロッカー容量制約を強制 |
| `shipment_event` | `INDEX (shipment_id, occurred_at DESC)` | タイムライン照会の最適化 |
| `outbox_message` | `INDEX (status, occurred_at)` | ディスパッチャの効率的ポーリング |

## 6. RESTful API エンドポイント設計

### 6.1 Shipment Command API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/shipments` | オーダー要求から出荷を作成（`Idempotency-Key` で冪等） | ボディ: orderId, packages[], fulfillmentChannel, promisedDelivery, pickupPreference, metadata | `201 Created`（出荷リソースと追跡スタブ） |
| POST | `/api/v1/shipments/{shipmentId}/labels` | レートショッピング後にキャリアラベル生成／更新 | パス: shipmentId; ボディ: carrierPreference, insurance, signatureOption | `202 Accepted`（ラベル状態、即時なら追跡番号） |
| PATCH | `/api/v1/shipments/{shipmentId}` | 出荷ステータス（ホールド／リリース）更新や約束日時調整 | パス: shipmentId; ボディ: status, promisedDelivery, reasonCode, actorHash | `200 OK`（更新後スナップショット） |
| POST | `/api/v1/shipments/{shipmentId}/exceptions` | 例外登録と是正ワークフロー起動 | パス: shipmentId; ボディ: exceptionType, detail, remediationDeadline | `202 Accepted`（例外チケット ID） |

### 6.2 Shipment Query API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/shipments/{shipmentId}` | 最新マイルストーン付き出荷詳細取得 | パス: shipmentId | `200 OK`（出荷アグリゲート、梱包行、マイルストーン） |
| GET | `/api/v1/shipments` | ステータス／約束期間／倉庫で出荷検索 | クエリ: status, warehouseId, channel, cursor, limit≤100 | `200 OK`（投影サマリのページング応答） |
| GET | `/api/v1/shipments/{shipmentId}/events` | 監査用の出荷イベント一覧 | パス: shipmentId; クエリ: cursor, limit≤200 | `200 OK`（イベントタイムライン） |
| GET | `/api/v1/pickup-locations/{locationId}/availability` | BFF 向け受け取り枠キャパシティ提供 | パス: locationId; クエリ: date | `200 OK`（枠の投影データ） |

### 6.3 Pickup Coordination API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/pickups/{shipmentId}/check-in` | 顧客来店登録とピックアップトークン検証 | パス: shipmentId; ボディ: pickupCode, deviceInfo | `200 OK`（ロッカー指示・解錠状態） |
| POST | `/api/v1/pickups/{shipmentId}/complete` | 証憑付きで受け取り完了登録 | パス: shipmentId; ボディ: proofType, evidenceUrl, attendantIdHash | `200 OK`（更新後出荷・配送タイムスタンプ） |
| POST | `/api/v1/pickups/{shipmentId}/reschedule` | SLA 制約内で受け取り枠再調整 | パス: shipmentId; ボディ: desiredWindow, justification | `202 Accepted`（新枠または待機トークン） |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 ShipmentCommandController

認証済みコマンドリクエストを処理し、冪等性キーを検証し、DTO をアプリケーションコマンドへマッピングする。スコープ付き RBAC（`staff`, `support`）を適用し、problem+json エラーを強制する。アプリケーションサービスへ委譲し、ログに相関 ID とトレース ID を付与する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createShipment` | オーダー要求から出荷を作成 | `CreateShipmentRequest`, `Idempotency-Key`, `Principal` | `ResponseEntity<ShipmentResponse>` | ペイロード検証、サービス委譲、DTO 変換 |
| `generateLabel` | キャリアラベル予約を開始 | `shipmentId`, `LabelRequest` | `ResponseEntity<LabelResponse>` | 状態チェック、サービス呼び出し、非同期状態ハンドリング |
| `updateShipment` | ホールド／リリースや約束日時調整 | `shipmentId`, `UpdateShipmentRequest` | `ResponseEntity<ShipmentResponse>` | ステータス遷移妥当性、監査ログ記録 |
| `raiseException` | 出荷例外を登録し下流へ通知 | `shipmentId`, `ExceptionRequest` | `ResponseEntity<ExceptionResponse>` | 例外永続化、アウトボックス投入、通知トリガ |

#### 7.1.2 ShipmentQueryController

ストアフロントと運用コンソール向けに読み取り最適化投影を提供する。Redis キャッシュを活用し、失効時は PostgreSQL へフォールバック、ハッシュ化識別子付きで一貫したページングトークンを返す。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `getShipment` | 出荷詳細を取得 | `shipmentId`, `Principal` | `ResponseEntity<ShipmentResponse>` | キャッシュ読取、古い場合は更新、機微情報のマスク |
| `listShipments` | フィルタ検索 | `SearchCriteria`, `Pageable` | `ResponseEntity<Page<ShipmentSummary>>` | クエリ仕様構築、limit≤100 を施行、traceId 付与 |
| `getShipmentEvents` | イベントタイムライン取得 | `shipmentId`, `Pageable` | `ResponseEntity<Page<ShipmentEventDto>>` | 発生日時降順でイベントをストリーム |
| `getPickupAvailability` | 受け取り枠情報提供 | `locationId`, `LocalDate` | `ResponseEntity<PickupAvailabilityResponse>` | 投影読取、必要時ロッカーアダプタで更新 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 ShipmentApplicationService

出荷ライフサイクルコマンドを調整し、トランザクション整合性とサガ参加を保証する。リポジトリ操作、投影更新、アウトボックス書き込み、ドメインイベント記録を管理し、キャリアアダプタ周りでレジリエンス制御を適用する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `handleCreateShipment` | 出荷作成とラベルワークフロー開始 | `CreateShipmentCommand` | `Shipment` | アグリゲート永続化、ルーティングスケジュール、アウトボックス投入 |
| `handleGenerateLabel` | キャリアラベル予約と更新 | `GenerateLabelCommand` | `CarrierBooking` | キャリアアダプタ呼び出し、台帳更新、ラベルイベント発行 |
| `handleTrackingUpdate` | キャリアマイルストーン更新 | `TrackingUpdateCommand` | `Shipment` | ステータス更新、出荷イベント追加、投影更新 |
| `handleDeliveryProof` | 証憑付き配送完了処理 | `DeliveryProofCommand` | `Shipment` | POD 永続化、ロイヤルティ加算イベント発行 |

#### 7.2.2 PickupApplicationService

店舗／ロッカー受け取りフローを管理し、キャパシティ制限、顧客トークン検証、通知連携を施行する。Azure Maps の移動時間を利用し SLA 内の枠調整を行う。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `reservePickupWindow` | 受け取り枠を予約 | `ReservePickupCommand` | `PickupWindow` | キャパシティ検証、テーブル更新、準備完了イベント発行 |
| `completePickup` | 受け取り完了を登録 | `CompletePickupCommand` | `Shipment` | 証憑検証、ステータス更新、Sales 通知 |
| `reschedulePickup` | 受け取り枠を再調整 | `ReschedulePickupCommand` | `PickupWindow` | ポリシー適用、通知キュー、投影更新 |

### 7.3 ドメインサービスクラス

#### 7.3.1 RoutingDomainService

ヒューリスティック、天候、フィーチャーフラグを組み合わせて最適なキャリア・倉庫・受け取りオプションを計算する。SLO を満たすスコアリングと、キャリア劣化時のフォールバック戦略を提供する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `scoreCarriers` | SLA・コスト・信頼性でキャリア評価 | `RoutingContext` | `CarrierOption` | 重み付き指標とフィーチャーフラグを使用 |
| `determinePromisedDate` | 配送 ETA を計算 | `RoutingContext` | `Instant` | キャリア SLA、ピック枠、天候データを加味 |
| `chooseFulfillmentChannel` | 宅配と受け取りを選択 | `RoutingContext` | `FulfillmentChannel` | 顧客希望、キャパシティ、フィーチャーフラグを考慮 |

#### 7.3.2 ExceptionDomainService

例外分類、補償、エスカレーションロジックを集約し、サポートケースや自動再ルーティング要否を判断する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `classifyException` | キャリアコードをドメイン例外に変換 | `CarrierEvent` | `ShipmentException` | ルールテーブルと ML ヒントを使用 |
| `calculateCompensation` | 顧客補償案を算出 | `ShipmentException` | `CompensationPlan` | 注文額と SLA 逸脱度を考慮 |
| `escalateIfNeeded` | サポートエスカレーション判定 | `ShipmentException` | `Optional<SupportCaseCommand>` | ポリシー閾値を適用 |

### 7.4 リポジトリクラス

| クラス | 説明 | メソッド | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `ShipmentRepository` | 出荷アグリゲートを楽観ロック付きで管理 | `save`, `findById`, `findByOrderId`, `search` | `Shipment`, `Optional<Shipment>`, `Page<Shipment>` | Spring Data JPA、ULID、version 列 |
| `CarrierBookingRepository` | キャリア予約メタデータを保存 | `save`, `findByTrackingNumber`, `deleteByShipmentId` | `CarrierBooking`, `Optional<CarrierBooking>` | 追跡番号インデックス |
| `PickupWindowRepository` | 受け取りキャパシティを管理 | `save`, `findActiveByLocation`, `lockCapacity` | `PickupWindow`, `List<PickupWindow>` | `SELECT FOR UPDATE` で過剰予約防止 |
| `ShipmentEventRepository` | タイムラインイベントを永続化 | `save`, `findRecentByShipmentId` | `ShipmentEvent`, `List<ShipmentEvent>` | 発生日時順の追加専用テーブル |

### 7.5 イベント処理クラス

#### 7.5.1 OrderShipmentRequestedConsumer

`Order.Shipment.Requested` を消費し、冪等性を検証し、作成コマンドを発行する。指数バックオフ付きリトライを組み込み、5 回失敗後にデッドレターへ送る。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onMessage` | インバウンドイベント処理 | `OrderShipmentRequestedEvent` | `void` | ペイロード解析、重複チェック、アプリケーションサービス呼び出し |
| `onError` | 消費エラー処理 | `Throwable`, `EventContext` | `void` | ハッシュ化 ID でログ記録、失敗メトリクス更新、再試行スケジュール |

#### 7.5.2 DeliveryEventPublisher

アウトボックスをポーリングし、署名ヘッダ付きで `Fulfillment.*` イベントを発行する。少なくとも 1 回の配信と再生機能を保証する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント発行 |
| --- | --- | --- | --- | --- |
| `publishPending` | メッセージバッチを発行 | `int batchSize` | `int publishedCount` | ロック済行を取得し Service Bus に送信 |
| `markPublished` | アウトボックス状態更新 | `List<ULID> ids` | `void` | 成功マーク、ロック解放、メトリクス更新 |
| `handleFailure` | 発行失敗処理 | `OutboxMessage`, `Throwable` | `void` | 指数バックオフ再キュー、閾値超過でアラート |

## 8. 他マイクロサービスとの連携設計

### 8.1 連携アーキテクチャ

Delivery は Service Bus トピック、REST アダプタ、セキュア Webhook を通じて統合する。Sales は出荷作成を開始し、Inventory がアロケーションを確定し、Payment が回収準備を通知する。Notification と Support はフルフィルメントイベントを消費し、Analytics は KPI 変化を記録する。キャリアとロッカー API はマイクロサービスメッシュ外にあるが、観測ヘッダを共有する。専用の統合シーケンスが各依存先をリトライ・タイムアウト・サーキットブレーカで疎結合に保つ。

```mermaid
sequenceDiagram
  participant Sales
  participant Delivery
  participant Inventory
  participant Payment
  participant Notification
  Sales->>Delivery: Order.Shipment.Requested
  Inventory-->>Delivery: Inventory.Allocation.Confirmed
  Payment-->>Delivery: Payment.Payment.Captured
  Delivery-->>Delivery: Persist, route, enqueue outbox
  Delivery-->>Notification: Fulfillment.Shipment.Created
  Delivery-->>Sales: Fulfillment.Shipment.LabelGenerated
  Delivery-->>Notification: Fulfillment.Shipment.InTransit
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Delivery-->>Support: Fulfillment.Shipment.ExceptionRaised
```

統合原則:

1. 長時間処理を疎結合に保つため、冪等性を持つイベント駆動を優先する。
2. 同期依存は Entra ID トークンと相関ヘッダを伴う認証 REST 呼び出しで保護する。
3. すべての外部キャリア／ロッカーアダプタにサーキットブレーカとフォールバックルーティングポリシーを適用する。
4. 各サービスでトランザクション・アウトボックスを維持し、イベント耐久性と再生能力を保証する。

### 8.2 イベント連携フロー

#### 8.2.1 出荷作成処理時の連携

Sales が出荷作成を要求すると、Delivery は注文状態を検証し、在庫確定とキャリア能力確保を行う。Redis 投影を即座に更新し、ストアフロントの遅延を最小化する。

```mermaid
flowchart TD
  OrderRequest[Order.Shipment.Requested] --> Validate[Validate order & idempotency]
  Validate --> Reserve[Confirm stock & routing]
  Reserve --> Persist[Persist shipment + outbox]
  Persist --> CacheUpdate[Update Redis projection]
  Persist --> Publish[Dispatch Fulfillment.Shipment.Created]
  Publish --> Downstream[Sales / Notification / Analytics]
```

#### 8.2.2 出荷例外処理時の連携

キャリア異常はドメイン例外を発生させ Support と Notification へ伝播し、Sales は注文状態を調整する。補償と再出荷はサガ連携で処理する。

```mermaid
flowchart TD
  CarrierWebhook[Carrier exception webhook] --> Consumer[ExceptionDomainService]
  Consumer --> Classify[Classify & map exception]
  Classify --> PersistException[Append shipment event]
  PersistException --> Compensation[Calculate compensation]
  Compensation --> SupportCmd[Raise Support case]
  PersistException --> PublishException[Emit Fulfillment.Shipment.ExceptionRaised]
  PublishException --> NotificationSvc
  PublishException --> SalesSvc
  SupportCmd --> SupportSvc
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序保証

- アウトボックスディスパッチャは出荷単位で発生日時順を維持してイベント発行する。
- 消費者は ULID の単調性でギャップを検知し、タイムスタンプ逆行時は再生を要求する。
- キャリア Webhook の重複排除は Redis に保存した追跡番号冪等性キーで行う。
- サガオーケストレータは注文単位のステートマシンを保持し、競合遷移を防ぐ。

#### 8.3.2 キャッシュ整合性管理

Redis 投影は出荷マイルストーンをミラーリングする。キャッシュは ULID ベースのバージョンタグを持ち、リスナは新しいイベント到着時に投影を無効化する。ロッカー可用性キャッシュは 5 分で自動失効し、受け取りスケジュール変更時に更新される。

```mermaid
flowchart TD
  Event[Fulfillment event] --> CheckVersion[Compare cache version]
  CheckVersion -->|Newer| Refresh[Refresh projection from PostgreSQL]
  CheckVersion -->|Older| Skip[No action]
  Refresh --> UpdateRedis[Write new projection]
  UpdateRedis --> NotifyBFF[Publish cache version to BFF]
```

| フィールド | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| `shipmentStatus` | ステータス変更イベント毎 | キャッシュ版と ULID タイムスタンプ比較 |
| `promisedDelivery` | 作成・再調整・キャリア遅延時 | 上書き前に ETA ドリフト < SLA 閾値か検証 |
| `pickupCapacity` | ロッカー予約／解放時 | キャパシティ再計算し非負を保証 |

### 8.4 連携エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

Delivery はパートナー一過性障害とシステム的課題を区別する。一過性は指数バックオフ＋ジッターで再試行し、システム的な場合はフィーチャーフラグフォールバックとアラートを起動する。回復不能イベントはデッドレターに送付し、出荷失敗時は補償サガで巻き戻す。

- Resilience4j リトライ（3 回）をキャリアタイムアウトに使用し、100ms→300ms→700ms のジッター付きバックオフを適用。
- 60 秒内失敗率 >10% でサーキットブレーカを開き、代替キャリアまたは手動キューへルーティング。
- 深刻なエラーに `Fulfillment.Shipment.ExceptionRaised` を発行し、Support が迅速に介入できるようにする。
- 監査ログはハッシュ化ユーザー識別子を含め、コンプライアンス要件を満たす。

#### 8.4.2 データ修復／リカバリ機能

運用チームはアウトボックス再生、投影再構築、出荷再調整を実行できる。修復ユーティリティは昇格スコープで動作し、不変監査エントリを生成する。

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutbox(batchId)` | 停滞した Fulfillment イベントを再発行 | セキュア Spring Shell CLI、二重承認必須 |
| `reconcileShipment(shipmentId)` | 出荷状態をキャリアと再同期 | フィーチャーフラグ保護付き管理 API |
| `rebuildProjection(orderId)` | Redis と検索投影を再構築 | Ops コンソールから非同期ジョブ実行 |

```mermaid
flowchart TD
  DetectIssue[Detection via alert] --> Assess[Assess impact]
  Assess --> ChooseRepair[Select repair function]
  ChooseRepair --> Execute[Execute with dual approval]
  Execute --> Verify[Verify outcome]
  Verify --> Close[Close incident & document runbook]
```

## 9. 実運用連携シナリオ

### 9.1 配送ネットワーク新規オンボーディング

Delivery は繁忙期前に新キャリアや店舗受け取りノードをオンボードする必要がある。ワークフローは資格情報、ルーティングルール、キャパシティデータを無停止で本番へ導入する。

#### 9.1.1 キャリア初期セットアップ

```mermaid
flowchart TD
  Plan[Plan carrier onboarding] --> Provision[Provision API credentials in Key Vault]
  Provision --> Configure[Configure carrier profile & routing weights]
  Configure --> Test[Run sandbox label tests]
  Test --> EnableFlag[Enable FEAT_FULFILL_ALT_CARRIER]
  EnableFlag --> Monitor[Monitor metrics & adjust weights]
```

1. アーキテクチャチームが Key Vault にキャリア資格情報をマネージド ID で格納する。
2. ルーティングサービスが管理 UI からキャリアスコアリングルールを更新し、構成ストアに永続化する。
3. サンドボックス出荷でラベル発行、追跡 Webhook、請求連携を検証する。
4. フィーチャーフラグを 1%→10%→50%→100% と段階的に有効化し、レイテンシ／エラー指標を監視する。
5. 運用が `fulfillment.carrier.latency.p95` などのダッシュボードを監視し、重みを調整する。

#### 9.1.2 既存店舗への受け取りキャパシティ追加

```mermaid
flowchart TD
  AssessDemand[Assess demand spike] --> ScheduleInstall[Schedule locker installation]
  ScheduleInstall --> Integrate[Integrate locker API credentials]
  Integrate --> Verify[Verify check-in flow]
  Verify --> PublishSlots[Publish new pickup slots]
  PublishSlots --> NotifyCustomers[Notify eligible customers]
```

1. Analytics がキャパシティ不足を検知し、運用が新ロッカー設置を手配する。
2. ロッカープロバイダ資格情報を Key Vault に保存し、統合アダプタを新エンドポイントで設定する。
3. QA がステージングでチェックイン／解錠フローを検証する。
4. `PickupWindowRepository` を通じて受け取り枠を公開し、Redis と Notification テンプレートへ同期する。
5. 対象地域の顧客へアップグレード通知を配信する。

### 9.2 繁忙期ウェーブピッキング運用

繁忙期にはウェーブピッキングで出荷を SLA 内に送り出す。Delivery はピッキング波、キャリア集荷、Notification 更新を調整する。

#### 9.2.1 ウェーブピッキングと発送シナリオ

```mermaid
flowchart TD
  StartWave[Start wave schedule] --> FetchShipments[Fetch shipments due]
  FetchShipments --> NotifyWarehouse[Send pick list to WMS]
  NotifyWarehouse --> TrackProgress[Track pick confirmations]
  TrackProgress --> BookCarrier[Book carrier pickups]
  BookCarrier --> Finalize[Finalize dispatch & publish events]
```

1. ウェーブスケジューラが 12 時間以内に約束された出荷を選定する。
2. 出荷リストを安全な API で WMS に送信し、予約 ID を参照する。
3. 倉庫スキャンイベントがキャリア予約アダプタ経由で戻り、`Fulfillment.Shipment.Picked` を更新する。
4. キャリア集荷をまとめて予約し、API 呼び出しを最小化しつつトラック容量を確保する。
5. Notification が顧客へ ETA と追跡情報を配信する。

### 9.5 Support エスカレーションとの連携

Delivery と Support は遅延や破損出荷を解決する。自動例外検知で関連情報付きのサポートケースを開く。

#### 9.5.1 破損出荷の解決

```mermaid
flowchart TD
  DetectDamage[Carrier damage report] --> Classify[Classify exception]
  Classify --> OpenCase[Open Support case]
  OpenCase --> NotifyCustomer[Trigger apology notification]
  OpenCase --> ArrangeReship[Arrange reshipment workflow]
  ArrangeReship --> PublishEvents[Emit compensation & reship events]
```

1. キャリア Webhook が破損を報告し、例外ドメインサービスが重大度を分類する。
2. 出荷タイムライン、写真、補償案を含むサポートケースを開く。
3. Notification が顧客に謝罪と手続き案内を送る。
4. Delivery が Sales のサガインターフェースを使って再出荷または返金フローを調整する。
5. Analytics が KPI を記録する。

### 9.x サマリ

Delivery の運用シナリオは強靭なオンボーディング、ピークボリューム実行、Support との密連携を重視する。フィーチャーフラグ、テレメトリ、修復ツールは新キャリア・ロッカーノード・例外フローを SLO を損なわず進化させるためのガードレールとなる。

## 10. 並行制御と競合処理

### 10.1 同時リクエスト制御設計

出荷作成、ラベル発行、受け取り再調整は複数チャネルから同時に発生しうる。Delivery はアグリゲートに楽観ロックを適用し、Redis の同期操作でキャパシティカウンタを管理し、キャリア呼び出しをキュー化してリトライする。バーチャルスレッドで軽量に保ちつつ、キャリアアダプタをバルクヘッドプールに隔離して API 劣化時の連鎖遅延を防ぐ。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Delivery Service | 出荷台帳、ルーティング、受け取り可用性 | version 列による楽観ロック、Redis 原子的カウンタ |
| Sales Management | 注文ステートマシン、サガ開始 | 出荷要求の発行とフルフィルメントイベント処理 |
| Inventory Management | 予約ライフサイクル | 確定後に Delivery へ解放通知 |
| Notification Service | 顧客メッセージング | フルフィルメントイベントを消費しリトライ適用 |

#### 10.1.2 並行制御実装アプローチ

キャリア予約はキャリアごとの上限付き実行プールで動作し、率制限を回避する。Redis `EVALSHA` を使い受け取りキャパシティを原子更新する。冪等性キーで重複 `POST /shipments` を既存アグリゲートにリダイレクトする。

```mermaid
flowchart TD
  ReceiveRequest[Receive command] --> CheckIdempotency[Check Redis idempotency key]
  CheckIdempotency -->|Duplicate| ReturnExisting[Return existing shipment]
  CheckIdempotency -->|New| LoadAggregate[Load shipment aggregate]
  LoadAggregate --> ApplyCommand[Apply command]
  ApplyCommand --> Persist[Persist with optimistic lock]
  Persist --> Publish[Enqueue outbox]
```

#### 10.1.3 データベースレベル制御

行ロックで同一出荷の並行更新を防ぎ、`FOR UPDATE SKIP LOCKED` を用いてディスパッチャがロック待ちせずバッチ処理する。Liquibase マイグレーションで高トラフィッククエリ向けインデックスを整備する。

##### テーブル設計拡張

ロッカーキャパシティ管理は複合キー（`location_id`, `slot_start`）を持つ `pickup_location_capacity` テーブルで一意性と分析性を確保する。

```sql
CREATE TABLE pickup_location_capacity (
  location_id VARCHAR(36) NOT NULL,
  slot_start TIMESTAMPTZ NOT NULL,
  slot_end TIMESTAMPTZ NOT NULL,
  capacity INT NOT NULL,
  reserved INT NOT NULL DEFAULT 0,
  PRIMARY KEY (location_id, slot_start)
);
```

##### 原子更新クエリパターン

原子更新で同時再調整時にキャパシティが 0 未満にならないよう保証する。

```sql
UPDATE pickup_location_capacity
SET reserved = reserved + :delta
WHERE location_id = :locationId
  AND slot_start = :slotStart
  AND reserved + :delta BETWEEN 0 AND capacity;
```

### 10.2 実装クラス拡張

#### 10.2.1 ShipmentApplicationService 拡張

| メソッド | 説明 | 戻り値 | 並行制御 |
| --- | --- | --- | --- |
| `handleCreateShipment` | 出荷アグリゲート作成 | `Shipment` | 楽観ロック、冪等性ガード |
| `handleGenerateLabel` | キャリアラベル予約 | `CarrierBooking` | バルクヘッド実行、ジッター付きリトライ |

#### 10.2.2 PickupApplicationService 拡張

| メソッド | 説明 | 戻り値 | 並行制御 |
| --- | --- | --- | --- |
| `reservePickupWindow` | 受け取り枠予約 | `PickupWindow` | Redis Lua による原子更新 |
| `reschedulePickup` | 受け取り枠再調整 | `PickupWindow` | トランザクション内処理、競合時補償 |

#### 10.2.3 競合処理フロー

```mermaid
flowchart TD
  DetectContention[Detect contention (optimistic lock failure)] --> RetryPolicy[Apply retry policy]
  RetryPolicy -->|Within limit| ReloadAggregate[Reload latest aggregate]
  ReloadAggregate --> Reapply[Reapply command]
  RetryPolicy -->|Exceeded| Escalate[Escalate conflict]
  Escalate --> Respond409[Return 409 Problem+JSON]
```

### 10.3 エラーハンドリング戦略

競合レスポンスは RFC7807 に従いトレース可能な ID を含め、クライアントが安全に再試行できるようにする。

```json
{
  "type": "https://ski-shop.example.com/problems/shipment-conflict",
  "title": "Shipment update conflict",
  "status": 409,
  "detail": "Shipment was modified by another process. Reload and retry with the latest version.",
  "traceId": "00-f3b6c45b6d6d4b3f9e2d9fd42c730df2-4d2f6c8d5a3b9f7c-01"
}
```

### 10.4 パフォーマンス最適化

#### 10.4.1 Redis による分散ロック

Redis ロックでロッカー解錠など短時間操作を保護する。ロックは 5 秒で自動失効し、競合メトリクスを記録して可観測性を高める。

```mermaid
flowchart TD
  Acquire[Acquire redis lock] --> ExecuteTask[Execute critical section]
  ExecuteTask --> ReleaseLock[Release lock]
  Acquire -->|Fail| RetryLater[Queue retry]
```

#### 10.4.2 キューイングシステム

高頻度キャリア呼び出しは非同期キューでスパイクを平滑化する。バックグラウンドワーカーがキューを処理し、キャリアごとのレート制限を遵守しつつバックログ深度のテレメトリを発行する。

```mermaid
flowchart TD
  Command[Label command] --> Enqueue[Enqueue carrier task]
  Enqueue --> Worker[Carrier task worker]
  Worker --> ExecuteAPI[Execute carrier API]
  ExecuteAPI --> UpdateLedger[Update shipment ledger]
  UpdateLedger --> PublishEvent[Publish Fulfillment event]
```

## 11. 可観測性 & テレメトリ

### 11.1 ゴールデンシグナル

| メトリクス名 | 目的 | タイプ | 計測方法 | SLO / 閾値 |
| --- | --- | --- | --- | --- |
| `fulfillment.shipment.create.latency.p95` | `POST /shipments` 受付からアグリゲート永続化＋アウトボックス完了までの遅延 | Micrometer timer | Spring MVC フィルタ + Micrometer、OpenTelemetry Collector 経由輸出 | p95 ≤ 1.2s（警告 1.0s、アラート 1.2s） |
| `fulfillment.carrier.api.failure_rate` | キャリアアダプタのエラー比率を追跡 | Micrometer counter / rate | Resilience4j サーキットブレーカイベント -> Micrometer | 3 分連続で 5% 以上でアラート |
| `fulfillment.outbox.dispatch.lag.p95` | 出荷イベント生成から Service Bus 発行までの遅延 | Distribution summary | ディスパッチャが `now - occurred_at` を計算 | 10 分間 p95 ≥ 60s でアラート |
| `fulfillment.pickup.capacity.utilization` | ロッカー／店舗受け取り枠の利用率 | Gauge | Redis 投影エクスポータがロケーション毎の利用率を出力 | 15 分間 95% 以上で Teams 通知 |
| `fulfillment.shipment.exception.rate` | 例外件数割合を可視化 | Rate | ドメインイベントリスナが例外タイプ別にカウンタ増加 | 10 分間で 2% 以上でアラート |

### 11.2 ログ & トレース

- 単一行 JSON ログに `ts`, `level`, `service`, `traceId`, `spanId`, `shipmentId`, `orderIdHash`, `carrierCode`, `message` を含め、アクター識別子は ULID かハッシュに変換する。
- キャリアアダプタへ送受信するペイロードは PII をサニタイズし、ログでは `classification:"PII"` タグで機微フィールドを標識する。
- REST・Service Bus・Webhook 全体で W3C `traceparent` ヘッダを伝搬し、Sales Management からの `correlation_id` を `Fulfillment.*` イベントに含める。
- OpenTelemetry スパンイベントでキャリア呼び出し（`carrier.api.call`, `carrier.api.retry`）やキュープロセス（`outbox.dispatch`, `redis.projection.refresh`）を記録し、Grafana Tempo/Azure Monitor で根本原因分析を容易にする。
- サンプリング率は作成／例外フローで 100%、通常の輸送更新で 25%、ピーク時にストレージ圧力があれば 10% まで低減。

ログ例（可読性のためハッシュ短縮）:

```json
{"ts":"2025-09-30T02:15:27.182Z","level":"INFO","service":"delivery-service","traceId":"f3b6c45b6d6d4b3f9e2d9fd42c730df2","spanId":"4d2f6c8d5a3b9f7c","shipmentId":"01J8NQ6Y7Z8WT4T03A0G2H8M1D","orderIdHash":"a3f1bc","carrierCode":"YMT","msg":"Carrier label confirmed","latencyMs":842}
```

### 11.3 アラート & SLO 監視

| シグナル | 検知ロジック | 閾値 | アラートチャネル | ランブック |
| --- | --- | --- | --- | --- |
| 出荷作成遅延 | `fulfillment.shipment.create.latency.p95` | 2 連続 5 分で p95 > 1.2s | PagerDuty (Delivery On-Call) | §14.1 |
| キャリア API 失敗率 | Resilience4j イベント | 3 分で失敗率 ≥ 5% | PagerDuty + Teams Logistics | §14.1 |
| アウトボックス遅延 | `fulfillment.outbox.dispatch.lag.p95` | 10 分間 ≥ 60s | PagerDuty | §14.2 |
| 出荷例外率 | `fulfillment.shipment.exception.rate` | 10 分間 ≥ 2% | Teams Ops War Room | §14.1, §14.3 |
| 受け取り利用率 | ロケーション別ゲージ | 15 分間 ≥ 95% | Teams Retail Ops | §14.3 |

Azure Monitor Kusto クエリ例（出荷遅延ダッシュボード）:

```kusto
customMetrics
| where name == "fulfillment.shipment.create.latency.p95"
| summarize AvgLatencyMs = avg(value) by bin(timestamp, 5m), dimensions.OrderChannel
| order by timestamp desc
```

### 11.4 合成プローブ & ヘルスシグナル

- **キャリアラベルスモークテスト（5 分間隔）**: サンドボックスキャリアに合成出荷を送信し、往復 2 秒以内のラベル生成と Resilience4j リトライ回数を検証。
- **Service Bus 契約プローブ（2 分間隔）**: 専用診断サブスクリプションで署名済み `Fulfillment.Shipment.Created` 健康メッセージを送受信し、封筒スキーマと署名ヘッダを検証。
- **受け取りチェックインリハーサル（主要店舗 15 分毎）**: マスクされたテストアカウントで QR チェックイン API を実行し、Redis 投影とロッカー統合を確認。
- **アウトボックスディスパッチャハートビート（毎分）**: ディスパッチャスレッドが稼働していることを確認し、`delivery.outbox.heartbeat` メトリクスを発行。3 回連続で欠損した場合に通知。

## 12. セキュリティ・プライバシ・コンプライアンス

### 12.1 アイデンティティ & アクセス制御

- すべての REST エンドポイントは `aud = delivery-api` の Azure Entra ID JWT を検証し、コマンド面に `delivery.write`、投影に `delivery.read`、修復ユーティリティに `delivery.ops` スコープを要求する。
- 内部サービス間呼び出しはマネージド ID と Azure AD アプリロールを利用し、Sales・Inventory・Notification・Support のみが該当アダプタにアクセスできるよう細分化する。
- フィーチャーフラグや修復コンソールは二重承認ワークフロー（`SAFE_FULFILL_ALT_CARRIER`, `SAFE_DELIVERY_REPAIR`）を必要とし、監査イベントに記録する。
- 変更可能な REST リソースは ETag と `If-Match` を強制し、競合更新を防ぎ安全な再試行を可能にする。

### 12.2 データ保護 & プライバシ

- 顧客向けデータ（住所、ロッカーコード、電話番号）は Azure Key Vault 由来の PostgreSQL 列暗号化キーで保護し、ロッカーコードは 24 時間以内に自動失効する。
- ログ／イベントでは PII をソルト付きハッシュ（SHA-256）に置き換え、`orderIdHash` や `shipmentId` のみ保持する。
- キャリアペイロードは TLS 1.2+ で送信し、mTLS をサポートするプロバイダとは相互認証を行う。フォールバック時もマネージド ID トークンで資格情報を封緘する。
- Redis キャッシュは運用データ（ステータス・キャパシティ）のみを保持し、PII を含めず、15 分の TTL を設定し、出荷完了時にパージする。

### 12.3 コンプライアンス & 監査可能性

- 追記専用 `shipment_event` テーブルに各遷移のアクターハッシュ、IP ハッシュ、`trace_id` を記録し、PCI-DSS の配送証跡と SOC 2 監査要件を満たす。
- トランザクション・アウトボックスは不変の `signature` と `schema_version` フィールドを含み、エンタープライズアーキテクチャのガイドラインに沿って下流検証を可能にする。
- 日次の匿名化ジョブが 18 ヶ月超の出荷レコードをマスキングし、分析用の集計後に法的保持ポリシーへ準拠する。
- 監査イベントを `Audit.Shipment.EventLogged` として中央 Logging & Audit Service へ送信し、独立した改ざん検知を実現する。

### 12.4 脅威検知 & レスポンス

- Azure Sentinel 分析ルールでキャリアコールバックの異常（想定外 IP 範囲、署名不整合）を相関し、違反 IP を WAF で自動隔離する。
- Redis コマンド監査ログで権限昇格や不審なキー操作を検知し、閾値超過で `SAFE_DELIVERY_READ_ONLY_MODE` を発動する。
- ロッカーチェックイン失敗が 10 分間で 5 回超続けば CAPTCHA と Support 通知を開始し、不正を抑止する。
- 四半期ごとに侵入テストを実施し、API レート制限、署名検証、アウトボックス耐 tamper 機能を検証する。

## 13. テスト戦略

### 13.1 テストマトリクス

| テスト種別 | スコープ／シナリオ | ツール | カバレッジ目標 | 軽減するリスク |
| --- | --- | --- | --- | --- |
| Unit | ルーティングヒューリスティック、例外分類、受け取りキャパシティ計算 | JUnit 5, AssertJ, Mockito | `RoutingDomainService`, `ExceptionDomainService` で 80% 以上 | ドメインルールのリグレッション |
| Component / Slice | REST コントローラ、リポジトリ、Redis 投影更新（組込み DB） | Spring Boot Test スライス, Testcontainers (PostgreSQL, Redis) | `/shipments`, `/pickups` の CRUD＋冪等性 | シリアライズ／永続化ドリフト、冪等性破綻 |
| Contract (Async + REST) | `Fulfillment.*` イベントスキーマ、REST Problem+JSON | Spring Cloud Contract, Pact, JSON Schema | 公開イベントと主要 REST を網羅 | 後方互換性、コンシューマ破壊 |
| Chaos / Resilience | キャリア遅延、Service Bus 遅延、Redis 障害注入 | Toxiproxy, Chaos Mesh, Resilience4j | 月次カオスデイで主要 3 パートナーを対象 | 隠れた結合、リトライ嵐、SLA 逸脱 |
| Performance / Load | ウェーブピッキングスループット、ラベル発行バースト (1.5x ピーク)、受け取り同時実行 | k6, Gatling, Azure Load Testing | `POST /shipments` p95 ≤ 1.2s、ディスパッチャ待ち時間 < 30s | 容量不足、ピーク飽和 |

### 13.2 CI 強制と品質ゲート

- GitHub Actions が Unit → Slice → Contract → Testcontainers 統合テストを順に実行し、失敗時はマージをブロックする。
- OWASP Dependency Check、Trivy イメージスキャン、SpotBugs を PR 毎に実行し、CVSS ≥7.0 の高危険度は `SECURITY_EXCEPTIONS.md` に記録された承認がない限りビルドを失敗させる。
- 非同期契約テストはイベントフィールド追加が任意かつ後方互換であることを検証し、スキーマ差分自動化で必須項目の削除を防ぐ。
- ステージングへのスモークデプロイで合成出荷を再生し、DLQ 0 件を確認してから段階的ロールアウトへ進む。

## 14. オペレーショナルランブック

### 14.1 キャリア API レイテンシ／失敗スパイク

**トリガ**: `fulfillment.carrier.api.failure_rate` ≥ 5% または Resilience4j サーキットブレーカ開放。

1. Grafana ダッシュボードで対象キャリアのタイムラインを確認し（`carrier_code` 次元）、リトライ／フォールバック状況を把握する。
2. `SAFE_FULFILL_ALT_CARRIER` を有効化して新規出荷を代替キャリアへ迂回させ、実験キャリアを 25% 以下に制限する。
3. キャリアのステータスポータルやサポート窓口で障害情報を確認し、SLA 超過が見込まれる場合はエスカレーションする。
4. 部分回復が見られる場合は Resilience4j バックオフ（例: 200ms, 500ms, 900ms）を動的設定で増やす。
5. Logistics Teams チャンネルで状況を共有し、トレースリンク付きでインシデントチケットを作成する。
6. 回復後はフラグを段階的に解除（10%→50%→100%）し、30 分間レイテンシ指標を監視してポストモーテムを記録する。

### 14.2 アウトボックスディスパッチャ遅延／DLQ 増加

**トリガ**: `fulfillment.outbox.dispatch.lag.p95` ≥ 60s または `Fulfillment` トピックの DLQ が 20 件超。

1. ディスパッチャ Pod (`delivery-outbox` デプロイ) のヘルスとログを確認し、ロック競合や DB 接続問題がないか調査する。
2. セキュア Spring Shell で `replayOutbox(batchId)` を実行し滞留メッセージを処理する。トレース ID をチケットに記録する。
3. `outbox_message` をロックする長時間トランザクションがないか PostgreSQL を確認し、影響評価後にセッションを終了する。
4. Service Bus の診断サブスクリプションで健全性を検証し、原因を解消した後は DLQ をクリアし再処理する。
5. 遅延が 15 分超続く場合はディスパッチャワーカーをスケールし、バッチサイズを 50 に下げてロック競合を緩和する。
6. インシデント記録を更新し、指標が警告値未満で 30 分継続したらクローズする。

### 14.3 受け取りキャパシティ不同期

**トリガ**: `fulfillment.pickup.capacity.utilization` ≥ 95% 持続、またはロッカー過剰予約に関する Support エスカレーション。

1. 問題ロケーションの Redis 投影と PostgreSQL `pickup_window` を比較し乖離を確認、必要なら `rebuildProjection(orderId)` を実行する。
2. キャパシティが実際に飽和している場合は Retail Ops と調整し、営業時間延長や予備ロッカー開放を検討、管理ワークフローでキャパシティを更新する（要二重承認）。
3. データ破損が疑われる場合は `SAFE_DELIVERY_READ_ONLY_MODE` を有効化し、修正完了まで受け取り操作を読み取り専用にする。
4. Notification を通じて影響顧客にスケジュール更新や代替手段を案内する。
5. 利用率指標と Support チケット量を監視し、指標が 20 分間 85% を下回ったら読み取り専用モードを解除する。
6. 是正作業を文書化し、ロッカー FW 更新や予測チューニングなど根本原因タスクを登録する。

## 15. まとめ

Delivery サービスは CQRS、サガ、堅牢な統合アダプタを組み合わせてレジリエントな出荷オーケストレーションを提供する。出荷台帳を所有し、キャリア・受け取りノードを調整し、構造化された `Fulfillment.*` イベントで下流サービスを同期する。レジリエンスパターン、フィーチャーフラグ、修復ツールがパートナー障害からプラットフォームを守りつつ、新たな物流機能の迅速な実験を可能にする。

## 16. 参照

### 16.1 参考リンク

| リンク名 | URL | 説明 |
| --- | --- | --- |
| Azure Service Bus Messaging | [https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview](https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview) | マネージドメッセージング統合の公式ガイダンス |
| Spring Boot Resilience4j | [https://docs.spring.io/spring-cloud-circuitbreaker/reference/html/resilience4j.html](https://docs.spring.io/spring-cloud-circuitbreaker/reference/html/resilience4j.html) | Spring マイクロサービスのレジリエンスパターン |
| Azure Key Vault Managed Identity | [https://learn.microsoft.com/azure/key-vault/general/authentication](https://learn.microsoft.com/azure/key-vault/general/authentication) | セキュアなシークレットアクセスパターン |
| Azure Maps Routing | [https://learn.microsoft.com/azure/azure-maps/how-to-route](https://learn.microsoft.com/azure/azure-maps/how-to-route) | ルーティングと移動時間計算 |
| Langchain4j Carrier Adapter Sample | [https://github.com/langchain4j/langchain4j-examples](https://github.com/langchain4j/langchain4j-examples) | 外部アダプタオーケストレーションのサンプル |
| Azure App Configuration Feature Flags | [https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management](https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management) | フィーチャーフラグ管理のベストプラクティス |
| OpenTelemetry Java Instrumentation | [https://github.com/open-telemetry/opentelemetry-java-instrumentation](https://github.com/open-telemetry/opentelemetry-java-instrumentation) | トレーシング／メトリクス計測 |
| RFC 7807 Problem Details | [https://datatracker.ietf.org/doc/html/rfc7807](https://datatracker.ietf.org/doc/html/rfc7807) | エラーレスポンス仕様 |
| ULID Specification | [https://github.com/ulid/spec](https://github.com/ulid/spec) | 単調識別子標準 |
| Liquibase Best Practices | [https://docs.liquibase.com/best-practices/home.html](https://docs.liquibase.com/best-practices/home.html) | スキーママイグレーションガイドライン |
| Azure Monitor Metrics | [https://learn.microsoft.com/azure/azure-monitor/essentials/metrics-overview](https://learn.microsoft.com/azure/azure-monitor/essentials/metrics-overview) | メトリクス収集とアラート |
| Redis Streams and Locks | [https://redis.io/docs/latest/develop/data-types/streams/](https://redis.io/docs/latest/develop/data-types/streams/) | 分散ロックとキューイング技法 |
