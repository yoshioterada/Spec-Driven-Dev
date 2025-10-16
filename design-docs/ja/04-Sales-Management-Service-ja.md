# Sales Management Service 詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

Sales Management Service は Ski Shop E-commerce Platform における注文ライフサイクル全体を統括する。Payment Cart Service からチェックアウト意図を受け取り、在庫予約を検証し、決済オーソリを調整し、複数倉庫にまたがる分割出荷を管理する。
このサービスは、季節商品の事前予約コミットメントや調達に紐づくバックオーダーを含む注文アグリゲートの状態を保持し、複数配送の進捗を追跡する。
Sales はサーガを通じて補償アクションを駆動し、部分的な失敗が発生した場合でも決済キャプチャ、在庫確定、配送指示の整合性を維持する。
価格、在庫所有、決済ゲートウェイ統合は各サービスに委譲されるが、Sales は顧客注文、調達要求、配送オーケストレーションに関する権威的なレジャーとして振る舞う。

### 1.2 アーキテクチャ原則

- ULID ベースのアグリゲートとバージョン管理された状態遷移によって、注文の境界づけられたコンテキスト所有を維持する。
- CQRS を採用し、注文履歴や配送追跡のような高頻度読み取りクエリと、注文状態を変更するコマンドワークフローを分離する。
- Outbox 駆動のイベント公開とサーガオーケストレーションによって Payment・Inventory・Delivery 各サービス間のトランザクション一貫性を保証する。
- 決済ゲートウェイやキャリア連携といった外部依存先に対して、ジッタ付きリトライ、サーキットブレーカ、補償へのフォールバックといったレジリエンスパターンを組み込む。
- ログ出力時には顧客 PII をハッシュ化し、監査証跡にはハッシュ化された識別子を用いることでプライバシーを強制する。
- `FEAT_ORDER_SPLIT_SHIP` や `SAFE_ORDER_FRAUD_CHECK` といったフィーチャーフラグを活用し、先進的な配送ルールを安全に導入する。

### 1.3 技術スタック

| 技術カテゴリ | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 / ランタイム | Java 21 (LTS) | サーガステップにおける仮想スレッドを活用した注文オーケストレーション |
| フレームワーク | Spring Boot 3.5.6 | REST エンドポイント、トランザクション制御、設定管理 |
| 永続化 | PostgreSQL 16 (sales スキーマ) | 注文アグリゲート、配送セグメント、調達タスク、Outbox |
| メッセージング | Azure Service Bus Premium | `Order.*` イベントを発行し、カート・在庫・決済・配送イベントを購読 |
| キャッシュ | Redis 7.2 | 冪等性キー、短期の注文プロジェクション、詐欺抑制 |
| サーガ / ワークフロー | Spring Statemachine + Temporal 互換アダプタ | 複数ステップの注文ワークフローを調整 |
| バッチ / スケジューラ | Spring Batch + Quartz | 事前予約リリース、調達エスカレーション、注文エイジング監視 |
| オブザーバビリティ | OpenTelemetry、Micrometer、Azure Monitor | トレース、注文系メトリクス、構造化ログ |
| シークレット管理 | Azure Key Vault + マネージド ID | 決済トークン参照や各種統合向け認証情報を保管 |
| フィーチャーフラグ | Azure App Configuration | 分割出荷の段階的リリース、詐欺ゲーティング、事前予約ウィンドウ制御 |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルドパイプライン、セキュリティスキャン、段階的デリバリ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

Sales Management は、カートのチェックアウト、決済オーソリ、在庫確定、配送開始の中心的なサーガオーケストレーターとして動作する。
チェックアウトコマンドは冪等性を同期的に検証し、状態変化は Outbox を介してドメインイベントとして発行され、下流コンシューマに伝搬される。
Payment・Inventory・Delivery・Support・Analytics から受信するイベントは、非同期で注文アグリゲートを更新し、支払いリバーサルが在庫解放を引き起こすなどのレジリエントな補償フローを実現する。

```mermaid
graph TD
  Cart[Payment Cart Service] -->|Checkout Command| SalesAPI[Sales Command API]
  SalesAPI --> Orders[Order Aggregates]
  Orders --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> Inventory[Inventory Management]
  SB --> Payment[Payment Gateway Adapter]
  SB --> Delivery[Delivery Service]
  SB --> Analytics[Analytics Service]
  Payment -->|Payment Events| SalesConsumers[Sales Event Consumers]
  Inventory -->|Reservation Events| SalesConsumers
  Delivery -->|Shipment Events| SalesConsumers
```

### 2.2 データ所有と分離設計

| サービス | データ所有領域 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| Sales Management Service | 注文レジャー | 顧客注文、商品行、ワークフロー状態、決済、配送 | `order_header`、`order_line`、`order_payment`、`order_shipment`、`order_history` |
| Sales Management Service | 調達タスク | バックオーダー対応の購買依頼とベンダ確認 | `procurement_task`、`vendor_ack` |
| Sales Management Service | Outbox ログ | 発行待ちの堅牢な注文イベント | `outbox_event` |
| Inventory Management Service | 予約レジャー | reservationId をキーにした予約状態 | `reservation` テーブル群 |
| Payment Cart Service | カートスナップショット | チェックアウト前のカートペイロード | `cart`、`cart_line` |
| Delivery Service | 配送プロジェクション | ラストワンマイル追跡、ラベル情報 | Delivery サービス側スキーマ |

### 2.3 イベント設計

#### 2.3.1 受信イベント（Inbound）

