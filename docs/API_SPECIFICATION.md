# 2. REST API 仕様書 (API_SPECIFICATION.md)

## 2.1 共通仕様

* **ベース URL**: `/api` (業務 API) / `/actuator` (死活監視・管理エンドポイント)
* **認証方式**: Cookie ベースの `HttpSession`（`AUTH_USER`, `AUTH_PASS` 等）
  * `server.servlet.session.timeout=${SESSION_TIMEOUT:6h}`（アイドル維持: 6時間）
  * `app.session.max-lifetime=${APP_SESSION_MAX_LIFETIME:24h}`（絶対有効期限: 最長24時間）
  * `server.servlet.session.cookie.max-age=${SESSION_COOKIE_MAX_AGE:24h}`（Cookie 保持期限: 24時間）
  * `server.servlet.session.cookie.http-only=${SESSION_COOKIE_HTTP_ONLY:true}`（XSS防止）
  * `server.servlet.session.cookie.same-site=${SESSION_COOKIE_SAME_SITE:lax}`（CSRF防止）
  * `server.servlet.session.cookie.secure=${SESSION_COOKIE_SECURE:false}`（本番HTTPS環境でTrue適用可能）
* **データフォーマット**: JSON (`Content-Type: application/json`)
* **文字コード**: UTF-8
* **OpenAPI 3.1 スキーマ（Single Source of Truth）**:
  * `springdoc-openapi` により全コントローラーから OpenAPI 3.1 仕様書（[`frontend/openapi.json`](../frontend/openapi.json)）を自動生成（`gradle generateOpenApiSpec`）し、フロントエンドは `npm run generate:api`（`openapi-typescript`）で `frontend/src/api/schema.d.ts` を生成して `openapi-fetch` で型安全に通信します。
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
    * デフォルト値: `http://localhost:5173,http://localhost:3000,http://localhost:8080,http://192.168.1.*:8080,capacitor://localhost,ionic://localhost`

---

## 2.2 エンドポイント一覧

| メソッド | パス | 概要 | 認証 |
| :--- | :--- | :--- | :---: |
| `GET` | `/actuator/health` | 死活監視・ヘルスチェック（ロードバランサー / コンテナ基盤用） | 不要 |
| `GET` | `/actuator/info` | アプリケーション基本情報 | 不要 |
| `GET` | `/api/status` | 現在のログイン状態・利用可能サーバー・アカウント一覧の確認 | 不要 |
| `GET` | `/api/debug/info` | 非機密のサーバー設定・環境変数一覧の取得（「IMAPメールについて」用） | **要** |
| `POST` | `/api/login` | ログイン・アカウント追加（IMAP認証テスト ＆ セッション確立） | 不要 |
| `POST` | `/api/logout` | 全アカウント一括ログアウト（セッション破棄） | 要 |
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
| `GET` | `/api/messages/{uid}` | 指定メールの詳細・本文・ドメイン認証情報の取得 | **要** |
| `GET` | `/api/messages/{uid}/eml` | 指定メールの生 `.eml` ファイルダウンロード | **要** |
| `GET` | `/api/messages/{uid}/attachments/{index}` | 指定メールの添付ファイル個別ダウンロード | **要** |
| `POST` | `/api/messages/send` | メール送信（SMTPS 465 SSL、JSON / Multipart 添付対応、`Sent` 自動保存） | **要** |
| `POST` | `/api/messages/drafts` | 下書き保存・更新（`Drafts` フォルダーへ IMAP `APPEND`、JSON / Multipart 対応） | **要** |
| `POST` / `PATCH` | `/api/messages/batch-flagged` | メールのフラグ（Flagged / UI上は旗）一括更新（単数・複数共通） | **要** |
| `POST` / `PATCH` | `/api/messages/batch-seen` | メールの既読/未読（Seen）一括更新（単数・複数・`all: true` 対応） | **要** |
| `POST` | `/api/messages/batch-delete` | メールの削除（単一・複数一括共通、ごみ箱への移動） | **要** |
| `POST` | `/api/messages/batch-move` | 単一・複数メールの一括別フォルダーへの移動 | **要** |
| `POST` | `/api/messages/batch-dispatch` | メールの振り分け処理（単数・複数一括共通） | **要** |
| `GET` | `/api/sort-rules` | 振り分けルール一覧の取得 | **要** |
| `PUT` | `/api/sort-rules` | 振り分けルール一覧の保存・順序更新（最大50件） | **要** |
| `POST` | `/api/sort-rules/import-xml` | `<wmsieve>` 形式 XML からのルール一括上書きインポート | **要** |
| `GET` | `/api/sort-rules/export-xml` | 保存済みルールの `<wmsieve>` 形式 XML エクスポート | **要** |
| `POST` | `/api/sort-rules/export-xml` | 指定ルール一覧の `<wmsieve>` 形式 XML エクスポート | **要** |
| `POST` | `/api/sort-rules/test-chunk` | 編集中振り分けルールのドライランテスト（チャンク単位） | **要** |
| `GET` | `/api/domain-info` | ドメイン登録日・経過日数・新規取得判定の取得（RDAP / WHOIS） | **要** |
| `GET` | `/api/quota` | IMAP `QUOTA` によるメールボックス使用容量・上限取得 | **要** |
| `GET` | `/api/login-history` | ログイン中アカウントのログイン履歴取得（Redis ZSET / TTL 90日） | **要** |

---

## 2.3 各 API 仕様詳細

### 1. 死活監視・ヘルスチェック: `GET /actuator/health`
Spring Boot Actuator によるアプリケーションの生存確認エンドポイントです。ロードバランサーのターゲットグループヘルスチェックやコンテナ基盤の死活監視パスとして利用されます。

#### レスポンス例 (`200 OK`)
```json
{
  "status": "UP"
}
```
* **監視設定のポイント**:
  * `management.endpoint.health.show-details=never` により、外部へ内部コンポーネント詳細を漏洩させずステータスのみを返却。
  * `management.health.redis.enabled=${MANAGEMENT_HEALTH_REDIS_ENABLED:false}` により、外部 Redis 未接続環境（ローカル開発や Redis 単体の一時障害時）でもアプリ全体のヘルスチェックが DOWN とならず UP を維持。

---

### 2. 認証状態確認: `GET /api/status`
現在のセッションがログイン中であるか、および利用可能なサーバー・アカウント・設定情報を返却します。

