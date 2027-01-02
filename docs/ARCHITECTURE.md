# 1. 全体アーキテクチャ設計 (ARCHITECTURE.md)

本ドキュメントでは、システム全体の構造・責務境界・設計上の理由・制約・トレードオフを定義します。

設定の既定値は [`application.properties`](../src/main/resources/application.properties)、API の詳細は [API_SPECIFICATION.md](./API_SPECIFICATION.md)、画面操作は [UI_SPECIFICATION.md](./UI_SPECIFICATION.md)、ディレクトリ構成は [DIRECTORY_STRUCTURE.md](./DIRECTORY_STRUCTURE.md) を正とし、コードや他文書を見れば分かる項目列挙・既定数値はここには書きません。

---

## 1.1 システム概要

* **画面状態を持たないサーバー**: 選択中フォルダーやページ位置はクライアントが持ち、毎回 `folder` / `uid` を明示指定する。セッションとキャッシュは Redis に置ける。IMAP 接続プールや接続数の制限、フォルダー単位のロックなどはプロセスごとに持つ（台数ごとの構成は「1.5」の 4 を参照）。
* **単一サーバー統合構成**: Vite の静的ビルド成果物を Spring Boot 内蔵 Tomcat が直接配信し、単一プロセス・単一ポートで完結する。

---

## 1.2 システム構成図

```mermaid
flowchart TB
    subgraph Client["ブラウザ / クライアント"]
        UI["Vite + React UI"]
        iframe["iframe sandbox (allow-same-origin のみ)<br>CSP による外部画像・スクリプト遮断"]
        UI --> iframe
    end

    subgraph Server["Spring Boot アプリケーション (Port: 8080)"]
        Filter["SecurityFilterChain<br>CORS / SameOrigin / SessionAuth"]
        Ctrl["機能別 REST Controllers<br>(@CurrentMailAccount 注入)"]
        MailClient["MailClient (細粒度インターフェース)"]
        ImapSvc["ImapMailService / SmtpMailService"]
        SecuritySvc["DomainAuthService / HtmlSanitizerService / RdapService"]
        CacheIf["キャッシュ・永続化インターフェース<br>(cache.type で切替)"]

        Filter --> Ctrl
        Ctrl --> MailClient
        Ctrl --> SecuritySvc
        MailClient -.-> ImapSvc
        ImapSvc --> CacheIf
    end

    subgraph Store["セッション & キャッシュ (環境変数で切替)"]
        InMem["In-Memory (ConcurrentHashMap)"]
        Redis[("Redis<br>セッション / キャッシュ / 履歴 / Vault")]
    end

    subgraph External["外部サーバー"]
        IMAP[("IMAP / SMTPS サーバー")]
        RDAP["ICANN RDAP / JPRS WHOIS"]
        IdP["OIDC IdP (Keycloak / Google)"]
    end

    UI <-->|"REST API / SSE (OpenAPI 3.1)"| Filter
    CacheIf --> InMem
    CacheIf --> Redis
    ImapSvc <-->|"IMAP 接続プール（環境変数で ON/OFF）"| IMAP
    SecuritySvc <-->|"非同期ドメイン照会"| RDAP
    Ctrl <-->|"OIDC Full BFF"| IdP
```

---

## 1.3 技術スタックと選定理由

| レイヤー | 技術 | 選定理由 |
| :--- | :--- | :--- |
| **言語（サーバー）** | Kotlin (JVM) | Null 安全性・Data Class による簡潔な DTO 実装と、仮想スレッド対応。 |
| **フレームワーク** | Spring Boot / Spring Security | 組み込み Tomcat による単一 JAR 実行、Deny-by-Default 認可、標準機能での OIDC JWT 検証。 |
| **API 契約** | springdoc-openapi | コントローラー・DTO から OpenAPI 3.1 スキーマ（`frontend/openapi.json`）を自動生成し、フロントエンド型定義の単一情報源とする。 |
| **メール通信** | Jakarta Mail (Angus Mail) | IMAP4rev1 / UIDFolder / RFC 6851 `MOVE` に標準対応。 |
| **セキュリティ・解析** | jsoup | ホワイトリスト方式の HTML サニタイズで XSS を除去。 |
| **キャッシュ・セッション** | Redis (Spring Data Redis / Spring Session) / インメモリ | 1 台で手軽に動かす場合はインメモリ、再起動後の保持や複数台での共有が必要な場合は Redis を選べる。 |
| **言語（クライアント）** | TypeScript | OpenAPI 生成型によるバックエンド DTO との同期。 |
| **フロントエンド** | Vite + React / TanStack Query / `openapi-fetch` | MPA 静的ビルドにより Node.js サーバー不要で配信可能。 |
| **UI 部品・スタイル** | Base UI (`@base-ui/react`) + CSS Modules | フォーカス・キーボード制御を Base UI に委譲し、スタイルは CSS Modules と CSS 変数で分離。 |

