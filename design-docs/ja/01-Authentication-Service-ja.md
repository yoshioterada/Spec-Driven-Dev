# 認証サービス詳細設計仕様書

## 1. サービス概要

### 1.1 目的と責務範囲

認証サービスは、Ski Shop E-commerce Platform におけるアイデンティティとセッション管理を仲介します。Azure Entra ID と連携し、RS256 署名付き JWT トークンの発行・検証・失効を担います。このサービスは多要素認証（MFA）の登録を管理し、Web／スタッフアプリ向けの PKCE 認可フローを調整し、下流サービスが必要とする失効イベントや監査イベントを発行します。プラットフォームにおける OAuth／OpenID Connect フローを抽象化し、トークンキャッシュを内包するとともに、ローカル開発向けのフィーチャーフラグを制御します。BFF やその他のマイクロサービスが利用するセッション内省のための限定的なセルフサービスエンドポイントを提供します。ユーザープロファイルの変更はユーザー管理サービスの責務に留まり、本サービスはセッションの整合性、条件付きアクセスの適用、失効の全体伝播を保証します。

### 1.2 アーキテクチャ原則

- すべての入出力呼び出しを検証し、相関 ID を伝播し、操作ごとにスコープ済みトークンを要求することでゼロトラストを徹底します。
- マネージド ID と短寿命トークンを優先し、長寿命な共有シークレットを排除します。
- コマンドフロー（トークン発行／失効）とクエリフロー（セッション内省、JWKS メタデータ）を CQRS で分離します。
- トランザクション・アウトボックス経由でドメインイベントを発行し、下流の整合性と少なくとも一度の配送を保証します。
- サーキットブレーカー、ジッター付きリトライ、グレースフルディグレード（例：JWKS キャッシュへのフォールバック）を取り入れつつ、セキュリティ重視の経路では安全に失敗します。
- 本番の姿勢を損なうことなくローカル開発での切り替えを可能にする `SAFE_AUTH_ENFORCEMENT` などのフィーチャーフラグに対応します。

### 1.3 テクノロジースタック

| 技術要素 | 採用技術 | 用途 |
| --- | --- | --- |
| 言語／ランタイム | Java 21 (LTS) | I/O バウンド処理にバーチャルスレッドを活用したサービス実装 |
| フレームワーク | Spring Boot 3.5.6 | REST エンドポイント、構成管理、Actuator、セキュリティ統合 |
| OAuth クライアント | Spring Security OAuth2 Client + Nimbus JOSE | Azure Entra ID との連携、JWT／JWK の処理 |
| 永続化 | PostgreSQL 16（auth スキーマ） | MFA 登録、セッション台帳、アウトボックスの保存 |
| キャッシュ | Redis 7.2 | トークンブラックリスト、PKCE ベリファイア保管、スロットリング |
| メッセージング | Azure Service Bus (Premium) | アイデンティティドメインイベントの発行、フィーチャーフラグ／安全イベントの購読 |
| CI/CD | Maven（共有 BOM）、GitHub Actions、FluxCD | ビルド、セキュリティスキャン、デプロイ |
| 可観測性 | OpenTelemetry、Micrometer、Azure Monitor | トレース、メトリクス、構造化ログ |
| フィーチャーフラグ | Azure App Configuration | `SAFE_AUTH_ENFORCEMENT` などの切り替え管理 |
| シークレット | Azure Key Vault + マネージド ID | クライアントシークレット、署名鍵参照の保管 |

## 2. イベント駆動アーキテクチャ設計

### 2.1 アーキテクチャ概要

認証サービスは、セッションライフサイクルイベントを下流コンシューマから疎結合にするため、イベント駆動設計を採用しています。ユーザー管理サービスが `Identity.User.Created` を発行すると本サービスは取り込み、MFA 登録ワークフローを初期化します。反対に、認証状態が変化するたびに `Identity.User.SessionEstablished`、`Identity.User.SessionRevoked`、`Identity.User.MfaStatusChanged` を発行します。イベントは台帳更新と同一トランザクション内でアウトボックステーブルに蓄積され、Azure Service Bus のトピックへ転送されます。BFF、通知、分析などの下流サブスクライバはイベントを非同期処理し、冪等なコンシューマによってセキュリティ要件を保ちながら最終的な整合性を確保します。

```mermaid
graph TD
  A[User/BFF] -->|PKCE Auth Code| B[Authentication Service]
  B -->|Token Issuance Command| C[Azure Entra ID]
  C -->|JWT/Refresh Token| B
  B -->|Outbox Event| D[(Outbox Table)]
  D -->|Publisher| E[Azure Service Bus Topic identity.sessions.v1]
  E --> F1[Notification Service]
  E --> F2[Frontend BFF]
  E --> F3[Analytics Service]
  subgraph External
    C
  end
```

### 2.2 データ所有と分離設計

| サービス | データ所有 | 責務範囲 | 保存データ |
| --- | --- | --- | --- |
| 認証サービス | セッション台帳 | リフレッシュトークン、デバイス指紋、セッションメタデータの追跡 | `session`、`refresh_token`、`device`、`mfa_enrolment` |
| 認証サービス | MFA 登録 | TOTP 秘密鍵、FIDO2 メタデータ（暗号化済） | `mfa_method`、`mfa_audit` |
| 認証サービス | アウトボックス | セッションライフサイクルイベントの耐久ログ | `outbox_event` |
| ユーザー管理サービス | ユーザープロファイル | ユーザー属性のマスタ | *userId の参照のみ* |

### 2.3 イベント設計

#### 2.3.1 取り込みイベント（Incoming）

