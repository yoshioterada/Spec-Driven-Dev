# ユーザー管理サービス詳細設計仕様書

## 1. サービス概要

### 1.1 目的と責務範囲

ユーザー管理サービスは、顧客およびスタッフプロファイルの真正な台帳です。プロファイルの作成、検証、更新、無効化、論理削除、匿名化を編成します。本サービスは `customer`、`staff`、`admin`、`support` の RBAC ロール付与を管理し、フィーチャーフラグ制御下での昇格ロール承認を扱います。合意と通知設定を保存し、なりすまし防止策を追跡し、全ての変更に対して監査等級のイベントを発行します。認証トークンは責務外ですが、他サービスの認可チェックで利用するクレームデータを正規化します。

### 1.2 アーキテクチャ原則

- 任意属性と必須属性を分離し、保持データを最小化します。
- イミュータブルなイベントストリームとハッシュ化した前後スナップショットで完全な監査性を確保します。
- ロール変更を冪等に保ち、キャッシュへ迅速に伝播させる厳格な RBAC 一貫性ルールを適用します。
- プライバシー・バイ・デザインを徹底し、センシティブ属性は保存時／転送時ともマスク、ハッシュ、暗号化します。
- API／イベントは加法的進化で後方互換性を維持し、スキーマ契約を厳守します。
- `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` などのフィーチャーフラグで運用実験を安全に制御します。

### 1.3 テクノロジースタック

| 技術要素 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語／ランタイム | Java 21 (LTS) | バーチャルスレッドを活用したバッチ匿名化を含む実装 |
| フレームワーク | Spring Boot 3.5.6 | REST レイヤー、構成管理、Actuator |
| 永続化 | PostgreSQL 16（user スキーマ） | プロファイル、ロール付与、合意、アウトボックス |
| キャッシュ | Redis 7.2 | プロファイル射影キャッシュ、冪等性台帳 |
| メッセージング | Azure Service Bus Premium | `user.*` イベントの発行、構成ブロードキャストの購読 |
| バッチ | Spring Batch + バーチャルスレッド | 匿名化および整合性ジョブ |
| 可観測性 | OpenTelemetry、Micrometer、Azure Monitor | トレース、メトリクス、構造化ログ |
| シークレット | Azure Key Vault + マネージド ID | 暗号鍵、署名シード、DB 認証情報 |
| フィーチャーフラグ | Azure App Configuration | 二重承認や匿名化の制御 |
| CI/CD | Maven BOM、GitHub Actions、FluxCD | ビルド、自動脆弱性スキャン、デプロイ |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

本サービスはトランザクション・アウトボックスでプロファイル／ロールライフサイクルイベントを発行します。コマンドハンドラは集約を更新し、同一トランザクションでドメインイベントをキューイングします。バックグラウンドディスパッチャが User コンテキスト用の Azure Service Bus トピックに未配信イベントを送信します。通知、分析、認証などのコンシューマは非同期で反応し、ユーザーフローを阻害せずに最終的整合性を保ちます。

```mermaid
graph TD
  C[Client or Admin UI] -->|REST Command| Svc[User Management Service]
  Svc -->|Persist + Outbox| DB[(PostgreSQL)]
  DB --> Pub[Outbox Publisher]
  Pub -->|Service Bus Topics| Bus[(Azure Service Bus)]
  Bus --> Notif[Notification Service]
  Bus --> Auth[Authentication Service]
  Bus --> Analytics[Analytics Service]
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保存データ |
| --- | --- | --- | --- |
| ユーザー管理サービス | プロファイル台帳 | プライマリ属性、嗜好、匿名化状態 | `profile`、`profile_contact`、`profile_preference` |
| ユーザー管理サービス | ロール付与台帳 | RBAC 付与と承認履歴 | `role_assignment`、`role_approval`、`role_audit` |
| ユーザー管理サービス | アウトボックスログ | ドメインイベントの耐久保存 | `outbox_event` |
| 認証サービス | セッションキャッシュ | トークン状態／MFA 登録 | userId 参照のみ |
| 通知サービス | 嗜好プロジェクション | 配信設定のキャッシュ | 派生読み取りモデル |

### 2.3 イベント設計

#### 2.3.1 取り込みイベント

| イベント名 | 発生元 | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Identity.User.SessionEstablished` | 認証サービス | `userId`、`sessionId`、`issuedAt`、`deviceHash` | `last_authenticated_at` 投影をスロットル付きで更新 |
| `FeatureFlag.Updated` | プラットフォーム設定サービス | `flagKey`、`value`、`changedAt` | フラグキャッシュを更新し内部イベントを送出 |
| `Notification.ContactChannel.Bounced` | 通知サービス | `userId`、`channel`、`reason`、`occurredAt` | 連絡先を未検証に設定し、再検証をスケジュール |

#### 2.3.2 発行イベント