| イベント名 | ソース | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`、`customerId`、`lines[]`、`reservations[]`、`paymentIntentId`、`total`、`traceId` | 仮注文を生成し冪等性を検証、サーガ開始 |
| `Inventory.Stock.Reserved` | Inventory Management Service | `reservationId`、`orderId`、`ttl`、`reservedQty` | ラインを `RESERVED` に更新し確定タイマーを開始 |
| `Inventory.Stock.ReservationExpired` | Inventory Management Service | `reservationId`、`reason` | ラインを `RESERVATION_FAILED` にフラグし補償を起動 |
| `Inventory.Stock.Confirmed` | Inventory Management Service | `reservationId`、`confirmedQty` | ラインを `ALLOCATED` に更新し注文状態を前進 |
| `Inventory.Stock.Released` | Inventory Management Service | `reservationId`、`releasedQty`、`reason` | 注文を調整し代替調達やキャンセルを検討 |
| `Payment.Payment.Authorized` | Payment Cart / Payment Service | `paymentIntentId`、`orderId`、`authorizedAmount`、`currency`、`expiresAt` | 決済を `AUTHORIZED` に遷移しキャプチャをスケジュール |
| `Payment.Payment.Captured` | Payment Service | `paymentIntentId`、`capturedAmount`、`fees` | 決済を `CAPTURED` に設定し出荷解放を許可 |
| `Payment.Payment.Failed` | Payment Service | `paymentIntentId`、`reason` | 注文を `PAYMENT_FAILED` に遷移し在庫解放を依頼 |
| `Fulfillment.Shipment.Created` | Delivery Service | `shipmentId`、`orderId`、`warehouseId`、`packages[]` | 配送セグメントを `IN_PROGRESS` に更新 |
| `Fulfillment.Shipment.Delivered` | Delivery Service | `shipmentId`、`deliveryTimestamp`、`status` | 配送を `DELIVERED` とし注文完了を更新 |
| `Return.RMA.Created` | Support Service | `rmaId`、`orderId`、`lineItems[]`、`reason` | 返品保留を登録し分析調整およびホールドを開始 |
| `Return.RMA.Closed` | Support Service | `rmaId`、`restockableQty`、`refundAmount` | 注文履歴を更新し返金ワークフローをトリガ |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`、`value`、`changedAt` | サーガ経路を再構成（例：分割出荷） |

#### 2.3.2 発行イベント（Outbound）

| イベント名 | デスティネーション | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Order.Order.Created` | トピック `order.lifecycle.v1` | `orderId`、`customerId`、`status`、`paymentIntentId`、`reservationIds[]`、`total`、`traceId` | 注文アグリゲート永続化後 |
| `Order.Order.PaymentPending` | トピック `order.lifecycle.v1` | `orderId`、`paymentIntentId`、`amountDue`、`expiresAt` | オーソリ待ち |
| `Order.Order.PaymentAuthorized` | トピック `order.lifecycle.v1` | `orderId`、`authorizedAmount`、`captureDeadline` | 決済成功後 |
| `Order.Order.PaymentFailed` | トピック `order.lifecycle.v1` | `orderId`、`reason`、`failedAt` | 決済失敗時 |
| `Order.Order.InventoryAllocated` | トピック `order.fulfillment.v1` | `orderId`、`reservationIds[]`、`warehouseAssignments` | すべての予約が確認された後 |
| `Order.Order.ShipmentPartiallyFulfilled` | トピック `order.fulfillment.v1` | `orderId`、`shipmentId`、`lineStatuses[]` | 最初の荷物が出荷された時 |
| `Order.Order.Completed` | トピック `order.lifecycle.v1` | `orderId`、`completedAt`、`deliveredShipments[]` | 最終配送完了後 |
| `Order.Order.Canceled` | トピック `order.lifecycle.v1` | `orderId`、`canceledAt`、`reason`、`actorHash` | ユーザまたはシステムによるキャンセル時 |
| `Order.Order.BackorderCreated` | トピック `order.procurement.v1` | `orderId`、`backorderLines[]`、`vendorId`、`expectedShipDate` | 調達がトリガされた時 |
| `Order.Order.PreorderReleased` | トピック `order.lifecycle.v1` | `orderId`、`releaseBatchId`、`shipWindow` | 事前予約リリースジョブ実行時 |
| `Order.Order.RefundInitiated` | トピック `order.billing.v1` | `orderId`、`refundId`、`amount`、`reason` | 返品またはキャンセルによる返金開始時 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

コマンドコントローラやメッセージコンシューマは、サーガオーケストレーションとドメインルールを内包するアプリケーションサービスにアクセスする。
ドメインサービスは注文ステータス遷移、分割出荷適格性、詐欺ゲート、調達ポリシーを強制する。
リポジトリは楽観的ロックを用いてアグリゲートと履歴を永続化し、Outbox パブリッシャが非同期にイベントを配信する。
読み取り側プロジェクションは Redis と正規化された PostgreSQL ビューによって顧客・スタッフダッシュボード向けの注文サマリを提供する。

```mermaid
graph TD
  Controller[REST Controllers] --> AppServices[Application Services]
  SBConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> Repositories[Order Repositories]
  Repositories --> Postgres[(PostgreSQL)]
  DomainServices --> SagaEngine[Saga Coordinator]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> Publisher[Event Publisher]
  QueryAPI[Query Controllers] --> Projections[Read Projections]
  Projections --> Redis[(Redis Cache)]
```

### 3.2 コンポーネント間インタラクション

Sales はチェックアウトコマンドを受け取り、在庫管理サービスと予約を検証し、決済オーソリを要求し、成功時には予約を確定する。
Delivery Service は割当イベントを購読して配送を生成し、Support と Analytics はライフサイクル更新イベントを受信する。
サーガオーケストレーションはロールバックを調整し、決済キャプチャが失敗した場合には在庫解放および返金フローを自動的に起動する。
読み取り API はプロジェクションや他サービスのサマリを組み合わせ、ストアフロントの注文履歴およびスタッフコンソール向けに統合ビューを提供する。

```mermaid
graph TD
  Cart -->|Checkout| SalesREST[Sales REST]
  SalesREST --> Validate[Validate & Persist Order]
  Validate --> Reserve[Notify Inventory]
  Reserve --> PaymentReq[Request Payment]
  PaymentReq --> Await[Await Payment Event]
  Await --> Confirm[Confirm Reservations]
  Confirm --> Ship[Trigger Delivery]
  Ship --> Complete[Mark Order Completed]
  Complete --> EmitEvents[Publish Order Events]
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

注文アグリゲートはヘッダ、ライン、決済、配送を状態機械と監査履歴とともに保持する。
エンティティは ULID、バージョンカウンタ、イベントコレクションを活用し、Outbox 発行やフォレンジック分析を支援する。