---

## 1.4 単一ポート統合 & マルチステージビルド Dockerfile による単一コンテナ化

* **単一ポート統合の理由**: フロントエンド（Vite MPA）のビルド成果物を Spring Boot の静的リソース配下に出力し、同一オリジン・単一コンテナで配信することで、CORS 設定の複雑化と運用コンテナ数を最小化する。また、メールビューアは SEO が不要であり、操作の大半がクライアント側の状態に依存するため、常駐の Node.js サーバーを置かない構成としている。
* **コンテナ化の方針**: [`Dockerfile`](../Dockerfile) はビルドと実行の段階を分け、実行イメージにビルドツールやソースを残さない。
* **単一サーバー統合 BFF 構成の理由**: OIDC 認証時も通常の IMAP 接続でも、バックエンドがセッションと Vault を一元管理し、アクセストークンや復号済みパスワードをブラウザへ一切露出させないため。BFF と API サーバーを分離しないことで、運用コスト・通信ホップ・トークン中継の増加も抑えている。

---

## 1.5 ハイブリッドキャッシュアーキテクチャ（インメモリ ⇔ Redis 切り替え）

保存するデータは、消えても作り直せるものと、利用者の手間や情報の損失になるものに分かれる。

| データ | 役割 | 消えたときの影響 |
| :--- | :--- | :--- |
| 振り分け設定 | 利用者が決めた、差出人ごとの振り分け先 | **作り直しが必要**（XML で書き出してあれば戻せる） |
| Vault | OIDC ログイン時に復元するメールアカウント | **メールアカウントの再登録が必要** |
| ログイン履歴 | ログインの成功・失敗の記録 | **過去の記録が失われる** |
| セッション | ログイン状態 | 再ログインが必要 |
| AI 診断の結果 | 同じメールの再診断による課金を防ぐ | 必要なメールだけ診断し直す（再び課金される） |
| 新着判定の状態 | 受信箱をどこまで確認したかを覚える | 次の確認では新着を通知せず、その時点から数え直す |
| OIDC の失効情報 | IdP からのログアウトをセッションに反映する | セッションだけが残っていると、届いていたログアウトを反映できないことがある |
| メールヘッダー・並び順・ドメイン情報 | IMAP サーバーや外部への問い合わせを減らす | 次の表示が一時的に遅くなるだけ |

### 1. 切り替え仕様と設計原則
* `cache.type`（環境変数 `CACHE_TYPE`）でインメモリ実装と Redis 実装を切り替える。`spring.session.store-type`（環境変数 `SESSION_STORE_TYPE`）でインメモリセッションと Redis セッションを切り替える（既定値は [`application.properties`](../src/main/resources/application.properties) を参照）。
* **Redis 一時障害時の縮退（Graceful Degradation）**: キャッシュの取得・保存失敗時は例外を握りつぶしてキャッシュミス扱いにし、IMAP からの直接取得へフォールバックする。例外として、振り分け設定（`SortRuleRepository`）の読み書き失敗は誤振り分けを防ぐため `409` を返し、OIDC Back-Channel Logout の失効マーク（`OidcSessionStore`）の書き込み失敗はプロセス内のインメモリへフォールバック保持する。