| イベント名 | 宛先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `User.Profile.Created` | `user.profile.v1` | `userId`、`locale`、`marketingOptIn`、`createdAt`、`version` | プロファイル作成後 |
| `User.Profile.Updated` | `user.profile.v1` | `userId`、`changedFields`、`locale?`、`marketingOptIn?`、`version` | プロファイル更新後 |
| `User.Profile.Disabled` | `user.account.v1` | `userId`、`disabledAt`、`reasonCode`、`byActor` | プロファイルの無効化時 |
| `User.Profile.Anonymized` | `user.profile.v1` | `userIdHash`、`anonymizedAt`、`anonymizationBatchId` | 匿名化ジョブ完了時 |
| `User.RoleAssignment.Granted` | `user.role.v1` | `userId`、`role`、`grantedAt`、`grantedBy`、`version` | ロール付与承認完了時 |
| `User.RoleAssignment.Revoked` | `user.role.v1` | `userId`、`role`、`revokedAt`、`revokedBy`、`version` | ロール削除時 |
| `User.RoleAssignment.PendingApproval` | `user.role.v1` | `userId`、`role`、`requestedBy`、`requestedAt`、`approvalWindow` | 二重承認ワークフロー開始時 |

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

ヘキサゴナル構成を採用し、HTTP コントローラはリクエスト検証・冪等性ヘッダーの確認後にアプリケーションサービスへ委譲します。アプリケーションサービスはドメインロジックを調整し、ポリシーを検証し、楽観ロック付きリポジトリで永続化します。インフラアダプターはアウトボックス、Redis、Service Bus を扱い、ドメインロジックから技術的関心事を切り離します。

```mermaid
graph TD
  Controllers --> AppServices
  EventConsumers --> AppServices
  AppServices --> DomainServices
  DomainServices --> Repos[Repositories]
  DomainServices --> Cache[(Redis)]
  Repos --> DB[(PostgreSQL)]
  AppServices --> Outbox[Outbox Writer]
  Outbox --> Publisher[Service Bus Publisher]
```

### 3.2 コンポーネント連携

プロファイル更新やロール付与などのコマンドはアプリケーションサービスを経由し、ポリシー→楽観ロック保存→アウトボックス書き込み→キャッシュ無効化の順に処理されます。クエリサービスは投影を返却し、コマンド状態に触れません。

```mermaid
graph TD
  Client --> Controller
  Controller --> CommandService
  CommandService --> DomainPolicy
  DomainPolicy --> Repo
  Repo -->|save with version| DB
  DomainPolicy --> CacheInvalidator
  CommandService --> OutboxWriter
  OutboxWriter --> EventPublisher
  EventPublisher --> ServiceBus
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

プロファイル、連絡先、嗜好、ロール付与はバージョンカウンタを保持し、ドメインイベントを生成してアウトボックスに連携します。

```mermaid
classDiagram
  class Profile {
    +ULID id
    +String locale
    +Boolean marketingOptIn
    +OffsetDateTime createdAt
    +OffsetDateTime updatedAt
    +OffsetDateTime disabledAt
    +String disabledReason
    +boolean anonymized
    +long version
    +applyUpdate(ProfilePatch)
    +disable(String reason, Actor actor)
  }
  class ProfileContact {
    +ULID profileId
    +ContactType type
    +String valueCipher
    +boolean verified
    +OffsetDateTime lastVerification
  }
  class RoleAssignment {
    +ULID profileId
    +String role
    +OffsetDateTime grantedAt
    +String grantedBy
    +boolean pendingApproval
    +OffsetDateTime revokedAt
    +long version
  }
  class OutboxEvent {
    +ULID id
    +String type
    +OffsetDateTime occurredAt
    +String payloadJson
    +boolean published
  }
  Profile "1" -- "0..*" ProfileContact
  Profile "1" -- "0..*" RoleAssignment
  Profile --> OutboxEvent
```

#### 4.1.2 サービスクラス

アプリケーションサービスはワークフローを調整し、ドメインサービスがポリシー（合意、承認、匿名化順序）を実装します。

```mermaid
classDiagram
  class ProfileCommandService {
    +ProfileDto create(CreateProfileCommand)
    +ProfileDto update(UpdateProfileCommand)
    +void disable(DisableProfileCommand)
    +void anonymize(ProfileId)
  }
  class RoleAssignmentService {
    +void grant(RoleGrantCommand)
    +void revoke(RoleRevokeCommand)
    +void approve(RoleApprovalCommand)
  }
  class ProfilePolicyService {
    +void ensureEditable(Profile)
    +void enforceConsentRules(Profile, ProfilePatch)
    +void verifyVersion(Profile, long expectedVersion)
  }
  class RolePolicyService {
    +void requireDualApproval(RoleGrantCommand)
    +void validateRoleTransition(RoleAssignment, RoleGrantCommand)
  }
  ProfileCommandService --> ProfilePolicyService
  ProfileCommandService --> ProfileRepository
  ProfileCommandService --> OutboxService
  RoleAssignmentService --> RolePolicyService
  RoleAssignmentService --> RoleAssignmentRepository
  RoleAssignmentService --> OutboxService
