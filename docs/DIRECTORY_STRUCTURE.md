# 5. リポジトリ・ディレクトリ構成仕様 (DIRECTORY_STRUCTURE.md)

本ドキュメントでは、本リポジトリの全ディレクトリ構造、各ファイル群の責務、およびモジュール間の連携関係を定義します。

---

## 5.1 全体ディレクトリツリー

```text
mail-viewer/
├── README.md                             # プロジェクト総合概要・クイックスタート・環境変数仕様
├── GEMINI.md                             # プロジェクト固有の開発・運用ルール
├── run.sh                                # ローカルビルド・起動スクリプト（redis|in-memory, --build, --keycloak）
├── .env.local.example                    # ローカル用環境変数テンプレート（.env.local は Git 管理外）
├── build.gradle.kts                      # Gradle プロジェクト設定（Kotlin 2.5.0, Java 25, Spring Boot 3.5.16, Spring Security, springdoc-openapi, Actuator, Redis, Spring Session）
├── settings.gradle.kts                   # Gradle プロジェクト名設定
├── gradlew / gradlew.bat                 # Gradle Wrapper (Gradle 9.9.4)
├── Dockerfile                            # マルチステージビルド Dockerfile（Frontend/Backend/JRE 25, TZ=Asia/Tokyo）
├── .dockerignore                         # Docker ビルド除外設定
├── .gitignore                            # Git 除外設定（target/, node_modules/, ログ等）
│
├── redis/ / terraform/ / .github/        # インフラ・CI/CD 関連定義（詳細は INFRASTRUCTURE.md 参照）
│
├── docs/                                 # システム設計書・仕様書（関心事別に分割管理）
│   ├── README.md                         # ドキュメント総合インデックス ＆ 起動ガイド
│   ├── ARCHITECTURE.md                   # 全体アーキテクチャ設計（構成図・技術選定・ハイブリッドキャッシュ・送信設計）
│   ├── API_SPECIFICATION.md              # REST API 仕様書（入出力JSON・エラーコード・Actuator・CORS）
│   ├── SECURITY_DESIGN.md                # セキュリティ設計（DMARC/SPF/DKIM解析・XSS対策・セッション保護）
│   ├── UI_SPECIFICATION.md               # UI・画面仕様書（PC 3モード ⇔ スマホ 1ペイン比較）
│   ├── DIRECTORY_STRUCTURE.md            # ディレクトリ構成仕様（本ドキュメント）
│   ├── INFRASTRUCTURE.md                 # インフラ・デプロイ構成仕様（GCP Cloud Run / AWS ECS / Redis / GitHub Actions）
│   └── test-samples/                     # 検証用サンプル EML ファイル群（9件）
│
├── src/                                  # バックエンド（Kotlin / Spring Boot）
│   ├── main/
│   │   ├── kotlin/com/example/mailapp/
│   │   │   ├── MailApplication.kt        # Spring Boot メイン起動クラス
│   │   │   │
│   │   │   ├── client/                   # プロトコル非依存クライアント抽象層（細粒度インターフェース群）
│   │   │   │   ├── MailClient.kt         # 細粒度クライアント群を束ねる統合インターフェース
│   │   │   │   ├── MailConnectionClient.kt # 接続検証・クォータ取得インターフェース
│   │   │   │   ├── MailFolderClient.kt   # フォルダー一覧・通数・CRUD・EML取り込みインターフェース
│   │   │   │   ├── MailMessageQueryClient.kt # メール一覧・検索・SSEストリーミング・UID取得インターフェース
│   │   │   │   ├── MailMessageDetailClient.kt # 詳細・添付・生EML取得インターフェース
│   │   │   │   ├── MailMessageCommandClient.kt # フラグ・既読・削除・移動・振り分けインターフェース
│   │   │   │   ├── MailCredentials.kt / MailPageQuery.kt # 認証情報・検索クエリ値オブジェクト
│   │   │   │   ├── MailFolder.kt         # プロトコル非依存フォルダーモデルインターフェース
│   │   │   │   ├── MailClientException.kt # メール操作共通基底例外（実行時例外）
│   │   │   │   ├── MailBusyException.kt  # IMAP 同時接続枠枯渇時のビジー例外（503 応答）
│   │   │   │   └── MailAuthenticationException.kt # 認証失敗専用例外
│   │   │   │
│   │   │   ├── config/                   # 設定・構成コンポーネント
│   │   │   │   ├── AiProperties.kt / OAuthProperties.kt # AI診断・OAuth2/OIDC 設定プロパティ
│   │   │   │   ├── ImapProperties.kt     # application.properties (imap.*) バインド設定（SMTP/サーバープロファイル含む）
│   │   │   │   ├── OpenApiConfig.kt      # springdoc-openapi 3.1 スキーマ定義・共通エラーレスポンス設定
│   │   │   │   ├── RedisConfig.kt        # cache.type=redis 用 RedisTemplate 設定 (JSON シリアライザ)
│   │   │   │   ├── RedisSessionConfig.kt # spring.session.store-type=redis 用セッション設定 (JSON シリアライザ)
│   │   │   │   ├── SecurityConfig.kt     # Spring Security SecurityFilterChain（Deny-by-Default / ヘッダー / CORS / Origin 検証統合）
│   │   │   │   └── WebConfig.kt          # SPA/MPA 用内部フォワード (/mobile 等) & @CurrentMailAccount リゾルバー登録
│   │   │   │
│   │   │   ├── controller/               # 機能別 REST API コントローラー層 & 共通例外ハンドリング
│   │   │   │   ├── AuthController.kt     # /api/status, /api/login, /api/logout, /api/accounts/*
│   │   │   │   ├── FolderController.kt   # /api/folders, /api/folders/counts, /api/folders/rename, /api/folders/append-eml, /api/quota
│   │   │   │   ├── MailMessageController.kt # /api/messages, /api/messages/stream, /api/messages/{uid}, /api/messages/batch-*
│   │   │   │   ├── MailSendController.kt # /api/messages/send, /api/messages/drafts（JSON / Multipart 両対応）
│   │   │   │   ├── DomainInfoController.kt # /api/domain-info（RDAP / WHOIS ドメイン登録情報照会）
│   │   │   │   ├── DebugController.kt    # /api/debug/info（認証必須の非機密サーバー設定・Redis診断情報）
│   │   │   │   ├── SortRuleController.kt # /api/sort-rules（振り分けルール取得・保存・テスト・XMLインポート/エクスポート）
│   │   │   │   ├── AiAnalysisController.kt # /api/messages/{uid}/ai-analysis（AI診断・プロンプトプレビュー）
│   │   │   │   ├── LoginHistoryController.kt # /api/login-history（ログイン中アカウントのログイン履歴取得）
│   │   │   │   ├── OAuthController.kt    # /api/oauth2/authorize, /callback, /backchannel-logout
│   │   │   │   ├── ControllerValidation.kt / ApiExceptions.kt # 入力バリデーション共通処理・API例外定義
│   │   │   │   └── GlobalExceptionHandler.kt # @RestControllerAdvice によるドメイン例外・バリデーション例外の一元変換
│   │   │   │
│   │   │   ├── security/                 # Spring Security 認証・セッション暗号化・アカウント解決層
│   │   │   │   ├── SessionAuthenticationFilter.kt # HttpSession + X-Account-Id から SecurityContext へ認証情報を設定
│   │   │   │   ├── MailViewerPrincipal.kt # 認証済みプリンシパル（メールアカウント / OIDC アプリユーザー）
│   │   │   │   ├── CurrentMailAccount.kt / CurrentMailAccountArgumentResolver.kt # @CurrentMailAccount 引数リゾルバー
│   │   │   │   ├── PathBasedCacheControlHeaderWriter.kt # パス別 Cache-Control ヘッダー付与（/api/** は no-store）
│   │   │   │   ├── SameOriginRequestFilter.kt # 状態変更APIの Origin 検証（CSRF 多層防御）
│   │   │   │   ├── SessionPasswordCrypto.kt # HttpSession / Redis 保存用 AES-256-GCM パスワード暗号化・復号化
│   │   │   │   ├── LoginRateLimiter.kt   # ログイン失敗の連続をIP/アカウント単位で制限
│   │   │   │   ├── AppSessionValidator.kt / OAuthTokenRefresher.kt / OidcSessionRegistry.kt # OIDC セッション管理
│   │   │   │   └── SessionAccountResolver.kt # マルチアカウント解決・24時間絶対有効期限検証・レガシー互換コンポーネント
│   │   │   │
│   │   │   ├── service/                  # コア業務ロジック層
│   │   │   │   ├── ImapMailService.kt    # MailClient の IMAP 実装（Jakarta Mail 通信・UID制御・完全ステートレス接続）
│   │   │   │   ├── SmtpMailService.kt    # SMTPS 465 SSL メール送信・Sent APPEND・Drafts 保存/更新削除サービス
│   │   │   │   ├── ImapFolderSupport.kt  # フォルダー一覧・件数・RFC 6154 ロール判定・ごみ箱特定の共通ロジック
│   │   │   │   ├── ImapConnectionFactory.kt # IMAP 接続・クローズ・例外変換と withStore/withOpenFolder テンプレート
│   │   │   │   ├── ImapConnectionLimiter.kt # IMAP 同時接続数の制限（サーバー/ユーザー単位・待機タイムアウト・返却漏れ回収）
│   │   │   │   ├── ImapMessageCommandService.kt # フラグ更新・移動・削除・振り分けなど更新系操作（ImapMailService から委譲）
│   │   │   │   ├── ImapMessageQueryService.kt # メール一覧・検索・SSEストリーミング取得オーケストレーター
│   │   │   │   ├── ImapSortSupport.kt    # ソート・ソートインデックスキャッシュ・ウィンドウソート共通処理
│   │   │   │   ├── ImapSearchSupport.kt  # 検索条件構築・ウィンドウ検索・スライス処理
│   │   │   │   ├── ImapSummaryFetcher.kt # ヘッダーキャッシュ連携・AI要約付与・次ページプリフェッチ
│   │   │   │   ├── ImapMessageParser.kt  # MIME メッセージ解析ファサード（デコード・添付判定・本文抽出を委譲）
│   │   │   │   ├── MimeBodyExtractor.kt  # MIMEパート走査・本文抽出・文字コードフォールバック
│   │   │   │   ├── MimeHeaderDecoder.kt  # RFC 2047デコード・文字化け救済・安全ヘッダー/日付ゲッター
│   │   │   │   ├── MimeAttachmentInspector.kt # 添付判定・サイズ推定・BIMIロゴ抽出
│   │   │   │   ├── OAuthBffService.kt    # OAuth2/OIDC BFF 認可フロー・セッション連携
│   │   │   │   ├── OAuthJwtVerifier.kt   # JWKS取得・キャッシュ・RSA署名検証・Back-Channel Logout 検証
│   │   │   │   ├── OAuthTokenManager.kt  # トークンリフレッシュ・失効・End-Session URL 構築
│   │   │   │   ├── MailSortRuleService.kt # メール振り分けルール照合インターフェース
│   │   │   │   ├── DefaultMailSortRuleService.kt # 振り分けルール照合サービス標準実装（AND条件・大小区別・Archive退避）
│   │   │   │   ├── NewMailStateService.kt       # Redis/メモリ上の uidNext・移動先UID による外部新着判定サービス
│   │   │   │   ├── SortRuleManagementService.kt # 振り分けルールの検証・保存・XMLインポート統括サービス
│   │   │   │   ├── SortRuleXmlParser.kt  # <wmsieve> 形式 XML パーサー（EUC-JP/UTF-8 自動判別・XXE 対策）
│   │   │   │   ├── SortRuleXmlExporter.kt # <wmsieve> 形式 XML エクスポーター（standalone="yes"）
│   │   │   │   ├── MailStreamConsumer.kt # メール一覧SSEストリーミング用コールバックインターフェース
│   │   │   │   ├── SanitizedMailDebugPrintStream.kt # IMAP通信ログの機密情報マスク処理
│   │   │   │   ├── DomainAuthService.kt  # SPF / DKIM / DMARC / BIMI の正規表現解析
│   │   │   │   ├── HtmlSanitizerService.kt # jsoup による XSS 無害化・CID画像展開
│   │   │   │   ├── RdapService.kt        # ICANN RDAP & JPRS WHOIS によるドメイン登録日照会
│   │   │   │   ├── LoginHistoryService.kt # アカウント別ログイン履歴の記録・参照・IP/UA抽出サービス
│   │   │   │   └── cache/                # キャッシュ層（インメモリ / Redis 切り替え対応）
│   │   │   │       ├── HeaderCacheService.kt          # ヘッダー情報キャッシュ抽象インターフェース
│   │   │   │       ├── InMemoryHeaderCacheService.kt  # 利用者別インメモリヘッダーキャッシュ実装
│   │   │   │       ├── RedisHeaderCacheService.kt     # Redis版ヘッダーキャッシュ実装 (スライディングTTL/パイプライン対応)
│   │   │   │       ├── RedisCacheSupport.kt           # Redis 共通処理 (SCAN+UNLINK・TTL解決・障害時の縮退)
│   │   │   │       ├── DomainInfoCacheService.kt      # ドメイン情報（RDAP/WHOIS）キャッシュインターフェース
│   │   │   │       ├── InMemoryDomainInfoCacheService.kt # スライディングTTL対応インメモリドメインキャッシュ実装
│   │   │   │       ├── RedisDomainInfoCacheService.kt # Redis版ドメイン情報キャッシュ実装 (スライディングTTL対応)
│   │   │   │       ├── SortIndexCacheService.kt       # ソートインデックスキャッシュ抽象インターフェース
│   │   │   │       ├── InMemorySortIndexCacheService.kt # インメモリ版ソートインデックスキャッシュ実装
│   │   │   │       ├── RedisSortIndexCacheService.kt  # Redis版ソートインデックスキャッシュ実装
│   │   │   │       ├── SortRuleRepository.kt          # 振り分けルール永続化リポジトリインターフェース
│   │   │   │       ├── InMemorySortRuleRepository.kt  # インメモリ版振り分けルール保持実装（テスト・開発用）
│   │   │   │       ├── RedisSortRuleRepository.kt     # Redis版振り分けルール永続化実装（TTLなし）
│   │   │   │       ├── LoginHistoryRepository.kt      # ログイン履歴リポジトリインターフェース
│   │   │   │       ├── InMemoryLoginHistoryRepository.kt # インメモリ版ログイン履歴実装（TTL 90日）
│   │   │   │       └── RedisLoginHistoryRepository.kt # Redis ZSET版ログイン履歴実装（TTL 90日）
│   │   │   │
│   │   │   └── dto/                      # データ転送用データクラス（Kotlin Data Class）
│   │   │       ├── ApiErrorResponse.kt   # 統一エラーレスポンス DTO
│   │   │       ├── AppUserSession.kt     # OIDC 認証済みアプリセッション DTO
│   │   │       ├── AuthDtos.kt           # 認証状態・セッション・OAuth ログイン関連 DTO
│   │   │       ├── DebugInfoDto.kt       # デバッグ情報レスポンス DTO
│   │   │       ├── LoginHistoryDto.kt    # ログイン履歴エントリ・レスポンス DTO
│   │   │       ├── CachedHeaderDto.kt    # ヘッダー全体キャッシュ（構造化メタデータ・全パース情報）
│   │   │       ├── SortRuleDto.kt        # 振り分けルール・条件・リクエスト/レスポンス DTO（最大50件）
│   │   │       ├── DispatchResultDto.kt  # メール振り分け処理結果（処理総数・移動数・宛先別内訳）
│   │   │       ├── MoveResultDto.kt      # メール移動処理結果（成功フラグ・移動件数・COPYUID先UIDリスト）
│   │   │       ├── BatchMessageRequest.kt # メール一括操作リクエスト DTO（folder, targetFolder, uids, flagged, seen, all）
│   │   │       ├── FolderOperationDtos.kt # フォルダー作成・リネーム・アカウント切替・一括処理リクエスト DTO
│   │   │       ├── MessageActionDtos.kt  # メール移動・フラグ変更・検索等のリクエスト DTO
│   │   │       ├── SendMailRequest.kt    # メール送信・下書き保存リクエスト DTO
│   │   │       ├── SendMailResultDto.kt  # メール送信結果 DTO（messageId, savedToSent, sentUid 等）
│   │   │       ├── DraftSaveResultDto.kt # 下書き保存結果 DTO（folder, uid）
│   │   │       ├── FromHeaderDto.kt      # 構造化Fromヘッダー（表示名・アドレス・ドメイン・生文字列）
│   │   │       ├── MailSummaryDto.kt     # 一覧用サマリー（UID・宛先To・構造化From・DMARCドメイン含む）
│   │   │       ├── MailPageDto.kt        # 50件ページネーション情報
│   │   │       ├── MailPageMetaDto.kt    # ストリーミング取得時の初回ページングメタ情報
│   │   │       ├── MailDetailDto.kt      # 詳細本文・認証結果・全ヘッダー・Message-ID/References
│   │   │       ├── AttachmentDto.kt      # 添付ファイルメタ情報（index, fileName, size, contentType）
│   │   │       ├── AttachmentData.kt     # 添付ファイルダウンロード用バイナリデータ
│   │   │       ├── AttachmentStream.kt   # 添付ファイルストリーミング用モデル
│   │   │       ├── QuotaDto.kt           # IMAP QUOTA 使用量・上限情報 DTO
│   │   │       ├── DomainAuthDto.kt      # 送信ドメイン認証の総合解析結果
│   │   │       ├── AuthStatusDto.kt      # プロトコル別ステータス（SPF/DKIM/DMARC/BIMI）
│   │   │       ├── DomainInfoDto.kt      # ドメイン登録日・経過日数・新規取得判定
│   │   │       ├── FolderRole.kt         # 特殊用途ロール列挙型 (INBOX, TRASH, SENT, DRAFTS, JUNK, ARCHIVE, OTHER)
│   │   │       ├── FolderDto.kt          # フォルダー情報（MailFolder実装・role/通数/未読数含む）
│   │   │       ├── UserAccountSession.kt # 複数アカウント・マルチサーバー対応セッション保持DTO
│   │   │       └── LoginRequest.kt       # ログイン入力リクエスト（serverId, username, password）
│   │   │
│   │   └── resources/
│   │       ├── application.properties    # ポート番号(8080)やIMAP/SMTPサーバー設定、キャッシュ切替設定、springdoc設定
│   │       └── static/                   # Vite MPA の静的ビルド成果物（Tomcat配信）
│   │           ├── index.html            # PC版 Web UI
│   │           ├── mobile/index.html     # スマホ版 Web UI
│   │           └── assets/               # ハッシュ付きビルド済み JS / CSS バンドル
│   │
│   └── test/kotlin/com/example/mailapp/  # 単体テスト・結合テスト群（50スイート / 288テスト）
│       ├── MailApplicationTests.kt       # アプリケーション起動テスト
│       ├── OpenApiSpecGenerationTest.kt  # OpenAPI 3.1 スキーマ生成・検証テスト
│       ├── actuator/
│       │   └── ActuatorHealthTest.kt     # /actuator/health エンドポイント死活監視テスト
│       ├── client/
│       │   └── MailClientTest.kt         # MailClient 実装・モデル・例外ラップ検証テスト
│       ├── config/
│       │   ├── ImapPropertiesBindingTest.kt # ImapProperties バインド検証テスト
│       │   ├── SecurityConfigTest.kt     # Spring Security Deny-by-Default / ヘッダー / CORS 検証テスト
│       │   └── SessionSwitchingTest.kt   # セッションストア切り替え (none / redis) 検証テスト
│       ├── controller/
│       │   ├── AuthControllerTest.kt / FolderControllerTest.kt / MailMessageControllerTest.kt
│       │   ├── DomainInfoControllerTest.kt / DebugControllerTest.kt / AiAnalysisControllerTest.kt
│       │   ├── MailSendControllerTest.kt / SortRuleControllerTest.kt / LoginHistoryControllerTest.kt
│       │   └── OAuthControllerTest.kt    # 各機能別 REST API コントローラーテスト
│       ├── dto/
│       │   └── CacheDtoSerializationTest.kt # DTO の JSON シリアライズ/デシリアライズ検証テスト
│       ├── security/
│       │   ├── LoginRateLimiterTest.kt   # ログイン試行制限テスト
│       │   ├── SecurityFiltersTest.kt    # Origin 検証・キャッシュ制御テスト
│       │   └── SessionPasswordCryptoTest.kt # セッションパスワード暗号化テスト
│       └── service/                      # IMAP/SMTP/MIME/認証/AI/キャッシュ/OAuth サービステスト群
│
│
└── frontend/                             # フロントエンド（Vite 8 + React 18 + TypeScript + TanStack Query）
    ├── package.json                      # npm 依存ライブラリ・スクリプト定義（dev/build/lint/typecheck/test/test:e2e/generate:api）
    ├── tsconfig.json                     # TypeScript 設定ファイル
    ├── vite.config.ts                    # Vite MPA ビルド & Vitest 設定（outDir: ../src/main/resources/static）
    ├── eslint.config.mjs                 # ESLint 10 Flat Config
    ├── playwright.config.ts              # Playwright E2E スモークテスト設定
    ├── openapi.json                      # gradle generateOpenApiSpec で自動生成された OpenAPI 3.1 スキーマ
    ├── index.html / mobile/index.html    # PC版・スマホ版 MPA HTML エントリ（FOUC防止テーマスクリプト含む）
    ├── e2e/
    │   └── smoke.spec.ts                 # Playwright E2E スモークテスト（PC/スマホ初期画面・401 Deny-by-Default）
    └── src/
        ├── api/                          # OpenAPI 型定義・通信クライアント・TanStack Query キャッシュ層
        │   ├── schema.d.ts               # openapi-typescript 自動生成型（単一情報源）
        │   ├── client.ts                 # openapi-fetch クライアント（api / sessionApi / authFetch / ApiError / unwrap）
        │   ├── mailService.ts            # authApi / batchApi / folderApi / aiApi / 送信・振り分けルール API
        │   ├── queries.ts                # queryKeys と TanStack Query queryOptions 一元定義
        │   ├── queryClient.ts            # 共通 QueryClient とアカウント切替時キャッシュ破棄 (clearAccountQueries)
        │   └── detailCache.ts            # メール詳細 0ms プリレンダリング用 Query キャッシュ操作ヘルパー
        ├── entries/                      # Vite MPA React マウントエントリ（QueryClientProvider ラップ）
        │   ├── main.tsx                  # PC版エントリ
        │   └── mobile.tsx                # スマホ版エントリ
        ├── pages/                        # ページコンテナ
        │   ├── MailApp.tsx               # PC版 メールビューア（3モード切替・リサイザー・キーボード操作）
        │   └── MobileMailApp.tsx         # スマホ専用 メールビューア（1画面階層遷移・スワイプ・プルダウン更新）
        ├── types/
        │   └── mail.ts                   # OpenAPI 生成型のエイリアス定義・UI 向け共通ヘルパー関数
        ├── utils/
        │   ├── composeHelpers.ts         # 返信/転送/下書き編集用データ生成・メールアドレス検証・ファイルサイズ計算
        │   ├── domainUtils.ts            # ドメイン(eTLD+1)・Punycode 関連ユーティリティ (mail.ts から再エクスポート)
        │   ├── mailFormatters.ts         # 日付・送信者・フォルダー・認証表示・EMLダウンロード整形ヘルパー
        │   ├── folderCountHelpers.ts     # フォルダー件数・未読数の楽観的更新ヘルパー
        │   ├── mailStream.ts             # /api/messages/stream の URL 構築と SSE ストリームパーサー
        │   ├── newMailNotice.ts          # \Recent 件数からの新着メール通知判定ヘルパー
        │   ├── mailPrint.ts              # メール詳細の印刷用タブ生成ユーティリティ
        │   ├── networkActivity.ts        # 全API通信を自動追跡しステータスバーへ表示する共通fetchラッパー・フック
        │   ├── sortRuleHelpers.ts        # 振り分けルールの正規化・検証・フォルダー解決ヘルパー
        │   └── textLinks.tsx             # プレーンテキスト内 URL の自動リンク化・確認モーダル連携
        ├── hooks/                        # カスタムフック群（TanStack Query 連携）
        │   ├── useMailAppController.ts   # PC/スマホ共通の画面コントローラー（表示設定・ビューア・作成・モーダル状態）
        │   ├── useMailViewer.ts          # 各機能フックを統合するオーケストレーターフック
        │   ├── useViewerNavigation.ts    # フォルダー遷移・popstate・document.title・スクロール復元・更新管理フック
        │   ├── useFolderState.ts         # TanStack Query キャッシュ上のフォルダー状態フック
        │   ├── useToast.ts               # トースト通知・確認モーダル状態フック
        │   ├── useAiMailAnalysis.ts      # AIメール分析（useMutation / fetchQuery）状態・実行管理フック
        │   ├── useAppearance.ts          # テーマ（ライト/ダーク）＆文字サイズ＆レイアウト設定フック
        │   ├── useAuthAccounts.ts        # 認証状態・OIDC/IMAPログイン＆マルチアカウント管理フック（authApi 利用）
        │   ├── useBatchPipeline.ts       # 二層チャンク一括処理＆シームレス進捗モーダル制御フック
        │   ├── useComposeController.ts   # メール作成・返信・転送・下書き編集モーダル状態管理フック
        │   ├── useDomainInfo.ts          # 送信元ドメイン登録情報（RDAP/WHOIS）TanStack Query キャッシュフック
        │   ├── useFolderBulkActions.ts   # フォルダー全件振り分け・フォルダーを空にする操作フック
        │   ├── useMailBatchActions.ts    # 一括削除・移動・振り分け＆単発アクション連携フック
        │   ├── useMailDetail.ts          # メール詳細取得・TanStack Query キャッシュ・0msプリレンダリング管理フック
        │   ├── useMailFlagAndSeenActions.ts # スター・既読/未読の単発/一括更新フック
        │   ├── useMailIframe.ts          # HTMLメール iframe オートスケール・慣性スクロール転送＆リンク捕捉フック
        │   ├── useMailListStream.ts      # メール一覧SSEストリーミング取得・TanStack Query 同期・Prefetch管理フック
        │   ├── useMailSearch.ts          # メール検索条件・期間移動・ソート順管理フック
        │   ├── useMailSelection.ts       # チェックボックス選択・範囲選択・キーボード上下移動・右クリックメニューフック
        │   ├── useMenuDismiss.ts         # メニュー・ドロップダウン共通の閉じ処理（外側クリック・Escape・スクロール/リサイズ）
        │   ├── useMobileSwipeAndPull.ts  # スマホ版スワイプ操作・プルダウン更新フック
        │   ├── useNewMailPolling.ts      # 新着メール定期ポーリング・クォータ・フォルダーCRUD・EMLアップロードフック
        │   ├── useOptimisticMailList.ts  # 楽観的メール削除・プリフェッチ補充・低バッファ再読込フック
        │   ├── usePaneResizer.ts         # 3ペイン／分割ペインのリサイズ操作フック
        │   ├── useSingleActionQueue.ts   # 単一メール削除・移動のデバウンスキュー管理フック
        │   ├── useSortRuleDrag.ts        # 振り分けルール一覧のドラッグ並び替え・自動スクロールフック
        │   └── useSortRuleTest.ts        # 振り分けテスト・差出人候補チャンク走査フック
        ├── styles/                       # 機能別分割 CSS モジュール（globals.css から @import）
        │   ├── globals.css               # スタイルモジュール読込（@import）
        │   ├── themes.css                # CSS変数定義（ライト3色 / ダークテーマ・認証カラー等）
        │   ├── mail-list.css             # ツールバー・メール一覧・アイコン・DMARC危険度背景
        │   ├── mail-detail.css           # 詳細ヘッダー・認証詳細・全ヘッダー表示・本文エリア
        │   ├── mobile.css                # スマホ専用画面レイアウト・カード・ボトムバー
        │   ├── components.css            # ログイン・トップバー・メニュー・モーダル共通スタイル
        │   └── compose.css               # メール作成ウィンドウ・チップ入力・添付一覧
        ├── components/                   # PC版・スマホ版 共通 UI コンポーネント（役割別サブディレクトリ）
        │   ├── auth/
        │   │   ├── LoginScreen.tsx       # PC版・スマホ版共通ログイン画面コンポーネント
        │   │   └── MailAuthGate.tsx      # 認証確認ローディング・ログイン画面・認証済み本体の切替ゲート
        │   ├── common/                   # 汎用 UI・アイコン・基本パーツ（AvatarCheckbox, FolderIcon, MailIcons, MenuItem, Modal, StarIcon, Toast）
        │   ├── mail/                     # メール検索・一覧・詳細表示コンポーネント（MailDetailView, MailViewerOverlays, AttachmentList, DetailActionBar, MailBodyArea, SearchPanel 等）
        │   ├── menu/                     # メニュー・ドロップダウンコンポーネント（AccountMenuSection, ActionMenu, FolderActionMenu, HamburgerMenu）
        │   └── modals/                   # モーダルダイアログ群（AboutModal, AddAccountModal, AiAnalysisModal, BatchOperationModal, ComposeModal, ConfirmModal, FolderInputModal, LinkConfirmModal, LoginHistoryModal, MailViewerModals, MoveFolderModal, NetworkLogModal, NewMailNoticeModal, SortRuleModal 等）
        └── test/
            └── setup.ts                  # Vitest + Testing Library セットアップ
```

