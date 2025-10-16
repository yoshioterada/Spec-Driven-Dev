# 03 Inventory & Product Service curl 検証レポート

## 1. 実行環境セットアップ

### 1.1 共有 Docker ネットワーク確認

- 検証目的: Inventory や Product の各コンテナが同一ネットワークで疎通できる前提を満たしているかを確認し、後続の API 検証が通信障害で失敗しないようにする。
- 実行コマンド

  ```bash
  docker network ls
  ```

- 実行結果

  ```text
  NETWORK ID     NAME                 DRIVER    SCOPE
  d97813c3e78c   bridge               bridge    local
  cc9d914e7595   docker_default       bridge    local
  b1e76aecb20a   host                 host      local
  0a1fee03cda9   none                 null      local
  d1a04a756b9f   skishop-shared-net   bridge    local
  ```

### 1.2 Inventory スタック起動

- 検証目的: Inventory 管理サービスと依存ミドルウェアのコンテナが正常起動し、API 呼び出しを受け付けられる状態かどうかを確認する。
- 実行コマンド

  ```bash
  docker compose -f docker/docker-compose.inventory-management.yml up -d
  ```

- 実行結果

  ```text
  [+] Running 6/6
   ✔ Container product-postgres          Healthy                 0.6s
   ✔ Container inventory-postgres        Healthy                 0.6s
   ✔ Container inventory-redis           Healthy                 0.6s
   ✔ Container inventory-servicebus-sql  Running                 0.0s
   ✔ Container inventory-servicebus      Started                 0.3s
   ✔ Container inventory-service         Running                 0.0s
  ```

### 1.3 稼働コンテナ状況

- 検証目的: 起動した各コンテナの稼働状態と公開ポートが期待どおりかを確認し、接続先誤りやヘルスチェック失敗を早期に検知する。
- 実行コマンド

  ```bash
  docker ps --format "table {{.ID}}\t{{.Image}}\t{{.Status}}\t{{.Ports}}\t{{.Names}}"
  ```

- 実行結果

  ```text
  CONTAINER ID   IMAGE                                STATUS                   PORTS                              NAMES
  cc7ccfd17fe3   eclipse-temurin:21-jdk               Up 26 minutes            0.0.0.0:8082->8082/tcp             inventory-service
  a5e8def3dc1e   postgres:16-alpine                   Up 28 minutes (healthy)  0.0.0.0:5434->5432/tcp             inventory-postgres
  947d7845733f   postgres:16-alpine                   Up 28 minutes (healthy)  0.0.0.0:5435->5432/tcp             product-postgres
  ed5013f2e2fd   redis:7.2-alpine                     Up 28 minutes (healthy)  0.0.0.0:6381->6379/tcp             inventory-redis
  16dbbd286c11   mcr.microsoft.com/azure-sql-edge     Up 28 minutes (healthy)  1401/tcp, 0.0.0.0:1436->1433/tcp   inventory-servicebus-sql
  52d6c7cd9293   postgres:16-alpine                   Up 35 minutes (healthy)  0.0.0.0:5432->5432/tcp             auth-postgres
  f50b06962eaf   redis:7.2-alpine                     Up 35 minutes (healthy)  0.0.0.0:6379->6379/tcp             auth-redis
  5f71048699c0   quay.io/keycloak/keycloak:25.0.4     Up 35 minutes (healthy)  8080/tcp, 8443/tcp, 9000/tcp,      auth-keycloak
                                                                              0.0.0.0:8085->8085/tcp
  9e67fdaf1c53   mcr.microsoft.com/azure-storage/azurite:latest   Up 2 hours (unhealthy)  0.0.0.0:10000-10002->10000-10002/tcp   auth-azurite
  ```

### 1.4 Product DB スキーマ確認

- 検証目的: Product サービスが操作するスキーマとテーブルが準備済みかを確認し、後続の CRUD 検証でスキーマ不足による失敗を防ぐ。
- 実行コマンド

  ```bash
  docker exec product-postgres psql -U product_user -d product -c "\\dt product.*"
  ```

- 実行結果

  ```text
                       List of relations
   Schema  |           Name           | Type  |    Owner     
  ---------+--------------------------+-------+--------------
   product | brand                    | table | product_user
   product | category                 | table | product_user
   product | databasechangelog        | table | product_user
   product | databasechangeloglock    | table | product_user
   product | product                  | table | product_user
   product | product_additional_spec  | table | product_user
   product | product_image            | table | product_user
   product | product_projection_audit | table | product_user
   product | product_tag              | table | product_user
   product | product_variant          | table | product_user
   product | sync_checkpoint          | table | product_user
  (11 rows)
  ```

### 1.5 サンプル商品データ投入 (10 件以上)