#### レスポンス例
* **ログイン中 (`200 OK`)**:
  ```json
  {
    "loggedIn": true,
    "username": "user@example.com",
    "activeAccountId": "corporate:user@example.com",
    "serverId": "corporate",
    "accounts": [
      { "id": "corporate:user@example.com", "serverId": "corporate", "username": "user@example.com" }
    ],
    "servers": [
      { "id": "corporate", "label": "会社メール", "host": "imap.example.com" }
    ],
    "dmarcSupportDate": "",
    "archiveFolderPatterns": "Archive,アーカイブ",
    "folderPatterns": {
      "archive": "Archive,アーカイブ"
    }
  }
  ```
* **未ログイン (`200 OK`)**:
  ```json
  {
    "loggedIn": false,
    "servers": [
      { "id": "corporate", "label": "会社メール", "host": "imap.example.com" }
    ],
    "dmarcSupportDate": "",
    "archiveFolderPatterns": "Archive,アーカイブ",
    "folderPatterns": {
      "archive": "Archive,アーカイブ"
    }
  }
  ```

---

### 2.2 デバッグ・環境変数一覧取得: `GET /api/debug/info`
「IMAPメールについて」モーダル向けに、非機密のサーバー設定および環境変数一覧を返却します（**要認証**: `ROLE_MAIL_USER` または `ROLE_APP_USER`）。パスワードや暗号鍵等の機密値は含みません。

---

### 3. ログイン: `POST /api/login`
入力されたサーバーID・ユーザー名・パスワードを用いて IMAP サーバーへの接続・認証テストを行い、成功時にセッションへアカウントを追加してアクティブ化します。

#### リクエストボディ
```json
{
  "serverId": "corporate",
  "username": "user@example.com",
  "password": "your-app-password"
}
```
* **`serverId`** (string, 任意): 接続先サーバーID。省略時はデフォルトサーバーを使用。

#### レスポンス例
* **成功 (`200 OK`)**:
  ```json
  {
    "success": true,
    "accountId": "corporate:user@example.com",
    "serverId": "corporate",
    "username": "user@example.com",
    "accounts": [
      { "id": "corporate:user@example.com", "serverId": "corporate", "username": "user@example.com" }
    ]
  }
  ```
* **認証失敗 (`401 Unauthorized`)**:
  ```json
  {
    "error": "認証に失敗しました。ユーザー名またはパスワードをご確認ください: [AUTHENTICATIONFAILED] ..."
  }
  ```
* **試行回数超過 (`429 Too Many Requests`)**: レート制限（アカウントまたはIP上限）到達時
* **同時接続上限到達 (`503 Service Unavailable`)**: `MailBusyException` 発生時（`Retry-After: 5`）

---

### 4. ログアウト: `POST /api/logout`
サーバー側のセッションを破棄します。

#### レスポンス例 (`200 OK`)
```json
{
  "success": true
}
```

---

### 5. フォルダー一覧取得: `GET /api/folders`
IMAP サーバー上の全フォルダー一覧を高速取得します（受信箱、送信済み、下書き、ごみ箱等の固定順序に自動ソート）。
各フォルダーには **RFC 6154 (IMAP SPECIAL-USE Extension) 属性（安全のためアーカイブ・INBOX 以外はフォルダー名フォールバックを廃止し属性のみで厳格判定）** により決定された `role`（`INBOX`, `TRASH`, `SENT`, `DRAFTS`, `JUNK`, `ARCHIVE`, `OTHER`）が付与されます。
初回一覧取得時は速度優先のため `messageCount` / `unreadCount` は `null` となり、直後に非同期で呼び出される `GET /api/folders/counts` にて補完されます。

#### レスポンス例 (`200 OK`)
```json
[
  {
    "fullName": "INBOX",
    "name": "INBOX",
    "holdsMessages": true,
    "messageCount": null,
    "unreadCount": null,
    "uidNext": null,
    "role": "INBOX"
  },
  {
    "fullName": "Archive",
    "name": "Archive",
    "holdsMessages": true,
    "messageCount": null,
    "unreadCount": null,
    "uidNext": null,
    "role": "ARCHIVE"
  },
  {
    "fullName": "Sent",
    "name": "Sent",
    "holdsMessages": true,
    "messageCount": null,
    "unreadCount": null,
    "uidNext": null,
    "role": "SENT"
  },
  {
    "fullName": "Trash",
    "name": "Trash",
    "holdsMessages": true,
    "messageCount": null,
    "unreadCount": null,
    "uidNext": null,
    "role": "TRASH"
  }
]
```

---

### 5.2 フォルダー別通数・未読通数・UIDNEXT取得（非同期・直列処理）: `GET /api/folders/counts`
各フォルダーの総メール通数（`messageCount`）、未読通数（`unreadCount`）、新着検知用の次回採番UID（`uidNext`）、初回ログイン時新着検知用の `\Recent` 件数（`recentCount`）、および `role`（`INBOX`, `TRASH`, `SENT`, `DRAFTS`, `JUNK`, `ARCHIVE`, `OTHER`）を取得します。
IMAP 接続の枯渇を防ぐため、1つの IMAP `Store` 接続上で各フォルダーに対して `STATUS`（`getMessageCount()` / `getUnreadMessageCount()` / `getNewMessageCount()` / `getUIDNext()`）を **1件ずつ直列処理** で実行して返却します。

#### レスポンス例 (`200 OK`)
```json
[
  {
    "fullName": "INBOX",
    "name": "INBOX",
    "holdsMessages": true,
    "messageCount": 125,
    "unreadCount": 3,
    "uidNext": 1051,
    "recentCount": 2,
    "role": "INBOX"
  },
  {
    "fullName": "Sent",
    "name": "Sent",
    "holdsMessages": true,
    "messageCount": 42,
    "unreadCount": 0,
    "uidNext": 320,
    "recentCount": 0,
    "role": "SENT"
  }
]
```

---

### 5.3 新規フォルダー作成: `POST /api/folders`
新しいメールフォルダー（メール格納可能フォルダー: `HOLDS_MESSAGES`）を作成します。
システム予約フォルダーと同じ名前（`INBOX`, `Sent`, `Draft`, `Trash`, `Junk`, `Archive` 等、`imap.folder.archive-patterns` 指定名）や既存のフォルダー名は指定できません。

