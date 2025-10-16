# サポートサービス詳細設計書

## 1. サービス概要

### 1.1 目的と責務範囲

サポートサービスは、欠陥、配送例外、チューニング問題、一般的な問い合わせにわたる顧客およびスタッフのケース管理をオーケストレーションする。
本サービスは正規のサポートケース台帳を保有し、SLA タイマーを管理し、エスカレーションの自動化ワークフローを実行し、配送・販売・決済・通知サービスと連携して対応を調整する。
LangChain4j 1.6.0 パイプラインを適用してケースのトリアージを強化し、応答提案や履歴要約を生成しつつ、プライバシー制御を遵守する。
改ざん不可能な監査証跡を永続化し、Azure Blob に保管された添付ファイルのメタデータを仲介し、ライフサイクルイベントを発行して分析・通知・ロイヤリティ追跡の各処理を同期させる。
返金実行、RMA 物流、プロアクティブなキャンペーン判断はそれぞれのバウンデッドコンテキストの責務に留める。

### 1.2 アーキテクチャ原則

- コマンドサイドのケース更新と、エージェントコンソールや顧客ポータルに提供する読み取り最適化プロジェクションとの間で CQRS を徹底する。
- トランザクショナルアウトボックスにより `Support.*` イベントの少なくとも一度の配信を保証し、堅牢なディスパッチャで伝播させる。
- 配送・販売・返品サービスとサガ連携を組み込み、サービス横断ロックなしで是正ワークフローを同期させる。
- LangChain4j 1.6.0 推論は、フィーチャーフラグ、バルクヘッド実行、厳格なプロンプトマスキングの下で実行し、レイテンシスパイクや PII 流出を防止する。
- セキュリティ・バイ・デザインを堅持し、ハッシュ化したユーザー識別子、暗号化したノート内容、HMAC 署名済みイベント、Azure Key Vault で管理されたシークレットを採用する。
- テレメトリガードレールとロールバック計画を備えたフィーチャーフラグ（`FEAT_SUPPORT_AI_CLASSIFICATION`、`SAFE_SUPPORT_READ_ONLY_MODE`）を用い、プログレッシブデリバリーを推進する。

### 1.3 技術スタック

| 技術項目 | 選定技術 | 用途 |
| --- | --- | --- |
| 言語・ランタイム | Java 21 (LTS) | 仮想スレッドを活用したコアサービス実装 |
| フレームワーク | Spring Boot 3.5.6 | REST API、イベントリスナー、設定、Actuator |
| AI オーケストレーション | LangChain4j 1.6.0 + Azure OpenAI GPT-4o-mini | ケース分類、応答提案、要約 |
| 永続化 | PostgreSQL 16 (support スキーマ) | サポートケース集約、ノート、SLA タイマー、アウトボックス |
| Blob ストレージ | Azure Blob Storage | メタデータで参照する添付バイナリ保管 |
| キャッシュ | Redis 7.2 | 冪等性キー、SLA タイマーキュー、ホットプロジェクション |
| メッセージング | Azure Service Bus Premium | 配送・販売・返品イベントの取り込み、`Support.*` イベントの発行 |
| 検索プロジェクション | Azure Cognitive Search (任意) | スタッフ検索および AI 取得文脈用インデックス |
| フィーチャーフラグ | Azure App Configuration | AI 分類・マスキング・読み取り専用モードの制御 |
| シークレット | Azure Key Vault + Managed Identity | 暗号鍵、AI 認証情報、Blob SAS 署名鍵の保管 |
| 可観測性 | OpenTelemetry、Micrometer、Azure Monitor、Grafana | 分散トレーシング、メトリクス、構造化ログ |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルド、セキュリティスキャン、ガバナンスされたデプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

サポートサービスは配送・販売・決済・返品・通知コンテキストからイベントを受信し、顧客影響のあるインシデントを適切なキューと SLA で自動的に開封または更新する。
コマンドハンドラーはケース更新を永続化し、アウトボックスレコードを同一トランザクションでキューイングする。
Redis バックのプロジェクションがポータル向け低遅延のケース概要を提供し、LangChain4j フローは隔離されたエグゼキューターでトリアージを強化する。
ディスパッチャは署名付き `Support.*` イベントを Azure Service Bus に公開し、通知・分析・ロイヤリティサービスが反応できるようにする。
サガオーケストレーターはユーザー向けリクエストをブロックせずに下流の是正処理（再配送など）を調整する。

```mermaid
graph TD
  subgraph Incoming Topics
    FulfillmentTopic[Azure Service Bus<br/>Fulfillment topic] -->|Fulfillment.Shipment.ExceptionRaised| EventGateway
    ReturnTopic[Azure Service Bus<br/>Returns topic] -->|Return.RMA.Created| EventGateway
    SalesTopic[Azure Service Bus<br/>Order topic] -->|Order.Order.Cancelled| EventGateway
    PaymentTopic[Azure Service Bus<br/>Payment topic] -->|Payment.Payment.RefundFailed| EventGateway
  end
  EventGateway --> CmdHandlers[Support Command Handlers]
  CmdHandlers --> PG[(PostgreSQL support)]
  CmdHandlers --> RedisCache[Redis Projection Cache]
  CmdHandlers --> Outbox[(Outbox Events)]
  Outbox --> Dispatcher[Outbox Dispatcher]
  Dispatcher -->|Support.* events| SupportTopic[Azure Service Bus<br/>Support topic]
  SupportTopic --> NotificationSvc[Notification Service]
  SupportTopic --> AnalyticsSvc[Analytics Service]
  SupportTopic --> LoyaltySvc[Loyalty/Compensation]
  CmdHandlers --> LangChainExec[LangChain4j Executors]
  LangChainExec --> AzureOpenAI[Azure OpenAI GPT-4o-mini]
```

### 2.2 データ所有権と分離設計

| サービス | データ所有権 | 責務範囲 | 保持データ |
| --- | --- | --- | --- |
| サポートサービス | サポートケース、ノート、SLA タイマー、AI トリアージ状態 | インテーク、分類、エスカレーション、監査ログ | `support_case`, `support_case_note`, `support_case_attachment`, `support_case_sla_timer`, `outbox_event` |
| 配送サービス | 配送台帳 | 配送マイルストーン、例外テレメトリ | `shipment`, `shipment_event` |
| 販売管理サービス | 注文集約 | 注文キャンセル、補填判断 | `order`, `order_adjustment` |
| 返品/RMA サービス | 返品ワークフロー | RMA ライフサイクル、検査ステータス | `rma_request`, `inspection_result` |
| 通知サービス | メッセージング状態 | ケース通知、再送制御 | `notification_job`, `channel_status` |
| 分析サービス | 分析倉庫 | ケース KPI ダッシュボード、SLA パフォーマンス | データレイク / Synapse テーブル |

### 2.3 イベント設計

#### 2.3.1 消費イベント（受信イベント）