### 2. キー設計とライフサイクルの理由
* **メールヘッダーキャッシュ**: `mail:header:v2:{serverId}:{username}:{folder}:{uidvalidity}:{uid}`
  * `v2` はキャッシュ形式のバージョンであり、ドメイン認証の判定基準を変えたときに上げる。
  * キーに `UIDVALIDITY` を含めることで、フォルダー再作成・リネーム時の UID 衝突を物理的に防止し、整合性管理用の別キーを不要にする。
  * 下書き（編集ごとに UID が使い捨てられる）と迷惑メール・ごみ箱（閲覧頻度が低い）はキャッシュ対象外とし、Redis メモリ消費と不要な残存を防ぐ。
  * **生ヘッダー全文（`rawAllHeaders`）はキャッシュから除外**し、詳細画面でのみオンデマンド取得する。
  * ログアウト時は再ログイン時の高速化のためキャッシュを維持し、TTL で自然失効させる。
* **ドメイン情報キャッシュ**: `domain:info:{registrableDomain}` — 外部 RDAP/WHOIS サーバーへの重複照会と DoS を防ぐ。
* **ソートインデックスキャッシュ**: `mail:sort:{serverId}:{username}:{folder}:{sort}` — `SORT` 非対応サーバー、および `SORT` 対応サーバーでも件数がウィンドウサイズを超えるフォルダーでの再ソート計算をコンテナ間で共有する（メッセージ総数・`UIDVALIDITY`・`UIDNEXT` の一致かつ TTL 内のみ再利用）。
* **スライディング TTL**: ヘッダー・ドメイン情報キャッシュは参照時に `GETEX` 相当で有効期限を延長し、アクティブなメールのキャッシュヒット率を維持する（Vault のスライディング TTL は [OIDC_BFF_AUTH_FLOW.md](./OIDC_BFF_AUTH_FLOW.md) を参照）。

### 3. セッションストアの Redis 共有と二層タイムアウト
* **二層タイムアウト**: アイドル有効期限（無通信で失効）と絶対有効期限（ログイン時刻からの経過で強制ログアウト）を組み合わせ、長期放置セッションの悪用を防ぐ。
* **JSON シリアライズと旧版互換**: `springSessionDefaultRedisSerializer` に `GenericJacksonJsonRedisSerializer`（デフォルトタイピング無効）を使用し、旧版（Jackson 2）が保存した `@class` なしの JSON も含めて復元できるようにしている。
* **`NullSecurityContextRepository`**: 復号済み IMAP パスワードを含むプリンシパルを HttpSession / Redis へ保存しない。

### 4. 台数ごとの構成とスティッキーセッション
* **1 台の場合**: `redis` と `in-memory` のどちらでも動作する。`CACHE_TYPE=in-memory` では再起動や停止でキャッシュ・振り分け設定・ログイン履歴・Vault・OIDC 失効情報・新着判定状態が失われ、`SESSION_STORE_TYPE=none` ではログイン状態も失われる。
* **複数台の場合**: セッションとキャッシュを Redis で共有し、前段 LB の Cookie ベースのスティッキーセッションを有効にすることを推奨する。
* **複数台でスティッキーにしない場合**: 動作はするが、次の機構はプロセスごとに独立しているため支障がある。

| 機構 | スティッキーにしない場合の支障 |
| :--- | :--- |
| フォルダー単位のロック（`ImapConnectionFactory`） | 同じフォルダーの移動と本文取得が別コンテナで重なると、排他できず、取り直しが増えて遅くなる。続けて重なると取得エラーになる（別のメールの本文を表示することはない） |
| IMAP 接続プール（`ImapConnectionPool`） | 別コンテナでは待機接続を再利用できず、新規接続になって遅くなる。ログアウトしても、別コンテナの待機接続は待機時間の上限まで残る |
| 同時接続数の制限（`ImapConnectionLimiter`） | 1 ユーザーの上限が最大で台数倍まで緩む |

* **スティッキーでも残る制約**: 同じ利用者でも端末やブラウザが違えば別コンテナになりうるため、上記の支障は完全にはなくならない。サーバー単位の接続数の上限も台数倍になるため、IMAP サーバー側の上限が厳しい場合は、設定値を「許容上限 ÷ 台数 − 待機上限」に調整する。ログイン試行の制限（`LoginRateLimiter`）は、Cookie を破棄する攻撃者には台数倍まで緩む。

