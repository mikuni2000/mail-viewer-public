# 2. REST API 仕様書 (API_SPECIFICATION.md)

## 2.1 共通仕様

* **ベース URL**: `/api` (業務 API) / `/actuator` (死活監視・管理エンドポイント)
* **認証方式**: Cookie ベースの `HttpSession`（マルチアカウント・OIDC アプリセッション対応）
  * アイドル有効期限と絶対有効期限の二層タイムアウト、および Cookie 保護属性（`HttpOnly`, `SameSite=Lax`, 本番 HTTPS 時は `Secure`）を持ちます。既定値は `application.properties` を参照してください。
* **データフォーマット**: JSON (`Content-Type: application/json`)
* **文字コード**: UTF-8
* **OpenAPI 3.1 スキーマ（Single Source of Truth）**:
  * `springdoc-openapi` により全コントローラーから OpenAPI 3.1 仕様書（[`frontend/openapi.json`](../frontend/openapi.json)）を自動生成（`./gradlew generateOpenApiSpec`）し、フロントエンドは `npm run generate:api`（`openapi-typescript`）で `frontend/src/api/schema.d.ts` を生成して `openapi-fetch` で型安全に通信します。
  * ランタイムの `/v3/api-docs` および Swagger UI は既定で無効（`SPRINGDOC_API_DOCS_ENABLED` / `SPRINGDOC_SWAGGER_UI_ENABLED` で明示有効化時のみ公開）。
* **CORS 許可仕様（`/api/**`）**:
  本アプリケーションは Spring Boot による単一ポート統合構成（フロントエンド静的リソースを同一ポート 8080 から配信）を採用しているため、通常運用時は同一オリジン通信となり CORS 設定は不要です。将来のスマホネイティブアプリ（Capacitor / Ionic）や分離開発環境からのアクセスのために CORS 設定を Spring Security（[`SecurityConfig.kt`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt)）に集約しています。
  * **許可パス**: `/api/**`
  * **許可 HTTP メソッド**: `GET`, `POST`, `PUT`, `PATCH`, `DELETE`, `OPTIONS`
  * **許可ヘッダー**: すべて（`*`）
  * **認証情報（Cookie）送信許可**: `allowCredentials(true)`
  * **許可オリジン運用ルール**:
    * 開発時・ローカル検証時も含め、ポート番号の過剰なワイルドカード（`http://localhost:*`、`http://127.0.0.1:*`）は脆弱性（他ローカルプロセスからの悪意あるクロスオリジンリクエストリスク）を避けるため排除します。
    * **本番運用時**: 必ず環境変数 `CORS_ALLOWED_ORIGINS` に信頼できる正規オリジン（例: `https://mail.example.com,capacitor://localhost`）のみを限定指定します。
    * **`*` の扱い**: スキーム・ホスト・ポートのうち、書かれた部分の中だけに一致します。IP アドレスでは数字とピリオドだけに一致します（例: `http://192.168.1.*:8080`）。
    * 既定値は `application.properties` の `cors.allowed-origin-patterns` を参照してください。

---

## 2.2 エンドポイント一覧