```mermaid
classDiagram
  class Order {
    +ULID id
    +ULID customerId
    +OrderStatus status
    +Money grandTotal
    +Money authorizedAmount
    +Money capturedAmount
    +ZonedDateTime createdAt
    +ZonedDateTime updatedAt
    +List<OrderLine> lines
    +List<OrderPayment> payments
    +List<OrderShipment> shipments
    +int version
  }
  class OrderLine {
    +ULID id
    +String sku
    +String reservationId
    +int quantity
    +OrderLineStatus status
    +Money unitPrice
    +Money discount
  }
  class OrderPayment {
    +ULID id
    +String paymentIntentId
    +PaymentStatus status
    +Money amount
    +ZonedDateTime authorizedAt
    +ZonedDateTime capturedAt
  }
  class OrderShipment {
    +ULID id
    +String shipmentId
    +ShipmentStatus status
    +String warehouseId
    +ZonedDateTime estimatedShipDate
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +ZonedDateTime occurredAt
    +OutboxStatus status
  }
  Order "1" -- "*" OrderLine : contains
  Order "1" -- "*" OrderPayment : includes
  Order "1" -- "*" OrderShipment : tracks
  Order "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 サービスクラス

ドメインサービスは注文検証、決済キャプチャスケジューリング、分割出荷ロジック、調達タスクを調整する。
永続化・イベント発行・連携クライアントのポートに依存して動作する。

```mermaid
classDiagram
  class OrderOrchestrationService {
    +createOrder(CreateOrderCommand) Order
    +handlePaymentAuthorized(PaymentAuthorizedEvent) Order
    +handleReservationExpired(ReservationExpiredEvent) Order
    +completeOrder(OrderId) Order
  }
  class PaymentCaptureService {
    +scheduleCapture(OrderPayment) void
    +captureNow(OrderPayment) CaptureResult
    +handleCaptureFailure(OrderPayment, FailureReason) void
  }
  class ShipmentPlanningService {
    +planShipments(Order) List<OrderShipment>
    +updateShipmentStatus(ShipmentEvent) void
    +splitShipmentIfNeeded(Order) void
  }
  class ProcurementService {
    +createProcurementTasks(Order) List<ProcurementTask>
    +acknowledgeVendorResponse(VendorAckEvent) void
  }
  OrderOrchestrationService --> OrderRepository
  OrderOrchestrationService --> ReservationGateway
  OrderOrchestrationService --> PaymentGateway
  PaymentCaptureService --> PaymentGateway
  ShipmentPlanningService --> DeliveryClient
  ProcurementService --> VendorClient
  OrderOrchestrationService --> DomainEventPublisher
```

### 4.2 シーケンス図

#### 4.2.1 Payment Cart と Inventory とのやり取り

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Sales as Sales Management Service
  participant Inventory as Inventory Service
  participant Payment as Payment Service

  Cart->>Sales: POST /api/v1/orders (checkout payload + Idempotency-Key)
  Sales->>Sales: カート検証と注文アグリゲート作成
  Sales->>Inventory: イベント/コマンドで在庫予約
  Inventory-->>Sales: Inventory.Stock.Reserved
  Sales->>Payment: 決済オーソリ開始
  Payment-->>Sales: Payment.Payment.Authorized
  Sales->>Inventory: 予約確定依頼
  Inventory-->>Sales: Inventory.Stock.Confirmed
  Sales-->>Cart: orderId を含む注文確認応答
```

#### 4.2.2 Delivery Service とのやり取り

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Delivery as Delivery Service
  participant Inventory as Inventory Service
  participant Notification as Notification Service

  Sales->>Delivery: Order.Order.InventoryAllocated 発行
  Delivery-->>Sales: Fulfillment.Shipment.Created
  Sales->>Sales: 配送セグメント状態を更新
  Delivery-->>Sales: Fulfillment.Shipment.Delivered
  Sales-->>Notification: Order.Order.ShipmentPartiallyFulfilled / Completed
  Sales->>Inventory: 配送失敗時の再入荷または解放を依頼
