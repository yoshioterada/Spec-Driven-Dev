# AI Advise サービス 詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

AI Advise サービスは Ski Shop プラットフォーム全体の取引ワークフローを補完する、パーソナライズされたギアおよびリゾートガイダンス体験を提供する。プロダクトメタデータ、ユーザー行動、ロイヤルティティア、在庫可用性、外部の天候フィードを合成し、最適な装備バンドル、サイズ、ワックス間隔を推奨する。このサービスはストアフロントおよびスタッフツール向けに会話型／埋め込み型のレコメンドフローを仲介し、継続的にプロファイリングベクターを再学習するフィードバックループを捕捉する。運用スコープには、独自埋め込みの管理、LangChain4j 1.6.0 パイプラインのオーケストレーション、助言結果の永続化、推論テレメトリの発行が含まれる。従来の検索、受注ライフサイクル、価格決定は他の境界づけられたコンテキストの責務である。

### 1.2 アーキテクチャ原則

- ほぼリアルタイムの在庫データと整合させ、在庫切れ商品や危険なリゾート状況を推奨しないようにする。
- CQRS 投影を用いて、コマンド取り込み（プロファイル拡張、フィードバック）と読み取り最適化されたガイダンス API を明確に分離する。
- LangChain4j チェーンをサーキットブレーカ、タイムアウト、バルクヘッドプール内で動作させ、上流チャネルを LLM レイテンシスパイクから防御する。
- 推論成果物をトランザクション・アウトボックスで永続化し、`Recommendation.*` イベントが分析・サポートツールに確実に到達するよう保証する。
- ログではユーザー識別子をハッシュ化し、プロンプト内の PII を最小化し、シークレットは Azure Key Vault のみから取得する。
- `FEAT_RECO_CONCIERGE` のようなフィーチャーフラグで新しい会話型 AI 体験を制御し、段階的ロールアウト指標を設定する。

### 1.3 技術スタック

| 技術分類 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語 & ランタイム | Java 21 (LTS) | バーチャルスレッドによるプロンプト並行調停を含むコア実装 |
| フレームワーク | Spring Boot 3.5.6 | REST レイヤ、設定、アクチュエータ、レジリエンス制御 |
| AI オーケストレーション | LangChain4j 1.6.0 | チェーン構築、ツールルーティング、プロンプトテンプレート、Azure OpenAI アダプタ |
| ベクターストア | Azure OpenAI Vector Store + Azure Cognitive Search ハイブリッド | ギア／仕様コーパスと行動コンテキストの埋め込み保存 |
| 永続化 | PostgreSQL 16 (aiadv スキーマ) | 特徴プロファイル、推論台帳、フィードバックキュー、アウトボックス |
| キャッシュ | Redis 7.2 | 低レイテンシのレコメンド投影、プロンプトキャッシュ、冪等性キー |
| メッセージング | Azure Service Bus Premium | ドメインイベントの取り込みと `Recommendation.*` テレメトリの発行 |
| 外部連携 | Azure OpenAI GPT-4o-mini、雪／天候 API | モデル推論、リゾート状況の取り込み |
| 可観測性 | OpenTelemetry、Micrometer、Azure Monitor | トレース、メトリクス、構造化ログ、推論レイテンシダッシュボード |
| シークレット & フラグ | Azure Key Vault、Azure App Configuration | API キー保護、フィーチャーフラグ制御 |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルド、CVE スキャン、ポリシー・アズ・コード デプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

コマンドハンドラは Azure Service Bus から購買、在庫、ロイヤルティシグナルを取り込み、同一 PostgreSQL トランザクション内で拡張された特徴ベクトルを永続化しアウトボックスレコードをキューする。ディスパッチャは `Recommendation.Model.ProfileUpdated`、`Recommendation.Suggestion.Generated`、`Recommendation.Model.InferenceLogged` イベントを発行し、分析、通知、サポートサービスに届ける。LangChain4j パイプラインはベクターストアとキャッシュからコンテキストを取得し、推論出力が最新の在庫・キャンペーン状態を反映するよう保証する。ジッター付きリトライとサーキットブレーカにより、上流フィードや LLM エンドポイントが劣化した際のフィードバックストームを防止する。

```mermaid
graph TD
  subgraph Event Ingestion
    ESB[Azure Service Bus<br/>domain topics] -->|Order.Order.Created| Ingest[Profile Ingestion Handler]
    ESB -->|Inventory.Stock.Adjusted| Ingest
    ESB -->|Loyalty.Points.Accrued| Ingest
    ESB -->|Campaign.Coupon.Issued| Ingest
  end
  Ingest -->|Persist profile & outbox| PG[(PostgreSQL aiadv)]
  PG --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Recommendation.* events| ESBOutbound[Azure Service Bus<br/>Recommendation topic]
  PG --> Redis[Redis Projection Cache]
  Redis --> Chains[LangChain4j Pipelines]
  subgraph Inference
    Chains -->|Hybrid search| VectorStore[Azure OpenAI Vector Store]
    Chains --> GPT[Azure OpenAI GPT-4o-mini]
    Chains --> Weather[Snow/Weather API]
  end
  Chains --> SuggestionAPI[REST Recommendation APIs]
  SuggestionAPI --> Consumers[Storefront & Staff BFF]
```

### 2.2 データ所有権と分離設計

