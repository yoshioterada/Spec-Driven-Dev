# Product Management Service Update Spec Implementation Plan

**Document Purpose:**
`design-docs/03-Inventory-Management-Service-Update-Spec.md` で定義された Phase 4 ハードニングおよび新規 Product CRUD 機能を、安全かつ段階的に本番運用へ持ち込むための 3 フェーズ実装計画を提示する。本計画は現行 Inventory サービスの稼働を維持しつつ、プロダクト投影モジュールの導入、同期/観測性強化、CRUD エクスポーズを行うための指針となる。

---

## フェーズ構成サマリ

| フェーズ | 主目的 | 成果物 | フラグ/ゲート |
| --- | --- | --- | --- |
| Phase A | プロダクト投影の基盤整備 (DB / モジュール雛形 / Feature Flag) | 新スキーマ・モジュール骨格・同期ジョブ雛形 | `FEAT_INV_PRODUCT_PROJECTION` は OFF |
| Phase B | カタログ同期フロー & 観測性・レジリエンス強化 | イベント/REST 同期、Resilience4j, メトリクス, Backfill 完走 | Canary ON, Catalog 連携承認 |
| Phase C | Product CRUD API & Outbox/コマンド連携、本番ローンチ | `/api/v1/products` 全エンドポイント、在庫サービス統合テスト | `FEAT_INV_PRODUCT_CRUD` 段階的 Rollout |

各フェーズは下位環境 (local → dev → staging) を順に通過し、Gate Review で進行可否を判断する。

---

## Phase A ― プロダクト投影基盤の実装

### 目的

- `product` スキーマと関連テーブル/インデックスを Liquibase で作成。
- プロダクトモジュール (`com.skishop.platform.product.*`) のパッケージ構造とポート/アダプタ骨格を構築。
- Feature Flag (`FEAT_INV_PRODUCT_PROJECTION`) と設定トグル (`product.module.enabled`) を導入し、既存機能への影響を遮断。

### スコープ

- `db/changelog/product/V0005__product_projection.yaml` の実装と前方互換性レビュー、バックアウト手順 ドキュメント化。
- メタデータ列 (`source_system`,`source_event_id`,`ingested_at`,`last_synced_at`,`checksum`)・`lower(name)` ファンクショナルインデックス・監査トリガー・`product_projection_audit` / `sync_checkpoint` テーブルを確実に生成する Liquibase 定義を含める。
- リポジトリ/サービスのインターフェース定義 (`ProductProjectionPort`, `ProductSyncInboundPort`) と Spring Configuration (Module wiring) の雛形構築。
- `ProductReadFacade` 経由で空データを返却するガード付きリポジトリ実装 (Flag OFF 時は従来 DTO にフォールバック)。
- Redis キャッシュキー戦略 (`product:sku:{sku}` 等) とインバリデーションポートのプロトタイプ。
- Backfill 用 Spring Batch Job のスケルトンとチェックポイントテーブル (`product.sync_checkpoint`) 生成。

### 主タスク

- Liquibase 変更セット作成 → Review → Local/Staging 適用検証 (メタデータ列・インデックス・トリガーの自動テスト含む)。
- `product.infrastructure.persistence` にて空実装の Repository + エンティティマッピングを作成 (まだ DB アクセスしないガード付き)。
- `product.application` レイヤーにサービスクラス雛形 (未実装メソッドは `UnsupportedOperationException`) + Bean 定義。
- Feature Flag 設定 (Azure App Configuration) を Infra リポジトリに追加し、Config Drift チェックを更新。
- Unitスケルトン (JUnit5) を追加し、CI でのコンパイル確認。
- 将来抽出ガードレール (Spec §9) を JavaDoc/ADR テンプレートに明記し、コードレビューで確認する運用を整備。

### リスク緩和

