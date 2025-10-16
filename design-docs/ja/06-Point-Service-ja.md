# ポイントサービス詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

ポイントサービスは、スキーショップ EC プラットフォームにおけるロイヤルティポイントの加算・利用・失効・ティア管理を担う。
金融グレードの台帳を維持し、すべての取引の動きを記録してリバーサブルな補償と監査可能性を確保する。
累積購入額に基づきティア進行を評価し、チェックアウト時のポイント利用を調整し、通知サービス連携を通じて失効警告を発行する。
Payment Cart、Sales Management、Support サービス向けに API を公開するが、クーポンロジックは Coupon サービスに委譲し、注文ライフサイクルの責務は Sales が保持する。

### 1.2 アーキテクチャ原則

- ロイヤルティ残高は不可変ジャーナルエントリによる複式簿記台帳として扱い、財務精度とリバーサビリティを担保する。
- コマンド側の台帳更新と、ストアフロントや分析ワークロードが消費する読み取り投影を切り離すため CQRS を適用する。
- すべての `Loyalty.*` イベントをトランザクションアウトボックスに記録し、少なくとも 1 回の配信と下流の整合性を保証する。
- 外部システム（Payment Cart、Sales、Notification）との連携時はジッター付きリトライ、サーキットブレーカー、補償用サガでレジリエンスを強化する。
- ログでは顧客識別子をハッシュ化し、台帳の機微フィールドを暗号化し、不要なイベントではポイント残高をマスキングして PII と財務データを保護する。
- 実験的ティアやプロモーション倍率は機能フラグ（`FEAT_LOYALTY_TIER_ACCELERATION`、`SAFE_LOYALTY_FRAUD_RISK_CHECK`）配下で展開し、メトリクス監視を伴う段階的ロールアウトを実施する。

### 1.3 テクノロジースタック

| 技術項目 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 & ランタイム | Java 21 (LTS) | バーチャルスレッドを活用した台帳処理 |
| フレームワーク | Spring Boot 3.5.6 | REST API、スケジューリング、レジリエンス制御 |
| 永続化 | PostgreSQL 16 (loyalty スキーマ) | ポイント台帳、ティア履歴、失効スケジュール、アウトボックス |
| キャッシュ | Redis 7.2 | ホットバランス投影、ティアキャッシュ、冪等トークン |
| メッセージング | Azure Service Bus Premium | `Loyalty.*` イベントの公開、注文・カートイベントの取得 |
| ワークフロー | Spring Batch + Quartz | 夜間加算集計、失効スイープ、ティア再計算 |
| 機能フラグ | Azure App Configuration | プロモーション倍率、ティア加速の制御 |
| シークレット | Azure Key Vault + マネージド ID | 暗号鍵、HMAC シークレットの保護 |
| 可観測性 | OpenTelemetry, Micrometer, Azure Monitor | 構造化ログ、メトリクス、分散トレーシング |
| CI/CD | Maven BOM, GitHub Actions, FluxCD | ビルド、セキュリティスキャン、段階的デプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

ポイントサービスは Sales、Payment Cart、Support からトランザクションイベントを受信し、ロイヤルティ残高とティア進行を更新する。
台帳更新は同一トランザクション内でアウトボックスに追加され、ディスパッチャが `Loyalty.*` イベントを Azure Service Bus へ配信し、Notification、Analytics、Coupon などの下流が利用する。
Redis と PostgreSQL の CQRS 投影が低レイテンシの残高照会を支え、サガワークフローが外部処理失敗時のポイント利用ロールバックを扱う。

```mermaid
graph TD
  Sales[Sales Management Service] -->|Order Events| LoyaltyConsumers[Point Service Consumers]
  Cart[Payment Cart Service] -->|Redemption Requests| LoyaltyAPI[Point REST API]
  LoyaltyAPI --> Ledger[Points Ledger]
  Ledger --> Outbox[Transactional Outbox]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> SB[(Azure Service Bus)]
  SB --> Notification[Notification Service]
  SB --> Analytics[Analytics Service]
  SB --> Coupon[Coupon Service]
  Ledger --> Redis[(Redis Balance Cache)]
  Batch[Quartz Jobs] --> Ledger
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| Point Service | ロイヤルティ台帳 | ジャーナルエントリ、残高スナップショット、ティア進行 | `points_journal`, `points_balance`, `tier_progress` |
| Point Service | 失効スケジュール | 失効予定、通知状態 | `points_expiration`, `expiration_history` |
| Point Service | アウトボックスログ | 保留中のロイヤルティイベント | `outbox_event` |
| Sales Management Service | 注文台帳 | 注文合計、ステータス | `order_header`（外部参照） |
| Payment Cart Service | カート台帳 | ポイント利用要求 | `cart`, `cart_payment`（外部参照） |
| Coupon Service | プロモーション規約 | クーポンとキャンペーン | `coupon_rule`（外部参照） |
| Notification Service | 通知キュー | テンプレートと配送情報 | Notification ストレージ |
| Analytics Service | ロイヤルティデータレイク | 長期分析、予測 | Synapse / Delta Lake |

### 2.3 イベント設計

#### 2.3.1 受信イベント（Incoming Events）

| イベント名 | 送信元 | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Order.Order.Completed` | Sales Management Service | `orderId`, `customerId`, `total`, `eligiblePoints`, `tierMultiplier`, `traceId` | 基本ポイントを加算し倍率を適用、ジャーナルを記録 |
| `Order.Order.Canceled` | Sales Management Service | `orderId`, `customerId`, `reason`, `previousPoints` | 加算ポイントを補償ジャーナルで反転 |
| `Cart.Cart.CheckedOut` | Payment Cart Service | `cartId`, `customerId`, `pointsToRedeem`, `checkoutToken` | 利用要求を検証しポイントを仮押さえ |
| `Payment.Payment.AuthorizationFailed` | Payment Cart Service | `paymentIntentId`, `cartId`, `customerId`, `reason` | 仮押さえを解除しロールバックイベントを発行 |
| `Payment.Payment.Captured` | Payment Cart / Payment Service | `paymentIntentId`, `orderId`, `capturedAmount` | 利用確定、ジャーナルを締結 |
| `Return.RMA.Closed` | Support Service | `orderId`, `customerId`, `restockableQty`, `refundAmount` | 返品結果に応じてポイント調整 |
| `Campaign.Coupon.Issued` | Coupon Service | `campaignId`, `customerId`, `bonusPoints`, `expiry` | 機能フラグ条件でボーナスポイントを付与 |
| `FeatureFlag.Updated` | Platform Config Service | `flagKey`, `value`, `changedAt` | プロモーション倍率とティアロジックのキャッシュ更新 |