| イベント名 | 発生元 | ペイロード概要 | 処理ロジック |
| --- | --- | --- | --- |
| `Identity.User.Created` | ユーザー管理サービス | ULID userId、ロール、ロケール、連絡先設定 | MFA 登録スタブを事前作成し、監査ログを記録。旧エイリアス `User.Profile.Created` もスキーマレジストリで互換 |
| `Identity.User.Disabled` | ユーザー管理サービス | userId、reason、timestamp | すべてのアクティブセッションを失効させ、失効イベントを発行し、台帳に記録 |
| `Identity.User.Anonymized` | ユーザー管理サービス | userId、anonymizedAt | セッションと MFA 情報を削除し、確認イベントを発行 |
| `FeatureFlag.Updated` | プラットフォーム設定サービス | フラグキー、新値 | `SAFE_AUTH_ENFORCEMENT` の変化時にローカルキャッシュを更新し内部イベントを送出 |

#### 2.3.2 発行イベント（Outgoing）

| イベント名 | 送信先 | ペイロード概要 | 発行タイミング |
| --- | --- | --- | --- |
| `Identity.User.SessionEstablished` | トピック `identity.sessions.v1` | sessionId、userId、device hash、issuedAt、expiry、scopes | トークン発行またはリフレッシュ成功時 |
| `Identity.User.SessionRevoked` | `identity.sessions.v1` | sessionId、userId、revokedAt、reason (`USER_REQUEST`\|`ADMIN_OVERRIDE`\|`SESSION_CAP_EXCEEDED`)、actor | 手動／強制ログアウト、ユーザー無効化時 |
| `Identity.User.MfaStatusChanged` | `identity.security.v1` | userId、method type、status、updatedAt | MFA 登録／解除時 |
| `Identity.User.AuthFailureDetected` | `identity.security.v1` | userId（任意）、IP ハッシュ、失敗理由、回数 | 失敗が閾値を超えた際の異常検知 |

> セッション失効の監査ログは Service Bus の契約と同じ理由コード（`USER_REQUEST`、`ADMIN_OVERRIDE`、`SESSION_CAP_EXCEEDED`）を記録し、オペレーター操作の証跡として整合させます。

## 3. 全体アーキテクチャ設計

### 3.1 レイヤードアーキテクチャ

本サービスは REST／メッセージング／Entra ID 連携のアダプターを備えたヘキサゴナルアーキテクチャを実装します。アプリケーションサービスは利用ケース（トークン発行、失効、MFA 登録）を調整し、リポジトリ経由で永続化します。ドメインサービスはポリシー（スコープ検証、セッション上限）を内包し、インフラアダプターが OAuth クライアント、Redis、Service Bus を扱います。クエリサイドはセッション内省向けに最適化された投影を公開します。

```mermaid
graph TD
  UI[REST Controllers] --> APP[Application Services]
  MSG[Service Bus Listener] --> APP
  APP --> DOM[Domain Services]
  DOM --> REP[Repositories]
  DOM --> EXT[OAuth Clients / Managed Identity]
  REP --> DB[(PostgreSQL)]
  DOM --> CACHE[(Redis)]
  APP --> PUB[Outbox Publisher]
  PUB --> BUS[Service Bus]
```

### 3.2 コンポーネント間連携

コマンド（login、revoke、mfaEnroll）はアプリケーションサービスを経由し、ポリシー検証→ドメインロジック→永続化→アウトボックス書き込みを行います。クエリ（セッション内省、JWKS メタデータ）はコマンドロジックを通らず、投影テーブルやキャッシュから読み出します。トークン発行は Entra ID の完了後にのみ実行され、失効は台帳・キャッシュ・イベントをアトミックに更新します。

```mermaid
graph TD
  subgraph Command Side
    REST[REST Command Endpoint]
    REST --> ASvc[AuthCommandService]
    ASvc --> DomSvc[SessionPolicyDomainService]
    DomSvc --> Repo[SessionRepository]
    Repo --> DB[(PostgreSQL)]
    DomSvc --> Cache
    ASvc --> Outbox[OutboxWriter]
  end
  subgraph Query Side
    QREST[REST Query Endpoint]
    QREST --> QuerySvc[SessionQueryService]
    QuerySvc --> Projection[SessionProjection]
    Projection --> DB
    QuerySvc --> Cache[(Redis)]
  end
  Outbox --> Publisher[MessagePublisher]
  Publisher --> SB[(Azure Service Bus)]
```

## 4. UML 図設計

### 4.1 クラス図

#### 4.1.1 エンティティクラス

エンティティはセッション集約、リフレッシュトークン、MFA 手段を表し、ライフサイクルメタデータを保持し、TTL やセッション上限といった不変条件を強制します。

```mermaid
classDiagram
  class Session {
    +ULID sessionId
    +ULID userId
    +Instant issuedAt
    +Instant expiresAt
    +String deviceHash
    +Set<String> scopes
    +boolean revoked
    +revoke(reason)
    +renew(newExpiry)
  }
  class RefreshToken {
    +ULID tokenId
    +ULID sessionId
    +Instant expiresAt
    +String jwtId
    +markUsed()
  }
  class MfaMethod {
    +ULID methodId
    +ULID userId
    +MfaType type
    +MfaStatus status
    +Instant createdAt
    +Instant updatedAt
  }
  Session "1" -- "1..*" RefreshToken : issues
  Session "1" -- "0..*" MfaMethod : verifies
```

#### 4.1.2 サービスクラス

アプリケーション／ドメインサービスは利用ケースを調整し、ポリシー検証と統合を分離します。

```mermaid
classDiagram
  class AuthCommandService {
    +TokenResponse login(AuthRequest)
    +void logout(SessionId, Actor)
    +TokenResponse refresh(RefreshTokenId)
    +void enrolMfa(MfaRequest)
  }
  class SessionPolicyDomainService {
    +void validateDevice(UserId, DeviceFingerprint)
    +void enforceSessionCap(UserId)
    +Duration computeExpiry(Scopes)
  }
  class OAuthClientAdapter {
    +TokenResponse exchangeCode(AuthorizationCode)
    +TokenResponse refresh(RefreshToken)
  }
  AuthCommandService --> SessionPolicyDomainService
  AuthCommandService --> OAuthClientAdapter
  AuthCommandService --> SessionRepository
  AuthCommandService --> OutboxService
```