| イベント名 | ソース | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Fulfillment.Shipment.ExceptionRaised` | 配送サービス | 配送 ULID、例外種別、ETA 差分、キャリア詳細 | 配送コンテキスト付きでケースを開封/更新し、SLA タイマーを設定、運用通知を発行 |
| `Return.RMA.Created` | 返品サービス | RMA ID、顧客ハッシュ、欠陥種別、関連注文 | RMA と紐づくケースを自動生成し、検査要件を添付 |
| `Return.RMA.Approved` | 返品サービス | RMA ID、承認結果、補償プラン | ケースステータス更新、通知トリガー、クローズタイマー設定 |
| `Order.Order.Cancelled` | 販売管理 | 注文 ID、キャンセル理由、補償ヒント | サポート起因のキャンセル時にケース作成、ロイヤリティ調整の監査を確保 |
| `Payment.Payment.RefundFailed` | 決済カートサービス | 決済インテント ID、失敗理由、再試行ウィンドウ | ファイナンスキューへのエスカレーション、再試行通知の SLA を設定 |
| `Notification.Message.DeadLettered` | 通知サービス | メッセージ ID、チャネル、失敗詳細、相関 ID | 通信失敗ノートを記録し、サガステップで通知再送をキューイング |
| `Recommendation.Model.InferenceLogged` | AI アドバイスサービス | モデル名、プロンプトハッシュ、フィードバック評価 | AI 品質メトリクスに反映し、フィーチャーフラグ閾値を調整 |

#### 2.3.2 発行イベント（送信イベント）

| イベント名 | 宛先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Support.Case.Opened` | 通知・分析・ロイヤリティ | ケース ULID、カテゴリ、重大度、ユーザーハッシュ、SLA 期限 | ケース永続化直後 |
| `Support.Case.Assigned` | ワークフォース管理・分析 | ケース ULID、担当者ハッシュ、キュー、割当理由 | 担当者変更時 |
| `Support.Case.NoteAdded` | 分析・監査・通知 | ケース ULID、ノート ID、可視性、作成者ハッシュ、マスキング状態 | ノート保存および暗号化完了後 |
| `Support.Case.Escalated` | 配送・販売・通知 | ケース ULID、新しいエスカレーションレベル、トリガー理由、SLA クロック | エスカレーションコマンド完了時 |
| `Support.Case.SLABreachImminent` | 通知・運用ダッシュボード | ケース ULID、SLA 種別、残り時間 | スケジューラが閾値（残り 15 分未満）を検知した際 |
| `Support.Case.SLABreached` | 分析・運用ダッシュボード | ケース ULID、SLA 種別、違反タイムスタンプ | SLA 違反発生時 |
| `Support.Case.Closed` | 通知・分析・ロイヤリティ | ケース ULID、解決コード、クローズ時刻 | クローズコマンド成功時 |
| `Support.Case.AISummaryGenerated` | 分析・ナレッジベース | ケース ULID、要約 ID、モデル情報、トークン使用量 | LangChain4j 要約完了後 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

サポートサービスはヘキサゴナルアーキテクチャに従い、REST コントローラとイベントリスナーが外部リクエストをアプリケーションコマンドへ変換する。
アプリケーションサービスはケースライフサイクル、SLA 計算、AI トリアージ、エスカレーションポリシーを担うドメインサービスを調整する。
永続化アダプタは PostgreSQL リポジトリ、Redis キャッシュ、Azure Blob クライアントを抽象化し、統合アダプタは Service Bus 発行と LangChain4j 呼び出しをカプセル化する。
可観測性・フィーチャーフラグ評価・セキュリティインターセプタは共有プラットフォームスターターから注入され、トレース、メトリクス、認証を一貫させる。

```mermaid
graph TD
  Ingress[REST Controllers<br/>Event Listeners] --> AppServices[Application Services]
  AppServices --> Domain[Domain Services & Aggregates]
  Domain --> PersistenceAdapters[PostgreSQL / Redis / Blob Ports]
  Domain --> IntegrationAdapters[LangChain4j / Service Bus Ports]
  PersistenceAdapters --> Datastores[(PostgreSQL & Redis)]
  PersistenceAdapters --> Blob[(Azure Blob Storage)]
  IntegrationAdapters --> LangChain[LangChain4j 1.6.0]
  IntegrationAdapters --> ServiceBus[Azure Service Bus]
  AppServices --> OutboxPublisher[Outbox Publisher]
  OutboxPublisher --> ServiceBus
  Shared[Security / Observability / Flags] -.-> Ingress
  Shared -.-> AppServices
  Shared -.-> Domain
```

### 3.2 コンポーネント間インタラクション

REST コントローラは Entra ID スコープと `Idempotency-Key` ヘッダーを検証したうえでアプリケーションサービスを呼び出す。
イベントリスナーは受信した Service Bus メッセージをデシリアライズし、スキーマ検証を行って同一のアプリケーション層へコマンドをディスパッチし、ドメイン不変条件を維持する。
アプリケーションサービスは分類・SLA スケジューリング・エスカレーションのドメインサービスを調整し、トランザクション内でリポジトリを呼び出してアウトボックスを追記する。
AI 強化は専用の `CaseAIService` により、マスク済みプロンプトで LangChain4j チェーンを実行する。
Redis プロジェクションは低遅延ダッシュボードを更新し、アウトボックスディスパッチャはイベントを非同期で公開する。
構造化ログはトレース ID、ハッシュ化したユーザー ID、SLA メタデータを捕捉し、下流の可観測性に供する。

```mermaid
graph TD
  Controller[CaseController] --> Validator[Request Validator]
  Validator --> AppSvc[CaseApplicationService]
  EventListener[SupportEventListener] --> AppSvc
  AppSvc --> DomainSvc[CaseDomainService]
  AppSvc --> SLASvc[SLASchedulerService]
  AppSvc --> AISvc[CaseAIService]
  DomainSvc --> CaseRepo[(SupportCaseRepository)]
  DomainSvc --> NoteRepo[(CaseNoteRepository)]
  SLASvc --> RedisTimers[(Redis Timer Queue)]
  AISvc --> LangChainExec[LangChain4j Executors]
  AppSvc --> OutboxRepo[(OutboxRepository)]
  OutboxRepo --> Dispatcher[Outbox Dispatcher]
  Dispatcher --> ServiceBus
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

`SupportCase`、`CaseNote`、`CaseAttachment`、`CaseSLATimer` は集約構成要素として原子的に永続化される。ノートはストレージキーで参照する暗号化済みブロブを保持し、SLA タイマーは応答・解決の閾値を維持する。バージョン管理により楽観的ロックを実現する。

```mermaid
classDiagram
  class SupportCase {
    +ULID caseId
    +String userHash
    +String category
    +Severity severity
    +CaseStatus status
    +Instant openedAt
    +Instant? closedAt
    +Instant responseDueAt
    +Instant resolutionDueAt
    +String currentAssigneeHash
    +int escalationLevel
    +List~CaseNote~ notes
    +List~CaseAttachment~ attachments
  }
  class CaseNote {
    +ULID noteId
    +ULID caseId
    +String authorHash
    +NoteVisibility visibility
    +String contentHash
    +String blobKey
    +Instant createdAt
  }
  class CaseAttachment {
    +ULID attachmentId
    +ULID caseId
    +String fileName
    +String mediaType
    +String storageKey
    +long sizeBytes
    +String checksum
  }
  class CaseSLATimer {
    +ULID timerId
    +ULID caseId
    +SLAType type
    +Instant dueAt
    +TimerStatus status
  }
  SupportCase "1" o-- "*" CaseNote
  SupportCase "1" o-- "*" CaseAttachment
  SupportCase "1" o-- "*" CaseSLATimer
```

#### 4.1.2 サービスクラス

サービス層はコマンド処理、AI 強化、イベント公開をオーケストレーションする。LangChain4j との連携は `CaseAIService` に隔離し、テスト容易性とフィーチャーフラグ制御を簡素化する。

```mermaid
classDiagram
  class CaseApplicationService {
    +createCase(CreateCaseCommand)
    +addNote(AddNoteCommand)
    +escalateCase(EscalateCaseCommand)
    +closeCase(CloseCaseCommand)
    +assignCase(AssignCaseCommand)
  }
  class CaseDomainService {
    +apply(CreateCaseCommand)
    +apply(AddNoteCommand)
    +apply(EscalateCaseCommand)
    +apply(CloseCaseCommand)
    +apply(AssignCaseCommand)
  }
  class CaseAIService {
    +classifyCase(SupportCase)
    +suggestResponse(SupportCase, NoteDraft)
    +summarizeCase(SupportCase)
  }
  class SLASchedulerService {
    +scheduleTimers(SupportCase)
    +handleTimerTick(SLATimerTick)
  }
  class OutboxPublisherService {
    +publish(SupportEvent)
  }
  CaseApplicationService --> CaseDomainService
  CaseApplicationService --> CaseAIService
  CaseApplicationService --> SLASchedulerService
  CaseApplicationService --> OutboxPublisherService