```

## 5. ER 図設計

注文永続化はヘッダ、ライン、決済、配送、調達タスクを正規化テーブルで管理し、状態遷移を記録する履歴テーブルを追加する。
読み取りプロジェクションはマテリアライズドビューから派生し、顧客ポータルやスタッフコンソールで迅速に取得できるよう最適化される。

### 5.1 データベース設計

```mermaid
erDiagram
  ORDER_HEADER ||--o{ ORDER_LINE : contains
  ORDER_HEADER ||--o{ ORDER_PAYMENT : includes
  ORDER_HEADER ||--o{ ORDER_SHIPMENT : tracks
  ORDER_HEADER ||--o{ ORDER_HISTORY : logs
  ORDER_HEADER ||--o{ PROCUREMENT_TASK : triggers
  ORDER_SHIPMENT ||--o{ SHIPMENT_PACKAGE : details
  ORDER_HEADER ||--o{ OUTBOX_EVENT : emits
```

### 5.2 データベース制約・インデックス設計

| テーブル | 制約 / インデックス | 目的 |
| --- | --- | --- |
| `order_header` | `PK_order_header(id)` | プライマリキー |
| `order_header` | `UK_order_header_cart(cart_id)` | カート単位の重複注文防止 |
| `order_header` | `(customer_id, status, created_at)` に対する `IDX_order_header_customer_status` | 履歴クエリ高速化 |
| `order_line` | `IDX_order_line_order_id` | 注文ごとの明細取得 |
| `order_line` | `(reservation_id)` に対する `IDX_order_line_reservation` | 予約との迅速なマッピング |
| `order_payment` | `UK_order_payment_intent(payment_intent_id)` | 決済 Intent の一意性保持 |
| `order_shipment` | `(order_id, status)` に対する `IDX_order_shipment_status` | 配送追跡高速化 |
| `order_history` | `IDX_order_history_order` | タイムライン再構築 |
| `procurement_task` | `IDX_procurement_vendor_status` | ベンダ SLA 監視 |
| `outbox_event` | `(status, created_at)` に対する `IDX_outbox_status_created` | ディスパッチャの効率的なポーリング |

## 6. RESTful API エンドポイント設計

### 6.1 Order コマンド API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders` | チェックアウトペイロードから注文作成 | ボディ: checkout request (cartId, reservations, paymentIntent)、ヘッダ: `Idempotency-Key` | 201 Created（注文サマリ） |
| POST | `/api/v1/orders/{orderId}/confirm-payment` | 決済キャプチャ確定 | パス: `orderId`、ボディ: `paymentIntentId` | 202 Accepted |
| POST | `/api/v1/orders/{orderId}/cancel` | 出荷前の注文キャンセル | パス: `orderId`、ボディ: `reason`、`actor` | 202 Accepted |
| POST | `/api/v1/orders/{orderId}/split-shipment` | 手動分割出荷をトリガ | パス: `orderId`、ボディ: `lineAllocations[]` | 202 Accepted |

### 6.2 Order クエリ API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/orders/{orderId}` | 注文詳細取得 | パス: `orderId` | 200 OK（注文 DTO） |
| GET | `/api/v1/orders` | フィルタ付き注文一覧 | クエリ: `customerId?`、`status?`、`createdFrom?`、`createdTo?`、`page`、`size` | 200 OK（ページングレスポンス） |
| GET | `/api/v1/orders/{orderId}/timeline` | 注文履歴タイムライン取得 | パス: `orderId` | 200 OK（イベント一覧） |
| GET | `/api/v1/orders/{orderId}/shipments` | 注文の配送一覧 | パス: `orderId` | 200 OK（配送 DTO 群） |

### 6.3 調達・事前予約 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders/{orderId}/procurement` | バックオーダー調達開始 | パス: `orderId`、ボディ: `lines[]`、`vendorId` | 202 Accepted |
| GET | `/api/v1/procurement-tasks` | 調達タスク一覧 | クエリ: `status?`、`vendorId?`、`dueBefore?` | 200 OK |
| POST | `/api/v1/preorders/release` | 事前予約バッチリリース | ボディ: `releaseBatchId`、`orderIds[]` | 202 Accepted |

### 6.4 管理 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/orders/{orderId}/manual-adjustment` | 監査目的で注文合計を調整 | パス: `orderId`、ボディ: `adjustment` | 200 OK |
| GET | `/api/v1/orders/{orderId}/audit` | 注文監査証跡をエクスポート | パス: `orderId`、クエリ: `format=csv\|json` | 200 OK |
| GET | `/actuator/order-metrics` | 注文メトリクス公開 | なし | 200 OK（Prometheus フォーマット） |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 OrderCommandResource

注文作成、キャンセル、手動調整を扱い、厳格な RBAC（`sales.write`、`sales.admin`）と冪等性 enforcement を実施する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createOrder` | チェックアウトペイロードから注文を生成 | `CreateOrderRequest`、`Idempotency-Key` | `ResponseEntity<OrderSummaryDto>` | カート検証後にオーケストレーションサービスへ委譲 |
| `confirmPayment` | 決済キャプチャ確定 | `orderId`、`ConfirmPaymentRequest` | `ResponseEntity<Void>` | PaymentCaptureService を介してキャプチャをスケジュール |
| `cancelOrder` | 注文キャンセル | `orderId`、`CancelOrderRequest` | `ResponseEntity<Void>` | 状態遷移を実施し補償フローを起動 |
| `splitShipment` | 配送分割を実施 | `orderId`、`SplitShipmentRequest` | `ResponseEntity<Void>` | フィーチャーフラグ下で手動オーバーライドを許可 |

#### 7.1.2 OrderQueryResource

ストアフロントおよびスタッフコンソール向けに、キャッシュされたプロジェクションを活用した注文履歴および配送ステータスビューを公開する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `getOrder` | 詳細注文取得 | `orderId` | `ResponseEntity<OrderDetailDto>` | プロジェクションと Delivery サービスの最新状態を統合 |
| `listOrders` | フィルタ付き一覧取得 | `OrderFilter` | `ResponseEntity<Page<OrderSummaryDto>>` | ページング付き読み取りリポジトリを利用 |
| `getOrderTimeline` | 履歴タイムライン取得 | `orderId` | `ResponseEntity<List<OrderEventDto>>` | 履歴テーブルから構築 |
| `getShipments` | 配送情報取得 | `orderId` | `ResponseEntity<List<ShipmentDto>>` | 配送データを集約 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 OrderApplicationService

主要な注文ライフサイクルイベントを調整し、REST コマンドとドメインポリシー適用を橋渡しする。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `createOrder` | 注文アグリゲートを生成 | `CreateOrderCommand` | `OrderResult` | 冪等性確認、注文永続化、サーガ開始 |
| `handlePaymentAuthorized` | 決済状態更新 | `PaymentAuthorizedEvent` | `OrderResult` | 注文を次状態へ進め、キャプチャをスケジュール |
| `handleReservationExpired` | 予約期限切れ対応 | `ReservationExpiredEvent` | `OrderResult` | 補償または代替調達を開始 |
| `completeOrder` | 注文完了処理 | `OrderId` | `OrderResult` | 注文をクローズし完了イベントを発行 |

#### 7.2.2 ProcurementApplicationService

バックオーダーおよびベンダ対応の調達タスクを管理する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `initiateProcurement` | 調達タスク生成 | `InitiateProcurementCommand` | `List<ProcurementTask>` | ベンダタスクを記録し `Order.BackorderCreated` を発行 |
| `ackVendorResponse` | ベンダ応答処理 | `VendorAckEvent` | `ProcurementTask` | ステータス更新および遅延エスカレーション |
| `releasePreorderBatch` | 事前予約リリース | `ReleasePreorderCommand` | `List<Order>` | 注文更新とリリースイベント発行 |

### 7.3 ドメインサービスクラス

#### 7.3.1 OrderDomainService

決済・予約・配送状態を横断する注文ステータス遷移をカプセル化し、不変条件を強制する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `applyCheckout` | チェックアウトコマンド処理 | `CheckoutPayload` | `Order` | 合計金額検証、詐欺チェック、注文構築 |
| `applyPaymentTransition` | 決済状態更新 | `PaymentUpdate` | `Order` | 状態機械ルールを適用 |
| `applyInventoryUpdate` | 予約ステータス変更適用 | `InventoryUpdate` | `Order` | ライン状態維持およびバックオーダー起動 |
| `applyShipmentUpdate` | 配送更新 | `ShipmentUpdate` | `Order` | 完了判定を実施 |

#### 7.3.2 SagaCoordinatorDomainService

補償戦略とタイムアウトを含むサーガオーケストレーションを担当する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `startOrderSaga` | 注文サーガ開始 | `Order` | `void` | 状態機械を生成しコールバックをスケジュール |
| `handleTimeout` | ステップタイムアウト対応 | `SagaTimeout` | `void` | 補償起動と各サービス通知 |
| `completeSaga` | サーガ完了 | `Order` | `void` | 成功としてマークし結果を永続化 |

### 7.4 リポジトリクラス

#### 7.4.1 OrderRepository

アグリゲートの永続化とプロジェクションを担い、楽観的ロックで整合性を維持する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 注文永続化 | `Order` | `Order` | ヘッダ・ライン・決済をトランザクション内で保存 |
| `findByIdForUpdate` | アグリゲートロック取得 | `orderId` | `Optional<Order>` | `SELECT FOR UPDATE` を利用 |
| `findByCartId` | カート単位の注文取得 | `cartId` | `Optional<Order>` | 冪等性サポート |
| `findSummaryByFilters` | 注文クエリ | `OrderFilter` | `Page<OrderSummaryProjection>` | マテリアライズドビューを活用 |

#### 7.4.2 ProcurementRepository

調達タスクとベンダ確認を管理する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 調達タスク永続化 | `ProcurementTask` | `ProcurementTask` | 変更ごとに履歴行を書き込む |
| `findPendingByVendor` | タスク検索 | `vendorId` | `List<ProcurementTask>` | ベンダ用ダッシュボードを支援 |
| `markAcknowledged` | ステータス更新 | `taskId`、`VendorAck` | `ProcurementTask` | 楽観的ロックを適用 |

### 7.5 イベント処理クラス

#### 7.5.1 SalesEventConsumer

Inventory・Payment・Delivery・Support からのイベントを処理する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onCartCheckedOut` | チェックアウトイベントを処理 | `CartCheckedOutEvent` | `void` | 注文作成へ委譲 |
| `onPaymentEvent` | 決済遷移を処理 | `PaymentEvent` | `void` | 決済状態更新とキャプチャトリガ |
| `onInventoryEvent` | 予約更新を処理 | `InventoryEvent` | `void` | ライン更新と補償処理 |
| `onShipmentEvent` | 配送更新を処理 | `ShipmentEvent` | `void` | 配送状態更新と完了判定 |

#### 7.5.2 SalesEventPublisher

スキーマ検証とトレース伝搬を伴う Outbox 発行を管理する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント発行 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | キュー済イベントを発行 | なし | `void` | Outbox を読み取り署名し Service Bus に送信 |
| `publishEvent` | 単一イベントを発行 | `OrderDomainEvent` | `void` | JSON シリアライズとエンベロープ付与 |
| `markPublished` | Outbox イベントを更新 | `eventId` | `void` | ステータス更新とリトライメタデータ永続化 |

## 8. 他マイクロサービスとの統合設計

### 8.1 統合アーキテクチャ

Sales Management は Payment Cart、Inventory、Payment、Delivery、Support、Analytics、User、Notification と統合する。
同期呼び出しは注文クエリ向け REST に限定し、状態遷移は Service Bus トピックを介してバージョン管理されたスキーマで伝搬する。
サーガはサービス間で補償（返金、解放）を調整し、Outbox イベントを連続的に発行してアグリゲート単位の順序を維持する。

```mermaid
sequenceDiagram
  participant Cart
  participant Sales
  participant Inventory
  participant Payment
  participant Delivery
  participant Notification
  participant Analytics

  Cart->>Sales: Checkout payload
  Sales->>Inventory: Reserve request
  Inventory-->>Sales: Reservation result
  Sales->>Payment: Authorization request
  Payment-->>Sales: Payment authorized
  Sales->>Notification: Order.Order.PaymentAuthorized
  Sales->>Delivery: Order.Order.InventoryAllocated
  Delivery-->>Sales: Shipment updates
  Sales->>Analytics: Order lifecycle events
```

統合の原則:

1. すべてのコマンドで `Idempotency-Key` と ULID 識別子を用い冪等性を保持する。
2. 相関 ID (`traceparent`、`x-correlation-id`) とサーガ ID を伝搬し、エンドツーエンドのオブザーバビリティを確保する。
3. JSON ペイロードは AsyncAPI スキーマに照らして検証した上で永続化または発行する。
4. 分散トランザクションの代わりに補償イベント（返金、解放）を優先する。
5. コンシューマ駆動の契約テストを維持し、スキーマドリフトや後方互換性の問題を防ぐ。

### 8.2 イベント統合フロー

#### 8.2.1 チェックアウトと配送処理時の統合

```mermaid
flowchart TD
  Start[Checkout Submission] --> CreateOrder[Sales creates order aggregate]
  CreateOrder --> ReserveStock[Inventory reserves stock]
  ReserveStock --> PaymentAuth[Payment authorization]
  PaymentAuth --> ConfirmInventory[Inventory confirmation]
  ConfirmInventory --> TriggerDelivery[Delivery shipment creation]
  TriggerDelivery --> Notify[Notification sends confirmation]
  Notify --> CompleteOrder[Order completes after delivery]
```

#### 8.2.2 キャンセル・返金処理時の統合

```mermaid
flowchart TD
  CancelRequest[Cancellation Requested] --> UpdateOrder[Order set to CANCELLATION_PENDING]
  UpdateOrder --> ReleaseInventory[Send Inventory.Stock.Released]
  ReleaseInventory --> PaymentRefund[Initiate refund via Payment service]
  PaymentRefund --> NotifyUser[Notification sends cancellation]
  NotifyUser --> CloseOrder[Order moves to CANCELED]
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序保証

- Outbox エントリは注文状態変更と同一トランザクションで追加され、ディスパッチャは注文 ID 単位で順序通りに発行する。
- Service Bus のパーティションキーに `orderId` を使用し、アグリゲートごとのイベント順序を保持する。
- 下流コンシューマは `eventId` による重複排除と、注文の最終処理バージョンを追跡する。

#### 8.3.2 キャッシュ整合性管理

注文プロジェクションは Redis の `order:summary:{orderId}` と `order:list:{customerId}:{page}` キーを用いる。
状態遷移後に同期更新し、プロジェクション再構築イベントによって非同期で整合性を確保する。
キャッシュミスや TTL 失効時にはデータベースへフォールバックし、陳腐化を最小化する。

```mermaid
flowchart TD
  Commit[Order State Commit] --> UpdateCache[Update Redis]
  UpdateCache --> PublishEvent[Publish Order Event]
  PublishEvent --> ProjectionConsumer[Projection Consumer]
  ProjectionConsumer --> Rebuild[Rebuild Materialized View]
  Rebuild --> Validate[Run consistency checks]
```

| フィールド | 更新タイミング | 整合性検証 |
| --- | --- | --- |
| `status` | 各状態遷移後 | プロジェクションとアグリゲートを比較 |
| `shipmentProgress` | 配送イベント後 | Delivery API と照合 |
| `paymentStatus` | 決済イベント後 | Payment サービス応答と検証 |

### 8.4 統合エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- 一時的失敗（HTTP 5xx、Service Bus スロットリング）は指数バックオフ＋ジッタで最大 3 回リトライし、その後 DLQ へ送る。
- 復旧不能なビジネスエラー（無効な予約、詐欺フラグ）は Problem+JSON ペイロード付きで `order.lifecycle.dlq` へ送信し、手動調査を行う。
- 構造化ログとメトリクス（`order.saga.failure.count`、`order.payment.retry.count`）を発行し、監視・アラートに反映する。
- サーガ失敗時には在庫解放や返金要求など補償フローを自動起動する。

戦略の補足:

- エラー分類をプラットフォームの RFC7807 定義と整合させ、コンシューマが一貫した処理を行えるようにする。
- DLQ サイズと滞留時間を監視し、閾値（50 メッセージまたは 5 分）を超えた場合はアラートを発火する。
- 依存先の失敗率が閾値を超えた場合にはサーキットブレーカを開き、カスケード障害を防ぐ。

#### 8.4.2 データ修復・リカバリ機能

運用ツールは Outbox イベント再生、プロジェクション再構築、サーガ再開を安全に行えるようにする。

| 機能 | 説明 | 実行手段 |
| --- | --- | --- |
| `replayOutbox(orderId, fromEventId)` | 注文イベントを再生 | 管理 CLI / ジョブ |
| `rebuildOrderProjection(orderId)` | Redis / マテリアライズドビューを再構築 | RBAC 付き管理 API |
| `restartSaga(orderId)` | サーガをチェックポイントから再開 | 管理 API |
| `forceCompleteShipment(orderId, shipmentId)` | 停滞した配送を解消 | 管理 API / CLI |

```mermaid
flowchart TD
  Detect[Detect discrepancy] --> Identify[Identify affected order]
  Identify --> Choose{Remediation}
  Choose -- Outbox Gap --> ReplayOutbox[Replay Outbox]
  Choose -- Projection Drift --> RebuildProj[Rebuild Projection]
  Choose -- Saga Stalled --> RestartSaga[Restart Saga]
  ReplayOutbox --> Verify[Run checks]
  RebuildProj --> Verify
  RestartSaga --> Verify
  Verify --> Close[Close incident]
```

## 9. 具体的な運用統合シナリオ

### 9.1 ピークシーズンの事前予約リリース

Sales Management は季節商品の発売に合わせた事前予約リリースを調整し、在庫および決済キャプチャを適切なスケジュールで実行する。

#### 9.1.1 事前予約バッチ準備

```mermaid
flowchart TD
  Load[Merchandising uploads preorder batch] --> Validate[Validate inventory commitments]
  Validate --> Schedule[Schedule release job]
  Schedule --> Notify[Notify customers via Notification service]
```

詳細ステップ:

1. マーチャンダイジングが事前予約バッチメタデータをインポートし、Sales が `PREORDER_PENDING` 状態の注文として保持する。
2. Inventory は将来の割当ウィンドウを予約し、将来 TTL を含む `Inventory.Stock.Reserved` イベントで Sales に通知する。
3. Sales は Quartz を用いてリリースジョブをスケジュールし、段階的リリース用のフィーチャーフラグを参照する。
4. Notification サービスが顧客にリマインダと案内を送付する。

#### 9.1.2 事前予約リリース実行

```mermaid
flowchart TD
  ReleaseJob[Quartz release job fires] --> Capture[Request payment capture]
  Capture --> Confirm[Confirm inventory allocation]
  Confirm --> Ship[Trigger shipment creation]
  Ship --> Notify[Emit Order.Order.PreorderReleased]
```

詳細ステップ:

1. スケジュールされたジョブが `releasePreorderBatch` を起動し、注文を `PAYMENT_PENDING` に遷移させる。
2. 決済サービスがオーソリ済み金額をキャプチャし、成功時に Sales は注文を `READY_TO_SHIP` に更新する。
3. Inventory が予約を確定し、倉庫割当を通知する。
4. Delivery サービスが配送を開始し、Sales は `Order.Order.PreorderReleased` および `Order.Order.InventoryAllocated` を発行する。

### 9.2 部分出荷とバックオーダー処理

在庫が限定される場合の部分出荷をサポートし、バックオーダーや調達タスクを生成しつつ顧客への情報提供を継続する。

#### 9.2.1 部分出荷フロー

```mermaid
flowchart TD
  OrderCreated --> AllocationCheck{Inventory available?}
  AllocationCheck -- Partially --> PartialReserve[Reserve available items]
  PartialReserve --> CreateShipment[Create first shipment]
  PartialReserve --> CreateBackorder[Create procurement task]
  CreateBackorder --> VendorNotify[Notify vendor]
  VendorNotify --> AwaitAck[Await vendor acknowledgment]
  AwaitAck --> ReleaseShipment[Ship remaining items]
```

詳細ステップ:

1. Sales が部分数量の `Inventory.Stock.Reserved` を受信する。
2. 利用可能な在庫を持つラインは配送に進み、残りのラインは `Order.Order.BackorderCreated` イベントによって調達が開始される。
3. Procurement サービスがベンダと連携し、想定出荷日を記録する。
4. ベンダ承認後に Sales がラインを更新し、在庫が入荷し次第追加配送をトリガする。

### 9.3 Payment / Support サービスとの連携

返金および返品処理を Payment と Support サービス間で同期させる。

#### 9.3.1 返品後の返金シナリオ

```mermaid
flowchart TD
  SupportReturn[Support approves RMA] --> SalesUpdate[Sales marks items RETURN_PENDING]
  SalesUpdate --> NotifyPayment[Emit Order.Order.RefundInitiated]
  NotifyPayment --> PaymentProcess[Payment service processes refund]
  PaymentProcess --> SalesComplete[Sales updates order status]
  SalesComplete --> NotifyCustomer[Notification sends refund confirmation]
```

詳細ステップ:

1. Support が再入荷可能数量を含む `Return.RMA.Closed` を発行する。
2. Sales がラインを `RETURN_COMPLETED` に更新し、返金額を算出して `Order.Order.RefundInitiated` を発行する。
3. Payment サービスが返金を処理し、将来的には `Payment.Payment.Refunded` イベントを発行して Sales がレジャーを確定する。
4. Notification サービスが顧客に通知し、Analytics が返金メトリクスを更新する。

### 9.4 まとめ

Sales Management は注文作成、決済調整、在庫割当、配送実行、調達、返金をオーケストレーションする。
イベント駆動ワークフローによって下流サービスを同期させ、ピークシーズンでも補償可能で明確な監査性を持つ運用を実現する。

## 10. 並行制御と競合対処

### 10.1 同時リクエスト制御設計

コマンドハンドラは冪等性キーと注文アグリゲートの悲観ロックを使用し、カートや注文単位での重複操作を防止する。
バージョンフィールドによる楽観的ロックで競合更新を検知し、指数バックオフ付きリトライで一時的な競合を解消する。
Redis ベースのレート制限により、単一アカウントや IP からの急速な再送チェックアウトを抑制し、詐欺対策を支援する。
サーガステップは仮想スレッド上で実行され、調達のような長時間処理はチェックポイントを永続化してリカバリ性を高める。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Sales Management | 注文ライフサイクル、サーガオーケストレーション | 悲観/楽観ロック、冪等性キー |
| Inventory Management | 予約状態整合性 | 在庫行ロック、予約イベント発行 |
| Payment Service | オーソリ/キャプチャ | ゲートウェイリトライ、イベント発行 |
| Delivery Service | 配送実行 | 注文イベントを購読し配送更新を発行 |
| Support Service | 返品・返金 | RMA イベント発行、返金イベント受信を期待 |

#### 10.1.2 並行制御実装アプローチ

サーガ操作は状態遷移前に注文アグリゲートロックを取得し、`OptimisticLockingFailureException` 発生時にリトライする。
決済キャプチャのスケジューリングは Redis の分散ロックを使用し、複数 Pod での二重キャプチャを防止する。
キャッシュ更新は Lua スクリプトを用いて、注文状態に基づくカウンタ更新をアトミックに行う。

```mermaid
flowchart TD
  Command[Incoming Command] --> Lock[Acquire order lock]
  Lock --> Mutate[Apply state change]
  Mutate --> Commit{Commit success?}
  Commit -- Yes --> UpdateCache[Refresh projections]
  UpdateCache --> Publish[Append outbox event]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> Lock
```

#### 10.1.3 データベースレベル制御

テーブルには `version` 列とトリガを設け、Before/After ハッシュを含む履歴行を追加して監査を実現する。
部分インデックスでアクティブ注文のクエリを最適化し、履歴データはアーカイブパーティションで管理する。

##### テーブル設計の拡張

`order_header` は `created_at` 月単位でパーティション分割し、アーカイブとクエリ性能を両立する。
マーケティングキャンペーンコードなどのカスタムメタデータ向けに JSONB `attributes` 列を追加し、バリデーションを行う。

```sql
ALTER TABLE order_header
  PARTITION BY RANGE (created_at);

ALTER TABLE order_header
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb,
  ADD COLUMN customer_hash CHAR(64) NOT NULL;
```

##### アトミック更新クエリパターン

状態遷移を一貫化し、二重キャプチャを防止するためのクエリ。

```sql
UPDATE order_payment
   SET status = 'CAPTURED',
       captured_amount = :amount,
       captured_at = NOW(),
       version = version + 1
 WHERE order_id = :orderId
   AND payment_intent_id = :paymentIntentId
   AND status = 'AUTHORIZED';
```

## 11. オブザーバビリティとテレメトリ

### 11.1 構造化ログとトレーシング

- Logback + logstash encoder を用い、`ts`、`level`、`service`、`traceId`、`spanId`、`userHash`、`orderId`、`msg`、`residualRisk` を含む単一行 JSON ログを出力する。
- 顧客 ID やメールは二重ソルト付き SHA-256 でハッシュ化してログ出力し、PII マスキングを徹底する。
- REST と Service Bus 双方向で W3C Trace Context (`traceparent`、`tracestate`) とプラットフォーム `x-correlation-id` を伝搬し、サーガ ULID を MDC に格納してトレースを関連付ける。
- 決済およびチェックアウトフローでは 100% トレースサンプリングを適用し、非クリティカルなプロジェクションは 25% に抑えてストレージコストを管理する。

### 11.2 メトリクスと KPI

Micrometer が以下のドメインメトリクスを Prometheus に公開し、Grafana および Azure Monitor で可視化する。

| メトリクス名 | 種別 | 目的 | 目標 / SLO | 備考 |
| --- | --- | --- | --- | --- |
| `order.checkout.latency.p95` | Timer | チェックアウトのエンドツーエンド遅延 | < 1.2s | チャネル・フィーチャーフラグ別に分割 |
| `order.payment.authorization_failure_rate` | Gauge | ゲートウェイ障害検知 | < 2% / 10 分 | 2% 超でアラート、サーキットブレーカ連動 |
| `order.saga.duration.p95` | Timer | サーガ完了時間 | < 90s | サーガ種別（標準 / 事前予約）タグ |
| `order.saga.failure.count` | Counter | 補償発生追跡 | 基本 0 | 5 件/5 分でアラート |
| `order.inventory.reservation_lag.seconds` | Gauge | 在庫同期遅延検知 | < 5s | イベントタイムスタンプ差分 |
| `order.notification.queue_depth` | Gauge | 下流バックログ監視 | < 50 メッセージ | Service Bus 管理 API から取得 |

遅延劣化分析の例（Azure Monitor クエリ）:

```kusto
traces
| where cloud_RoleName == "sales-management-service"
| where customDimensions.metricName == "order.checkout.latency"
| summarize p95(duration) by bin(timestamp, 5m), customDimensions.channel
| order by timestamp desc
```

### 11.3 ダッシュボードとアラート

- Grafana ダッシュボード `sales-order-lifecycle` でタイマー、DLQ 深度、サーガ状態を関連付け、対応するランブックへのリンクを提供する。
- Azure Monitor アラートルール:
  - `order.checkout.latency.p95` が連続 3 区間で 1.2s を超えた場合 SEV2。
  - `order.payment.authorization_failure_rate` が 10 分平均で 2% 超の場合 SEV1（決済ゲートウェイエスカレーション）。
  - `order.lifecycle.dlq` のメッセージ数が 50 超もしくは滞留 5 分超の場合オンコールに通知。
- アラート注釈に `dashboardUrl`、`runbookUrl`、代表 `traceId` を含め、迅速なトリアージを支援する。

### 11.4 データ品質と分析整合

- Analytics サービスは `Order.Order.*` イベントを消費してコンバージョンファネルを算出し、AsyncAPI 契約テストで後方互換性を保証する。
- 日次の照合ジョブが `order_header` アグリゲートと分析ウェアハウスを比較し、乖離が 0.5% 超の場合 `order.analytics.reconciliation_gap` メトリクスを上げる。
- ダッシュボードやクエリは `docs/observability/` にバージョンタグ付きで文書化し、監査に備える。

## 12. セキュリティとコンプライアンス制御

### 12.1 認証・認可

- REST エンドポイントは Azure Entra ID の JWT (`aud=api://sales`, テナントごとの `iss`) を検証し、`roles` クレームで `customer`、`staff`、`support`、`admin` スコープをチェックする。
- 管理 API（プロジェクション再構築、サーガ再開）には `staff` + `support` ロールの組み合わせと `X-Admin-Reason` ヘッダを要求し、監査ログに記録する。
- Service Bus コンシューマは `order-*` トピックに限定されたマネージド ID で認証し、共有秘密は用いない。

### 12.2 データ保護とプライバシー

- 顧客識別子はソルト付きハッシュ列（`customer_hash`）として保存し、ビジネスレポート用には可逆サロゲートキーを利用する。
- センシティブな決済トークンは永続化せず、Payment サービスの Vault ID 参照のみを格納する。
- PostgreSQL の TDE で保存データを暗号化し、サービス間通信は TLS 1.2 以上を強制する。
- データ分類: `order_header` = `SENSITIVE_ORDER`、`order_history` = `PII`、キャッシュプロジェクション = `PII`（TTL 15 分以下）を適用する。

### 12.3 イベント完全性とシークレット管理

- Outgoing イベントは HMAC-SHA256 で署名し、`X-Event-Key-Id` と `X-Event-Signature` ヘッダを付与する。未知のキー ID は WARN ログとメトリクス (`order.event.signature.mismatch.count`) を増加させて拒否する。
- 署名鍵は 180 日ごとにローテーションし、重複署名期間を設けてコンシューマ検証を維持する。
- シークレットと証明書は Azure Key Vault から取得し、FluxCD と連携してデプロイを更新する。

### 12.4 監査ログと保持

- 各状態遷移で `order_history` に `actor`、`action`、`resource_type`、`resource_id`、`before_hash`、`after_hash`、`trace_id`、`ip` を付加する。
- 監査レコードは 7 年保持し、月次パーティションを Azure Blob にイミュータブルポリシー付きでミラーリングする。
- GDPR/CCPA と整合するよう、顧客属性を匿名化しつつ集計売上統計を保持する。

## 13. テストと品質保証戦略

### 13.1 テストカバレッジマトリクス

| テスト種別 | フォーカス領域 | ツール | 軽減されるリスク |
| --- | --- | --- | --- |
| ユニットテスト | ドメインサービス、サーガ遷移、プロジェクションマッパ | JUnit 5、AssertJ、Mockito | ビジネスルール回帰 |
| コンポーネントテスト | REST コントローラ、メッセージコンシューマ | Spring Boot Test、WebTestClient | 契約回帰、バリデーション欠落 |
| 契約テスト | `Order.*` イベント AsyncAPI、REST Problem+JSON | Spring Cloud Contract、Pact | スキーマドリフト、非互換ペイロード |
| 統合テスト | PostgreSQL + Service Bus（Testcontainers） | Testcontainers、Awaitility | データ整合性、Outbox 配信 |
| 性能テスト | チェックアウト、サーガスループット | k6 (checkout.js)、Gatling | SLO 遵守、リソース飽和 |
| カオステスト | 決済遅延、Service Bus 遅延 | Toxiproxy、Chaos Mesh | リトライ/サーキットブレーカの有効性 |

### 13.2 冪等性と並行性検証

- 再送されたチェックアウト（同じ `Idempotency-Key`）に対し、単一の注文生成と応答ペイロードハッシュの一貫性を統合テストで検証する。
- 決済キャプチャ更新の同時発生を再現し、`HTTP 409` Problem+JSON コンプライアンスとリトライヒントを確認する。
- Outbox 再生テストで少なくとも一度の配信、重複排除、重複による状態変化が発生しないことを確認する。

### 13.3 リリース品質ゲート

- CI が `./mvnw -q -pl :sales-management-service -am test` を実行し、ドメインモジュールのコードカバレッジ 85%以上を要求する。
- PR ごとに OpenAPI Diff と AsyncAPI スキーマ Diff を実行し、失敗時はコンシューマ承認までマージをブロックする。
- OWASP Dependency Check と Snyk スキャンで CVSS 7 以上の脆弱性を 72 時間以内に解決し、例外は `SECURITY_EXCEPTIONS.md` で管理する。
- Pact Broker 検証に合格しない限り本番デプロイを許可せず、自動コメントで契約マトリクスを提示する。

### 13.4 性能とカオス検証の頻度

- 月次で予測ピーク QPS の 1.5 倍を模したロードテストを実施し、`order.checkout.latency.p95` と CPU 使用率 < 70% を確認する。
- 四半期ごとに決済遅延 30% と Service Bus 遅延を注入するカオステストを実施し、結果をインシデントプレイブックに記録して改善項目を backlog 化する。

## 14. 運用ランブックとプレイブック

### 14.1 決済ゲートウェイ劣化（SEV1）

1. `order.payment.authorization_failure_rate` > 2% でアラート発火。
2. オンコールが Grafana パネル `payment-gateway-health` と関連トレースを確認する。
3. 2 分以内に `SAFE_ORDER_PAYMENT_PAUSE` フィーチャーフラグを有効化し、チェックアウトをリトライキューに退避させる。
4. 決済プロバイダに連絡し、インシデント参照を取得してランブックに記録する。
5. 待機中の注文に対して補償が発行されているか DLQ を監視し、ゲートウェイ回復後にバッチリトライを開始する。
6. 事後対応として残留リスクを記録し、サンドボックスでの回帰テストをスケジュールする。

### 14.2 Service Bus バックログ / DLQ 増大（SEV2）

1. DLQ 深度 > 50 またはメッセージ滞留 > 5 分でアラート発火。
2. セキュアツールで DLQ ペイロードを調査し、一時的障害かスキーマエラーかを分類する。
3. 一時的障害であれば Outbox ディスパッチャをスケールアウト（HPA）し、`replayOutbox` スクリプトで再生する。
4. スキーマエラーの場合、根本原因の修正まで `SAFE_ORDER_EVENT_FALLBACK` フィーチャーフラグで互換性シムを有効化する。
5. 関連 `traceId` を含むインシデント記録を更新し、分析照合ジョブのステータスを反映する。

### 14.3 分割配送の停滞（SEV2）

1. `order.saga.duration.p95` 閾値超過とサポートからのエスカレーションで検知。
2. 管理 API `restartSaga(orderId)` で最後のチェックポイントから再開し、在庫予約が有効か確認する。
3. ベンダ応答遅延がある場合は `initiateProcurement` で調達エスカレーションを行う。
4. Notification サービスのテンプレートメッセージを通じて顧客サポートに配送見込みを共有する。

### 14.4 フィーチャーフラグのロールアウトセーフガード

- ロールアウト手順: 1% → 10% → 25% → 50% → 100%。各段階で遅延/エラー閾値（セクション 11.3）を満たすことを条件とする。
- 各段階を `flag rollout` 監査エントリとして記録し、合成トランザクションで検証する。
- ロールバック手順: フラグ無効化（< 1 分）、影響サーガの再生、分析メトリクスの再調整を実施する。