- 検証目的: 検索や在庫連動を評価するための基礎データを投入し、クエリが実データを返却できる状態を整備する。
- 実行コマンド

  ```bash
  docker exec -i product-postgres psql -U product_user -d product <<'SQL'
  SET search_path TO product;
  INSERT INTO brand (id, name, description, country, is_featured, is_active, source_system, source_event_id)
  VALUES
      ('b0000001-0000-0000-0000-000000000001', 'Rossignol', 'フランスの老舗スキーメーカー', 'France', true, true, 'CATALOG', 'seed-brand-001'),
      ('b0000002-0000-0000-0000-000000000002', 'Salomon', 'アルペンスポーツのリーディングブランド', 'France', true, true, 'CATALOG', 'seed-brand-002'),
      ('b0000003-0000-0000-0000-000000000003', 'K2', 'アメリカ発祥のスキーブランド', 'USA', true, true, 'CATALOG', 'seed-brand-003'),
      ('b0000004-0000-0000-0000-000000000004', 'Völkl', 'ドイツ製高品質スキー', 'Germany', true, true, 'CATALOG', 'seed-brand-004'),
      ('b0000005-0000-0000-0000-000000000005', 'Atomic', 'オーストリアの技術革新ブランド', 'Austria', true, true, 'CATALOG', 'seed-brand-005')
  ON CONFLICT (name) DO NOTHING;
  
  INSERT INTO category (id, name, description, parent_id, path, level, sort_order, is_active, source_system, source_event_id)
  VALUES
      ('c1000000-0000-0000-0000-000000000001', 'スキー板', 'スキー板全般', NULL, '/ski-board', 0, 1, true, 'CATALOG', 'seed-cat-001'),
      ('c1000000-0000-0000-0000-000000000002', 'ビンディング', 'ビンディング全般', NULL, '/binding', 0, 2, true, 'CATALOG', 'seed-cat-002'),
      ('c1000000-0000-0000-0000-000000000003', 'ストック', 'ストック全般', NULL, '/pole', 0, 3, true, 'CATALOG', 'seed-cat-003'),
      ('c1000000-0000-0000-0000-000000000004', 'スキーブーツ', 'スキーブーツ全般', NULL, '/boot', 0, 4, true, 'CATALOG', 'seed-cat-004'),
      ('c1000000-0000-0000-0000-000000000005', 'ヘルメット', 'ヘルメット全般', NULL, '/helmet', 0, 5, true, 'CATALOG', 'seed-cat-005')
  ON CONFLICT (path) DO NOTHING;
  
  INSERT INTO product (id, sku, name, description, short_description, category_id, brand_id, material, ski_type, difficulty_level, length, width, weight, radius, flex, publish_status, is_active, is_featured, is_discontinued, is_shadow_copy, base_price, sale_price, cost_price, sales_count, view_count, catalog_version, source_system, source_event_id, source_trace_id, checksum, ingested_at, last_synced_at, published_at, created_at, updated_at, version)
  VALUES
      ('00000001-0000-0000-0000-000000000001', 'ROX-EXP86-BAS', 'Rossignol Experience 86 Basalt', '中上級者向けオールマウンテンスキー', 'オールマウンテン対応スキー', 'c1000000-0000-0000-0000-000000000001', 'b0000001-0000-0000-0000-000000000001', 'WOOD_CORE', 'ALL_MOUNTAIN', 'INTERMEDIATE', '168', '86', '3.2kg', '15m', 'MEDIUM', 'PUBLISHED', true, true, false, false, 82800, NULL, 62000, 150, 1250, 1, 'CATALOG', 'seed-prod-001', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000002-0000-0000-0000-000000000002', 'SAL-SFB-2024', 'Salomon S/Force Bold', '高性能カービングスキー', 'ハードなカービング向け', 'c1000000-0000-0000-0000-000000000001', 'b0000002-0000-0000-0000-000000000002', 'CARBON_FIBER', 'CARVING', 'ADVANCED', '175', '80', '3.0kg', '17m', 'HARD', 'PUBLISHED', true, true, false, false, 98000, NULL, 68000, 210, 1610, 1, 'CATALOG', 'seed-prod-002', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000003-0000-0000-0000-000000000003', 'K2-MB99TI', 'K2 Mindbender 99Ti', 'チタン層搭載オールマウンテンスキー', '高剛性オールマウンテン', 'c1000000-0000-0000-0000-000000000001', 'b0000003-0000-0000-0000-000000000003', 'TITANIUM', 'ALL_MOUNTAIN', 'EXPERT', '184', '99', '3.6kg', '18.5m', 'HARD', 'PUBLISHED', true, false, false, false, 108000, NULL, 76000, 98, 890, 1, 'CATALOG', 'seed-prod-003', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000004-0000-0000-0000-000000000004', 'VOL-KATANA-2024', 'Völkl Katana 108', 'パウダー向けワイドボディスキー', 'パウダーでの浮力抜群', 'c1000000-0000-0000-0000-000000000001', 'b0000004-0000-0000-0000-000000000004', 'WOOD_CORE', 'FREERIDE', 'ADVANCED', '184', '108', '3.9kg', '21m', 'MEDIUM', 'PUBLISHED', true, false, false, false, 112000, NULL, 80000, 75, 640, 1, 'CATALOG', 'seed-prod-004', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000005-0000-0000-0000-000000000005', 'ATO-REDSTER-2024', 'Atomic Redster G9', 'FIS対応レーシングスキー', 'FIS基準のハイスピード', 'c1000000-0000-0000-0000-000000000001', 'b0000005-0000-0000-0000-000000000005', 'CARBON_FIBER', 'RACING', 'EXPERT', '185', '65', '2.8kg', '27m', 'HARD', 'PUBLISHED', true, true, false, false, 126000, NULL, 88000, 320, 2300, 1, 'CATALOG', 'seed-prod-005', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000006-0000-0000-0000-000000000006', 'SAL-QST106', 'Salomon QST 106', 'オールマウンテンで人気のモデル', 'パウダーから整地まで対応', 'c1000000-0000-0000-0000-000000000001', 'b0000002-0000-0000-0000-000000000002', 'KARUBA', 'ALL_MOUNTAIN', 'INTERMEDIATE', '181', '106', '3.5kg', '19m', 'MEDIUM', 'PUBLISHED', true, false, false, false, 115000, NULL, 72000, 240, 1880, 1, 'CATALOG', 'seed-prod-006', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000007-0000-0000-0000-000000000007', 'K2-POACHER', 'K2 Poacher', 'パーク向けツインティップ', 'フリースタイル対応', 'c1000000-0000-0000-0000-000000000001', 'b0000003-0000-0000-0000-000000000003', 'MAPLE', 'PARK', 'INTERMEDIATE', '177', '96', '3.1kg', '19m', 'SOFT', 'PUBLISHED', true, false, false, false, 88000, NULL, 56000, 185, 980, 1, 'CATALOG', 'seed-prod-007', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000008-0000-0000-0000-000000000008', 'VOL-DEACON-80', 'Völkl Deacon 80', 'オールラウンドカービング', 'ゲレンデ用マルチスキー', 'c1000000-0000-0000-0000-000000000001', 'b0000004-0000-0000-0000-000000000004', 'WOOD_CORE', 'ALL_MOUNTAIN', 'ADVANCED', '178', '80', '3.2kg', '16m', 'MEDIUM', 'PUBLISHED', true, false, false, false, 99000, NULL, 69000, 205, 1320, 1, 'CATALOG', 'seed-prod-008', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000009-0000-0000-0000-000000000009', 'ROX-HERO-JR', 'Rossignol Hero Athlete JR', 'ジュニア向けレーシングモデル', 'ジュニアGSモデル', 'c1000000-0000-0000-0000-000000000001', 'b0000001-0000-0000-0000-000000000001', 'WOOD_CORE', 'RACING', 'BEGINNER', '150', '65', '2.4kg', '16m', 'SOFT', 'PUBLISHED', true, false, false, false, 54000, NULL, 42000, 120, 760, 1, 'CATALOG', 'seed-prod-009', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1),
      ('00000010-0000-0000-0000-000000000010', 'ATO-BENT-CHETLER', 'Atomic Bent Chetler 120', 'ディープパウダー向けシグネチャーモデル', 'バックカントリー人気モデル', 'c1000000-0000-0000-0000-000000000001', 'b0000005-0000-0000-0000-000000000005', 'LIGHT_WOOD', 'FREERIDE', 'ADVANCED', '184', '120', '4.1kg', '24m', 'SOFT', 'PUBLISHED', true, true, false, false, 132000, NULL, 92000, 260, 2100, 1, 'CATALOG', 'seed-prod-010', NULL, NULL, NOW(), NOW(), NOW(), NOW(), NOW(), 1)
  ON CONFLICT (lower(sku)) DO NOTHING;
  SQL
  ```