#### 2.3.2 発行イベント（Outgoing Events）

| イベント名 | 送信先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Loyalty.Points.Accrued` | Topic `loyalty.ledger.v1` | `journalId`, `customerId`, `points`, `orderId`, `balance`, `tier` | 加算ジャーナル完了後 |
| `Loyalty.Points.Deducted` | Topic `loyalty.ledger.v1` | `journalId`, `customerId`, `points`, `reason`, `balance` | 利用または反転時 |
| `Loyalty.Points.Reserved` | Topic `loyalty.redemption.v1` | `reservationId`, `customerId`, `points`, `cartId`, `expiresAt` | チェックアウト時の仮押さえ直後 |
| `Loyalty.Points.ReservationReleased` | Topic `loyalty.redemption.v1` | `reservationId`, `customerId`, `points`, `reason` | 仮押さえ失効・失敗時 |
| `Loyalty.Points.Expired` | Topic `loyalty.lifecycle.v1` | `customerId`, `expiredPoints`, `expirationBatchId`, `balance` | 失効ジョブ完了後 |
| `Loyalty.Tier.Updated` | Topic `loyalty.tier.v1` | `customerId`, `previousTier`, `newTier`, `effectiveAt` | ティア昇格・降格時 |
| `Loyalty.Points.AlertIssued` | Topic `loyalty.notifications.v1` | `customerId`, `pointsExpiring`, `expirationDate`, `channelHints` | 失効警告通知前 |
| `Loyalty.Points.AuditTrail` | Topic `loyalty.audit.v1` | `journalId`, `checksum`, `performedBy`, `traceId` | 監査同期が必要な場合 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

コマンドコントローラとイベントコンシューマは、台帳更新・利用調整・ティア評価を担うアプリケーションサービスを呼び出す。
ドメインサービスが複式簿記ルール、ティアアルゴリズム、失効ポリシーをカプセル化し、ワークフロー全体で不変条件を保証する。
リポジトリはトランザクション内でジャーナルと残高スナップショットを永続化し、同時にイベント公開用アウトボックスレコードを追加する。
読み取りサービスはキャッシュ化された残高投影とティアサマリを下流へ提供する。

```mermaid
graph TD
  RestController[REST Controllers] --> AppServices[Application Services]
  EventConsumer[Service Bus Consumers] --> AppServices
  AppServices --> DomainServices[Domain Services]
  DomainServices --> LedgerRepository[Ledger Repository]
  LedgerRepository --> Postgres[(PostgreSQL)]
  DomainServices --> TierEngine[Tier Evaluation Engine]
  AppServices --> OutboxWriter[Outbox Writer]
  OutboxWriter --> OutboxTable[Outbox Table]
  OutboxTable --> EventPublisher[Event Publisher]
  QueryController[Query Controllers] --> ReadProjections[Read Projections]
  ReadProjections --> Redis[(Redis Cache)]
```

### 3.2 コンポーネント間インタラクション

ポイントサービスは Sales からの加算トリガ、Payment Cart からの利用要求、Support からの返品調整を受け取る。
これらの入力をサガで処理し、仮押さえ・キャプチャ・解放／確定の一連のポイント利用フローを調整する。
読み取り API は残高およびティア照会を提供し、管理エンドポイントは照合と監査対応を支援する。

```mermaid
graph TD
  SalesSvc -->|OrderComplete| LoyaltySvc
  LoyaltySvc -->|Loyalty.Points.Accrued| NotificationSvc
  CartSvc -->|RedeemPoints| LoyaltySvc
  LoyaltySvc -->|Loyalty.Points.Reserved| CartSvc
  SupportSvc -->|ReturnClosed| LoyaltySvc
  LoyaltySvc -->|Loyalty.Tier.Updated| AnalyticsSvc
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

台帳エンティティは ULID を識別子に用い、ジャーナルエントリ、残高スナップショット、仮押さえ、ティア進行をモデリングし、楽観的ロックで同時実行制御する。

```mermaid
classDiagram
  class PointsJournal {
    +ULID id
    +ULID customerId
    +JournalType type
    +Money monetaryValue
    +long points
    +String referenceId
    +String reason
    +OffsetDateTime occurredAt
    +OffsetDateTime createdAt
    +String performedBy
    +String checksum
  }
  class PointsBalance {
    +ULID customerId
    +long availablePoints
    +long reservedPoints
    +TierLevel tier
    +OffsetDateTime updatedAt
    +long version
  }
  class PointsReservation {
    +ULID id
    +ULID customerId
    +long points
    +String cartId
    +OffsetDateTime expiresAt
    +ReservationStatus status
  }
  class TierProgress {
    +ULID customerId
    +TierLevel currentTier
    +BigDecimal lifetimeSpend
    +OffsetDateTime effectiveAt
  }
  class OutboxEvent {
    +ULID id
    +String type
    +String payload
    +OffsetDateTime occurredAt
    +OutboxStatus status
  }
  PointsBalance "1" <-- "*" PointsJournal : reconciles
  PointsReservation "1" --> "1" PointsBalance : reserves
  PointsBalance "1" -- "1" TierProgress : determines
  PointsBalance "1" -- "*" OutboxEvent : emits
```

#### 4.1.2 サービスクラス

サービスは台帳更新、利用サガ、ティア評価、失効ワークフローを調整する。

```mermaid
classDiagram
  class LedgerService {
    +accruePoints(AccrualCommand) LedgerResult
    +deductPoints(DeductionCommand) LedgerResult
    +reservePoints(ReservationCommand) ReservationResult
    +releaseReservation(ReleaseCommand) LedgerResult
  }
  class TierService {
    +evaluateTier(TierEvaluationCommand) TierUpdate
    +applyTierChange(TierUpdate) void
  }
  class ExpirationService {
    +scheduleExpiration(ExpirationCommand) void
    +processExpirationBatch(ExpirationBatch) ExpirationResult
  }
  class RedemptionSagaService {
    +startRedemption(RedemptionCommand) RedemptionState
    +handlePaymentCaptured(PaymentEvent) RedemptionState
    +handlePaymentFailed(PaymentEvent) RedemptionState
  }
  LedgerService --> PointsJournalRepository
  LedgerService --> PointsBalanceRepository
  LedgerService --> OutboxPublisher
  TierService --> TierProgressRepository
  ExpirationService --> ExpirationRepository
  RedemptionSagaService --> ReservationRepository
```

