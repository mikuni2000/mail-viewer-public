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
  * **許可オリジン運用ルール**:
    * 開発時・ローカル検証時も含め、ポート番号の過剰なワイルドカード（`http://localhost:*`、`http://127.0.0.1:*`）は脆弱性（他ローカルプロセスからの悪意あるクロスオリジンリクエストリスク）を避けるため排除します。
    * **本番運用時**: 必ず環境変数 `CORS_ALLOWED_ORIGINS` に信頼できる正規オリジン（例: `https://mail.example.com,capacitor://localhost`）のみを限定指定します。
    * **`*` の扱い**: スキーム・ホスト・ポートのうち、書かれた部分の中だけに一致します。IP アドレスでは数字とピリオドだけに一致します（例: `http://192.168.1.*:8080`）。
    * 既定値は `application.properties` の `cors.allowed-origin-patterns` を参照してください。

---

## 2.2 API の全体像

すべてのエンドポイントは [`frontend/openapi.json`](../frontend/openapi.json) を参照してください（死活監視の `/actuator/health` を除く）。

| 分類 | できること |
| :--- | :--- |
| 認証・アカウント | ログイン状態の確認、ログイン、アカウントの追加・切り替え、ログアウト、ログイン履歴 |
| OIDC（`/api/oauth2/**`） | IdP でのログインと、IdP からのログアウト通知の受信（詳細は [OIDC_BFF_AUTH_FLOW.md](./OIDC_BFF_AUTH_FLOW.md)） |
| フォルダー | 一覧・通数・容量の取得、作成・改名・削除、`.eml` の取り込み |
| メールの閲覧 | 一覧・検索（一括またはストリーミング）、詳細、添付ファイルと `.eml` のダウンロード |
| メールの操作 | フラグ・既読の更新、削除・移動・振り分け（1 件でも複数でも同じ API を使う） |
| 送信 | メールの送信、下書きの保存 |
| 振り分け設定 | 取得・保存、XML の読み取り・書き出し、フォルダー内の差出人の集計 |
| 補助 | AI メール診断（詳細は [AI_ANALYSIS_DESIGN.md](./AI_ANALYSIS_DESIGN.md)）、ドメイン登録情報、サーバー設定の確認 |

ログインなしで使えるのは、死活監視、ログイン状態の確認、ログイン・ログアウト、OIDC の各 API だけです。

---

## 2.3 各 API の仕様