- Flag OFF 時は既存コードパスに影響しないことを Spring Slices で検証。
- Liquibase を空環境でドライランし、Rollback 手順 (`DROP SCHEMA product CASCADE` は本番禁止 ※代替クリーニング手順を runbook 記載)。
- BOM/依存関係変更が発生する場合は必ず中央 BOM で管理。

### 受け入れ基準

- CI (Maven clean verify, Spotless, Checkstyle) が成功。
- テーブル/インデックスが dev/staging に適用されたことを DBA が確認。
- Feature Flag OFF 時に既存インテグレーションテストが全てパス。
- ADR or テクノロジノートにモジュール分割方針を追記。

### ゲート (G1)

- レビュー会で Liquibase/モジュール構造/フラグ設定の証跡を提示。
- Security チームが新スキーマのアクセス制御 (ロール, Vault シークレット) を承認。

---

## Phase B ― カタログ同期と観測性/レジリエンス整備

### 目的

- Catalog → Product 同期のイベント/REST 双方を実装し、プロダクト投影を最新化。
- Resilience4j 設定、Micrometer 指標、構造化ログを整備し、Backfill + 運用監視体制を構築。
- Backfill ジョブを本番相当データでリハーサルし、Canary rollout の準備を完了。

### スコープ

- Service Bus Consumer (`Catalog.Product.Published`, `Catalog.Product.Updated`, `Catalog.Product.Unpublished`, `Catalog.Product.ImageChanged`, etc.) → `ProductSyncService` 経由で UPSERT。
- Catalog REST fallback クライアント (`catalogProductClient`) と Resilience4j 設定 (CircuitBreaker/Bulkhead/Retry/Timeout) の実装。
- `product.sync.*` 系メトリクス、OTel トレース属性 (`productSku`, `sourceEventId`, `syncMode`) を追加。
- Backfill Job の実装完了 (`Spring Batch` + Checkpoint) と DLQ/エラー処理 (`product_projection_audit` への記録, `Product.SyncFailed` outbox)。
- Grafana/Prometheus ダッシュボード更新、アラート閾値設定 (sync failure, lag > 300s etc.)。

### 主タスク

- Event handler 実装 (idempotent upsert + checksum 比較)。
- カタログ REST API への fallback (pageinated fetch, concurrency guard) と integration test (Testcontainers + WireMock) 作成。
- Backfill job integration test (小規模サンプルデータ) ＆ staging dry-run。
- Structured logging 追加 (hash 化 actor / checksum / traceId)。
- Chaos rehearsal: Catalog REST ダウン / Service Bus 遅延を Toxiproxy 等で再現し、fallback・DLQ を検証。
- 既存サービス (`ReservationApplicationService`, `ReplenishmentSuggestionService`, 既存 REST 応答) で `ProductReadFacade` を使用しプロダクト情報を enrich、Flag OFF 時フォールバックを確認。
- `product.sync.success.count` / `product.sync.failure.count{error}` / `product.projection.lag.seconds` / `product.cache.hit|miss` のメトリクスとダッシュボード連携を実装。
- 検索API 既存レスポンスへのプロダクト補完 (Feature Flag ON 時) の Smoke テスト。
- `Product.SyncFailed` 内部イベントの発火と DLQ/再試行ルートを整備し、メトリクス/ログと連携。
- 大量イベントリプレイ (backlog) の Integration Test を追加し、UPSERT idempotency と再処理が成功することを確認。
- k6 等で同期ジョブ 10 RPS 負荷試験を実施し、Reservation/API p95 < 400ms を検証。

### リスク緩和

- Event スキーマ後方互換性を Pact/JSON Schema で検証 (optional fields gracefully handled)。
- Catalog fallback の rate-limit/timeout 設定を CloudOps と合意。
- Backfill job は Dry-run で READ ONLY モードをサポートし、最初の本番適用は OFF-Hours with Ops watch。
- DLQ 発生時の Runbook (再試行 or 補償) を作成し、Ops トレーニングを実施。

### 受け入れ基準