- 実行結果

  ```text
  SET
  INSERT 0 5
  INSERT 0 5
  INSERT 0 10
  ```

### 1.6 アクセストークン取得

- 検証目的: Keycloak から Resource Owner Password Flow でトークンを取得できるかを確認し、保護されたエンドポイントへ認証付きリクエストを送る準備を整える。
- 実行コマンド

  ```bash
  curl -s -X POST http://localhost:8085/realms/skishop/protocol/openid-connect/token \
    -d grant_type=password \
    -d client_id=skishop-auth-service \
    -d client_secret=auth-service-secret \
    -d username=demo-user \
    -d password=demo-password
  ```

- 実行結果

  ```json
  {"access_token":"eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g","expires_in":900,"refresh_expires_in":1800,"refresh_token":"eyJhbGciOiJIUzUxMiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICJjMmVhNDNmYi1jOGJiLTQxOTMtOGRkZi1jOWNkZjgzNmZlYjEifQ.eyJleHAiOjE3NTk1MTMyNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiOGU4NGRhNjEtMzIwNi00NGRhLTk0YjgtZjk0ZGVmMDE4YWFkIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsImF1ZCI6Imh0dHA6Ly9hdXRoLWtleWNsb2FrOjgwODUvcmVhbG1zL3NraXNob3AiLCJ0eXAiOiJSZWZyZXNoIiwiYXpwIjoic2tpc2hvcC1hdXRoLXNlcnZpY2UiLCJzaWQiOiIyMjJmMDg1ZC1hMDdlLTQ5NTAtOGViYS00Njk2ZWRiYjJhMGQiLCJzY29wZSI6IndlYi1vcmlnaW5zIHByb2ZpbGUgcm9sZXMgZW1haWwifQ.3vD_No0nJholi9PbGuhnqdChCJ2-wIzmM-zmuNtKCX8siAf06bH4S4JbNTWsKcGNQUkcc7_OZMYjW_1eofItSQ","token_type":"Bearer","not-before-policy":0,"session_state":"222f085d-a07e-4950-8eba-4696edbb2a0d","scope":"profile email"}
  ```

## 2. Inventory API 検証

### 2.1 GET /api/v1/inventory/stock-items/{sku}

- 検証目的: SKU 単位の在庫サマリー API が Redis キャッシュ経由でも安定取得でき、数量内訳が正しく返るか確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    http://localhost:8082/api/v1/inventory/stock-items/ROX-EXP86-BAS
  ```

- 実行結果

  ```json
  {"sku":"ROX-EXP86-BAS","productName":"Rossignol Experience 86 Basalt","discontinued":false,"totalAvailable":102,"totalReserved":10,"snapshotTime":1759510251.747823,"warehouses":[{"warehouseId":"WH-SEA-01","availableQuantity":102,"totalQuantity":120,"reservedQuantity":10,"discontinued":false,"updatedAt":1759510251.747823}]}
  HTTP 200
  ```

  - Redis キャッシュ設定が不足していたため初回実行時は 500 (Redis connection failure) が発生。`docker/docker-compose.inventory-management.yml` に `SPRING_DATA_REDIS_*` 環境変数を追加し、スタックを再起動することで解消。

### 2.2 GET /api/v1/inventory/availability

- 検証目的: 在庫可用性の検索が SKU・サイズ条件でフィルタされ、ページングレスポンスを正確に返せるかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    "http://localhost:8082/api/v1/inventory/availability?sku=ROX-EXP86-BAS&size=10" \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA"
  ```

- 実行結果

  ```json
  {"data":[{"sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","channel":"ECOM","availableQuantity":100,"safetyStock":15,"discontinued":false,"snapshotTime":1759512182.09466}],"totalElements":1,"totalPages":1,"pageNumber":0,"pageSize":10}
  HTTP 200
  ```

### 2.3 POST /api/v1/inventory/reservations

- 検証目的: カート確保フローを想定して在庫予約を新規作成でき、Idempotency-Key を伴うリクエストが 201 を返すか検証する。
- 使用アクセストークン: Keycloak デモユーザー (`Authorization: Bearer <token>`)
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST \
    http://localhost:8082/api/v1/inventory/reservations \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    -H "Idempotency-Key: d8a4fce6-d0ff-4e51-9d81-dc2fd15ca57d" \
    -H "Content-Type: application/json" \
    -d '{"orderId":"ORD-20251004-001","ttlSeconds":900,"actorHash":"demo-user-hash","lines":[{"sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","quantity":2}]}'
  ```

- 実行結果

  ```json
  {"reservations":[{"id":"01K6NHBKRRYWEYESCE92VGH0TM","orderId":"ORD-20251004-001","sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","requestedQuantity":2,"reservedQuantity":2,"confirmedQuantity":0,"releasedQuantity":0,"status":"PENDING_CONFIRMATION","expiresAt":1759512857.2590318,"createdAt":1759511957.2590318,"updatedAt":1759511957.2590318}]}
  HTTP 201
  ```

  - 応答で得た予約 ID: `01K6NHBKRRYWEYESCE92VGH0TM`

### 2.4 GET /api/v1/inventory/reservations/{reservationId}

- 検証目的: 作成済み予約が予約 ID で参照でき、確保数量や状態が保持されているかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    http://localhost:8082/api/v1/inventory/reservations/01K6NHBKRRYWEYESCE92VGH0TM
  ```