#### リクエストボディ (JSON)
```json
{
  "name": "仕事"
}
```

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "name": "仕事"
}
```

#### エラーレスポンス
* **`400 Bad Request`**: フォルダー名が空、システム予約フォルダー名と重複、または既に同名フォルダーが存在する場合
* **`401 Unauthorized`**: 未ログイン時
* **`500 Internal Server Error`**: IMAP サーバーでの作成失敗時

---

### 5.4 フォルダー名前変更: `POST /api/folders/rename`
既存の一般フォルダーの名前を変更します。
システム予約フォルダーの名前変更や、変更先をシステム予約フォルダー名にすることはできません。変更完了時に関連キャッシュは自動的にクリアされます。

#### リクエストボディ (JSON)
```json
{
  "oldName": "仕事",
  "newName": "ビジネス"
}
```

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "oldName": "仕事",
  "newName": "ビジネス"
}
```

#### エラーレスポンス
* **`400 Bad Request`**: フォルダー名が未指定、システムフォルダーの変更、変更先がシステム予約名、または変更先フォルダーが既に存在する場合
* **`401 Unauthorized`**: 未ログイン時
* **`500 Internal Server Error`**: IMAP サーバーでの名前変更失敗時

---

### 5.5 フォルダー削除: `DELETE /api/folders`
不要になった一般フォルダーを削除します。
**フォルダー内にメールが1件でも残っている間は削除できません（`409 Conflict` が返却されます）。** 先に中身のメールをごみ箱または別フォルダーへ移動して空にする必要があります。
また、システム予約フォルダーは削除できません。削除完了時に当該フォルダーのキャッシュは自動破棄されます。