### 4.2 シーケンス図

#### 4.2.1 Sales Management とのインタラクション

```mermaid
sequenceDiagram
  participant Sales as Sales Management Service
  participant Loyalty as Point Service
  participant Notification as Notification Service

  Sales->>Loyalty: Order.Order.Completed
  Loyalty->>Loyalty: ポイント加算・台帳更新
  Loyalty->>Notification: Loyalty.Points.Accrued
  Loyalty->>Loyalty: ティア評価・昇格判定
  Loyalty->>Notification: Loyalty.Tier.Updated (必要時)
```

#### 4.2.2 Redemption 時の Payment Cart とのインタラクション

```mermaid
sequenceDiagram
  participant Cart as Payment Cart Service
  participant Loyalty as Point Service
  participant Payment as Payment Service

  Cart->>Loyalty: POST /api/v1/loyalty/redemptions
  Loyalty->>Loyalty: ポイント仮押さえ・Loyalty.Points.Reserved 発行
  Payment-->>Loyalty: Payment.Payment.Captured
  Loyalty->>Loyalty: 利用確定・Loyalty.Points.Deducted 発行
  Payment-->>Loyalty: Payment.Payment.AuthorizationFailed
  Loyalty->>Loyalty: 仮押さえ解除・Loyalty.Points.ReservationReleased 発行
```

## 5. ER 図設計

ロイヤルティスキーマは不可変ジャーナルと残高スナップショット、仮押さえ、ティア履歴を分離する。

### 5.1 データベース設計

```mermaid
erDiagram
  POINTS_BALANCE ||--o{ POINTS_JOURNAL : reconciles
  POINTS_BALANCE ||--o{ POINTS_RESERVATION : reserves
  POINTS_BALANCE ||--o{ TIER_PROGRESS : tracks
  POINTS_BALANCE ||--o{ POINTS_EXPIRATION : schedules
  POINTS_BALANCE ||--o{ OUTBOX_EVENT : emits
  POINTS_EXPIRATION ||--o{ EXPIRATION_HISTORY : logs
```

### 5.2 データベース制約とインデックス設計

| テーブル | 制約 / インデックス | 目的 |
| --- | --- | --- |
| `points_balance` | `PK_points_balance(customer_id)` | 顧客単位の主キー |
| `points_balance` | `IDX_balance_tier(tier)` | ティア分析 |
| `points_journal` | `PK_points_journal(id)` | ジャーナル完全性 |
| `points_journal` | `IDX_journal_customer_time(customer_id, occurred_at)` | 残高照合 |
| `points_journal` | `IDX_journal_reference(reference_id)` | 反転検索 |
| `points_reservation` | `PK_points_reservation(id)` | 仮押さえ追跡 |
| `points_reservation` | `IDX_reservation_customer_status(customer_id, status)` | 保留中仮押さえ取得 |
| `points_expiration` | `IDX_expiration_due(expires_at)` | バッチジョブスケジュール |
| `tier_progress` | `IDX_tier_progress_customer(customer_id)` | ティア評価 |
| `outbox_event` | `IDX_outbox_status_created(status, created_at)` | ディスパッチ性能 |
| `expiration_history` | `IDX_expiration_history_batch(batch_id)` | 監査再構成 |

## 6. RESTful API 設計

### 6.1 ロイヤルティコマンド API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/loyalty/customers/{customerId}/accruals` | 手動でポイント加算（管理者） | パス: `customerId`, ボディ: `points`, `reason`, `referenceId?` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/deductions` | 手動でポイント減算 | パス: `customerId`, ボディ: `points`, `reason`, `referenceId?` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/redemptions` | ポイント利用の開始 | パス: `customerId`, ボディ: `cartId`, `points`, `ttlSeconds?` | 202 Accepted（仮押さえトークン返却） |
| DELETE | `/api/v1/loyalty/redemptions/{reservationId}` | 仮押さえのキャンセル | パス: `reservationId`, クエリ: `reason` | 202 Accepted |
| POST | `/api/v1/loyalty/customers/{customerId}/tiers/evaluate` | ティア再評価を強制 | パス: `customerId` | 202 Accepted |

### 6.2 ロイヤルティクエリ API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/loyalty/customers/{customerId}/balance` | 残高と仮押さえを取得 | パス: `customerId` | 200 OK balance DTO |
| GET | `/api/v1/loyalty/customers/{customerId}/journal` | ジャーナルエントリ取得 | パス: `customerId`, クエリ: `from?`, `to?`, `page`, `size` | 200 OK ページングジャーナル |
| GET | `/api/v1/loyalty/customers/{customerId}/tier` | ティア情報取得 | パス: `customerId` | 200 OK tier DTO |
| GET | `/api/v1/loyalty/customers/{customerId}/expirations` | 失効予定取得 | パス: `customerId` | 200 OK リスト |
| GET | `/api/v1/loyalty/reservations/{reservationId}` | 仮押さえ状態取得 | パス: `reservationId` | 200 OK reservation DTO |

### 6.3 管理・運用 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/admin/v1/loyalty/replay-outbox` | アウトボックスイベント再送 | ボディ: `customerId?`, `fromEventId?` | 202 Accepted |
| POST | `/admin/v1/loyalty/rebuild-projection` | 残高投影再構築 | ボディ: `customerId` | 202 Accepted |
| POST | `/admin/v1/loyalty/expiration/run` | 失効バッチ起動 | ボディ: `batchId?`, `dryRun?` | 202 Accepted |
| GET | `/actuator/loyalty-metrics` | メトリクスエンドポイント | なし | 200 OK Prometheus |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 LoyaltyCommandResource

`staff`、`support`、`admin` の RBAC ロールとヘッダーによる冪等制御を伴う加算・減算・利用開始・キャンセルを扱う。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `accruePoints` | 手動加算 | `customerId`, `AccrualRequest` | `ResponseEntity<Void>` | リクエスト検証、台帳サービス呼び出し、加算イベント発行 |
| `deductPoints` | 手動減算 | `customerId`, `DeductionRequest` | `ResponseEntity<Void>` | 利用可能残高確認、減算記録 |
| `startRedemption` | 利用開始 | `customerId`, `RedemptionRequest` | `ResponseEntity<RedemptionTokenDto>` | ポイント仮押さえ、トークン返却 |
| `cancelRedemption` | 仮押さえ解除 | `reservationId`, `reason` | `ResponseEntity<Void>` | 仮押さえ解放、解放イベント発行 |

#### 7.1.2 LoyaltyQueryResource

