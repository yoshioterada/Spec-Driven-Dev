# Payment Cart Service 詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

Payment Cart Service は Ski Shop E-commerce Platform におけるショッピングカートのライフサイクル、チェックアウトオーケストレーション、マルチテンダー決済インテントを管理する。
セッションおよびデバイスをまたいだカート内容を追跡し、プロモーション・税額・ロイヤルティポイント利用を評価し、サードパーティゲートウェイ向けの決済オーソリ準備を行う。
チェックアウト時には統合された注文リクエストを組み立て、在庫の予約と連携し、Sales Management による注文生成をトリガする `Cart.Cart.CheckedOut` イベントを発行する。
決済手段の収集、クーポン適用、ポイント残高検証、分割決済計算の一次窓口として機能する一方で、注文状態の管理は Sales Management、在庫所有は Inventory Service に委譲する。

### 1.2 アーキテクチャ原則

- カート状態をセッション親和性のある ULID アグリゲートとして扱い、`Idempotency-Key` ヘッダで冪等更新を強制する。
- CQRS を適用し、書き込み中心のカート変異フローと、ストアフロント/モバイルクライアントが利用する読み取り最適化プロジェクションを分離する。
- 発行するすべての `Cart.*` と `Payment.*` イベントに対してトランザクショナル Outbox を用い、下流伝播の信頼性を維持する。
- 決済ゲートウェイ呼び出しにはジッタ付きリトライ、サーキットブレーカ、補償キャンセルロジックなどのレジリエンスパターンを組み込む。
- ログやイベントでは PAN 代替値をマスキングし、Vault された決済トークンのみを保存することでプライバシーと PCI 境界を徹底する。
- `FEAT_CART_MULTI_TENDER` や `SAFE_CART_FRAUD_SCORE_CHECKOUT` といったフィーチャーフラグ下でマルチテンダーや BNPL 機能を管理し、段階的ロールアウトのテレメトリを確保する。

### 1.3 技術スタック

| 技術項目 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 / ランタイム | Java 21 (LTS) | カート集約、仮想スレッドを活用した決済オーケストレーション |
| フレームワーク | Spring Boot 3.5.6 | REST コントローラ、設定、レジリエンス制御 |
| 永続化 | PostgreSQL 16 (cart スキーマ) | カートアグリゲート、決済インテント、クーポン台帳、Outbox |
| キャッシュ | Redis 7.2 | セッションカート、冪等性キー、一時的なオーソリホールド |
| メッセージング | Azure Service Bus Premium | `Cart.*`・`Payment.*` イベント発行、フラグ/価格イベントの購読 |
| 決済ゲートウェイ SDK | Stripe/Adyen Java SDK（抽象化） | オーソリおよびキャプチャ連携 |
| フィーチャーフラグ | Azure App Configuration | マルチテンダー、詐欺スコアリング、迅速チェックアウトの制御 |
| シークレット | Azure Key Vault + マネージド ID | ゲートウェイ認証情報、HMAC キー、Vault トークンの保管 |
| オブザーバビリティ | OpenTelemetry、Micrometer、Azure Monitor | トレース、メトリクス、構造化ログ |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルド、セキュリティスキャン、デプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

サービスはカート変異とチェックアウト状態を PostgreSQL に永続化しつつ、ドメインイベントを Outbox テーブルにキューイングし、信頼できる発行を担保する。
チェックアウト時には決済オーソリと在庫予約コマンドをオーケストレーションし、Sales Management が注文へ変換する `Cart.Cart.CheckedOut` を発行する。
決済結果は `Payment.*` イベントとして発行され、Sales・Loyalty・Analytics が非同期に反応できる。
フィーチャーフラグ更新、ロイヤルティ調整、クーポン無効化などの受信イベントはキャッシュプロジェクションとカート合計を更新し、ユーザフローをブロックしない。

```mermaid
graph TD
  Storefront[Storefront / Mobile BFF] -->|Cart REST| CartAPI[Payment Cart REST]
  CartAPI --> CartDomain[Cart Aggregates]
  CartDomain --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  CartDomain --> Redis[(Redis Cache)]
  SB --> Sales[Sales Management Service]
  SB --> Inventory[Inventory Management Service]
  SB --> Payment[Payment Gateway Adapter]
  SB --> Loyalty[Loyalty Points Service]
  SB --> Coupon[Coupon Campaign Service]
  PaymentGateway[External Gateway] --> PaymentAdapter[Payment Adapter]
  PaymentAdapter --> CartDomain
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| Payment Cart Service | カート台帳 | アクティブカート、ラインアイテム、価格内訳、テンダー選択 | `cart`、`cart_line`、`cart_totals`、`cart_attribute` |
| Payment Cart Service | 決済インテント台帳 | オーソリ試行、マルチテンダー配分、キャプチャ状態 | `payment_intent`、`payment_allocation`、`payment_audit` |
| Payment Cart Service | クーポン使用台帳 | 適用クーポン、利用回数、検証情報 | `coupon_usage`、`coupon_audit` |
| Payment Cart Service | Outbox ログ | 発行待ちの `Cart.*`・`Payment.*` イベント | `outbox_event` |
| Loyalty Points Service | ポイント台帳 | ポイント残高、利用状況 | `points_ledger`（外部） |
| Coupon Campaign Service | クーポンマスタ | クーポン定義とルール | `coupon_rule`（外部） |
| Inventory Management Service | 予約台帳 | 予約 TTL、在庫状態 | `reservation` テーブル群（外部） |
| Sales Management Service | 注文台帳 | チェックアウト後の権威的な注文 | `order_header`（外部） |

### 2.3 イベント設計

#### 2.3.1 受信イベント（Inbound）

| イベント名 | ソース | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Inventory.Stock.ReservationExpired` | Inventory Management Service | `reservationId`、`cartId`、`reason`、`expireAt` | ユーザセッションへ通知し、保留中のチェックアウトロックを解除、在庫計算を再実行 |
| `Pricing.Coupon.Deactivated` | Coupon Campaign Service | `couponCode`、`reason`、`effectiveAt` | 該当カートからクーポンを除去しテレメトリを発行 |
| `Loyalty.Points.Accrued` | Loyalty Points Service | `userId`、`points`、`source`、`orderId` | UI 向けの予測残高を更新し、カート利用上限を再計算 |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`、`value`、`changedAt` | フィーチャーフラグを更新しチェックアウトフローを切り替え |
| `User.Profile.Updated` | User Management Service | `userId`、`preferredAddress`、`contactHash` | カートの配送先既定値や送料見積を再取得 |
| `Order.Order.Canceled` | Sales Management Service | `orderId`、`cartId`、`reason`、`traceId` | 必要に応じて決済ホールドを解放し、カート関連付けをクリア |
| `Payment.Payment.Refunded` *(将来)* | Payment Service | `paymentIntentId`、`amount`、`reason` | 決済台帳を更新し、マルチテンダー配分を再調整 |

#### 2.3.2 発行イベント（Outbound）

| イベント名 | 送信先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Cart.Cart.Created` | トピック `cart.lifecycle.v1` | `cartId`、`userId`、`channel`、`createdAt` | 新規カート作成時 |
| `Cart.Cart.Updated` | トピック `cart.lifecycle.v1` | `cartId`、`lineChanges[]`、`totals`、`version` | カート変異後 |
| `Cart.Cart.CheckedOut` | トピック `order.checkout.v1` | `cartId`、`checkoutToken`、`lines[]`、`paymentIntentId`、`pointsUsed`、`coupons[]`、`traceId` | チェックアウト成功時 |
| `Payment.Payment.Authorized` | トピック `payment.lifecycle.v1` | `paymentIntentId`、`cartId`、`authorizedAmount`、`currency`、`expiresAt` | ゲートウェイオーソリ成功時 |
| `Payment.Payment.AuthorizationFailed` | トピック `payment.lifecycle.v1` | `paymentIntentId`、`cartId`、`reason`、`errorCode` | オーソリ失敗時 |
| `Payment.Payment.CaptureRequested` | トピック `payment.lifecycle.v1` | `paymentIntentId`、`orderId`、`captureAmount`、`splitAllocations[]` | Sales からキャプチャ要求を受けた後 |
| `Payment.Payment.CaptureFailed` | トピック `payment.lifecycle.v1` | `paymentIntentId`、`orderId`、`reason` | キャプチャ失敗時 |
| `Payment.Payment.Canceled` | トピック `payment.lifecycle.v1` | `paymentIntentId`、`cartId`、`canceledAt`、`reason` | オーソリ破棄時 |
| `Cart.Cart.Abandoned` | トピック `cart.behavior.v1` | `cartId`、`userId`、`lastUpdatedAt`、`items[]` | 放棄検出ジョブ実行時 |
| `Cart.Cart.CouponRejected` | トピック `cart.lifecycle.v1` | `cartId`、`couponCode`、`reason` | クーポン検証失敗時 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