#### クエリパラメータ
| パラメータ | 型 | 必須 | 説明 |
| :--- | :---: | :---: | :--- |
| `folder` | string | **必須** | 削除対象のフォルダー名（URLエンコード必須） |

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "folder": "仕事"
}
```

#### エラーレスポンス
* **`400 Bad Request`**: フォルダー名未指定、システムフォルダーの指定、またはフォルダーが存在しない場合
* **`409 Conflict`**: **フォルダー内にメールが存在する場合（削除拒絶）**
  ```json
  {
    "error": "フォルダー内にメールが存在するため削除できません（3件）。先にメールを移動または削除してください。"
  }
  ```
* **`401 Unauthorized`**: 未ログイン時
* **`500 Internal Server Error`**: IMAP サーバーでの削除失敗時

---

### 6. メール一覧取得: `GET /api/messages`
指定したフォルダのメールサマリーを、最新順・ページネーション付きで取得します。
毎回 IMAP サーバーから最新の UID 一覧と既読フラグを取得し、すでにキャッシュされたメールヘッダー情報は UID 単位で再利用することで、新着メールを即座に反映しつつ高速なレスポンスを実現します。

> [!NOTE]
> **ページネーション計算仕様（通常時 vs 検索・絞り込み時）**:
> * **通常時**: フォルダー内の総通数（`totalMessages`）に基づき、降順連番スライス（`offset = (page - 1) * size`、`end = totalMessages - offset`、`start = Math.max(1, end - size + 1)`）で高速取得します。
> * **検索・絞り込み時**: IMAP `SEARCH` コマンドで合致した離散的な UID 配列（`searchResults`）を取得し、指定ソート順序に従って配列をページングスライス（`start = (page - 1) * size`、`end = Math.min(start + size, totalMatches)`）した上で、対象 UID のヘッダーを取得・組み立てます。
> 
> **一覧レスポンス（`MailSummaryDto`）の軽量化方針**:
> ペイロードサイズと Redis メモリ消費量を劇的に削減するため、生ヘッダー全文（`rawAllHeaders`）は一覧レスポンスから除外され、メール詳細 API（`GET /api/messages/{uid}`）でのオンデマンド取得となります。件名・差出人構造体（`FromHeaderDto`）・宛先（`to`）・Cc・Bcc・日時・DMARC認証バッジ（`authResult`）は一覧に含まれるため、メール選択時の 0ms プリレンダリング体験は維持されます。

#### クエリパラメータ
| パラメータ | 型 | 必須 | デフォルト値 | 説明 |
| :--- | :---: | :---: | :---: | :--- |
| `folder` | string | **必須** | - | 取得対象のフォルダ名（完全ステートレス設計のため必須。未指定時は `400 Bad Request`。日本語や特殊文字を含む可能性があるため、URL付与時は必ずURLエンコード `encodeURIComponent` 必須） |
| `page` | int | 任意 | `1` | ページ番号（1から開始） |
| `size` | int | 廃止 | `50` | **サーバー側 `imap.fetch-size` 固定**（DoS/OOM対策のためクライアントからの指定は受け付けない） |
| `refresh` | boolean | 任意 | `false` | `true` の場合、UIDキャッシュをバイパスして全件のヘッダーを IMAP サーバーから再取得・キャッシュ更新 |
| `q` | string | 任意 | `null` | 検索キーワード（指定時は IMAP `SEARCH` コマンドで題名・送信者をサーバー側判定） |
| `condition` | string | 任意 | `all` | 条件指定絞り込み（`all`: 条件なし【デフォルト、`none`も可】, `starred` または `flagged`: フラグ付き `\Flagged`, `unread`: 未読のみ `UNSEEN`, `read`: 既読のみ `SEEN`）。キーワードが空でも単体で JavaMail `FlagTerm` によるサーバー側高速絞り込みが可能 |
| `since` | string | 任意 | `3m` | 検索対象期間（`1m`: 1ヶ月, `3m`: 3ヶ月, `6m`: 半年, `1y`: 1年, `all`: 全期間）。IMAP `SINCE` を付与してスキャン範囲を絞り込み応答遅延を防止 |
| `target` | string | 任意 | `header` | 検索対象（`header`: 題名・差出人のみ【高速・推奨】、`body`: 題名・差出人・本文すべてを含む【低速】） |
| `offset` | int | 任意 | `0` | 期間の遡りオフセット（`0`: 最新期間、`1`: 1つ前の期間、`2`: 2つ前の期間...）。期間ウィンドウを前後にスライドさせて検索 |
| `sort` | string | 任意 | `arrival` | 並び順（`arrival`: サーバー到着日時順、`date`: 送信日時順、`seq`: メッセージ番号順） |

#### レスポンス例 (`200 OK`)
```json
{
  "emails": [
    {
      "uid": 90728,
      "subject": "GitHub Security Alert",
      "from": "GitHub",
      "to": "User <user@example.com>",
      "cc": null,
      "bcc": null,
      "replyTo": null,
      "sentDate": "2026/11/01 08:30",
      "internalDate": "2026/11/01 08:30",
      "receivedDate": "2026/11/01 08:30",
      "seen": false,
      "flagged": false,
      "hasAttachment": false,
      "bimiLogoUrl": null,
      "authStatus": "PASS",
      "dmarcDomain": "github.com",
      "fromHeader": {
        "name": "GitHub",
        "address": "notifications@github.com",
        "domain": "github.com",
        "raw": "GitHub <notifications@github.com>"
      },
      "authResult": {
        "authenticated": true,
        "overallStatus": "PASS",
        "spf": { "status": "pass", "domain": "github.com", "details": "smtp.mailfrom=github.com" },
        "dkim": { "status": "pass", "domain": "github.com", "details": "header.d=github.com" },
        "dmarc": { "status": "pass", "domain": "github.com", "details": "header.from=github.com" },
        "bimi": null,
        "authServId": "imap.example.com",
        "rawHeader": "imap.example.com; dmarc=pass header.from=github.com; dkim=pass; spf=pass smtp.mailfrom=github.com;"
      }
    }
  ],
  "page": 1,
  "size": 50,
  "totalMessages": 125,
  "totalPages": 3,
  "hasPrevious": false,
  "hasNext": true,
  "folderTotalMessages": 125,
  "folderUnreadMessages": 3,
  "sortOrder": "arrival",
  "sortSupported": true
}
```

---

### 6.2 メール一覧ストリーミング取得: `POST /api/messages/stream` (`GET` も対応)
指定したフォルダのメールサマリーを、最新順・チャンク単位（デフォルト10件ごと）に Server-Sent Events (SSE) で逐次ストリーミング送信します。
全件の読み込み完了を待たずに、取得できた分から即座にクライアントに配信されるため、メール一覧の表示体感速度が大幅に向上します。

> [!NOTE]
> **SSE 接続ライフサイクルとプロキシバッファリング抑止**:
> * 10件（1チャンク）ごとの再接続を繰り返すのではなく、「1リクエストの間だけ同一の 1 つの IMAP 接続（`Store` / `Folder`）を開いて維持し、全チャンクのストリーミング完了（またはクライアント側での切断）を検知した時点で `try-finally` により即座に IMAP 接続をクローズする」完全ステートレスなライフサイクルを採用しています。
> * 一部のリバースプロキシ／トンネル環境では `GET` リクエストのレスポンス全体が完了までエッジでバッファリングされる仕様制限があるため、フロントエンドからは `POST` メソッドでストリーミング接続を開始します。あわせてレスポンスヘッダーに `Cache-Control: no-cache, no-transform` および `X-Accel-Buffering: no` を付与し、各 SSE イベントにフラッシュ促進用のコメントパディングを付加して配信します。

#### クエリパラメータ
| パラメータ | 型 | 必須 | デフォルト値 | 説明 |
| :--- | :---: | :---: | :---: | :--- |
| `folder` | string | **必須** | - | 取得対象のフォルダ名（完全ステートレス設計のため必須。未指定時は `400 Bad Request`。日本語や特殊文字を含む可能性があるため、URL付与時は必ずURLエンコード `encodeURIComponent` 必須） |
| `page` | int | 任意 | `1` | ページ番号（1から開始） |
| `size` | int | 廃止 | `50` | **サーバー側 `imap.fetch-size` 固定**（DoS/OOM対策のためクライアントからの指定は受け付けない） |
| `chunkSize` | int | 任意 | `10` | 1チャンクあたりの件数（デフォルト10件） |
| `refresh` | boolean | 任意 | `false` | `true` の場合、UIDキャッシュをバイパスして全件再取得 |
| `q` | string | 任意 | `null` | 検索キーワード |
| `condition` | string | 任意 | `all` | 条件指定絞り込み（`all`: 条件なし【デフォルト、`none`も可】, `starred` または `flagged`: フラグ付き `\Flagged`, `unread`: 未読のみ `UNSEEN`, `read`: 既読のみ `SEEN`） |
| `since` | string | 任意 | `3m` | 検索対象期間（`1m`, `3m`, `6m`, `1y`, `all`） |
| `target` | string | 任意 | `header` | 検索対象（`header`, `body`） |
| `offset` | int | 任意 | `0` | 検索期間オフセット |
| `sort` | string | 任意 | `arrival` | 並び順（`arrival`, `date`, `seq`） |
| `prefetch` | boolean | 任意 | `true` | `true` の場合、同一接続のまま次ページ（最大 `size` 件）のヘッダーを先回り取得してキャッシュ登録し、`event: prefetch` で配信 |
| `cacheOnly` | boolean | 任意 | `false` | `true` の場合、キャッシュに存在するヘッダーのみを返し未キャッシュ分の IMAP ヘッダー FETCH を行わない |

#### SSE イベント仕様
1. **`event: meta`**:
   リクエスト受付後、ページング情報およびフォルダー通数が確定した時点で最初に送信されます。
   ```json
   {
     "page": 1,
     "size": 50,
     "totalMessages": 125,
     "totalPages": 3,
     "hasPrevious": false,
     "hasNext": true,
     "folderTotalMessages": 125,
     "folderUnreadMessages": 3,
     "sortOrder": "arrival",
     "sortSupported": true
   }
   ```
2. **`event: chunk`**:
   指定チャンク件数（`chunkSize`、デフォルト10件）のメールサマリー解析が完了するたびに順次プッシュ送信されます。
   ```json
   {
     "chunkIndex": 0,
     "emails": [ ... 最大chunkSize件のMailSummaryDto ... ]
   }
   ```
3. **`event: done`**:
   対象ページの全チャンク送信完了時に送信されます。
   ```json
   {
     "status": "done",
     "totalLoaded": 50
   }
   ```
4. **`event: prefetch`**:
   `done` 送信後、同一 IMAP 接続を維持したまま次ページ（最大50件）のヘッダー先読みが完了した時点で送信されます。クライアント側では削除・移動・振り分けによって現在ページの表示件数が50件未満に減った際、追加の IMAP 通信ゼロ（0ms）でリスト末尾へ即時補充するために利用されます。
   ```json
   {
     "emails": [ ... 次ページ最大size件のMailSummaryDto ... ]
   }
   ```
5. **`event: error`**:
   未ログイン時や例外発生時に送信されます。
   ```json
   {
     "error": "エラーメッセージ"
   }
   ```

---

### 7. メール詳細取得: `GET /api/messages/{uid}`
指定した UID のメール本文（プレーンテキストおよびサニタイズ済み HTML）、添付ファイル、送信ドメイン認証の完全な解析結果、および生ヘッダー全文（`rawAllHeaders`）を返します。
一覧レスポンス（`MailSummaryDto`）から軽量化のため除外された生ヘッダー全文は、本詳細 API でオンデマンドに取得され、クライアントの「ヘッダーを確認 ▼」機能に利用されます。
対象メールが未読（`seen: false`）の場合、IMAP サーバー上のメッセージに自動的に既読フラグ（`\Seen`）が設定され、レスポンスの `seen` は `true` で返却されます。
なお、メール内のインライン画像（`cid:` / `Content-ID` 参照）はサーバー側で自動的に Base64 Data URI（`data:image/...;base64,...`）へ変換・置換され、`htmlBody` 内に埋め込まれて返却されます（添付ファイルリストからは除外）。

#### パラメータ
* **パス変数 `{uid}`**: メール固有の IMAP UID（long型、必須）
* **クエリパラメータ `folder`**: フォルダ名（string、**必須**。完全ステートレス設計に基づき、フォルダーごとのUID独立スコープ（RFC 3501）を保証するため必須指定。URL付与時は必ず `encodeURIComponent` でエンコード）。未指定時は `400 Bad Request`。

#### レスポンス例 (`200 OK`)
```json
{
  "uid": 90728,
  "folder": "INBOX",
  "subject": "GitHub Security Alert",
  "from": "GitHub <notifications@github.com>",
  "fromHeader": {
    "name": "GitHub",
    "address": "notifications@github.com",
    "domain": "github.com",
    "raw": "GitHub <notifications@github.com>"
  },
  "to": "user@example.com",
  "cc": null,
  "bcc": null,
  "replyTo": "support@github.com",
  "sentDate": "2026/11/01 08:30",
  "internalDate": "2026/11/01 08:30",
  "receivedDate": "2026/11/01 08:30",
  "textBody": "Hello,\nSecurity alert for your repository...",
  "htmlBody": "<p>Hello,<br>Security alert for your repository...</p>",
  "attachments": [
    {
      "index": 0,
      "fileName": "見積書.pdf",
      "size": 154200,
      "contentType": "application/pdf"
    }
  ],
  "seen": true,
  "flagged": false,
  "bimiLogoUrl": "https://.../logo.svg",
  "authResult": {
    "authenticated": true,
    "overallStatus": "PASS",
    "spf": {
      "status": "pass",
      "domain": "github.com",
      "details": "smtp.mailfrom=github.com"
    },
    "dkim": {
      "status": "pass",
      "domain": "github.com",
      "details": "header.d=github.com"
    },
    "dmarc": {
      "status": "pass",
      "domain": "github.com",
      "details": "header.from=github.com"
    },
    "bimi": {
      "status": "none",
      "domain": "github.com",
      "details": ""
    },
    "authServId": "imap.example.com",
    "rawHeader": "imap.example.com; dmarc=pass header.from=github.com; dkim=pass; spf=pass smtp.mailfrom=github.com;"
  },
  "isSpam": false,
  "role": "INBOX",
  "messageId": "<alert-12345@github.com>",
  "references": "<thread-0001@github.com>",
  "rawAllHeaders": "Return-Path: <noreply@github.com>\nReceived: from ...\nAuthentication-Results: imap.example.com; ..."
}
```

---

### 7.2 添付ファイルダウンロード: `GET /api/messages/{uid}/attachments/{index}`
指定した UID のメールに含まれる添付ファイルを個別にバイナリ形式でダウンロードします。
RFC 6266 に準拠した `Content-Disposition` ヘッダー（`filename="..."` および `filename*=UTF-8''...`）が付与されるため、日本語のファイル名も文字化けすることなく保存されます。
また、IMAP 接続プールを長時間占有しないよう、メッセージからバイト列を取得した直後にフォルダーを閉じて接続をプールに返却し、HTTP ストリーミング転送を行います。

#### パラメータ
* **パス変数**:
  * `uid` (number, 必須): メール固有の IMAP UID
  * `index` (number, 必須): 添付ファイルの 0 始まりのインデックス番号
* **クエリパラメータ**:
  * `folder` (string, **必須**): 対象フォルダー名（完全ステートレス設計のため必須。未指定時は `400 Bad Request`）

#### レスポンス
* **ステータス**: `200 OK`
* **Content-Type**: 当該添付パートの MIME タイプ（例: `application/pdf`, `image/png` 等、不明時は `application/octet-stream`）
* **Content-Disposition**: `attachment; filename="見積書.pdf"; filename*=UTF-8''%E8%A6%8B%E7%A9%8D%E6%9B%B8.pdf`
* **ボディ**: 添付ファイルの生バイナリデータ

#### エラーレスポンス
* **`401 Unauthorized`**: 未ログイン時
* **`404 Not Found`**: 指定されたインデックスの添付ファイルが存在しない場合
* **`500 Internal Server Error`**: IMAP 取得・解析失敗時

---

### 8. メールのフラグ（Flagged）一括更新: `POST` / `PATCH /api/messages/batch-flagged`
指定した 1 件または複数の UID のメールの IMAP `\Flagged` フラグ（UI上の旗アイコン）を一括設定または解除します。単一更新（`uids: [12345]`）と複数一括更新（`uids: [12345, 12346]`）の双方に対応しています。

#### リクエストボディ (JSON)
```json
{
  "folder": "INBOX",
  "uids": [12345, 12346],
  "flagged": true
}
```
* **`folder`** (string, **必須**): 対象フォルダー名。未指定時は `400 Bad Request`。
* **`uids`** (array of number, **必須**): 対象メールの UID 配列（単一更新時は要素1件の配列 `[12345]`）。空配列または未指定時は `400 Bad Request`。
* **`flagged`** (boolean, 任意): 設定するフラグ状態（デフォルト `true`）。

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "count": 2,
  "uids": [12345, 12346],
  "flagged": true,
  "folder": "INBOX"
}
```