```

### 4.2 シーケンス図

#### 4.2.1 配送サービスとの連携（例外処理）

配送サービスが例外を通知すると、サポートが自動でケースを開封し、AI トリアージを実行し、通知サービスへ連絡する。

```mermaid
sequenceDiagram
  participant Delivery as Delivery Service
  participant SupportListener as SupportEventListener
  participant App as CaseApplicationService
  participant AI as CaseAIService
  participant Outbox as OutboxPublisher
  participant Notification as Notification Service
  Delivery->>SupportListener: Fulfillment.Shipment.ExceptionRaised
  SupportListener->>App: createCase(command)
  App->>AI: classifyCase(case)
  AI-->>App: categorySuggestion
  App->>Outbox: enqueue Support.Case.Opened
  Outbox-->>Notification: Support.Case.Opened
```

#### 4.2.2 返品サービスとの連携（RMA 解決）

サポートは返品サービスと連携し、検査結果に応じてケースを適切にクローズする。

```mermaid
sequenceDiagram
  participant Returns as Returns Service
  participant SupportListener as SupportEventListener
  participant App as CaseApplicationService
  participant SLA as SLASchedulerService
  participant Outbox as OutboxPublisher
  participant Analytics as Analytics Service
  Returns->>SupportListener: Return.RMA.Approved
  SupportListener->>App: closeCase(command)
  App->>SLA: cancelTimers(caseId)
  App->>Outbox: enqueue Support.Case.Closed
  Outbox-->>Analytics: Support.Case.Closed