- Staging 環境で Backfill + 継続同期が成功し、Lag メトリクス < 60s を維持。
- Chaos Drill (Catalog REST failure) で Resilience4j fallback が動作し、DLQ へ流さず graceful degrade。
- Canaries (1% traffic) で `FEAT_INV_PRODUCT_PROJECTION` を ON にし、Reservation/Availability API の p95 < 400ms を確認 (回帰なし)。
- Observability ダッシュボード/アラートが Ops レビューで承認。

### ゲート (G2)

- Architecture Review で 同期設計 (idempotency, checksum) 承認。
- Security Review で ログ/メトリクスの PII 制御 (hash 化, Vault 利用) 合格。
- Operations sign-off: Backfill 実行 Runbook + 監視設定 + DLQ 対応確認。

---

## Phase C ― Product CRUD API と Catalog 差分連携のリリース

### 目的

- `/api/v1/products` 配下の CRUD エンドポイント (検索/詳細/作成/更新/削除/子リソース) を実装し、Feature Flag 下で段階的に公開。
- Inventory 由来変更の Outbox + Catalog Command Queue 連携を構築し、双方向整合性を維持。
- 完全なリリース (Feature Flag rollout, Contract/Performance/Chaos テスト) を完了し、本番運用へ移行。

### スコープ

- Controllers (`product.api`) / Application Services (`ProductCommandService`, `ProductQueryService`) / Domain Validators 実装。
- Search 機能: brand/category/subcategory/publish status/price range/text search/ソート (price,name asc/desc) 対応。
- Idempotency 対応 (Redis 連携), OAuth scope enforcement (`product.reader|writer|admin`).
- 出版イベント: `Product.Created/Updated/Deactivated/VariantChanged`, Outbox integration, Service Bus publish。
- Catalog コマンドキュー (`catalog.product.command.v1`) への diff payload 送信 & Resilience4j。
- キャッシュ無効化 (`product:sku:{sku}`, `product:list:{cursor}`)、Audit Log (`puroduct_audit`) 記録。
- Feature Flag `FEAT_INV_PRODUCT_CRUD` 導入 + Progressive rollout policy (1%→10%→25%→100%)。

### 主タスク

- DTO / Request / Response モデルと Jakarta Validation ルール実装 (列挙型 `material` / `ski_type` / `difficulty_level` / `flex` / `publish_status` を OpenAPI に定義)。
- Repository の検索クエリ (price range, case-insensitive sort `lower(name)`) + functional index活用 での性能検証。
- ビジネスルール (SKU 一意性、ブランド/カテゴリの存在確認、価格制約、Publish 状態遷移、Variant 在庫初期値、Primary Image 一意性) を Domain Validator に実装し、ユニットテストでカバレッジ確保。
- Outbox entries & AsyncAPI schema 更新、契約テスト (Catalog Consumer) 実施。イベントには `change_set` と `source="PRODUCT"` を含め、Schema Drift ガードを CI に組み込み。
- RBAC/Scope 設定 (Azure App Configuration / APIM) と API Gateway rate limit (Bucket4j) の IaC 反映。
- Idempotency (Redis) 実装とリプレイテスト、Problem+JSON エラーレスポンス (validation / authorization / conflict / 5xx) の検証。
- Catalog コマンドキュー向け Resilience4j 設定 (retry/backoff) + DLQ ランブック整備。
- E2E テスト: CRUD → Catalog reconciliation → Product read API への反映検証。
- k6 パフォーマンステスト (Read 50 rps, Write 10 rps, p95 < 350ms) + Chaos (Catalog command queue outage) 実施。
- ドキュメント更新 (OpenAPI, README, `runbooks/product-sync-recovery.md`, `runbooks/product-crud-dlq.md`, `runbooks/product-cache-invalidation.md`, Residual Risk Register, Rollback 手順)。
- Audit Log (`product_audit`) への before/after checksum 記録とハッシュ化 actor の実装、及びテスト。
- API Gateway / Bucket4j による書き込みレート制限と OAuth Scope (`product.reader|writer|admin`) 検証。
- 入力サニタイズ (HTML/URL プロトコル制限) と Problem+JSON エラー応答の統合テスト。
- Micrometer タイマー/カウンタ/ゲージ (`product.api.latency{operation}` など) を実装し、Grafana パネルを更新。