| サービス | データ所有権 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| AI Advise Service | 独自レコメンド特徴と推論台帳 | 埋め込み、助言履歴、ユーザーフィードバック、プロンプトテンプレート | `feature_profile`、`behavior_event`、`recommendation_result`、`feedback_message`、`outbox_message` |
| Inventory Management Service | 在庫数量と予約 | 在庫可用性の単一情報源、安全在庫 | `inventory_item`、`stock_reservation` |
| Sales Management Service | 受注ライフサイクル | レコメンドシグナルに影響する購買履歴 | `order`、`order_item`、`shipment` |
| Point Service | ロイヤルティ台帳 | パーソナライゼーションで消費するティアと残高データ | `point_ledger`、`tier_history` |
| Coupon Service | キャンペーンルール | 適格性の調整とプロモーションコンテキスト | `campaign`、`coupon_rule` |

### 2.3 イベント設計

#### 2.3.1 受信イベント（インカミング）

| イベント名 | ソース | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Order.Order.Created` | Sales Management | オーダー ULID、商品明細、顧客ハッシュ、注文チャネル、予約参照 | 購買ベクトルを更新し、補完アクセサリ埋め込みを強化し、購入後フォローアップをスケジュール |
| `Inventory.Stock.Adjusted` | Inventory Management | SKU、倉庫、利用可能数量、安全在庫指標 | 利用不可 SKU を減点し、プロンプトコンテキストにバックオーダー警告を付加 |
| `Loyalty.Points.Accrued` | Point Service | 顧客ハッシュ、ティア、加算理由、残高変化 | ティア別レコメンド重みを調整し、マイルストーン達成時に祝福メッセージをトリガ |
| `Campaign.Coupon.Issued` | Coupon Service | キャンペーン ID、クーポン種別、対象セグメント、有効期間 | プロンプトコンテキストにアクティブなインセンティブを付加し、併用ルールを順守 |
| `Cart.Cart.CheckedOut` | Payment Cart | カート概要、適用クーポン、後払いステータス | A/B テスト個別化とアップセルフォローを誘導する購買意図を捕捉 |
| `Notification.Message.Delivered` | Notification Service | メッセージ ID、テンプレートコード、配信結果 | コンテンツ効果の強化学習シグナルに供給し、エンゲージメントを評価 |

#### 2.3.2 発行イベント（アウトゴーイング）

| イベント名 | 宛先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Recommendation.Model.ProfileUpdated` | Analytics、Support、User Management | 顧客ハッシュ、プロファイルバージョン、主要な特徴変化 | プロファイル拡張ジョブが新規埋め込みを永続化した直後 |
| `Recommendation.Suggestion.Generated` | Notification、Payment Cart、Sales | レコメンド ID、推奨 SKU、理由コード、信頼度、適用キャンペーン ID | 同期 API 呼び出し完了直後 |
| `Recommendation.Model.InferenceLogged` | Analytics、Logging & Audit | 推論 ID、チェーンレイテンシ、LLM トークン利用量、適用フィーチャーフラグ、結果ステータス | 推論テレメトリを台帳に書き込んだ後 |
| `Recommendation.Feedback.Received` | Analytics、Product Management | フィードバック ID、チャネル、センチメントスコア、フォローアップ要否 | フィードバック永続化と分類完了時 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

サービスはドメイン知識をインターフェースから隔離するヘキサゴナルレイヤリングを採用する。REST またはイベントアダプタが入力をアプリケーションコマンドに正規化し、プロンプト選択、ベクターストア照会、LangChain4j チェーン呼び出しを担うドメインサービスをオーケストレーションする。永続化アダプタは PostgreSQL やベクターストア連携を扱い、アウトバウンドポートは Service Bus 発行や外部天候・モデル API をカプセル化する。可観測性とセキュリティの横断関心事はプラットフォームスタータに集約され、全レイヤで一貫したトレーシング、メトリクス、ポリシー適用を実現する。

```mermaid
graph TD
  UI[REST Controllers / Event Listeners] --> APP[Application Services]
  APP --> DOMAIN[Domain Services & Aggregates]
  DOMAIN -->|Ports| ADAPTERS[Persistence, Vector Store, External API Adapters]
  ADAPTERS --> INFRA[PostgreSQL / Redis / Azure OpenAI / Weather API]
  APP --> OUTBOX[Outbox Publisher]
  OUTBOX --> BUS[Azure Service Bus]
  PLATFORM[Resilience, Telemetry, Security] -.-> UI
  PLATFORM -.-> APP
  PLATFORM -.-> DOMAIN
```

### 3.2 コンポーネント間連携

推論パイプラインは複数コンポーネントを協調させる。アプリケーションサービスは Redis からプロファイル投影を取得し、ドメインサービスにコンテキスト組み立てを委譲、LangChain4j チェーンが Azure OpenAI Vector Store と Cognitive Search のハイブリッド検索を指揮する。チェーンは天候取得ツールやキャンペーンルール解決を呼び出してから、調整済み推奨を返す。結果はキャッシュされ、永続化され、アウトボックス経由で発行される。フィードバック取り込みも同様の経路でセンチメント分類を行いプロファイルストアを更新する。外部呼び出し層ごとにサーキットブレーカを設け、カスケード遅延を防ぐ。

