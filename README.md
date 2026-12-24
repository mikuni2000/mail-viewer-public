# Mail Viewer (IMAP Web Mail Client)

Vite + React 18（TypeScript / TanStack Query / OpenAPI 型生成）と Spring Boot（Kotlin 2.5.0 / JVM 25 Virtual Threads / Spring Security）で構築された、セキュリティ重視のモダンな IMAP Web メールビューアです。

---

## 🌟 主な特徴

- 🔒 **高度な送信ドメイン認証の検証と可視化**:
  - 受信サーバーの検証ヘッダー（`Authentication-Results`）を解析し、SPF / DKIM / DMARC / BIMI の認証結果を一覧および詳細画面で直感的にバッジ表示。
  - DMARC 導入前の過去メールに対する誤警告防止ルール（境界日付による柔軟な判定）。
- 🛡️ **堅牢なセキュリティ＆フィッシング対策**:
  - Spring Security（`SecurityFilterChain`）による `/api/**` の Deny-by-Default 認可、セキュリティヘッダー・CORS・Origin 検証の一元化、`NimbusJwtDecoder` による OIDC JWT 検証。
  - `jsoup` による HTML メールの厳格なサニタイズ（XSS・トラッキング防止）。
  - メール本文中の外部リンクに対する確認ダイアログ ＆ RDAP / WHOIS 照会による新規取得ドメイン（30日以内）フィッシング警告。
- ⚡ **高速・軽量なアーキテクチャ**:
  - **Java 25 仮想スレッド (Virtual Threads / JEP 491)** による高並行・低オーバーヘッドな IMAP 通信。
  - 完全ステートレスなオンデマンド IMAP 接続（リクエスト毎に接続・即時クローズ）＆同一接続での次ページ先回りキャッシュ（Prefetch）。
  - インメモリ / Redis ハイブリッドキャッシュ（ヘッダー構造化メタデータ・ソートインデックス・ドメイン登録日照会）。
  - **OpenAPI 3.1 スキーマ駆動開発**: `springdoc-openapi` から `frontend/openapi.json` を自動生成し、`openapi-typescript` + `openapi-fetch` + TanStack Query で型安全なフロントエンド通信を実現。
- ✉️ **メール送信・返信・下書き保存 (SMTPS 465 SSL)**:
  - 新規作成、返信、全員に返信、転送、および添付ファイル付きメールの送信に対応。
  - IMAP `Drafts` フォルダーへの下書き保存・再編集、送信後の `Sent` フォルダーへの自動保存（`APPEND`）をサポート。
- ⚡ **振り分け設定・XML インポート/エクスポート**:
  - 差出人・宛先またはCc・題名の AND 条件（大文字/小文字区別を個別指定可能）を最大 50 件登録し、上から順に振り分け（未一致時はアーカイブへ退避、未作成フォルダーは振り分け時に自動作成）。
  - 他サービスの `<wmsieve>` 形式 XML（`UTF-8` / `EUC-JP` 等）のインポートおよびエクスポートに対応。
- 📱 **レスポンシブ ＆ マルチデバイス対応**:
  - **PC 向け**: 3モード切替対応レイアウト（左右ペイン・上下ペイン・1画面切替）。
  - **スマートフォン専用**: 階層ナビゲーションに最適化した 1 ペイン UI（`/mobile/`）。プルダウンリフレッシュや慣性スクロールに対応。
  - ダークモード / ライトモード、フォントサイズ変更対応。
- 🌐 **プロバイダ非依存・マルチアカウント対応**:
  - 任意の IMAP サーバー（RFC 6851 `MOVE` 対応サーバー）および複数サーバー・複数アカウントの同時ログイン・ワンクリック切り替えに対応。
  - 特殊フォルダー（送信済み・下書き・ごみ箱・迷惑メール）は **RFC 6154 SPECIAL-USE 属性** により安全かつ厳格に自動識別（アーカイブフォルダーのみ名前パターン指定可）。