#### 複数台構成にするときのチェックリスト
1. **Redis をアプリから切り離し、全コンテナから同じ Redis に接続する**（アプリと同居させたままでは Redis も台数分に分かれ、以下の設定をしても共有されない）。
2. `SESSION_STORE_TYPE=redis` にする（`none` では別コンテナへの振り分けでログイン状態が失われる）。
3. `CACHE_TYPE=redis` にする（`in-memory` では振り分け設定・ログイン履歴・Vault・OIDC 失効情報・新着判定状態がコンテナごとに別々になる）。
4. **全コンテナで同一の `APP_SESSION_ENCRYPTION_KEY` を設定する**（未設定時はコンテナごとに一時鍵が生成され、別コンテナでパスワードを復号できない）。
5. `server.forward-headers-strategy` は既定の `native` のまま使う（`framework` は接続元 IP を偽装でき、ログイン試行の制限を回避されるため不可）。
6. リバースプロキシ／ロードバランサーが `Host` ヘッダーを書き換えないこと（`SameOriginRequestFilter` が `Origin` と `Host` を照合するため）。

### 5. IMAP 接続プールの目的と設計ルール
* **目的**: IMAP は接続のたびに TCP・TLS の確立と認証が必要で、操作ごとに接続すると待ち時間が積み重なる。使い終えた接続を短時間だけ残して再利用し、フォルダー切り替えやメール表示などの連続操作を速くする。IMAP サーバー側の接続・認証の負荷も減る。
* **代償**: 操作していない間も認証済みの接続が残り、IMAP サーバーの接続枠を使う。このため待機時間・寿命・本数に上限を設ける。待機接続は `ImapConnectionLimiter` の同時実行枠とは別に保持されるため、最大実接続数は「同時実行上限 + 待機上限」となる。
* **切断済み接続の再利用防止**: 待機中に切断された接続を渡さないよう、借用のたびに短いタイムアウト付きで死活確認する。1 往復増えるが、新規接続よりは少ない。異常終了した処理の接続はプールへ戻さない。
* **資格情報の分離**: 資格情報のハッシュを含むキーで接続を分け、ログイン時などの認証テストは必ず新規接続で行う（再利用すると、その時点でパスワードが有効かを確認できないため）。ログアウト時は待機接続を即時破棄し、使用中の接続も返却時に破棄する。
* **定期ポーリングの扱い**: 新着確認の定期ポーリング（`background=true`）は、待機接続があれば再利用するが、新規接続はプールへ残さない。放置されたタブが接続を占有し続けるのを防ぐためである。タブ復帰時の確認は、直後の操作で再利用できるよう対象外とする。
* **無効化を検討する場合**: IMAP サーバーの同時接続数の上限が厳しい場合や、待機接続が原因の問題が起きた場合は `IMAP_POOL_ENABLED=false` にする。機能は変わらず、操作ごとの接続に戻る。

---

## 1.6 メール一覧・詳細とヘッダー構造化メタデータキャッシュの同期アーキテクチャ

* **UID 常時取得 ＋ ヘッダー差分キャッシュ**: 毎回 IMAP から最新の UID と `\Seen` / `\Flagged` フラグだけを取得し、不変のヘッダーメタデータはキャッシュを再利用してメモリ上でフラグを合成する。これにより新着検知と他端末での既読変更への追従を両立しつつ、キャッシュヒット率を維持する。
* **0ms プリレンダリング**: 一覧レスポンスに構造化メタデータ（件名・差出人・宛先・日時・認証結果）を含めることで、メール選択時に詳細 API の完了を待たずヘッダーを即時描画する。
* **次ページ先回りキャッシュ（Prefetch）**: 現在のページのストリーミング完了後、同じ IMAP 接続を閉じる前に次ページのヘッダーをキャッシュへ事前登録する。
* **SSE 単一接続ライフサイクル**: `/api/messages/stream` は 1 リクエストにつき 1 つの IMAP 接続だけを開き、正常に終われば接続をプールへ戻し、異常終了時は閉じる。
* **詳細 API の先行送信**: `GET /api/messages/{uid}` は、フォルダーを閉じる前に JSON と改行を送り、画面は最初の改行を受け取った時点で表示する。そのため JSON は途中で改行せず 1 行で送る。Cloud Run は応答を終えると CPU をほとんど割り当てないため、閉じ終わるまで応答を終えない（CPU を常に使える環境なら、応答を終えてから裏で閉じればよく、この仕組みは要らない）。応答を溜め込むフィルターを挟むと早く表示する効果がなくなり、画面側は残りを中断せずに読み切る必要がある。

