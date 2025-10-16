# クーポンサービス詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

クーポンサービスは、スキーショップ EC プラットフォームにおけるクーポンとキャンペーンのライフサイクル管理を統括する。
クーポン発行、併用・適格性ルールの強制、利用状況の追跡、キャンペーン成果の照合を担う。
ストアフロント、Payment Cart、Support 向けにプロモーションの正準ルールエンジンを所有し、決定的な評価と監査可能性を保証する。
発行・検証・利用 API を提供しつつ、キャンペーンイベントを公開して Loyalty、Analytics、Notification ドメインへ通知する。
価格計算、ロイヤルティポイント台帳調整、注文ライフサイクル調整は本サービスの責務外であり、それぞれ Pricing Promotion、Point、Sales サービスが担当する。

### 1.2 アーキテクチャ原則

- バージョン管理された定義を備えるルール駆動型プロモーションエンジンを維持し、後方互換な更新と決定的評価を両立させる。
- CQRS を適用し、変化系ワークフロー（発行・利用・失効）と、チェックアウトフローで必要な大量検証クエリを分離する。
- `Campaign.*` イベントをトランザクションアウトボックスとスキーマレジストリ検証で少なくとも 1 回確実に伝搬する。
- ハッシュ化された識別子、レート制限、機能フラグ（`SAFE_COUPON_FRAUD_LOCK`）でプライバシーと不正防止を徹底し、リスクの高いキャンペーンを迅速に隔離する。
- Payment Cart、Point、Notification との連携ではバルクヘッド、ジッター付きリトライ、サーキットブレーカーなどのレジリエンスパターンを活用し、割引濫用を避けるためフェイルセーフを徹底する。
- 利用レイテンシ、ルール評価成功率、エラー分布を計測できる可観測性を備え、迅速なインシデント対応を可能にする。

### 1.3 テクノロジースタック

| 技術項目 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 & ランタイム | Java 21 (LTS) | ルールエンジン実行、バッチ処理 |
| フレームワーク | Spring Boot 3.5.6 | REST API、設定、Actuator |
| ルールエンジン | Drools 8 (組み込み) | バージョン管理されたクーポンルール評価 |
| 永続化 | PostgreSQL 16 (coupon スキーマ) | クーポン定義、キャンペーンメタデータ、利用台帳、アウトボックス |
| キャッシュ | Redis 7.2 | ホットルールキャッシュ、レート制限、冪等トークン |
| メッセージング | Azure Service Bus Premium | `Campaign.*` イベントの公開、ロイヤルティ／決済イベントの取得 |
| スケジューラ | Spring Batch + Quartz | キャンペーン開始・終了ジョブ、利用照合 |
| 機能フラグ | Azure App Configuration | 実験的キャンペーンと不正検知トグルを制御 |
| シークレット | Azure Key Vault + マネージド ID | 署名鍵・暗号鍵の保護 |
| 可観測性 | OpenTelemetry, Micrometer, Azure Monitor | メトリクス、トレース、構造化ログ |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | ビルド、セキュリティスキャン、ブルー/グリーンデプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

クーポンサービスは REST と Service Bus の両チャネルでキャンペーン設定更新、ロイヤルティトリガ、チェックアウト検証を取り込む。
コマンドはルール定義と台帳更新を永続化すると同時に `Campaign.*` イベントをアウトボックスへエンキューし、後続で公開する。
Payment Cart、Point、Notification、Analytics などのコンシューマは、これらのイベントを基に適格性同期、残高更新、顧客コミュニケーションを実施する。
キャッシングと CQRS 投影、ルール変更時の増分キャッシュ無効化で、チェックアウト時のルール評価を低レイテンシに保つ。

```mermaid
graph TD
  AdminUI[Marketing Admin UI] -->|REST| CouponAPI[Coupon Service API]
  CouponAPI --> RuleStore[Rule Repository]
  CouponAPI --> Outbox[Outbox Table]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> CartSvc[Payment Cart Service]
  SB --> PointSvc[Point Service]
  SB --> NotificationSvc[Notification Service]
  SB --> AnalyticsSvc[Analytics Service]
  RuleStore --> Redis[(Redis Rule Cache)]
  BatchJobs[Quartz Jobs] --> RuleStore
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| Coupon Service | キャンペーン台帳 | キャンペーンメタデータ、適格期間、予算 | `campaign`, `campaign_budget`, `campaign_flag` |
| Coupon Service | クーポン台帳 | 発行クーポン、ステータス、顧客紐付け | `coupon`, `coupon_customer`, `coupon_redemption` |
| Coupon Service | ルールリポジトリ | ルール定義、併用マトリクス | `coupon_rule`, `coupon_rule_version` |
| Coupon Service | アウトボックスログ | 保留中の `Campaign.*` イベント | `outbox_event` |
| Payment Cart Service | カート台帳 | チェックアウト金額へのクーポン適用 | `cart_coupon`（外部参照） |
| Point Service | ロイヤルティ台帳 | キャンペーン付与ボーナスポイントへの反応 | `points_journal`（外部参照） |
| Notification Service | メッセージキュー | キャンペーンメール・リマインダー送信 | Notification ストレージ |
| Analytics Service | キャンペーン成果データ | ROI 追跡向け集計メトリクス | Synapse テーブル |

### 2.3 イベント設計

#### 2.3.1 受信イベント（Incoming Events）

| イベント名 | 送信元 | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Pricing.Coupon.RuleUpdated` | Pricing Promotion Service | `ruleId`, `version`, `effectiveAt`, `payload` | ルール定義を取り込み、キャッシュ更新 |
| `Loyalty.Points.Accrued` | Point Service | `customerId`, `points`, `campaignId?` | キャンペーン利用メトリクスを調整し倍率レビューをトリガ |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`, `customerId`, `appliedCoupons`, `orderId?` | 利用確定を記録し台帳に反映 |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `customerId`, `appliedCoupons` | 利用を反転し予算を復元 |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value` | キャンペーンのロールアウトパラメータを調整 |
| `Notification.Message.Delivered` | Notification Service | `campaignId`, `channel`, `timestamp` | キャンペーン到達メトリクスを更新 |

#### 2.3.2 発行イベント（Outgoing Events）