```mermaid
graph TD
  Client -->|GET /recommendations| RestCtrl
  RestCtrl --> RecApp[RecommendationApplicationService]
  RecApp --> Cache[Redis Projection]
  RecApp --> DomainSvc[RecommendationEngine]
  DomainSvc --> Chain[LangChain4j Chain]
  Chain --> Vector[Azure OpenAI Vector Store]
  Chain --> Search[Azure Cognitive Search]
  Chain --> WeatherTool[Weather Tool Adapter]
  Chain --> GPT
  DomainSvc --> Repo[RecommendationResultRepository]
  Repo --> Outbox
  Outbox -->|Recommendation.*| ServiceBus
  RecApp --> ProjectionUpdate[Projection Refresher]
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

特徴エンティティは正規化された行動シグナル、埋め込み、助言結果をカプセル化する。`RecommendationProfile` は顧客ごとの特徴ベクトルをモデル化し、埋め込みとティア別重みを不変値オブジェクトで保持する。`BehaviorEvent` は再学習に供する時系列インタラクションを捕捉する。`RecommendationResult` は推論出力を出典、キャンペーン適用、成功指標とともに永続化する。エンティティは最大埋め込みドリフト閾値などの不変条件を保護しつつ更新をマージするドメイン振る舞いを提供する。

```mermaid
classDiagram
  class RecommendationProfile {
    +ULID id
    +ULID customerIdHash
    +Map<String,Double> preferenceWeights
    +EmbeddingVector latestVector
    +TierSnapshot tier
    +updateFromOrder(orderData)
    +applyFeedback(feedback)
    +requireDriftWithinThreshold(newVector)
  }
  class BehaviorEvent {
    +ULID id
    +ULID profileId
    +EventType type
    +Instant occurredAt
    +Map<String,String> attributes
  }
  class RecommendationResult {
    +ULID id
    +ULID profileId
    +List<String> recommendedSkuIds
    +List<String> justificationCodes
    +double confidence
    +boolean campaignApplied
    +Instant generatedAt
  }
  RecommendationProfile "1" -- "*" BehaviorEvent : captures
  RecommendationProfile "1" -- "*" RecommendationResult : produces
```

#### 4.1.2 サービスクラス

ドメインサービスはコアレコメンドロジックをカプセル化する。`RecommendationEngine` はプロンプト組立、ベクタ取得、LangChain4j チェーン実行をオーケストレーションする。`SizingAdvisorService` はバイオメカニクスのヒューリスティクスとテレメトリを用いてサイズガイダンスを算出する。`ResortInsightService` は天候 API を消費し、プロンプト向けにリゾート状況をキャッシュする。サービスは永続化、ベクターストア、外部連携へのポートを明示し、テストや将来のリファクタリングに備える。

```mermaid
classDiagram
  class RecommendationEngine {
    -VectorStorePort vectorStore
    -InferenceClient llmClient
    -InventoryPort inventoryPort
    -CampaignPort campaignPort
    +generateSuggestions(profile, context): RecommendationResult
    +logInference(result, metrics)
  }
  class SizingAdvisorService {
    -SizingRuleRepository rules
    +advise(profile, skuAttributes): SizingAdvice
  }
  class ResortInsightService {
    -WeatherClient weatherClient
    -CachePort cache
    +getResortBrief(resortCode): ResortInsight
  }
  RecommendationEngine ..> SizingAdvisorService
  RecommendationEngine ..> ResortInsightService
```

### 4.2 シーケンス図

LangChain4j 駆動のワークフローは複数サービスと連携して一貫した体験を保つ。最初のシナリオは Payment Cart Service によるチェックアウト時アップセル推奨のトリガを示す。2 番目は購入後アンケートに続く Notification Service からのフィードバック取り込みを追跡する。

#### 4.2.1 Payment Cart Service との連携シーケンス

```mermaid
sequenceDiagram
  participant CartSvc as Payment Cart Service
  participant AIAPI as AI Advise REST API
  participant RecApp as RecommendationApplicationService
  participant Engine as RecommendationEngine
  participant Vector as Vector Store
  participant GPT as Azure OpenAI
  participant Inv as Inventory Service

  CartSvc->>AIAPI: POST /api/v1/recommendations/checkout
  AIAPI->>RecApp: map to RecommendCheckoutCommand
  RecApp->>Engine: generateSuggestions(command)
  Engine->>Vector: similaritySearch(profileEmbedding)
  Engine->>Inv: fetchSkuAvailability(skuIds)
  Engine->>GPT: invokeLangChainPrompt(context)
  GPT-->>Engine: recommendations + reasoning
  Engine->>RecApp: RecommendationResult
  RecApp->>AIAPI: 200 OK payload
  RecApp->>Outbox: enqueue Recommendation.Suggestion.Generated
  Outbox->>ServiceBus: publish event
```

#### 4.2.2 Notification Service との連携シーケンス

```mermaid
sequenceDiagram
  participant Notif as Notification Service
  participant FeedAPI as Feedback API
  participant FeedbackApp as FeedbackApplicationService
  participant Classifier as FeedbackClassifier
  participant Repo as FeedbackRepository
  participant Dispatcher as Outbox Dispatcher

  Notif->>FeedAPI: POST /api/v1/recommendations/feedback
  FeedAPI->>FeedbackApp: submitFeedback(command)
  FeedbackApp->>Classifier: classifySentiment(command)
  Classifier->>LangChain4j: evaluateFeedback
  LangChain4j-->>Classifier: sentiment score, topics
  Classifier-->>FeedbackApp: FeedbackAnalysis
  FeedbackApp->>Repo: persist feedback & profile adjustments
  FeedbackApp->>Dispatcher: enqueue Recommendation.Feedback.Received
  Dispatcher->>ServiceBus: publish event