---

## 1.7 プロトコル非依存クライアント抽象化（細粒度 MailClient）と機能別コントローラー設計

依存性逆転の原則（DIP）とインターフェース分離の原則（ISP）に基づき、コントローラーを機能別に分割し、メール操作は責務ごとの細粒度インターフェースへ分離している。

```mermaid
flowchart TD
    Ctrl["controller/（機能別コントローラー）"]
    Svc["service/（認証・振り分けなどの業務サービス）"]
    If["client/（細粒度インターフェース）"]
    MC["MailClient（全インターフェースを束ねる）"]
    Impl["ImapMailService（IMAP 実装）"]
    Ops["ImapFolderOperationService / ImapMessageQueryService<br>ImapMessageDetailService / ImapMessageCommandService"]

    Ctrl --> Svc
    Ctrl -->|"必要なものだけに依存"| If
    Svc --> If
    MC -->|"継承"| If
    Impl -.->|"実装"| MC
    Impl -->|"操作別に委譲"| Ops
```

* **プロトコル隠蔽**: コントローラー層は `jakarta.mail.*` に一切依存せず、プロトコル固有の例外は `ImapMailService` 境界で `MailClientException` 等へ変換し、`GlobalExceptionHandler` で統一エラー形式にする。
* **拡張性とテスト容易性**: 将来 Gmail API 等へ差し替える場合もインターフェース実装の追加で対応でき、コントローラーテストでは必要な細粒度インターフェースだけを `@MockitoBean` でモックできる。

---

## 1.8 複数サーバー & 複数アカウント対応

* **アカウント識別とキャッシュ隔離**: セッション内のアカウントマップは `{serverId}:{username}` をキーとし、キャッシュキーにも同じプレフィックスを含めることで、異なるサーバー上の同名アカウント同士のキャッシュ混同を防ぐ。
* **タブ間でのアカウント指定**: クライアントは `X-Account-Id` ヘッダーで対象アカウントをリクエストごとに明示できるため、タブごとに別のアカウントを操作できる。

---

## 1.9 メッセージ操作の共通 MOVE パイプラインアーキテクチャ

### 1. RFC 6851 IMAP `MOVE` への統一
従来の `COPY` → `STORE \Deleted` → `EXPUNGE` は往復回数が多く途中失敗時の重複・欠損リスクがあるため、移動・振り分け・ごみ箱への削除をすべて **RFC 6851 `MOVE`** に統一している（`MOVE` 非対応サーバーは対象外）。このアプリの操作で受信したメールが消えないよう、ごみ箱の中での削除は画面に出さず、サーバー側でも拒否する。受信したメールを完全に消すのは、メールサービスの自動削除に任せる。このアプリが完全に消すのは古い下書きの置き換えと送信後の片付けだけで、指定 UID だけを `\Deleted` + `UID EXPUNGE` で消す。

### 2. 選択メールとフォルダー全件操作の統合（50 件チャンク分割）
全件操作用の巨大な長時間 API を作るとタイムアウト・メモリ枯渇・中断困難を招くため、クライアント側で UID 配列を 50 件単位に分割して既存のバッチ API を逐次呼び出す設計に統一している。これにより途中中止（Abort）と正確な進捗表示を両立する。

* **失敗の局所化**: 一部のチャンクが失敗しても残りの処理を続け、失敗件数を最後にまとめて表示する。
* **ロック時間の短縮**: 移動・振り分け・削除はフォルダー単位の WriteLock を取るため（「4. フォルダー単位の排他制御とリトライ」を参照）、チャンクごとに解放して、同じフォルダーのメール詳細の取得を長く待たせない。
* **サーバー側上限との関係**: 50 件はクライアントが送る単位であり、サーバー側の上限（100 件）は過大なリクエストを拒否するための安全策である。クライアントの単位は、この上限を超えない値にする。