---

## 5.2 各レイヤーの責務と設計ポイント

### 1. `docs/`（ドキュメント層）
* **関心事の分離**: 1つの長大なファイルにまとめず、テーマ別（アーキテクチャ、API、セキュリティ、UI、ディレクトリ構成）に分割することで、必要な情報へ素早くアクセスできるようにしています。
* **コードとの完全同期**: Git リポジトリ内に同居させることで、実装変更時に設計書も同時にバージョン管理されます。

### 2. `src/main/kotlin/`（バックエンド層）
* **機能別コントローラー分割と細粒度 `MailClient`（DIP / ISP）**:
  * エンドポイントを関心事別のコントローラー（[`AuthController`](../src/main/kotlin/com/example/mailapp/controller/AuthController.kt), [`FolderController`](../src/main/kotlin/com/example/mailapp/controller/FolderController.kt), [`MailMessageController`](../src/main/kotlin/com/example/mailapp/controller/MailMessageController.kt), [`DomainInfoController`](../src/main/kotlin/com/example/mailapp/controller/DomainInfoController.kt), [`DebugController`](../src/main/kotlin/com/example/mailapp/controller/DebugController.kt) 等）へ分割。
  * メール操作も [`MailConnectionClient`](../src/main/kotlin/com/example/mailapp/client/MailConnectionClient.kt) / [`MailFolderClient`](../src/main/kotlin/com/example/mailapp/client/MailFolderClient.kt) / [`MailMessageQueryClient`](../src/main/kotlin/com/example/mailapp/client/MailMessageQueryClient.kt) / [`MailMessageDetailClient`](../src/main/kotlin/com/example/mailapp/client/MailMessageDetailClient.kt) / [`MailMessageCommandClient`](../src/main/kotlin/com/example/mailapp/client/MailMessageCommandClient.kt) に分離し、コントローラーは必要なインターフェースのみに依存します。