| メソッド | パス | 概要 | 認証 |
| :--- | :--- | :--- | :---: |
| `GET` | `/actuator/health` | 死活監視・ヘルスチェック（ロードバランサー / コンテナ基盤用） | 不要 |
| `GET` | `/actuator/info` | アプリケーション基本情報 | 不要 |
| `GET` | `/api/status` | 現在のログイン状態・利用可能サーバー・アカウント一覧の確認 | 不要 |
| `GET` | `/api/debug/info` | 非機密のサーバー設定・環境変数一覧の取得（「IMAPメールについて」用） | **要** |
| `POST` | `/api/login` | ログイン・アカウント追加（IMAP認証テスト ＆ セッション確立） | 不要 |
| `POST` | `/api/logout` | 全アカウント一括ログアウト（セッション破棄） | 不要 |
| `POST` | `/api/accounts/switch` | アクティブアカウントの切り替え | **要** |
| `DELETE` | `/api/accounts/{accountId}` | 指定アカウントの個別ログアウト（最後の1件は `400` で拒否） | **要** |
| `GET` | `/api/folders` | メールフォルダー一覧の取得 | **要** |
| `GET` | `/api/folders/counts` | フォルダー別通数・未読通数の非同期直列取得 | **要** |
| `POST` | `/api/folders` | 新規フォルダーの作成 | **要** |
| `POST` | `/api/folders/rename` | フォルダーの名前変更 | **要** |
| `DELETE` | `/api/folders` | フォルダーの削除（メールが0件の場合のみ削除可能） | **要** |
| `POST` | `/api/folders/append-eml` | `.eml` ファイルの指定フォルダーへのアップロード（`APPEND`） | **要** |
| `GET` | `/api/messages` | メール一覧のページネーション取得 | **要** |
| `POST` | `/api/messages/stream` | メール一覧のストリーミング逐次取得（SSE / チャンク単位、`GET` も対応） | **要** |
| `GET` | `/api/messages/uids` | 指定フォルダーの全メール UID 一覧の取得 | **要** |
| `GET` | `/api/messages/{uid}` | 指定メールの詳細・本文・ドメイン認証情報の取得 | **要** |
| `GET` | `/api/messages/{uid}/eml` | 指定メールの生 `.eml` ファイルダウンロード | **要** |
| `GET` | `/api/messages/{uid}/attachments/{index}` | 指定メールの添付ファイル個別ダウンロード | **要** |
| `POST` | `/api/messages/{uid}/ai-analysis` | AI メール診断の実行（詳細は [AI_ANALYSIS_DESIGN.md](./AI_ANALYSIS_DESIGN.md)） | **要** |
| `GET` | `/api/messages/{uid}/ai-analysis/prompt` | AI メール診断のプロンプトプレビュー取得 | **要** |
| `POST` | `/api/messages/send` | メール送信（SMTPS 465 SSL、JSON / Multipart 添付対応、`Sent` 自動保存） | **要** |
| `POST` | `/api/messages/drafts` | 下書き保存・更新（`Drafts` フォルダーへ IMAP `APPEND`、JSON / Multipart 対応） | **要** |
| `POST` / `PATCH` | `/api/messages/batch-flagged` | メールのフラグ（Flagged / UI上は旗）一括更新（単数・複数共通） | **要** |
| `POST` / `PATCH` | `/api/messages/batch-seen` | メールの既読/未読（Seen）一括更新（単数・複数・`all: true` 対応） | **要** |
| `POST` | `/api/messages/batch-delete` | メールの削除（単一・複数一括共通、ごみ箱への移動） | **要** |
| `POST` | `/api/messages/batch-move` | 単一・複数メールの一括別フォルダーへの移動 | **要** |
| `POST` | `/api/messages/batch-dispatch` | メールの振り分け処理（単数・複数一括共通） | **要** |
| `GET` | `/api/sort-rules` | 振り分けルール一覧の取得 | **要** |
| `PUT` | `/api/sort-rules` | 振り分けルール一覧の保存・順序更新（最大50件） | **要** |
| `POST` | `/api/sort-rules/import-xml` | 独自の XML 形式の読み取り（保存はしない） | **要** |
| `GET` | `/api/sort-rules/export-xml` | 保存済みルールの独自の XML 形式エクスポート | **要** |
| `POST` | `/api/sort-rules/export-xml` | 指定ルール一覧の独自の XML 形式エクスポート | **要** |
| `POST` | `/api/sort-rules/test-chunk` | 編集中振り分けルールのドライランテスト（チャンク単位） | **要** |
| `GET` | `/api/domain-info` | ドメイン登録日・経過日数・新規取得判定の取得（RDAP / WHOIS） | **要** |
| `GET` | `/api/quota` | IMAP `QUOTA` によるメールボックス使用容量・上限取得 | **要** |
| `GET` | `/api/login-history` | ログイン中アカウントのログイン履歴取得（`cache.type` に応じたストア保持） | **要** |
| `GET` | `/api/oauth2/authorize/{providerId}` | OIDC 認可フローの開始（詳細は [OIDC_BFF_AUTH_FLOW.md](./OIDC_BFF_AUTH_FLOW.md)） | 不要 |
| `GET` | `/api/oauth2/callback/{providerId}` | OIDC 認可コールバック | 不要 |
| `POST` | `/api/oauth2/backchannel-logout/{providerId}` | IdP からの Back-Channel Logout 受信 | 不要 |