---

### 8.2 メールの未読/既読（Seen）一括更新: `POST` / `PATCH /api/messages/batch-seen`
指定した 1 件または複数の UID のメールの IMAP `\Seen` フラグ（未読/既読）を一括設定または解除します。単一更新（`uids: [12345]`）と複数一括更新（`uids: [12345, 12346]`）の双方に対応しています。

#### リクエストボディ (JSON)
```json
{
  "folder": "INBOX",
  "uids": [12345, 12346],
  "seen": false
}
```
* **`folder`** (string, **必須**): 対象フォルダー名。未指定時は `400 Bad Request`。
* **`uids`** (array of number, `all: true` 時は不要): 対象メールの UID 配列（単一更新時は要素1件の配列 `[12345]`）。
* **`all`** (boolean, 任意): `true` の場合、指定フォルダー内の全メールを一括で既読または未読に更新（`STORE 1:* +FLAGS.SILENT (\Seen)` による高速更新）。
* **`seen`** (boolean, 任意): 設定する既読状態（`true`: 既読, `false`: 未読。デフォルト `true`）。

#### レスポンス例 (`200 OK`)
* **UID 指定時**:
  ```json
  {
    "success": true,
    "count": 2,
    "uids": [12345, 12346],
    "seen": false,
    "folder": "INBOX"
  }
  ```