REST コントローラと非同期コンシューマは、カート変異・価格評価・決済連携をオーケストレーションするアプリケーションサービスへ委譲する。
ドメインサービスは価格ルール、クーポン検証、ロイヤルティ利用、フィーチャーフラグ制御下の詐欺チェックをカプセル化する。
リポジトリはアグリゲートを永続化し同一トランザクション内で Outbox にイベントを蓄積し、クエリハンドラは Redis とマテリアライズドビューから派生したカートプロジェクションを提供する。

```mermaid
graph TD
  Controllers[REST Controllers] --> AppServices[Application Services]
  EventConsumers[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> Repositories[Repositories]
  Repositories --> Postgres[(PostgreSQL)]
  DomainServices --> PaymentClient[Payment Gateway Client]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> EventPublisher[Event Publisher]
  QueryControllers[Query Controllers] --> ReadModels[Read Projections]
  ReadModels --> Redis[(Redis Cache)]
```

### 3.2 コンポーネント間インタラクション

カート書き込み操作は同期アダプタまたはキャッシュプロジェクションを通じて価格計算、クーポンサービス、ロイヤルティサービスを呼び出し合計を更新する。
チェックアウトフローは決済オーソリ、在庫予約要求をオーケストレーションし、Sales が消費するチェックアウトイベントを発行する。
クエリエンドポイントはキャッシュプロジェクションを中心に扱い、必要に応じてアグリゲートを参照して UI の応答性を確保する。

