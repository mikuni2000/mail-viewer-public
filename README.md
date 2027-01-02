# Mail Viewer (IMAP Web Mail Client)

Vite + React（TypeScript）と Spring Boot（Kotlin）で構築された、セキュリティ重視の IMAP Web メールビューアです。

個人で開発し、個人で利用しているアプリです。メールの閲覧と整理を中心とし、送信機能は最小限にしています。インフラも費用の安さと構成の単純さを優先しており、その割り切りは[前提と割り切り](./docs/INFRASTRUCTURE.md#前提と割り切り)にまとめています。

届いたメールはすべて受信箱に入れ、自動では振り分けません。目を通してから、自分の操作で簡単に振り分けられることを重視しています。

---

## 🌟 主な特徴

- 🔒 **なりすましの警告**: 受信サーバーの認証結果（SPF / DKIM / DMARC / BIMI）を確認し、合格していないメールに警告を表示します。
- 🛡️ **フィッシング・追跡対策**: HTML メールを無害化し、迷惑メールや認証に合格していないメールの外部画像を遮断します。リンクは移動先を確認してから開き、取得されたばかりのドメインには警告を表示します。
- 👆 **1 件ずつの処理**: スマートフォン版では、メールを読みながら、削除・振り分け・スキップを 1 操作で選んで次々と片付けられます。
- 🗂️ **設定が楽な振り分け**: 実際に届いたメールの差出人（ドメインやアドレス）から選んで、振り分け先を決めるだけです。未設定のメールはアーカイブへ移動し、フラグ付きのメールは残すこともできます。設定は XML で書き出し・読み込みができます。
- 🗑️ **誤操作でメールを失わない**: 削除してもごみ箱へ移るだけで、完全に消す操作はありません。
- ⚡ **大量のメールも速く安全に**: 一覧は取得できた分から順に表示し、次のページを先読みします。一括操作は小分けに進め、途中で中止できます。
- 🔑 **複数アカウント**: 複数のメールアカウントを切り替えて使えます。Gmail（OAuth）や、OIDC でのアプリログインにも対応しています。
- ✉️ **最小限の送信機能**: テキスト形式での作成・返信・転送、添付ファイル、下書き保存に対応しています。
- 🤖 **AI メール診断（オプション）**: 選んだメールだけを Gemini / Vertex AI へ送り、フィッシングの危険度と配信品質を評価します。
- 📱 **PC・スマートフォン対応**: それぞれ専用の画面があり、ダークモードにも対応しています。

### 対応するメールサーバー

- **IMAP**: `MOVE`（RFC 6851）に対応していること。
- **特殊フォルダー**: ごみ箱・送信済み・下書き・迷惑メールは、サーバーが `SPECIAL-USE`（RFC 6154）で示したものだけを認識します。名前からの推測は誤削除につながるため、アーカイブ以外では行いません。
- **SMTP**: SMTPS（ポート 465）に対応していること。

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

## 🚢 本番への反映

`main` に取り込んでも、自動ではデプロイされません。[`terraform/gcp/`](./terraform/gcp/main.tf) で構築した環境へは、手元の PC から次を実行してデプロイします。対象は `gcloud` で選択中のプロジェクトです。検査がすべて通ると、確認の質問なしで反映されます。

```bash
./deploy-gcp.sh           # 検査してデプロイ
./deploy-gcp.sh --check   # 検査だけ（本番には反映しない）
```

手元の PC を使えないときの方法や構成の詳細は、[インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)](./docs/INFRASTRUCTURE.md) を参照してください。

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
| `CACHE_TYPE` | キャッシュ・永続化ストア種別（`in-memory` / `redis`。Vault・振り分け設定・ログイン履歴・OIDC 失効管理・新着判定状態の永続化や複数台共有には `redis` を指定） |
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

本プロジェクトは [MIT License](./LICENSE) で公開しています。

脆弱性の報告方法は [セキュリティポリシー](./SECURITY.md) を参照してください。