* **`all: true` 指定時**:
  ```json
  {
    "success": true,
    "all": true,
    "seen": true,
    "folder": "INBOX"
  }
  ```

---

> [!NOTE]
> **メッセージ移動操作（削除・移動・振り分け）の RFC 6851 MOVE 統一パイプライン**:
> `POST /api/messages/batch-delete`（ごみ箱への移動）、`POST /api/messages/batch-move`（フォルダー移動）、`POST /api/messages/batch-dispatch`（ルール振り分け）は、いずれもプロトコル上 **RFC 6851 `MOVE` コマンド** を基盤とした統一メッセージ移管パイプラインです。宛先フォルダーが「ごみ箱」「指定フォルダー」「ルール判定フォルダー」という違いのみを持ち、バックエンド・キャッシュ無効化は共通の挙動をとります。
> また、大量処理時はクライアント側で対象 UID 配列を 50件チャンクに分割してこれらのバッチ API へ順次リクエストする共通アーキテクチャに統一されています。

### 8.3 メールの削除（単一・複数一括共通）: `POST /api/messages/batch-delete`
指定した 1 件または複数の UID のメールを対象フォルダーから削除（ごみ箱フォルダー `Trash` へ移動）します。
単一メールの削除（`uids: [12345]`）と複数メールの一括削除（`uids: [12345, 12346]`）の双方に対応しています。
※ ごみ箱への移動は RFC 6851 `MOVE` コマンドでアトミックに実行されます。移動元フォルダー自体が既にごみ箱フォルダーである場合は、メッセージを完全消去（永久削除 / `\Deleted` + `EXPUNGE`）します。
※ RFC 6851 `MOVE` 非対応の IMAP サーバーはサポート対象外です。

#### リクエストボディ (JSON)
```json
{
  "folder": "INBOX",
  "uids": [12345, 12346, 12347]
}
```
* **`folder`** (string, **必須**): 削除対象メールが格納されているフォルダー名。未指定時は `400 Bad Request`。
* **`uids`** (array of number, **必須**): 削除対象の UID 配列（単一削除時は要素1件の配列 `[12345]`）。空配列または未指定時は `400 Bad Request`。

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "count": 3,
  "uids": [12345, 12346, 12347]
}
```

---

### 8.4 メールのフォルダー移動（単一・一括共通）: `POST /api/messages/batch-move`
指定した 1 件または複数の UID のメールを一括で指定フォルダーへ移動します。
メッセージの移動は RFC 6851 `MOVE` コマンドによりアトミックかつ高速に実行されます（RFC 6851 非対応サーバーはサポート対象外）。
※「送信済み（`Sent`）」および「下書き（`Draft`）」フォルダーは、移動元としても移動先としても指定できません（指定した場合は `400 Bad Request` が返却されます）。

#### リクエストボディ (JSON)
```json
{
  "folder": "INBOX",
  "targetFolder": "Archive",
  "uids": [12345, 12346, 12347]
}
```
* **`folder`** (string, **必須**): 移動元フォルダー名。未指定時は `400 Bad Request`。
* **`targetFolder`** (string, **必須**): 移動先フォルダー名。未指定時は `400 Bad Request`。
* **`uids`** (array of number, **必須**): 移動対象の UID 配列。未指定時は `400 Bad Request`。

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "count": 3,
  "targetFolder": "Archive",
  "destUids": [501, 502, 503]
}
```
* **`destUids`** (array of number): RFC 4315 `UIDPLUS` / RFC 6851 `MOVE` の `COPYUID` 応答により移動先フォルダーで採番された新 UID の配列（サーバー侧ではこの `COPYUID` を用いて移動元の `CachedHeaderDto` を移動先フォルダーのキャッシュへ直接引き継ぎます）。

---

### 8.5 メールの振り分け（単一・一括共通）: `POST /api/messages/batch-dispatch`
指定した 1 件または複数の UID のメールをルールに基づいて各移動先フォルダーへ振り分け移動します。
メッセージの移動は RFC 6851 `MOVE` コマンドによりアトミックかつ高速に実行されます（RFC 6851 非対応サーバーはサポート対象外）。
* ルールに合致しないメールは退避先フォルダー（`Archive`）へ移動します。
* 移動先フォルダーが現在のフォルダーと同一の場合はスキップ（No-op）としてカウントされます。
* ヘッダーメタデータキャッシュ（`CachedHeaderDto`）を活用し、キャッシュミス時も生RFC822全文は取得せずヘッダーのみを取得して照合します。さらに移動実行時の `COPYUID`（移動先での `uidvalidity` と新 `uid`）を用いて、移動先フォルダーのヘッダーキャッシュへ即座に引き継ぎ保存します。
* 「送信済み（`Sent`）」「下書き（`Draft`）」「ごみ箱（`Trash`）」フォルダーのメールは振り分けできません（`400 Bad Request`）。

#### リクエストボディ (JSON)
```json
{
  "folder": "INBOX",
  "uids": [101, 102, 103]
}
```