ストアフロント、スタッフダッシュボード、分析ツール向けに残高・ジャーナル・ティア・失効情報を最適化して提供する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `getBalance` | 残高取得 | `customerId` | `ResponseEntity<LoyaltyBalanceDto>` | Redis キャッシュ参照、ミス時 DB フォールバック |
| `getJournal` | ジャーナル取得 | `customerId`, `filters` | `ResponseEntity<Page<LoyaltyJournalDto>>` | マテリアライズドビューからストリーム取得 |
| `getTier` | ティア情報取得 | `customerId` | `ResponseEntity<LoyaltyTierDto>` | ティア投影と次のマイルストーン返却 |
| `getExpirations` | 失効予定一覧 | `customerId` | `ResponseEntity<List<LoyaltyExpirationDto>>` | 失効スケジュールテーブル参照 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 LedgerApplicationService

加算・減算・利用ワークフローを統括し、トランザクション整合性とアウトボックス公開を保証する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `accruePoints` | 加算処理 | `AccrualCommand` | `LedgerResult` | ジャーナル作成、残高更新、イベント発行 |
| `deductPoints` | 減算処理 | `DeductionCommand` | `LedgerResult` | 手動調整、非負残高を保証 |
| `reservePoints` | 仮押さえ処理 | `ReservationCommand` | `ReservationResult` | 仮押さえ作成、予約残高調整 |
| `finalizeRedemption` | 仮押さえ確定 | `FinalizationCommand` | `LedgerResult` | 決済確定後に減算 |
| `releaseReservation` | 仮押さえ解放 | `ReleaseCommand` | `LedgerResult` | 可用残高復元、解放イベント発行 |

#### 7.2.2 TierApplicationService

支出閾値・機能フラグ・分析入力を活用し、ティア評価と進行管理をカプセル化する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `evaluateTier` | ティア評価トリガ | `TierEvaluationCommand` | `TierResult` | 新ティア算出、特典調整 |
| `applyTierAdjustment` | ティア変更適用 | `TierUpdate` | `TierResult` | 進行テーブル更新、ティアイベント発行 |
| `scheduleReview` | 定期レビュー | `TierReviewCommand` | `void` | Quartz ジョブ登録 |

### 7.3 ドメインサービスクラス

#### 7.3.1 LedgerDomainService

ロイヤルティ取引の複式簿記ルール、バリデーション、補償処理を実装する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `applyAccrual` | 加算適用 | `PointsJournal`, `PointsBalance` | `PointsBalance` | ポイント加算、チェックサム更新 |
| `applyDeduction` | 減算適用 | `PointsJournal`, `PointsBalance` | `PointsBalance` | ポイント減算、非負を保証 |
| `applyReservation` | 仮押さえ適用 | `PointsReservation`, `PointsBalance` | `PointsBalance` | 残高を予約バケットへ移動 |
| `revertReservation` | 仮押さえ復元 | `PointsReservation`, `PointsBalance` | `PointsBalance` | 可用ポイントを復帰 |

#### 7.3.2 TierDomainService

ティア閾値、倍率、特典マッピングを機能フラグで上書き可能な形で管理する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `calculateTier` | ティア算出 | `TierProgress`, `SpendMetrics`, `FlagSnapshot` | `TierLevel` | 閾値とプロモーションを適用 |
| `calculateMultiplier` | 加算倍率算出 | `TierLevel`, `FlagSnapshot` | `BigDecimal` | プロモーション倍率決定 |
| `determinePerks` | 特典算出 | `TierLevel` | `TierPerks` | 特典リストを返却 |

### 7.4 リポジトリクラス

#### 7.4.1 PointsJournalRepository

ジャーナルエントリの永続化を担当し、パーティショニングと監査容易な取得パターンを提供する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | ジャーナル保存 | `PointsJournal` | `PointsJournal` | パーティションテーブルに書き込み |
| `findByCustomerId` | 顧客別取得 | `customerId`, `pageable` | `Page<PointsJournal>` | `(customer_id, occurred_at)` インデックス使用 |
| `findByReferenceId` | 参照 ID 検索 | `referenceId` | `Optional<PointsJournal>` | 反転処理を支援 |

#### 7.4.2 PointsBalanceRepository

楽観的ロックと投影再構築を含む残高スナップショットアクセスを提供する。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 残高保存 | `PointsBalance` | `PointsBalance` | バージョン付きレコード更新 |
| `findByCustomerIdForUpdate` | 残高ロック取得 | `customerId` | `Optional<PointsBalance>` | `SELECT FOR UPDATE` 使用 |
| `findProjectedBalance` | 投影取得 | `customerId` | `Optional<PointsBalanceProjection>` | マテリアライズドビュー参照 |

#### 7.4.3 PointsReservationRepository

仮押さえライフサイクル操作と失効検索を扱う。

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save` | 仮押さえ保存 | `PointsReservation` | `PointsReservation` | 失効タイムスタンプを保存 |
| `findActiveByCustomer` | 有効仮押さえ取得 | `customerId` | `List<PointsReservation>` | ステータスインデックス利用 |
| `findExpiringWithin` | 失効間近検索 | `Duration` | `List<PointsReservation>` | クリーンアップジョブで使用 |

### 7.5 イベント処理クラス

#### 7.5.1 LoyaltyEventConsumer

Sales、Payment、Cart、Coupon、Support からのインバウンドイベントを処理し、ロイヤルティ状態を調整する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onOrderCompleted` | ポイント加算 | `OrderCompletedEvent` | `void` | 台帳サービス呼び出し、ティア評価 |
| `onOrderCanceled` | 加算反転 | `OrderCanceledEvent` | `void` | 反転ジャーナル作成 |
| `onReturnClosed` | ポイント調整 | `ReturnClosedEvent` | `void` | 返品数量に応じて按分 |
| `onRedemptionRequest` | ポイント利用検証 | `CartCheckoutEvent` | `void` | サガ経由で仮押さえ |
| `onPaymentEvent` | 利用確定処理 | `PaymentEvent` | `void` | 確定または仮押さえ解放 |

#### 7.5.2 LoyaltyEventPublisher

台帳・仮押さえ・ティア・失効イベントを公開し、スキーマ検証と署名要件を満たす。

| メソッド | 説明 | パラメータ | 戻り値 | イベント公開 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | アウトボックスバッチ公開 | なし | `void` | アウトボックス読み出し、署名、Service Bus へ送信 |
| `publishEvent` | 単一イベント公開 | `LoyaltyDomainEvent` | `void` | JSON シリアライズ、`schema_version` と `traceId` 付与 |
| `markPublished` | 発行済みマーク | `eventId` | `void` | ステータス更新、リトライ回数更新 |