リクエスト・レスポンスの項目と型は [`frontend/openapi.json`](../frontend/openapi.json)（生成型は [`schema.d.ts`](../frontend/src/api/schema.d.ts)）を参照してください。ここには、型からは分からない動作・制約・値の意味だけを書きます。ステータスコードの共通仕様は [2.4](#24-エラーハンドリング仕様) にまとめ、各 API には固有の条件だけを書きます。

### 共通の規則

* **`folder` は必須**: サーバーは選択中のフォルダーを保持しないため、メールやフォルダーを対象とする API では対象フォルダーを毎回指定します。OpenAPI 上は任意に見えますが、未指定時は `400` です。UID はフォルダーごとに独立した番号（RFC 3501）なので、`uid` だけではメールを特定できません。クエリに付けるときは `encodeURIComponent` でエンコードします。
* **`uids`**: 1 件の操作でも配列（`[12345]`）で指定します。空配列・未指定は `400` です（`batch-seen` の `all: true` を除く）。1 リクエストの上限（削除・移動・振り分け・差出人の集計は 100 件、フラグ・既読更新は 500 件または 1 ページ件数の大きい方）を超えると `400` です。
* **`role`**: RFC 6154 SPECIAL-USE 属性だけで判定します。誤判定を防ぐため、フォルダー名による判定はアーカイブと INBOX に限ります。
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
* **`DELETE /api/accounts/{accountId}`**: 最後の 1 件は `400` で拒否します。すべて外すときは `POST /api/logout` を使います。
* **`GET /api/debug/info`**: 「アプリケーション情報」モーダル用です。`ROLE_MAIL_USER` または `ROLE_APP_USER` が必要で、パスワードや暗号鍵などの機密値は含みません。

### フォルダー
* **`GET /api/folders`**: 固定順序（受信箱・送信済み・下書き・ごみ箱など）に並べて返します。速度を優先し、通数（`messageCount` / `unreadCount`）は `null` です。直後に `GET /api/folders/counts` で補います。
* **`GET /api/folders/counts`**: IMAP 接続の枯渇を防ぐため、1 つの接続で各フォルダーの `STATUS` を 1 件ずつ直列に取得します。受信箱の `recentCount` には、前回の確認より後に届いた未読の件数を入れます（初回は `0`）。未読の問い合わせは、受信箱の `uidNext` が進み、未読もあるときだけ行います。見逃しを防ぐため、確認済みの位置は JSON レスポンスの送信完了（`flushBuffer()`）後に進め、判定に失敗したときは進めません。定期ポーリング時は `background=true` を指定し、待機接続ミス時の新規接続をプールへ戻しません。
* **`POST /api/folders`**（作成）: システム予約名（`INBOX`、`Sent`、`Draft`、`Trash`、`Junk`、`Archive` と `imap.folder.archive-patterns` の指定名）と既存の名前は `400` です。
* **`POST /api/folders/rename`**: システム予約フォルダーの改名、予約名・既存名への改名は `400` です。完了時に関連キャッシュを破棄します。
* **`DELETE /api/folders`**: **メールが 1 件でも残っていれば `409` で拒否します。** 先にメールを移動・削除して空にします。システム予約フォルダーと存在しないフォルダーは `400` です。完了時に対象フォルダーのキャッシュを破棄します。
* **`POST /api/folders/append-eml`**: Multipart（`folder`, `file`）で受け取った `.eml` を IMAP `APPEND` で取り込みます。
* **`GET /api/quota`**: IMAP `QUOTA`（RFC 2087）の値を返します。非対応サーバーや取得失敗時はエラーにせず `supported: false` を返します。

### メール一覧: `GET /api/messages` / `POST /api/messages/stream`

毎回 IMAP サーバーから最新の UID 一覧と既読フラグを取得し、ヘッダーは UID 単位のキャッシュを再利用します。2 つの API は次のパラメータを共有します（既定値は `openapi.json` を参照）。

| パラメータ | 値の意味 |
| :--- | :--- |
| `page` | 1 から始まるページ番号 |
| `refresh` | `true` でキャッシュを使わず、IMAP サーバーからヘッダーを取り直す |
| `q` | 検索キーワード。IMAP `SEARCH` によりサーバー側で判定する |
| `target` | `header`: 題名・差出人のみ（高速） / `body`: 本文も含む（低速） |
| `condition` | `all`（`none` も可） / `starred`・`flagged`: フラグ付き / `unread` / `read`。キーワードなしでも単独で使える |
| `since` | 検索期間の幅（`1m` / `3m` / `6m` / `1y` / `all`）。走査範囲を絞り、応答の遅延を防ぐ |
| `offset` | 検索期間を過去へずらす数（`1` で 1 つ前の期間） |
| `sort` | `arrival`: サーバー到着順 / `date`: 送信日時順 / `seq`: メッセージ番号順 |
| `prefetch` | 次ページのヘッダーを同じ接続で先読みしてキャッシュする |
| `cacheOnly` | `true` でキャッシュ済みのヘッダーだけを返し、IMAP からの取得を行わない |
| `chunkSize` | 1 チャンクの件数（`stream` のみ。0 以下は既定値 10、5〜1 ページ件数の範囲に丸める） |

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

* **`POST /api/messages/batch-delete`**: ごみ箱へ移動します。**元のフォルダーがごみ箱の場合は `400` で拒否します。** 受信したメールを完全に消す手段は用意していません。
* **`POST /api/messages/batch-move`**: 送信済み・下書きは移動元に指定できません。移動先にも指定できませんが、誤削除を復元できるよう、ごみ箱から送信済みへの移動だけは許可します（それ以外は `400`）。`destUids` は、`COPYUID` 応答で得た移動先での新しい UID です。
* **`POST /api/messages/batch-dispatch`**: 差出人の設定に従って移動します（判定の順序は[振り分け設定](#振り分け設定)を参照）。
  * 当てはまる設定がないメールは、アーカイブへ移動します。
  * フラグ付きのメールは、`includeFlagged: true` のときだけ移動します。指定を忘れたときに、大事なメールが各フォルダーに散らばったり、ごみ箱の自動削除で消えたりしないようにするためです。画面からは、利用者の選択を常に明示して送ります。
  * 移動先のフォルダーがなければ作成します。
  * 移動しなかったメールは `SKIPPED`、移動したメールは `MOVED` とします。移動しなかった理由ごとの件数は `skipReasons` に入れます。
  * **設定の読み込みに失敗した場合（Redis 障害など）は、1 通も移動せず `409` を返します。**
  * 送信済み・下書き・ごみ箱のメールは振り分けできません（`400`）。

### 送信・下書き保存
* **`POST /api/messages/send`** / **`POST /api/messages/drafts`**: 添付なしは `application/json`、添付ありは `multipart/form-data`（`payload` に `SendMailRequest` の JSON、`files` に添付ファイル）で送ります。
* **送信**: SMTPS（ポート 465）だけに対応し、IMAP と同じ資格情報で認証します。送信後、`\Sent` 属性のフォルダーへ `APPEND` で保存します。`draftUid` / `draftFolder` を指定すると、控えを保存できたときだけ元の下書きを削除します。
* **送信できたが送信済みへ保存できなかった場合**は、エラーにせず `success: true`、`savedToSent: false` とし、`warning` に理由を入れます。送信した内容が手元に残るよう、元の下書きは削除しません。
* **下書き**: `\Drafts` 属性のフォルダーへ `\Draft` / `\Seen` フラグ付きで `APPEND` します。既存の下書きの更新時は、新しい下書きを保存してから古いものを削除します。

### ドメイン登録情報: `GET /api/domain-info`
* 国際ドメインは ICANN RDAP（`rdap.org`）、`.jp` は JPRS WHOIS（`whois.jprs.jp:43`）に照会します。
* `registrationDate` は照会先により、日付（`2000-03-03`）または日時（`2026-10-25T12:00:00Z`）の文字列です。
* `isNewlyRegistered` は、登録から 30 日以内のとき `true` です。

### 振り分け設定

差出人ごとの振り分け先を、アカウント（`serverId:username`）ごとに最大 300 件管理します。

* **差出人（`value`）**: `@` があればメールアドレス（完全一致）、なければドメイン（配下のドメインもすべて含む）として扱います。どの階層のドメインにも設定できます。
* **判定の順序**: アドレス、そのドメイン、1 つ上のドメインの順に調べ、最初に見つかった設定を使います。**細かい設定が優先されるため、配列の順序に意味はありません。** 判定に使うのは `From` のアドレスだけです。偽装できる表示名は使いません。
* **`PUT /api/sort-rules`**: 一覧全体を置き換えます。差出人は小文字にそろえ、重複は `400` です。振り分け先には、実在してメールを保持できるフォルダーだけを指定できます（送信済み・下書きは不可）。
* **`POST /api/sort-rules/import-xml`**: Multipart（`file`）で受け取った XML を検証し、設定の一覧に変換して返します。**保存はしません。** 確定するには、返された一覧を `PUT /api/sort-rules` で送ります。
  * 読み込めるのは、`export-xml` で書き出した形式だけです。
  * 振り分け先のフォルダーを使えない設定はエラーにせず、取り込まなかった差出人として `skippedValues` で返します。
* **`/api/sort-rules/export-xml`**: `GET` は保存済みの設定、`POST` は送られた編集中の設定を検証して、XML で返します。
* **`POST /api/sort-rules/senders`**: 指定したメールの差出人を、アドレスごとに数えます。**メールは移動しません。** ヘッダーは一覧表示と同じキャッシュを使い、未取得分だけ IMAP から取得して残します。そのため 2 回目以降は速くなります。

### ログイン履歴: `GET /api/login-history`
* `ROLE_MAIL_USER` または `ROLE_APP_USER` で利用でき、アクティブなメールアカウントと OIDC アプリログイン（`app:{userId}`）の履歴（成功・失敗）を `cache.type` に応じたストア（インメモリ / Redis ZSET）から新しい順に返します。
* 複数のタブで別のアカウントを使う場合に備え、フロントエンドは対象を `X-Account-Id` ヘッダーで指定します。
* `timestamp` は UNIX 時刻（ミリ秒）です。レスポンスには `Cache-Control: no-store` を付けます。

---

## 2.4 エラーハンドリング仕様

エラーはすべて `{"error": "メッセージ"}` の形で返します。想定外の例外では、内部の情報を漏らさないよう固定の文言だけを返します。

| HTTP ステータス | 発生契機 |
| :---: | :--- |
| **`400 Bad Request`** | 必須パラメータ不足・不正なリクエスト（例: 最後のアカウント削除、不正なフォルダー名） |
| **`401 Unauthorized`** | 未ログイン状態での保護 API へのアクセス、メールアカウント未接続（`ROLE_APP_USER` のみ）でのメール API へのアクセス、または認証失敗 |
| **`403 Forbidden`** | 状態変更 API での `Origin` 検証失敗（`SameOriginRequestFilter`。`Origin` のないリクエストは対象外とし、`SameSite` Cookie と併用） |
| **`404 Not Found`** | 対象のリソースが存在しない（例: 存在しない添付ファイル番号） |
| **`409 Conflict`** | 状態競合（例: メールが残存するフォルダーの削除、`IllegalStateException`）、振り分け設定の読み込み失敗 |
| **`429 Too Many Requests`** | ログイン試行回数の上限超過（`LoginRateLimiter`） |
| **`500 Internal Server Error`** | メール解析・IMAP 内部処理の異常（`MailClientException` 等） |
| **`502 Bad Gateway`** | ログイン時の IMAP サーバー接続不能・タイムアウト |
| **`503 Service Unavailable`** | IMAP 同時接続上限到達（`MailBusyException`、`Retry-After: 5`）、または認証サーバーの一時的な障害でアクセストークンを更新できない（`Retry-After: 30`） |