- 実行結果

  ```json
  {"id":"01K6NHBKRRYWEYESCE92VGH0TM","orderId":"ORD-20251004-001","sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","requestedQuantity":2,"reservedQuantity":2,"confirmedQuantity":0,"releasedQuantity":0,"status":"PENDING_CONFIRMATION","expiresAt":1759512857.259032,"createdAt":1759511957.259032,"updatedAt":1759511957.259032}
  HTTP 200
  ```

### 2.5 PATCH /api/v1/inventory/reservations/{reservationId}/confirm

- 検証目的: 決済確定に伴う予約確定操作が成功し、数量の振り替えとステータス更新が期待どおり行われるか検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PATCH \
    http://localhost:8082/api/v1/inventory/reservations/01K6NHBKRRYWEYESCE92VGH0TM/confirm \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    -H "Content-Type: application/json" \
    -d '{"quantity":2,"correlationId":"checkout-flow-001","actorHash":"demo-user-hash","reason":"payment authorized"}'
  ```

- 実行結果

  ```json
  {"id":"01K6NHBKRRYWEYESCE92VGH0TM","orderId":"ORD-20251004-001","sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","requestedQuantity":2,"reservedQuantity":0,"confirmedQuantity":2,"releasedQuantity":0,"status":"CONFIRMED","expiresAt":1759512857.259032,"createdAt":1759511957.259032,"updatedAt":1759512075.820927}
  HTTP 200
  ```

### 2.6 （リリース検証用）追加予約の作成

- 検証目的: 並列操作を想定し別予約を作成できるか、再利用された Idempotency-Key がなくても正常作成されるかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST \
    http://localhost:8082/api/v1/inventory/reservations \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
  -H "Idempotency-Key: 91b427c9-0080-4d43-bd20-8f9b42b7cb4e" \
    -H "Content-Type: application/json" \
    -d '{"orderId":"ORD-20251004-002","actorHash":"demo-user-hash","lines":[{"sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","quantity":1}]}'
  ```

- 実行結果

  ```json
  {"reservations":[{"id":"01K6NHHG2MT7PDKTVWM039P5K9","orderId":"ORD-20251004-002","sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","requestedQuantity":1,"reservedQuantity":1,"confirmedQuantity":0,"releasedQuantity":0,"status":"PENDING_CONFIRMATION","expiresAt":1759513050.0945418,"createdAt":1759512150.0945418,"updatedAt":1759512150.0945418}]}
  HTTP 201
  ```

  - 応答で得た予約 ID: `01K6NHHG2MT7PDKTVWM039P5K9`

### 2.7 PATCH /api/v1/inventory/reservations/{reservationId}/release

- 検証目的: 注文キャンセル時の在庫解放が正しく反映され、予約状態が RELEASED に遷移するかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PATCH \
    http://localhost:8082/api/v1/inventory/reservations/01K6NHHG2MT7PDKTVWM039P5K9/release \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    -H "Content-Type: application/json" \
    -d '{"quantity":1,"correlationId":"checkout-cancel-001","actorHash":"demo-user-hash","reason":"Customer cancelled before payment"}'
  ```

- 実行結果

  ```json
  {"id":"01K6NHHG2MT7PDKTVWM039P5K9","orderId":"ORD-20251004-002","sku":"ROX-EXP86-BAS","warehouseId":"WH-SEA-01","requestedQuantity":1,"reservedQuantity":0,"confirmedQuantity":0,"releasedQuantity":1,"status":"RELEASED","expiresAt":1759513050.094542,"createdAt":1759512150.094542,"updatedAt":1759512182.09466}
  HTTP 200
  ```

### 2.8 POST /api/v1/inventory/stock-adjustments

- 検証目的: 手動棚卸しなどの在庫調整イベントを登録でき、監査情報付きで 201 を返すかを検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST \
    http://localhost:8082/api/v1/inventory/stock-adjustments \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    -H "Content-Type: application/json" \
    -H "X-Correlation-Id: stock-adjustment-test-001" \
    -d '{"sku":"SAL-QST106","warehouseId":"WH-DNV-02","delta":5,"adjustmentType":"ON_HAND","reason":"Manual cycle count","actorHash":"demo-user-hash"}'
  ```

- 実行結果

  ```json
  {"id":"01K6NHMJDCQ9T0FP6FYB1AMNCX","sku":"SAL-QST106","warehouseId":"WH-DNV-02","channel":"RETAIL","deltaQuantity":5,"adjustmentType":"ON_HAND","reason":"Manual cycle count","actorHash":"demo-user-hash","createdAt":1759512250.7906446}
  HTTP 201
  ```

### 2.9 PUT /api/v1/inventory/safety-stock/{sku}

- 検証目的: 倉庫ごとの安全在庫量を更新できるかを確認し、アラート閾値の変更が反映されることを確かめる。
- 実行コマンド

  ```bash
  curl -s -w "HTTP %{http_code}\n" -X PUT \
    http://localhost:8082/api/v1/inventory/safety-stock/SAL-QST106 \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTIzNTIsImlhdCI6MTc1OTUxMTQ1MiwianRpIjoiYTAyYzY3ODktODE4ZC00ODZjLWJjODItYjQ3NTlkZmVlMjVhIiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiMjIyZjA4NWQtYTA3ZS00OTUwLThlYmEtNDY5NmVkYmIyYTBkIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6InByb2ZpbGUgZW1haWwiLCJlbWFpbF92ZXJpZmllZCI6dHJ1ZSwibmFtZSI6IkRlbW8gVXNlciIsInByZWZlcnJlZF91c2VybmFtZSI6ImRlbW8tdXNlciIsImdpdmVuX25hbWUiOiJEZW1vIiwiZmFtaWx5X25hbWUiOiJVc2VyIiwiZW1haWwiOiJkZW1vLXVzZXJAZXhhbXBsZS5jb20ifQ.oBBjTNfFohsoMxAY-K7krRezjphM6l1xWBNsGzBOlpK0iwPgUFb2eSaJJ2d3H5lDpWhoGCGzbymWQOXY4qNXuvEAqxXMoSAQBOc8YD3MjqrljFg78AF_RMU-EqHJijYE20XalkAKN-AeRWDYBxP03rrwku-EJNWP-3woWVPxGKNeNFQaION_Jb0lYgi3DPCqe2jueMoIg8bsyPF1FxWHn5NVXTlWkBEGRNo8ITt4soN8LMIrphpQLmms4f30My_BsQ8hvpxvc6gq3bbu6App58TNexglsfYtqHyrm4J7zj1loR76CeYT8YiXuWnMWXBBMf44MDsfniSnqpQaIs765g" \
    -H "Content-Type: application/json" \
    -H "X-Correlation-Id: safety-stock-test-001" \
    -d '{"warehouseId":"WH-DNV-02","safetyStock":20,"reason":"Seasonal update","actorHash":"demo-user-hash"}'
  ```