## 8. 他マイクロサービスとの連携設計

### 8.1 連携アーキテクチャ

ポイントサービスは、利用で Payment Cart、加算トリガで Sales、返品調整で Support、ボーナスキャンペーンで Coupon、顧客通知で Notification と統合する。
非同期メッセージングが大半のワークフローを支え、リアルタイム残高照会や利用には同期 REST／gRPC アダプタを限定的に使用する。
サガが利用フローを調整し、支払い認証失敗や注文キャンセル発生時に補償が実行される。

```mermaid
sequenceDiagram
  participant Cart
  participant Loyalty
  participant Sales
  participant Payment
  participant Notification

  Sales->>Loyalty: Order.Order.Completed
  Loyalty->>Loyalty: ポイント加算、Loyalty.Points.Accrued 発行
  Cart->>Loyalty: Redeem points request
  Loyalty->>Cart: Loyalty.Points.Reserved
  Payment-->>Loyalty: Payment.Payment.Captured
  Loyalty->>Notification: Loyalty.Points.Accrued / Tier updates
```

連携原則:

1. すべてのロイヤルティ関連呼び出し・イベントで `traceparent`、`x-correlation-id`、サガ ID を伝播する。
2. Payment Cart、Sales、Notification とのコンシューマ駆動契約を維持し、スキーマドリフトを早期検知する。
3. ジャーナル参照 ID と仮押さえトークンでイベントハンドラを冪等化する。
4. 同期連携は低レイテンシの残高照会に限定し、時間のかかるワークフローには非同期補償を用いる。
5. プライバシー要件に従い、ログとイベントでは顧客識別子をハッシュ化した代替値で扱う。

### 8.2 イベント連携フロー

#### 8.2.1 加算とティア進行フロー

```mermaid
flowchart TD
  CompleteOrder[Order Completed] --> Accrue[Accrue Points]
  Accrue --> EvaluateTier[Evaluate Tier]
  EvaluateTier --> EmitAccrual[Emit Loyalty.Points.Accrued]
  EvaluateTier --> EmitTier[Emit Loyalty.Tier.Updated]
  EmitAccrual --> Notify[Notification Service reminders]
  EmitTier --> Analytics[Analytics updates tier dashboards]
```

#### 8.2.2 利用と補償フロー

```mermaid
flowchart TD
  RedeemRequest[Checkout Redeem Request] --> Reserve[Reserve Points]
  Reserve --> EmitReserved[Emit Loyalty.Points.Reserved]
  EmitReserved --> AwaitPayment[Await Payment Capture]
  AwaitPayment -->|Success| Deduct[Finalize Deduction]
  AwaitPayment -->|Failure| Release[Release Reservation]
  Deduct --> EmitDeduct[Emit Loyalty.Points.Deducted]
  Release --> EmitRelease[Emit Loyalty.Points.ReservationReleased]
```

### 8.3 データ整合性確保

#### 8.3.1 イベント順序保証

- アウトボックスエントリは顧客単位で保存し、Service Bus セッションにハッシュ化した `customerId` を使用して順序を維持する。
- コンシューマは `journalId` や `reservationId` を追跡し、重複イベントを排除して冪等性を確保する。
- ジャーナルタイムスタンプとパーティション順を利用するリプレイツールで決定的な再処理を実現する。

#### 8.3.2 キャッシュ整合性管理

Redis 投影は `loyalty:balance:{customerId}` と `loyalty:tier:{customerId}` をキーとする。
台帳コミット直後にキャッシュ更新を行い、失効ジョブでの無効化を組み合わせて陳腐化を最小化する。キャッシュミスやバージョン不一致時は PostgreSQL にフォールバックする。

```mermaid
flowchart TD
  JournalCommit[Journal Commit] --> UpdateCache[Update Redis]
  UpdateCache --> PublishEvent[Publish Outbox Event]
  PublishEvent --> ProjectionConsumer[Projection Consumer]
  ProjectionConsumer --> Validate[Validate Projection State]
```

| 項目 | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| `availablePoints` | ジャーナルコミット直後 | 投影と残高テーブルの比較 |
| `tier` | ティア評価後 | ティア進行テーブルと照合 |
| `reservedPoints` | 仮押さえ変更直後 | 仮押さえテーブルとの整合性 |

### 8.4 連携エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- Notification、Payment などの下流への一時的失敗は指数バックオフ（100ms, 300ms, 700ms）とジッターで再試行し、3 回失敗で DLQ へ送る。
- 取り扱えないビジネスエラー（ポイント不足、不正検知）は RFC7807 問題応答を返し、補償イベントを発行する。
- DLQ サイズと `loyalty.redemption.failure.count`、`loyalty.expiration.job.duration` などのロイヤルティ特有メトリクスを監視し、アラートを起動する。
- キャンペーン負荷増大時の連鎖障害を防ぐため、クーポンボーナス連携にサーキットブレーカーを導入する。

戦略解説:

- 二重減算を防ぎ、上流サービスへ透明性の高い失敗状態を提供することで財務精度を確保する。
- プラットフォームレジリエンスポリシーと一致し、ロイヤルティ固有インシデントの迅速な検知と復旧を可能にする。

#### 8.4.2 データ修復・リカバリ機能

運用ツールは RBAC 管理の下で台帳再照合、イベントリプレイ、投影再構築を安全に実行できる。

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutbox(customerId, fromEventId)` | 顧客単位でロイヤルティイベントを再送 | Admin CLI / ジョブ |
| `rebuildBalanceProjection(customerId)` | ジャーナルから残高投影を再構築 | Admin API |
| `reconcileJournal(orderId)` | 注文に紐づくジャーナルを照合 | Admin API |
| `rerunExpiration(batchId)` | 失効バッチを再実行 | Admin API |

```mermaid
flowchart TD
  Detect[Detect anomaly] --> Identify[Identify affected customer]
  Identify --> Choose{Remediation}
  Choose -- Outbox gap --> ReplayOutbox[Replay Outbox]
  Choose -- Projection drift --> RebuildProjection[Rebuild Projection]
  Choose -- Journal mismatch --> ReconcileJournal[Reconcile Journal]
  Choose -- Expiration issue --> RerunExpiration[Rerun Expiration]
  ReplayOutbox --> Verify[Verify results]
  RebuildProjection --> Verify
  ReconcileJournal --> Verify
  RerunExpiration --> Verify
  Verify --> Close[Close incident]