---

## 2.3 各 API の仕様

リクエスト・レスポンスの項目と型は [`frontend/openapi.json`](../frontend/openapi.json)（生成型は [`schema.d.ts`](../frontend/src/api/schema.d.ts)）を参照してください。ここには、型からは分からない動作・制約・値の意味だけを書きます。ステータスコードの共通仕様は [2.4](#24-エラーハンドリング仕様) にまとめ、各 API には固有の条件だけを書きます。

### 共通の規則

* **`folder` は必須**: サーバーは選択中のフォルダーを保持しないため、メールやフォルダーを対象とする API では対象フォルダーを毎回指定します。OpenAPI 上は任意に見えますが、未指定時は `400` です。UID はフォルダーごとに独立した番号（RFC 3501）なので、`uid` だけではメールを特定できません。クエリに付けるときは `encodeURIComponent` でエンコードします。
* **`uids`**: 1 件の操作でも配列（`[12345]`）で指定します。空配列・未指定は `400` です（`batch-seen` の `all: true` を除く）。1 リクエストの上限（削除・移動・振り分けは 100 件、フラグ・既読更新は 500 件または 1 ページ件数の大きい方、`test-chunk` は 250 件）を超えると `400` です。
* **`role`**: `INBOX` / `TRASH` / `SENT` / `DRAFTS` / `JUNK` / `ARCHIVE` / `OTHER`。RFC 6154 SPECIAL-USE 属性だけで判定します。誤判定を防ぐため、フォルダー名による判定はアーカイブと INBOX に限ります。
* **日時の形式**: メールの `sentDate` / `internalDate` / `receivedDate` は `yyyy/MM/dd HH:mm` 形式の文字列です。
* **`authResult`**: `overallStatus` は `PASS` / `WARNING` / `FAIL` / `NONE`。SPF などの `status` は `pass` / `fail` / `softfail` / `neutral` / `none` / `temperror` / `permerror` です。

### 死活監視: `GET /actuator/health`
* ロードバランサーやコンテナ基盤の監視パスとして使います。
* 内部構成を外部に見せないため、ステータスだけを返します（`management.endpoint.health.show-details=never`）。
* `MANAGEMENT_HEALTH_REDIS_ENABLED` は既定で `false` です。Redis の一時障害や未接続でアプリ全体が DOWN と判定されるのを防ぎます。

### 認証・アカウント
* **`GET /api/status`**: 未ログインでも `200` を返し、`loggedIn: false` とログイン画面に必要なサーバー一覧・設定を含めます。
* **`POST /api/login`**: IMAP サーバーへの接続・認証に成功したら、セッションにアカウントを追加してアクティブにします。
  * `serverId` は省略時または `default` で既定のサーバーを使います。設定にない ID は `400` です。
  * 認証失敗は `401`、試行回数の超過（アカウントまたは IP 単位）は `429`、IMAP 同時接続の上限到達は `503`（`Retry-After: 5`）です。
* **`GET /api/debug/info`**: 「IMAPメールについて」モーダル用です。`ROLE_MAIL_USER` または `ROLE_APP_USER` が必要で、パスワードや暗号鍵などの機密値は含みません。

### フォルダー
* **`GET /api/folders`**: 固定順序（受信箱・送信済み・下書き・ごみ箱など）に並べて返します。速度を優先し、通数（`messageCount` / `unreadCount`）は `null` です。直後に `GET /api/folders/counts` で補います。
* **`GET /api/folders/counts`**: IMAP 接続の枯渇を防ぐため、1 つの接続で各フォルダーの `STATUS` を 1 件ずつ直列に取得します。サーバー側で `uidNext` の前回値との差分から自身の移動・振り分け分を差し引いた新着件数を算出し、`recentCount` に格納して返します（初回ベースライン構築時は `0`）。通信切断による `uidNext` の先走りを防ぐため、JSON レスポンスの送信完了（`flushBuffer()`）後に状態をコミットします。定期ポーリング時は `background=true` を指定し、待機接続ミス時の新規接続をプールへ戻しません。
* **`POST /api/folders`**（作成）: システム予約名（`INBOX`、`Sent`、`Draft`、`Trash`、`Junk`、`Archive` と `imap.folder.archive-patterns` の指定名）と既存の名前は `400` です。
* **`POST /api/folders/rename`**: システム予約フォルダーの改名、予約名・既存名への改名は `400` です。完了時に関連キャッシュを破棄します。
* **`DELETE /api/folders`**: **メールが 1 件でも残っていれば `409` で拒否します。** 先にメールを移動・削除して空にします。システム予約フォルダーと存在しないフォルダーは `400` です。完了時に対象フォルダーのキャッシュを破棄します。
* **`POST /api/folders/append-eml`**: Multipart（`folder`, `file`）で受け取った `.eml` を IMAP `APPEND` で取り込みます。
* **`GET /api/quota`**: IMAP `QUOTA`（RFC 2087）の値を返します。非対応サーバーや取得失敗時はエラーにせず `supported: false` を返します。

### メール一覧: `GET /api/messages` / `POST /api/messages/stream`

毎回 IMAP サーバーから最新の UID 一覧と既読フラグを取得し、ヘッダーは UID 単位のキャッシュを再利用します。2 つの API は次のパラメータを共有します。

| パラメータ | 既定値 | 説明 |
| :--- | :---: | :--- |
| `page` | `1` | 1 から始まるページ番号 |
| `refresh` | `false` | `true` でキャッシュを使わず、IMAP サーバーからヘッダーを取り直す |
| `q` | - | 検索キーワード。IMAP `SEARCH` によりサーバー側で判定する |
| `target` | `header` | `header`: 題名・差出人のみ（高速） / `body`: 本文も含む（低速） |
| `condition` | `all` | `all`（`none` も可） / `starred`・`flagged`: フラグ付き / `unread` / `read`。キーワードなしでも単独で使える |
| `since` | `3m` | 検索期間の幅（`1m` / `3m` / `6m` / `1y` / `all`）。走査範囲を絞り、応答の遅延を防ぐ |
| `offset` | `0` | 検索期間を過去へずらす数（`1` で 1 つ前の期間） |
| `sort` | `arrival` | `arrival`: サーバー到着順 / `date`: 送信日時順 / `seq`: メッセージ番号順 |
| `prefetch` | `true` | 次ページのヘッダーを同じ接続で先読みしてキャッシュする |
| `cacheOnly` | `false` | `true` でキャッシュ済みのヘッダーだけを返し、IMAP からの取得を行わない |
| `chunkSize` | `10` | 1 チャンクの件数（`stream` のみ。0 以下は既定値 10、5〜1 ページ件数の範囲に丸める） |

* **1 ページの件数は `imap.fetch-size` で固定です。** DoS・メモリ枯渇を防ぐため、クライアントからは指定できません。
* **生ヘッダー全文（`rawAllHeaders`）は一覧に含めません。** 通信量と Redis のメモリ消費を抑えるためで、メール詳細 API で取得します。詳細画面のヘッダーをすぐに描画するための項目（題名・差出人・宛先・日時・認証結果）は一覧に含めます。
* **ページの切り出し**: 通常時はフォルダーの総通数からメッセージ番号の範囲を計算します。検索・絞り込み時は、`SEARCH` で得た UID を並べ替えてから切り出します。

#### ストリーミング（SSE）
* フロントエンドは `POST` で接続します。`GET` にも対応していますが、一部のリバースプロキシやトンネルは `GET` の応答を完了まで溜め込むためです。同じ理由で `Cache-Control: no-cache, no-transform` と `X-Accel-Buffering: no` を付け、各イベントにコメントパディングを加えます。
* IMAP 接続は 1 リクエストにつき 1 つです。全チャンクの送信完了またはクライアントの切断で、すぐに閉じます。

SSE のイベントは OpenAPI に現れないため、ここで定義します。

| イベント | 送信時期 | データ |
| :--- | :--- | :--- |
| `meta` | ページング情報とフォルダー通数の確定時（最初） | `MailPageMetaDto` |
| `chunk` | `chunkSize` 件の解析が終わるたび | `{ "chunkIndex": 0, "emails": [MailSummaryDto, ...] }` |
| `done` | 対象ページの全チャンク送信後 | `{ "status": "done", "totalLoaded": 50 }` |
| `prefetch` | `done` の後、次ページの先読み完了時 | `{ "emails": [MailSummaryDto, ...] }` |
| `error` | 未ログイン・例外の発生時 | `{ "error": "エラーメッセージ" }` |

`prefetch` のデータは、削除・移動・振り分けで表示件数が減ったときに、追加の IMAP 通信なしで一覧の末尾を補充するために使います。

### メール詳細: `GET /api/messages/{uid}`
* **未読メールを取得すると、IMAP サーバー上で既読（`\Seen`）になります。** 開封時に既読化 API を別途呼ぶ必要はありません。
* `htmlBody` はサニタイズ済みです。インライン画像（`cid:`）は Base64 の Data URI に変換して埋め込み、添付ファイル一覧からは除外します。
* レスポンス JSON を 1 行で先行フラッシュ（`Cache-Control: no-store, no-transform`, `X-Accel-Buffering: no`）してからフォルダーを閉じます（理由は [ARCHITECTURE.md 1.6](./ARCHITECTURE.md) を参照）。

### 添付ファイル・EML のダウンロード
* **`GET /api/messages/{uid}/attachments/{index}`**: `index` は 0 始まりで、詳細レスポンスの `attachments[].index` に対応します。存在しない番号は `404` です。日本語のファイル名が文字化けしないよう、`Content-Disposition` に RFC 6266 の `filename*=UTF-8''...` を付けます。
* **`GET /api/messages/{uid}/eml`**: メールを `message/rfc822` 形式で返します。

### フラグ・既読の一括更新
* **`batch-flagged` / `batch-seen`**: `POST` と `PATCH` の両方に対応します。`flagged` / `seen` の省略時の既定値は `false` です。
* **`batch-seen` の `all: true`**: フォルダー内の全メールを `STORE 1:*` で一括更新します。`uids` は不要で、レスポンスの `count` / `uids` も返しません。

### 削除・移動・振り分け

`batch-delete` / `batch-move` / `batch-dispatch` は、いずれも RFC 6851 `MOVE` を基盤とする共通のパイプラインです（設計は [ARCHITECTURE.md 1.9](./ARCHITECTURE.md)）。`MOVE` 非対応のサーバーはサポート対象外です。大量のメールは、クライアント側で 50 件ずつに分けて順に送ります。

* **`POST /api/messages/batch-delete`**: ごみ箱へ移動します。**元のフォルダーがごみ箱の場合は完全に消去します**（`\Deleted` + `UID EXPUNGE`）。消去するのは指定した UID だけです。UIDPLUS 非対応のサーバーでは、削除マークの付いた他のメールがあると中止します。
* **`POST /api/messages/batch-move`**: 送信済み・下書きは、移動元にも移動先にも指定できません（`400`）。`destUids` は、`COPYUID` 応答で得た移動先での新しい UID です。
* **`POST /api/messages/batch-dispatch`**: 振り分けルールに従って移動します。
  * ルールに合致しないメールは退避先（アーカイブ）へ移動します。
  * 移動先が現在のフォルダーと同じメールは移動せず、`SKIPPED` として数えます（移動したメールは `MOVED`）。
  * **ルールの読み込みに失敗した場合（Redis 障害など）は、1 通も移動せず `409` を返します。**
  * 送信済み・下書き・ごみ箱のメールは振り分けできません（`400`）。

### 送信・下書き保存
* **`POST /api/messages/send`** / **`POST /api/messages/drafts`**: 添付なしは `application/json`、添付ありは `multipart/form-data`（`payload` に `SendMailRequest` の JSON、`files` に添付ファイル）で送ります。
* **送信**: SMTPS（ポート 465）だけに対応し、IMAP と同じ資格情報で認証します。送信後、`\Sent` 属性のフォルダーへ `APPEND` で保存します。`draftUid` / `draftFolder` を指定すると、元の下書きを削除します。
* **送信できたが送信済みへの保存に失敗した場合**は、エラーにせず `success: true`、`savedToSent: false` とし、`warning` に理由を入れます。
* **下書き**: `\Drafts` 属性のフォルダーへ `\Draft` / `\Seen` フラグ付きで `APPEND` します。既存の下書きの更新時は、新しい下書きを保存してから古いものを削除します。

### ドメイン登録情報: `GET /api/domain-info`
* 国際ドメインは ICANN RDAP（`rdap.org`）、`.jp` は JPRS WHOIS（`whois.jprs.jp:43`）に照会します。
* `registrationDate` は照会先により、日付（`2000-03-03`）または日時（`2026-10-25T12:00:00Z`）の文字列です。
* `isNewlyRegistered` は、登録から 30 日以内のとき `true` です。

### 振り分けルール

アカウント（`serverId:username`）ごとに最大 50 件を管理します。

* **`PUT /api/sort-rules`**: 一覧全体を置き換えます。配列の順序がそのまま優先順位です。
  * 条件項目は `FROM_DOMAIN` / `FROM` / `TO_OR_CC` / `SUBJECT` です。1 ルール内での重複、`FROM_DOMAIN` と `FROM` の併用、空の条件・空文字列は禁止です。
  * `FROM_DOMAIN` は `From` ヘッダー全体への部分一致（`FROM`）による表示名偽装や別ドメイン部分文字列での誤一致を避けるための条件です。先頭の `@` / `.` と前後の空白を除いて小文字にし、`caseSensitive: false` に固定します（アドレスのドメイン完全一致または `.domain` 後方一致で判定）。
  * 移動先には、実在する選択可能なフォルダーだけを指定できます（送信済み・下書き・メールを保持できないフォルダーは不可）。無効なルール（`enabled: false`）に限り、空文字を許可します。
* **`POST /api/sort-rules/import-xml`**: Multipart（`file`）で受け取った XML を検証し、ルールの一覧に変換して返します。**保存はしません。** 確定するには、返された一覧を `PUT /api/sort-rules` で送ります。
  * 独自の XML 形式で、構造は `<wmsieve><filter><condition active="true|false" do="..."><term border="include|domain" casematch="..." target="...">...</term></condition></filter></wmsieve>` です。
  * 文字コードは XML 宣言から判別します（`UTF-8` / `EUC-JP` / `Shift_JIS` など。XXE 対策済み）。
  * `<id>`、`<name>`、`<filter active="...">` は無視し、`<condition active="...">` を `enabled` として取り込みます（省略時は `true`）。
  * `target="from"` かつ `border="domain"` は `FROM_DOMAIN` になります。`from` 以外の `border="domain"` はエラーです。
  * `do` が存在しないフォルダーや送信済み・下書きの場合はエラーにせず、`targetFolder: ""` の無効なルールとして取り込みます。
  * 非対応の `border`、不正な `active`、条件項目の重複（`FROM` と `FROM_DOMAIN` の併用を含む）、50 件超過、有効なルールの空の `do`、構文エラーは `400` です。
* **`/api/sort-rules/export-xml`**: `GET` は保存済みのルール、`POST` は送られた編集中のルールを検証して、XML（`UTF-8`, `standalone="yes"`）で返します。
* **`POST /api/sort-rules/test-chunk`**: 未保存のルールを上から順に評価し、**メールを移動せずに**結果だけを返します。1 リクエストの上限は `uids` 最大 250 件・`rules` 最大 50 件（超過時は `400`）です。サンプルは項目ごとに最大 5 件です。ヘッダーはキャッシュを優先し、未取得分だけ IMAP から取得します。
  * フロントエンドは応答性と往復回数のバランスから UID を **100 件ずつ** 送ります。キャッシュが全件ヒットする場合でもチャンクごとに HTTP 往復と IMAP のフォルダー選択・`UIDVALIDITY` 確認が発生するため（待機接続を再利用できない場合は接続・ログインも加わる）、チャンクを小さくし過ぎると全体完了が遅くなります。

### ログイン履歴: `GET /api/login-history`
* `ROLE_MAIL_USER` または `ROLE_APP_USER` で利用でき、アクティブなメールアカウントと OIDC アプリログイン（`app:{userId}`）の履歴（成功・失敗）を `cache.type` に応じたストア（インメモリ / Redis ZSET）から新しい順に返します。
* 複数のタブで別のアカウントを使う場合に備え、フロントエンドは対象を `X-Account-Id` ヘッダーで指定します。
* `timestamp` は UNIX 時刻（ミリ秒）です。レスポンスには `Cache-Control: no-store` を付けます。

---

## 2.4 エラーハンドリング仕様

| HTTP ステータス | 発生契機 | レスポンス形式 |
| :---: | :--- | :--- |
| **`400 Bad Request`** | 必須パラメータ不足・不正なリクエスト（例: 最後のアカウント削除、不正なフォルダー名） | `{"error": "..."}` |
| **`401 Unauthorized`** | 未ログイン状態での保護 API へのアクセス、メールアカウント未接続（`ROLE_APP_USER` のみ）でのメール API へのアクセス、または認証失敗 | `{"error": "ログインが必要です"}` |
| **`403 Forbidden`** | 状態変更 API での `Origin` 検証失敗（`SameOriginRequestFilter`。`Origin` のないリクエストは対象外とし、`SameSite` Cookie と併用） | `{"error": "..."}` |
| **`404 Not Found`** | 対象のリソースが存在しない（例: 存在しない添付ファイル番号） | `{"error": "..."}` |
| **`409 Conflict`** | 状態競合（例: メールが残存するフォルダーの削除、`IllegalStateException`）、振り分けルールの読み込み失敗 | `{"error": "..."}` |
| **`429 Too Many Requests`** | ログイン試行回数の上限超過（`LoginRateLimiter`） | `{"error": "..."}` |
| **`500 Internal Server Error`** | メール解析・IMAP 内部処理の異常（`MailClientException` 等） | `{"error": "..."}`（想定外例外は `{"error": "予期しないエラーが発生しました"}`） |
| **`502 Bad Gateway`** | ログイン時の IMAP サーバー接続不能・タイムアウト | `{"error": "IMAPサーバー接続エラー: ..."}` |
| **`503 Service Unavailable`** | IMAP 同時接続上限到達（`MailBusyException`、`Retry-After: 5`）、または認証サーバーの一時的な障害でアクセストークンを更新できない（`Retry-After: 30`） | `{"error": "..."}` |