- 実行結果

  ```text
  HTTP 204
  ```

### 2.10 GET /api/v1/inventory/replenishment-suggestions

- 検証目的: 補充提案の一覧取得がフィルタ条件なしでも正しく返り、需要分析結果が参照できるかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    http://localhost:8082/api/v1/inventory/replenishment-suggestions \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9KcVhoWm9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA"
  ```

- 実行結果

  ```json
  {"data":[{"id":"01JK0F4CXA0VZ0M3Q6WJ8RP001","sku":"SAL-QST106","warehouseId":"WH-DNV-02","channel":"RETAIL","suggestedQuantity":30,"safetyStock":10,"availableQuantity":48,"status":"RESOLVED","reason":"Seasonal demand spike","leadTimeDays":14,"createdAt":1759508401.904406,"updatedAt":1759509951.738071}],"totalElements":1,"totalPages":1,"pageNumber":0,"pageSize":20}
  HTTP 200
  ```

### 2.11 POST /api/v1/inventory/bundles

- 検証目的: バンドル SKU の定義追加・更新が行え、構成商品との整合性チェックが通るかを検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST \
    http://localhost:8082/api/v1/inventory/bundles \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA" \
    -H "Content-Type: application/json" \
    -d '{"bundleSku":"BUNDLE-ROX-PACK","displayName":"Rossignol Starter Pack","active":true,"components":[{"componentSku":"ROX-EXP86-BAS","quantity":1},{"componentSku":"SAL-QST106","quantity":1}]}'
  ```

- 実行結果

  ```text
  HTTP 200
  ```

  - 初回投入時は HTTP 201 (レスポンスボディなし) で新規バンドルを作成。再実行では既存定義の更新として 200 が返却された。

### 2.12 GET /api/v1/inventory/bundles/BUNDLE-ROX-PACK/availability (アクティブ時)

- 検証目的: バンドルが有効状態の際、構成部品在庫から算出した販売可能数を正しく返すか確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    http://localhost:8082/api/v1/inventory/bundles/BUNDLE-ROX-PACK/availability \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA"
  ```

- 実行結果

  ```json
  {"bundleSku":"BUNDLE-ROX-PACK","displayName":"Rossignol Starter Pack","active":true,"availableBundles":53,"components":[{"componentSku":"ROX-EXP86-BAS","requiredQuantity":1,"availableQuantity":100},{"componentSku":"SAL-QST106","requiredQuantity":1,"availableQuantity":53}]}
  HTTP 200
  ```

### 2.13 DELETE /api/v1/inventory/bundles/BUNDLE-ROX-PACK

- 検証目的: バンドル定義の削除操作が 204 で応答し、後続の可用性計算に反映されるかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X DELETE \
    http://localhost:8082/api/v1/inventory/bundles/BUNDLE-ROX-PACK \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA"
  ```

- 実行結果

  ```text
  HTTP 204
  ```

### 2.14 GET /api/v1/inventory/bundles/BUNDLE-ROX-PACK/availability (非アクティブ時)

- 検証目的: 非アクティブ化後の可用性取得時挙動を確認し、安全フラグ設定により応答コードがどう変化するかを把握する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" \
    http://localhost:8082/api/v1/inventory/bundles/BUNDLE-ROX-PACK/availability \
    -H "Authorization: Bearer eyJhbGciOiJSUzI1NiIsInR5cCIgOiAiSldUIiwia2lkIiA6ICI3SUJPNkNJck8tTTc0Mks1UVRhc0pwLXRpbk9EQkhkSmdRTWE4In0.eyJleHAiOjE3NTk1MTM1MjYsImlhdCI6MTc1OTUxMjYyNiwianRpIjoiMTgzNDMxOTYtMmYwNi00MDU5LTk2ZTctNmUwZDlhOGQ0NmY0IiwiaXNzIjoiaHR0cDovL2F1dGgta2V5Y2xvYWs6ODA4NS9yZWFsbXMvc2tpc2hvcCIsInR5cCI6IkJlYXJlciIsImF6cCI6InNraXNob3AtYXV0aC1zZXJ2aWNlIiwic2lkIjoiZjZjZGE5ZjUtYTZlZi00NDU5LThlOTItYjY4YTU3ZGJjNzhiIiwiYWxsb3dlZC1vcmlnaW5zIjpbImh0dHA6Ly9sb2NhbGhvc3Q6ODA4MCJdLCJyZWFsbV9hY2Nlc3MiOnsicm9sZXMiOlsib2ZmbGluZV9hY2Nlc3MiLCJ1bWFfYXV0aG9yaXphdGlvbiIsImN1c3RvbWVyIl19LCJzY29wZSI6Im9wZW5pZCBwcm9maWxlIGVtYWlsIiwiZW1haWxfdmVyaWZpZWQiOnRydWUsIm5hbWUiOiJEZW1vIFVzZXIiLCJwcmVmZXJyZWRfdXNlcm5hbWUiOiJkZW1vLXVzZXIiLCJnaXZlbl9uYW1lIjoiRGVtbyIsImZhbWlseV9uYW1lIjoiVXNlciIsImVtYWlsIjoiZGVtby11c2VyQGV4YW1wbGUuY29tIn0.VzFZB7ra3105rgao4boGiwBoraxwpvGBq-UnPRrVqaj8K3hoFKsySEa0dEsJ7gLUN7m-W-WkWX0lz1lAWsZssKdmmtpVy3Xp5qDY3XDsZC3DeleUXnF5GEPHe88AEyotJ7Ai30Hn2swDgkAMPu8N3PNa1OJNL7inw5RdW0nXcJkQVlDrIIRJ8g2gn2AMEqRftyROSfqL-n3rvUfhBFFAzvO7T-iVXw85YjhsuEfcvFJ6Lr4vov-5HktEJ04s28LyJYzbLKojLUuYIfeC08BWTWIZcmluKfcBVnP_il6pgd1LJfdCr3jioldquIMhbWlb54o4HKlzFnHvAI6RO-OrzA"
  ```

- 実行結果

  ```json
  {"bundleSku":"BUNDLE-ROX-PACK","displayName":"Rossignol Starter Pack","active":false,"availableBundles":53,"components":[{"componentSku":"ROX-EXP86-BAS","requiredQuantity":1,"availableQuantity":100},{"componentSku":"SAL-QST106","requiredQuantity":1,"availableQuantity":53}]}
  HTTP 200
  ```

  - サービスのセーフティフラグ `SAFE_INV_BUNDLE_AVAILABILITY_INACTIVE=false` のため、非アクティブ状態でも計算結果が 200 で返却される (仕様上は 409 となるケース)。

## 3. Product API 検証

事前準備として Keycloak のパスワード認証で取得したトークンを `ACCESS_TOKEN` に保持し、必要に応じて `REPORT_PRODUCT_ID` / `REPORT_PRODUCT_ETAG` / 各種バリアント・画像 ID をエクスポートした。全ての書き込み系リクエストには `Idempotency-Key` と `If-Match` (最新 ETag) を付加している。

### 3.1 GET /api/v1/products

- 検証目的: キーワード検索とカーソルページングが期待どおり機能し、部分一致クエリで対象商品を取得できるか確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -G \
    http://localhost:8082/api/v1/products \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    --data-urlencode "limit=2" \
    --data-urlencode "query=Report"
  ```