```

## 9. 具体的な運用連携シナリオ

### 9.1 季節ボーナスキャンペーン加算

ピークシーズンの新商品投入に合わせ、期間限定のプロモーション倍率をサポートする。

#### 9.1.1 キャンペーン有効化

```mermaid
flowchart TD
  Marketing[Marketing configures campaign] --> FlagUpdate[Feature flag update]
  FlagUpdate --> CacheRefresh[Point Service refreshes cache]
  CacheRefresh --> ApplyMultiplier[Apply campaign multiplier]
```

詳細手順:

1. マーケティングチームが Azure App Configuration で `FEAT_LOYALTY_TIER_ACCELERATION` を倍率設定とともに切り替える。
2. ポイントサービスが `FeatureFlag.Updated` を取り込み、倍率キャッシュを更新し閾値を検証する。
3. 以降の `Order.Order.Completed` イベントが倍率を適用してポイントを加算し、Analytics 用にイベントへメタデータを付加する。
4. Notification Service が `Loyalty.Points.Accrued` のメタデータを利用して対象顧客へボーナス通知を送信する。

#### 9.1.2 キャンペーン清算

```mermaid
flowchart TD
  CampaignEnd[Campaign ends] --> FlagDisable[Disable flag]
  FlagDisable --> NormalAccrual[Return to standard accrual]
  NormalAccrual --> Analytics[Analytics reconciles uplift]
```

詳細手順:

1. キャンペーン期間終了後に機能フラグを無効化する。
2. ポイントサービスは通常倍率へ戻り、キャンペーン終了ログを残す。
3. Analytics Service が `Loyalty.Points.Accrued` のメタデータを用いて効果を精算し ROI を算出する。

### 9.2 失効リマインダーワークフロー

失効予定ポイントを顧客に十分な余裕を持って通知する。

#### 9.2.1 失効スケジューリング

```mermaid
flowchart TD
  Accrual[Points Accrued] --> Schedule[Schedule expiration]
  Schedule --> Store[Persist expiration entry]
```

詳細手順:

1. 各加算時にポリシー（例: 24 か月）に基づき失効日を計算する。
2. `points_expiration` テーブルにリマインダーリードタイム付きで登録する。
3. Quartz ジョブが毎日実行され、例えば 14 日以内に失効するエントリを検出する。

#### 9.2.2 リマインダー送信

```mermaid
flowchart TD
  JobRun[Expiration job] --> EmitAlert[Emit Loyalty.Points.AlertIssued]
  EmitAlert --> NotificationSvc[Notification Service sends reminder]
  NotificationSvc --> UpdateStatus[Updates expiration history]
```

詳細手順:

1. ジョブが `Loyalty.Points.AlertIssued` イベントを発行し、失効予定ポイントを通知する。
2. Notification Service が対象メール／プッシュを配信し、パーソナライズされた提案を含める。
3. 失効履歴が結果と反応率を記録し、分析に活用する。

### 9.3 返品・返金調整シナリオ

部分返品時のポイント調整を行い、台帳整合性を維持する。

```mermaid
flowchart TD
  ReturnApproved[Return approved] --> CalculateAdjustment[Calculate point adjustment]
  CalculateAdjustment --> CreateReversal[Create reversal journal]
  CreateReversal --> EmitEvents[Emit deduction or accrual]
  EmitEvents --> NotifyCustomer[Notify customer of adjustment]
```

詳細手順:

1. Support Service が `Return.RMA.Closed` を配信し、再販可能数量と返金額を通知する。
2. ポイントサービスが返金額に比例したポイント調整を計算する。
3. 反転ジャーナルを作成し、必要に応じて再販品向けに再加算する。
4. 顧客に残高調整の通知を送信する。

### 9.x まとめ

ポイントサービスは金融グレードの会計管理をイベント駆動連携と組み合わせ、レジリエンス・プロモーション機動性・顧客エンゲージメントを実現する。Payment Cart、Sales、Support、Coupon、Notification、Analytics と連携しながら、正確性と柔軟性を両立する。

## 10. 並行制御と競合対策

### 10.1 同時リクエスト制御設計

台帳更新は残高スナップショットの楽観的ロックと外部コマンドの冪等キーで高負荷下でも整合性を保つ。
仮押さえは `reservationId` をキーにした Redis 分散ロックを用い、ノード間での重複処理を防ぐ。
バッチジョブは顧客ハッシュレンジでワークロードを分割し、加算・失効スイープ中のホットスポットを回避する。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| Point Service | ロイヤルティ台帳、ティア、失効 | 楽観的ロック、複式簿記 |
| Sales Management Service | 注文ライフサイクル | 加算トリガ発行、ティア更新受信 |
| Payment Cart Service | ポイント利用調整 | 仮押さえ要求、仮押さえイベント処理 |
| Notification Service | 顧客通知 | 警告・ティア更新イベントの消費 |
| Analytics Service | ロイヤルティ分析 | 台帳・ティアイベントの消費 |
| Support Service | 返品調整 | 台帳補正イベントの発行 |

#### 10.1.2 並行制御実装アプローチ

台帳操作は残高更新とジャーナル挿入を 1 トランザクションで包み、楽観ロック失敗時は指数バックオフで再試行する。
Redis セマフォを用いて顧客単位の同時利用試行を制限し、不正利用やレースコンディションを軽減する。
失効ジョブは advisory lock で重複実行を防ぎ、処理済み行に印を付けて二重計上を回避する。

```mermaid
flowchart TD
  Command[Incoming Command] --> LoadBalance[Load balance with lock]
  LoadBalance --> ApplyJournal[Apply ledger operation]
  ApplyJournal --> Commit{Commit success?}
  Commit -- Yes --> UpdateCache[Update cache & outbox]
  Commit -- No --> Retry[Retry with backoff]
  Retry --> LoadBalance
```

#### 10.1.3 データベースレベル制御

テーブルは `version` カラムとトリガで更新履歴を監査テーブルへ記録し、ハッシュ化した顧客識別子を保持する。
ジャーナルテーブルは月次パーティションでクエリ性能と保守容易性を高める。

##### テーブル設計拡張

```sql
ALTER TABLE points_journal
  PARTITION BY RANGE (occurred_at);

ALTER TABLE points_balance
  ADD COLUMN customer_hash CHAR(64) NOT NULL,
  ADD COLUMN attributes JSONB DEFAULT '{}'::jsonb;
```

##### アトミック更新クエリ例

```sql
UPDATE points_balance
   SET available_points = available_points - :redeemed,
       reserved_points = reserved_points + :redeemed,
       updated_at = NOW(),
       version = version + 1
 WHERE customer_id = :customerId
   AND version = :expectedVersion;