| イベント名 | 送信先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Campaign.Coupon.Issued` | Topic `campaign.lifecycle.v1` | `couponId`, `campaignId`, `customerId`, `expiresAt`, `metadata` | 発行トランザクション完了後 |
| `Campaign.Coupon.Assigned` | Topic `campaign.assignment.v1` | `assignmentId`, `customerId`, `segment`, `traceId` | セグメント割当時 |
| `Campaign.Coupon.Redeemed` | Topic `campaign.redemption.v1` | `couponId`, `orderId`, `customerId`, `discountValue`, `balanceRemaining` | 利用記録後 |
| `Campaign.Coupon.Revoked` | Topic `campaign.redemption.v1` | `couponId`, `reason`, `customerId`, `orderId?` | クーポン無効化・返金時 |
| `Campaign.Coupon.Expired` | Topic `campaign.lifecycle.v1` | `couponId`, `campaignId`, `expiredAt`, `budgetRestored` | 失効バッチ完了後 |
| `Campaign.Budget.Depleted` | Topic `campaign.alerts.v1` | `campaignId`, `remainingBudget`, `threshold`, `actionRequired` | 予算閾値超過時 |
| `Campaign.Rule.Versioned` | Topic `campaign.rules.v1` | `ruleId`, `version`, `checksum`, `effectiveWindow` | ルール新版有効化時 |
| `Campaign.Campaign.PerformanceUpdated` | Topic `campaign.analytics.v1` | `campaignId`, `metrics`, `period` | 定期集計後 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

コマンドコントローラとイベントコンシューマが、ルールライフサイクル、クーポン発行、利用会計、予算統制を担うアプリケーションサービスを駆動する。
ドメインサービスはルール評価ロジック、予算チェック、併用制御をカプセル化し、リポジトリが集約を永続化してアウトボックスを追記する。
クエリコントローラは Redis とマテリアライズドビューを活用し、高負荷読み取り向けにキャッシュされたルール投影とキャンペーン分析データを提供する。

```mermaid
graph TD
  CommandController[Command REST Controllers] --> AppServices[Application Services]
  EventConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> RuleRepository[Rule Repository]
  DomainServices --> CouponRepository[Coupon Repository]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  QueryController[Query REST Controllers] --> ReadProjections[Read Projections]
  ReadProjections --> RedisCache[(Redis Cache)]
```

### 3.2 コンポーネント間インタラクション

クーポンサービスはマーケティング管理者と Payment Cart 検証向けに REST API を公開する。
チェックアウトおよびロイヤルティイベントを取り込み、利用確定をオーケストレーションし、発行・利用・失効イベントを外部サービスへ通知する。

```mermaid
graph TD
  MarketingAdmin -->|Create Campaign| CouponSvc
  CouponSvc -->|Campaign.Coupon.Issued| NotificationSvc
  CartSvc -->|Validate / Redeem| CouponSvc
  CouponSvc -->|Campaign.Coupon.Redeemed| PointSvc
  SalesSvc -->|Order Canceled| CouponSvc
  CouponSvc -->|Campaign.Budget.Depleted| AnalyticsSvc
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

クーポン関連エンティティはキャンペーンメタデータ、発行記録、利用台帳、予算トラッキングを表現する。

```mermaid
classDiagram
  class Campaign {
    +ULID id
    +String name
    +CampaignType type
    +CampaignStatus status
    +OffsetDateTime startAt
    +OffsetDateTime endAt
    +Money budget
    +Money budgetConsumed
    +int maxRedemptions
    +String createdBy
    +OffsetDateTime createdAt
  }
  class Coupon {
    +ULID id
    +ULID campaignId
    +CouponType type
    +CouponStatus status
    +OffsetDateTime issuedAt
    +OffsetDateTime expiresAt
    +String codeHash
    +String metadata
  }
  class CouponCustomer {
    +ULID couponId
    +ULID customerId
    +OffsetDateTime assignedAt
    +CouponAssignmentStatus status
  }
  class CouponRedemption {
    +ULID id
    +ULID couponId
    +ULID orderId
    +ULID customerId
    +Money discountValue
    +OffsetDateTime redeemedAt
    +RedemptionStatus status
  }
  class RuleVersion {
    +ULID id
    +ULID ruleId
    +int version
    +String droolsDsl
    +OffsetDateTime effectiveFrom
    +OffsetDateTime effectiveTo
    +String checksum
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  Campaign "1" o-- "*" Coupon : contains
  Coupon "1" o-- "*" CouponRedemption : tracks
  Coupon "1" o-- "*" CouponCustomer : assigns
  Campaign "1" o-- "*" RuleVersion : governs
  Campaign "1" o-- "*" OutboxEvent : emits
```

#### 4.1.2 サービスクラス

サービスはルールライフサイクル、クーポン発行、検証、利用会計をオーケストレーションする。

```mermaid
classDiagram
  class CampaignService {
    +createCampaign(CreateCampaignCommand) CampaignResult
    +updateCampaign(UpdateCampaignCommand) CampaignResult
    +activateCampaign(ActivateCampaignCommand) CampaignResult
    +deactivateCampaign(DeactivateCampaignCommand) CampaignResult
  }
  class CouponService {
    +issueCoupon(IssueCouponCommand) CouponResult
    +assignCoupon(AssignCouponCommand) AssignmentResult
    +redeemCoupon(RedeemCouponCommand) RedemptionResult
    +revokeCoupon(RevokeCouponCommand) RedemptionResult
  }
  class RuleService {
    +publishRule(PublishRuleCommand) RuleVersion
    +evaluateRule(EvaluateRuleCommand) RuleEvaluation
    +invalidateRule(InvalidateRuleCommand) void
  }
  class BudgetService {
    +reserveBudget(ReserveBudgetCommand) BudgetReservation
    +releaseBudget(ReleaseBudgetCommand) void
    +checkBudget(BudgetCheckCommand) BudgetStatus
  }
  class OutboxPublisher {
    +publishPendingEvents() void
    +publishEvent(CampaignDomainEvent) void
  }
  CampaignService --> CampaignRepository
  CouponService --> CouponRepository
  RuleService --> RuleRepository
  BudgetService --> CampaignRepository
  CouponService --> BudgetService
  OutboxPublisher --> OutboxRepository
```

### 4.2 シーケンス図

#### 4.2.1 キャンペーン作成とルール公開