- 実行結果

  ```json
  {"items":[{"id":"0199ac20-240f-db67-31c2-974cc13f3431","sku":"INV-REPORT-EDGE","name":"Report Edge All-Mountain Ski","publishStatus":"PUBLISHED","active":true,"featured":false,"basePrice":88000.00,"salePrice":82000.00,"updatedAt":1759529411.599419000}],"hasNext":false}
  HTTP 200
  ```

### 3.2 POST /api/v1/products

- 検証目的: 新規商品の登録が Idempotency-Key 付きで成功し、バリアント・画像・タグ・スペックを含む作成レスポンスが返るか検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST http://localhost:8082/api/v1/products \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "X-Correlation-Id: product-report-001" \
    -H "X-Actor-Hash: demo-user-hash" \
    -d @<(cat <<'JSON'
  {
    "sku": "INV-REPORT-EDGE",
    "name": "Report Edge All-Mountain Ski",
    "description": "検証用に作成したオールマウンテン向けスキー。",
    "shortDescription": "レポート作成用 SKU",
    "brandId": "b0000002-0000-0000-0000-000000000002",
    "categoryId": "c1000000-0000-0000-0000-000000000001",
    "publishStatus": "PUBLISHED",
    "active": true,
    "featured": false,
    "discontinued": false,
    "shadowCopy": false,
    "material": "CARBON",
    "skiType": "ALL_MOUNTAIN",
    "difficultyLevel": "INTERMEDIATE",
    "length": "175",
    "width": "95",
    "weight": "3.4kg",
    "radius": "17m",
    "flex": "MEDIUM",
    "basePrice": 88000,
    "salePrice": 82000,
    "costPrice": 60000,
    "catalogVersion": 1,
    "publishedAt": "2025-10-03T10:00:00Z",
    "variants": [
      {
        "variantType": "SIZE",
        "variantValue": "175",
        "sku": "INV-REPORT-EDGE-175",
        "additionalPrice": 0,
        "defaultVariant": true,
        "stockQuantity": 18
      }
    ],
    "images": [
      {
        "imageUrl": "https://cdn.skishop.local/images/products/report-edge-main.jpg",
        "altText": "Report Edge メイン画像",
        "imageType": "MAIN",
        "sortOrder": 1,
        "primary": true,
        "etag": "img-report-edge-main-v1"
      }
    ],
    "tags": ["report","edge","all-mountain"],
    "additionalSpecs": {
      "core": "Poplar",
      "camber": "Traditional",
      "country": "Austria"
    }
  }
  JSON
  )
  ```

- 実行結果

  ```json
  {"id":"0199ac20-240f-db67-31c2-974cc13f3431","sku":"INV-REPORT-EDGE","publishStatus":"PUBLISHED","active":true,"basePrice":88000,"salePrice":82000,"variants":[{"id":"0199ac20-2413-a419-1696-ef4d646a9769","sku":"INV-REPORT-EDGE-175"}],"images":[{"id":"0199ac20-2421-9b29-c5df-ee0817344b61","imageType":"MAIN"}],"tags":["all-mountain","edge","report"],"additionalSpecs":{"core":"Poplar","country":"Austria","camber":"Traditional"},"etag":"\"0:272800002:1543494330\""}
  HTTP 201
  ```

### 3.3 GET /api/v1/products/{productId}

- 検証目的: 作成した商品の詳細が ID 参照で取得でき、ETag を含む完全なリソース表現が返るか確認する。
- 実行コマンド

  ```bash
  curl -s -D - -H "Authorization: Bearer $ACCESS_TOKEN" \
    http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID
  ```

- 実行結果 (抜粋)

  ```text
  HTTP/1.1 200
  ETag: "0:272800002:1543494330"
  {"id":"0199ac20-240f-db67-31c2-974cc13f3431","sku":"INV-REPORT-EDGE",...}
  ```

### 3.4 PUT /api/v1/products/{productId}

- 検証目的: 全置換更新が行えるかを確認し、失敗時のエラー内容とトレース ID がログと突合できるかを検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PUT http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"sku":"INV-REPORT-EDGE","name":"Report Edge All-Mountain Ski","salePrice":81000,"featured":true,...}'
  ```