### 4.2 シーケンス図

#### 4.2.1 ユーザー管理サービスとの連携

```mermaid
sequenceDiagram
  participant UMS as User Management Service
  participant SB as Service Bus
  participant Auth as Authentication Service
  participant DB as PostgreSQL
  UMS->>SB: Publish Identity.User.Created
  SB->>Auth: Consume Identity.User.Created
  Auth->>DB: Initialize mfa_method row (status=Pending)
  Auth->>DB: Append outbox event Identity.User.MfaStatusChanged
  Auth->>SB: Publish via outbox dispatcher
```

#### 4.2.2 フロントエンド BFF との連携

```mermaid
sequenceDiagram
  participant FE as Frontend BFF
  participant Auth as Authentication Service
  participant Entra as Azure Entra ID
  participant Redis as Redis Cache
  participant DB as PostgreSQL
  FE->>Auth: POST /auth/sessions (PKCE code)
  Auth->>Entra: Exchange authorization_code
  Entra-->>Auth: Access+Refresh tokens
  Auth->>SessionPolicyDomainService: Validate session cap
  Auth->>DB: Persist session + refresh token
  Auth->>Redis: Cache token fingerprint
  Auth->>DB: Insert outbox event Identity.User.SessionEstablished
  Auth->>FE: 201 Created (token payload)
```

## 5. ER 図設計

データベーススキーマはセンシティブデータを正規化し、アウトボックステーブルを分離して非同期配送を支援します。デバイス指紋や TOTP 秘密情報などセンシティブな列は Key Vault 管理キーによるエンベロープ暗号化を施します。

### 5.1 データベース設計

```mermaid
erDiagram
  SESSION ||--o{ REFRESH_TOKEN : issues
  SESSION {
    ULID session_id PK
    ULID user_id
    TEXT device_hash
    TEXT scopes_json
    TIMESTAMP issued_at
    TIMESTAMP expires_at
    BOOLEAN revoked
    TIMESTAMP revoked_at
    TEXT revoke_reason
  }
  REFRESH_TOKEN {
    ULID token_id PK
    ULID session_id FK
    TEXT jwt_id
    TIMESTAMP expires_at
    BOOLEAN used
  }
  MFA_METHOD {
    ULID method_id PK
    ULID user_id
    TEXT method_type
    TEXT status
    BYTEA secret_cipher
    TIMESTAMP created_at
    TIMESTAMP updated_at
  }
  OUTBOX_EVENT {
    ULID event_id PK
    TEXT event_type
    TIMESTAMP occurred_at
    JSONB payload
    BOOLEAN published
    TIMESTAMP published_at
  }
```

### 5.2 制約とインデックス

| テーブル | 制約／インデックス | 目的 |
| --- | --- | --- |
| `session` | `UNIQUE(user_id, revoked, device_hash)`（部分） | デバイス 1 つにつき 1 セッションを保証 |
| `session` | `INDEX(user_id, expires_at)` | 失効対象セッションの効率的な検索 |
| `refresh_token` | `UNIQUE(jwt_id)` | JWT ごとの一回限り使用を強制 |
| `mfa_method` | `UNIQUE(user_id, method_type)` | 二重登録の防止 |
| `outbox_event` | `INDEX(published, occurred_at)` | 発行待ちイベントの効率的なポーリング |

## 6. RESTful API 設計

### 6.1 認証 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/auth/sessions` | PKCE 認可コードをトークンに交換し、セッションを作成 | ヘッダー: `Idempotency-Key`、ボディ: `code`、`codeVerifier`、`redirectUri` | `201` アクセス／リフレッシュトークンと有効期限 |
| POST | `/api/v1/auth/sessions/refresh` | リフレッシュトークンで新しいトークンを発行 | ボディ: `refreshToken` | `200` 更新トークン |
| DELETE | `/api/v1/auth/sessions/{sessionId}` | セッションを失効 | パス: `sessionId`、ヘッダー: Bearer token | `204` |
| GET | `/api/v1/auth/.well-known/jwks.json` | Entra から取得した JWKS メタデータを公開 | なし | `200` JSON |

### 6.2 MFA API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| POST | `/api/v1/auth/mfa/enrol` | MFA 登録を開始し、秘密キーやチャレンジを返却 | ボディ: `methodType` | `201` 登録チャレンジ |
| POST | `/api/v1/auth/mfa/verify` | MFA 秘密を確認 | ボディ: `methodId`、`otp` | `204` |
| DELETE | `/api/v1/auth/mfa/{methodId}` | MFA 手段を無効化 | パス: `methodId` | `204` |

### 6.3 セッション内省 API

| メソッド | エンドポイント | 説明 | パラメータ | レスポンス |
| --- | --- | --- | --- | --- |
| GET | `/api/v1/auth/sessions/self` | 現在のユーザーのアクティブセッションを一覧 | クエリ: `limit`、`cursor` | `200` ページング付きリスト |
| POST | `/api/v1/auth/sessions/introspect` | トークン署名と状態を検証 | ボディ: `token` | `200`／`401` |

## 7. 実装クラス設計

### 7.1 REST リソースクラス

#### 7.1.1 SessionResource

セッション API のコマンドを処理し、フィーチャーフラグや冪等性を適用し、監査イベントを発行します。

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `createSession()` | コードをトークンに交換 | `AuthSessionRequest` | `TokenResponse` | `SAFE_AUTH_ENFORCEMENT` を確認し、コマンドサービスを呼び出し、セッションを保存 |
| `refreshSession()` | トークン更新 | `RefreshRequest` | `TokenResponse` | リフレッシュトークンを検証し、使い回しを防止 |
| `revokeSession()` | セッション失効 | `sessionId` | `void` | 所有権／管理者権限を確認し、失効を記録 |