* **Spring Security による一元防御**:
  * [`SecurityConfig`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt) の `SecurityFilterChain` で Deny-by-Default 認可・セキュリティヘッダー・CORS・Origin 検証を統合管理し、認証済みアカウントは `@CurrentMailAccount` 引数リゾルバーで注入します。
* **Service 層の単一責任原則**:
  * メール通信・UID制御: [`ImapMailService`](../src/main/kotlin/com/example/mailapp/service/ImapMailService.kt)（`MailClient` の IMAP 実装）
  * セキュリティ解析: [`DomainAuthService`](../src/main/kotlin/com/example/mailapp/service/DomainAuthService.kt)
  * HTMLサニタイズ: [`HtmlSanitizerService`](../src/main/kotlin/com/example/mailapp/service/HtmlSanitizerService.kt)
  * ドメイン登録情報照会: [`RdapService`](../src/main/kotlin/com/example/mailapp/service/RdapService.kt)
* **Kotlin Data Class と OpenAPI 3.1**:
  * DTO クラス群に `data class` を採用して不変性と Null 安全性を担保し、`springdoc-openapi` から [`frontend/openapi.json`](../frontend/openapi.json) を自動生成します。

### 3. `src/main/resources/static/`（静的配信層）
* フロントエンド（Vite MPA）をビルドした静的成果物（`index.html`, `mobile/index.html`, `assets/*`）が格納されます。
* Spring Boot 内蔵の組み込み Tomcat がこのディレクトリを自動配信するため、**Node.js サーバーを別途運用することなく、単一の Spring Boot プロセスで Web アプリケーション全体が完結**します。