- 実行結果

  ```json
  {"type":"https://docs.skishop.dev/errors/common/internal","title":"Internal server error","status":500,"detail":"An unexpected error occurred. Reference logs with traceId for details.","properties":{"traceId":"24ac98f4c8e230aeb5b2c83acf0fccf7"}}
  HTTP 500
  ```

- ログ抜粋

  ```text
  ERROR ... SQLState: 23505 - duplicate key value violates unique constraint "uq_product_variant" (traceId=24ac98f4c8e230aeb5b2c83acf0fccf7)
  ```

### 3.5 PATCH /api/v1/products/{productId}

- 検証目的: 部分更新が If-Match 条件付きで成功し、更新後 ETag が進むことを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PATCH http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"description":"PATCH エンドポイントで価格と概要を更新","shortDescription":"PATCH 更新テスト","salePrice":80500,"featured":true}'
  ```

- 実行結果

  ```json
  {"id":"0199ac20-240f-db67-31c2-974cc13f3431","salePrice":80500.00,"featured":true,"etag":"\"1:272800002:1543494330\""}
  HTTP 200
  ```

### 3.6 バリアント操作

- 検証目的: バリアントの追加・更新・削除がそれぞれ適切な HTTP ステータスで応答し、ETag が更新されるかを検証する。
- POST /api/v1/products/{productId}/variants

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/variants \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"variantType":"SIZE","variantValue":"185","sku":"INV-REPORT-EDGE-185","additionalPrice":3500,"defaultVariant":false,"stockQuantity":12}'
  ```

  ```json
  {"variants":[{"sku":"INV-REPORT-EDGE-175"},{"sku":"INV-REPORT-EDGE-185"}],"etag":"\"2:272800002:1543494330\""}
  HTTP 201
  ```

- PUT /api/v1/products/{productId}/variants/{variantId}

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PUT http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/variants/$REPORT_VARIANT_NEW_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"variantType":"SIZE","variantValue":"185","sku":"INV-REPORT-EDGE-185","additionalPrice":3200,"defaultVariant":false,"stockQuantity":10}'
  ```

  ```json
  {"variants":[{"sku":"INV-REPORT-EDGE-175"},{"sku":"INV-REPORT-EDGE-185"}],"etag":"\"3:272800002:1543494330\""}
  HTTP 200
  ```

- DELETE /api/v1/products/{productId}/variants/{variantId}

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X DELETE http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/variants/$REPORT_VARIANT_NEW_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG"
  ```

  ```json
  {"variants":[{"sku":"INV-REPORT-EDGE-175"}],"etag":"\"4:272800002:1543494330\""}
  HTTP 200
  ```

### 3.7 画像操作

- 検証目的: 画像リソースの CRUD が正しく機能し、並列更新制御が壊れないかを確認する。
- POST /api/v1/products/{productId}/images

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X POST http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/images \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"imageUrl":"https://cdn.skishop.local/images/products/report-edge-detail.jpg","altText":"Report Edge ディテール","imageType":"GALLERY","sortOrder":2,"primary":false,"etag":"img-report-edge-detail-v1"}'
  ```

  ```json
  {"images":[{"imageType":"MAIN"},{"imageType":"GALLERY"}],"etag":"\"5:272800002:1543494330\""}
  HTTP 201
  ```

- PUT /api/v1/products/{productId}/images/{imageId}

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PUT http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/images/$REPORT_IMAGE_NEW_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"imageUrl":"https://cdn.skishop.local/images/products/report-edge-detail.jpg","altText":"Report Edge ディテール（更新後）","imageType":"GALLERY","sortOrder":3,"primary":false,"etag":"img-report-edge-detail-v2"}'
  ```

  ```json
  {"images":[{"imageType":"MAIN"},{"imageType":"GALLERY"}],"etag":"\"6:272800002:1543494330\""}
  HTTP 200
  ```

- DELETE /api/v1/products/{productId}/images/{imageId}

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X DELETE http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/images/$REPORT_IMAGE_NEW_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG"
  ```

  ```json
  {"images":[{"imageType":"MAIN"}],"etag":"\"7:272800002:1543494330\""}
  HTTP 200
  ```

### 3.8 PUT /api/v1/products/{productId}/tags

- 検証目的: タグ置換処理の成功可否と例外ハンドリングを確認し、楽観ロック違反が再現するかを検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PUT http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/tags \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"tags":["all-mountain","edge","report","limited"]}'
  ```

- 実行結果

  ```json
  {"type":"https://docs.skishop.dev/errors/common/internal","status":500,"title":"Internal server error","properties":{"traceId":"4546aa2b5c2940dc7490aadd318b6aa0"}}
  HTTP 500
  ```

- ログ抜粋

  ```text
  ObjectOptimisticLockingFailureException: Row was updated or deleted ... ProductTagEntity (traceId=4546aa2b5c2940dc7490aadd318b6aa0)
  ```

### 3.9 PUT /api/v1/products/{productId}/specs

- 検証目的: 追加スペックの置換時挙動を確認し、併発制御の課題を把握する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X PUT http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID/specs \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Content-Type: application/json" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG" \
    -d '{"specs":{"core":"Poplar","camber":"Traditional","country":"Austria","base":"Sintered"}}'
  ```

- 実行結果

  ```json
  {"type":"https://docs.skishop.dev/errors/common/internal","status":500,"title":"Internal server error","properties":{"traceId":"af43b3a83af7ca8fff7825f06f33b303"}}
  HTTP 500
  ```

- ログ抜粋

  ```text
  ObjectOptimisticLockingFailureException: Row was updated or deleted ... ProductAdditionalSpecEntity (traceId=af43b3a83af7ca8fff7825f06f33b303)
  ```

### 3.10 DELETE /api/v1/products/{productId}

- 検証目的: 商品削除 API が論理削除として動作し、状態遷移と取得結果が整合するかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -X DELETE http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    -H "Idempotency-Key: $(uuidgen)" \
    -H "If-Match: $REPORT_PRODUCT_ETAG"
  ```

- 実行結果

  ```text
  HTTP 204
  ```