#### 7.1.2 MfaResource

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `enrol()` | MFA 登録開始（`X-Authenticated-User` 必須） | `MfaEnrollRequest` | `MfaEnrollResponse` | 対応方式を検証し、保留状態で保存、共有秘密やバックアップコードを発行 |
| `verify()` | MFA 確認（`X-Authenticated-User` 必須） | `MfaVerifyRequest` | `void` | OTP／バックアップコードを検証し、アクティブ化し、イベントを発行 |
| `delete()` | MFA 手段を削除（`X-Authenticated-User`、管理者オーバーライド可） | `methodId` | `void` | 手段を無効化し、監査＋アウトボックスを付与 |

### 7.2 アプリケーションサービスクラス

#### 7.2.1 AuthCommandService

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `login()` | トークン発行の調整 | `AuthRequest` | `TokenResponse` | PKCE を検証し、Entra を呼び出し、セッションを保存 |
| `logout()` | セッション失効 | `SessionId`、`Actor` | `void` | セッション失効、キャッシュクリア、イベント発行 |
| `refresh()` | 新トークンの発行 | `RefreshTokenId` | `TokenResponse` | 一回限りの利用を強制し、有効期限を更新 |

#### 7.2.2 MfaCommandService

| メソッド | 説明 | パラメータ | 戻り値 | 責務 |
| --- | --- | --- | --- | --- |
| `enrol()` | 秘密とバックアップコードを発行 | `userId`、`MfaEnrollRequest`、`actorId` | `MfaEnrollResponse` | 暗号化秘密を生成し、手段を保存、ハッシュ化したバックアップコードを生成、監査 |
| `verify()` | 手段をアクティブ化 | `userId`、`MfaVerifyRequest`、`actorId` | `void` | OTP／バックアップコードを検証し、コードをローテート、イベントを発行 |
| `disable()` | 手段の削除／失効 | `userId`、`methodId`、`actorId`、`adminOverride` | `void` | 所有権／オーバーライドを検証し、無効化、監査＋イベント付与 |

### 7.3 ドメインサービスクラス

#### 7.3.1 SessionPolicyDomainService

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `enforceSessionCap()` | 同時セッション数を制限 | `UserId` | `void` | アクティブセッションを照会し、上限超過時に最古を失効 |
| `calculateExpiry()` | TTL を算出 | `Scopes` | `Duration` | 基本 10 分のアクセス、14 日のリフレッシュ |
| `validateDeviceFingerprint()` | 異常を検知 | `UserId`、`Fingerprint` | `void` | リスクモデルを確認し、異常をログ |

#### 7.3.2 MfaPolicyDomainService

| メソッド | 説明 | パラメータ | 戻り値 | ビジネスロジック |
| --- | --- | --- | --- | --- |
| `ensureMethodAllowed()` | 役割に応じた手段を検証 | `MethodType`、`Role` | `void` | スタッフ／管理者には FIDO2 を必須とするなどのポリシー適用 |
| `enforceRecoveryCodes()` | バックアップコードを保証 | `UserId` | `void` | 初回登録時にコードを生成 |

### 7.4 リポジトリクラス

#### 7.4.1 SessionRepository

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `saveSession()` | セッション集約を保存 | `Session` | `Session` | 楽観ロックを使用し、同一トランザクションでアウトボックスを書き込み |
| `findActiveByUser()` | アクティブセッションを検索 | `UserId` | `List<Session>` | インデックスを利用し、`revoked=false` をフィルタ |
| `markRevoked()` | セッションを失効に更新 | `SessionId` | `void` | `revoked=true`、`revoked_at`、`reason` を更新 |

#### 7.4.2 RefreshTokenRepository

| メソッド | 説明 | パラメータ | 戻り値 | データアクセス備考 |
| --- | --- | --- | --- | --- |
| `save()` | リフレッシュトークンを保存 | `RefreshToken` | `RefreshToken` | TTL 付きで挿入し、`afterInsert` フックでアウトボックスに連携 |
| `consume()` | 使用済みマーク | `TokenId` | `void` | `used` フラグで再利用を防止 |

### 7.5 イベント処理クラス

#### 7.5.1 EventConsumer（プロファイルイベント）

| メソッド | 説明 | パラメータ | 戻り値 | イベント処理 |
| --- | --- | --- | --- | --- |
| `handleUserCreated()` | 登録初期化 | `UserCreatedEvent` | `void` | MFA 記録を保留状態で作成 |
| `handleUserDisabled()` | 強制失効 | `UserDisabledEvent` | `void` | セッション失効、失効イベントの発行 |

#### 7.5.2 OutboxPublisherService

| メソッド | 説明 | パラメータ | 戻り値 | イベント発行 |
| --- | --- | --- | --- | --- |
| `publishPending()` | 未発行イベントをディスパッチ | `batchSize` | `int` 発行数 | `outbox_event` の `published=false` を読み取り Service Bus に送信 |
| `markPublished()` | 発行済みマーク | `EventId` | `void` | `published=true` に更新 |

## 8. 他マイクロサービスとの統合設計

### 8.1 統合アーキテクチャ

認証サービスはユーザー管理（プロファイルイベント）、フロントエンド BFF（認証 API）、通知（セキュリティ警告）、分析（ログインメトリクス）、ログ＆監査（不変ログ）と統合します。Service Bus トピック、REST API、トレーシングを共通基盤として利用し、リスク分析による強制ログアウトといった複雑なフローではサガを用います。

```mermaid
sequenceDiagram
  participant Risk as Risk Analytics
  participant SB as Service Bus
  participant Auth as Authentication Service
  participant Notif as Notification Service
  participant Audit as Logging & Audit Service
  Risk->>SB: Publish Identity.User.AuthFailureDetected
  SB->>Auth: Consume event
  Auth->>Auth: Evaluate Saga state (failure thresholds)
  Auth->>SB: Publish Identity.User.SessionRevoked
  Auth->>Notif: REST /security/alerts (optional immediate alert)
  Auth->>Audit: Append audit log entry
```

