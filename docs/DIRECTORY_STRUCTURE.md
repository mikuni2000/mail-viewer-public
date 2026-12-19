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
├── build.gradle.kts                      # Gradle プロジェクト設定（Kotlin 2.4.21, Java 25, Spring Boot 3.5.7, Actuator, Redis, Spring Session）
├── settings.gradle.kts                   # Gradle プロジェクト名設定
├── gradlew / gradlew.bat                 # Gradle Wrapper (Gradle 9.1.0)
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
│   │   │   ├── client/                   # プロトコル非依存クライアント抽象層
│   │   │   │   ├── MailClient.kt         # プロトコル非依存（IMAP/Gmail API/Graph API等）メール操作インターフェース
│   │   │   │   ├── MailFolder.kt         # プロトコル非依存フォルダーモデルインターフェース
│   │   │   │   ├── MailClientException.kt # メール操作共通基底例外（実行時例外）
│   │   │   │   ├── MailBusyException.kt  # IMAP 同時接続枠枯渇時のビジー例外（503 応答）
│   │   │   │   └── MailAuthenticationException.kt # 認証失敗専用例外
│   │   │   │
│   │   │   ├── config/                   # 設定・構成コンポーネント
│   │   │   │   ├── ImapProperties.kt     # application.properties (imap.*) バインド設定（SMTP/サーバープロファイル含む）
│   │   │   │   ├── RedisConfig.kt        # cache.type=redis 用 RedisTemplate 設定 (JSON シリアライザ)
│   │   │   │   ├── RedisSessionConfig.kt # spring.session.store-type=redis 用セッション設定 (JSON シリアライザ)
│   │   │   │   ├── SecurityConfig.kt     # セキュリティフィルター登録・設定
│   │   │   │   └── WebConfig.kt          # SPA 用内部フォワード (/mobile 等) & CORS許可設定（ネイティブ/ローカル開発用）
│   │   │   │
│   │   │   ├── controller/               # REST API エンドポイント層 & 共通例外ハンドリング
│   │   │   │   ├── MailController.kt     # /api/login, /api/messages 等（MailClient に依存しプロトコル非依存化）
│   │   │   │   ├── MailSendController.kt # /api/messages/send, /api/messages/drafts（JSON / Multipart 両対応）
│   │   │   │   ├── SortRuleController.kt # /api/sort-rules（振り分けルール取得・保存・テスト・XMLインポート/エクスポート）
│   │   │   │   ├── LoginHistoryController.kt # /api/login-history（ログイン中アカウントのログイン履歴取得）
│   │   │   │   └── GlobalExceptionHandler.kt # @RestControllerAdvice によるドメイン例外・バリデーション例外の一元変換
│   │   │   │
│   │   │   ├── security/                 # セッション暗号化・アカウント解決層
│   │   │   │   ├── SessionPasswordCrypto.kt # HttpSession / Redis 保存用 AES-256-GCM パスワード暗号化・復号化
│   │   │   │   ├── LoginRateLimiter.kt   # ログイン失敗の連続をIP/アカウント単位で制限
│   │   │   │   ├── SecurityHeadersFilter.kt # セキュリティヘッダー付与・API の no-store
│   │   │   │   ├── SameOriginRequestFilter.kt # 状態変更APIの Origin 検証（CSRF 多層防御）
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
│   │   │       ├── LoginHistoryDto.kt    # ログイン履歴エントリ・レスポンス DTO
│   │   │       ├── CachedHeaderDto.kt    # ヘッダー全体キャッシュ（構造化メタデータ・全パース情報）
│   │   │       ├── SortRuleDto.kt        # 振り分けルール・条件・リクエスト/レスポンス DTO（最大50件）
│   │   │       ├── DispatchResultDto.kt  # メール振り分け処理結果（処理総数・移動数・宛先別内訳）
│   │   │       ├── MoveResultDto.kt      # メール移動処理結果（成功フラグ・移動件数・COPYUID先UIDリスト）
│   │   │       ├── BatchMessageRequest.kt # メール一括操作リクエスト DTO（folder, targetFolder, uids, flagged, seen, all）
│   │   │       ├── FolderActionRequest.kt # フォルダー作成・リネーム・アカウント切替リクエスト DTO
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
│   │       ├── application.properties    # ポート番号(8080)やIMAP/SMTPサーバー設定、キャッシュ切替設定
│   │       └── static/                   # Next.js の静的エクスポート成果物（Tomcat配信）
│   │           ├── index.html            # PC版 Web UI
│   │           ├── mobile/index.html     # スマホ版 Web UI
│   │           └── _next/                # ビルド済み JS / CSS バンドル
│   │
│   └── test/kotlin/com/example/mailapp/  # 単体テスト・結合テスト群
│       ├── MailApplicationTests.kt       # アプリケーション起動テスト
│       ├── actuator/
│       │   └── ActuatorHealthTest.kt     # /actuator/health エンドポイント死活監視テスト
│       ├── client/
│       │   └── MailClientTest.kt         # MailClient 実装・モデル・例外ラップ検証テスト
│       ├── config/
│       │   ├── ImapPropertiesBindingTest.kt # ImapProperties バインド検証テスト
│       │   ├── SessionSwitchingTest.kt   # セッションストア切り替え (none / redis) 検証テスト
│       │   └── WebConfigCorsTest.kt      # CORS 許可オリジン・メソッド・ヘッダー検証テスト
│       ├── controller/
│       │   ├── MailControllerTest.kt     # REST API コントローラーテスト
│       │   ├── MailSendControllerTest.kt # メール送信・下書き保存コントローラーテスト
│       │   └── SortRuleControllerTest.kt # 振り分けルール管理・XML入出力コントローラーテスト
│       ├── dto/
│       │   └── CacheDtoSerializationTest.kt # DTO の JSON シリアライズ/デシリアライズ検証テスト
│       ├── security/
│       │   ├── LoginRateLimiterTest.kt   # ログイン試行制限テスト
│       │   ├── SecurityFiltersTest.kt    # セキュリティヘッダー/Origin検証フィルターテスト
│       │   └── SessionPasswordCryptoTest.kt # セッションパスワード暗号化テスト
│       └── service/
│           ├── AttachmentDetectionTest.kt   # 添付ファイル判定テスト
│           ├── DomainAuthServiceTest.kt     # SPF/DKIM/DMARC/BIMI 解析テスト
│           ├── EnhancedDecodeTest.kt        # 特殊文字デコードテスト
│           ├── FolderOrderTest.kt           # フォルダー順序ソートテスト
│           ├── FolderSpecialUseRoleTest.kt  # RFC 6154 SPECIAL-USE 属性優先 FolderRole 判定テスト
│           ├── HtmlSanitizerServiceTest.kt  # HTML サニタイズ・XSS 対策テスト
│           ├── ImapConnectionFactoryTest.kt # IMAP 接続ファクトリーテスト
│           ├── ImapConnectionLimiterTest.kt # IMAP 同時接続制限テスト
│           ├── ImapMessageParserTest.kt     # MIME パーサー（Fromフォールバック・DSNバウンス等）テスト
│           ├── RdapServiceTest.kt           # RDAP/WHOIS ドメイン登録日照会テスト
│           ├── ReceivedDateParsingTest.kt   # 受信日時パーステスト
│           ├── SanitizedMailDebugPrintStreamTest.kt # ログマスキングテスト
│           ├── SmtpMailServiceTest.kt       # SMTPS メール送信・下書き保存サービステスト
│           ├── SortIndexCacheTest.kt        # ソートインデックスキャッシュ (Redis/インメモリ) 単体テスト
│           ├── SortRuleServiceAndXmlTest.kt # 振り分けルール照合・保存検証・XML入出力テスト
│           └── cache/
│               ├── CacheSwitchingTest.kt    # cache.type 切り替え (in-memory / redis) テスト
│               ├── HeaderCacheServiceTest.kt # インメモリヘッダーキャッシュテスト
│               ├── InMemoryDomainInfoCacheServiceTest.kt # インメモリドメインキャッシュテスト
│               ├── RedisHeaderCacheServiceTest.kt # Redis版ヘッダーキャッシュ単体テスト
│               └── RedisDomainInfoCacheServiceTest.kt # Redis版ドメインキャッシュ単体テスト
│
│
└── frontend/                             # フロントエンド（Next.js 14 / TypeScript）
    ├── package.json                      # npm 依存ライブラリ定義
    ├── tsconfig.json                     # TypeScript 設定ファイル
    ├── next.config.mjs                   # 静的エクスポート設定 (output: 'export')
    └── src/
        ├── types/
        │   └── mail.ts                   # バックエンド DTO と同期した共通型定義・共通ヘルパー関数
        ├── utils/
        │   ├── composeHelpers.ts         # 返信/転送/下書き編集用データ生成・メールアドレス検証・ファイルサイズ計算
        │   ├── domainUtils.ts            # ドメイン(eTLD+1)・Punycode 関連ユーティリティ (mail.ts から再エクスポート)
        │   ├── mailFormatters.ts         # 日付・送信者・フォルダー・認証表示・EMLダウンロード整形ヘルパー
        │   ├── folderCountHelpers.ts     # フォルダー件数・未読数の楽観的更新ヘルパー
        │   ├── mailApi.ts                # 認証ヘッダー付与 fetch・SSE ストリームパーサー・送信/下書き/COPYUID API
        │   ├── mailPrint.ts              # メール詳細の印刷用タブ生成ユーティリティ
        │   ├── networkActivity.ts        # 全API通信を自動追跡しステータスバーへ表示する共通fetchラッパー・フック
        │   ├── sortRuleHelpers.ts        # 振り分けルールの正規化・検証・フォルダー解決ヘルパー
        │   └── textLinks.tsx             # プレーンテキスト内 URL の自動リンク化・確認モーダル連携
        ├── hooks/                        # カスタムフック群
        │   ├── useAiMailAnalysis.ts      # AIメール分析（Gemini/Vertex AI）状態・実行管理フック
        │   ├── useAppearance.ts          # テーマ（ライト/ダーク）＆文字サイズ＆レイアウト設定フック
        │   ├── useAuthAccounts.ts        # 認証状態・OIDC/IMAPログイン＆マルチアカウント管理フック
        │   ├── useBatchPipeline.ts       # 二層チャンク一括処理＆シームレス進捗モーダル制御フック
        │   ├── useComposeController.ts   # メール作成・返信・転送・下書き編集モーダル状態管理フック
        │   ├── useDomainInfo.ts          # 送信元ドメイン登録情報（RDAP/WHOIS）非同期取得＆キャッシュフック
        │   ├── useFolderBulkActions.ts   # フォルダー全件振り分け・フォルダーを空にする操作フック
        │   ├── useMailBatchActions.ts    # 一括削除・移動・振り分け＆単発アクション連携フック
        │   ├── useMailDetail.ts          # メール詳細取得・LRUキャッシュ・0msプリレンダリング管理フック
        │   ├── useMailFlagAndSeenActions.ts # スター・既読/未読の単発/一括更新フック
        │   ├── useMailIframe.ts          # HTMLメール iframe オートスケール・慣性スクロール転送＆リンク捕捉フック
        │   ├── useMailListStream.ts      # メール一覧SSEストリーミング取得・ページング・Prefetch管理フック
        │   ├── useMailSearch.ts          # メール検索条件・期間移動・ソート順管理フック
        │   ├── useMailSelection.ts       # チェックボックス選択・範囲選択・キーボード上下移動・右クリックメニューフック
        │   ├── useMailViewer.ts          # 各機能フックを統合するオーケストレーターフック（フォルダー・共通UIフィードバック・画面遷移）
        │   ├── useMenuDismiss.ts         # メニュー・ドロップダウン共通の閉じ処理（外側クリック・Escape・スクロール/リサイズ）
        │   ├── useMobileSwipeAndPull.ts  # スマホ版スワイプ操作・プルダウン更新フック
        │   ├── useNewMailPolling.ts      # 新着メール定期ポーリング・フォルダーCRUD・EMLアップロードフック
        │   ├── useOptimisticMailList.ts  # 楽観的メール削除・プリフェッチ補充・低バッファ再読込フック
        │   ├── usePaneResizer.ts         # 3ペイン／分割ペインのリサイズ操作フック
        │   ├── useSingleActionQueue.ts   # 単一メール削除・移動のデバウンスキュー管理フック
        │   ├── useSortRuleDrag.ts        # 振り分けルール一覧のドラッグ並び替え・自動スクロールフック
        │   └── useSortRuleTest.ts        # 振り分けテスト・差出人候補チャンク走査フック
        ├── styles/                       # 機能別分割 CSS モジュール（globals.css から @import）
        │   ├── themes.css                # CSS変数定義（ライト3色 / ダークテーマ・認証カラー等）
        │   ├── mail-list.css             # ツールバー・メール一覧・アイコン・DMARC危険度背景
        │   ├── mail-detail.css           # 詳細ヘッダー・認証詳細・全ヘッダー表示・本文エリア
        │   ├── mobile.css                # スマホ専用画面レイアウト・カード・ボトムバー
        │   ├── components.css            # ログイン・トップバー・メニュー・モーダル共通スタイル
        │   └── compose.css               # メール作成ウィンドウ・チップ入力・添付一覧
        ├── components/                   # PC版・スマホ版 共通 UI コンポーネント（役割別サブディレクトリ）
        │   ├── auth/
        │   │   └── LoginScreen.tsx       # PC版・スマホ版共通ログイン画面コンポーネント
        │   ├── common/                   # 汎用 UI・アイコン・基本パーツ
        │   │   ├── AvatarCheckbox.tsx    # 【4. メール一覧】アイコン＆チェックボックス一体型バッジ
        │   │   ├── FolderIcon.tsx        # 【1/2. ツールバー】線画フォルダーアイコン（受信箱/送信済み/下書き等）
        │   │   ├── MailIcons.tsx         # 【共通アクションアイコン】ごみ箱・既読・未読・移動・振り分け・送信・添付等 SVG アイコン群
        │   │   ├── MenuItem.tsx          # メニュー・ドロップダウン用の共通アイテムボタン
        │   │   ├── Modal.tsx             # 共通モーダルベース（表示ガード・Escapeキー・ARIA属性・閉じるボタン）
        │   │   ├── StarIcon.tsx          # 【4. メール一覧 / 6. 詳細ヘッダー】SVGフラグアイコン（FlagIcon, StarIcon互換）
        │   │   └── Toast.tsx             # 単一操作完了時の自動消去トースト通知
        │   ├── mail/                     # メール検索・一覧・詳細表示コンポーネント
        │   │   ├── AttachmentList.tsx    # メール詳細の添付ファイル一覧・ダウンロードリンク（PC/スマホ共通）
        │   │   ├── BottomPaginationBar.tsx # 【5. 下部ページバー】前後ページ移動＆ページ直接選択
        │   │   ├── DetailActionBar.tsx   # 【6. 詳細ヘッダー】統一アクションバー＆3点メニュー（振り分け・移動・削除・フラグON/OFF・返信・転送・下書き編集・表示形式・EML保存・印刷）
        │   │   ├── DetailRecipientsBox.tsx # 【6. 詳細ヘッダー】宛先・返信先・Cc・Bcc・日時・表示切替行（PC/スマホ共通）
        │   │   ├── DomainAuthSection.tsx # 【6. 詳細ヘッダー】送信ドメイン認証バッジ＆作成日インライン表示
        │   │   ├── MailBodyArea.tsx      # 【7. 本文エリア】sandboxed iframe ＆ テキストメール描画
        │   │   ├── RawHeadersSection.tsx # 【6. 詳細ヘッダー】HTML/テキスト形式切替・認証詳細＆全ヘッダー表示
        │   │   └── SearchPanel.tsx       # 【3. 検索パネル】検索フォーム・期間/対象選択・検索中バナー
        │   ├── menu/                     # メニュー・ドロップダウンコンポーネント
        │   │   ├── AccountMenuSection.tsx # アカウントメニュー内マルチサーバー・アカウント切替/追加/削除
        │   │   ├── ActionMenu.tsx        # 【4. メール一覧】右クリックコンテキストメニュー（既読/未読・振り分け・移動・削除）
        │   │   ├── FolderActionMenu.tsx  # 【1/2. ツールバー】フォルダー操作メニュー（新規作成・名前変更・削除・EML取込・全件操作）
        │   │   ├── HamburgerMenu.tsx     # PC版・スマホ版共通アカウントメニュー
        │   │   └── MoveFolderDropdown.tsx # インクリメンタル検索対応フォルダー移動ドロップダウン
        │   └── modals/                   # モーダルダイアログ群
        │       ├── AboutModal.tsx        # デバッグ・実行設定・環境変数一覧（「IMAPメールについて」）モーダル
        │       ├── AddAccountModal.tsx   # サーバー選択＆アカウント追加モーダルダイアログ
        │       ├── BatchOperationModal.tsx # 【移動・振り分け・削除・全件操作共通】確認・進捗・結果シームレス統合モーダル
        │       ├── ComposeModal.tsx      # メール作成・返信・転送・下書き編集モーダル（チップ入力・添付対応）
        │       ├── ConfirmModal.tsx      # 汎用確認モーダル
        │       ├── FolderInputModal.tsx  # フォルダー作成・名前変更用入力モーダル
        │       ├── LinkConfirmModal.tsx  # 外部リンク安全確認モーダルダイアログ（DMARC警告・RDAP照会）
        │       ├── LoginHistoryModal.tsx # アカウント別ログイン履歴表示モーダル
        │       ├── MailViewerModals.tsx  # PC版・スマホ版共通のモーダル・トースト群コンテナ
        │       ├── MoveFolderModal.tsx   # メール移動先フォルダー選択モーダル
        │       ├── NetworkLogModal.tsx   # 通信ログ（API呼び出し履歴・sessionStorage最大100件）表示モーダル
        │       ├── NewMailNoticeModal.tsx # 新着メール検知時の中央通知モーダル
        │       ├── SortRuleCandidatesTab.tsx # 振り分け設定モーダル内の未一致差出人候補タブ
        │       ├── SortRuleEditorModal.tsx # 振り分けルール追加・編集サブモーダル
        │       ├── SortRuleListTab.tsx   # 振り分けルール一覧タブ・一致サンプル展開・ドラッグオーバーレイ
        │       ├── SortRuleModal.tsx     # 振り分けルール設定・テスト・差出人候補・XML入出力モーダル
        │       └── SortRuleToolbar.tsx   # 振り分け設定モーダル上部ツールバー・テスト結果バー・XMLメニュー
        └── app/                          # App Router ルーティング定義
            ├── layout.tsx                # ルート HTML レイアウト
            ├── globals.css               # スタイルモジュール読込（@import）
            ├── page.tsx                  # PC版 メールビューア（3モード切替レイアウト）
            └── mobile/page.tsx           # スマホ専用 メールビューア（1画面階層遷移・プルダウンリフレッシュ）