> [!NOTE]
> **開発・運用補助（デバッグ用途寄り）の機能について**: UI 上に含まれる「通信ログ」「IMAPメールについて（`/api/debug/info`、要ログイン認証）」「EMLアップロード（`/api/folders/append-eml`）」は、動作確認・障害切り分け・環境診断を主目的とした補助機能です。詳細は [UI・画面仕様書 4.14](./docs/UI_SPECIFICATION.md#414-開発運用補助デバッグ用途寄りの機能) を参照してください。

---

## 🏗️ システムアーキテクチャ

Vite MPA ビルドで生成した静的アセット（`/` と `/mobile/`）を Spring Boot（ポート `8080`）が直接ホスト・配信する**単一コンテナ・単一プロセス構成**です。

```mermaid
flowchart TD
    Client["Browser / Mobile Client"]

    subgraph App["Spring Boot Application (Port 8080)"]
        direction TB
        Web["Embedded WebServer (Vite MPA Static Assets)"]
        Sec["Spring Security (Deny-by-Default / Headers / CORS / Origin)"]
        Ctrl["Feature REST Controllers (/api/*)"]
        Svc["Mail & Auth Services (Stateless / Java 25 Virtual Threads)"]
        Sec --> Ctrl --> Svc
    end

    subgraph External["External Services"]
        direction LR
        IMAP["IMAP Server (IMAPS 993)"]
        SMTP["SMTP Server (SMTPS 465)"]
        Redis["Redis (Session / Cache)"]
        OIDC["OIDC IdP (Google / Keycloak)"]
    end

    Client -->|"HTTP (MPA)"| Web
    Client -->|"HTTP (REST API / SSE)"| Sec
    Client -->|"OIDC Login Redirect"| OIDC
    Svc -->|"IMAPS 993"| IMAP
    Svc -->|"SMTPS 465"| SMTP
    Svc -->|"Session / Cache"| Redis
    Svc -->|"Token Exchange / JWKS"| OIDC
```

---

## 🚀 クイックスタート

### 動作要件
- **Java**: OpenJDK 25 LTS
- **Gradle**: 9.9.4
- **Node.js**: v22 以上（フロントエンドを再ビルド・テストする場合）

### ローカルでの起動方法

```bash
# 1. リポジトリのクローン
git clone https://github.com/mikuni2000/mail-viewer-public.git
cd mail-viewer-public

# 2. ローカル設定ファイルの作成（必要に応じて .env.local を編集）
cp .env.local.example .env.local

# 3. ビルド＆起動（標準手順: Redis + アプリ）
./run.sh --build
# ※ インメモリモードや Keycloak OIDC 連携を有効にする場合:
# ./run.sh in-memory --build
# ./run.sh --keycloak --build

# （または Gradle から直接起動する場合）
# IMAP_HOST=imap.example.com gradle bootRun
```

### テスト・OpenAPI 型生成

```bash
# バックエンド単体・結合テスト
gradle test

# OpenAPI 仕様書 (frontend/openapi.json) の再生成
gradle generateOpenApiSpec

# フロントエンド型生成・Lint・ユニットテスト・ビルド
cd frontend
npm run generate:api
npm run lint
npm test
npm run build

# Playwright E2E スモークテスト（起動中のサーバーに対して実行）
PLAYWRIGHT_BASE_URL=http://127.0.0.1:8080 npm run test:e2e
```

起動後、ブラウザで以下にアクセスします：
- **PC 版**: [http://localhost:8080/](http://localhost:8080/)
- **スマホ版**: [http://localhost:8080/mobile/](http://localhost:8080/mobile/)

ログイン画面で、ご利用のメールアドレス（ユーザー名）とパスワード（またはアプリパスワード）を入力してログインします。

### Docker での起動方法

マルチステージビルドに対応しており、Docker だけでフロントエンドとバックエンドのビルド・実行が完結します。

```bash
# Docker イメージのビルド
docker build -t mail-viewer .

# コンテナの実行
docker run -d -p 8080:8080 \
  -e IMAP_HOST=imap.example.com \
  -e IMAP_PORT=993 \
  -e IMAP_SSL_ENABLE=true \
  --name mail-viewer-app mail-viewer
```

---

## ⚙️ 主な設定項目（環境変数）

すべての設定は `application.properties` に定義されており、環境変数で上書き注入が可能です。

| 環境変数名 | 既定値 | 説明 |
| :--- | :--- | :--- |
| `SERVER_PORT` | `8080` | Web サーバー待受ポート |
| `SESSION_TIMEOUT` | `6h` | Web ログインセッションのアイドル有効期間（既定: 6時間） |
| `APP_SESSION_MAX_LIFETIME` | `24h` | Web ログインセッションの絶対有効期限（既定: 最長24時間） |
| `SESSION_COOKIE_MAX_AGE` | `24h` | セッション Cookie の最大保持期間（既定: 24時間） |
| `SESSION_COOKIE_HTTP_ONLY` | `true` | セッション Cookie の `HttpOnly` 属性 |
| `SESSION_COOKIE_SAME_SITE` | `lax` | セッション Cookie の `SameSite` 属性 |
| `SESSION_COOKIE_SECURE` | `false` | セッション Cookie の `Secure` 属性（HTTPS 本番環境では `true` 推奨） |
| `SESSION_STORE_TYPE` | `none` | セッションストア種別（`none`: インメモリ / `redis`: Redis セッション共有） |
| `APP_SESSION_ENCRYPTION_KEY` | （空） | セッション内パスワード暗号化用 Base64 AES-256 鍵（未指定時は起動時自動生成） |
| `LOGIN_MAX_FAILURES_PER_ACCOUNT` | `5` | ログイン失敗レート制限（アカウント単位の上限回数） |
| `LOGIN_MAX_FAILURES_PER_IP` | `20` | ログイン失敗レート制限（IP アドレス単位の上限回数） |
| `LOGIN_FAILURE_WINDOW` | `15m` | ログイン失敗レート制限の集計ウィンドウ |
| `ORIGIN_CHECK_ENABLED` | `true` | 状態変更リクエストに対する Origin/Referer 検証の有効化 |
| `IMAP_HOST` | `imap.example.com` | IMAP サーバーのホスト名 |
| `IMAP_PORT` | `993` | IMAP 接続ポート |
| `IMAP_SSL_ENABLE` | `true` | SSL/TLS 暗号化通信の有効化 |
| `IMAP_STARTTLS_ENABLE` | `false` | STARTTLS 暗号化の有効化 |
| `IMAP_AUTHSERV_ID` | （空: 自動判定） | 受信側サーバー検証ドメイン（Authentication-Results の authserv-id 照合用） |
| `IMAP_DMARC_SUPPORT_DATE` | （空: 全期間検証） | DMARC 過去メール警告境界日付（`YYYY/MM/DD`。空文字で全期間検証） |
| `IMAP_SORT_WINDOW_SIZE` | `5000` | 通常一覧のハイブリッド・ウィンドウソート対象件数 |
| `IMAP_SEARCH_SORT_WINDOW_SIZE` | `5000` | 検索結果に対するソート対象の上限件数 |
| `IMAP_MAX_CONNECTIONS_PER_USER` | `8` | 1ユーザーあたりの最大同時 IMAP 接続数 |
| `IMAP_MAX_CONNECTIONS_PER_SERVER` | `100` | 1サーバーあたりの最大同時 IMAP 接続数 |
| `IMAP_FOLDER_ARCHIVE_PATTERNS` | `Archive,アーカイブ` | アーカイブフォルダとみなす名前パターン（カンマ区切り。他特殊フォルダは RFC 6154 属性で厳格判定） |
| `IMAP_DEBUG_LOG_HEADER` | `false` | デバッグ用: ヘッダー取得時の詳細ログ出力 |
| `IMAP_DEBUG_LOG_BODY` | `false` | デバッグ用: 本文取得時の詳細ログ出力 |
| `SMTP_HOST` | （空） | SMTPS 送信サーバーのホスト名（例: `smtp.example.com`。未指定時は送信不可） |
| `SMTP_PORT` | `465` | SMTPS 送信ポート（SSL/TLS 465 のみサポート、認証は IMAP と同一資格情報） |
| `CACHE_TYPE` | `in-memory` | キャッシュストア種別（`in-memory` または `redis`） |
| `CACHE_HEADER_TTL` | `14d` | メールヘッダーキャッシュ有効期間（スライディングTTL、既定: 2週間） |
| `CACHE_DOMAIN_TTL` | `6h` | ドメイン情報（RDAP/WHOIS）キャッシュ有効期間（スライディングTTL、既定: 6時間） |
| `REDIS_HOST` | `localhost` | Redis ホスト名（`cache.type=redis` / `spring.session.store-type=redis` 時に利用） |
| `REDIS_PORT` | `6379` | Redis ポート番号 |

---

## 📚 ドキュメント

システムの詳細設計や仕様については、[`docs/`](./docs/README.md) ディレクトリ内のドキュメントをご覧ください。

- [全体アーキテクチャ設計 (ARCHITECTURE.md)](./docs/ARCHITECTURE.md)
- [REST API 仕様書 (API_SPECIFICATION.md)](./docs/API_SPECIFICATION.md)
- [セキュリティ・認証設計 (SECURITY_DESIGN.md)](./docs/SECURITY_DESIGN.md)
- [UI・画面仕様書 (UI_SPECIFICATION.md)](./docs/UI_SPECIFICATION.md)
- [ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)](./docs/DIRECTORY_STRUCTURE.md)
- [インフラ・デプロイ構成仕様 (INFRASTRUCTURE.md)](./docs/INFRASTRUCTURE.md)
- [OIDC Full BFF + IMAP 認証フロー (OIDC_BFF_AUTH_FLOW.md)](./docs/OIDC_BFF_AUTH_FLOW.md)
- [AI メール診断機能 設計・仕様書 (AI_ANALYSIS_DESIGN.md)](./docs/AI_ANALYSIS_DESIGN.md)

---

## 📄 ライセンス

本プロジェクトは個人・商用利用を問わず、学習・改善のための参照用として公開されています。

---

## 🧭 評価・設計上のトレードオフ

本プロジェクトは個人利用・メール閲覧中心の用途に特化して設計しています。メールクライアントおよびシステム構成それぞれの観点における強みと割り切り（課題）は以下のとおりです。

### メールクライアントとしての評価

**強み**
- **多層的なフィッシング・なりすまし対策**: SPF / DKIM / DMARC / BIMI の可視化（過去メールの誤警告抑止ルール含む）、`jsoup` と iframe 隔離による厳格な HTML サニタイズ、外部リンク確認時の RDAP / WHOIS 新規ドメイン警告、Gemini / Vertex AI による AI メール診断（送信前プロンプトプレビュー対応）。
- **軽量・ステートレスなマルチアカウント運用**: Java 25 仮想スレッドによるオンデマンド IMAP 接続、先読みキャッシュ・同時接続数制御、OIDC Full BFF 連携による複数サーバー／複数アカウントのワンクリック切替。
- **閲覧・仕分け向けのマルチデバイス UI**: PC 向け 3 レイアウト切替、スマホ専用 1 ペイン UI（`/mobile/`）、他サービスからの `<wmsieve>` 形式 XML インポート／エクスポート対応。

**割り切り・課題**
- **メール作成・送信機能は最小限**: プレーンテキスト作成のみで、HTML リッチ編集・インライン画像貼り付け・署名・送信取り消し・予約送信・アドレス帳（宛先補完）は未実装。
- **閲覧・検索の制約**: スレッド（会話）表示はなく時系列一覧のみ。検索は選択中フォルダー単体への IMAP `SEARCH` ベースで、全フォルダー横断検索や詳細条件（添付有無・サイズ・To/Cc 指定等）は未対応。
- **接続要件の厳格さ**: 送信は SMTPS（465 SSL）固定で STARTTLS（587）非対応。接続先サーバーも管理者側の事前定義前提で、ユーザーが UI から任意サーバーを追加する汎用クライアント用途は想定外。
- **リアルタイム性・オフライン非対応**: ステートレス設計のため IMAP IDLE（プッシュ受信）や Web Push 通知には非対応（定期ポーリング方式）。PWA の Service Worker は静的シェルのみキャッシュするため、オフライン閲覧は不可。
- **その他**: 振り分けはクライアント操作起点（サーバー側自動実行なし、永続化には Redis が実質必須）。PGP / S/MIME の復号・検証やカレンダー招待（`.ics`）は未対応。

### システム構成としての評価

**強み**
- **単一プロセス・軽量 MPA 静的配信とスキーマ駆動開発**: **Vite 8 + React 18** の MPA 静的ビルド（`/` と `/mobile/`）を Spring Boot から直接配信し、常駐 Node.js サーバー不要で高速ビルド・低メモリ運用を実現。`springdoc-openapi` → `openapi-typescript` / `openapi-fetch` → **TanStack Query** の流れにより、バックエンド DTO からフロントエンド通信まで一気通貫で型安全を担保。
- **標準基盤に寄せたセキュリティ・サプライチェーン対策**: **Spring Security**（`SecurityFilterChain` による `/api/**` の Deny-by-Default 認可、セキュリティヘッダー・CORS・Origin 検証の一元化）と `NimbusJwtDecoder`（RS/ES/PS 署名検証・OIDC Discovery・Back-Channel Logout 対応）、RFC 10017 Full BFF、AES-256-GCM によるセッション資格情報・Vault 暗号化（鍵ローテーション対応）を装備。加えてコンテナイメージの `@sha256` 固定、GitHub Actions の 40 桁コミット SHA 固定、Gradle 依存関係検証（`verification-metadata.xml`）、CI での Trivy 脆弱性ゲート・CycloneDX SBOM 生成まで徹底。
- **超低コストなクラウド構成（GCP / AWS 両対応）**: RDB やマネージド Redis を置かず、アプリ＋Redis サイドカー（S3 / GCS へ `dump.rdb` を同期永続化）で待機費を最小化。GCP（Cloud Run 直接 IAP・0 台自動停止）と AWS（ECS Fargate + Cloudflared Quick Tunnel・自動停止）の Terraform 定義、および AppCDS＋ZGC による起動最適化を実装。
- **責務分離されたコードベースと自動テスト基盤**: バックエンドは機能別コントローラと `MailClient` サブインターフェース群に分割され約 8,100 行の単体・結合テストを整備。フロントエンドも **Vitest** ユニットテスト（10 ファイル）と **Playwright** E2E スモークテストを備え、CI で自動検証。

**割り切り・課題**
- **単一インスタンス前提のインフラ設計**: サイドカー Redis＋S3/GCS スナップショット同期やインメモリのレート制限／接続数リミッターは 1 台稼働が前提であり、水平スケールには外部マネージド Redis や分散レート制限への移行が必要。またキャッシュと永続データ（振り分けルール・Vault・ログイン履歴）が同一 RDB に同居しているため、異常終了時に直近数分間の更新が欠損するリスクがある。
- **中核部分の一定の複雑さ**: リファクタにより大幅にスリム化されたものの、`MailMessageController.kt`（約 460 行）や `useMailViewer.ts`（約 520 行）・`MailApp.tsx`（約 460 行）など、一覧・SSE ストリーミング・詳細・一括操作が交差する中核部分には引き続き一定の複雑さが残る。
- **フロントエンド E2E テストのカバレッジは最小限**: Vitest と Playwright の基盤・スモークテストは整備済みだが、実 IMAP / OIDC を含む複雑な業務フロー全体の自動結合検証までは対象外。
- **可観測性は最小限**: `/actuator/health` や `/api/debug/info`・テキストログ中心で、構造化ログ（JSON）・メトリクス収集（Micrometer / Prometheus）・分散トレース（OpenTelemetry）は未導入。