UPDATE points_reservation
   SET status = 'FINALIZED',
       updated_at = NOW()
 WHERE id = :reservationId
   AND status = 'PENDING';
```

## 11. 可観測性とテレメトリ

### 11.1 ゴールデンシグナルと KPI

| メトリクス名 | 説明 | 目標 / 閾値 | 閾値超過時アクション |
| --- | --- | --- | --- |
| `loyalty.points.accrual.latency.p95` | ジャーナル永続化と `Loyalty.Points.Accrued` 発行までの時間 | p95 < 450ms 継続 | Postgres レイテンシ確認、アウトボックスワーカー状態確認、サービス Pod 追加 |
| `loyalty.reservation.failure.rate` | 仮押さえ失敗率 | 10 分平均 < 1% | Payment Cart の相関 ID 調査、不正検知・残高問題を確認、台帳照合作業 |
| `loyalty.outbox.backlog.count` | 2 分超滞留アウトボックス件数 | < 25 件 | ディスパッチャ Pod 状態確認、Service Bus 状態確認、管理 API で再送 |
| `loyalty.expiration.job.duration.p95` | 日次失効バッチの所要時間 | p95 < 3 分 | 顧客ハッシュ分割、Quartz スケジューラと DB インデックス確認 |
| `loyalty.tier.update.success.rate` | ティア再計算成功率 | ≥ 99.5% | 機能フラグ設定を検証、App Configuration の閾値見直し |
| `loyalty.event.dlq.depth` | ロイヤルティ系 DLQ メッセージ数 | 0 を維持 | DLQ 排出、スキーマドリフト原因調査、修正後に再送 |

ダッシュボード:

- **Grafana Loyalty Ledger Overview** – 上記ゴールデンシグナル、アウトボックス滞留ヒートマップ、仮押さえ成功率トレンド。
- **Azure Monitor Workbook – Loyalty Expiration Ops** – 失効ジョブ所要時間、バッチサイズ分布、DLQ 増加アラート。
- **Customer Experience Board** – ロイヤルティ残高 API レイテンシ、成功率、Sales 加算メトリクスとの相関。

### 11.2 ログとトレーシング標準

- 構造化 JSON ログ `{ts, level, service="loyalty", traceId, spanId, userHash, reservationId?, msg}` を出力し、`customerId` はプラットフォームソルトで SHA-256 化する。
- `journalId`、`tier`、`pointsDelta`、`eventType` などの台帳コンテキストを追加しつつ、生の PII や代替 PAN を出力しない。
- トレースには属性 `loyalty.flow`（`accrual`、`redemption`、`expiration`、`tier-eval`）を付与し、Azure Monitor や Jaeger でのフィルタリングを容易にする。
- 利用サガは 100%、失効ジョブは 50%、それ以外はデフォルト 10% をサンプリングし、Service Bus メッセージでも `traceparent` と `x-correlation-id` を伝搬する。

### 11.3 アラートとインシデントシグナル

| アラート | トリガ条件 | 通知チャネル | 参照ランブック |
| --- | --- | --- | --- |
| Accrual Latency Breach | `loyalty.points.accrual.latency.p95 > 450ms` が 15 分継続 | PagerDuty SEV2 | §14.1 |
| Outbox Backlog Rising | `loyalty.outbox.backlog.count > 25` が 5 分継続 | PagerDuty SEV2 | §14.2 |
| Expiration Job Failed | `loyalty.expiration.job.duration.p95` 欠損または Quartz 失敗イベント | Microsoft Teams #loyalty-ops | §14.3 |
| DLQ Growth | `loyalty.event.dlq.depth > 0` が 5 分継続 | PagerDuty SEV1 | §14.4 |
| Reservation Failure Spike | `loyalty.reservation.failure.rate > 0.01` が 10 分継続 | PagerDuty SEV2 | §14.5 |

Service Bus DLQ の可視化における Kusto クエリ例:

```kusto
AzureDiagnostics
| where ResourceProvider == "MICROSOFT.SERVICEBUS"
| where EntityName startswith "loyalty" and OperationName == "DeadLetterMessages"
| summarize dlqCount = count() by EntityName, bin(TimeGenerated, 5m)
| where dlqCount > 0
```

### 11.4 合成プローブとスモークテスト

- 毎時 k6 スモークスクリプトで実験用 API キーを使い、利用フロー（仮押さえ → キャプチャ → 解放）を模擬して Redis と Postgres の接続性を確認する。
- Azure Monitor の合成可用性テストで `/api/v1/loyalty/health`（Actuator）と `/api/v1/loyalty/customers/{testId}/balance` を監視し、投影の健全性を検証する。
- 週次で 100 名の顧客をサンプリングし、台帳スナップショットとジャーナル合計を比較する照合ジョブを実施し、異常値で `loyalty.audit.anomaly` メトリクスを発火する。

## 12. セキュリティとコンプライアンス

### 12.1 アクセス制御と認証

- REST API を OAuth2 リソースサーバーとして公開し、Azure Entra ID RS256 JWT を検証する。スコープ `loyalty.read`、`loyalty.write`、`loyalty.admin` を強制する。
- 管理エンドポイント（`/admin/v1`）は `roles` クレーム `admin` と条件付きアクセス（MFA）が必須で、API Management の IP 許可リストで防御する。
- サービス間呼び出しはマネージド ID を用い、共有クライアントシークレットを禁止する。Payment Cart と Sales のプリンシパルに最小権限スコープを付与する。

### 12.2 データ保護制御

- データ分類: `customerId` の代替ハッシュは `PII`、ジャーナルエントリは `SENSITIVE_ORDER` とし、PgCrypto + Key Vault 管理鍵で `monetary_value` と `checksum` を暗号化する。
- 生の決済トークンは保存せず、Payment Cart 提供のボールト参照のみ保持する。Redis キャッシュは TTL（≤ 15 分）と TLS + AUTH を設定する。
- ドメインイベントは HMAC-SHA256 で署名し、ヘッダー `X-Event-Signature` と `X-Event-Key-Id` を付与する。不明なキー ID は拒否し WARN ログを残す。

### 12.3 脅威検知とハードニング

- 手動管理操作（`/accruals`、`/deductions`）に Spring Cloud Gateway + bucket4j によるレート制限を設定する。
- パイプラインごとに OWASP Dependency Check（CVSS ≥7 で失敗）、SonarQube セキュリティプロファイル、Gitleaks によるシークレットスキャンを実施する。
- 台帳改ざん検知として、顧客ごとにジャーナルエントリへ前件を参照した SHA-256 チェックサムを持たせ、異常時は `Audit.Security.EventLogged` を発行する。

### 12.4 コンプライアンスと監査

- ジャーナルデータは 7 年以上保持し、GDPR 削除は代替鍵付け替えと匿名化ジョブで実施しながら台帳合計を維持する。
- 四半期ごとに RBAC と Key Vault アクセスポリシーの権限レビューを行い、コンプライアンス記録に証跡を残す。
- 毎月 SOX 対応パッケージとしてイベントスキーマ差分、アウトボックス再送ログ、照合レポートを提供する。

## 13. テストと QA 戦略

| テスト層 | ツール | フォーカス領域 | リスク軽減内容 |
| --- | --- | --- | --- |
| ユニット | JUnit 5, AssertJ, Mockito | 台帳ドメインルール、チェックサムチェーン、ティア計算 | ロジック回 regressions、財務誤り |
| コンポーネント | Spring Boot Test (slice) | REST コントローラ＋セキュリティフィルタ、アウトボックス永続化、Redis フォールバック | 認可設定ミス、シリアライズドリフト |
| コントラクト | Spring Cloud Contract, AsyncAPI スキーマテスト | Payment Cart/Support との REST、Notification/Analytics へのイベントスキーマ | スキーマドリフト、コンシューマ破壊 |
| 統合 | Testcontainers (PostgreSQL, Redis, Service Bus emulator) | 利用サガ、失効ジョブ、アウトボックスディスパッチャ | サービス間ワークフロー障害 |
| パフォーマンス | k6, Gatling | ピークシーズン加算 (500 TPS)、利用レイテンシ、失効バッチ負荷 | ホットパス競合、リソース枯渇 |
| カオス & レジリエンス | Toxiproxy, Resilience4j fault injection | Service Bus 障害、Redis レイテンシ、Postgres フェイルオーバー | レジリエンスギャップ、リトライ/CB 調整 |
| セキュリティ | ZAP baseline, dependency scanning, secrets lint | API 認可、入力サニタイズ、シークレット漏洩 | 脆弱性悪用 |

追加プラクティス:

- `Order.Order.Completed` の重複イベントでポイント二重加算が起きないことを検証する冪等性リグレッションスイートを実行する。
- 各パイプラインで台帳合計の二重仕訳不変条件を検証できる決定論的シードデータを維持する。
- 大幅なティアルール変更前に本番の 1% イベントを影 INT 用にシャドー比較する（機能フラグ `SAFE_LOYALTY_LEDGER_VERIFY`）。

## 14. 運用ランブック

### 14.1 加算レイテンシ悪化（SEV2）

1. Grafana パネル「Accrual Latency」でアラートを確認し、トレース ID を取得する。
2. Postgres メトリクス（`pg_stat_activity`、`points_journal` のロック）を確認し、待機イベントが多い場合は分析系をリードレプリカへ逃し、バッチジョブを間引く。
3. アウトボックスディスパッチャのログでリトライを確認し、滞留していればワーカーを増強し Service Bus のスループットユニットを検証する。
4. 必要に応じて Sales と連携しプロモーションキャンペーンを制限し、30 分間メトリクス改善を監視する。

### 14.2 アウトボックス滞留増加（SEV2）

1. `loyalty.outbox.backlog.count` と最古イベントのタイムスタンプを確認する。
2. ディスパッチャのヘルスチェックを検証し、ハングしている場合は Pod を再始動する。`/admin/v1/loyalty/replay-outbox` を `fromEventId` 指定で実行し、滞留を解消する。
3. Service Bus トピックでスロットリングや認証失敗がないか確認し、必要であれば資格情報をローテーション（マネージド ID 推奨）する。
4. 排出後、コンシューマの DLQ を照合して影響イベントを再送する。

### 14.3 失効ジョブ失敗（SEV2）

1. Quartz クラスタのログを確認し、ミスファイアやリーダー選出の問題がないか調べる。
2. Admin API `/admin/v1/loyalty/expiration/run` を `dryRun=true` で実行し、データセットの健全性を検証する。
3. データ破損が疑われる場合は `points_expiration` のインデックスを再構築し、週次パーティションを確認する。
4. 修復後にバッチを再実行し、`Loyalty.Points.AlertIssued` 発行が再開したことを確かめ、12 時間超の遅延がある場合は Support へ通知を依頼する。

### 14.4 DLQ 増大／イベントスキーマドリフト（SEV1）

1. DLQ メッセージをサンプリングし、`schema_version` やペイロード異常を確認する。
2. 影響を受けたコンシューマ（Notification, Analytics, Coupon）を特定し、ロールバックまたはスキーマ修正を調整する。
3. ホットフィックスや設定更新を適用し、コンシューマを確認後 Service Bus Explorer で DLQ を再送する。
4. スキーマ回帰を ADR に記録し、契約テストカバレッジを追加する。

### 14.5 仮押さえ失敗の急増（SEV2）

1. Payment Cart ID とログを相関させ、不正／スコアリングフラグや機能フラグ変更を確認する。
2. Redis 可用性を点検し、TTL 超過の仮押さえを管理スクリプトで一掃する。
3. 最近有効化した `SAFE_LOYALTY_FRAUD_RISK_CHECK` を一時的に無効化し影響を測る。
4. 台帳照合を実行し、孤立した仮押さえが無いことを確認し、Support へ顧客通知方針を共有する。

### 14.6 台帳照合異常（SEV2）

1. 対象顧客に対して `/admin/v1/loyalty/rebuild-projection` を実行する。
2. ジャーナルのチェックサム連鎖を再計算し、矛盾があればセキュリティチームへエスカレーションし `Audit.Security.EventLogged` を発行する。
3. アウトボックスイベントを再送し、下流投影の整合性を回復する。
4. 残余リスク評価とフォローアップタスク（DB メンテナンス、契約強化）を incident report に記録する。

### 14.7 ティア評価ドリフト（SEV3）

1. App Configuration の倍率／閾値更新を監査し、異常値をロールバックする。
2. 本番スナップショットを用いたサンドボックスでティア評価ジョブを走らせ、決定論的結果を確認する。
3. Analytics へダッシュボード調整を依頼し、マーケティングへティア特典一時停止を周知する。
4. ティア分布が直近 7 日平均から 10% 超乖離した際の自動アラートを追加する。

ランブックは四半期ごとにレビューし、更新はロイヤルティプロダクトオーナーと SRE リードの承認を記録する。