統合指針:

1. すべてのクロスサービス通信に `traceparent` と `correlationId` ヘッダーを含めます。
2. イベントは後方互換性を維持するよう厳密に加法的に進化させます。
3. コマンドは冪等とし、オーケストレーターによる再送で重複セッションが発生しないようにします。
4. セキュリティクリティカルな経路では依存サービス障害時に安全に失敗（アクセス拒否）します。
5. セキュリティ関連のフィーチャーフラグは環境単位で管理され、監査ログを残します。

### 8.2 イベント統合フロー

#### 8.2.1 セッション確立時の統合

```mermaid
flowchart TD
  A[Frontend BFF] --> B{Auth Command}
  B -->|Valid| C[Session Ledger]
  C --> D[Outbox Append]
  D --> E[Publisher]
  E --> F[identity.sessions.v1]
  F --> G[Notification Service]
  F --> H[Analytics Service]
```

#### 8.2.2 強制ログアウトサガの統合

```mermaid
flowchart TD
  A[Risk Analytics Alert] --> B[Service Bus]
  B --> C[Auth Saga Orchestrator]
  C --> D[SessionRepository markRevoked]
  C --> E[Outbox Append]
  E --> F[identity.sessions.v1]
  F --> G[Frontend BFF purge session]
  F --> H[Notification notify user]
  C --> I[Audit Service log]
```

### 8.3 データ整合性の保証

#### 8.3.1 イベント順序の保証

- ULID ベースのイベント ID でパーティションをまたいだ時系列順序を確保します。
- アウトボックス発行は集約（sessionId）単位で FIFO を維持します。
- コンシューマはイベント ID を冪等キーに使用し、副作用の重複を防止します。

#### 8.3.2 キャッシュ整合性管理

Redis はセッション指紋と JWKS メタデータをキャッシュします。失効イベント発行後にローカルでキャッシュを削除し、`Identity.User.SessionRevoked` を介して分散キャッシュを無効化します。JWKS は 5 分ごとに更新し、応答が得られない場合はバックオフします。

```mermaid
flowchart TD
  A[Revocation Event] --> B[Auth Consumer]
  B --> C[Redis Cache Delete]
  C --> D[Publish Local Application Event]
  D --> E[Invalidate BFF Cache]
```

| 項目 | 更新タイミング | 整合性検証 |
| --- | --- | --- |
| `session_fingerprint:{userId}` | ログイン／ログアウト時 | 台帳の件数と比較 |
| `jwks_cache` | 5 分ごと | 既知の kid を用いた署名検証 |
| `mfa_status:{userId}` | MFA 変更イベント時 | DB 行とキャッシュの一致を確認 |

### 8.4 統合エラーハンドリング

#### 8.4.1 エラーハンドリング戦略

- OAuth 交換失敗はマスクした 502（再試行案内付き）を返します。
- Service Bus 発行失敗時は指数バックオフで最大 5 回まで再試行し、残存イベントはアウトボックスに留めつつアラートを上げます。
- Redis 障害時は DB 確認にフォールバックし、台帳が確認できない場合はアクセスを拒否します。
- Entra ID 障害時、ローカル開発を除き `SAFE_AUTH_ENFORCEMENT` を無効にし、セッション作成を拒否します。

#### 8.4.2 データ修復／リカバリ機能

| 機能 | 説明 | 実行方法 |
| --- | --- | --- |
| `replay-outbox` | 一時障害後のアウトボックスイベント再送 | `make replay-outbox service=auth` |
| `session-ledger-reconcile` | 障害後にキャッシュを再構築 | FluxCD 経由で Spring Batch ジョブを実行 |
| `mfa-audit-export` | コンプライアンス向け MFA 監査履歴エクスポート | Blob へ書き出すスケジュールジョブ |

```mermaid
flowchart TD
  A[Incident Trigger] --> B[Run replay-outbox]
  B --> C[Verify Service Bus ack]
  C --> D[Run session-ledger-reconcile]
  D --> E[Update cache]
  E --> F[Close incident]
```

## 9. 具体的な運用統合シナリオ

### 9.1 認証サービスの新規セットアップ

新規デプロイではシークレットのブートストラップ、フィーチャーフラグの同期、Entra との接続、イベント発行の検証が必要です。

#### 9.1.1 初期構成

```mermaid
flowchart TD
  A[Provision resources via Terraform] --> B[Deploy AKS workloads]
  B --> C[Configure Managed Identity]
  C --> D[Sync feature flags (App Configuration)]
  D --> E[Run smoke tests (PKCE flow)]
```

手順:

1. Terraform で PostgreSQL スキーマ、Redis、Service Bus トピックを作成します。
2. Entra アプリ登録を設定し、スコープを公開します。
3. FluxCD による Helm チャートをデプロイし、CSI ドライバ経由でシークレットを取得します。
4. PKCE フロー、リフレッシュ、失効、アウトボックス発行を含むスモークテストを実行します。
5. メトリクス出力とダッシュボードを検証します。

#### 9.1.2 既存環境への MFA 追加

```mermaid
flowchart TD
  A[Enable Feature Flag] --> B[Deploy application changes]
  B --> C[Update App Configuration for MFA policy]
  C --> D[Notify users via Notification Service]
```

手順:

1. `FEAT_AUTH_MFA_ENROLMENT` を 1%→10%→50%→100% と段階的に有効化します。
2. FIDO2／TOTP フローを有効にするコードをデプロイします。
3. ドキュメントを更新し、影響のあるロールへ通知します。
4. `identity.mfa.enrolment_rate` と DLQ 深さを監視します。

### 9.2 強制ログアウト運用