- 削除後検証

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -H "Authorization: Bearer $ACCESS_TOKEN" \
    http://localhost:8082/api/v1/products/$REPORT_PRODUCT_ID
  ```

  ```json
  {"id":"0199ac20-240f-db67-31c2-974cc13f3431","publishStatus":"DISCONTINUED","active":false,"discontinued":true,...}
  HTTP 200
  ```

  → DELETE は論理削除 (ステータス DISCONTINUED) に留まり、取得 API からは閲覧可能なまま。

### 3.11 GET /api/v1/products (製品名フィルタ)

- 検証目的: `query` パラメータによるブランド／製品名の部分一致検索が複数ヒットを返すか検証する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -G \
    http://localhost:8082/api/v1/products \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    --data-urlencode "limit=5" \
    --data-urlencode "query=Rossignol"
  ```

- 実行結果

  ```json
  {
    "items": [
      {
        "id": "00000009-0000-0000-0000-000000000009",
        "sku": "ROX-HERO-JR",
        "name": "Rossignol Hero Athlete JR",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": false,
        "basePrice": 54000.00,
        "updatedAt": 1759511443.582306000
      },
      {
        "id": "00000001-0000-0000-0000-000000000001",
        "sku": "ROX-EXP86-BAS",
        "name": "Rossignol Experience 86 Basalt",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": true,
        "basePrice": 82800.00,
        "updatedAt": 1759511443.582306000
      }
    ],
    "hasNext": false
  }
  HTTP 200
  ```

  - 部分一致 (Rossignol) で複数 SKU がヒットし、`query` パラメータで製品名フィルタが機能することを確認。

### 3.12 GET /api/v1/products (価格レンジフィルタ)

- 検証目的: `priceMin` と `priceMax` による価格帯フィルタと `sort=PRICE` の組み合わせでレンジ抽出が期待どおり動くかを確認する。
- 実行コマンド

  ```bash
  curl -s -w "\nHTTP %{http_code}\n" -G \
    http://localhost:8082/api/v1/products \
    -H "Authorization: Bearer $ACCESS_TOKEN" \
    --data-urlencode "priceMin=80000" \
    --data-urlencode "priceMax=100000" \
    --data-urlencode "sort=PRICE" \
    --data-urlencode "direction=ASC" \
    --data-urlencode "limit=5"
  ```

- 実行結果

  ```json
  {
    "items": [
      {
        "id": "00000001-0000-0000-0000-000000000001",
        "sku": "ROX-EXP86-BAS",
        "name": "Rossignol Experience 86 Basalt",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": true,
        "basePrice": 82800.00,
        "updatedAt": 1759511443.582306000
      },
      {
        "id": "00000007-0000-0000-0000-000000000007",
        "sku": "K2-POACHER",
        "name": "K2 Poacher",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": false,
        "basePrice": 88000.00,
        "updatedAt": 1759511443.582306000
      },
      {
        "id": "0199ac20-240f-db67-31c2-974cc13f3431",
        "sku": "INV-REPORT-EDGE",
        "name": "Report Edge All-Mountain Ski",
        "publishStatus": "DISCONTINUED",
        "active": false,
        "featured": true,
        "basePrice": 88000.00,
        "salePrice": 80500.00,
        "updatedAt": 1759529733.267428000
      },
      {
        "id": "0199ac14-d17d-a5b0-4022-929caa461172",
        "sku": "INV-DEMO-ULTRA",
        "name": "Inventory Demo Ultra Boot",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": true,
        "basePrice": 97000.00,
        "salePrice": 92000.00,
        "updatedAt": 1759529212.901522000
      },
      {
        "id": "00000002-0000-0000-0000-000000000002",
        "sku": "SAL-SFB-2024",
        "name": "Salomon S/Force Bold",
        "publishStatus": "PUBLISHED",
        "active": true,
        "featured": true,
        "basePrice": 98000.00,
        "updatedAt": 1759511443.582306000
      }
    ],
    "nextCursor": "OTgwMDAuMDB8MDAwMDAwMDItMDAwMC0wMDAwLTAwMDAtMDAwMDAwMDAwMDAy",
    "hasNext": true
  }
  HTTP 200
  ```

  - `priceMin` / `priceMax` の両方を指定すると価格レンジ内の商品が抽出され、`sort=PRICE` により昇順で整列。
  - `sort=basePrice` など仕様外の値を渡すと Problem+JSON では 500 が返却されるが、アプリケーションログには `ResponseStatusException: 400 BAD_REQUEST "Unsupported sort field"` と記録されており、エラーレスポンスの整合性改善が必要。

## 4. 課題・改善事項

- ProductController の整合性問題
  - PUT /api/v1/products/{id} が `duplicate key value violates unique constraint "uq_product_variant"` を引き起こし 500 となる。バリアント置換時の既存レコード削除順序に不備がある可能性。
  - PUT /api/v1/products/{id}/tags および PUT /api/v1/products/{id}/specs が `ObjectOptimisticLockingFailureException` を頻発。タグ／追加スペックが `ProductAggregate` のバージョン更新に追従しておらず、楽観的ロック違反となる。
- GET /api/v1/products の検索条件
  - `sort=basePrice` のような未サポート値を渡すと Problem+JSON は 500 を返す一方でサーバーログは 400 BAD_REQUEST を記録しており、クライアント視点では原因特定が難しい。サポートされる値 (`NAME`/`PRICE`/`CREATED_AT`) をドキュメント化し、バリデーション結果を 400 のまま返却することが望ましい。
- DELETE /api/v1/products/{id} は 204 を返すが論理削除のみ。API 契約として期待値 (物理削除 vs 状態遷移) を明記し、必要ならレスポンスに新ステータスを返すなどクライアント通知を強化する。
- 500 発生時の Problem+JSON は `traceId` が含まれログ追跡は可能だが、業務影響を迅速に判断できる追加フィールド (例: `retryable`, `errorCode`) があると現場対応が容易。

## 5. まとめ

- Inventory API 一式は正常に応答し、在庫・予約・バンドル系シナリオを網羅済み。
- Product API は製品名検索 (`query`) と価格レンジ検索 (`priceMin`/`priceMax`) を含む検索パターン、作成、部分更新、バリアント／画像 CRUD、論理削除は正常動作を確認。全置換 (PUT) とタグ／追加スペック置換は依然 500 を返すため、当面は PATCH を用いる運用とし、未サポート sort 値で 400 を 500 にマスクする挙動と併せて修正内容と残リスクを開発チームに共有する必要がある。