#### レスポンス例 (`200 OK`)
```json
{
  "success": true,
  "totalProcessed": 3,
  "movedCount": 2,
  "skippedCount": 1,
  "destinations": {
    "Archive": 2
  },
  "results": [
    { "uid": 101, "targetFolder": "Archive", "status": "MOVED", "destUid": 501 },
    { "uid": 102, "targetFolder": "INBOX", "status": "SKIPPED", "destUid": null },
    { "uid": 103, "targetFolder": "Archive", "status": "MOVED", "destUid": 502 }
  ]
}
```

---

### 8.6 EML ダウンロード・アップロード: `GET /api/messages/{uid}/eml` / `POST /api/folders/append-eml`
* **`GET /api/messages/{uid}/eml?folder=...`**: 指定 UID のメールを RFC 822 生 `.eml` ファイル（`message/rfc822`）としてダウンロード返却します。
* **`POST /api/folders/append-eml`**: Multipart フォーム（`folder`, `file`）で受け取った `.eml` ファイルを指定フォルダーへ IMAP `APPEND` で取り込みます。

---

### 8.7 メール送信: `POST /api/messages/send`
SMTPS（ポート 465 SSL/TLS のみ）を使用してメールを送信します。認証資格情報はセッションに保持された IMAP アカウント情報と同一のものを使用します。
送信成功後、RFC 6154 `\Sent` 属性で特定された送信済みフォルダーへ送信済みメッセージを IMAP `APPEND` で自動保存します（下書きからの送信で `draftUid` / `draftFolder` が指定されている場合は、元の下書きを削除します）。
* **対応 `Content-Type`**:
  * `application/json`: 添付ファイルなし送信（`SendMailRequest` JSON を直接送信）
  * `multipart/form-data`: 添付ファイルあり送信（`payload` パートに `SendMailRequest` JSON、`files` パートに `MultipartFile` 配列）

#### リクエストボディ (`SendMailRequest`)
```json
{
  "to": ["recipient@example.com"],
  "cc": ["cc@example.com"],
  "bcc": [],
  "subject": "件名テスト",
  "textBody": "本文テキスト",
  "htmlBody": null,
  "inReplyTo": "<prev-msg-id@example.com>",
  "references": "<root-msg-id@example.com> <prev-msg-id@example.com>",
  "fromName": "送信者名",
  "draftUid": null,
  "draftFolder": null
}
```

#### レスポンス例 (`200 OK` / `SendMailResultDto`)
```json
{
  "success": true,
  "messageId": "<generated-uuid@example.com>",
  "savedToSent": true,
  "sentFolder": "Sent",
  "sentUid": 321,
  "warning": null
}
```
* 送信自体は成功したものの `Sent` フォルダーへの `APPEND` に失敗した場合、`success: true`, `savedToSent: false`, `warning: "..."` が返却されます。

---

### 8.8 下書き保存: `POST /api/messages/drafts`
作成中のメールを RFC 6154 `\Drafts` 属性で特定された下書きフォルダーへ `\Draft` / `\Seen` フラグ付きで IMAP `APPEND` 保存します。
既存の編集中の下書きを更新する場合（`draftUid` および `draftFolder` を指定）は、新しい下書きを `APPEND` した上で旧下書きを削除します。
* **対応 `Content-Type`**: `application/json` および `multipart/form-data`（`/api/messages/send` と同一形式）

#### レスポンス例 (`200 OK` / `DraftSaveResultDto`)
```json
{
  "success": true,
  "folder": "Drafts",
  "uid": 88
}
```

---

### 9. ドメイン登録情報取得: `GET /api/domain-info`
指定されたドメインまたはホスト名の登録日、経過日数、新規登録判定（30日以内）、レジストラ/組織名を取得します。
国際ドメインは ICANN RDAP（`rdap.org`）、日本国内ドメイン（`.jp` 系）は JPRS WHOIS（`whois.jprs.jp:43`）を自動的に利用します。

#### クエリパラメータ
| パラメータ | 型 | 必須 | 説明 |
| :--- | :---: | :---: | :--- |
| `domain` | string | **必須** | 問い合わせ対象のドメイン名またはホスト名（例: `amazon.co.jp`, `github.com`） |

#### レスポンス例 (`200 OK`)
* **通常ドメインの場合**:
  ```json
  {
    "domain": "www.amazon.co.jp",
    "registrableDomain": "amazon.co.jp",
    "registrationDate": "2000-03-03",
    "domainAgeDays": 9739,
    "isNewlyRegistered": false,
    "registrar": "Amazon Japan G.K.",
    "error": null
  }
  ```
* **新規取得ドメイン（30日以内・フィッシング注意）の場合**:
  ```json
  {
    "domain": "secure-login-update.xyz",
    "registrableDomain": "secure-login-update.xyz",
    "registrationDate": "2026-10-25T12:00:00Z",
    "domainAgeDays": 7,
    "isNewlyRegistered": true,
    "registrar": "NameCheap, Inc.",
    "error": null
  }
  ```

---

### `GET /api/quota`
IMAP `QUOTA` 拡張（RFC 2087）を利用してメールボックスの使用容量・上限容量を取得します。非対応サーバーや取得失敗時はエラーにせず `supported: false` を返却します。

* **レスポンス例 (`200 OK`)**:
  ```json
  {
    "supported": true,
    "usageKb": 1258291,
    "limitKb": 5242880,
    "usagePercent": 24.0
  }
  ```

---

### 10. 振り分けルール管理 API (`SortRuleController`)

ログイン中アカウント（`serverId:username`）ごとに最大 50 件の振り分けルールを管理します。

#### 10.1 ルール一覧取得: `GET /api/sort-rules`
* **レスポンス例 (`200 OK`)**:
  ```json
  {
    "rules": [
      {
        "id": "550e8400-e29b-41d4-a716-446655440000",
        "conditions": [
          { "field": "FROM", "value": "amazon.co.jp", "caseSensitive": false },
          { "field": "SUBJECT", "value": "発送", "caseSensitive": false }
        ],
        "targetFolder": "Shopping",
        "enabled": true
      }
    ],
    "maxRules": 50
  }
  ```