### 3. キャッシュ整合性（即時破棄と `COPYUID` 引き継ぎ）
* 移動完了時、移動元フォルダーのソートキャッシュと移動した UID 群のヘッダーキャッシュを即時破棄（`evictBatch`）し、孤立キャッシュを防ぐ。
* 振り分け（`batch-dispatch`）で未キャッシュメールのヘッダーを取得した際は、移動元へは保存せず、`IMAPFolder.moveUIDMessages` が返す `AppendUID[]`（`COPYUID`）を使って新 UID へ付け替え、**追加の IMAP 通信ゼロで移動先キャッシュへ直接登録**する。

### 4. フォルダー単位の排他制御とリトライ
連続振り分け等で同一フォルダーに対する詳細取得と `MOVE`/`EXPUNGE` が並行すると IMAP シーケンス番号の繰り上がりでフェッチ失敗が起きるため、[`ImapConnectionFactory`](../src/main/kotlin/com/example/mailapp/service/ImapConnectionFactory.kt) にアカウント×フォルダー単位の `ReentrantReadWriteLock`（詳細取得は ReadLock、移動・削除は WriteLock）を設け、詳細取得には一時エラーの自動リトライを備えている。

ロックは別コンテナや他のメールアプリによる移動には効かない。サーバーが番号の繰り上がりを通知しないと別のメールの本文を取得しうるため、番号で読み取る処理（添付のあるメールや大きなメールの詳細、添付ファイル）では、読み取り後に UID をサーバーへ確認し、違えば取り直す。ヘッダーのキャッシュ保存と既読化は、この確認の後に行う。添付のない小さなメールの詳細と `.eml` は、UID を直接指定して原文を一括取得するため、確認は不要である。このうち詳細は、往復を減らすため原文の取得と同時に既読にする。

### 5. フォルダー役割（`FolderRole`）の厳格化（誤削除防止）
「ごみ処理プロジェクト」のようなユーザー作成フォルダーが「ごみ箱」と誤判定されて削除したメールの移動先になる事故や、下書きと誤判定されてメールが消える事故を防ぐため、**アーカイブ（`ARCHIVE`）と `INBOX` を除き、フォルダー名による特殊ロール判定を行わない**。`TRASH` / `DRAFTS` / `SENT` / `JUNK` は RFC 6154 SPECIAL-USE 属性のみで識別し、判定ロジックを [`FolderRole`](../src/main/kotlin/com/example/mailapp/dto/FolderRole.kt) に集約している。

サーバーへの問い合わせを減らすため、一覧と詳細の表示では、最後に取得したフォルダー一覧の役割を使い、一覧にないフォルダーだけ確認する。削除・移動・振り分けでは、古い役割による誤削除を防ぐため、使い回さず毎回確認する。

### 6. 既読・未読の一括更新（キャッシュ非破棄 ＋ `STORE 1:*`）
* 既読フラグはキャッシュに持たず毎回合成するため、既読/未読を変えてもヘッダーキャッシュを破棄しない。
* フォルダー全件更新（`all: true`）時は Jakarta Mail の `folder.setFlags()` が全件分の `Message[]` を確保して OOM を起こすのを防ぐため、`STORE 1:* +FLAGS.SILENT (\Seen)`（または `-FLAGS.SILENT`）を直接発行する。
* 選択メールの既読/未読・フラグ更新は、UID をまとめて 1 回で更新する軽い処理のため、50 件チャンク分割の対象外とする。分割すると HTTP 往復とフォルダーを開く処理が増えるためである。サーバー側の上限は、表示中のページを全選択しても拒否されないよう、1 ページの件数を下回らない値にする。

### 7. ハイブリッド・ウィンドウ・ソート
IMAP にはサーバー側 `LIMIT`/`OFFSET` ソートがないため、百万通規模のフォルダーで全件 `SORT` による OOM を防ぐ目的で、指定ウィンドウサイズ（`imap.sort-window-size` / `imap.search-sort-window-size`）単位に分割して `INTERNALDATE` を取得・ソートする。総件数がウィンドウサイズを超える場合はサーバー側全件 `SORT` を抑止する。

---

## 1.10 SMTPS 465 SSL メール送信・下書き保存アーキテクチャ