```

## 5. ER 図設計

AI Advise スキーマは分析リッチさとトランザクション効率を両立するため、プロファイル、行動、結果、フィードバックを正規化して保持する。埋め込みはベクトルバージョン管理のメタデータとともにバイト配列で保存する。外部キーはプロファイル中心アグリゲートの参照整合性を強制し、パーティション化テーブルは推論履歴を保持して可観測性を強化する。

### 5.1 データベース設計

```mermaid
erDiagram
  FEATURE_PROFILE {
    ULID id PK
    ULID customer_hash
    JSONB preference_weights
    BYTEA embedding
    VARCHAR embedding_model
    VARCHAR tier
    TIMESTAMP updated_at
  }
  BEHAVIOR_EVENT {
    ULID id PK
    ULID profile_id FK
    VARCHAR type
    JSONB attributes
    TIMESTAMP occurred_at
  }
  RECOMMENDATION_RESULT {
    ULID id PK
    ULID profile_id FK
    JSONB recommendations
    JSONB reasoning_tokens
    DOUBLE confidence
    BOOLEAN campaign_applied
    TIMESTAMP generated_at
  }
  FEEDBACK_MESSAGE {
    ULID id PK
    ULID profile_id FK
    VARCHAR channel
    JSONB payload
    VARCHAR sentiment
    BOOLEAN action_required
    TIMESTAMP received_at
  }
  OUTBOX_MESSAGE {
    ULID id PK
    VARCHAR event_type
    JSONB payload
    TIMESTAMP created_at
    VARCHAR status
  }
  FEATURE_PROFILE ||--o{ BEHAVIOR_EVENT : captures
  FEATURE_PROFILE ||--o{ RECOMMENDATION_RESULT : produces
  FEATURE_PROFILE ||--o{ FEEDBACK_MESSAGE : receives
```

### 5.2 データベース制約・インデックス設計

| テーブル | 制約／インデックス | 目的 |
| --- | --- | --- |
| `feature_profile` | `UNIQUE (customer_hash)` | ユーザーハッシュごとに 1 つのアクティブプロファイルを保証 |
| `feature_profile` | `GIN (preference_weights jsonb_path_ops)` | 行動分析のアドホッククエリを高速化 |
| `behavior_event` | `INDEX (profile_id, occurred_at DESC)` | プロンプト組み立て時の最新行動取得を最適化 |
| `recommendation_result` | `PARTITION BY RANGE (generated_at)` | 保持ポリシーとアーカイブエクスポートをサポート |
| `feedback_message` | `INDEX (profile_id, sentiment)` | ネガティブフィードバックのトリアージを迅速化 |
| `outbox_message` | `INDEX (status, created_at)` | ディスパッチャのポーリング効率を向上 |

## 6. RESTful API エンドポイント設計

### 6.1 レコメンド API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/recommendations/checkout` | カートコンテキストに整合したチェックアウト時アップセル推奨を生成 | ボディ: `CheckoutRecommendRequest`（cartId, skuIds, channel, locale, featureFlags）; ヘッダ: `Authorization`, `Idempotency-Key` | ランク済み SKU、理由、信頼度、適用キャンペーンを含む `RecommendationResponse` |
| GET | `/api/v1/recommendations/profiles/{customerHash}` | 顧客ハッシュのプロファイルスナップショットと最新助言を取得（スタッフ向け） | パス: `customerHash`; クエリ: `includeHistory` フラグ | 埋め込みメタデータ、最近の結果、ティア補正を含む `RecommendationProfileView` |
| POST | `/api/v1/recommendations/conversation` | LangChain4j ツールを利用した会話型 AI コンシェルジュを開始 | ボディ: `ConversationTurn`（messages[]、contextHints）; ヘッダ: `Authorization`, `X-Session-Id` | アシスタント応答、推奨アクションを含むストリーミング SSE または分割 JSON |

### 6.2 フィードバック & テレメトリ API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/recommendations/feedback` | レコメンド結果に対するユーザー／スタッフフィードバックを送信 | ボディ: `FeedbackRequest`（recommendationId, sentiment, comments, channel）; ヘッダ: `Authorization` | 処理ステータスとフォローアップトークンを含む `FeedbackAcknowledgement` |
| GET | `/api/v1/recommendations/metrics` | 運用ダッシュボード向けモデルテレメトリを取得（管理者スコープ） | クエリ: `rangeStart`, `rangeEnd`, `metric[]`; ヘッダ: `Authorization` | レイテンシパーセンタイル、成功率、トークン利用量を含む `RecommendationMetricsResponse` |
| POST | `/api/v1/recommendations/profile-retrain` | スタッフエスカレーション向けにプロファイル再学習をトリガ | ボディ: `RetrainCommand`（customerHash, reason, overrides）; ヘッダ: `Authorization`, `Idempotency-Key` | ジョブ ID と完了見込みを含む `RetrainReceipt` |

### 6.3 モデルガバナンス API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/recommendations/models` | デプロイ済みプロンプト／チェーンのバージョンとロールアウト状況一覧 | クエリ: `includeDrafts`; ヘッダ: `Authorization` | バージョンメタデータ、フィーチャーフラグ、ロールアウト率を含む `ModelVersionList` |
| PATCH | `/api/v1/recommendations/models/{chainId}` | 特定チェーンバージョンのロールアウト設定を更新 | パス: `chainId`; ボディ: `RolloutPatch`（rolloutPercentage, flagName, monitoringPlan）; ヘッダ: `Authorization`, `If-Match` | 更新後ロールアウト計画を含む `ModelVersionView` |
| POST | `/api/v1/recommendations/models/validate` | 合成シナリオを用いたプロンプト／チェーンのドライラン検証を実行 | ボディ: `ValidationCommand`（promptTemplateId, scenarios[]）; ヘッダ: `Authorization` | シナリオスコアとガードレール違反を列挙する `ValidationResult` |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 RecommendationResource

同期レコメンド要求を処理し、キャッシュ参照、アプリケーションサービス呼び出し、レスポンス整形をオーケストレーションする。冪等性ヘッダを検証し、認可スコープが顧客／スタッフロールに合致することを確認し、ハッシュ化した識別子で監査ログを出力する。LangChain4j やベクターストア失敗は RFC7807 レスポンスに変換し、トレース ID を保持する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `checkoutRecommendations(request, idempotencyKey)` | チェックアウトアップセル推奨を生成 | `CheckoutRecommendRequest`, `String idempotencyKey` | `RecommendationResponse` | リクエスト検証、Redis からコンテキスト補完、`RecommendationApplicationService` 呼び出し、メトリクス発行 |
| `getProfile(customerHash, includeHistory)` | プロファイルスナップショット取得 | `String customerHash`, `boolean includeHistory` | `RecommendationProfileView` | スタッフ権限チェック、投影クエリ、センシティブメタデータのマスキング |
| `conversation(turn, sessionId)` | 会話型コンシェルジュ対話を管理 | `ConversationTurn`, `String sessionId` | `Flux<ConversationChunk>` | LangChain4j ストリーミングチェーンへのルーティング、レート制御、テレメトリ送出 |

#### 7.1.2 FeedbackResource

定性フィードバックと再学習コマンドを収集し、スロットリングポリシーを適用する。リソースはアプリケーションサービスへコマンドを渡し、ULID 相関 ID を用いたフォローアップ追跡を支援する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `submitFeedback(request)` | ユーザー／スタッフフィードバックを取り込み | `FeedbackRequest` | `FeedbackAcknowledgement` | フィードバック永続化、センチメント分類、アウトボックスイベントキュー |
| `getMetrics(rangeStart, rangeEnd, metric)` | 集計テレメトリ取得 | `Instant rangeStart`, `Instant rangeEnd`, `List<String> metric` | `RecommendationMetricsResponse` | 管理者認可、分析投影クエリ、チャート整形 |
| `scheduleRetrain(command, idempotencyKey)` | プロファイル再学習をトリガ | `RetrainCommand`, `String idempotencyKey` | `RetrainReceipt` | スタッフ権限検証、再学習ジョブキュー、監査イベント発行 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 RecommendationApplicationService

プロファイル投影、外部キャンペーンコンテキスト、在庫可用性を統合しレコメンド生成を調整する。キャッシュ補充、フォールバック戦略（LLM 利用不可時は人気商品など）を管理し、推論結果とアウトボックスレコードをトランザクションで書き込む。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `generateCheckoutAdvice(command)` | チェックアウトアップセル助言生成 | `RecommendCheckoutCommand` | `RecommendationResult` | ドメインサービス調整、フォールバック層適用、結果永続化 |
| `streamConversation(command)` | 会話型コンシェルジュを提供 | `ConversationCommand` | `Flux<ConversationChunk>` | LangChain4j ストリーミング制御、トークン利用監視 |
| `loadProfile(customerHash)` | プロファイルビュー取得 | `String customerHash` | `RecommendationProfileView` | 投影集約、マスキング適用、ドリフト指標算出 |

#### 7.2.2 FeedbackApplicationService

フィードバック送信を処理し、センチメント分類、プロファイル更新を行う。再学習要求が並列実行ポリシーに従うよう保証し、テレメトリイベントのアウトボックス発行を制御する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `submitFeedback(command)` | フィードバック永続化と分類 | `SubmitFeedbackCommand` | `FeedbackAcknowledgement` | フィードバック保存、分類器呼び出し、重み更新 |
| `retrieveMetrics(query)` | ダッシュボード用テレメトリ集計 | `MetricsQuery` | `RecommendationMetricsResponse` | 読み取りモデル照会、パーセンタイル計算、キャッシュ適用 |
| `scheduleRetrain(command)` | ターゲット再学習を開始 | `RetrainCommand` | `RetrainReceipt` | 条件検証、再学習タスク投入、監査トレイル発行 |

### 7.3 ドメインサービスクラス

#### 7.3.1 RecommendationEngine

ハイブリッド RAG を統括する中核ドメインサービス。Inventory-aware フィルタを強制し、フィーチャーフラグに基づきプロンプトテンプレートを選択し、LangChain4j チェーン実行と連携する。サービスは推論メトリクスを記録し、入力サニタイズでプロンプトインジェクションを防ぐ。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `generateSuggestions(profile, context)` | ランク付き推奨生成 | `RecommendationProfile`, `RecommendationContext` | `RecommendationResult` | ベクタ取得、在庫照会、チェーン呼び出し、結果フィルタ |
| `logInference(result, metrics)` | 推論テレメトリ永続化 | `RecommendationResult`, `InferenceMetrics` | `void` | 台帳書き込み、アウトボックス投入、メトリクス投稿 |

#### 7.3.2 FeedbackClassifier

LangChain4j 評価機能を使って定性フィードバックを分類し再学習緊急度を決定する。プロンプトテンプレートとセンチメント閾値をカプセル化し、今後の専用モデル置き換えを容易にする。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `classify(command)` | フィードバックセンチメント分析 | `SubmitFeedbackCommand` | `FeedbackAnalysis` | LangChain4j 評価チェーン呼び出し、センチメントスコアマッピング |
| `requiresFollowUp(analysis)` | エスカレーション判定 | `FeedbackAnalysis` | `boolean` | 閾値適用、重大問題を Support Service へ連携 |

## 8. 追加考慮事項

- **レジリエンス & バックプレッシャ**: LangChain4j 呼び出しは Resilience4j タイムアウト（2.5 秒）とチャネル別バルクヘッドを使用。サーキットブレーカは 60 秒間で失敗率 10% 超過で開き、キャッシュされた人気商品フォールバックで緩和する。
- **可観測性**: `recommendation.inference.latency.p95`、`recommendation.vector.search.cache_hit_ratio`、`recommendation.feedback.negative_rate` などのメトリクスを Grafana に可視化。OpenTelemetry 計測でチェーンステップをトレース。
- **セキュリティ & コンプライアンス**: プロンプトから PII を除去し、ユーザー識別子をソルト付きハッシュに置換。OpenAI キーや天候トークンなどのシークレットはマネージド ID で Key Vault から取得。監査ログは推論ごとに `actor`, `action`, `traceId` を記録する。
- **データガバナンス**: 埋め込みは 180 日超で再インデックス。395 日超の推論パーティションは Synapse にストリーミングし分析する。プロファイル削除要求は埋め込み匿名化ジョブを起動し、プライバシー規制に整合させる。
- **フィーチャーフラグ & ロールアウト**: 新チェーンは `FEAT_RECO_CHAIN_<name>` フラグで導入し、1% → 10% → 25% → 50% → 100% の段階的展開。ロールバックはフラグを元に戻し、1 分以内に旧チェーン構成へ復帰。

## 9. 可観測性 & テレメトリ

### 9.1 ゴールデンシグナル & KPI

| メトリクス名 | 説明 | 目標／閾値 | 閾値超過時アクション |
| --- | --- | --- | --- |
| `recommendation.inference.latency.p95` | 同期 API の LangChain4j パイプライン総遅延 | p95 < 750ms | §12.1 を参照しトレース分析、フォールバックテンプレート有効化 |
| `recommendation.chain.error.rate` | チェーン失敗率（10 分ローリング） | < 1.5% | §12.2 を実行し、プロバイダ上限やガードレールを確認 |
| `recommendation.vector.cache.hit_ratio` | Redis プロファイル／ベクター投影のヒット率 | > 0.82 | §12.1 手順 4 のキャッシュウォーマ実行、無効化イベント確認 |
| `recommendation.outbox.backlog.count` | 2 分超のアウトボックス行数 | < 20 行 | §12.3 でディスパッチャ復旧と Service Bus 状態確認 |
| `recommendation.feedback.negative_rate` | 否定的／安全フラグ付きフィードバック比率 | < 12% | §12.5 のエスカレーションを実施し、コンテンツフィルタ確認 |
| `recommendation.vector.drift.score` | 最終再学習基準に対する平均コサインドリフト | < 0.25 | §12.4 で再インデックスと特徴パイプライン検証 |

ダッシュボード:

- **Grafana – AI Advise Operations**: ゴールデンシグナル、トークン利用ヒストグラム、キャッシュヒット率、LangChain4j レイテンシヒートマップを表示。
- **Azure Monitor Workbook – Recommendation Health**: Service Bus スループット、アウトボックス滞留、DLQ 深度、フィーチャーフラグロールアウトを相関表示。
- **OpenTelemetry Trace Explorer**: `service.name="ai-advise"` と `recommendation.flow` 属性でトレースをフィルタし、インシデント時に深掘り。

### 9.2 ログ & トレース標準

- 単一行 JSON ログ `{ts, level, service="ai-advise", traceId, spanId, customerHash, chainId, promptTemplateId?, msg}` を出力し、`customerHash` はソルト付き SHA-256、自由記述は検閲する。
- すべての推論ログに `llmProvider`, `tokenCount`, `vectorStoreLatencyMs`, `fallbackUsed`, `featureFlag` フィールドを含める。
- チェックアウト推奨トレースは 100%、会話セッションは 50%、バックグラウンドジョブは 20% でサンプリングし、REST と Service Bus 発行で `traceparent`, `x-correlation-id`, `x-request-id` を伝搬。
- トレース属性 `recommendation.stage`（`ingest`, `vector-search`, `llm-call`, `post-process`）と `recommendation.guardrail`（boolean）を付与し、Azure Monitor と Jaeger でのトリアージを容易にする。

### 9.3 アラート & インシデントシグナル

| アラート | トリガ | チャネル | ランブック参照 |
| --- | --- | --- | --- |
| 推論レイテンシスパイク | `recommendation.inference.latency.p95 > 750ms` が 15 分継続 | PagerDuty SEV2 | §12.1 |
| チェーン失敗急増 | `recommendation.chain.error.rate > 0.015` が 10 分継続 | PagerDuty SEV2 | §12.2 |
| アウトボックス滞留増大 | `recommendation.outbox.backlog.count > 20` が 5 分継続 | PagerDuty SEV2 | §12.3 |
| ベクタードリフト閾値超過 | `recommendation.vector.drift.score > 0.25` が 30 分継続 | Teams #ai-advise-ops | §12.4 |
| セーフティフィードバックスパイク | `recommendation.feedback.negative_rate > 0.12` が 10 分継続 | PagerDuty SEV1 | §12.5 |

Kusto クエリ例 – LLM エラーレート監視:

```kusto
AppTraces
| where Resource == "ai-advise"
| where customDimensions["llmProvider"] == "AzureOpenAI"
| summarize failures = countif(severityLevel == 3), total = count()
          by bin(timestamp, 5m), chainId = tostring(customDimensions["chainId"])
| extend errorRate = failures * 1.0 / total
| where errorRate > 0.015
```

### 9.4 合成プローブ & スモークテスト

- 毎時の GitHub Actions ワークフローがサンドボックスプロファイルを使用してチェックアウトおよび会話フローを合成実行し、チェーン健全性、Redis キャッシュウォーマ、フォールバックロジックを検証する。
- Azure Monitor 可用性テストが `/api/v1/recommendations/checkout` を定期的に呼び出し、応答ボディのハッシュが期待値と一致することを要求する。
- 週次のカオスドリルでは Toxiproxy で Azure OpenAI に 300ms の遅延と 429 応答を注入し、サーキットブレーカとレジリエンスメトリクスを検証する。
- リリース前検証ジョブは匿名化した直近 1,000 件の本番コンテキストをダークモード（`SAFE_RECO_DARK_LAUNCH`）で再プレイし、ガードレール閾値との乖離を比較する。

## 10. セキュリティ & コンプライアンス

### 10.1 アクセス制御 & 認証

- REST エンドポイントは Azure Entra ID RS256 JWT を検証する OAuth2 リソースサーバとして動作し、スコープ `reco.read`, `reco.write`, `reco.admin` を持つ。会話 API は `roles` クレーム `customer` または `staff` を要求する。
- 内部サービス利用者（Payment Cart、Frontend BFF、Support）はマネージド ID を通じて必要最小限のアプリロール（`reco.recommend`, `reco.feedback`, `reco.telemetry`）を取得する。
- 管理系モデルガバナンスエンドポイントは条件付きアクセス MFA、API Management の IP 許可リスト、`Idempotency-Key` ヘッダを必須とする。

### 10.2 データ保護制御

- 埋め込み、プロンプトテンプレート、行動イベントは `SENSITIVE_ORDER` として扱い、ソルト付き `customer_hash` のみ保持し、ログとイベントからチャット全文（500 文字超）を除外する。
- `embedding`, `preference_weights`, `feedback_payload` カラムを PgCrypto で暗号化し、回転キーは Azure Key Vault で管理しマネージド ID でアクセスする。
- Redis ネームスペースは TLS 1.2+、ACL、最大 TTL 24 時間を強制し、フィーチャーフラグロールバックや GDPR 削除時にキャッシュをパージして陳腐化を防ぐ。
- ドメインイベントはアクティブキー ID 付き HMAC-SHA256 署名を含み、ペイロードから 500 文字を超えるチャット記録を省く。

### 10.3 脅威検知 & ハードニング

- LangChain4j ガードレールでプロンプトインジェクションフィルタを適用し、高リスク語句を含むリクエストを遮断、サニタイズ済み指紋で `Audit.Security.EventLogged` を発行する。
- Bucket4j による会話セッションの IP／アクセストークン単位レート制限を実装し、過剰なスロットリングを検知したら `SAFE_RECO_READ_ONLY_MODE` フラグを有効化する。
- CI では OWASP Dependency Check、Trivy（コンテナ）、SonarQube セキュリティゲート（CVSS ≥7 で失敗）、Gitleaks スキャンを実行する。
- トークン利用量の異常を検知する仕組みを統合し、急激なスパイク発生時は自動的にモデルをスロットルしセキュリティチームへ通知する。

### 10.4 コンプライアンス & ガバナンス

- 推論台帳、プロンプト、フィードバック履歴を 3 年以上保持し、395 日超のパーティションは匿名化ハッシュ付きで Azure Synapse にアーカイブする。
- `reco.*` スコープとマネージド ID の四半期アクセスレビューを実施し、コンプライアンス追跡に証跡を残す。
- フィーチャーフラグ `FEAT_RECO_CHAIN_APPROVAL` に基づくプロンプト／チェーン昇格の二重承認ワークフローを維持し、すべての承認を不可変ハッシュチェーンで記録する。
- 月次の透明性レポートで安全対策、モデル変更、ガードレール有効性をプロダクト／コンプライアンスチームへ共有する。

## 11. テスト & QA 戦略

| テスト層 | ツール | フォーカス領域 | 軽減するリスク |
| --- | --- | --- | --- |
| Unit | JUnit 5, AssertJ, Mockito | レコメンドエンジンヒューリスティクス、ガードレールフィルタ、ベクタードリフト計算 | ロジック回 regress、セーフティ抜け |
| Component | Spring Boot Test スライス（`@WebMvcTest`, `@DataJpaTest`） | REST セキュリティフィルタ、アウトボックス永続化、Redis 配線 | 認証設定ミス、シリアライズドリフト |
| Contract | Spring Cloud Contract, AsyncAPI スキーマゲート | Payment Cart/BFF との REST 契約、`Recommendation.*` イベント | 消費者破壊、スキーマドリフト |
| Integration | Testcontainers（PostgreSQL, Redis, Service Bus, Azure OpenAI Emulator） | エンドツーエンド推論パイプライン、フォールバック活性化、アウトボックスディスパッチ | サービス間ワークフロー失敗 |
| Performance | k6, Gatling, JFR | ピークチェックアウト負荷（1,200 req/min）、会話並列、トークン上限 | レイテンシ急増、コスト超過 |
| Chaos & Resilience | Toxiproxy, Resilience4j フォールト注入 | プロバイダ障害、Redis エビクション、Service Bus スロットリング | レジリエンスギャップ、連鎖障害 |
| Safety & Security | LangChain4j セーフティハーネス, ZAP Baseline, Dependency Check | プロンプトインジェクション、フィードバックエンドポイントの XSS/CSRF、CVE 暴露 | セーフティ侵害、脆弱性悪用 |

追加プラクティス:

- ナイトリーの合成回帰が策定済みプロンプトシナリオを再生し、スコア差分とガードレール判定を比較してモデル変更前に検証する。
- 冪等性スイートが `Recommendation.Suggestion.Generated` イベントの重複再生を行い、下流コンシューマが重複を無視することを検証する。
- ダークローンチハーネスが本番コンテキストの 5% を候補チェーンへミラーリングし、実験承認に先立って乖離メトリクスを記録する。

## 12. オペレーショナルランブック

### 12.1 推論レイテンシ劣化（SEV2）

1. PagerDuty アラートを確認し、Grafana 「AI Advise Latency」 ダッシュボードで `recommendation.inference.latency.p95` の推移を確認する。
2. 代表トレースを抽出し、遅延スパン（ベクター検索か LLM）を特定、Redis キャッシュをウォームしサーキットブレーカ状態を検証する。
3. Azure OpenAI メトリクスでスロットリングやレート制限を確認し、飽和が見られる場合は `/models/{chainId}` PATCH でロールアウト率を下げる。
4. フォールバックテンプレート（`SAFE_RECO_FALLBACK_CHAIN`）を有効化し、BFF と連携してビジネスステークホルダーへ通知、レイテンシが 750ms 未満へ回復するまで継続する。

### 12.2 LLM プロバイダエラー急増（SEV2）

1. `recommendation.chain.error.rate` スパイクを確認し、Kusto クエリでエラーコード（429/500）を調査する。
2. LangChain4j サーキットブレーカ状態を確認し、一時的に同時実行数とトークン予算を削減する。
3. バックアップデプロイまたは別リージョンエンドポイントへフェイルオーバし、必要なら Key Vault 参照を更新する。
4. コリレーション ID を添えて Azure OpenAI サポートへ連絡し、30 分ウィンドウで復旧を監視する。

### 12.3 アウトボックス滞留蓄積（SEV2）

1. `recommendation.outbox.backlog.count` と最古イベントの経過時間を確認し、ディスパッチャ Pod のヘルスチェックを検証する。
2. Spring Boot アクチュエータ `/health/outbox` を確認し、必要に応じてディスパッチャワーカーを再起動（発行は冪等）する。
3. Service Bus メトリクスでスロットリングを調査し、メッセージスループットユニットを増強、またはマネージド ID 資格情報の期限切れを確認する。
4. 管理用リプレイ `/admin/v1/recommendations/outbox/replay?fromEventId=<ulid>` を実行し、滞留排出を監視、下流コンシューマの追従を確認する。

### 12.4 ベクタードリフト閾値超過（SEV2）

1. `recommendation.vector.drift.score` の増加を確認し、分析ワークブックで影響セグメントを特定する。
2. 影響上位 100 プロファイルに対し `POST /profile-retrain` で再学習をトリガし、完了後のドリフト変化を監視する。
3. 最新特徴重みでナイトリーバッチを再実行し埋め込みを再構築、ベクターストアバージョン更新を確認する。
4. 原因（新キャンペーン、データ取り込み遅延等）を文書化し、データサイエンスとのフォローアップレビューを予定する。

### 12.5 セーフティフィードバックスパイク（SEV1）

1. `recommendation.feedback.negative_rate` アラートを確認し、ガードレールでフラグされたフィードバックサンプルを調査する。
2. `SAFE_RECO_READ_ONLY_MODE` を有効化し、会話機能を決定論的テンプレートに制限する。
3. Trust & Safety チームと連携しコンテンツを評価、重大ケースを Support Service へエスカレートし、プロダクトオーナーへ通知する。
4. プロンプトログからインジェクションパターンを分析し、ガードレールテンプレートを調整、監査レポートを補完し、率が 8% 未満で 1 時間継続するまでモードを維持する。