セキュリティインシデント時、運用担当はユーザーやグループのセッションを失効させます。

```mermaid
flowchart TD
  A[Security Alert] --> B[Run forced logout CLI]
  B --> C[Auth API POST /forced-logout]
  C --> D[Revoke sessions]
  D --> E[Publish events]
  E --> F[Notification Service alert user]
```

手順:

1. セキュリティチームが侵害ユーザーを特定します。
2. 証跡と操作者情報を付与した CLI で管理 API を呼び出します。
3. 認証サービスがセッションを失効し、台帳を更新し、イベントを発行します。
4. Analytics がインシデントを記録し、通知サービスがユーザーに知らせます。
5. 事後レビューでキャッシュ再構築を確認します。

### 9.5 通知サービスとの連携

セッション失効や異常ログイン時に通知を送信します。

```mermaid
flowchart TD
  A[Identity.User.AuthFailureDetected] --> B[Notification Service]
  B --> C[Compose template]
  C --> D[Send email/push]
  D --> E[Track delivery]
```

手順:

1. 認証サービスがイベントを発行します。
2. 通知サービスがイベントを取り込み、テンプレートを適用してメッセージを送信します。
3. 配信状況を記録し、失敗時は DLQ に送ります。

### 9.x まとめ

統合は Service Bus トピックと REST API を組み合わせ、強制ログアウトや
MFA ロールアウトでサガとフィーチャーフラグを活用します。豊富なテレメトリ（メトリクス、トレース、監査ログ）により、運用チームは迅速に障害診断と復旧が可能です。

## 10. 並行制御と競合対処

### 10.1 並行リクエスト制御設計

同時ログイン／リフレッシュ／失効コマンドの競合を避けるため、セッション更新に楽観ロックとリトライを適用します。バーチャルスレッドを利用したマネージドスレッドプールで競合を最小化し、ユーザー単位の細粒度ロックでセッション上限を強制します。リフレッシュトークンの使い回し防止には Redis の分散ロックを使用します。

#### 10.1.1 責務分離の原則

| サービス | 責務範囲 | 実装詳細 |
| --- | --- | --- |
| 認証サービス | トークン発行 | セッション集約への楽観ロック |
| 認証サービス | リフレッシュトークン再利用防止 | Redis のアトミックスクリプト |
| 認証サービス | 失効伝播 | アウトボックスイベント＋キャッシュ無効化 |

#### 10.1.2 並行制御の実装アプローチ

- `SELECT ... FOR UPDATE` でセッション行をロックし、最大 3 回まで再試行します。
- Redis Lua スクリプトでリフレッシュトークンの使用フラグを原子的に更新します。
- コミット後に失効イベントを発行し、重複を防ぎます。

```mermaid
flowchart TD
  A[Start Transaction] --> B[Load session with FOR UPDATE]
  B --> C{Conflict?}
  C -->|Yes| D[Retry with backoff]
  C -->|No| E[Apply change]
  E --> F[Commit]
  F --> G[Outbox dispatch]
```

#### 10.1.3 データベースレベル制御

セッションテーブルは行バージョン（`bigint version`）を持ち、楽観ロックに利用します。
トリガーで `updated_at` を自動更新します。

##### テーブル拡張設計

```sql
ALTER TABLE session
  ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
```

##### 原子的な更新クエリパターン

```sql
UPDATE session
SET revoked = TRUE,
    revoked_at = now(),
    revoke_reason = :reason,
    version = version + 1
WHERE session_id = :sessionId AND version = :expectedVersion;
```

### 10.2 実装クラス拡張

#### 10.2.1 SessionRepositoryExtension

| メソッド | 説明 | 戻り値 | 競合処理 |
| --- | --- | --- | --- |
| `revokeWithOptimisticLock()` | セッション失効 | boolean 成否 | `OptimisticLockingFailureException` 発生時に再試行 |

#### 10.2.2 RefreshTokenLockingService

| メソッド | 説明 | 戻り値 | 競合処理 |
| --- | --- | --- | --- |
| `acquireRefreshToken()` | リフレッシュトークンを原子的に取得 | `boolean` | Redis の `SETNX`（期限付き）で実装 |

#### 10.2.3 競合処理フロー

```mermaid
flowchart TD
  A[Refresh Request] --> B[Acquire Redis lock]
  B --> C{Lock acquired?}
  C -->|No| D[Return 409 conflict]
  C -->|Yes| E[Proceed with refresh]
  E --> F[Release lock]
```

### 10.3 エラーハンドリング戦略

- すべての失敗は RFC7807 形式のエラーで返し、トレース ID を付与します。
- レートリミッターとロックアウトイベントを組み合わせ、総当たり攻撃を抑止します。
- Entra ID エラー時は `identity.auth.provider_unavailable` としてマッピングし、再試行推奨を返します。

```json
{
  "type": "https://errors.skishop.example.com/identity/auth/provider_unavailable",
  "title": "Authorization provider unavailable",
  "status": 503,
  "detail": "Azure Entra ID did not respond within the configured timeout.",
  "traceId": "00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01",
  "retryAfter": 5
}
```

### 10.4 パフォーマンス最適化

#### 10.4.1 Redis を用いた分散ロック

認証フローは Redis による高速ロックに依存します。Lua スクリプトで原子的に操作し、ネットワーク往復を抑えます。メトリクスでロック競合を監視し、期限を調整します。

#### 10.4.2 待ち行列システム

ログイン集中時は制限付きスレッドプールと Entra ID のレート制限を尊重します。上流でスロットリングが起きた場合は指数バックオフ付きで待機し、閾値超過で即時失敗して下流を保護します。

## 11. まとめ

認証サービスは OAuth フロー、イベント駆動整合性、厳格なポリシー適用を組み合わせ、安全でレジリエントなアイデンティティ管理を実現します。Service Bus イベントを介したプラットフォーム連携、可観測性と監査ログ、ローカル開発向けフィーチャーフラグにより、本番セキュリティを維持しつつ俊敏性を確保します。CQRS、サガ、並行制御を徹底することでピークシーズンでもスケーラブルに機能します。