```mermaid
graph TD
  Client -->|Add Item| CartWriteAPI
  CartWriteAPI --> PricingCalc[Pricing Calculator]
  CartWriteAPI --> CouponAdapter[Coupon Validation]
  CartWriteAPI --> LoyaltyAdapter[Loyalty Redemption]
  CartWriteAPI --> CartAggregate[Persist Cart]
  CartAggregate --> OutboxEvents
  Client -->|Get Cart| CartQueryAPI
  CartQueryAPI --> RedisCache[Cart Projection]
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

カートアグリゲートはラインアイテム、適用クーポン、ポイント利用、決済インテント、テナントメタデータを保持する。
各エンティティは台帳における変更履歴を保持し、変異ごとの前後ハッシュを記録してイベントソーシングと監査を支援する。

```mermaid
classDiagram
  class Cart {
    +ULID id
    +ULID userId
    +Channel channel
    +CartStatus status
    +Money merchandiseTotal
    +Money discountTotal
    +Money taxTotal
    +Money payableTotal
    +List<CartLine> lines
    +List<CartCoupon> coupons
    +List<CartPayment> payments
    +int version
    +OffsetDateTime createdAt
    +OffsetDateTime updatedAt
  }
  class CartLine {
    +ULID id
    +String sku
    +int quantity
    +Money unitPrice
    +Money extendedPrice
    +String reservationId
    +Map<String,String> attributes
  }
  class CartCoupon {
    +ULID id
    +String couponCode
    +Money discountAmount
    +CouponStatus status
  }
  class CartPayment {
    +ULID id
    +String paymentIntentId
    +PaymentMethod method
    +Money amount
    +PaymentStatus status
    +OffsetDateTime authorizedAt
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  Cart "1" -- "*" CartLine : contains
  Cart "1" -- "*" CartCoupon : applies
  Cart "1" -- "*" CartPayment : allocates
  Cart "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 サービスクラス

サービスクラスはカート作成・変異・チェックアウトオーケストレーション・決済ライフサイクル・価格再計算を調整する。

```mermaid
classDiagram
  class CartCommandService {
    +createCart(CreateCartCommand) Cart
    +addItem(AddItemCommand) Cart
    +updateQuantity(UpdateQuantityCommand) Cart
    +applyCoupon(ApplyCouponCommand) Cart
    +removeItem(RemoveItemCommand) Cart
  }
  class CheckoutService {
    +initiateCheckout(CheckoutCommand) CheckoutResult
    +confirmInventory(InventoryResponseEvent) void
    +handleReservationExpired(ReservationExpiredEvent) void
    +finalizeCheckout(PaymentResult) void
  }
  class PaymentService {
    +authorizePayment(AuthorizePaymentCommand) PaymentResult
    +capturePayment(CapturePaymentCommand) PaymentResult
    +voidPayment(VoidPaymentCommand) void
    +handleGatewayWebhook(GatewayEvent) void
  }
  class PricingService {
    +recalculateTotals(Cart) CartTotals
    +applyPromotions(Cart, PromotionContext) Cart
  }
  CartCommandService --> CartRepository
  CheckoutService --> InventoryGateway
  CheckoutService --> SalesPublisher
  PaymentService --> PaymentGatewayClient
  PricingService --> PricingRuleEngine
```

### 4.2 シーケンス図

#### 4.2.1 Sales Management・Inventory との連携

```mermaid
sequenceDiagram
  participant Client as Storefront
  participant CartSvc as Payment Cart Service
  participant Inventory as Inventory Service
  participant Sales as Sales Management Service

  Client->>CartSvc: POST /api/v1/carts/{cartId}/checkout
  CartSvc->>CartSvc: カート検証・合計再計算・不正検知
  CartSvc->>Inventory: Inventory.Stock.ReserveRequested を発行
  Inventory-->>CartSvc: Inventory.Stock.Reserved
  CartSvc->>CartSvc: カート状態を CHECKOUT_PENDING に更新
  CartSvc->>Sales: Cart.Cart.CheckedOut を発行
  Sales-->>CartSvc: 非同期相関で注文生成を通知
```

#### 4.2.2 決済ゲートウェイ・ロイヤルティサービスとの連携

```mermaid
sequenceDiagram
  participant CartSvc as Payment Cart Service
  participant PaymentGW as Payment Gateway
  participant Loyalty as Loyalty Service

  CartSvc->>Loyalty: ポイント利用 (REST)
  Loyalty-->>CartSvc: 利用確認
  CartSvc->>PaymentGW: 決済オーソリ要求
  PaymentGW-->>CartSvc: オーソリ結果
  CartSvc->>CartSvc: Payment.Payment.Authorized を発行しインテントを永続化
  CartSvc->>Loyalty: 失敗時はロールバックを要求
```

## 5. ER 図設計

スキーマはカートアグリゲート、ラインアイテム、クーポン、決済インテント、監査テーブルを分離し、読み取りプロジェクション向けにマテリアライズドビューを備える。

### 5.1 データベース設計

```mermaid
erDiagram
  CART ||--o{ CART_LINE : contains
  CART ||--o{ CART_COUPON : applies
  CART ||--o{ CART_PAYMENT : allocates
  CART ||--o{ CART_AUDIT : logs
  CART_PAYMENT ||--o{ PAYMENT_ALLOCATION : splits
  CART ||--o{ OUTBOX_EVENT : emits
```

### 5.2 データベース制約・インデックス設計

| テーブル | 制約 / インデックス | 目的 |
| --- | --- | --- |
| `cart` | `PK_cart(id)` | プライマリキー |
| `cart` | `UK_cart_user_channel(user_id, channel)` | チャンネル単位での重複カート防止 |
| `cart` | `IDX_cart_status_updated(status, updated_at)` | 放棄検出 |
| `cart_line` | `IDX_cart_line_cart(cart_id)` | カートごとのライン取得 |
| `cart_line` | `IDX_cart_line_sku(cart_id, sku)` | 更新操作を高速化 |
| `cart_coupon` | `IDX_cart_coupon_code(cart_id, coupon_code)` | クーポン検証 |
| `cart_payment` | `UK_cart_payment_intent(payment_intent_id)` | 決済インテントの一意性 |
| `payment_allocation` | `IDX_payment_allocation_payment(payment_intent_id)` | マルチテンダー参照 |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | ディスパッチャのポーリング効率化 |
| `cart_audit` | `IDX_cart_audit_cart(cart_id)` | 監査タイムライン |

## 6. RESTful API エンドポイント設計

### 6.1 カートコマンド API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts` | 新規カート作成 | ヘッダ: `Idempotency-Key`、ボディ: `channel`、`userId?` | 201 Created（カートサマリ） |
| POST | `/api/v1/carts/{cartId}/items` | カートにアイテム追加 | パス: `cartId`、ボディ: `sku`、`quantity`、`attributes?` | 200 OK（更新済カート） |
| PATCH | `/api/v1/carts/{cartId}/items/{itemId}` | 数量/属性更新 | パス: `cartId`、`itemId`、ボディ: `quantity?`、`attributes?` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/items/{itemId}` | アイテム削除 | パスパラメータ | 204 No Content |
| POST | `/api/v1/carts/{cartId}/coupons` | クーポン適用 | パス: `cartId`、ボディ: `couponCode` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/coupons/{couponCode}` | クーポン削除 | パスパラメータ | 204 No Content |
| POST | `/api/v1/carts/{cartId}/payments` | 決済手段の追加 | パス: `cartId`、ボディ: `method`、`amount`、`token` | 200 OK |
| DELETE | `/api/v1/carts/{cartId}/payments/{paymentId}` | 決済手段の削除 | パスパラメータ | 204 No Content |
| POST | `/api/v1/carts/{cartId}/checkout` | チェックアウト開始 | パス: `cartId`、ボディ: チェックアウトペイロード | 202 Accepted（チェックアウトトークン） |

### 6.2 カートクエリ API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/carts/{cartId}` | カート取得 | パス: `cartId`、クエリ: `expand=lines,coupons,payments?` | 200 OK（カート詳細） |
| GET | `/api/v1/carts` | ユーザ別カート一覧 | クエリ: `userId`、`channel?`、`status?`、`page`、`size` | 200 OK（ページングリスト） |
| GET | `/api/v1/carts/{cartId}/totals` | 価格合計取得 | パス: `cartId` | 200 OK（合計 DTO） |
| GET | `/api/v1/carts/{cartId}/audit` | カート監査履歴 | パス: `cartId`、クエリ: `format=csv\|json?` | 200 OK |

### 6.3 決済インテント API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts/{cartId}/payments/{paymentId}/authorize` | 手動オーソリ実行 | パスパラメータ | 202 Accepted |
| POST | `/api/v1/payments/{paymentIntentId}/capture` | キャプチャ要求 | パス: `paymentIntentId`、ボディ: `amount?`、`orderId` | 202 Accepted |
| POST | `/api/v1/payments/{paymentIntentId}/void` | オーソリ破棄 | パスパラメータ | 202 Accepted |
| GET | `/api/v1/payments/{paymentIntentId}` | 決済状態取得 | パスパラメータ | 200 OK（決済 DTO） |

### 6.4 管理・運用 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/carts/{cartId}/force-expire` | 強制カート期限切れ | パスパラメータ、ボディ: `reason` | 202 Accepted |
| POST | `/api/v1/carts/{cartId}/resend-checkout` | チェックアウトイベント再送 | パスパラメータ | 202 Accepted |
| POST | `/admin/v1/carts/rebuild-projection` | カートプロジェクション再構築 | ボディ: `cartId` | 202 Accepted |
| GET | `/actuator/cart-metrics` | メトリクスエンドポイント | なし | 200 OK（Prometheus） |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 CartCommandResource

カート作成、アイテム操作、クーポン適用、決済配分、チェックアウト開始を扱い、`customer`・`staff`・`support` ロールによる RBAC と冪等性 enforcement を実施する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createCart` | カートアグリゲート作成 | `CreateCartRequest`、ヘッダ | `ResponseEntity<CartSummaryDto>` | チャネルとユーザ上限を検証し、コマンドサービスへ委譲 |
| `addItem` | アイテム追加 | `cartId`、`AddItemRequest` | `ResponseEntity<CartDetailDto>` | 在庫スナップショットを検証し合計を再計算 |
| `applyCoupon` | クーポン適用 | `cartId`、`ApplyCouponRequest` | `ResponseEntity<CartDetailDto>` | クーポンアダプタを呼び再計算、失敗時に拒否理由を返却 |
| `checkout` | チェックアウト開始 | `cartId`、`CheckoutRequest` | `ResponseEntity<CheckoutResponseDto>` | 決済と予約を統括し、チェックアウトイベントを発行 |

#### 7.1.2 CartQueryResource

ストアフロントおよびスタッフコンソール向けにキャッシュプロジェクションを用いた読み取り API を提供し、必要に応じてアグリゲート再構築へフォールバックする。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `getCart` | カート詳細取得 | `cartId`、`expand` | `ResponseEntity<CartDetailDto>` | Redis プロジェクション取得・欠損時にリポジトリ参照 |
| `listCarts` | フィルタ付き一覧 | `userId`、`status`、`page`、`size` | `ResponseEntity<Page<CartSummaryDto>>` | マテリアライズドビューに対するページング |
| `getTotals` | 価格合計取得 | `cartId` | `ResponseEntity<CartTotalsDto>` | 価格エンジンでオンデマンド再計算 |
| `getAuditTrail` | 監査履歴取得 | `cartId`、`format` | `ResponseEntity<Resource>` | 監査テーブルをストリーミング |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 CartApplicationService

カートコマンドフローを調整し、冪等性・検証・価格再計算・イベント発行を保証する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `createCart` | カートアグリゲート作成 | `CreateCartCommand` | `CartResult` | 新規カートを永続化し作成イベントを発行 |
| `mutateCart` | 変異適用 | `MutateCartCommand` | `CartResult` | 個別ハンドラへルーティングし合計を再計算 |
| `applyCoupon` | クーポン適用 | `ApplyCouponCommand` | `CartResult` | クーポンサービスと連携し台帳を更新 |
| `removeCart` | カート失効 | `RemoveCartCommand` | `CartResult` | カートを失効にし、放棄イベントを発行 |

#### 7.2.2 CheckoutOrchestrationService

決済オーソリ、ロイヤルティ利用、在庫予約を調整するチェックアウトワークフローをオーケストレーションする。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `initiateCheckout` | チェックアウト開始 | `CheckoutCommand` | `CheckoutToken` | 準備性を検証し、決済と予約をトリガ |
| `handleInventoryResponse` | 在庫イベント処理 | `InventoryEvent` | `void` | カート状態を更新し Sales へ伝搬 |
| `handlePaymentResult` | 決済イベント処理 | `PaymentEvent` | `void` | チェックアウトを完了しイベント発行 |
| `recoverCheckout` | 失敗回復 | `CheckoutRecoveryCommand` | `void` | サーガを再実行し補償を起動 |

### 7.3 ドメインサービスクラス

#### 7.3.1 PricingDomainService

価格・割引計算をカプセル化し、Pricing サービス契約と一致する税計算・丸めルールを保証する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `calculateTotals` | 合計算出 | `Cart`、`PricingContext` | `CartTotals` | プロモーション・税・丸め規則を適用 |
| `validateCoupon` | クーポン検証 | `Cart`、`CouponRule` | `CouponValidationResult` | 適格性と併用ルールを確認 |
| `applyLoyalty` | ロイヤルティ適用 | `Cart`、`LoyaltyUsage` | `Cart` | ポイント上限を守り残高を更新 |

#### 7.3.2 PaymentDomainService

決済インテントのライフサイクル、マルチテンダー配分、冪等的なオーソリ/キャプチャロジックを扱う。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `authorize` | 決済オーソリ | `PaymentIntent`、`PaymentCommand` | `PaymentResult` | ゲートウェイと連携しホールドを記録 |
| `capture` | 決済キャプチャ | `PaymentIntent`、`CaptureCommand` | `PaymentResult` | キャプチャ期間を遵守し部分キャプチャを処理 |
| `voidIntent` | オーソリ破棄 | `PaymentIntent` | `void` | ホールドを解除しキャンセルイベントを発行 |
| `allocateSplit` | マルチテンダー配分 | `PaymentIntent`、`AllocationCommand` | `PaymentIntent` | ポイント・カード・ギフトカード配分を調整 |

### 7.4 リポジトリクラス

#### 7.4.1 CartRepository

楽観的ロックとパーティショニング対応を備え、アグリゲート永続化とプロジェクション生成を提供する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | カート永続化 | `Cart` | `Cart` | ライン・クーポン・決済をトランザクション内で保存 |
| `findByIdForUpdate` | カートロック取得 | `cartId` | `Optional<Cart>` | `SELECT FOR UPDATE` を使用 |
| `findActiveByUserAndChannel` | カート取得 | `userId`、`channel` | `Optional<Cart>` | 1 ユーザ 1 カート規則を強制 |
| `findSummaryByFilter` | カート一覧 | `CartFilter` | `Page<CartSummaryProjection>` | マテリアライズドビューを利用 |

#### 7.4.2 PaymentIntentRepository

決済インテント永続化を管理し、オーソリ状態とマルチテンダー配分の整合性を保証する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 決済インテント保存 | `PaymentIntent` | `PaymentIntent` | 配分・監査レコードを記録 |
| `findByPaymentIntentId` | ゲートウェイ ID で取得 | `paymentIntentId` | `Optional<PaymentIntent>` | インデックス検索 |
| `findByCartId` | カート別取得 | `cartId` | `List<PaymentIntent>` | 照合用途 |
| `lockForCapture` | キャプチャロック | `paymentIntentId` | `Optional<PaymentIntent>` | 二重キャプチャ防止 |

### 7.5 イベント処理クラス

#### 7.5.1 CartEventConsumer

在庫・クーポン・ロイヤルティ・Sales からのイベントを処理し、カート整合性と補償処理を維持する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onInventoryExpired` | 予約期限切れ対応 | `InventoryExpiredEvent` | `void` | カート状態を更新しクライアントに通知 |
| `onCouponDeactivated` | クーポン無効化対応 | `CouponEvent` | `void` | クーポンを除去し合計を再計算 |
| `onPointsAccrued` | ポイント加算処理 | `PointsEvent` | `void` | 予測残高を更新し UI を刷新 |
| `onOrderCanceled` | 注文キャンセル処理 | `OrderCanceledEvent` | `void` | 決済を解放しカートをリセット |

#### 7.5.2 PaymentEventPublisher

スキーマ準拠と署名ヘッダ、トレース伝搬を保証しながら決済イベントを発行する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント発行 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | キュー済決済イベント発行 | なし | `void` | Outbox を読み込み署名して Service Bus へ送信 |
| `publishAuthorization` | オーソリイベント発行 | `PaymentDomainEvent` | `void` | シリアライズし `traceId` を付与、Outbox を更新 |
| `markPublished` | 発行済みマーキング | `eventId` | `void` | ステータス更新とリトライ回数を記録 |

## 8. 他マイクロサービスとの統合設計

### 8.1 統合アーキテクチャ

Payment Cart Service はクーポン・ロイヤルティ・価格エンジンと同期統合し、Sales・Inventory・Payment・Analytics とは Service Bus トピックを介した非同期連携を行う。
チェックアウトオーケストレーションはサーガを用いて決済オーソリと在庫予約を調整し、いずれかのステップで失敗した場合に補償アクションが実行される。
契約は AsyncAPI スキーマとコンシューマ駆動テストに従い、サービス間の回帰を防ぐ。

```mermaid
sequenceDiagram
  participant Storefront
  participant CartSvc
  participant CouponSvc
  participant LoyaltySvc
  participant PaymentSvc
  participant SalesSvc

  Storefront->>CartSvc: カート変異
  CartSvc->>CouponSvc: クーポン検証 (REST)
  CouponSvc-->>CartSvc: 検証結果
  CartSvc->>LoyaltySvc: ポイント利用 (REST)
  LoyaltySvc-->>CartSvc: 利用結果
  CartSvc->>PaymentSvc: 決済オーソリ (REST/Webhook)
  PaymentSvc-->>CartSvc: オーソリイベント
  CartSvc->>SalesSvc: Cart.Cart.CheckedOut を発行 (Service Bus)
```

統合原則:

1. クライアントリクエスト由来の相関 ID（`traceparent`、`x-correlation-id`）を全 downstream イベントまで伝搬する。
2. Sales・Loyalty・Payment 向けイベントスキーマを契約テストで保証する。
3. 各同期統合では RBAC とトークンスコープを強制し、可能な限りマネージド ID を使用する。
4. 分散トランザクションではなく非同期補償を優先し、イベントでリソースを解放する。
5. 機微データのログ出力を最小化し、識別子はハッシュ化、トークンは暗号化保存して PCI 要件を満たす。

### 8.2 イベント統合フロー

#### 8.2.1 チェックアウトフロー

```mermaid
flowchart TD
  Start[Checkout Request] --> Validate[Validate cart + fraud check]
  Validate --> RedeemPoints[Redeem points]
  RedeemPoints --> AuthorizePayment[Authorize payment]
  AuthorizePayment --> ReserveInventory[Request inventory reservations]
  ReserveInventory --> EmitCheckout[Emit Cart.Cart.CheckedOut]
  EmitCheckout --> AwaitResponses[Await Sales acknowledgement via correlated event]
```

#### 8.2.2 キャンセル・返金フロー

```mermaid
flowchart TD
  Cancel[Order cancellation event] --> VoidPayment[Void or refund payment]
  VoidPayment --> ReleasePoints[Release loyalty redemption]
  ReleasePoints --> UpdateCart[Update cart status]
  UpdateCart --> EmitEvents[Emit Payment.Payment.Canceled]
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序保証

- Outbox エントリはカートアグリゲート単位で追加され、`cartId`・`paymentIntentId` ごとの順序で発行される。
- Service Bus セッションキーに `cartId` を用い、Sales が処理するカートイベントの順序を保持する。
- コンシューマは `eventId` による重複排除と最終処理バージョン追跡でリプレイを防止する。

#### 8.3.2 キャッシュ整合性管理

Redis は `cart:detail:{cartId}` と `cart:list:{userId}:{channel}` キーでカートプロジェクションを保持する。
アグリゲート変異後に即時更新し、整合性維持のための無効化イベントを受け取る。TTL とバージョンスタンプで陳腐化を防ぎ、ミス時には PostgreSQL にフォールバックする。

```mermaid
flowchart TD
  Commit[Cart Mutation Commit] --> UpdateCache[Update Redis Projection]
  UpdateCache --> PublishOutbox[Append Outbox Event]
  PublishOutbox --> ProjectionConsumer[Projection Rebuilder]
  ProjectionConsumer --> Verify[Validate projection state]
```

| フィールド | 更新タイミング | 整合性検証 |
| --- | --- | --- |
| `payableTotal` | 価格再計算後 | プロジェクションとアグリゲートを比較 |
| `paymentStatus` | 決済イベント後 | PaymentIntent レコードと照合 |
| `couponStatus` | クーポン検証後 | クーポン台帳と一致を確認 |

### 8.4 統合エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- 決済ゲートウェイの一時的失敗は指数バックオフ（100ms, 300ms, 700ms）とジッタで最大 3 回リトライし、超過時は DLQ へ送る。
- ロイヤルティ利用失敗時はローカル状態をロールバックし、`Cart.Cart.CouponRejected` 等の補償イベントを発行する。
- クーポンサービス障害には最新検証結果を TTL キャッシュし、カート状態を `VALIDATION_PENDING` として再試行する。
- セキュリティに敏感な失敗（詐欺スコアリング）はデフォルト拒否とし、サポートチームへフラグ付けする。

戦略解説:

- プラットフォームのレジリエンスポリシーと整合し、メトリクス/DLQ 経由で下流が失敗状態を把握できるようにする。
- リトライ閾値超過前に決済インテントを破棄し、二重請求を防止する。
- セキュリティガイドラインに従い、詳細な構造化ログを残しつつ機微なトークンは除外する。

#### 8.4.2 データ修復・リカバリ機能

運用ツールは RBAC で保護された管理エンドポイントを通じてイベント再生、プロジェクション再構築、決済照合作業を安全に実行できる。

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutbox(cartId, fromEventId)` | カートの Outbox イベント再生 | 管理 CLI / ジョブ |
| `rebuildCartProjection(cartId)` | Redis プロジェクション再構築 | 管理 API |
| `reconcilePayment(paymentIntentId)` | ゲートウェイ状態の再取得 | 管理 API |
| `restartCheckoutSaga(cartId)` | チェックアウトサーガ再開 | 管理 API |

```mermaid
flowchart TD
  Detect[Detect inconsistency] --> Classify{Issue type}
  Classify -- Event gap --> Replay[Replay Outbox]
  Classify -- Projection drift --> Rebuild[Rebuild Projection]
  Classify -- Payment mismatch --> Reconcile[Reconcile Payment]
  Classify -- Saga stalled --> RestartSaga[Restart Saga]
  Replay --> Verify[Run validation]
  Rebuild --> Verify
  Reconcile --> Verify
  RestartSaga --> Verify
  Verify --> Close[Close incident]
```

## 9. 具体的な運用統合シナリオ

### 9.1 ピークシーズンのエクスプレスチェックアウト

ピークシーズンに保存済みカート・保存決済トークン・推定配送設定を組み合わせたエクスプレスチェックアウトを提供する。

#### 9.1.1 準備フロー

```mermaid
flowchart TD
  Load[User revisits site] --> FetchCart[Fetch saved cart]
  FetchCart --> Prefill[Prefill shipping + payment]
  Prefill --> FraudCheck[Run fraud/velocity checks]
  FraudCheck --> Ready[Display one-click checkout]
```

詳細ステップ:

1. Redis から保存済みカートプロジェクションと決済トークンを取得する。
2. バッチジョブで最新の価格・税・在庫を適用する。
3. 外部詐欺スコアリングでエクスプレス適格性を判定する。
4. フィーチャーフラグで対象コホートを制御しながらワンクリックチェックアウトを提示する。

#### 9.1.2 実行フロー

```mermaid
flowchart TD
  OneClick[User taps one-click checkout] --> Authorize[Authorize payment]
  Authorize --> Reserve[Reserve inventory]
  Reserve --> EmitCheckout[Emit checkout event]
  EmitCheckout --> Notify[Notify user and Sales]
```

詳細ステップ:

1. トークンの有効性を検証し、必要に応じて再認証する。
2. 保存トークンで即座にオーソリを実施し、成功後に在庫予約へ進む。
3. `Cart.Cart.CheckedOut` と `Payment.Payment.Authorized` を連携発行し、Sales の処理を促す。
4. Notification Service 経由でユーザへ通知し、コンバージョンメトリクスを追跡する。

### 9.2 放棄カート回収キャンペーン

Notification・Analytics と連携して放棄カートを再活性化するマーケティング施策に対応する。

#### 9.2.1 検知とイベント発行

```mermaid
flowchart TD
  Monitor[Abandonment job] --> Identify[Identify stale carts]
  Identify --> EmitEvent[Emit Cart.Cart.Abandoned]
  EmitEvent --> NotifySvc[Notification Service]
```

詳細ステップ:

1. スケジュールジョブが一定期間更新のないカートをスキャンする。
2. カート状態を `ABANDONED` に設定し、パーソナライズ情報付きで `Cart.Cart.Abandoned` を発行する。
3. Notification Service がダイナミックインセンティブを付与したメール/プッシュ通知を送信する。
4. Analytics Service がコンバージョンファネルを更新する。

### 9.3 ポイントとギフトカードを組み合わせたマルチテンダー決済

ポイント・ギフトカード・クレジットカードを組み合わせた複合決済配分を処理する。

```mermaid
flowchart TD
  Start[Checkout Initiated] --> RedeemPoints[Redeem loyalty points]
  RedeemPoints --> ApplyGiftCard[Apply gift card]
  ApplyGiftCard --> AuthorizeCard[Authorize remaining balance]
  AuthorizeCard --> EmitEvents[Emit Payment events]
```

詳細ステップ:

1. Loyalty サービスにポイント利用を要求し、利用エントリをロックする。
2. ストアバリュープロバイダ経由でギフトカードを適用し、新しい配分レコードを生成する。
3. 残額をクレジットカードでオーソリし、成功時に進捗を記録する。
4. 配分内訳付きで `Payment.Payment.Authorized` を発行し、カート台帳を更新する。

### 9.x まとめ

Payment Cart Service はカート永続化、チェックアウトオーケストレーション、決済ライフサイクル、顧客エンゲージメント機能を支え、Sales・Inventory・Loyalty・Coupon・Notification 各サービスと連携するイベント駆動設計によってピークトラフィックでもレジリエンスを確保する。

## 10. 並行制御と競合対処

### 10.1 同時リクエスト制御設計

カート変異エンドポイントはアグリゲートのバージョン管理による楽観的ロックを適用し、`OptimisticLockingFailureException` 発生時に自動リトライを行う。
冪等性キーでチェックアウトの重複実行を防ぎ、Redis 分散ロックで決済キャプチャ操作を保護する。
バックグラウンドジョブはパーティション化スケジューリングでカート期限切れと放棄検知を処理し、競合を最小化する。

#### 10.1.1 責務分離原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Payment Cart Service | カートライフサイクルと決済オーケストレーション | 楽観的ロック、冪等性台帳 |
| Sales Management Service | 注文ライフサイクル | チェックアウトイベントを消費し配送を管理 |
| Inventory Management Service | 予約ライフサイクル | 割当検証・期限切れイベント発行 |
| Loyalty Points Service | ポイント台帳 | 利用・加算処理 |
| Coupon Campaign Service | クーポン検証 | ルール適用と使用制限 |

#### 10.1.2 並行制御実装アプローチ

サーガコーディネータはカートごとに 1 つのチェックアウトサーガのみが動作するよう Redis ロックと永続化されたサーガ状態を利用する。
マルチノード環境では読み取りリクエストをセッション固定しつつ、書き込みリクエストは楽観的ロックで任意ノードにルーティングできる。
決済キャプチャはインテント単位のロックで、Sales による部分配送時の重複キャプチャを防止する。

```mermaid
flowchart TD
  Request[Incoming Mutation] --> AcquireLock[Acquire cart lock (optimistic)]
  AcquireLock --> ApplyChange[Apply change]
  ApplyChange --> Commit{Commit successful?}
  Commit -- Yes --> PublishEvents[Append outbox events]
  PublishEvents --> UpdateCache[Update Redis projection]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> AcquireLock
```

#### 10.1.3 データベースレベル制御

カートおよび決済テーブルは `version` 列とトリガを備え、`cart_audit` にソルト付きハッシュを含む変更エントリを追加して監査を実現する。
`created_at` 月単位のパーティショニングで VACUUM の効率と長期アーカイブを両立する。

##### テーブル拡張

```sql
ALTER TABLE cart
  PARTITION BY RANGE (created_at);

ALTER TABLE cart_payment
  ADD COLUMN fraud_score NUMERIC(5,2) DEFAULT 0 NOT NULL,
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb;
```

##### アトミック更新クエリ

```sql
UPDATE cart
   SET status = :newStatus,
       updated_at = NOW(),
       version = version + 1
 WHERE id = :cartId
   AND version = :expectedVersion;

UPDATE payment_intent
   SET status = 'CAPTURE_REQUESTED',
       capture_amount = :amount,
       updated_at = NOW(),
       version = version + 1
 WHERE payment_intent_id = :paymentIntentId
   AND status IN ('AUTHORIZED', 'PARTIALLY_CAPTURED');
```

## 11. オブザーバビリティとテレメトリ

### 11.1 構造化ログとトレース

- Logback + logstash encoder で `ts`、`level`、`service`、`traceId`、`spanId`、`userHash`、`cartId`、`channel`、`msg` を含む単一行 JSON ログを出力する。
- 顧客識別子と決済トークンは二重ソルト付き SHA-256 でハッシュ化し、PAN や CVV 代替値はログに出さない。
- REST と Service Bus の両方向で W3C Trace Context (`traceparent`、`tracestate`) と `x-correlation-id` を伝搬し、チェックアウトサーガ ULID を MDC に格納する。
- チェックアウトおよび決済オーソリエンドポイントでは 100% トレースサンプリング、変異 API では 25% を維持し、ストレージと診断のバランスを取る。

### 11.2 メトリクスと KPI

Micrometer がドメインメトリクスを Prometheus へ公開し、Grafana や Azure Monitor に可視化する。

| メトリクス名 | 種別 | 目的 | 目標 / SLO | 備考 |
| --- | --- | --- | --- | --- |
| `cart.checkout.latency.p95` | Timer | チェックアウトオーケストレーション遅延 | < 1.0s | チャネル・フィーチャーフラグ別に分割 |
| `payment.authorization.success_rate` | Gauge | ゲートウェイ劣化検知 | > 98% / 10 分 | 98% 未満で SEV1 |
| `cart.abandonment.rate` | Gauge | 放棄率トラッキング | 日次 < 35% | 放棄ジョブ由来 |
| `cart.saga.failure.count` | Counter | チェックアウトサーガ補償監視 | ベースライン 0 | 5 件/5 分でアラート |
| `payment.capture.retry.count` | Counter | キャプチャリトライ検知 | 1 時間あたり < 3 | ゲートウェイ別タグ |
| `cart.event.dispatch.lag.seconds` | Gauge | Outbox から Bus までの遅延 | < 5s | イベント単位で測定 |

Azure Monitor での遅延調査例:

```kusto
traces
| where cloud_RoleName == "payment-cart-service"
| where customDimensions.metricName == "cart.checkout.latency"
| summarize p95(duration) by bin(timestamp, 5m), customDimensions.channel
| order by timestamp desc
```

### 11.3 ダッシュボードとアラート

- Grafana ダッシュボード `cart-checkout-health` でチェックアウト遅延、オーソリ成功率、Outbox 遅延、DLQ 深度を可視化し、セクション 14 のランブックへリンクする。
- Azure Monitor アラート:
  - `cart.checkout.latency.p95` が連続 3 区間で 1.0s を超過 → SEV2。
  - `payment.authorization.success_rate` が 10 分平均で 98% 未満 → SEV1（ゲートウェイと連携）。
  - `order.checkout.dlq.size` > 50 または滞留 5 分超 → SEV2 キュー対応。
- アラート payload に `dashboardUrl`、`runbookUrl`、`traceIdSample`、`featureFlagState` を含め、トリアージを高速化する。

### 11.4 データ品質と分析整合

- Analytics Service は `Cart.*` と `Payment.*` イベントからファネルメトリクスを算出し、AsyncAPI 契約検証でスキーマドリフトを防止する。
- 日次照合ジョブが放棄カート数と分析倉庫を比較し、乖離が 0.5% 超の場合 `cart.analytics.reconciliation_gap` をインクリメントし、運用チケットを発行する。
- 可視化クエリとオーナーシップ情報は `docs/observability/` にセマンティックバージョン付きで文書化する。

## 12. セキュリティとコンプライアンス制御

### 12.1 認証・認可

- REST API は Azure Entra ID JWT (`aud=api://payment-cart`、テナントごとの `iss`) を検証し、`customer`・`staff`・`support` ロールを強制する。
- 管理エンドポイント（プロジェクション再構築、サーガ再開）は `staff` + `support` ロールと `X-Admin-Reason` ヘッダを要求し、監査ログに残す。
- サービス間通信はマネージド ID を用い、ゲートウェイ秘密情報は Azure Key Vault からオンデマンド取得する。

### 12.2 データ保護と PCI 範囲管理

- Vault された決済トークン参照のみを保存し、生カード情報は保持しない。UX で必要な場合のみ下 4 桁をマスク表示し、`cart_payment` にはハッシュ化したサロゲートを保管する。
- `payment_intent` や `cart_attribute` の機微列は Key Vault でローテーションされる暗号鍵を用いて透過的に暗号化する。
- データ分類: カートアグリゲート = `SENSITIVE_ORDER`、決済インテント = `PAYMENT_SCOPE`、キャッシュプロジェクション = `PII`（TTL ≤ 30 分）。
- 外部・内部全ての統合で TLS 1.2+ を強制し、対応可能な決済ゲートウェイには mTLS を適用する。

### 12.3 イベント完全性と秘密情報ローテーション

- 発行イベントに HMAC-SHA256 署名を付与し、`X-Event-Key-Id` と `X-Event-Signature` ヘッダを添える。未知のキー ID は WARN ログと `cart.event.signature.mismatch.count` を増加させて拒否する。
- 署名キーは 180 日ごとにローテーションし、二重署名期間を設けてコンシューマ停止を避ける。ローテーション計画はセキュリティカレンダーに記録する。
- FluxCD と連携し、Key Vault 秘密が更新された際に Pod を自動再起動させる。

### 12.4 監査ログと保持

- `cart_audit` テーブルは `actor`、`action`、`resource_id`、`before_hash`、`after_hash`、`trace_id`、`ip` を記録し、保持期間は 7 年。月次パーティションを不変設定つき Azure Blob へアーカイブする。
- GDPR/CCPA 削除フローは顧客属性を匿名化しつつ合計財務指標を保持し、下流プロジェクションへイベント通知する。
- 詐欺調査ツールは RBAC で監査パーティションを参照し、アクセスログを四半期レビューする。

## 13. テストと品質保証戦略

### 13.1 テストカバレッジマトリクス

| テスト種別 | フォーカス領域 | ツール | 軽減するリスク |
| --- | --- | --- | --- |
| ユニットテスト | 価格・クーポン・ロイヤルティ・決済ドメインロジック | JUnit 5、AssertJ、Mockito | ビジネスルール回帰 |
| コンポーネントテスト | REST コントローラ、メッセージコンシューマ | Spring Boot Test、WebTestClient、Testcontainers (Redis) | 契約逸脱、バリデーション欠落 |
| 契約テスト | `Cart.*` / `Payment.*` の AsyncAPI、REST Problem+JSON | Spring Cloud Contract、Pact | スキーマ非互換 |
| 統合テスト | PostgreSQL・Redis・決済ゲートウェイスタブを用いたチェックアウトサーガ | Testcontainers、WireMock | データ整合性、サーガ調整 |
| 性能テスト | チェックアウト遅延、Outbox スループット | k6 (checkout.js)、Gatling | ピーク時の SLO 遵守 |
| カオステスト | 決済ゲートウェイ遅延、クーポンサービス障害 | Toxiproxy、Chaos Mesh | リトライ/サーキットブレーカ網羅 |

### 13.2 冪等性・並行性検証

- 重複 `Idempotency-Key` を用いる統合テストで、単一チェックアウト実行と応答ハッシュ一致を検証する。
- 決済キャプチャの同時実行シナリオを再現し、`HTTP 409` Problem+JSON とリトライヒントの正しさを確認する。
- Outbox 再生テストで、`Cart.*`・`Payment.*` イベントにおける少なくとも一度の配信、重複排除、重複状態変異が発生しないことを確認する。

### 13.3 リリース品質ゲート

- CI は `./mvnw -q -pl :payment-cart-service -am test` を実行し、ドメインモジュールのカバレッジ 85%以上を要求する。
- OpenAPI と AsyncAPI の差分がマージをゲートし、失敗時はコンシューマ承認を必須とする。
- OWASP Dependency Check、Snyk、Trivy を適用し、CVSS 7 以上は 72 時間以内に是正、例外は `SECURITY_EXCEPTIONS.md` で追跡する。
- Pact Broker 検証が完了するまで本番デプロイを許可せず、検証マトリクスを PR コメントに公開する。

### 13.4 性能・カオス検証の頻度

- 月次ロードテストで予測ピークの 1.5 倍トラフィックを再現し、`cart.checkout.latency.p95` < 1.0s、CPU < 70% を確認する。
- 四半期ごとに決済遅延 30% とクーポンサービス停止を注入するカオステストを実施し、結果をインシデントプレイブックへ記録して改善項目を backlog 化する。

## 14. 運用ランブックとプレイブック

### 14.1 決済ゲートウェイ劣化（SEV1）

1. アラート（`payment.authorization.success_rate` < 98%）が発火。
2. オンコールが Grafana `payment-gateway-health` と関連トレースを確認する。
3. 2 分以内に `SAFE_CART_FRAUD_SCORE_CHECKOUT` を有効化し、チェックアウトをキューへ退避して二重オーソリを防ぐ。
4. ゲートウェイプロバイダと調整し、インシデント参照と暫定閾値を記録する。
5. DLQ 深度を監視し、`reconcilePayment` エンドポイントで古いオーソリを無効化、回復後にチェックアウトメッセージを再生する。
6. 残留リスクを記録し、ゲートウェイサンドボックスでの回帰テストを予定してインシデントをクローズする。

### 14.2 クーポンサービス障害（SEV2）

1. `cart.saga.failure.count` の急増がクーポン検証エラーとしてタグ付けされアラート発火。
2. フィーチャーフラグ `SAFE_CART_COUPON_CACHE` を有効化し、最新ルールキャッシュを活用する。
3. ストアフロント UI に部分的劣化を通知し、クーポン遅延警告バナーを表示する。
4. 失敗した検証を再試行キューに積み、キャンペーンオーナーへ通知、サービス復旧後に台帳を照合する。

### 14.3 ロイヤルティ利用不整合（SEV2）

1. 照合ジョブが `cart.analytics.reconciliation_gap` を発火させて検知。
2. `reconcilePayment` とロイヤルティロールバックスクリプトを実行し、ミスマッチを是正する。
3. Loyalty サービスオーナーへ影響 `cartId` の一覧を監査ログから共有する。
4. 補正後に `Cart.Cart.Updated` を発行し、プロジェクションを最新化する。

### 14.4 フィーチャーフラグのロールアウトセーフガード

- ロールアウト手順: 1% → 10% → 25% → 50% → 100%。各段階でセクション 11.2 の遅延・オーソリメトリクスが閾値内であることが条件。
- 各ステップをフラグ監査イベントとして記録し、エクスプレスチェックアウト・マルチテンダー・詐欺フローの合成トランザクションで検証する。
- ロールバックは 1 分以内にフラグ無効化、影響サーガの再実行、分析ファネルの再調整を行う。