```

## 5. ER 図設計

サポートサービスはケース、ノート、添付ファイル、SLA タイマー、アウトボックスイベントを正規化テーブルで管理する。添付ファイルはメタデータのみを保持し、実体は Azure Blob Storage に格納する。監査整合性のため、ソフトデリートではなくマスキングイベントでノートを扱う。

### 5.1 データベース設計

```mermaid
erDiagram
  SUPPORT_CASE ||--o{ SUPPORT_CASE_NOTE : has
  SUPPORT_CASE ||--o{ SUPPORT_CASE_ATTACHMENT : includes
  SUPPORT_CASE ||--o{ SUPPORT_CASE_SLA_TIMER : monitors
  SUPPORT_CASE {
    ulid case_id
    varchar user_hash
    varchar category
    varchar severity
    varchar status
    timestamp opened_at
    timestamp closed_at
    timestamp response_due_at
    timestamp resolution_due_at
    varchar current_assignee_hash
    smallint escalation_level
    varchar order_id
    varchar shipment_id
  }
  SUPPORT_CASE_NOTE {
    ulid note_id
    ulid case_id
    varchar author_hash
    varchar visibility
    varchar content_hash
    varchar blob_key
    timestamp created_at
  }
  SUPPORT_CASE_ATTACHMENT {
    ulid attachment_id
    ulid case_id
    varchar file_name
    varchar media_type
    varchar storage_key
    bigint size_bytes
    varchar checksum
    timestamp created_at
  }
  SUPPORT_CASE_SLA_TIMER {
    ulid timer_id
    ulid case_id
    varchar sla_type
    timestamp due_at
    varchar status
  }
  OUTBOX_EVENT {
    ulid event_id
    varchar aggregate_type
    ulid aggregate_id
    varchar event_type
    jsonb payload
    timestamp created_at
    timestamp dispatched_at
    smallint attempt
  }
```

### 5.2 データベース制約とインデックス設計

| テーブル | 制約 / インデックス | 目的 |
| --- | --- | --- |
| `support_case` | `PRIMARY KEY (case_id)` | 集約 ID |
| `support_case` | `UNIQUE (order_id) WHERE order_id IS NOT NULL` | 注文単位の重複ケース防止 |
| `support_case` | `INDEX (status, severity)` | ダッシュボードでのフィルタリング |
| `support_case` | `INDEX (response_due_at)` | SLA スケジューラ参照 |
| `support_case_note` | `INDEX (case_id, created_at)` | タイムライン取得 |
| `support_case_attachment` | `CHECK (size_bytes <= 25_000_000)` | 添付サイズ制限 |
| `support_case_sla_timer` | `INDEX (due_at, status)` | タイマーの効率的ポーリング |
| `outbox_event` | `INDEX (dispatched_at)` | レイグ監視とパージ |

## 6. RESTful API エンドポイント設計

### 6.1 ケース管理 API

| Method | Endpoint | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/support/cases` | 顧客/スタッフのケース作成 | ヘッダー: `Idempotency-Key`<br/>ボディ: userId?, orderId?, shipmentId?, category?, summary, description, attachments[] | 201 Case DTO（caseId, status, SLA, AI 提案, traceId） |
| GET | `/api/v1/support/cases/{caseId}` | タイムライン付きケース詳細取得 | パス: caseId | 200 Case detail DTO（ノート、添付メタデータ、SLA ステータス） |
| PATCH | `/api/v1/support/cases/{caseId}` | 重大度・カテゴリ・担当者更新 | パス: caseId<br/>ボディ: severity?, category?, assigneeId? | 200 Case DTO |
| POST | `/api/v1/support/cases/{caseId}/notes` | 可視性制御付きノート追加 | ヘッダー: `Idempotency-Key`<br/>ボディ: content, visibility, attachments? | 201 Note DTO（noteId, visibility, redaction state） |
| POST | `/api/v1/support/cases/{caseId}:escalate` | ケースを次のティアへエスカレーション | パス: caseId<br/>ボディ: reason, targetTier? | 202 Accepted（新エスカレーションレベル） |
| POST | `/api/v1/support/cases/{caseId}:close` | 解決サマリ付きでケースクローズ | パス: caseId<br/>ボディ: resolutionCode, summary, customerVisible | 202 Accepted（クローズ処理予約） |
| POST | `/api/v1/support/cases/{caseId}/attachments:prepare` | 事前署名アップロード URL 生成 | パス: caseId<br/>ボディ: filename, contentType, sizeBytes | 200 アップロード手順（URL、ヘッダー、期限） |

### 6.2 SLA・アサインメント API

| Method | Endpoint | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/support/cases?status=&assignee=&cursor=&limit=` | カーソル型ケース一覧 | クエリ: status?, severity?, assignee?, cursor, limit≤100 | 200 Cursor page（items, nextCursor） |
| POST | `/api/v1/support/cases/{caseId}:assign` | ケースをエージェント/キューに割当 | パス: caseId<br/>ボディ: assigneeId, queueId? | 202 Accepted |
| POST | `/api/v1/support/cases/{caseId}:snooze` | 依存関係により応答 SLA を猶予 | パス: caseId<br/>ボディ: snoozeReason, snoozeUntil | 202 Accepted |
| POST | `/api/v1/support/cases/{caseId}:resume` | 猶予中の SLA タイマー再開 | パス: caseId | 202 Accepted |
| POST | `/api/v1/support/cases/slas:tick` | 内部スケジューラー呼び出し（冪等） | ボディ: timerBatchId, timers[] | 204 No Content |

### 6.3 AI 支援 API

| Method | Endpoint | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/support/cases/{caseId}:ai-classify` | LangChain4j 分類を強制実行（スタッフ上書き） | パス: caseId<br/>ボディ: promptContext? | 202 Accepted（カテゴリ/重大度提案） |
| POST | `/api/v1/support/cases/{caseId}:ai-summarize` | 引き継ぎ用 AI 要約生成 | パス: caseId<br/>ボディ: summaryLength?, language? | 202 Accepted（要約参照） |
| POST | `/api/v1/support/cases/{caseId}:ai-reply` | 返信ドラフト提案 | パス: caseId<br/>ボディ: noteDraft | 200 Suggestion DTO（draftText, confidence, tokenUsage） |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 CaseController

ケースライフサイクル操作における公開/認証済みスタッフエンドポイントを処理し、スコープチェック、冪等性ガード、Problem+JSON エラー応答を強制する。AI エンドポイントはフィーチャーフラグとレート制限で保護する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createCase` | 新規ケース作成と AI トリアージ開始 | `CreateCaseRequest`, `Idempotency-Key` | `CaseResponse` | ペイロード検証後に `CaseApplicationService.createCase` を呼び出し DTO を返す |
| `getCase` | タイムライン付きケース取得 | `caseId` | `CaseResponse` | プロジェクションを読み込み、404 を処理し、閲覧権限を確認 |
| `updateCase` | 重大度/カテゴリ/担当者変更 | `caseId`, `UpdateCaseRequest`, `If-Match` | `CaseResponse` | 楽観的ロックを適用し、アウトボックスイベントを生成 |
| `addNote` | AI 提案を含むノート追加 | `caseId`, `AddNoteRequest`, `Idempotency-Key` | `NoteResponse` | 暗号化ノートを保存し、外部可視性の場合は通知をトリガー |
| `escalateCase` | 次のティアへエスカレート | `caseId`, `EscalateCaseRequest` | `ResponseEntity<Void>` | エスカレーションポリシー検証、SLA 調整をスケジュール |
| `closeCase` | 解決情報付きでケースクローズ | `caseId`, `CloseCaseRequest` | `ResponseEntity<Void>` | ドメインサービスを呼び出し、クローズイベントを発行 |

#### 7.1.2 SLAController（内部）

スケジューラ処理と可観測性ダッシュボードの内部フックを提供する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `listSlaTimers` | 直近のタイマーを閲覧 | `PageRequest` | `SlaTimerPage` | ステータスフィルタでリポジトリを検索 |
| `triggerTick` | 期限到来タイマーのバッチ処理 | `SlaTickRequest` | `ResponseEntity<Void>` | スケジューラサービスの冪等処理に委譲 |
| `snoozeTimer` | 特定タイマーの猶予 | `caseId`, `timerId`, `SnoozeRequest` | `ResponseEntity<Void>` | タイマー行を更新し、監査イベントを記録 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 CaseApplicationService

コマンド実行、AI 強化、SLA スケジューリング、アウトボックス発行を調整する。トランザクション整合性を確保し、メトリクスを送出する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `createCase` | 集約作成とイベント発行 | `CreateCaseCommand` | `SupportCase` | ケース永続化、AI 分類起動、SLA スケジュール |
| `addNote` | ノートを追加 | `AddNoteCommand` | `SupportCase` | ノート追記、添付処理、`Support.Case.NoteAdded` 発行 |
| `escalateCase` | ケースを昇格 | `EscalateCaseCommand` | `SupportCase` | エスカレーションレベル更新、SLA 調整、イベント発行 |
| `assignCase` | 担当者割当 | `AssignCaseCommand` | `SupportCase` | 担当者利用可否を検証し、割当記録、イベント発行 |
| `closeCase` | ケースを円滑にクローズ | `CloseCaseCommand` | `SupportCase` | クローズ済み登録、タイマー停止、クローズイベント発行 |

#### 7.2.2 CaseQueryService

ダッシュボードやポータル向けの読み取り側プロジェクションを提供し、最適化ビューまたは Redis キャッシュを活用する。

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `getCaseDetail` | ノート付きケース詳細読込 | `caseId` | `CaseView` | リレーショナルデータを集約し、マスキングを保証 |
| `listCases` | カーソル型一覧 | `CaseFilter`, `Cursor` | `CasePage` | フィルタ適用とキャッシュフォールバック |
| `searchCases` | テキスト検索連携 | `SearchQuery` | `CaseSearchResult` | Cognitive Search インデックスを問い合わせ |

### 7.3 ドメインサービスクラス

#### 7.3.1 SLASchedulerService

Redis 構造で SLA タイマーを管理し、ドリフト監視とアウトボックス経由の違反イベント発行を行う。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `scheduleTimers` | 応答・解決タイマー作成 | `SupportCase` | `void` | 期限を算出し、Redis ZSET に保存 |
| `processDueTimers` | 期限到来タイマー処理 | `List<SLATimer>` | `void` | 違反イベントを発行し、DB ステータスを更新、メトリクス加算 |
| `snoozeTimer` | SLA 猶予 | `SlaSnoozeCommand` | `void` | dueAt を調整し、監査ノートを記録 |

#### 7.3.2 CaseAIService

LangChain4j オーケストレーションをカプセル化し、マスク済みプロンプト、ガードレール、フィーチャーフラグを統制する。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `classifyCase` | カテゴリ/重大度推定 | `SupportCase` | `ClassificationResult` | コンテキストベクトルと共にチェーンを呼び出し、提案を返す |
| `suggestResponse` | 返信ドラフト生成 | `SupportCase`, `NoteDraft` | `ReplySuggestion` | ガードレール付きプロンプトを実行し、PII をマスク、レイテンシを監視 |
| `summarizeCase` | 要約生成 | `SupportCase` | `SummaryResult` | 引き継ぎ用要約を作成し、参照を保存 |

### 7.4 リポジトリクラス

#### 7.4.1 SupportCaseRepository

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス |
| --- | --- | --- | --- | --- |
| `save` | 集約を永続化 | `SupportCase` | `SupportCase` | バージョンカラムを用いた楽観的ロック |
| `findById` | 集約読込 | `ULID caseId` | `Optional<SupportCase>` | ノートはレイジー取得で全件ロードを回避 |
| `findByStatusAndSeverity` | ダッシュボード用フィルタ | `CaseStatus`, `Severity`, `Pageable` | `Page<SupportCase>` | インデックス活用クエリ |

#### 7.4.2 CaseNoteRepository

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス |
| --- | --- | --- | --- | --- |
| `save` | ノート永続化 | `CaseNote` | `CaseNote` | 暗号化ブロブ参照を保存し、監査トレイルを記録 |
| `findByCaseIdOrderByCreatedAt` | タイムライン取得 | `ULID caseId` | `List<CaseNote>` | 全履歴ロードを避けるためストリーム処理 |
| `deleteContent` | ノート内容マスク | `ULID noteId` | `void` | ブロブをトゥームストーンに置換し、ハッシュを保持 |

### 7.5 イベント処理クラス

#### 7.5.1 SupportEventListener

Service Bus トピックを消費し、スキーマ検証を行ってアプリケーションコマンドへルーティングする。各ハンドラーは Redis キーで冪等性を担保し、重複をスキップする。

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `onShipmentException` | 配送例外処理 | `FulfillmentShipmentExceptionEvent` | `void` | ケース作成し配送コンテキストを添付 |
| `onRmaCreated` | 新規 RMA 処理 | `ReturnRmaCreatedEvent` | `void` | ケースを RMA に紐づけ、検査をスケジュール |
| `onRefundFailed` | 返金失敗処理 | `PaymentRefundFailedEvent` | `void` | ファイナンスキューへエスカレーションしノートを記録 |

#### 7.5.2 SupportEventPublisher

アウトボックスからイベントを読み出し、リトライとサーキットブレーカーを備えて公開する。

| メソッド | 説明 | パラメータ | 戻り値 | イベント公開 |
| --- | --- | --- | --- | --- |
| `publishPendingEvents` | アウトボックスバッチを配信 | `int batchSize` | `void` | イベントを読込、ペイロード署名、リトライ付きで公開 |
| `publishCaseOpened` | 特定イベントを公開 | `SupportCase` | `void` | エンベロープ生成、スキーマバージョン設定、監査ログ記録 |

## 8. 他マイクロサービスとの統合設計

### 8.1 統合アーキテクチャ

サポートは Service Bus トピックを介して配送・販売・返品・決済・通知・AI アドバイスサービスと非同期連携する。同期 REST 呼び出しは BFF 経由の補足データ取得（例: 最新配送状況）に限定する。統合ではスキーマレジストリ検証済みエンベロープ、ハッシュ化識別子、相関 ID の伝搬を行う。

```mermaid
sequenceDiagram
  participant Delivery
  participant Returns
  participant Payment
  participant Support
  participant Notification
  participant Analytics
  Delivery->>Support: Fulfillment.Shipment.ExceptionRaised
  Returns->>Support: Return.RMA.Created
  Payment->>Support: Payment.Payment.RefundFailed
  Support->>Notification: Support.Case.Opened
  Support->>Analytics: Support.Case.SLABreached
  Support->>Delivery: Support.Case.Escalated (event)
```

統合原則:

- 非同期処理を最優先し、少なくとも一度の配信と冪等なコンシューマを保証する。
- Service Bus の SAS ポリシーと Entra ID トークンで相互 TLS を強制する。
- イベントとログ全体で `traceparent`、`correlation_id` を伝搬する。
- ペイロードから生の PII を除外し、ハッシュ化識別子や参照のみを使用する。
- AI 要約ファンアウトなど任意統合はフィーチャーフラグで制御し、段階的ロールアウトを行う。

### 8.2 イベント統合フロー

#### 8.2.1 配送例外処理時の統合

LangChain4j によるトリアージ自動化で分類と顧客通知を実現する。

```mermaid
flowchart TD
  ExceptionRaised[Fulfillment.Shipment.ExceptionRaised] --> OpenCase[Create Support Case]
  OpenCase --> AIClassify[AI Classification (LangChain4j)]
  AIClassify --> AssignQueue[Assign Queue & SLA]
  AssignQueue --> PublishEvent[Publish Support.Case.Opened]
  PublishEvent --> NotifyCustomer[Notification Service]
  AssignQueue --> DeliveryUpdate[Publish Support.Case.Escalated optional]
```

#### 8.2.2 RMA 解決時の統合

```mermaid
flowchart TD
  RmaCreated[Return.RMA.Created] --> CreateCase
  CreateCase --> AwaitInspection[Await Inspection result]
  AwaitInspection --> RmaApproved[Return.RMA.Approved]
  RmaApproved --> CloseCase
  CloseCase --> PublishClosure[Publish Support.Case.Closed]
  PublishClosure --> LoyaltyAdjust[Loyalty Service compensation audit]
  PublishClosure --> AnalyticsUpdate[Analytics SLA metrics]
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序保証

- アウトボックスディスパッチャは ULID 順でイベントを公開し、ケース単位の順序を保持する。
- コンシューマは自然キー（`case_id`、`note_id`）で冪等性を確保する。
- Service Bus セッションでケース単位にイベントをグルーピングし、通知の順序を保つ。

#### 8.3.2 キャッシュ整合性管理

Redis プロジェクションは DB コミットと同じトランザクションで更新または失効し、バックグラウンドの整合性チェッカーが 5 分毎に PostgreSQL と比較する。

```mermaid
flowchart TD
  PersistChange[Persist case change] --> UpdateRedis[Update Redis projection]
  PersistChange --> EnqueueOutbox
  EnqueueOutbox --> PublishEvent
  PublishEvent --> NotifyConsumers
  NotifyConsumers --> CacheInvalidate[Consumers refresh caches]
```

| 項目 | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| ケース概要プロジェクション | トランザクション内で Redis パイプライン更新 | 週次リコンシリエーションジョブ |
| SLA カウントダウン | 変更時に Redis ZSET 更新 | ドリフト指標 `support.scheduler.drift.seconds` |
| AI 分類 | 推論実行後に保存 | 信頼度閾値モニタとフォールバック |

### 8.4 統合エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- 配送・返品イベント消費で一時的障害が発生した場合、指数バックオフ（100ms, 300ms, 700ms + ジッタ）で再試行する。
- AI 推論にはサーキットブレーカーを適用し、オープン時はルールベース分類へフォールバックする。
- 5 回を超えて失敗したイベントは DLQ に移動し、運用手順で再処理する。
- インシデント時には `SAFE_SUPPORT_READ_ONLY_MODE` フラグで更新系を停止しデータ整合性を守る。

#### 8.4.2 データ修復・復旧機能

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replayOutboxDlq` | 失敗したアウトボックスイベントを再送 | 管理 CLI / スケジュールジョブ |
| `rebuildCaseProjection` | Redis プロジェクションの再構築 | ページングクエリを利用したバッチジョブ |
| `redactSensitiveNote` | 監査指摘に応じてノートをマスク | 管理 REST エンドポイント（ダブル承認） |
| `restoreAttachment` | インシデント後の添付メタデータ復旧 | Blob メタデータ同期スクリプト |

```mermaid
flowchart TD
  DetectIssue[Detect data inconsistency] --> IdentifyScope[Identify case scope]
  IdentifyScope --> ChooseTool[Select repair function]
  ChooseTool --> ExecuteRepair[Execute repair]
  ExecuteRepair --> Verify[Verify via audit metrics]
  Verify --> CloseIncident[Close incident & document]
```

## 9. 具体的な運用統合シナリオ

### 9.1 配送遅延の自動エスカレーション

キャリアが遅延を報告すると、サポートがケースを開封し、AI で返信案を生成し、配送サービスと連携して対応する。

```mermaid
flowchart TD
  DetectDelay[Carrier delay trigger] --> CaseOpen[Open support case]
  CaseOpen --> AISuggest[AI suggests response]
  AISuggest --> NotifyOps[Notify operations & customer]
  NotifyOps --> MonitorSLA[Monitor SLA timers]
  MonitorSLA --> CloseCase[Close case after resolution]
```

詳細手順:

1. 配送サービスが遅延メタデータ付きの `Fulfillment.Shipment.ExceptionRaised` を発行する。
2. サポートがケースを作成し、LangChain4j で分類と返信提案を実行する。
3. 通知サービスが謝罪テンプレートを送信し、追跡詳細を共有する。
4. 配送サービスが更新を発行し、サポートは SLA を監視し、未解決ならエスカレーションする。
5. 配送完了または補償完了でケースをクローズする。

### 9.2 不良品返品の処理

```mermaid
flowchart TD
  CustomerInitiates[Customer initiates RMA] --> RmaEvent[Return.RMA.Created event]
  RmaEvent --> SupportCase[Support case opened]
  SupportCase --> Inspection[Inspection scheduled]
  Inspection --> CompensationDecision[Decision & compensation]
  CompensationDecision --> CloseCase[Close case & notify]
```

詳細手順:

1. 返品サービスが欠陥情報付き `Return.RMA.Created` を発行する。
2. サポートは注文および在庫 SKU を紐づけてケースを開封し、品質追跡に活用する。
3. 倉庫検査データがノートを更新し、AI 要約がスタッフ引き継ぎを準備する。
4. 返金が処理され、失敗した場合は決済イベントがケースを再オープンしファイナンスにエスカレーションする。
5. ケースクローズ時にロイヤリティ補償監査をトリガーする。

### 9.3 AI を活用したナレッジベース強化

```mermaid
flowchart TD
  CaseClosed[Case closed with resolution] --> Summarize[AI summary generated]
  Summarize --> PublishSummary[Publish Support.Case.AISummaryGenerated]
  PublishSummary --> KnowledgeBase[Knowledge base ingestion]
  KnowledgeBase --> Review[Support lead review]
  Review --> Approve[Approve & publish article]
```

詳細手順:

1. クローズ時に LangChain4j 要約をトリガーし、ナレッジスニペットを生成する。
2. イベントを AI アドバイスサービスが消費して取得コーパスを拡充する。
3. サポートリードが管理 UI で提案をレビューし、ナレッジベースへ公開する。
4. 承認済み記事は将来の AI プロンプトとサポート訓練に活用される。

### 9.x サマリ

運用シナリオは、サポートが配送・返品・決済・AI アドバイス領域と連携し、エスカレーション自動化や AI 要約、補償ワークフローを実現する様子を示す。フィーチャーフラグ、テレメトリ、堅牢なイベント駆動連携により繁忙期でも SLA コミットメントを維持する。

## 10. 並行制御と競合処理

### 10.1 同時リクエストに対する制御設計

大量のケース作成、AI 強化、SLA タイマー更新が同時に発生する可能性がある。サービスは集約の楽観的ロック、Redis 冪等性キー、キュー型 SLA タイマー処理を採用する。仮想スレッドでブロッキング AI 呼び出しを隔離し、バルクヘッド実行で LangChain4j の同時実行数を制限する。冪等なイベントコンシューマにより重複イベントでも二重ケースを防ぐ。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| サポートサービス | ケース台帳、SLA タイマー、AI 強化 | 楽観的ロック、Redis ZSET タイマー、バルクヘッド実行 |
| 配送サービス | 配送イベント | 例外を発行し、イベント駆動で補償 |
| 返品サービス | RMA ライフサイクル | ステータス更新を提供しケース解決を支援 |
| 決済カートサービス | 返金リトライ | 返金失敗時のイベントを公開 |
| 通知サービス | 顧客通知 | Support イベントを消費し再送制御 |

#### 10.1.2 並行制御実装アプローチ

```mermaid
flowchart TD
  ReceiveCommand[Receive command/event] --> CheckIdempotency[Check Redis idempotency key]
  CheckIdempotency -->|Duplicate| ReturnExisting[Return existing case]
  CheckIdempotency -->|New| LoadAggregate[Load aggregate with version]
  LoadAggregate --> ApplyCommand[Apply domain logic]
  ApplyCommand --> Persist[Persist & update projections]
  Persist --> QueueTimers[Update SLA timers]
  QueueTimers --> PublishOutbox[Enqueue outbox]
```

#### 10.1.3 データベースレベルの制御

- アウトボックスのバッチポーリングでは `SELECT ... FOR UPDATE SKIP LOCKED` を使用し、競合を避ける。
- Liquibase マイグレーションで部分インデックスと制約カラムを追加し、同時重複を防止する。
- 添付ファイルは `CASEID` 外部キーと `ON DELETE RESTRICT` で監査履歴を保持する。

##### テーブル設計拡張

```sql
ALTER TABLE support_case
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT chk_status CHECK (status IN ('OPEN', 'IN_PROGRESS', 'ESCALATED', 'RESOLVED', 'CLOSED'));

CREATE TABLE support_case_projection (
  case_id ULID PRIMARY KEY,
  summary JSONB NOT NULL,
  updated_at TIMESTAMPTZ NOT NULL
);
```

##### 原子的更新クエリ例

```sql
UPDATE support_case
SET status = :status,
    escalation_level = :level,
    version = version + 1,
    updated_at = NOW()
WHERE case_id = :caseId
  AND version = :currentVersion;
```

### 10.2 実装クラス拡張

#### 10.2.1 CaseApplicationService の拡張

| メソッド | 説明 | 戻り値 | 競合処理 |
| --- | --- | --- | --- |
| `handleDuplicateCreate` | 重複作成試行の検知 | `SupportCase` | Redis キー（TTL 30 分）で既存ケースを再利用 |
| `handleOptimisticRetry` | バージョン競合時の限定リトライ | `SupportCase` | ジッタ付き最大 3 回リトライ、失敗時は 409 を返却 |

#### 10.2.2 SLASchedulerService の拡張

| メソッド | 説明 | 戻り値 | 競合処理 |
| --- | --- | --- | --- |
| `pollDueTimers` | 処理対象タイマーの取得 | `List<SLATimer>` | `FOR UPDATE SKIP LOCKED` で競合回避 |
| `scheduleVirtualThread` | 仮想スレッドでのタイマー処理 | `void` | 有界エグゼキュータで隔離 |

#### 10.2.3 競合処理フロー

```mermaid
flowchart TD
  ConflictDetected[Optimistic lock failure] --> EvaluateRetry[Retry counter < 3?]
  EvaluateRetry -->|Yes| ReloadAggregate[Reload aggregate]
  ReloadAggregate --> ReapplyCommand[Reapply mutation]
  EvaluateRetry -->|No| EmitConflict[Return 409 Problem+JSON]
```

### 10.3 エラーハンドリング戦略

競合応答は RFC7807 に従い、トレース ID を含める。再試行可能なエラーにはバックオフ付きリトライを指示し、AI 失敗はルールベース分類へ優雅にフォールバックする。

```json
{
  "type": "https://ski-shop.example.com/problems/support-conflict",
  "title": "Support case update conflict",
  "status": 409,
  "detail": "The support case was modified by another session. Refresh and retry using the latest version.",
  "traceId": "00-9baf9872f5d14032a28bc4fb19c457de-142a3bfd61a4f8c1-01"
}
```

### 10.4 パフォーマンス最適化

#### 10.4.1 Redis を利用した分散ロック

短期 Redis ロックで添付メタデータ更新や AI プロンプトキャッシュを保護し、自動期限（<5 秒）でデッドロックを回避する。ロック競合メトリクスは Grafana ダッシュボードに送出する。

```mermaid
flowchart TD
  AcquireLock[Acquire Redis lock] --> ExecuteOperation[Update attachment metadata]
  ExecuteOperation --> ReleaseLock[Release lock]
  AcquireLock -->|Failed| BackoffRetry[Backoff & retry]
```

#### 10.4.2 キューイングシステム

高トラフィックの AI 推論リクエストは有界エグゼキュータでキューイングし、リソース飽和を防ぐ。バッチ要約は仮想スレッドを用いた Spring Batch で閑散期に実行する。

```mermaid
flowchart TD
  RequestAI[AI request received] --> EnqueueExecutor[Enqueue to bounded executor]
  EnqueueExecutor --> Worker[Virtual thread worker]
  Worker --> CallLLM[Invoke LangChain4j chain]
  CallLLM --> PersistResult[Persist AI artifact]
  PersistResult --> PublishEvent[Publish Support.Case.AISummaryGenerated]
```

## 11 可観測性とテレメトリ

### 11.1 ゴールデンシグナルメトリクス

| メトリクス名 | 目的 | 種別 | 計測方法 | SLO / 閾値 |
| --- | --- | --- | --- | --- |
| `support.case.create.latency.p95` | `POST /support/cases` のエンドツーエンド遅延測定 | Micrometer タイマー | Spring MVC フィルタ + Micrometer タイマーを OpenTelemetry 経由で公開 | p95 ≤ 900ms（警告 800ms、アラート 900ms） |
| `support.ai.inference.failure_rate` | LangChain4j チェーン失敗/タイムアウト監視 | カウンタ/レート | LangChain4j インターセプタで Micrometer カウンタを増加 | 5 分間で ≥3% でアラート |
| `support.sla.timer.drift.seconds` | スケジュールされた SLA と実処理時間差の監視 | ゲージ | SLASchedulerService がバッチごとにドリフトを記録 | 3 バッチ連続で ≥60 秒ならアラート |
| `support.outbox.dispatch.lag.p95` | ケースイベント作成から Service Bus 公開までの遅延 | ディストリビューションサマリ | アウトボックスディスパッチャが `now - created_at` を記録 | 10 分間 p95 ≥ 45 秒でアラート |
| `support.case.escalation.rate` | エスカレーション頻度の監視 | レート | ドメインイベントで Micrometer カウンタをカテゴリ別に増加 | オープンケースの 5% で警告、8% でアラート |

### 11.2 ロギングとトレーシング

- 単一行 JSON ログに `ts`、`level`、`service`、`traceId`、`spanId`、`caseId`、`userHash`、`queue`、`slaStatus`、`message` を含め、PII は per-service salt でハッシュ化し生値を記録しない。
- AI インタラクションのプロンプト/レスポンスはログ前にマスクし、保護データ由来フィールドには `classification="PII"` タグを付与して下流フィルタリングを容易にする。
- REST、Service Bus、Azure Blob の全呼び出しで `traceparent` / `tracestate` ヘッダーを伝搬し、`Support.*` エンベロープには上流イベント由来の `correlation_id` を必ず含める。
- `langchain.call`、`sla.scheduler.tick`、`outbox.publish` に OpenTelemetry スパンイベントを挿入し、インシデント解析を支援する。エスカレーションと SLA 違反についてはサンプリング 100%、ベースラインは 25% とする。

構造化ログ例:

```json
{"ts":"2025-09-30T03:12:44.507Z","level":"INFO","service":"support-service","traceId":"3a1c9d88b2c1470f9c6fe6bf3e59de44","spanId":"8f1e2b9a6cdf4521","caseId":"01J8PR9C7TA9JMT2H3K1G5X8V4","userHash":"d4a7c2","queue":"delivery-exceptions","slaStatus":"ON_TRACK","msg":"Case escalated to T2","escalationLevel":2}
```

### 11.3 アラートと SLO 監視

| シグナル | 検知ロジック | 閾値 | アラートチャネル | ランブック |
| --- | --- | --- | --- | --- |
| ケース作成遅延 | `support.case.create.latency.p95` の Azure Monitor クエリ | 5 分 ×2 で p95 > 900ms | PagerDuty（サポート当番） | §14.1 |
| AI 推論失敗率 | `support.ai.inference.failure_rate` のローリングレート | 5 分で ≥3% | PagerDuty + Teams #ai-watch | §14.2 |
| アウトボックス遅延 | `support.outbox.dispatch.lag.p95` | 10 分で ≥45 秒 | PagerDuty | §14.3 |
| SLA タイマードリフト | `support.sla.timer.drift.seconds` | 3 バッチ連続で ≥60 秒 | Teams #support-ops | §14.1 |
| エスカレーション増加 | `support.case.escalation.rate` | 10 分でオープンケース比 ≥8% | Teams War Room | §14.1 |

レイテンシダッシュボード向け Kusto クエリ例:

```kusto
customMetrics
| where name == "support.case.create.latency.p95"
| summarize AvgLatencyMs = avg(value) by bin(timestamp, 5m), dimensions.Queue
| order by timestamp desc
```

### 11.4 合成プローブとヘルスシグナル

- **ケース作成シンセティック（5 分毎）:** 内部 API でマスク済みテストケースを生成し、1 秒未満でライフサイクル完了することを検証し、台帳をクリーンアップする。
- **AI 分類プローブ（10 分毎）:** LangChain4j 分類を定型プロンプトで実行し、チェーン可用性とセーフティフィルタの正常性を確認する。
- **SLA タイマーハートビート（毎分）:** スケジューラが `support.sla.scheduler.heartbeat` メトリクスを発行し、3 インターバル連続で欠落するとアラートする。
- **アウトボックスループバック（2 分毎）:** 診断サブスクリプション向けに署名付き `Support.Case.HealthCheck` エンベロープを送信し、署名検証と Service Bus 接続性を確認する。

## 12 セキュリティ・プライバシ・コンプライアンス

### 12.1 アイデンティティとアクセス制御

- 全 REST エンドポイントで `aud = support-api` の Entra ID JWT を検証し、`support.write`、`support.read`、修復タスク用 `support.ops` スコープを強制する。内部管理 API は条件付きアクセス（MFA）と二重承認を要求する。
- サービス間アクセスはマネージド ID と Azure AD アプリロールを用い、Support トピックのコンシューマは配送・返品・決済・通知・分析サービスのみに限定する。
- `FEAT_SUPPORT_AI_CLASSIFICATION`、`SAFE_SUPPORT_READ_ONLY_MODE` などのフィーチャーフラグ操作は運用承認を要し、トグル時に監査イベントを生成する。
- 可変エンドポイントでは ETag と `If-Match` を必須にし、同時編集やリプレイ攻撃を防止する。

### 12.2 データ保護とプライバシ

- 機密カラム（ノート、添付メタデータ）は Azure Key Vault に保管した鍵で PostgreSQL pgcrypto により暗号化する。添付ファイル実体は Blob Storage に保存し、オブジェクト単位の SAS と 30 日の自動保持ポリシーを設定する。
- ログやイベントでは PII をソルト付きハッシュに置換し、LangChain4j に送るプロンプトから個人識別情報を排除・短縮する。
- すべての外部呼び出しで TLS1.2+ を強制し、AI プロンプトには住所や電話番号、注文識別子をマスクする決定的な処理パイプラインを適用する。
- Redis には運用メタデータ（ケースステータス、タイマー情報）のみを 24 時間 TTL で格納し、ケースクローズと同時に非運用キーを即時削除する。

### 12.3 コンプライアンスと監査

- `support_case_note` はマスク後もハッシュ化した内容を保持し、SOC 2 証跡要件を満たす。マスクイベントは俳優ハッシュとタイムスタンプを含む監査ログに記録する。
- トランザクショナルアウトボックスのエンベロープには ADR-0008 に従って `schema_version`、`signature`、`trace_id` を含め、下流コンシューマは未署名または不一致ペイロードを拒否する。
- 四半期ごとのデータ保持ジョブで 24 か月超のケースを匿名化し、添付と個人属性を削除しつつ集計指標を維持する（ADR-0009）。
- 監査イベントは Logging & Audit Service へ `Audit.Support.EventLogged` として転送し、独立監視と改ざん検知を確保する。

### 12.4 脅威検知と対応

- Azure Sentinel のルールでノートアクセス異常、添付ダウンロード反復、フィーチャーフラグ異常操作を検出し、リスクスコアが閾値を超えた場合は自動で `SAFE_SUPPORT_READ_ONLY_MODE` を有効化する。
- AI プロンプトパイプラインで注入攻撃を監視し、ガードレール検知時に `support.ai.injection.detected` メトリクスをインクリメント、急増時はセキュリティケースを開く。
- ユーザーハッシュ単位でケース作成をレート制限（1 分あたり最大 5 件）し、連続違反時は CAPTCHA 要求やアカウントロックを適用する。
- 年次ペネトレーションテストで添付アップロード経路、AI エンドポイント、イベント署名強制を検証し、指摘事項には SLA 付きで対応する。

## 13 テスト戦略

### 13.1 テストマトリクス

| テスト種別 | スコープ/シナリオ | ツール | カバレッジ目標 | 軽減するリスク |
| --- | --- | --- | --- | --- |
| ユニット | ドメインロジック（SLA 計算、エスカレーションルール、AI ガードレール） | JUnit 5, AssertJ, Mockito | ドメインモジュールのステートメントカバレッジ ≥85% | ケースライフサイクルとガードレールの回 regress |
| コンポーネント/スライス | REST コントローラ、リポジトリ、Redis プロジェクション、AI サービススタブ | Spring Boot Test スライス、Testcontainers（PostgreSQL, Redis）、WireMock for Service Bus | CRUD + エスカレーションフロー、冪等イベント消費 | シリアライズずれ、永続化エラー、冪等性後退 |
| コントラクト（REST + 非同期） | `Support.*` エンベロープ、Problem+JSON スキーマ | Spring Cloud Contract, Pact, JSON Schema validator | すべての公開イベントと高トラフィック REST エンドポイント | コンシューマ破壊、スキーマ後退 |
| AI セーフティ・品質 | プロンプトマスキング、セーフティフィルタ検証、フォールバック発火 | LangChain4j テストハーネス、ガードレール用 pytest | マスキングルール 100% カバー、プロンプトインジェクションゼロ | プロンプト漏えい、危険な AI 出力 |
| カオス/レジリエンス | AI レイテンシスパイク、Service Bus ダウン、Redis 追い出し | Toxiproxy, Chaos Mesh, Resilience4j Fault Injection | 四半期ごとに主要 3 障害モードを実施 | 隠れた結合、復旧不能な SLA ドリフト |
| パフォーマンス/負荷 | ケースバースト（1.5×ピーク）、AI 要約バッチ、SLA スケジューラ処理能力 | k6, Gatling, Azure Load Testing | p95 ケース作成遅延 ≤900ms、SLA バックログ <1000、AI キュー <200 | 繁忙期オーバーロード、タイマー飢餓 |

### 13.2 CI 強制と品質ゲート

- GitHub Actions パイプラインでユニット→スライス→コントラクトテスト、AI セーフティハーネスを順次実行し、失敗時はマージをブロックする。
- OWASP Dependency Check、Trivy、SpotBugs を PR ごとに実施し、CVSS ≥7 の高リスク脆弱性は `SECURITY_EXCEPTIONS.md` に期限付きで記録しない限りマージ不可とする。
- コントラクトテストゲートでイベントの加法的変更のみを許可し、スキーマ差分自動化で必須属性の削除や意味変更を防ぐ。
- ステージングのスモークテストでシンセティックケースを再生し、AI フォールバック切替、DLQ 無しを検証してから段階的ロールアウトを行う。

## 14 運用ランブック

### 14.1 SLA 違反急増またはスケジューラドリフト

**トリガー:** `support.case.create.latency.p95` > 900ms または `support.sla.timer.drift.seconds` ≥ 60s。

1. Grafana ダッシュボードでレイテンシ内訳（API とスケジューラ）を確認し、キュー次元と相関させバックログ源を特定する。
2. SLASchedulerService ポッドのヘルスと Redis 接続を確認し、ハートビート欠落時はポッドを再起動する。
3. 一時的にスケジューラワーカーを HPA でスケールし、タイマーバッチサイズを 200 に引き上げつつドリフト指標を監視する。
4. 配送関連のバックログであれば配送運用と連携して上流インシデントを確認し、データ整合性が脅かされる場合は `SAFE_SUPPORT_READ_ONLY_MODE` を有効にする。
5. メトリクスが 30 分間ベースラインに戻ったことを確認し、根本原因と改善タスクを文書化する（例: クエリ最適化、インデックス調整）。

### 14.2 AI 推論劣化

**トリガー:** `support.ai.inference.failure_rate` ≥ 3% または AI レイテンシ > 2 秒が持続。

1. LangChain4j エグゼキュータメトリクスと Azure OpenAI のヘルスを確認し、サーキットブレーカーがオープンしていないかを評価する。
2. `SAFE_SUPPORT_AI_CLASSIFICATION` フォールバックを有効化しルールベース分類へ切替、AI 返信提案を無効化して負荷を下げる。
3. 代表的なプロンプト/レスポンス（マスク済み）を収集してインシデント分析を準備し、ガードレールログで注入攻撃を確認する。
4. プラットフォーム障害が疑われる場合は Azure OpenAI サポートに連絡し、社内 AI プラットフォームチームへエスカレーションする。
5. 安定後、AI 機能を 10%→50%→100% の段階で再有効化し、30 分間失敗率を監視してから事後分析を記録する。

### 14.3 アウトボックスディスパッチャのバックログ

**トリガー:** `support.outbox.dispatch.lag.p95` ≥ 45 秒、または Support トピック DLQ > 10 メッセージ。

1. アウトボックスディスパッチャのデプロイ状態とログで DB 競合を確認し、`FOR UPDATE SKIP LOCKED` クエリが成功しているかを点検する。
2. 影響バッチ ID に対して `replayOutboxDlq` を実行し、インシデントチケットにトレース ID を記録する。
3. `outbox_event` をロックしている長時間トランザクションがないか PostgreSQL を調査し、DBA 承認のもと必要ならセッションを終了する。
4. ディスパッチャレプリカを一時的にスケールし、バッチサイズを 50 に減らしてロック飢餓を回避する。
5. DLQ が解消し、遅延メトリクスが 20 分間警告未満に戻ったら通常スケールに戻し、再発防止策を文書化する。

### 14.4 添付ファイルまたは Blob Storage の異常

**トリガー:** 添付アップロード失敗の急増、または Blob アクセス異常に関する Sentinel アラート。

1. Azure Storage のメトリクス（スロットリング、認証失敗）を確認し、SAS トークンと鍵ローテーション状況を点検する。
2. Redis の添付ロックが正常に解放されるか確認し、孤立ロックがあればパージする。
3. 侵害が疑われる場合、外部添付アップロードをフィーチャーフラグで停止し、サポート担当へ手動対応を案内する。
4. 影響ケースに対して `restoreAttachment` スクリプトでメタデータを再同期し、チェックサムを検証する。
5. セキュリティチームと連携して Sentinel ログを精査し、SAS 署名鍵をローテーションし、インシデント記録を更新する。

## 15 サマリ

サポートサービスは、CQRS、トランザクショナルアウトボックス、配送・返品・決済領域とのサガ連携を組み合わせ、堅牢なケース管理を実現する。LangChain4j 1.6.0 によるトリアージと要約は強固なガードレール下で提供され、SLA タイマーと構造化可観測性が顧客コミットメントを維持する。フィーチャーフラグ、バルクヘッド分離、自動修復ツールにより、繁忙期のインシデントでもセキュリティとデータ整合性を損なわずにスケールする。

## 16 参考文献

| リンク名 | URL | 説明 |
| --- | --- | --- |
| LangChain4j 1.6.0 Release | [https://github.com/langchain4j/langchain4j/releases/tag/v1.6.0](https://github.com/langchain4j/langchain4j/releases/tag/v1.6.0) | AI オーケストレーション機能の参考 |
| Azure Service Bus Messaging | [https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview](https://learn.microsoft.com/azure/service-bus-messaging/service-bus-messaging-overview) | マネージドメッセージングの概要 |
| OpenTelemetry Java Instrumentation | [https://github.com/open-telemetry/opentelemetry-java-instrumentation](https://github.com/open-telemetry/opentelemetry-java-instrumentation) | トレーシングとメトリクスのツールキット |
| Azure Key Vault Authentication | [https://learn.microsoft.com/azure/key-vault/general/authentication](https://learn.microsoft.com/azure/key-vault/general/authentication) | マネージド ID によるシークレットアクセス |
| RFC 7807 Problem Details | [https://datatracker.ietf.org/doc/html/rfc7807](https://datatracker.ietf.org/doc/html/rfc7807) | 標準エラーレスポンス形式 |
| Redis Sorted Sets | [https://redis.io/docs/latest/develop/data-types/sorted-sets/](https://redis.io/docs/latest/develop/data-types/sorted-sets/) | タイマーキューパターン |
| Azure App Configuration Feature Flags | [https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management](https://learn.microsoft.com/azure/azure-app-configuration/concept-feature-management) | フィーチャーフラグガバナンス |
| ADR-0008 Event Signing Rollout | `OLD/adr/ADR-0008-event-signing-rollout.md` | イベント署名の要件 |
| ADR-0009 Data Anonymization Strategy | `OLD/adr/ADR-0009-data-anonymization-strategy.md` | PII 取り扱い指針 |
| Ski Shop Platform Spec | `design-docs/ski-shop-spec.md` | プラットフォーム全体アーキテクチャ基盤 |