* **SMTPS (465 SSL) 専用**: 暗黙的 SSL/TLS のポート 465 のみをサポートし、認証にはセッション内の IMAP と同じ資格情報を使う。
* **送信済み・下書きの `APPEND`**: 送信成功後は `\Sent` フォルダーへ `APPEND` し、下書きからの送信時は、控えを保存できたときだけ元の下書きを削除する（保存できなければ、送信した内容が手元に残らないため）。下書きの再保存時は新しい下書きを `APPEND` してから旧 UID を削除することで、保存途中の消失を防ぐ。

---

## 1.11 MIME 解析の堅牢化

* **不正 `From` ヘッダーの救済**: 標準の `InternetAddress` が失敗する表記（表示名にクォートなしの `@` を含む等）を検知し、寛容なフォールバック解析で表示名・アドレスを復元する。
* **DSN バウンスメール展開**: `multipart/report` 内の配信ステータス・元メールヘッダーをプレーンテキスト本文へ展開する。

---

## 1.12 バックエンドとフロントエンドの責務境界

API 契約（[`frontend/openapi.json`](../frontend/openapi.json) → [`schema.d.ts`](../frontend/src/api/schema.d.ts)）と SSE を境界として責務を分離する。

| 領域 | バックエンドの責務 | フロントエンドの責務 |
| :--- | :--- | :--- |
| **状態・セッション** | 認証セッション、パスワード暗号化、絶対有効期限判定（画面状態は持たない） | 選択中フォルダー、ページ番号、検索条件、詳細キャッシュ、表示設定（`localStorage`） |
| **取得・検索・ソート** | IMAP 接続、MIME/認証解析、ウィンドウソート、キャッシュ、SSE・先読み配信 | SSE 受信と逐次描画、先読みデータによる末尾補充、表示フォーマット |
| **操作・送信** | `MOVE` 実行、`COPYUID` 引き継ぎ、振り分け設定永続化、SMTPS 送信・`APPEND` | 楽観的更新、連続操作のデバウンス集約、50 件チャンク分割・中止制御 |
| **セキュリティ** | `Authentication-Results` 解析、HTML サニタイズ、RDAP/WHOIS 照会、レート制限・Origin 検証 | `iframe sandbox="allow-same-origin"`＋CSP 隔離、リンククリック捕捉と確認モーダル |

### UI 構成（Base UI + CSS Modules）
* フォーカス閉じ込め・`Escape`・外側クリックなどの振る舞いは共通部品（[`Modal.tsx`](../frontend/src/components/common/Modal.tsx), [`Menu.tsx`](../frontend/src/components/common/Menu.tsx), [`MenuItem.tsx`](../frontend/src/components/common/MenuItem.tsx)）に集約し、モーダルは入力保護のため背景クリックで閉じない。
* **Base UI を直接使ってよいのは、上記の共通部品と `components/menu/` の中だけ**とする（他画面・モーダルからは共通部品経由でのみ利用する）。
* キーボード操作・フォーカス・画面内収まりは jsdom で十分検証できないため、Playwright（[`overlays.spec.ts`](../frontend/e2e/overlays.spec.ts)）で確認する。
* 部品固有のスタイルは部品と同じ場所の `部品名.module.css` に置く。[`styles/`](../frontend/src/styles) にはテーマ変数（[`themes.css`](../frontend/src/styles/themes.css)）と複数部品で共有するクラスだけを置き、新しい部品固有クラスは追加しない（移行前からの画面別 CSS は残っているが拡張しない。色はライト・ダーク両対応のため原則テーマ変数を使う）。
* グローバル CSS は `global` レイヤーに入れているため、同じ要素に両方が当たると詳細度に関係なく `*.module.css` が優先される（ただし `!important` は逆にグローバル側が優先される）。
* `style` 属性は幅・位置など実行時に決まる値だけに使う（固定値は ESLint の `no-restricted-syntax` でエラーになる）。

---

## 1.13 ログイン履歴アーキテクチャ（Redis ZSET）

ログイン試行（成功・失敗）の履歴はアカウント単位で保存し、`cache.type=redis` 時は 1 つのデータ構造で時間範囲トリミングと件数上限トリミングの両方を扱える Redis Sorted Set（`ZSET`、キー: `mail:login-history:{accountKey}`）を使用する。OIDC ログイン時の Vault からのメールアカウント自動復元は重複ノイズを防ぐため記録対象外とする。