### 4. `frontend/`（フロントエンドソース層）
* **OpenAPI 型生成と TanStack Query によるサーバー状態管理**:
  * [`frontend/src/api/schema.d.ts`](../frontend/src/api/schema.d.ts) を単一情報源とし、[`client.ts`](../frontend/src/api/client.ts)（`openapi-fetch`）・[`mailService.ts`](../frontend/src/api/mailService.ts)・[`queries.ts`](../frontend/src/api/queries.ts) で型安全な通信とキャッシュ管理を実現しています。
* **ビューの物理分離と共通コントローラー**:
  * PC 版（[`frontend/src/pages/MailApp.tsx`](../frontend/src/pages/MailApp.tsx)）とスマホ版（[`frontend/src/pages/MobileMailApp.tsx`](../frontend/src/pages/MobileMailApp.tsx)）を独立した MPA エントリとして分離しつつ、[`useMailAppController.ts`](../frontend/src/hooks/useMailAppController.ts)・[`MailAuthGate.tsx`](../frontend/src/components/auth/MailAuthGate.tsx)・[`MailDetailView.tsx`](../frontend/src/components/mail/MailDetailView.tsx)・[`MailViewerOverlays.tsx`](../frontend/src/components/mail/MailViewerOverlays.tsx) で共通ロジックと描画を共有しています。
