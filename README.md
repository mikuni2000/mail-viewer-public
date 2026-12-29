# Mail Viewer (IMAP Web Mail Client)

Vite + React（TypeScript）と Spring Boot（Kotlin / Java 25 Virtual Threads）で構築された、セキュリティ重視の IMAP Web メールビューアです。

個人で開発し、個人で利用しているアプリです。メールの閲覧と整理を中心とし、送信機能は最小限にしています。インフラも費用の安さと構成の単純さを優先しており、その割り切りは[前提と割り切り](./docs/INFRASTRUCTURE.md#前提と割り切り)にまとめています。

届いたメールはすべて受信箱に入れ、自動では振り分けません。目を通してから、自分の操作で簡単に振り分けられることを重視しています。

---

## 🌟 主な特徴

- 🔒 **送信ドメイン認証の検証と可視化**:
  - 受信サーバーの検証ヘッダー（`Authentication-Results`）を解析し、SPF / DKIM / DMARC / BIMI の結果を一覧・詳細で表示。DMARC 導入前の過去メールに対する境界日付設定にも対応。
- 🛡️ **フィッシング・トラッキング対策**:
  - HTML メールの厳格なサニタイズ、未認証・迷惑メールでの外部画像遮断、本文内外部リンクの確認ダイアログおよび新規取得ドメイン（30 日以内）の警告表示。
- 🤖 **AI メール診断（オプション）**:
  - Gemini / Vertex AI によるフィッシング危険度・配信品質の評価と、メール単位の診断結果キャッシュに対応。
- ⚡ **高速な閲覧と安全な大量メール処理**:
  - 一覧・検索結果の逐次ストリーミング配信と次ページ先読み、チャンク分割による一括移動・削除・振り分け（進捗表示・途中中止・上限ガード付き）、IMAP コネクションプーリング、インメモリ／Redis キャッシュ切替に対応。
- 🗂️ **手動振り分けとルール管理**:
  - 差出人ドメイン・差出人・宛先またはCc・題名の AND 条件を最大 50 件登録して上から順に評価（未一致時はアーカイブへ退避、未作成フォルダーは振り分け時に自動作成）。
  - 保存前のドライランテスト・差出人候補抽出、および独自の XML 形式でのインポート／エクスポートに対応。
- ✉️ **最小限のメール送信・下書き保存**:
  - SMTPS（ポート 465）によるテキスト形式での新規作成・返信・全員に返信・転送（添付引き継ぎ）・添付ファイル送信、および下書き／送信済みフォルダーへの自動保存に対応。
- 🔑 **マルチアカウント・OIDC / OAuth 連携**:
  - 任意の RFC 6851 `MOVE` 対応 IMAP サーバーでの複数アカウント同時ログイン・切替に対応（特殊フォルダーはアーカイブ以外 RFC 6154 SPECIAL-USE 属性で厳格判定）。
  - Google（Gmail XOAUTH2）および OIDC Full BFF によるアプリログイン＋暗号化アカウント保管庫に対応。
- 📱 **PC・スマートフォン対応**:
  - PC 向け 3 モードレイアウト（左右・上下・1 画面）とスマートフォン専用 1 ペイン UI（`/mobile/`）、ダーク／ライトモードに対応。

---

## 🏗️ システム構成

Vite MPA ビルドで生成した静的アセット（`/` と `/mobile/`）を Spring Boot（ポート `8080`）が直接配信する単一コンテナ・単一プロセス構成です。構成図・技術選定理由・設計上の制約は [全体アーキテクチャ設計 (ARCHITECTURE.md)](./docs/ARCHITECTURE.md) を参照してください。

---

## 🚀 クイックスタート

### 動作要件
- **Docker**: 推奨（コンテナ実行のみならこれだけで完結。`run.sh` の Redis モードや `--keycloak` にも使用）
- **Java**: OpenJDK 25 LTS（Docker を使わずにローカルビルド・テストする場合。Gradle は同梱の `./gradlew` を使用）
- **Node.js**: 26（フロントエンドをローカルで再ビルド・テストする場合。CI・Docker と同じメジャー版）

### Docker での起動方法（推奨）

マルチステージビルドに対応しており、フロントエンド（TypeScript / Vite）とバックエンド（Kotlin / Gradle）のビルド・実行が Docker だけで完結します。

```bash
# 1. リポジトリのクローン
git clone https://github.com/mikuni2000/mail-viewer-public.git
cd mail-viewer-public

# 2. Docker イメージのビルド
docker build -t mail-viewer .
```

**3. 起動（A・B のどちらか一方を実行）**

A. 単体での実行（既定でインメモリ動作のため Redis 不要）:

```bash
docker run -d -p 8080:8080 \
  -e IMAP_HOST=imap.example.com \
  -e SMTP_HOST=smtp.example.com \
  --name mail-viewer-app mail-viewer
```

B. Redis と連携して実行する場合（セッション・キャッシュ・ルールを保持）:

```bash
# 暗号化キーは初回に 1 度だけ生成して保管し、コンテナ再作成時も同じ値を渡す
export APP_SESSION_ENCRYPTION_KEY="$(openssl rand -base64 32)"
docker network create mail-viewer-net
docker run -d --name mail-viewer-redis-docker --network mail-viewer-net \
  -v mail-viewer-redis-data:/data \
  redis:7-alpine
docker run -d -p 8080:8080 --network mail-viewer-net \
  -e IMAP_HOST=imap.example.com \
  -e SMTP_HOST=smtp.example.com \
  -e SESSION_STORE_TYPE=redis \
  -e CACHE_TYPE=redis \
  -e REDIS_HOST=mail-viewer-redis-docker \
  -e APP_SESSION_ENCRYPTION_KEY \
  --name mail-viewer-app mail-viewer
```

### ローカルでの起動方法（開発用）

リポジトリのクローン後、Java 25 と Node.js 26 がインストールされた環境では、`run.sh` または Gradle から直接起動できます。

```bash
# ビルド＆起動（最短手順: インメモリモード・Docker 不要）
IMAP_HOST=imap.example.com SMTP_HOST=smtp.example.com ./run.sh in-memory --build
# ※ 毎回指定したくない場合や AI・OIDC 設定を使う場合は .env.local.example を .env.local にコピーして記述
# ※ Redis 付き（run.sh の既定）や Keycloak OIDC 連携で起動する場合（要 Docker）:
# ./run.sh --build
# ./run.sh --keycloak --build

# （または Gradle から直接起動する場合。事前に frontend/ で npm ci && npm run build が必要）
# IMAP_HOST=imap.example.com SMTP_HOST=smtp.example.com ./gradlew bootRun
```

### 起動後のアクセス

起動後、ブラウザで以下にアクセスします：
- **PC 版**: [http://localhost:8080/](http://localhost:8080/)
- **スマホ版**: [http://localhost:8080/mobile/](http://localhost:8080/mobile/)

ログイン画面でメールアドレスとパスワードを入力してログインします（OAuth / OIDC を設定済みの場合は対応ボタンからもログインできます）。

### テスト・OpenAPI 型生成

```bash
# バックエンド単体・結合テスト
./gradlew test

# OpenAPI 仕様書 (frontend/openapi.json) の再生成
./gradlew generateOpenApiSpec

# フロントエンド型生成・Lint・ユニットテスト・ビルド
cd frontend
npm run generate:api
npm run lint
npm test
npm run build

# Playwright E2E テスト（ビルド済みの JAR を自動で起動して実行）
npx playwright install --only-shell chromium   # 初回のみ
(cd .. && ./gradlew bootJar)
npm run test:e2e
```

---

## ⚙️ 主な設定項目（環境変数）

すべての設定は [`application.properties`](./src/main/resources/application.properties) に定義されており、環境変数で上書きできます。ローカル開発でよく使う項目は [`.env.local.example`](./.env.local.example)、全項目と既定値は `application.properties` を参照してください。以下は起動・本番運用・主要機能に関わる代表項目です。

| 環境変数名 | 説明 |
| :--- | :--- |
| `IMAP_HOST` | IMAP 接続先ホスト（ポート・暗号化は `IMAP_PORT` / `IMAP_SSL_ENABLE` / `IMAP_STARTTLS_ENABLE`） |
| `SMTP_HOST` | SMTPS（465）送信ホスト（未指定時は `IMAP_HOST` にフォールバック） |
| `IMAP_DMARC_SUPPORT_DATE` | DMARC 過去メール警告の境界日付（`YYYY/MM/DD`。空文字で全期間検証） |
| `IMAP_FOLDER_ARCHIVE_PATTERNS` | アーカイブフォルダーとみなす名前パターン（他特殊フォルダーは RFC 6154 属性のみで判定） |
| `SESSION_STORE_TYPE` | セッションストア種別（`none` / `redis`。既定は `none`。再起動をまたぐログイン維持や複数台共有には `redis` を指定） |
| `CACHE_TYPE` | キャッシュ・永続化ストア種別（`in-memory` / `redis`。Vault・振り分けルール・ログイン履歴・OIDC 失効管理・新着判定状態の永続化や複数台共有には `redis` を指定） |
| `REDIS_HOST` / `REDIS_PORT` | Redis の接続先（認証・TLS は `REDIS_PASSWORD` / `REDIS_SSL_ENABLED`） |
| `APP_SESSION_ENCRYPTION_KEY` | セッション・暗号化 Vault 用の AES-256 鍵（本番や再起動をまたぐ運用では独自の固定値を指定） |
| `SESSION_COOKIE_SECURE` | セッション Cookie の `Secure` 属性（HTTPS 本番環境では `true` にする） |
| `CORS_ALLOWED_ORIGINS` | 許可オリジン。本番では正規のオリジンだけに絞る（[記法](./docs/API_SPECIFICATION.md)） |
| `FORWARD_HEADERS_STRATEGY` | リバースプロキシの `X-Forwarded-*` 解釈方式。`framework` は接続元 IP を偽装できるため指定しない |
| `AI_PROVIDER` | AI メール診断の切替（`none` / `gemini` / `vertex-ai`。API キーやプロジェクト ID は `AI_API_KEY` / `AI_VERTEX_PROJECT_ID` 等） |
| `OAUTH_GOOGLE_CLIENT_ID` / `..._SECRET` | Google（Gmail XOAUTH2）ログインの有効化 |
| `OAUTH_GOOGLE_APP_CLIENT_ID` / `..._SECRET`（または `OAUTH_KEYCLOAK_*`） | OIDC アプリログイン＋暗号化アカウント保管庫の有効化 |

---

## 📚 ドキュメント

設計・API・セキュリティ・UI・インフラなどの詳細ドキュメント一覧は [`docs/README.md`](./docs/README.md) を参照してください。

---

## 📄 ライセンス

本プロジェクトは個人・商用利用を問わず、学習・改善のための参照用として公開されています。