```

---

## 5.2 各レイヤーの責務と設計ポイント

### 1. `docs/`（ドキュメント層）
* **関心事の分離**: 1つの長大なファイルにまとめず、テーマ別（アーキテクチャ、API、セキュリティ、UI、ディレクトリ構成）に分割することで、必要な情報へ素早くアクセスできるようにしています。
* **コードとの完全同期**: Git リポジトリ内に同居させることで、実装変更時に設計書も同時にバージョン管理されます。

### 2. `src/main/kotlin/`（バックエンド層）
* **プロトコル非依存クライアント抽象層（DIP: 依存性逆転の原則）**:
  * メール操作インターフェース: [`MailClient`](../src/main/kotlin/com/example/mailapp/client/MailClient.kt)
  * フォルダーモデルインターフェース: [`MailFolder`](../src/main/kotlin/com/example/mailapp/client/MailFolder.kt)
  * 独自ドメイン例外: [`MailClientException`](../src/main/kotlin/com/example/mailapp/client/MailClientException.kt) / [`MailAuthenticationException`](../src/main/kotlin/com/example/mailapp/client/MailAuthenticationException.kt)
  * `MailController` は具象クラス（`ImapMailService`）や `jakarta.mail.*` 型に直接依存せず、`MailClient` インターフェースのみとやり取りします。これにより将来的な Gmail API や Microsoft Graph API 等への拡張、およびモックを用いたテストが容易になっています。
* **Service 層の単一責任原則**:
  * メール通信・UID制御: [`ImapMailService`](../src/main/kotlin/com/example/mailapp/service/ImapMailService.kt)（`MailClient` の IMAP 実装）
  * セキュリティ解析: [`DomainAuthService`](../src/main/kotlin/com/example/mailapp/service/DomainAuthService.kt)
  * HTMLサニタイズ: [`HtmlSanitizerService`](../src/main/kotlin/com/example/mailapp/service/HtmlSanitizerService.kt)
  * ドメイン登録情報照会: [`RdapService`](../src/main/kotlin/com/example/mailapp/service/RdapService.kt)
  それぞれが疎結合に設計されており、単体テストや機能拡張が容易です。
* **Kotlin Data Class の徹底活用**:
  * DTO クラス群に `data class` を採用。不変性（Immutability）と Null 安全性を担保し、意図しないデータの書き換えを防止しています。
  * [`FolderDto`](../src/main/kotlin/com/example/mailapp/dto/FolderDto.kt) は `MailFolder` を実装し、RFC 6154 SPECIAL-USE 属性優先の [`FolderRole`](../src/main/kotlin/com/example/mailapp/dto/FolderRole.kt) を保持します。

### 3. `src/main/resources/static/`（静的配信層）
* フロントエンド（Next.js）を静的エクスポートした成果物が格納されます。
* Spring Boot 内蔵の組み込み Tomcat がこのディレクトリを自動配信するため、**Node.js サーバーを別途運用することなく、単一の Spring Boot プロセスで Web アプリケーション全体が完結**します。

### 4. `frontend/`（フロントエンドソース層）
* **ビューの物理分離**:
  * PC 版（[`frontend/src/app/page.tsx`](../frontend/src/app/page.tsx)）とスマホ版（[`frontend/src/app/mobile/page.tsx`](../frontend/src/app/mobile/page.tsx)）を別ルートの独立したコンポーネントとして分離。
  * 画面構造や操作感が異なる 2 つの UI が干渉しない安全な構造にしています。
* **共通型定義**:
  * [`frontend/src/types/mail.ts`](../frontend/src/types/mail.ts) で API の送受信型を一元管理し、PC 版とスマホ版で共通の型安全性を確保しています。