### リスク緩和

- Feature Flag により段階的公開。問題発生時は Flag OFF で即 Rollback。
- Catalog との二重書き込み衝突時: `Product.Updated` イベントに `change_set` を含め、Catalog でコンフリクトポリシー実行。Residual Risk を記録。
- Outbox & コマンドキューの再送ロジック: 5回失敗→DLQ→Ops Alert + Runbook。
- データ整合性: Integration test で partial failure 時のトランザクションロールバック (product + child tables) を保証。
- Spec §9 の抽出ガードレール (スキーマ分離・APIインターフェース・メトリクス名前空間) をゲート審査項目に追加し、逸脱時は ADR と補正計画を提出。

### 受け入れ基準

- CRUD 全エンドポイントのユニット/コンポーネント/統合テストがグリーン。
- Performance & Chaos テスト結果が SLA (p95 < 350ms, DLQ recovery < 5min) を満たす。
- Contract/Pact テスト (Catalog) & AsyncAPI バリデーションが合格。
- Security/Compliance review: Audit log, Idempotency, Rate limit, Scope enforcement を承認。
- Ops トレーニング: CRUD 導入後の運用ハンドブック, 監視, 障害対応手順を完了。

### ローンチ手順

1. Canary 環境で `FEAT_INV_PRODUCT_CRUD` を 1% → 10% → 25% → 100%。
2. 監視指標 (error率, レイテンシ, sync lag, DLQ サイズ) を 24h 監視。
3. 問題があれば Flag OFF + Residual Risk 記録 + Postmortem。
4. フルリリース後、次期計画 (プロダクトサービス抽出) の評価レポートを作成。

### ゲート (G3 / Launch)

- Gate G3: QA & Security sign-off、Catalog チームによる契約確認。
- Launch Gate: Ops/プロダクト/アーキテクト三者の最終承認 + Runbook & Training 完了。

---

## クロスフェーズ依存関係 & ガバナンス

- **依存**: BOM / Maven parent 更新は Phase A で完了し、以降は drift 禁止。Infrastructure (Service Bus, Redis, Grafana) プロビジョンは Phase A/B の早期に対応。
- **レビュー体制**: 各フェーズ終了時に Architecture + Security + Ops Review を開催し、ADR 更新と Residual Risk Log をメンテナンス。
- **テスト戦略**: Unit → Component → Integration → Contract → Performance → Chaos のピラミッドを全フェーズで累積。特に idempotency / checksum / sort/filter のリグレッションテストは自動化し、CI で常時実行。
- **ドキュメント**: OpenAPI/AsyncAPI、Runbook、Rollback、Residual Risk Register、Monitoring Dashboard ID、Feature Flag ポリシーを各フェーズで更新。
- **ドキュメント**: OpenAPI/AsyncAPI、Runbook、Rollback、Residual Risk Register、Monitoring Dashboard ID、Feature Flag ポリシーに加え、Spec §9 ガードレール遵守状況と Spec §10 オープンクエスチョンのステータスを各フェーズでレビュー。

---

## 次アクション (Phase A 着手前)

1. Tech Lead と DBA で Liquibase 変更セットの ER レビュー。
2. Feature Flag 戦略を App Configuration / IaC リポジトリに反映。
3. Dev 環境用 Backfill テストデータと Catalog Mock (WireMock) の準備。
4. ガバナンスチームへ計画概要を共有し、ゲートスケジュールを合意。
5. Spec §10 の未解決課題 (Catalog ACK プロトコル等) のオーナーと期限を設定し、Phase A キックオフで進捗レビュー。

本計画が承認された後、Phase A の詳細タスク分解 (Jira Epics/Stories) とリソースアサインを実施する。