## 12. 参考文献

### 12.1 参照リンク

| 名称 | URL | 概要 |
| --- | --- | --- |
| Ski Shop Platform Spec | ../ski-shop-spec.md | 要件の出典 |
| DDD & Architecture Guardrails | ../template/spec-template.md | 全体アーキテクチャ制約 |
| Spring Security OAuth Docs | [docs.spring.io/spring-security](https://docs.spring.io/spring-security/reference/servlet/oauth2) | OAuth2 クライアントリファレンス |
| Azure Entra ID OAuth | [learn.microsoft.com/azure/active-directory/develop](https://learn.microsoft.com/azure/active-directory/develop) | Entra 連携ガイド |
| Azure Service Bus Docs | [learn.microsoft.com/azure/service-bus-messaging](https://learn.microsoft.com/azure/service-bus-messaging/) | メッセージングリファレンス |
| Redis 7.2 Documentation | [https://redis.io/docs/latest/](https://redis.io/docs/latest/) | キャッシュ戦略と Lua スクリプト |
| PostgreSQL 16 Documentation | [https://www.postgresql.org/docs/16/](https://www.postgresql.org/docs/16/) | トランザクション／インデックス／ロック |
| Azure Key Vault Docs | [https://learn.microsoft.com/azure/key-vault/general/](https://learn.microsoft.com/azure/key-vault/general/) | シークレット管理とエンベロープ暗号化 |
| RFC 7636 PKCE | [https://datatracker.ietf.org/doc/html/rfc7636](https://datatracker.ietf.org/doc/html/rfc7636) | PKCE 拡張仕様 |

---

## 13. 匿名化と PII 取り扱い（ガバナンス標準）

認証サービスはハッシュ化された識別子と暗号化アーティファクトのみを保持します。ユーザー ID はユーザー管理サービスのレコードを参照する ULID です。デバイス指紋はソルト付きハッシュ、MFA 秘密（TOTP シード、リカバリコード、FIDO 証明）は Key Vault 管理キーでエンベロープ暗号化されます。ログでは `userId`、`deviceId`、`ip` をハッシュ化して出力します。保持期間はセキュリティポリシーに従い、セッション台帳は 1 年、監査イベントはログ＆監査サービスで 7 年保管します。`Identity.User.Anonymized` を受信すると、残存するセッション／MFA レコードを削除し、確認イベントを発行します。

## 14. 後方互換性ステートメント（標準）

認証 API およびイベントはプラットフォームの加法的進化ポリシーを遵守します。既存フィールドの意味や検証ルールを変更せず、新フィールドはオプションで追加し、サーバー側でデフォルト値を設定します。イベントスキーマ（`Identity.User.*`）はオプション属性の追加とスキーマバージョン管理で進化させ、コンシューマは未知フィールドを許容する必要があります。Redis キーネームスペースにはバージョンサフィックス（例：`session:v1:{sessionId}`）を付与し、二重書き込みで移行を行います。これらの保証を破る変更には ADR 更新、契約テスト強化、シャドウトラフィック検証を伴う段階的デプロイが必要です。

## 15. 関連 ADR

- ADR-0001 Dual Hash Revocation Strategy（デバイス＋セッションハッシュ管理）
- ADR-0002 Risk Scoring Integration Mode（将来のデバイスリスク連携）
- ADR-0003 Device Fingerprint Entropy（ハッシュエントロピー要件）
- ADR-0008 Event Signing Rollout（アイデンティティイベントへの HMAC 導入）
- ADR-0009 Data Anonymization Strategy（強制削除ワークフロー）

## Appendix C. テスト戦略

認証テストはユニット、契約、統合、カオステストを網羅し、セキュリティとセッション整合性を保護します。

| リスク | テスト種別 | ツール | エビデンス |
| --- | --- | --- | --- |
| トークン発行のリグレッション | ユニットテスト | JUnit 5、Mockito | `mvn -pl auth-service test` カバレッジ ≥ 85% |
| PKCE／OAuth ハンドシェイクのずれ | 統合テスト | Spring Boot Test + WireMock（Entra モック） | CI ジョブ `auth-integration` |
| アウトボックス配送ギャップ | コンポーネントテスト | Testcontainers（PostgreSQL、Redis、Service Bus エミュレータ） | GitHub Action `auth-outbox` |
| BFF との契約不整合 | コンシューマ駆動契約 | BFF・サポートとの Pact JVM | Pact ブローカーバッジ `identity-session` |
| MFA 登録競合 | シナリオテスト | Karate + バーチャルスレッド | `artifacts/mfa-race/` レポート |
| セキュリティリグレッション | 動的スキャン | OWASP ZAP baseline、snyk monitor | セキュリティゲート `auth-security` |
| カオス耐性 | カオステスト | Toxiproxy による Entra レイテンシ注入 | Grafana ダッシュボード `identity-chaos` |

### 品質ゲート

- ステートメント＋ブランチカバレッジ ≥ 85%、ドメインモジュールの突然変異スコア ≥ 70%。
- 登録済みコンシューマの契約テストが全て成功してからマージします。
- ログイン／リフレッシュの k6 負荷試験で p95 < 900ms、スループット > 1200 TPS を満たします。
- 月次カオス演習：Entra レイテンシ 30% を注入し、JWKS キャッシュフォールバックとアラートを検証します。
- CVSS ≥ 7.0 の脆弱性は `SECURITY_EXCEPTIONS.md` の承認済例外がない限りブロックします。

## Appendix D. フィーチャーフラグ概要

| フラグ | 目的 | 種別 | 既定値 | 監視メトリクス | ロールバック条件 | 備考 |
| --- | --- | --- | --- | --- | --- | --- |
| `SAFE_AUTH_ENFORCEMENT` | ローカル検証向けの緩和を本番に影響させず切替 | Safety | Off (prod) | 未認証アクセス数、401 率 | 変更窓外での prod 有効化 | 本番での操作は CAB 承認必須 |
| `FEAT_AUTH_DEVICE_TRUST` | ユーザー管理と連携したデバイスリスク評価 | Experiment | Off | リスクスコア精度、偽陽性率 | 偽陽性 > 5% が 10 分継続 | 1%→100% の段階展開 |
| `FEAT_AUTH_STEP_UP_MFA` | 高リスク操作での段階的 MFA | Experiment | Off | ステップアップ成功率、離脱率 | 離脱率 > 15% | カート／セールスと連携 |
| `SAFE_AUTH_FORCE_LOGOUT` | 侵害アカウントの全セッション強制失効 | Safety | Off | 失効レイテンシ、キュー深さ | アウトボックス遅延 > 30s または失効失敗 | 実行後は自動無効化 |
| `FEAT_AUTH_VIRTUAL_THREADS_TUNING` | バーチャルスレッドの調整 | Experiment | On (dev/test) | JVM スレッド数、p95 レイテンシ | スレッド数が基準比 20% 超過 | 可観測性ガード付き |

## Appendix E. 構成プロパティ

| プロパティ | 既定値 | 範囲 | 目的 | 変更戦略 |
| --- | --- | --- | --- | --- |
| `auth.token.accessTtlMinutes` | 10 | 5–30 | アクセストークン有効期間（リスクに応じ調整） | App Configuration で段階展開 |
| `auth.token.refreshTtlDays` | 14 | 7–30 | リフレッシュトークン有効期間 | 通知とキャッシュフラッシュ手順を伴う |
| `auth.session.maxActivePerUser` | 5 | 1–10 | 同時セッション上限 | CAB 承認とサポート通達が必要 |
| `auth.pkce.verifierTtlSeconds` | 600 | 300–900 | PKCE コードベリファイアの Redis TTL | 負荷試験で調整 |
| `auth.rateLimit.loginAttemptsPerMinute` | 12 | 6–20 | デバイスごとのログイン試行上限 | App Config + アラート阈値を更新 |
| `auth.outbox.batchSize` | 100 | 50–200 | アウトボックス発行バッチサイズ | `identity.outbox.lag` を監視して調整 |
| `auth.jwks.cacheTtlSeconds` | 300 | 120–600 | JWKS キャッシュ TTL | 鍵ローテーション期間は短縮 |

構成は Azure App Configuration の動的上書き、Key Vault 参照のシークレット、Helm 値の不変デフォルトで管理され、変更はトレース ID と操作者を伴う監査ログに残します。

## Appendix F. セキュリティとデータ分類

| 対象 | 区分 | 保護 |
| --- | --- | --- |
| `session.device_hash` | SENSITIVE_AUTH | ソルト付きハッシュ、暗号化保存、ログではマスク |
| `session.refresh_token_id` | SENSITIVE_AUTH | UUID 参照のみ保持、本体は AES-GCM で暗号化 |
| `mfa_method.secret_cipher` | HIGHLY_SENSITIVE | Key Vault 管理キーによるエンベロープ暗号化、マネージド ID で取得 |
| `outbox_event.payload` | SENSITIVE_OPERATIONAL | アプリケーションマスターキーで暗号化、パブリッシャーのみ復号 |
| Redis `token:blacklist:{jti}` | SENSITIVE_AUTH | TLS，ACL 制限、期限到達で自動削除 |

脅威概要:

| 脅威 | ベクター | 緩和策 |
| --- | --- | --- |
| クレデンシャルスタッフィング | 自動ログイン試行 | レート制限、異常検知、`SAFE_AUTH_ENFORCEMENT` を本番で無効 |
| トークンリプレイ | 盗用されたリフレッシュトークン | ブラックリスト、ワンタイムリフレッシュ、デバイスハッシュ検証 |
| JWKS 改ざん | 悪意ある JWKS 応答 | 発行者固定、署名チェーン検証、キャッシュフォールバック |
| イベント改ざん | 転送中の改変 | ADR-0008 に基づく HMAC 署名、下流検証 |
| 内部不正使用 | 過度な管理者失効 | before／after ハッシュ付き監査ログ、四半期レビュー |

## Appendix G. レジリエンス調整と容量ベースライン

| 操作 | タイムアウト | リトライ | 備考 |
| --- | --- | --- | --- |
| Entra トークン交換 | 1500 ms | 2 回（100/300 ms ジッター付き） | サーキットブレーカー閾値 10%、失敗時は拒否 |
| Redis ブラックリスト参照 | 75 ms | 1 回（25 ms バックオフ） | 失敗時はトークン内省を必須化 |
| PostgreSQL セッション保存 | 200 ms | 0（アプリ層で再試行） | 楽観ロックが競合を処理 |
| アウトボックス発行バッチ | 500 ms | 3 回（50/150/350 ms） | リトライ失敗時はアウトボックスに残しアラート |
| MFA TOTP 検証 | 300 ms | 1 回（50 ms） | 失敗時はオフライン回復コードにフォールバック |

リージョンあたりのベースライン容量: ログイン 1500 TPS、リフレッシュ 600 TPS、失効 400 TPS（30% の余力を維持）。接続プールは JDBC 50、Redis 200（バーチャルスレッド）。フォールバック率が 20% を超えると `Identity.Auth.Degraded` メトリクスを発行し、SRE に通知します。

```mermaid
flowchart TD
  DetectFailure[External dependency failure] --> TripCB[Trip circuit breaker]
  TripCB --> ActivateFallback[Activate safe-fail response]
  ActivateFallback --> EmitMetric[Emit identity.auth.degraded metric]
  EmitMetric --> NotifyOnCall[Notify on-call SRE]
```