#### 10.2 ルール一覧保存・順序更新: `PUT /api/sort-rules`
* **リクエストボディ**: `{ "rules": [ ... ] }`（配列順＝上から順の優先度）
* **バリデーション**:
  * 最大 50 件まで。
  * 1 ルール内の条件項目（`FROM_DOMAIN` / `FROM` / `TO_OR_CC` / `SUBJECT`）の重複禁止（`FROM_DOMAIN` と `FROM` は排他）、空条件・空文字列禁止。`FROM_DOMAIN` は先頭の `@` / `.`・前後空白を除去して小文字化し、`caseSensitive: false` 固定。
  * 移動先フォルダーは存在する選択可能フォルダー（送信箱 `SENT`・下書き `DRAFTS`・メール保持不可フォルダーを除く）のみ指定可能。無効ルール（`enabled: false`）に限り `targetFolder` の空文字を許可し、有効ルール（`enabled: true`）は空または未存在フォルダーの指定を禁止します。

#### 10.3 XML インポート（上書き）: `POST /api/sort-rules/import-xml`
* **Content-Type**: `multipart/form-data`（フィールド名: `file`）
* **仕様**:
  * `<wmsieve><filter><condition active="true|false" do="..."><term border="include|domain" casematch="..." target="...">...</term></condition></filter></wmsieve>` 形式をパースします。
  * バイナリストリームのまま XML パーサーへ渡すため、`UTF-8` / `EUC-JP` / `Shift_JIS` 等の XML 宣言エンコーディングを自動判別します（XXE 対策済み）。
  * `<id>`、`<name>`、`<filter active="...">` は無視し、`<condition active="true|false">` を各ルールの `enabled`（省略時は `true`）として取り込みます。
  * `target="from"` かつ `border="domain"` は `FROM_DOMAIN` として取り込みます（`from` 以外の `border="domain"` はエラー）。
  * 存在しないフォルダーや送信箱/下書きが `do` に指定されていた場合はエラーにせず、そのルールを `targetFolder: ""` かつ `enabled: false`（無効状態）に自動補正して取り込みます。
  * 非対応の `border`（`include` / `domain` 以外）、不正な `active`、項目重複（`FROM` と `FROM_DOMAIN` の併用含む）、50件超過、有効ルールの `do` 空文字、構文エラーが含まれる場合は `400 Bad Request`（`{"error": "..."}`）を返し、既存ルールを一切上書きしません。

#### 10.4 XML エクスポート: `GET /api/sort-rules/export-xml` / `POST /api/sort-rules/export-xml`
* `GET`: 保存済みルールを `<wmsieve>` 形式の XML（`UTF-8`, `standalone="yes"`）としてダウンロード返却します。
* `POST`: リクエストボディ `{ "rules": [ ... ] }` で渡された編集中ルールを検証のうえ XML として返却します。

#### 10.5 振り分けルールテスト・分析（ドライラン）: `POST /api/sort-rules/test-chunk`
* 現在のフォルダー内の指定 UID チャンク（フロントエンド既定 100 件）に対し、リクエストボディで渡された未保存の編集中 `rules` を上から順に評価し、メール移動を行わずにルール別一致件数・未一致件数・サンプル（最大 5 件/項目）および未一致メールの送信元ドメイン集計（`unmatchedDomainCounts`）を同時返却します。
* ヘッダーは既存のキャッシュ（インメモリ / Redis）を優先利用し、未キャッシュ分のみ IMAP 一括 FETCH してキャッシュへ保存します。
* **リクエストボディ**:
  ```json
  {
    "folder": "INBOX",
    "uids": [101, 102, 103],
    "rules": [
      {
        "id": "r1",
        "conditions": [{ "field": "FROM", "value": "amazon.co.jp", "caseSensitive": false }],
        "targetFolder": "Shopping",
        "enabled": true
      }
    ]
  }
  ```
* **レスポンス例 (`200 OK`)**:
  ```json
  {
    "processedCount": 3,
    "cachedCount": 2,
    "fetchedCount": 1,
    "ruleHitCounts": { "r1": 1 },
    "unmatchedCount": 2,
    "ruleSamples": {
      "r1": [{ "uid": 101, "subject": "注文確認", "from": "Amazon <auto@amazon.co.jp>" }]
    },
    "unmatchedSamples": [
      { "uid": 102, "subject": "お知らせ", "from": "info@example.com" }
    ],
    "unmatchedDomainCounts": { "example.com": 2 }
  }
  ```

---

### 11. ログイン履歴取得: `GET /api/login-history`

ログイン中のメールアカウント（`serverId:username`）および OIDC アプリログイン（`app:{userId}`）をキーとしたログイン履歴（成功・失敗イベント）を新しい順に返却します。

* **リクエストヘッダー**: `X-Account-Id`（任意。複数タブで別アカウントを操作中の場合に対象アカウントを一致させるためにフロントエンドから付与）
* **レスポンスヘッダー**: `Cache-Control: no-store`
* **レスポンス例 (`200 OK`)**:
  ```json
  {
    "activeAccount": {
      "key": "default:user@example.com",
      "label": "user@example.com",
      "entries": [
        {
          "id": "550e8400-e29b-41d4-a716-446655440000",
          "timestamp": 1764800000000,
          "success": true,
          "authType": "PASSWORD",
          "provider": null,
          "ipAddress": "203.0.113.10",
          "clientInfo": "Chrome / Windows",
          "reason": null
        }
      ]
    },
    "appUser": null,
    "ttlDays": 90,
    "storageType": "redis"
  }
  ```

---

## 2.4 エラーハンドリング仕様

| HTTP ステータス | 発生契機 | レスポンス形式 |
| :---: | :--- | :--- |
| **`400 Bad Request`** | 必須パラメータ不足・不正なリクエスト（例: 最後のアカウント削除、不正なフォルダー名） | `{"error": "..."}` |
| **`401 Unauthorized`** | 未ログイン状態での保護 API へのアクセス、または認証失敗 | `{"error": "ログインが必要です"}` |
| **`409 Conflict`** | 状態競合（例: メールが残存するフォルダーの削除、`IllegalStateException`） | `{"error": "..."}` |
| **`429 Too Many Requests`** | ログイン試行回数の上限超過（`LoginRateLimiter`） | `{"error": "..."}` |
| **`500 Internal Server Error`** | メール解析・IMAP 内部処理の異常（`MailClientException` 等） | `{"error": "メール一覧取得エラー: ..."}` |
| **`502 Bad Gateway`** | ログイン時の IMAP サーバー接続不能・タイムアウト | `{"error": "IMAPサーバー接続エラー: ..."}` |
| **`503 Service Unavailable`** | IMAP 同時接続上限到達（`MailBusyException`、`Retry-After: 5` ヘッダー付与） | `{"error": "..."}` |