```

### 4.2 シーケンス図

#### 4.2.1 認証サービスとの連携

```mermaid
sequenceDiagram
  participant Auth as Authentication Service
  participant Bus as Service Bus
  participant UserSvc as User Management Service
  participant Repo as ProfileRepository
  Auth->>Bus: Identity.User.SessionEstablished
  Bus->>UserSvc: Consume event
  UserSvc->>Repo: updateLastAuthenticatedAt(userId)
  Repo-->>UserSvc: success
  UserSvc->>Cache: set user:lastAuthAt TTL 1h
```

#### 4.2.2 通知サービスとの連携

```mermaid
sequenceDiagram
  participant UserSvc as User Management Service
  participant Repo as ProfileRepository
  participant Outbox as OutboxWriter
  participant Bus as Service Bus
  participant Notif as Notification Service
  UserSvc->>Repo: save(profile update)
  Repo-->>UserSvc: success
  UserSvc->>Outbox: enqueue User.Profile.Updated
  Outbox-->>Bus: publish batch
  Bus-->>Notif: deliver event
  Notif->>Cache: invalidate notification preference cache
```

## 5. ER 図設計

センシティブな連絡先や嗜好、ロール付与を分離し、匿名化時の影響範囲を限定します。アウトボックスと監査テーブルはすべての変更の証跡を保持します。

### 5.1 データベース設計

```mermaid
erDiagram
  PROFILE ||--o{ PROFILE_CONTACT : has
  PROFILE ||--o{ PROFILE_PREFERENCE : has
  PROFILE ||--o{ ROLE_ASSIGNMENT : has
  PROFILE ||--o{ OUTBOX_EVENT : emits
  PROFILE {
    ULID id PK
    VARCHAR locale
    BOOLEAN marketing_opt_in
    TIMESTAMPTZ created_at
    TIMESTAMPTZ updated_at
    TIMESTAMPTZ disabled_at
    VARCHAR disabled_reason
    BOOLEAN anonymized
    TIMESTAMPTZ anonymized_at
    BIGINT version
  }
  PROFILE_CONTACT {
    ULID id PK
    ULID profile_id FK
    VARCHAR contact_type
    BYTEA value_cipher
    BOOLEAN verified
    TIMESTAMPTZ last_verification
  }
  PROFILE_PREFERENCE {
    ULID id PK
    ULID profile_id FK
    VARCHAR preference_key
    TEXT preference_value
    TIMESTAMPTZ updated_at
  }
  ROLE_ASSIGNMENT {
    ULID id PK
    ULID profile_id FK
    VARCHAR role
    BOOLEAN pending_approval
    VARCHAR requested_by
    TIMESTAMPTZ requested_at
    VARCHAR approved_by
    TIMESTAMPTZ granted_at
    TIMESTAMPTZ revoked_at
    BIGINT version
  }
  OUTBOX_EVENT {
    ULID id PK
    VARCHAR aggregate_type
    ULID aggregate_id
    VARCHAR type
    JSONB payload
    BOOLEAN published
    TIMESTAMPTZ occurred_at
    INTEGER retry_count
  }
```

### 5.2 制約とインデックス

| テーブル | 制約／インデックス | 目的 |
| --- | --- | --- |
| `profile` | 将来の `UNIQUE(lower(email_hash))` | 連絡先識別子の重複防止 |
| `profile` | `INDEX(anonymized, anonymized_at)` | 匿名化バッチ選択 |
| `profile_contact` | `UNIQUE(profile_id, contact_type)` | 連絡先のユニーク性 |
| `role_assignment` | `UNIQUE(profile_id, role)` | ロール重複防止 |
| `role_assignment` | `INDEX(pending_approval, requested_at)` | 承認ポーリング効率化 |
| `outbox_event` | `INDEX(published, occurred_at)` | 発行バッチ効率化 |

## 6. RESTful API 設計

### 6.1 プロファイル API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/users` | 冪等性対応でプロファイル作成 | ヘッダー: `Idempotency-Key`、ボディ: プロファイル情報 | `201` プロファイル DTO |
| GET | `/api/v1/users/{userId}` | ETag 付きでプロファイル取得 | ヘッダー: `Authorization`、パス: `userId` | `200` プロファイル |
| PATCH | `/api/v1/users/{userId}` | 合意ルールを強制した部分更新 | ヘッダー: `If-Match`, `Idempotency-Key`、ボディ: パッチ | `200` 更新済みプロファイル |
| DELETE | `/api/v1/users/{userId}` | 論理削除と匿名化の開始 | ヘッダー: `Authorization`、パス: `userId` | `202` |
| POST | `/api/v1/users/{userId}/disable` | 理由付きで無効化 | ボディ: `reasonCode`, `actor` | `204` |

### 6.2 ロール付与 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/users/{userId}/roles` | ロールを付与（必要に応じ承認） | ボディ: `role`, `requestedBy`, `comment` | `202` または `201` |
| POST | `/api/v1/users/{userId}/roles/{role}/approve` | 保留中の昇格を承認 | ボディ: `approvedBy` | `204` |
| DELETE | `/api/v1/users/{userId}/roles/{role}` | ロールを冪等に失効 | パス: `userId`, `role` | `204` |

### 6.3 嗜好設定 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/users/{userId}/preferences` | 通知嗜好を一覧 | パス: `userId`、クエリ: ページング | `200` リスト |
| PUT | `/api/v1/users/{userId}/preferences/{key}` | 嗜好値を設定 | ボディ: `value`, `source` | `200` 更新結果 |
| DELETE | `/api/v1/users/{userId}/preferences/{key}` | エントリを削除 | パス: `userId`, `key` | `204` |

## 7. 実装クラス設計

### 7.1 REST リソース

#### 7.1.1 ProfileResource

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createProfile()` | 冪等キー付きプロファイル作成 | `CreateProfileRequest` | `ProfileResponse` | スキーマ検証→コマンド呼び出し→ETag 付与 |
| `getProfile()` | プロファイル射影取得 | `userId` | `ProfileResponse` | キャッシュ／リポジトリから取得し ETag を付与 |
| `patchProfile()` | 部分更新 | `userId`, `ProfilePatchRequest` | `ProfileResponse` | `If-Match` 検証→ポリシー適用→アウトボックス発行 |
| `deleteProfile()` | 論理削除 | `userId`, `DeleteProfileRequest` | `void` | 削除フラグ設定、匿名化ジョブ予約 |
| `disableProfile()` | 無効化 | `userId`, `DisableRequest` | `void` | 理由と共に無効化し、イベント発行 |

#### 7.1.2 RoleResource

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `grantRole()` | 付与または保留登録 | `userId`, `RoleGrantRequest` | `ResponseEntity<Void>` | ロール検証→二重承認要否判定→アウトボックス |
| `approveRole()` | 保留承認完了 | `userId`, `role`, `RoleApproveRequest` | `void` | Pending レコードを確定 |
| `revokeRole()` | ロール失効 | `userId`, `role`, `actor` | `void` | 冪等に失効し、イベント発行 |

#### 7.1.3 PreferenceResource

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `listPreferences()` | 嗜好取得 | `userId`, `PageRequest` | `PreferenceListResponse` | 投影を読み出し、センシティブ値をマスク |
| `upsertPreference()` | 嗜好設定 | `userId`, `key`, `PreferenceRequest` | `PreferenceResponse` | 許可キーを検証し、保存 |
| `deletePreference()` | 嗜好削除 | `userId`, `key`, `actor` | `void` | 削除後にイベント発行 |

### 7.2 アプリケーションサービス

#### 7.2.1 ProfileCommandService

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `create()` | プロファイル作成 | `CreateProfileCommand` | `Profile` | 一意性を検証し保存、イベント発行 |
| `update()` | パッチ適用 | `UpdateProfileCommand` | `Profile` | ポリシー適用→楽観ロック保存→アウトボックス |
| `disable()` | 無効化 | `DisableProfileCommand` | `void` | 無効化し監査記録、イベント発行 |
| `anonymize()` | 匿名化実施 | `ProfileId` | `void` | PII を除去しハッシュ参照を維持、イベント発行 |

#### 7.2.2 RoleAssignmentService

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `grant()` | ロール付与 | `RoleGrantCommand` | `void` | 遷移を検証し保留／付与、アウトボックス |
| `approve()` | 保留承認 | `RoleApprovalCommand` | `void` | Pending を確定し付与 |
| `revoke()` | ロール失効 | `RoleRevokeCommand` | `void` | 冪等に失効と監査 |

### 7.3 ドメインサービス

#### 7.3.1 ProfilePolicyService

| メソッド | 説明 | パラメータ | 戻り値 | ロジック |
| --- | --- | --- | --- | --- |
| `ensureEditable()` | 編集可否を検証 | `Profile`, `Actor` | `void` | 削除済み／匿名化済みは編集禁止 |
| `enforceConsentRules()` | 合意ルール適用 | `Profile`, `ProfilePatch` | `void` | 無権限でのマーケティング同意変更をブロック |
| `validateAnonymization()` | 匿名化前提を検証 | `Profile` | `void` | リーガルホールド等が無いか確認 |

#### 7.3.2 RolePolicyService

| メソッド | 説明 | パラメータ | 戻り値 | ロジック |
| --- | --- | --- | --- | --- |
| `requireDualApproval()` | 二重承認の要否を判定 | `RoleGrantCommand`, `FeatureFlagState` | `boolean` | 昇格ロールかつフラグ有効時に承認を要求 |
| `validateRoleTransition()` | 無効な遷移を防止 | `RoleAssignment`, `RoleGrantCommand` | `void` | 重複付与、同一操作者による降格を阻止 |
| `logApprovalAudit()` | 承認監査を記録 | `RoleApprovalCommand` | `void` | ソルト付きハッシュで監査行を保存 |

### 7.4 リポジトリ

#### 7.4.1 ProfileRepository

| メソッド | 説明 | パラメータ | 戻り値 | 備考 |
| --- | --- | --- | --- | --- |
| `save()` | プロファイル保存 | `Profile` | `Profile` | バージョン列で楽観ロック |
| `findById()` | プロファイル取得 | `ProfileId`, `ProjectionType` | `Optional<Profile>` | 部分 select に対応 |
| `markDeleted()` | 論理削除 | `ProfileId`, `Actor` | `int` | `deleted` フラグとタイムスタンプ更新 |

#### 7.4.2 RoleAssignmentRepository

| メソッド | 説明 | パラメータ | 戻り値 | 備考 |
| --- | --- | --- | --- | --- |
| `findActive()` | アクティブロール取得 | `ProfileId`, `Role` | `Optional<RoleAssignment>` | `(profile_id, role)` のカバリングインデックス |
| `save()` | ロール保存 | `RoleAssignment` | `RoleAssignment` | 楽観ロックで挿入／更新 |
| `delete()` | 失効マーク | `ProfileId`, `Role`, `Actor` | `int` | `revoked_at`, `revoked_by` を更新 |

### 7.5 イベント処理

#### 7.5.1 SessionEventConsumer

| メソッド | 説明 | パラメータ | 戻り値 | 処理 |
| --- | --- | --- | --- | --- |
| `handleSessionEstablished()` | 最終認証日時を更新 | `SessionEstablishedEvent` | `void` | 投影を更新しメトリクスを発行 |
| `handleAuthFailure()` | 認証失敗を記録 | `AuthFailureEvent` | `void` | リスクフラグを設定 |

#### 7.5.2 OutboxPublisherService

| メソッド | 説明 | パラメータ | 戻り値 | 処理 |
| --- | --- | --- | --- | --- |
| `publishPending()` | 未発行アウトボックス送信 | `batchSize` | `int` | FIFO 順で指数バックオフ再試行 |
| `markPublished()` | 発行済みに設定 | `EventId` | `void` | `published=true` に更新 |

## 8. 他サービスとの統合設計

### 8.1 統合アーキテクチャ

ユーザー管理サービスは認証、通知、分析、サポート、ログ＆監査と統合します。Service Bus トピックでイベント配信し、REST API で権限を持つコンシューマに情報提供します。すべての統合で相関ヘッダーとハッシュ化された `userId` を伝播します。

```mermaid
sequenceDiagram
  participant Auth as Authentication
  participant UserSvc as User Management
  participant Notif as Notification
  participant Audit as Logging & Audit
  Auth->>UserSvc: GET /users/{id}
  UserSvc-->>Auth: Profile DTO (hash masked)
  UserSvc->>Notif: Publish User.Profile.Updated via Bus
  UserSvc->>Audit: Append audit log through outbox event
```

統合原則:

1. すべての通信で `traceparent`、`x-correlation-id`、ハッシュ化 `userId` を送信。
2. イベントは後方互換な加法的変更のみ許容。
3. 変更系 REST は `Idempotency-Key` 必須で安全な再試行を保証。
4. プライバシー関連処理で依存障害が発生した場合は安全側（停止）に倒す。
5. フィーチャーフラグでリスクの高い統合を段階展開し、ロールバック経路を App Configuration に記録。

### 8.2 イベント統合フロー

#### 8.2.1 プロファイル更新時統合

```mermaid
flowchart TD
  A[PATCH /users/{id}] --> B[Apply Policy Checks]
  B --> C[Persist Profile]
  C --> D[Write Outbox Event]
  D --> E[Publish to user.profile.v1]
  E --> F[Notification Service Updates Templates]
  E --> G[Analytics Service Refreshes Dimension]
```

#### 8.2.2 二重承認ワークフロー

```mermaid
flowchart TD
  A[Role Grant Request] --> B[Create Pending Approval]
  B --> C[Outbox User.RoleAssignment.PendingApproval]
  C --> D[Service Bus Topic user.role.v1]
  D --> E[Support Workflow Service]
  E --> F[Admin Approver Notification]
  F --> G[Approve Endpoint]
  G --> H[Persist Approval]
  H --> I[Publish User.RoleAssignment.Granted]
```

### 8.3 データ整合性保証

#### 8.3.1 イベント順序

- ULID を利用し集約単位で時系列順序を担保。
- アウトボックスは `aggregate_id` ごとに FIFO 処理。
- コンシューマはイベント ID を冪等キーにして重複を防止。

#### 8.3.2 キャッシュ整合性

Redis のプロファイル／最終認証／ロールキャッシュはコミット後直ちに無効化し、障害時は TTL で自己修復します。

```mermaid
flowchart TD
  A[Profile Update Success] --> B[Emit Application Event]
  B --> C[Delete Redis Key user:profile:{id}]
  C --> D[Publish Outbox Event]
  D --> E[Consumers Rehydrate Their Caches]
```

| 項目 | 更新タイミング | 整合性チェック |
| --- | --- | --- |
| `user:profile:{id}` | コミット直後 | DB バージョンと比較 |
| `user:lastAuthAt:{id}` | セッション確立時 | 時刻の単調増加を検証 |
| `user:roles:{id}` | ロール付与／失効時 | リポジトリ件数と照合 |

### 8.4 統合エラー処理

#### 8.4.1 エラーハンドリング戦略

- 外向きの一時障害は指数バックオフ付きで再試行し、権限更新など不可逆処理での無制限リトライは避けます。
- キャッシュ無効化の失敗は許容し、TTL で自然回復させます。
- REST クライアントにはトレース ID を含む RFC7807 レスポンスを返します。

#### 8.4.2 データ修復／リカバリ

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replay-user-outbox` | 未発行イベントの再送 | 管理 CLI で実行 |
| `rebuild-profile-cache` | Redis 投影を再構築 | Spring Batch ジョブ |
| `audit-diff-export` | ハッシュ化スナップショットのエクスポート | Azure Blob への定期ジョブ |

```mermaid
flowchart TD
  A[Incident Detected] --> B[Run replay-user-outbox]
  B --> C[Check Service Bus Delivery]
  C --> D[Execute rebuild-profile-cache]
  D --> E[Validate Metrics]
  E --> F[Close Incident]
```

## 9. 運用統合シナリオ

### 9.1 新規セットアップ

#### 9.1.1 初期構成

```mermaid
flowchart TD
  A[Provision Infra via Terraform] --> B[Create Entra App Registration]
  B --> C[Deploy Service via FluxCD]
  C --> D[Sync Feature Flags from App Configuration]
  D --> E[Run Smoke Tests]
```

手順:

1. Terraform で PostgreSQL スキーマ、Redis、Service Bus トピックを作成。
2. Azure Entra ID 権限を構成。
3. Helm リリースをデプロイし、マネージド ID／Key Vault 参照を設定。
4. 作成／ロール付与／匿名化のスモークテストを実施。
5. プロファイルレイテンシとイベント遅延のダッシュボードを確認。

#### 9.1.2 二重承認ワークフローの有効化

```mermaid
flowchart TD
  A[Enable FEAT_USER_DUAL_APPROVAL_ROLE_GRANT at 10%] --> B[Deploy workflow changes]
  B --> C[Notify security approvers]
  C --> D[Monitor latency metric]
  D --> E[Roll out to 100%]
```

### 9.2 大量アカウント無効化

```mermaid
flowchart TD
  A[Security Alert] --> B[Generate affected user list]
  B --> C[Execute bulk disable job]
  C --> D[Service processes disable API]
  D --> E[Publish User.Profile.Disabled events]
  E --> F[Notification Service alerts users]
```

手順:

1. セキュリティチームが対象 ULID／ハッシュを抽出。
2. 管理 API をコールするバルクジョブを実行。
3. 無効化し監査を記録。
4. イベント発行後、通知サービスがユーザーへ通知。
5. 分析とサポートでフォローアップ。

### 9.5 ログ＆監査サービスとの統合

```mermaid
flowchart TD
  A[Profile Mutation] --> B[Generate Audit Payload]
  B --> C[Write Outbox Audit Event]
  C --> D[Publish to Audit Topic]
  D --> E[Logging & Audit Service store immutable record]
```

## 10. 並行制御と競合対処

### 10.1 並行リクエスト制御

楽観ロックで更新競合を防ぎ、Redis セマフォで二重承認を直列化します。匿名化バッチは `FOR UPDATE SKIP LOCKED` を利用して重複処理を避けます。

#### 10.1.1 責務分離

| サービス | 責務 | 実装詳細 |
| --- | --- | --- |
| ユーザー管理 | プロファイル更新 | バージョン列による楽観ロック |
| ユーザー管理 | ロール承認 | Redis セマフォ |
| バッチ匿名化 | 匿名化処理 | `SKIP LOCKED` を用いたカーソル |

#### 10.1.2 制御アプローチ

```mermaid
flowchart TD
  A[Incoming Command] --> B[Load Aggregate with Version]
  B --> C[Apply Policy]
  C --> D{Optimistic Lock Success?}
  D -->|No| E[Retry with Backoff]
  D -->|Yes| F[Persist Changes]
  F --> G[Write Outbox]
  G --> H[Commit Transaction]
```

#### 10.1.3 DB レベル制御

ロール承認テーブルにチェック制約を追加し、承認済みで `approved_by` が空にならないようにします。

```sql
ALTER TABLE role_assignment
  ADD COLUMN approved_by VARCHAR(64),
  ADD COLUMN approved_at TIMESTAMPTZ,
  ADD CONSTRAINT chk_role_approval
    CHECK ((pending_approval = FALSE AND approved_by IS NOT NULL)
           OR pending_approval = TRUE);
```

```sql
UPDATE profile
SET locale = :locale,
    marketing_opt_in = :marketingOptIn,
    updated_at = now(),
    version = version + 1
WHERE id = :profileId AND version = :expectedVersion;
```

### 10.2 実装拡張

| クラス | メソッド | 説明 |
| --- | --- | --- |
| `ProfileRepositoryExtension` | `updateWithOptimisticLock()` | `OptimisticLockException` 時に 3 回まで再試行 |
| `RoleApprovalLockService` | `acquireApprovalToken()` | Redis `SETNX` で承認を直列化 |

```mermaid
flowchart TD
  A[Second Approval Request] --> B[Acquire Redis Lock]
  B --> C{Lock Acquired?}
  C -->|No| D[Return 409 Conflict]
  C -->|Yes| E[Process Approval]
  E --> F[Release Lock]
```

### 10.3 エラーハンドリング

RFC7807 を用いた衝突応答例:

```json
{
  "type": "https://errors.skishop.example.com/user/profile/conflict",
  "title": "Profile version conflict",
  "status": 409,
  "detail": "The profile was modified by another process. Please retry with the latest ETag.",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-01b067aa0ba902b7-01"
}
```

### 10.4 パフォーマンス最適化

Redis ロックで承認競合を抑制し、メトリクスで TTL 調整を行います。

```mermaid
flowchart TD
  A[Approval Request] --> B[Redis Lock Acquire]
  B --> C{Lock Success?}
  C -->|No| D[Fail Fast + Retry Guidance]
  C -->|Yes| E[Complete Approval]
  E --> F[Release Lock]
```

バルク更新はバウンデッドキューと Spring Batch チャンク処理でバックプレッシャーを実現します。

## 11. まとめ

ユーザー管理サービスは顧客・スタッフプロファイル、RBAC 状態、プライバシー遵守を統括します。ヘキサゴナル設計、トランザクション・アウトボックス、フィーチャーフラグを通じてセキュリティと規制要件を満たしながら運用を保護します。

## 12. 参考文献

| 名称 | URL | 説明 |
| --- | --- | --- |
| Ski Shop Platform Spec | [design-docs/ski-shop-spec.md](../design-docs/ski-shop-spec.md) | システム全体参照 |
| Microservice Template | [template/micro-service-spec-template-en.md](../template/micro-service-spec-template-en.md) | テンプレートガイド |
| Spring Data Documentation | [docs.spring.io/spring-data](https://docs.spring.io/spring-data/) | リポジトリ参照 |
| Azure Service Bus Docs | [learn.microsoft.com/azure/service-bus-messaging](https://learn.microsoft.com/azure/service-bus-messaging/) | メッセージング参照 |
| Azure Key Vault Docs | [learn.microsoft.com/azure/key-vault](https://learn.microsoft.com/azure/key-vault/) | シークレット管理 |

## 13. 匿名化と PII 取り扱い

本サービスは氏名、ソルト付き連絡先ハッシュ、暗号化メール／電話、マーケティング嗜好などの PII を扱います。Azure Key Vault 管理のキーでエンベロープ暗号化し、イベントには原文 PII を含めません。匿名化ジョブは直接識別子を消去し、ハッシュ参照のみ保持、`User.Profile.Anonymized` を発行します。

## 14. 後方互換性ステートメント

REST API と `User.*` イベントは加法的進化方針に従い、既存フィールドの意味・検証ルールを維持します。変更系 API は `Idempotency-Key` と `If-Match` を要求し、安全な再試行を保証します。Service Bus ペイロードは `schema_version` を持ち、既存 ULID を再利用。Redis キーは `user:roles:v1:{userId}` のようにバージョンを含み、移行時に二重書きします。破壊的変更には ADR 更新、コンシューマ契約テスト承認、段階的デプロイとロールバック手順が必要です。

## 15. 関連 ADR

- ADR-0001 Bounded Context Segmentation Strategy
- ADR-0002 Transactional Outbox for Domain Events
- ADR-0003 PostgreSQL Per Service (No Shared Schemas)
- ADR-0006 Privacy Anonymization Workflow & Delayed Hard Delete
- ADR-0008 Feature Flags for Risky Changes (App Configuration)
- ADR-0009 Supply Chain Security (SBOM + Signed Images)

## Appendix C. テスト戦略

| リスク | テスト種別 | ツール | エビデンス |
| --- | --- | --- | --- |
| プロファイル更新リグレッション | ユニット | JUnit 5, Mockito | `mvn -pl user-management-service test` カバレッジ ≥ 85% |
| 二重承認ワークフローのドリフト | 統合 | Spring Boot Test + Testcontainers | CI `user-role-approval-int` |
| アウトボックス配送ギャップ | コンポーネント | Testcontainers + Service Bus エミュレータ | `user-outbox` レポート |
| BFF／サポートとの契約不整合 | コンシューマ契約 | Pact JVM | ブローカーバッジ |
| 匿名化パイプライン整合性 | シナリオ | Spring Batch + 合成データ | `reports/anonymization-validation/` |
| セキュリティリグレッション | 静的＋動的 | OWASP ZAP, Snyk, OWASP Dependency Check | `user-security` ゲート |
| サービスバス／キャッシュ障害耐性 | カオス | Toxiproxy, k6 | Grafana `user-chaos` |

### 品質ゲート

- 行／分岐カバレッジ ≥ 85%、ドメイン突然変異スコア ≥ 70%。
- BFF、サポート、通知、認証の契約が全て成功するまでマージ不可。
- プレリリースで k6 負荷（プロファイル更新、ロール承認）を実施し、p95 < 850ms／承認 SLA < 120s。
- 月次カオス演習で Service Bus と Redis に 30% レイテンシ注入、アウトボックス遅延 < 10s を確認。
- CVSS ≥ 7.0 の脆弱性は `SECURITY_EXCEPTIONS.md` の承認がない限りブロック。

## Appendix D. フィーチャーフラグ

| フラグ | 目的 | 種別 | 既定値 | 指標 | ロールバック条件 | 備考 |
| --- | --- | --- | --- | --- | --- | --- |
| `FEAT_USER_DUAL_APPROVAL_ROLE_GRANT` | 昇格ロールに二重承認を要求 | Experiment | Off (prod) | `user.role.approval.workflow.latency.p95` | レイテンシ > 120s または離脱 > 10% | 1%→100% の段階展開 |
| `SAFE_USER_READ_ONLY_MODE` | インシデント時に読み取り専用へ | Safety | Off | エラー率、バックログ | 書き込みキュー過多、手動中断 | 収束後自動解除 |
| `FEAT_USER_PROFILE_SCHEMA_V2` | 拡張プロファイル属性導入 | Experiment | Off | 契約成功率、スキーマ警告 | 契約失敗発生 | v1/v2 二重書き |
| `SAFE_USER_BULK_DISABLE_GUARD` | 大量無効化の安全装置 | Safety | On (prod) | バッチサイズ、監査完全性 | 監査不一致、操作者未確認 | CAB 承認で Off |
| `FEAT_USER_AI_PROFILE_ENRICHMENT` | AI 嗜好提案 | Experiment | Off | 提案採用率、偽陽性率 | 偽陽性 > 5% 継続 | AI Advise と連携 |

## Appendix E. 構成プロパティ

| プロパティ | 既定値 | 範囲 | 目的 | 戦略 |
| --- | --- | --- | --- | --- |
| `user.profile.idempotencyTtlMinutes` | 30 | 15–60 | 冪等性エントリ保持時間 | App Configuration で調整、`user.idempotency.evictions` 監視 |
| `user.profile.cacheTtlSeconds` | 120 | 60–300 | プロファイル投影 TTL | ヒット率に応じ調整 |
| `user.role.dualApprovalTimeoutMinutes` | 240 | 60–480 | 保留承認の期限 | セキュリティ部門と調整 |
| `user.anonymization.batchSize` | 250 | 100–500 | 匿名化バッチサイズ | ドライラン後に増減 |
| `user.outbox.batchSize` | 200 | 100–400 | アウトボックス発行件数 | `user.outbox.lag.seconds` を監視 |
| `user.serviceBus.maxDeliveryAttempts` | 5 | 3–7 | DLQ 送出前の再試行回数 | ランブックとアラート設定を更新 |
| `user.api.maxConcurrentRequests` | 500 | 300–800 | REST のバーチャルスレッド上限 | Helm 値で調整、カナリア配備 |

## Appendix F. セキュリティとデータ分類

| 対象 | 区分 | 保護 |
| --- | --- | --- |
| `profile_contact.value_cipher` | HIGHLY_SENSITIVE | AES-GCM エンベロープ暗号化、マネージド ID で復号 |
| `profile.email_hash` | SENSITIVE_PII | ソルト付き SHA-512、ログ出力禁止 |
| `role_assignment.approved_by` | SENSITIVE_OPERATIONAL | イベントではマスク、監査ではハッシュ化 |
| `outbox_event.payload` | SENSITIVE_OPERATIONAL | JSONB を暗号化、パブリッシャーで復号 |
| Redis `user:lastAuthAt:{id}` | SENSITIVE_PII | TTL 制限、ACL によりアクセス制御 |

脅威と対応:

| 脅威 | ベクター | 緩和策 |
| --- | --- | --- |
| 無許可ロール昇格 | 管理者資格情報の侵害 | 二重承認、監査ハッシュ、レート制限 |
| キャッシュからの漏洩 | Redis 資格情報侵害 | TLS、ACL 分離、自動ローテーション、異常検知 |
| イベント改ざん | Service Bus 介入 | HMAC 署名、スキーマ検証、リプレイ防止 |
| 匿名化失敗 | ジョブ中断 | 再実行可能なチェックポイント、`anonymization_batch` マーカー、アラート |
| 内部不正 | プロファイルの不正エクスポート | before/after ハッシュ付き監査、四半期レビュー |

## Appendix G. レジリエンス調整と容量

| 操作 | タイムアウト | リトライ | 備考 |
| --- | --- | --- | --- |
| PostgreSQL プロファイル更新 | 250 ms | 0（アプリ再試行） | バーチャルスレッドで接続枯渇を防止 |
| Redis 冪等台帳読み出し | 50 ms | 1（25 ms ジッター） | 失敗時は DB で重複排除し警告 |
| Service Bus 発行 | 600 ms | 3（75/150/300 ms） | 失敗時はアウトボックス残留＋アラート |
| フィーチャーフラグ更新 | 200 ms | 2（50/100 ms） | 失敗率 10% でサーキット開放、キャッシュ利用 |
| 匿名化バッチ | チャンク 5 分 | 2（指数） | チェックポイントで再開、SLA 超過時に警告 |

ベースライン: プロファイル読み取り 900 TPS、更新 350 TPS、ロール付与 150 TPS（30% の余力）。REST バーチャルスレッド 256、バッチ 128。失敗率 > 15% で `user.service.degraded` を発行し、SRE に通知します。