```mermaid
sequenceDiagram
  participant Admin as Marketing Admin
  participant Coupon as Coupon Service
  participant RuleRepo as Rule Repository
  participant Outbox as Outbox Dispatcher

  Admin->>Coupon: POST /api/v1/campaigns
  Coupon->>Coupon: リクエスト検証・キャンペーン作成
  Coupon->>RuleRepo: ルールバージョン保存
  Coupon->>Outbox: Campaign.Rule.Versioned をキュー投入
  Outbox->>ServiceBus: イベント公開
```

#### 4.2.2 チェックアウトにおける Payment Cart との連携

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Coupon as Coupon Service
  participant Points as Point Service

  Cart->>Coupon: POST /api/v1/coupons/validate
  Coupon->>Coupon: ルール評価・予算仮確保
  Coupon->>Cart: 検証応答（適格性・割引額）
  Cart-->>Coupon: Cart.Cart.CheckedOut イベント
  Coupon->>Coupon: 利用記録・台帳更新
  Coupon->>Points: Campaign.Coupon.Redeemed イベント（ボーナス適格性）
```

## 5. ER 図設計

キャンペーンメタデータとクーポン発行・利用台帳を分離し、監査と高速クエリを両立したスキーマを構築する。

### 5.1 データベース設計

```mermaid
erDiagram
  CAMPAIGN ||--o{ COUPON : contains
  COUPON ||--o{ COUPON_CUSTOMER : assigned_to
  COUPON ||--o{ COUPON_REDEMPTION : redeemed_by
  CAMPAIGN ||--o{ RULE_VERSION : governed_by
  CAMPAIGN ||--o{ OUTBOX_EVENT : emits
  COUPON ||--o{ BUDGET_RESERVATION : tracks
```

### 5.2 データベース制約とインデックス設計

| テーブル | 制約 / インデックス | 目的 |
| --- | --- | --- |
| `campaign` | `PK_campaign(id)` | キャンペーン識別 |
| `campaign` | `IDX_campaign_status(status, start_at, end_at)` | 有効化クエリ |
| `coupon` | `PK_coupon(id)` | クーポン識別 |
| `coupon` | `IDX_coupon_code_hash(code_hash)` | コード検索 |
| `coupon_customer` | `PK_coupon_customer(coupon_id, customer_id)` | 一意紐付け強制 |
| `coupon_customer` | `IDX_coupon_customer_status(status)` | セグメント検索 |
| `coupon_redemption` | `PK_coupon_redemption(id)` | 利用台帳 |
| `coupon_redemption` | `IDX_coupon_redemption_order(order_id)` | 照合 |
| `rule_version` | `PK_rule_version(id)` | ルールバージョン識別 |
| `rule_version` | `IDX_rule_version_active(rule_id, effective_from, effective_to)` | バージョン選択 |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | ディスパッチ効率 |
| `budget_reservation` | `IDX_budget_reservation_campaign(campaign_id)` | 予算追跡 |

## 6. RESTful API 設計

### 6.1 キャンペーン管理 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/campaigns` | ルール付きキャンペーン作成 | ボディ: `name`, `type`, `budget`, `rules`, `schedule` | 201 Created（キャンペーン DTO） |
| PATCH | `/api/v1/campaigns/{campaignId}` | キャンペーン属性更新 | パス: `campaignId`, ボディ: 部分項目 | 200 OK（更新済 DTO） |
| POST | `/api/v1/campaigns/{campaignId}/activate` | キャンペーン有効化 | パス: `campaignId` | 202 Accepted |
| POST | `/api/v1/campaigns/{campaignId}/deactivate` | キャンペーン無効化 | パス: `campaignId`, ボディ: `reason?` | 202 Accepted |
| POST | `/api/v1/campaigns/{campaignId}/rules` | ルールバージョン公開 | パス: `campaignId`, ボディ: `ruleDsl`, `effectiveFrom`, `effectiveTo` | 201 Created |
| GET | `/api/v1/campaigns` | キャンペーン一覧 | クエリ: `status?`, `type?`, `page`, `size` | 200 OK（ページング一覧） |

### 6.2 クーポン発行・検証 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/coupons` | クーポン発行 | ボディ: `campaignId`, `customerId?`, `segment?`, `metadata?` | 201 Created（クーポン DTO） |
| POST | `/api/v1/coupons/{couponId}/assign` | クーポンを顧客へ割当 | パス: `couponId`, ボディ: `customerId` | 202 Accepted |
| POST | `/api/v1/coupons/validate` | カート向けクーポン検証 | ボディ: `couponCode`, `customerId`, `cartSummary` | 200 OK（検証結果） |
| POST | `/api/v1/coupons/{couponId}/redeem` | クーポン利用 | パス: `couponId`, ボディ: `orderId`, `discountValue`, `cartHash` | 202 Accepted |
| POST | `/api/v1/coupons/{couponId}/revoke` | クーポン失効 | パス: `couponId`, ボディ: `reason` | 202 Accepted |
| GET | `/api/v1/coupons/{couponId}` | クーポン詳細取得 | パス: `couponId` | 200 OK（クーポン DTO） |

### 6.3 運用・分析 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/coupons/{couponId}/redemptions` | 利用履歴取得 | パス: `couponId`, クエリ: `page`, `size` | 200 OK（ページング利用履歴） |
| GET | `/api/v1/campaigns/{campaignId}/metrics` | キャンペーン指標取得 | パス: `campaignId`, クエリ: `period?` | 200 OK（メトリクス DTO） |
| POST | `/admin/v1/coupons/rebuild-cache` | ルールキャッシュ再構築 | ボディ: `campaignId?` | 202 Accepted |
| POST | `/admin/v1/coupons/replay-outbox` | アウトボックス再送 | ボディ: `campaignId?`, `fromEventId?` | 202 Accepted |
| POST | `/actuator/coupon-metrics` | クーポン固有メトリクス | なし | 200 OK（Prometheus） |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 CampaignResource

`marketing_admin`、`support` などの RBAC 制約と、冪等性を確保したキャンペーンライフサイクル操作を提供する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createCampaign` | キャンペーン作成 | `CreateCampaignRequest` | `ResponseEntity<CampaignDto>` | 予算を検証し、キャンペーン永続化・ルール版をキュー投入 |
| `updateCampaign` | キャンペーン更新 | `campaignId`, `UpdateCampaignRequest` | `ResponseEntity<CampaignDto>` | 部分更新を適用し監査ログ記録 |
| `activateCampaign` | キャンペーン有効化 | `campaignId` | `ResponseEntity<Void>` | ステータスを Active にし、開始ジョブをスケジュール |
| `deactivateCampaign` | キャンペーン無効化 | `campaignId`, `reason` | `ResponseEntity<Void>` | キャンペーン停止、失効イベント発行 |
| `publishRule` | ルール公開 | `campaignId`, `PublishRuleRequest` | `ResponseEntity<RuleVersionDto>` | ルール保存、キャッシュウォームアップ |

#### 7.1.2 CouponResource

不正対策のスロットリングと冪等性を備えた発行・検証・利用・失効エンドポイントを提供する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `issueCoupon` | クーポン発行 | `IssueCouponRequest` | `ResponseEntity<CouponDto>` | ULID 生成、コードハッシュ化、台帳保存、発行イベント発行 |
| `assignCoupon` | クーポン割当 | `couponId`, `AssignCouponRequest` | `ResponseEntity<Void>` | 顧客へ紐付けしキャッシュ更新 |
| `validateCoupon` | クーポン検証 | `ValidateCouponRequest` | `ResponseEntity<ValidationResultDto>` | Drools で評価し予算仮確保 |
| `redeemCoupon` | クーポン利用 | `couponId`, `RedeemCouponRequest` | `ResponseEntity<Void>` | 利用確定・台帳更新・イベント発行 |
| `revokeCoupon` | クーポン無効化 | `couponId`, `RevokeCouponRequest` | `ResponseEntity<Void>` | 利用反転・予算復元 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 CampaignApplicationService

キャンペーン作成・有効化・無効化・ルール公開を調整し、ビジネス不変条件をカプセル化する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `createCampaign` | キャンペーン集約作成 | `CreateCampaignCommand` | `CampaignResult` | スケジュールと予算を検証しドメインオブジェクト生成 |
| `updateCampaign` | 更新適用 | `UpdateCampaignCommand` | `CampaignResult` | 部分更新と監査ログを処理 |
| `activateCampaign` | 有効化処理 | `ActivateCampaignCommand` | `CampaignResult` | 前提条件チェック・有効化イベント発火 |
| `deactivateCampaign` | 無効化処理 | `DeactivateCampaignCommand` | `CampaignResult` | キャンペーン停止・失効キュー投入 |
| `publishRule` | ルール版公開 | `PublishRuleCommand` | `RuleVersionResult` | ルール DSL 保存、キャッシュ更新、アウトボックス記録 |

#### 7.2.2 CouponApplicationService

クーポン発行・割当・検証・利用を管理し、予算とルールチェックを調整する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `issueCoupon` | クーポン発行 | `IssueCouponCommand` | `CouponResult` | クーポン生成、予算仮押さえ |
| `assignCoupon` | クーポン割当 | `AssignCouponCommand` | `AssignmentResult` | 顧客紐付け、キャッシュ更新 |
| `validateCoupon` | クーポン検証 | `ValidateCouponCommand` | `ValidationResult` | ルール評価・併用チェック |
| `redeemCoupon` | クーポン利用 | `RedeemCouponCommand` | `RedemptionResult` | 利用確定・台帳書き込み |
| `revokeCoupon` | クーポン失効 | `RevokeCouponCommand` | `RedemptionResult` | 台帳反転・予算調整 |

#### 7.2.3 AnalyticsApplicationService

キャンペーン指標の集計とレポートを提供する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `aggregateMetrics` | 指標集計 | `AggregateMetricsCommand` | `CampaignMetrics` | 定期集計を実施し分析イベント発行 |
| `fetchMetrics` | 指標取得 | `FetchMetricsQuery` | `CampaignMetrics` | マテリアライズドビューから取得 |

### 7.3 ドメインサービスクラス

#### 7.3.1 RuleEvaluationDomainService

Drools、コンテキストデータ、機能フラグを統合したルール評価ロジックをカプセル化する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `evaluate` | ルール評価 | `RuleEvaluationContext` | `RuleEvaluationResult` | DSL を実行し併用制御、割引額を返却 |
| `loadRule` | ルール読み込み | `ruleId`, `version` | `RuleDefinition` | ルール取得・チェックサム検証 |
| `invalidateCache` | キャッシュ無効化 | `ruleId` | `void` | Redis をフラッシュし再構築 |

#### 7.3.2 BudgetDomainService

予算制約と閾値通知を徹底する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `reserve` | 予算仮押さえ | `BudgetReservationRequest` | `BudgetReservation` | 仮予算を差し引き閾値を確認 |
| `release` | 予算解放 | `BudgetReleaseRequest` | `void` | 反転時に予算を戻す |
| `checkDepletion` | 枯渇チェック | `Campaign` | `BudgetStatus` | アラート要否を判定 |

### 7.4 リポジトリクラス

#### 7.4.1 CampaignRepository

バージョン管理とスケジュールクエリを備えたキャンペーン集約を管理する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | キャンペーン保存 | `Campaign` | `Campaign` | 集約を書き込み、楽観ロック処理 |
| `findById` | キャンペーン取得 | `campaignId` | `Optional<Campaign>` | ルールメタデータを含む |
| `findActiveCampaigns` | 有効キャンペーン一覧 | `Instant` | `List<Campaign>` | ステータスとスケジュールでフィルタ |

#### 7.4.2 CouponRepository

発行と利用の永続化を提供する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | クーポン保存 | `Coupon` | `Coupon` | 保存前にコードをハッシュ化 |
| `findByCodeHash` | クーポン取得 | `codeHash` | `Optional<Coupon>` | 検証時に使用 |
| `saveRedemption` | 利用保存 | `CouponRedemption` | `CouponRedemption` | 台帳行を挿入し注文参照 |
| `findActiveByCustomer` | 有効クーポン取得 | `customerId` | `List<Coupon>` | ウォレット表示を支援 |

#### 7.4.3 RuleRepository

ルール DSL バージョンを保存・取得する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `saveRuleVersion` | ルール版保存 | `RuleVersion` | `RuleVersion` | DSL とチェックサムを保存 |
| `findActiveRule` | 有効ルール取得 | `ruleId`, `Instant` | `Optional<RuleVersion>` | 有効期間で SELECT |
| `findLatestVersion` | 最新バージョン取得 | `ruleId` | `Optional<RuleVersion>` | 管理 UI 用 |

### 7.5 イベント処理クラス

#### 7.5.1 CouponEventConsumer

外部状態変化に追随して台帳整合性を保つため、インバウンドイベントを処理する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onCartCheckedOut` | チェックアウト処理 | `CartCheckedOutEvent` | `void` | 利用確定・台帳更新 |
| `onOrderCanceled` | 注文キャンセル処理 | `OrderCanceledEvent` | `void` | 利用反転・予算復元 |
| `onFeatureFlagUpdated` | フラグ更新処理 | `FeatureFlagUpdatedEvent` | `void` | フラグ駆動動作を調整 |
| `onNotificationDelivered` | 通知到達処理 | `NotificationDeliveredEvent` | `void` | キャンペーン到達メトリクス更新 |

#### 7.5.2 CouponEventPublisher

署名・スキーマ検証・リトライを伴いアウトボックスイベントを公開する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント公開 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | バッチ公開 | なし | `void` | アウトボックスを読み込み署名し Service Bus へ送信 |
| `publishEvent` | 単一イベント公開 | `CampaignDomainEvent` | `void` | メタデータ付きでシリアライズ・リトライ |
| `markPublished` | 発行済みマーク | `eventId` | `void` | ステータス更新・カウンタ増加 |

## 8. 他マイクロサービスとの連携設計

### 8.1 連携アーキテクチャ

クーポンサービスは Payment Cart と連携してクーポン検証・利用を行い、Point サービスでボーナスポイント付与、Pricing Promotion のルール更新、Notification でキャンペーン配信、Analytics による成果分析を支援する。
ライフサイクル変更には非同期イベントを、チェックアウト時のリアルタイム検証には同期 REST を用いる。

```mermaid
sequenceDiagram
  participant Marketing
  participant Coupon
  participant Cart
  participant Points
  participant Notification
  participant Analytics

  Marketing->>Coupon: Create campaign & rules
  Coupon->>Coupon: Persist campaign, publish rules
  Cart->>Coupon: Validate coupon during checkout
  Coupon-->>Cart: Validation response
  Cart-->>Coupon: Cart.Cart.CheckedOut event
  Coupon->>Points: Campaign.Coupon.Redeemed
  Coupon->>Notification: Campaign.Coupon.Issued / Expired
  Coupon->>Analytics: Campaign.Campaign.PerformanceUpdated
```

連携原則:

1. コードをハッシュ化し、カートハッシュを追跡して冪等な利用を保証する。
2. `traceparent` と `x-correlation-id` を伝播し、プロモーションとチェックアウト／分析の紐付けを担保する。
3. Payment Cart と Point サービスに対しコンシューマ駆動契約を提供し、ルール・ペイロード互換性を維持する。
4. 機能フラグで実験的キャンペーンや緊急停止を制御し、メトリクスでロールアウトを監視する。
5. ログやイベントでは顧客識別子をハッシュ化し、再照合に必要なサロゲートのみ使用する。

### 8.2 イベント連携フロー

#### 8.2.1 キャンペーンライフサイクルフロー

```mermaid
flowchart TD
  CreateCampaign[Create Campaign] --> ActivateCampaign[Activate Campaign]
  ActivateCampaign --> IssueCoupons[Issue Coupons]
  IssueCoupons --> EmitIssued[Emit Campaign.Coupon.Issued]
  EmitIssued --> NotifyCustomers[Notification sends offers]
  IssueCoupons --> MonitorBudget[Monitor Budget]
  MonitorBudget --> EmitBudgetAlert[Emit Campaign.Budget.Depleted]
  ActivateCampaign --> ScheduleExpiration[Schedule Expiration]
  ScheduleExpiration --> RunExpirationJob[Run Expiration Job]
  RunExpirationJob --> EmitExpired[Emit Campaign.Coupon.Expired]
```

#### 8.2.2 利用と反転フロー

```mermaid
flowchart TD
  ValidateRequest[Validate Coupon at Checkout] --> ReserveBudget[Reserve Budget]
  ReserveBudget --> EmitReserved[Emit Campaign.Coupon.Assigned]
  EmitReserved --> AwaitCheckout[Await Checkout Event]
  AwaitCheckout -->|Success| ConfirmRedemption[Confirm Redemption]
  ConfirmRedemption --> EmitRedeemed[Emit Campaign.Coupon.Redeemed]
  AwaitCheckout -->|Order Canceled| Reverse[Reverse Redemption]
  Reverse --> EmitRevoked[Emit Campaign.Coupon.Revoked]
  ConfirmRedemption --> UpdatePoints[Point Service awards bonus points]
```

### 8.3 データ整合性確保

#### 8.3.1 イベント順序保証

- クーポンは `campaignId` と `couponId` でセッション分割し、Service Bus 上で順序を維持する。
- `couponId + orderId` に基づく冪等キーでリトライ時の重複台帳エントリを防ぐ。
- アウトボックスイベントに単調増加シーケンス番号を付与し、コンシューマが欠落を検出して再送要求できるようにする。

#### 8.3.2 キャッシュ整合性管理

Redis キャッシュは `coupon:rule:{ruleId}:{version}` と `coupon:active:{customerId}` をキーに使用する。
キャンペーン有効化、ルール公開、利用・失効イベント後にキャッシュを更新し、キャッシュミスやバージョン不一致時は PostgreSQL へフォールバックする。

```mermaid
flowchart TD
  RuleChange[Rule Change] --> UpdateCache[Update Redis Cache]
  UpdateCache --> PublishEvent[Publish Rule Event]
  PublishEvent --> Consumers[Downstream consumers refresh]
  Redemption -> UpdateCache
  BudgetAlert -> UpdateCache
```

| 項目 | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| ルール DSL | ルール公開後 | DB のチェックサムと比較 |
| クーポンステータス | 利用・失効後 | 台帳とクロス検証 |
| 消化予算 | 利用後 | `budgetConsumed <= budget` を確認 |

### 8.4 連携エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- Payment Cart や Notification との一時的失敗は指数バックオフ（100ms, 300ms, 700ms）＋ジッターで再試行する。
- 5 回失敗した毒性イベントは DLQ に移し、アラート（`coupon.event.dlq.size`）を発火する。
- 期限切れ・予算超過などビジネス検証エラーは RFC7807 問題詳細でクライアントへ返す。
- 不正閾値や高エラー率が検出されたキャンペーンは機能フラグのキルスイッチで停止する。

戦略解説:

財務整合性とクーポン濫用防止を実現しつつ、運用チームが迅速に対処できるようにする。

#### 8.4.2 データ修復・リカバリ機能

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutbox(campaignId, fromEventId)` | キャンペーンイベント再送 | Admin CLI / API |
| `rebuildRuleCache(ruleId)` | ルールキャッシュ再構築 | Admin API |
| `reconcileRedemption(orderId)` | 利用台帳照合 | Admin API |
| `restoreBudget(campaignId)` | 手動見直し後の予算調整 | Admin API |

```mermaid
flowchart TD
  DetectIssue[Detect Issue] --> IdentifyRootCause[Identify Root Cause]
  IdentifyRootCause --> ChooseAction{Choose Action}
  ChooseAction -- Event gap --> ReplayOutbox
  ChooseAction -- Cache drift --> RebuildRuleCache
  ChooseAction -- Ledger mismatch --> ReconcileRedemption
  ChooseAction -- Budget error --> RestoreBudget
  ReplayOutbox --> Validate
  RebuildRuleCache --> Validate
  ReconcileRedemption --> Validate
  RestoreBudget --> Validate
  Validate --> CloseIssue[Close Issue]
```

## 9. 具体的運用連携シナリオ

### 9.1 フラッシュセールキャンペーンの立ち上げ

時間限定割引の迅速な展開を支援する。

#### 9.1.1 立ち上げシーケンス

```mermaid
flowchart TD
  ConfigureCampaign[Configure Flash Sale] --> PublishRule[Publish Rule DSL]
  PublishRule --> Activate[Activate Campaign]
  Activate --> WarmCache[Warm Rule Cache]
  WarmCache --> Notify[Notify Customers]
```

詳細手順:

1. マーケティングが管理 API でフラッシュセールキャンペーンを公開し、割引ロジックをルール DSL に記述する。
2. ルールキャッシュをプレフェッチでウォームアップし、キャンペーンを Active に設定する。
3. `Campaign.Coupon.Issued` イベントを受けた Notification Service が通知をトリガする。
4. Payment Cart がリアルタイム検証を行い、セール期間中に割引を適用する。

#### 9.1.2 終了と分析

```mermaid
flowchart TD
  SaleEnd[Sale Window Ends] --> DeactivateCampaign[Deactivate Campaign]
  DeactivateCampaign --> EmitExpired[Emit Expiration Events]
  EmitExpired --> Analytics[Analytics aggregates performance]
```

詳細手順:

1. Quartz ジョブがセール終了を検知しキャンペーンを無効化する。
2. 未使用クーポンは失効イベントを発行し、ステータスを更新する。
3. Analytics が `Campaign.Campaign.PerformanceUpdated` イベントを解析し ROI を算出する。

### 9.2 ロイヤルティボーナス連携

クーポン利用とロイヤルティボーナス付与を組み合わせる。

```mermaid
flowchart TD
  LoyaltySegment[Loyalty Segment Identified] --> IssueBonusCoupon[Issue Bonus Coupon]
  IssueBonusCoupon --> RedeemAtCheckout[Redeem at Checkout]
  RedeemAtCheckout --> EmitRedeemed[Emit Campaign.Coupon.Redeemed]
  EmitRedeemed --> PointService[Point Service awards bonus points]
  PointService --> EmitAccrued[Loyalty.Points.Accrued informs Analytics]
```

詳細手順:

1. ロイヤルティセグメントがクーポンサービスにボーナスクーポン発行を指示する。
2. 顧客はチェックアウトでクーポンを利用し、Payment Cart が同期 API で検証する。
3. クーポンサービスが利用イベントを発行し、Point サービスがボーナスポイントを付与する。
4. Analytics がクーポン効果とロイヤルティ指標を相関させる。

### 9.3 不正検知とキルスイッチ

不正を検知して機能フラグによる停止を行う。

```mermaid
flowchart TD
  DetectAnomaly[Detect Fraud Anomaly] --> TriggerFlag[Toggle SAFE_COUPON_FRAUD_LOCK]
  TriggerFlag --> SuspendCampaign[Suspend high-risk campaigns]
  SuspendCampaign --> EmitRevoked[Emit Campaign.Coupon.Revoked]
  EmitRevoked --> NotifyCustomers[Notify impacted users]
```

詳細手順:

1. 異常な利用パターン（急激なスパイク、セグメント重複など）を監視で検知する。
2. 運用が `SAFE_COUPON_FRAUD_LOCK` フラグを切り替え、キルスイッチロジックが発動する。
3. クーポンサービスが該当キャンペーンを停止し、失効イベントを発行して予算を復元する。
4. Notification Service が影響顧客へ通知を送信する。

### 9.x まとめ

これらのシナリオは、動的キャンペーン管理、ロイヤルティ連携、不正対策を示す。
クーポンサービスは Payment Cart、Point、Notification、Analytics と連携しながら迅速なマーケティング実験と収益保護を両立する。

## 10. 並行制御と競合対策

### 10.1 同時リクエスト制御設計

楽観ロックと Redis ベースのリクエストスロットリングで、発行・利用の同時処理下でも整合性を維持する。
`Idempotency-Key` ヘッダーによる冪等 API でリトライ時の重複処理を防止する。
バッチジョブはキャンペーンを ULID ハッシュで分割し、データベースホットスポットを避ける。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Coupon Service | キャンペーンライフサイクル、クーポン発行、ルール評価 | 楽観ロック、ルールエンジン、予算統制 |
| Payment Cart Service | チェックアウト検証・割引適用 | 検証応答を利用しイベント発行 |
| Point Service | ロイヤルティボーナス処理 | 利用イベントを受けポイント付与 |
| Notification Service | キャンペーン配信 | 発行・失効イベントを消費 |
| Analytics Service | キャンペーン成果分析 | 成果イベントを消費 |
| Pricing Promotion Service | 基本価格と割引調整 | ルール更新を発行 |

#### 10.1.2 並行制御実装アプローチ

クーポンステータス更新と予算調整を同一トランザクションで行い、楽観ロック失敗時はジッター付きで再試行する。
顧客・クーポン単位の Redis レート制限で総当たりを抑制し、分散ロックで同一クーポンの同時更新を防ぐ。

```mermaid
flowchart TD
  Request[Incoming Request] --> AcquireLock[Acquire Redis Lock]
  AcquireLock --> LoadAggregate[Load Aggregate with Version]
  LoadAggregate --> ApplyChange[Apply Change]
  ApplyChange --> Commit{Commit success?}
  Commit -- Yes --> ReleaseLock[Release Lock]
  Commit -- No --> Retry[Retry with Backoff]
  Retry --> AcquireLock
```

#### 10.1.3 データベースレベル制御

テーブルに `version` カラムとハッシュ化識別子を追加し、部分インデックスでアクティブステータスを高速検索する。

##### テーブル設計拡張

```sql
ALTER TABLE coupon
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
  ADD COLUMN code_salt BYTEA NOT NULL;

CREATE INDEX IF NOT EXISTS IDX_coupon_active
  ON coupon(status)
  WHERE status IN ('ACTIVE','RESERVED');
```

##### アトミック更新クエリ例

```sql
UPDATE coupon
   SET status = 'REDEEMED',
       version = version + 1,
       updated_at = NOW()
 WHERE id = :couponId
   AND version = :expectedVersion;

UPDATE campaign
   SET budget_consumed = budget_consumed + :amount,
       version = version + 1
 WHERE id = :campaignId
   AND version = :expectedVersion
   AND budget_consumed + :amount <= budget;
```

## 11. 可観測性とテレメトリ

### 11.1 ゴールデンシグナルと KPI

| メトリクス名 | 説明 | 目標 / 閾値 | 閾値超過時アクション |
| --- | --- | --- | --- |
| `coupon.rule.evaluation.latency.p95` | 検証リクエストへの応答時間 | p95 < 250ms | Drools パフォーマンス確認、キャッシュウォーム、API Pod 追加 |
| `coupon.redemption.success.rate` | 利用成功率 | 10 分平均 ≥ 99% | ルールドリフト、不正ロック、予算状態を調査 |
| `coupon.outbox.backlog.count` | 2 分超滞留アウトボックス件数 | < 30 件 | ディスパッチャ Pod、Service Bus スロットリング確認、再送ランブック §14.2 |
| `coupon.rule.cache.staleness.seconds` | ルールキャッシュの鮮度 | < 60 秒 | キャッシュ更新、FeatureFlag 反映確認、Drools 再読み込み監視 |
| `coupon.dlq.depth` | クーポン系 DLQ メッセージ数 | 0 を維持 | DLQ 対応ランブック §14.3 を実行しスキーマ互換性を検証 |
| `coupon.budget.alert.rate` | アラート率 | 5% 未満 | キャンペーン設定監査、マーケ通知調整 |

ダッシュボード:

- **Grafana Coupon Operations Overview** – 上記ゴールデンシグナル、利用レイテンシヒートマップ、ルールキャッシュヒット率、Service Bus バックログ。
- **Azure Monitor Workbook – Campaign Health** – キャンペーン別 KPI、予算閾値、DLQ 深度、機能フラグ相関。
- **Marketing Insights Dashboard** – `Campaign.Coupon.Redeemed` と販売転換率・ロイヤルティ向上・プロモ ROI の相関。

### 11.2 ログとトレーシング標準

- 構造化 JSON ログ `{ts, level, service="coupon", traceId, spanId, campaignId?, couponHash, ruleId?, msg}` を出力し、クーポンコードはプラットフォームソルトで SHA-256 化する。
- `ruleVersion`, `budgetDelta`, `featureFlag`, `eventType` などのコンテキストを記録しつつ、生の PII や代替 PAN を排除する。
- 検証トレースは 100%、ルール公開フローは 50%、その他は 10% をサンプリングし、REST・Service Bus で `traceparent` と `x-correlation-id` を伝播する。
- スパンには `coupon.flow` 属性（`issuance`, `validation`, `redemption`, `expiration`, `analytics`）を付与し、Azure Monitor や Jaeger でのフィルタを容易にする。

### 11.3 アラートとインシデントシグナル

| アラート | トリガ条件 | チャネル | ランブック |
| --- | --- | --- | --- |
| Rule Evaluation Latency Spike | `coupon.rule.evaluation.latency.p95 > 250ms` が 15 分継続 | PagerDuty SEV2 | §14.1 |
| Outbox Backlog Growth | `coupon.outbox.backlog.count > 30` が 5 分継続 | PagerDuty SEV2 | §14.2 |
| DLQ Messages Present | `coupon.dlq.depth > 0` が 5 分継続 | PagerDuty SEV1 | §14.3 |
| Budget Alert Surge | `coupon.budget.alert.rate > 0.05` が 10 分継続 | Teams #coupon-ops | §14.4 |
| Validation Failure Spike | `coupon.redemption.success.rate < 0.97` が 10 分継続 | PagerDuty SEV2 | §14.5 |

Service Bus DLQ 深度監視の Kusto クエリ例:

```kusto
AzureDiagnostics
| where ResourceProvider == "MICROSOFT.SERVICEBUS"
| where EntityName startswith "coupon" and OperationName == "DeadLetterMessages"
| summarize dlqCount = count() by EntityName, bin(TimeGenerated, 5m)
| where dlqCount > 0
```

### 11.4 合成プローブとスモークテスト

- 毎時の k6 スモークで sandbox キャンペーンを使い、発行 → 検証 → 利用 → 失効の一連を実行し、Drools キャッシュと Redis ロックを検証する。
- Azure Monitor 可用性テストで `/api/v1/coupons/{testCouponId}` と `/api/v1/coupons/validate` を呼び、エンドツーエンドレイテンシを監視する。
- 週次照合ジョブでキャンペーン予算の台帳と分析データウェアハウスを比較し、異常時に `coupon.audit.anomaly.count` を増分し SEV3 レビューをトリガする。

## 12. セキュリティとコンプライアンス

### 12.1 アクセス制御と認証

- REST API は Azure Entra ID RS256 JWT を検証する OAuth2 リソースサーバーとして動作し、スコープ `coupon.read`, `coupon.write`, `coupon.admin` を強制する。
- 管理エンドポイント（`/admin/v1`）は `roles` クレーム `marketing_admin` と API Management の IP 許可リスト、条件付きアクセス（MFA）を要求する。
- Payment Cart、Point、Notification などのサービス間連携は最小権限のマネージド ID (`coupon.validate` / `coupon.events`) を用いる。

### 12.2 データ保護制御

- クーポンコードとキャンペーンメタデータを `SENSITIVE_ORDER` と分類し、ソルト付きハッシュ (`code_hash`, `code_salt`) のみ永続化、限定された発行フロー以外で生コードを扱わない。
- PgCrypto と Azure Key Vault 管理鍵で `budget`, `rule_dsl`, `metadata` などの機微カラムを暗号化する。
- Redis キャッシュは TLS 1.2 以上、AUTH、TTL ≤ 15 分を設定し、管理失効時にキャッシュをフラッシュする。
- ドメインイベントは HMAC-SHA256 署名 (`X-Event-Signature`, `X-Event-Key-Id`) を付与し、未知のキー ID は拒否する。

### 12.3 脅威検知とハードニング

- 発行・検証エンドポイントに bucket4j レート制限を適用し、疑わしいアクセスは `Audit.Security.EventLogged` で記録する。
- CI で OWASP Dependency Check、SonarQube セキュリティゲート（CVSS ≥7 で失敗）、Gitleaks シークレットスキャンを実行する。
- ルール評価の不正ヒューリスティックを導入し、異常な横断的利用スパイクがあれば `SAFE_COUPON_FRAUD_LOCK` を自動起動する。
- 管理 UI には CSP、CSRF トークン、厳格な入力バリデーションを適用する。

### 12.4 コンプライアンスと監査

- クーポン台帳とキャンペーン監査証跡を 7 年以上保持し、GDPR 削除は顧客紐付けを匿名化しつつ集計メトリクスを維持する。
- 四半期ごとにロールとマネージド ID の権限レビューを実施し、証跡をコンプライアンス台帳に保存する。
- 毎月 SOX パッケージとしてルール履歴、アウトボックス再送ログ、予算照合レポートを提供する。
- キャンペーン設定変更は不可逆ハッシュチェーンと二重承認ワークフロー (`FEAT_COUPON_DUAL_APPROVAL`) で管理し、すべての操作を監査ストアに記録する。

## 13. テストと QA 戦略

| テスト層 | ツール | フォーカス領域 | リスク軽減 |
| --- | --- | --- | --- |
| ユニット | JUnit 5, AssertJ, Mockito | ルール評価、予算計算、機能フラグフォールバック | ロジック欠陥、不正通過 |
| コンポーネント | Spring Boot Test（`@WebMvcTest`, `@DataJpaTest`） | REST コントローラ＋セキュリティ、Drools 統合、アウトボックス永続化 | 認証ミス、シリアライズドリフト |
| コントラクト | Spring Cloud Contract, AsyncAPI | Payment Cart / Point / Notification の REST、`Campaign.*` イベントスキーマ | スキーマドリフト、コンシューマ破壊 |
| 統合 | Testcontainers (PostgreSQL, Redis, Service Bus emulator) | 利用サガ、ルールキャッシュ再読み込み、アウトボックスディスパッチャ | サービス間ワークフロー障害 |
| パフォーマンス | k6, Gatling | フラッシュセール負荷 (1000 req/min)、ルール評価レイテンシ、予算アラートスループット | レイテンシ上昇、リソース枯渇 |
| カオス & レジリエンス | Toxiproxy, Resilience4j fault injection | Service Bus 障害、Redis レイテンシ、Drools 再読み込み失敗 | レジリエンス欠落、リトライ/CB リスク |
| セキュリティ | ZAP baseline, dependency scanning, secret lint | OAuth スコープ強制、XSS/CSRF、シークレット漏洩 | 脆弱性悪用 |

追加プラクティス:

- `Cart.Cart.CheckedOut` の重複イベントを再現し、台帳重複が無いことを検証する冪等性リグレッションを実施する。
- ルール評価の決定論的フィクスチャを維持し、ロールアウト前に期待割引を検証する。
- 本番トラフィック 1% をダークモード (`SAFE_COUPON_VALIDATION_SHADOW`) で影響なく評価し、新ルールエンジンの品質を確認する。

## 14. 運用ランブック

### 14.1 ルール評価レイテンシ悪化（SEV2）

1. Grafana「Coupon Validation Latency」でアラートを確認し、トレース ID を取得する。
2. Drools のヒープ使用率とルール再読み込みログを確認し、問題のあるルールをキャッシュから削除して有効ルールを再読み込みする。
3. ルール参照に関する PostgreSQL クエリ統計を見直し、スキャンが発生していればインデックス追加やヒント適用を検討する。
4. API Pod を一時的にスケールし、必要ならマーケティングと連携してフラッシュキャンペーンを抑制し、p95 < 250ms まで監視する。

### 14.2 アウトボックス滞留増加（SEV2）

1. `coupon.outbox.backlog.count` を確認し、最古イベントのタイムスタンプを特定する。
2. ディスパッチャのヘルスチェックを検証し、停止していればワーカーポッドを再起動する。
3. Service Bus でスロットリングや認証エラーが無いか確認し、必要であればスループットユニットを増強またはマネージド ID をローテーションする。
4. `/admin/v1/coupons/replay-outbox`（`fromEventId` 指定）を実行して滞留を解消し、コンシューマが追いついたことを確認する。

### 14.3 DLQ 増加／イベントスキーマドリフト（SEV1）

1. DLQ メッセージをサンプリングし、`schema_version`・ペイロードの差異・失敗コンシューマを確認する。
2. 影響コンシューマ（Point, Notification, Analytics）を特定し、ロールバックまたはパッチでスキーマ整合を図る。
3. 修正後、Service Bus Explorer か管理ツールで DLQ を再送し、新たな失敗がないか確認する。
4. 契約テストを更新し、後方互換性の説明を文書化する。

### 14.4 予算アラート大量発生（SEV2）

1. アラート発火中のキャンペーンを確認し、設定や最近のマーケ変更をレビューする。
2. 利用ログで異常スパイクを監査し、不正が疑われれば Fraud チームと連携する。
3. `/api/v1/campaigns/{id}/deactivate` で該当キャンペーンを一時停止し、監査証跡を保持する。
4. 安定後に閾値を調整し、マーケティング通知を更新、残余リスクの再評価日を記録する。

### 14.5 利用失敗スパイク（SEV2）

1. ログを `traceId` と `cartHash` で相関し、Payment Cart や Point の状態をチェックする。
2. `SAFE_COUPON_FRAUD_LOCK` や実験的ルールエンジンの最近の変更を確認し、必要に応じてロールバックする。
3. TTL を超過した Redis ロック／予約を削除し、サンプルカートで再検証して回復を確認する。
4. サポートとマーケティングへ状況・影響・回復 ETA を共有する。

ランブックはロイヤルティ運用・マーケ関係者と四半期ごとにレビューし、更新はオペレーション Wiki に記録して承認を取得する。
