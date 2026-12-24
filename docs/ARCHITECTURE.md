# 1. 全体アーキテクチャ設計 (ARCHITECTURE.md)

## 1.1 システム概要

本システムは、外部の IMAP メールサーバー（IMAP4rev1 および RFC 6851 `MOVE` 拡張対応サーバー）からメールを受信・解析し、セキュアかつ高速に閲覧するための Web メールビューアです。
※ メール移動、振り分け、ごみ箱移動等のメッセージ移動操作には IMAP のネイティブ `MOVE` コマンド（RFC 6851）を使用します。そのため、RFC 6851 `MOVE` に非対応の IMAP サーバーはサポート対象外となります。

* **堅牢なバックエンド**: Spring Boot 3 (Java 25 / Kotlin) + Spring Security による IMAP 通信、HTML サニタイズ、送信ドメイン認証（DMARC/SPF/DKIM/BIMI）の解析、および RDAP / JPRS WHOIS 連携によるドメイン作成日取得。`springdoc-openapi` で OpenAPI 3.1 スキーマを自動生成。
* **高機能なフロントエンド**: Vite 8 + React 18 (TypeScript) による MPA 静的ビルド（`/` と `/mobile/`）。OpenAPI 生成型（`openapi-typescript` / `openapi-fetch`）と TanStack Query によるキャッシュ・状態管理、PC 向け 3モード切替レイアウト、スマホ向け 1画面階層遷移、および安全な外部リンク移動確認モーダルを提供。
* **単一サーバー構成**: Vite の静的ビルド成果物を Spring Boot 内蔵 Tomcat が直接配信。ポート 8080 の単一プロセスで稼働。
* **ロードバランサー非依存の完全ステートレス設計（重要原則）**: アプリケーションは画面状態を持たずクライアントが folder や uid を明示指定する「完全ステートレス設計」を堅持。セッション情報（Spring Session Redis）および3大キャッシュ（ヘッダー、ドメイン情報、ソートインデックス）をすべて Redis にクラスタ共有することで、ロードバランサーから任意のコンテナへ振り分けられても同一動作を保証します。

---

## 1.2 システム構成図

```mermaid
flowchart TD
    subgraph Client["ブラウザ（クライアント）"]
        PC["PC版 UI (/)<br>3モード切替レイアウト"]
        Mobile["スマホ版 UI (/mobile/)<br>1画面階層遷移レイアウト"]
        LinkConfirm["外部リンク確認モーダル (LinkConfirmModal)<br>DMARC警告 & 遷移先登録日表示"]
    end

    subgraph Server["Spring Boot アプリケーション (Port: 8080)"]
        direction TB
        Static["静的ファイル配信<br>(Embedded Tomcat / Vite MPA)"]
        Security["Spring Security (SecurityFilterChain)<br>Deny-by-Default / Headers / CORS / Origin"]
        Controller["機能別 REST Controllers (/api/*)<br>Auth / Folder / MailMessage / DomainInfo / Debug 等"]
        ClientInterface["MailClient (細粒度 Interface 群)<br>(プロトコル非依存クライアント抽象層)"]
        
        subgraph Services["業務サービス層"]
            MailService["ImapMailService<br>(MailClient 実装 / Jakarta Mail)"]
            AuthService["DomainAuthService<br>(SPF / DKIM / DMARC / BIMI 解析)"]
            Sanitizer["HtmlSanitizerService<br>(jsoup による XSS 無害化)"]
            Rdap["RdapService<br>(RDAP / JPRS WHOIS 問い合わせ)"]
            DomainInfoCache["DomainInfoCacheService<br>(ドメイン情報スライディングTTLキャッシュ)"]
            HeaderCache["HeaderCacheService<br>(利用者別ヘッダーサマリーキャッシュ)"]
            StatelessImap["完全ステートレス IMAP 接続<br>(リクエスト毎オンデマンド接続・即時クローズ)"]
        end
        
        Session["HttpSession<br>(認証セッション情報)"]
    end

    subgraph External["外部サービス"]
        IMAP["IMAP メールサーバー<br>(例: imap.example.com:993 SSL/TLS)"]
        RDAP["ICANN RDAP サービス<br>(rdap.org HTTPS)"]
        WHOIS["JPRS WHOIS サーバー<br>(whois.jprs.jp:43 TCP)"]
    end

    PC -->|HTTP GET /| Static
    Mobile -->|HTTP GET /mobile/| Static
    PC -.->|外部リンククリック捕捉| LinkConfirm
    Mobile -.->|外部リンククリック捕捉| LinkConfirm
    PC -->|JSON API / SSE リクエスト| Security
    Mobile -->|JSON API / SSE リクエスト| Security
    LinkConfirm -->|ドメイン登録情報問い合わせ| Security

    Security --> Controller
    Controller --> ClientInterface
    ClientInterface -.->|DI 実装注入| MailService
    Security --> Session
    Controller --> Rdap
    Controller --> HeaderCache
    MailService --> AuthService
    MailService --> Sanitizer
    MailService --> HeaderCache
    MailService --> StatelessImap
    Rdap --> DomainInfoCache
    StatelessImap -->|IMAPS 993 オンデマンド接続| IMAP
    Rdap -->|HTTPS| RDAP
    Rdap -->|WHOIS 43| WHOIS
```

> [!IMPORTANT]
> **スティッキーセッション非依存の完全ステートレス設計**:
> 本システムは、アプリケーション層として画面状態を持たずクライアントが `folder` を明示指定する「完全ステートレス設計」を徹底しています。
> リクエスト毎のオンデマンド IMAP 接続・即時クローズと、Redis による分散セッション（Spring Session）＋3大キャッシュ共有により、リクエストがどのコンテナに振り分けられても同一に処理されます。
> 
> **同一接続パイプラインによる次ページ先回りキャッシュ（Prefetch）**:
> ページネーション一覧取得時、現在ページの50件のストリーミング送信が完了した直後、同一の IMAP 接続・オープンフォルダーを維持したまま、**裏で次ページの50件分のヘッダーを先回りしてヘッダーキャッシュ（Redis/インメモリ）へ事前登録**してから接続をクローズします。Redis に登録されるため、クライアントの次ページ要求が別コンテナに振り分けられても 0ms でキャッシュヒットします。

---

## 1.3 技術スタックと選定理由

| レイヤー | 技術 | 選定理由 |
| :--- | :--- | :--- |
| **言語（サーバー）** | Kotlin 2.5.0 (JVM 25) | Null 安全性・Data Class による簡潔な DTO 実装、高い生産性と Java 25 仮想スレッド（Virtual Threads）標準対応。 |
| **フレームワーク** | Spring Boot 3.5.16 / Spring Security | エンタープライズ標準の信頼性、組み込み Tomcat による単一 JAR 実行、Deny-by-Default 認可と `NimbusJwtDecoder` による OIDC JWT 検証。 |
| **API 契約** | springdoc-openapi 2.9.1 | コントローラー・DTO から OpenAPI 3.1 スキーマ（`frontend/openapi.json`）を自動生成し、フロントエンド型定義の単一情報源とする。 |
| **メール通信** | Jakarta Mail (Angus Mail) 2.0.3 | IMAP4rev1 / UIDFolder に標準対応した業界デファクトのメールクライアントライブラリ。 |
| **セキュリティ・解析** | jsoup 1.24.1 | 安全な HTML パーサー。悪意あるタグ/属性をホワイトリスト方式で完全除去。 |
| **キャッシュストア** | Redis (Spring Data Redis) / インメモリ | `cache.type` 設定による単一環境変数でのインメモリ ⇔ Redis シームレス切り替え。GenericJackson2JsonRedisSerializer による DTO JSON 永続化。 |
| **セッションストア** | Spring Session (Redis) / 組み込みTomcat (インメモリ) | `spring.session.store-type` による単一環境変数での切り替え。複数台スケールアウトやコンテナ再起動時でもログイン状態を完全維持。 |
| **死活監視** | Spring Boot Actuator | ロードバランサー / コンテナ基盤用ヘルスチェックエンドポイント（`/actuator/health`）。 |
| **コンテナ化** | Docker (マルチステージビルド) | Node.js 22 + Gradle/Temurin 25-jdk + Temurin 25-jre-alpine による高効率な単一軽量コンテナ。 |
| **言語（クライアント）** | TypeScript 5 | OpenAPI 生成型（`openapi-typescript`）によるバックエンド DTO との完全同期、実行時エラーの未然防止。 |
| **フロントエンド** | Vite 8 + React 18 / TanStack Query / `openapi-fetch` | MPA 静的ビルドにより常駐 Node.js サーバー不要で Spring Boot から即時配信可能。高速ビルド・Vitest/Playwright テスト連携・宣言的サーバー状態キャッシュを実現。 |
| **スタイル** | CSS Variables (Vanilla CSS) | 外部 CSS ライブラリに依存せず、OS のダークテーマ/ライトテーマに完全追従。 |

---

## 1.4 単一ポート統合 & マルチステージビルド Dockerfile による単一コンテナ化

開発およびクラウド運用のコストを最小化するため、フロントエンドとバックエンドを単一のポート（8080）および単一のコンテナイメージで統合しています。

### 1. 単一ポート統合の仕組み
1. [`frontend/vite.config.ts`](../frontend/vite.config.ts) で `build.outDir: '../src/main/resources/static'` および MPA エントリ（`index.html`, `mobile/index.html`）を指定。
2. `npm run build` を実行すると、生成された HTML/JS/CSS（`assets/*`）が直接 Spring Boot の静的リソース配下に配置される。
3. [`WebConfig.kt`](../src/main/kotlin/com/example/mailapp/config/WebConfig.kt) が `/mobile` へのアクセスを内部フォワードし、Spring Boot 単体でルーティングを完結。
4. ユーザーは `gradle bootRun`（または `./run.sh --build`）だけで、REST API と Web UI の両方を利用可能。

### 2. マルチステージビルド Dockerfile の構造
本プロジェクトルートに配置された [`Dockerfile`](../Dockerfile) は 3 段階のマルチステージビルドを採用しています。
* **Stage 1 (Frontend Build)**:
  `node:22-alpine` をベースに `frontend/` 配下の npm 依存関係をインストールし、Vite MPA 静的ビルド（`npm run build`）を実行。
* **Stage 2 (Backend Build)**:
  Gradle + JDK 25 (`eclipse-temurin:25-jdk`) をベースに、Stage 1 で出力された静的アセットを取り込んで `gradle bootJar --no-daemon` を実行し、単一実行可能 JAR を生成。
* **Stage 3 (Runtime Runner)**:
  極小の `eclipse-temurin:25-jre-alpine` 上にビルド成果物 JAR のみを配置。ポート 8080 を EXPOSE し、タイムゾーン `Asia/Tokyo`（`-Duser.timezone=Asia/Tokyo`）および仮想スレッド（Virtual Threads）有効の Java コマンドで起動。
* **死活監視**:
  ロードバランサーやコンテナ基盤のヘルスチェックパスとして `/actuator/health` を指定可能。

### 3. アーキテクチャ選定理由（単一サーバー統合 BFF 構成を採用した理由）
本システムは、画面配信・OIDC Full BFF・メール業務 API を単一の Spring Boot プロセスに統合する **単一サーバー統合 BFF 構成（Vite MPA + 統合 BFF 構成）** を採用しています。

* **BFF + リソースサーバー分離構成（Token-Mediating BFF + 独立 API サーバー）を選ばなかった理由**:
  * 単一 Web アプリケーション用途に対して、サービス・コンテナ数、デプロイ管理、BFF → リソースサーバー間の通信ホップ、およびトークン中継（`TokenRelay` 等）の運用コストが増加するため。
  * 通常の IMAP サーバー接続では外部リソースサーバーへ OIDC `access_token` を送信する必要がなく、単一プロセス内で「セッション Cookie → Redis セッション / Vault 復元 → IMAP 接続」を最短経路で完結できるため。
* **SSR / RSC フレームワークではなく Vite 静的ビルドを選んだ理由**:
  * ログイン必須のメールクライアントであり SEO が不要であるとともに、一覧操作・リサイズ・スワイプ・キーボード操作・SSE ストリーミング・0ms ローカルキャッシュ表示など操作の大半がクライアント側状態に依存するため。
  * Vite の MPA 静的ビルドを採用することで常駐 Node.js サーバーを不要とし、高速なビルド・テスト（Vitest）と単一 JAR / 単一コンテナ構成のシンプルさを両立できるため。
* **将来のマルチクライアント拡張方針**:
  * 将来 iOS / Android ネイティブアプリや外部クライアント連携が必要になった場合は、まず単一コンテナのまま `Authorization: Bearer <access_token (JWT)>` を受け付けるハイブリッド認証（ブラウザはセッション Cookie、ネイティブ/外部クライアントは Bearer JWT）を追加する方針とします。
  * `/api/*` はすでに画面状態を持たない完全ステートレス REST API であり、認証・アカウント解決も Spring Security（[`SecurityConfig.kt`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt) / [`SessionAccountResolver.kt`](../src/main/kotlin/com/example/mailapp/security/SessionAccountResolver.kt)）に集約されているため、さらなる大規模化が必要になった段階で BFF とリソースサーバーを別コンテナへ分離することも容易です。

---

## 1.5 実装済みハイブリッドキャッシュアーキテクチャ（インメモリ ⇔ Redis 切り替え）

単一サーバーでの軽量運用（開発環境・小規模構成）と、複数台へのスケールアウト運用（本番分散構成）の双方に同一バイナリで対応できる**ハイブリッドキャッシュアーキテクチャ**を実装しています。

```mermaid
flowchart TD
    Client["クライアント"] --> LB["ロードバランサー (LB)"]
    LB --> App1["App インスタンス 1"]
    LB --> App2["App インスタンス 2"]

    subgraph CacheLayer["キャッシュ抽象化レイヤー (HeaderCacheService / DomainInfoCacheService)"]
        direction TB
        Switch{"cache.type 設定<br>(in-memory or redis)"}
        InMemory["InMemory 実装<br>(ConcurrentHashMap)"]
        RedisImpl["Redis 実装<br>(RedisTemplate / JSON)"]
    end

    App1 --> Switch
    App2 --> Switch
    Switch -->|in-memory| InMemory
    Switch -->|redis| RedisImpl

    RedisImpl --> Redis[("Redis キャッシュストア<br>ElastiCache / Dragonfly / Redis 7")]
    App1 -.->|キャッシュミス時| IMAP["IMAP サーバー"]
    App2 -.->|キャッシュミス時| IMAP
```

### 1. 切り替え仕様（`application.properties`）
`cache.type`（環境変数 `CACHE_TYPE`）の指定 1 つで安全に注入コンポーネントが切り替わります。
* **`cache.type=in-memory` (デフォルト)**:
  `InMemoryHeaderCacheService`、`InMemoryDomainInfoCacheService`、および `InMemorySortIndexCacheService` が有効化（`matchIfMissing = true`）。外部キャッシュサーバーなしで即座に動作します。
* **`cache.type=redis`**:
  `RedisConfig`、`RedisHeaderCacheService`、`RedisDomainInfoCacheService`、および `RedisSortIndexCacheService` が有効化。接続先は `REDIS_HOST`、`REDIS_PORT`、`REDIS_PASSWORD`、`REDIS_SSL_ENABLED`、`REDIS_TIMEOUT` 等の環境変数から動的に注入されます。

### 2. キー設計（完全隔離と高速検索）
Redis 内でデータ混同を防ぎ、利用者単位での完全分離と高速バッチ無効化を実現するため、以下のプレフィックス付き階層キー設計を採用しています。
* **メールヘッダー構造化メタデータキャッシュ**:
  `mail:header:{username}:{folder}:{uidvalidity}:{uid}`
  * RFC 3501 Section 2.3.1.1 仕様（「Mailbox name + UIDVALIDITY + UID でメッセージを一意特定」）に完全準拠。
  * キー自体にフォルダーの世代番号（`UIDVALIDITY`）を含めることで、外部クライアント等によるフォルダーの再作成・リネームやスワップに伴う UID 体系の変更時も、古い世代のキャッシュと物理的に衝突せず完全分離されます（古い世代は参照されずTTLで自然失効）。
  * 生ヘッダー全文（`rawAllHeaders`）はキャッシュに含めず、詳細閲覧時にオンデマンド取得することで Redis のメモリ使用量を大幅に削減。
  * これにより、別途 `mail:validity:*` などの整合性管理用キーを保持・比較・パージする必要がなくなり、キャッシュアーキテクチャが極めて堅牢かつシンプルになりました。
  * フォルダー単位の無効化（`evictFolder`）: `mail:header:{username}:{folder}:*`（※更新ボタン押下時、フォルダー削除・リネーム時）
  * ユーザー単位の無効化（`evictUser`）: `mail:header:{username}:*`（※ログアウト時は再ログイン時の高速化のためキャッシュを維持し、TTLで自然失効）
  * メール移動・削除時の即時無効化: メール移動（RFC 6851 `UID MOVE` 前提）および削除（ごみ箱移動・完全削除）完了時、移動元フォルダーのキャッシュから対象 UID のエントリが即座に evict され、画面への残存・不整合を防止。
  * 全クリア（`clear`）: `mail:header:*`
  * **キャッシュ対象フォルダーの最適化（ストレージ効率重視）**:
    * **対象**: 受信トレイ（INBOX）、送信済み（Sent）、ユーザー作成フォルダー（Archive, Work, etc.）
    * **除外**: 下書き（Drafts）、迷惑メール（Junk/Spam）、ごみ箱（Trash/Deleted）
    * **除外の理由**:
      * **下書き**: 編集や自動保存のたびにUIDが使い捨てされ、消滅した古い下書きのゴミキャッシュがRedisに残り続けるのを防ぎ、未確定な機密情報のプライバシーを保護。
      * **迷惑メール・ごみ箱**: 閲覧頻度が極めて低く、一定期間でサーバー側から自動削除されることが多いため、キャッシュ除外によりRedisメモリ消費量を大幅に削減。
* **ドメイン情報（RDAP/WHOIS）キャッシュ**:
  `domain:info:{registrableDomain}`
  * ドメイン単位の無効化（`evict`）: `domain:info:{registrableDomain}`
  * 全クリア（`clear`）: `domain:info:*`
* **ソートインデックスキャッシュ（SORT 非対応 IMAP サーバー用）**:
  `mail:sort:{username}:{folder}:{sort}`
  * RFC 5256 `SORT` 拡張非対応の IMAP サーバーにおいて、一覧取得時に構築したソート済みメッセージシーケンス番号配列（`int[]`）をキャッシュします。
  * `sort.type`（例: `date`, `arrival`, `seq`）ごとに独立管理。
  * メッセージ数同一（`totalMessages == cached.messageCount`）かつ有効期限（120秒）内の場合のみ再利用。
  * フォルダー単位の無効化（`evictSortCache`）: `mail:sort:{username}:{folder}:*`（※更新ボタン押下時、メール移動・削除時、新規受信検知時）
  * Redis に保存されるため、マルチコンテナ構成でリクエストが別コンテナへ分散しても、再ソート計算（全件 fetch & sort）の重複実行を完全に回避します。

### 3. スライディング有効期限（参照によるTTL自動延長）
`HeaderCacheService` および `DomainInfoCacheService` は、参照（`get` / `getBatch`）時に有効期限を受け取るスライディングTTLに対応しています。
* **Redis 実装での動作**:
  * 単一取得: `redisTemplate.opsForValue().getAndExpire(key, slidingTtl)`（Redis の `GETEX` コマンドに相当）
  * バッチ取得: `redisTemplate.executePipelined(...)` 内で各キーに対して `getAndExpire` を発行し、1回のネットワーク往復で取得とTTL延長を同時に完了。
* **TTL設定一覧**:
  | キャッシュ種別 | 保存先（Redis キー） | デフォルトTTL | 有効期限方式 | 主な役割 |
  | :--- | :--- | :--- | :--- | :--- |
  | **① メールヘッダー構造化メタデータキャッシュ** | `mail:header:{user}:{folder}:{uidValidity}:{uid}` | 14日間 (`14d`) | スライディングTTL | 一覧サマリー・詳細メタデータの即時表示、Prefetch先回り登録（※生ヘッダー全文は除外・詳細時オンデマンド取得） |
  | **② ドメイン情報キャッシュ** | `domain:info:{registrableDomain}` | 6時間 (`6h`) | スライディングTTL | SPF/DKIM/DMARC認証結果、BIMIロゴ、WHOIS登録日再利用 |
  | **③ ソートインデックスキャッシュ** | `mail:sort:{user}:{folder}:{sort}` | 120秒 (`120s`) | 固定TTL | `SORT`非対応サーバーでの軽量ソート結果のコンテナ間共有 |

### 4. セッションストアの Redis 共有（Spring Session Redis）と二層タイムアウト
ロードバランサー配下の複数コンテナやサーバー再起動時でもログイン状態をシームレスに維持するため、Spring Session (Redis) によるセッション共有に対応しています。

* **二層セッションタイムアウト設計（セキュリティ強化）**:
  | タイムアウト種別 | 設定プロパティ | デフォルト | 動作仕様 |
  | :--- | :--- | :--- | :--- |
  | **アイドル有効期限 (Idle)** | `server.servlet.session.timeout=${SESSION_TIMEOUT:6h}` | **6時間** | 最後の操作から 6 時間無通信の場合に自動失効（スライディング） |
  | **絶対有効期限 (Max Lifetime)** | `app.session.max-lifetime=${APP_SESSION_MAX_LIFETIME:24h}` | **最長24時間** | 操作中であってもログインから 24 時間経過時に強制ログアウト（401） |
  | **Cookie 保持期限 (Max-Age)** | `server.servlet.session.cookie.max-age=${SESSION_COOKIE_MAX_AGE:24h}` | **24時間** | ブラウザ再起動後もセッション Cookie を最長 24 時間保持 |
  * ログイン成功時にセッション属性 `AUTH_LOGIN_TIME` を記録し、API リクエスト時に経過時間を検証。上限到達時は `session.invalidate()` を呼び出して破棄します。
  * Redis 共有環境でも属性として同期されるため、複数コンテナ間で一貫して正確な24時間失効が機能します。

* **切り替え仕様（`application.properties`）**:
  * **`spring.session.store-type=none` (デフォルト)**:
    従来の組み込み Tomcat による高速なインメモリセッションを使用します。Redis が稼働していないローカル開発環境や単一サーバー構成で外部依存なしに即座に動作します。
  * **`spring.session.store-type=redis`**:
    [`RedisSessionConfig.kt`](../src/main/kotlin/com/example/mailapp/config/RedisSessionConfig.kt) が有効化され、Redis をバックエンドとした分散セッション管理に切り替わります。
* **キー設計と名前空間**:
  * 名前空間: `spring.session.redis.namespace=${SESSION_REDIS_NAMESPACE:mail:session}`
  * セッションデータは `mail:session:sessions:{sessionId}` 配下に保持されます。
* **セッション属性の JSON シリアライズ**:
  * `RedisConfig` および `RedisSessionConfig` に定義された `springSessionDefaultRedisSerializer`（`GenericJackson2JsonRedisSerializer`）により、セッション属性が Jackson 経由で JSON 形式で Redis に保存されます。Redis CLI や監視ツール等で格納情報が直接可視化でき、運用管理性が向上します。
* **コード透過性**:
  * `AuthController` や `SessionAuthenticationFilter` 等のバックエンドコードは標準の `HttpSession` API を介してやり取りするため、セッションストアの切り替えによる既存ロジックの修正は一切不要です。
  * なお、`SecurityConfig` では `NullSecurityContextRepository` を採用しているため、復号済み IMAP パスワードを含む `SecurityContext` が Redis セッションへシリアライズされることはありません。

### 5. スティッキーセッション非依存の完全ステートレス設計と縮退耐障害性
本システムは、**「完全ステートレス設計（画面状態を持たず、クライアントが folder や uid を明示指定）」**をアーキテクチャの根幹として堅持しています。

#### 1. 完全ステートレス設計の徹底
* **画面状態のサーバー非保持**: 選択中フォルダーや閲覧位置などの画面状態はすべてクライアント（SPA）側で管理され、API リクエスト時に `folder` パラメーターとして明示指定されます。
* **リクエスト毎オンデマンド IMAP 接続 & 即時クローズ**: 接続をサーバーコンテナ内に長時間保持（プール）しないため、どのコンテナにリクエストが届いても完全に等価な振る舞いをします。
* **Redis による状態・キャッシュの完全集約**:
  * **認証セッション**: Spring Session によりどのコンテナでもセッション情報・暗号化キーを共有。
  * **ヘッダーキャッシュ**: 前画面や Prefetch で別コンテナがキャッシュしたヘッダー情報を、次リクエストを受け取ったコンテナが 0ms で取得可能。
  * **ソートインデックスキャッシュ**: レガシー IMAP サーバー利用時でも、コンテナAが計算したソート順（シーケンス配列）をコンテナBが Redis 経由でそのまま再利用。

#### 2. ロードバランサーのスティッキーセッションに対する非依存設計
アプリケーション自体はロードバランサーのスティッキーセッションに依存しないため、コンテナのオートスケールイン/アウト、デプロイ時のローリングアップデート、あるいは再ルーティングによってリクエストが別コンテナへ振り分けられても、セッション切断やキャッシュミスは一切発生しません。
また、万が一 Redis 障害等が発生してインメモリ縮退運転（`SESSION_STORE_TYPE=none`、`CACHE_TYPE=in-memory`）へ切り替える場合でも、ロードバランサー側のスティッキーセッションを有効にしておけば、同一クライアントを同一コンテナへ固定してインメモリセッションを維持できます。

### 6. インメモリ方式の制限機構と複数台構成での注意点

以下の制限機構は **コンテナ（プロセス）ごとのインメモリ実装** です。Redis では共有されません。

| 機構 | 実装 | 複数台（N台）での挙動 |
|---|---|---|
| ログイン試行制限 (`LoginRateLimiter`) | アカウント5回 / IP20回 / 15分（`app.security.login.*`） | 実質の上限が最大 N 倍になる。スティッキーセッション有効時は同一クライアントが同一コンテナに集まるため効くが、Cookie を破棄して再試行する攻撃者には N 倍まで許容される |
| IMAP 同時接続制限 (`ImapConnectionLimiter`) | ユーザー8 / サーバー100（`imap.max-connections-*`） | 実質の上限が最大 N 倍になる。IMAP サーバー側の接続上限が厳しい場合は、設定値を「許容上限 ÷ 台数」に調整する |

* いずれも台数が増えても **機能が壊れることはなく、制限が緩くなるだけ** の劣化です。各コンテナ内の過負荷・総当たりに対する保護としては有効です。
* 厳密な全体制限が必要になった場合は、Redis（`INCR` + `EXPIRE` / TTL 付きリースキー）を使った共有実装へ差し替えます。差し替え対象は上記2クラスのみで、呼び出し側（`AuthController` / `ImapConnectionFactory`）の変更は不要な設計です。

#### 複数台構成にするときのアプリ側チェックリスト
1. `SESSION_STORE_TYPE=redis` にする（`none` の場合、別コンテナへの振り分けでログイン状態が失われる）。
2. **全コンテナで同一の `APP_SESSION_ENCRYPTION_KEY` を設定する**（空の場合はコンテナごとに一時鍵が生成され、別コンテナではセッション内のパスワードを復号できず実質ログアウトになる）。
3. リバースプロキシ／ロードバランサー配下でクライアント IP を正しく取得するため `server.forward-headers-strategy=native` 等を設定する（未設定だとログイン試行制限の IP 単位判定がプロキシの IP に集約される）。
4. リバースプロキシ／ロードバランサーが `Host` ヘッダーを書き換えないこと（`SameOriginRequestFilter` が `Origin` と `Host` を照合するため）。

---

## 1.6 メール一覧・詳細とヘッダー構造化メタデータキャッシュの同期アーキテクチャ（UID常時取得 ＋ ヘッダーメタデータ差分キャッシュ）

一覧表示の高速化と新着メールの即時反映、ならびにメール詳細画面の0ms即時ヘッダー表示を両立するため、**「UID・フラグ一覧は毎回IMAPから最新取得し、ヘッダーメタデータ情報はUID単位でキャッシュを利用する」**ハイブリッド同期方式を採用しています。
キャッシュ対象は本文や添付ファイルバイナリ、生ヘッダー全文を除く**「パース済みヘッダー構造化メタデータ項目（Subject, From, To, Cc, Bcc, Date, 添付有無, BIMIロゴ, SPF/DKIM/DMARC認証結果）」**です。生ヘッダー全文（`rawAllHeaders`）はキャッシュせず、メール詳細取得時にオンデマンドで取得します。

```mermaid
sequenceDiagram
    autonumber
    actor User as クライアント
    participant Svc as ImapMailService
    participant Cache as HeaderCacheService (利用者別)
    participant IMAP as IMAPサーバー

    User->>Svc: メール一覧要求 (GET /api/messages?folder=INBOX&page=1 または /api/messages/stream?folder=INBOX)
    Note over Svc,IMAP: リクエスト開始時に IMAP Store をオンデマンド接続
    Svc->>IMAP: getMessageCount() & getMessages(start, end)
    Svc->>IMAP: fetch(UID, FLAGS) 高速一括取得
    Note over Svc,IMAP: UIDと既読フラグのみ取得 (数ミリ秒・最小負荷)
    Svc->>Cache: getBatch(username, folder, uidValidity, uids)
    alt 全UIDがキャッシュにヒット
        Cache-->>Svc: キャッシュ済みヘッダーメタデータ返却
    else 新着メール等でキャッシュ未登録のUIDが存在
        Cache-->>Svc: キャッシュ済みヘッダー返却 (差分通知)
        Svc->>IMAP: fetch(ENVELOPE, CONTENT_INFO, HEADERS) ※未登録UIDのみ一括取得
        Svc->>Cache: putBatch(username, folder, uidValidity, 新規ヘッダーメタデータ)
    end
    Svc->>Svc: 最新のSEENフラグを合成し、軽量な一覧サマリーリスト(MailSummaryDto)を組み立て
    Svc-->>User: メール一覧レスポンス (MailPageDto または SSE ストリーム)
    Note over Svc,IMAP: 一覧取得完了時に IMAP 接続を即座にクローズ (ステートレス)

    Note over User,Svc: メール選択時: クライアント側で一覧のメタデータ(From/To/Cc/認証)を即時0msレンダリング
    User->>Svc: メール詳細要求 (GET /api/messages/{uid}?folder=INBOX)
    Note over Svc,IMAP: 詳細要求時に IMAP Store をオンデマンド接続
    Svc->>Cache: get(username, folder, uidValidity, uid)
    Note over Svc,Cache: ヘッダー構造体・認証結果をキャッシュから再利用
    Svc->>IMAP: 本文・添付ファイル・生ヘッダー全文(オンデマンド)を取得 (BodyExtractor / getAllHeaders)
    Svc-->>User: メール詳細レスポンス (MailDetailDto: 本文 + 生ヘッダー全文)
    Note over Svc,IMAP: 詳細取得完了時に IMAP 接続を即座にクローズ (ステートレス)
```

1. **新着メールの即時検知**:
   * メッセージ総数（`folder.getMessageCount()`）およびページ内の UID 一覧を毎回必ず IMAP サーバーから取得するため、新着メールが届いた瞬間に即座に検知・一覧最上部に表示されます。
2. **一覧レスポンス（`MailSummaryDto`）の軽量化と生ヘッダー全文キャッシュ廃止・詳細オンデマンド取得設計**:
   * 生ヘッダー全文（`rawAllHeaders`）は、一覧のネットワーク転送サイズおよび Redis のメモリ消費量を劇的に削減するため、**キャッシュ（`CachedHeaderDto`）および一覧レスポンス（`MailSummaryDto`）から完全に除外**します。
   * 「ヘッダーを確認 ▼」アコーディオンで表示する生ヘッダー全文は、メール詳細 API（`GET /api/messages/{uid}?folder=...` の `MailDetailDto`）呼び出し時に IMAP サーバーからオンデマンドに直接取得して返却する設計とします。
   * 一方で、件名・差出人構造体（`FromHeaderDto`）・宛先（`to`）・Cc・Bcc・日時・DMARC 認証結果（`authResult`）等の構造化メタデータは一覧レスポンスに維持されるため、メールをクリックした瞬間にヘッダー枠をチラつきなく即時描画する **0ms プリレンダリング体験を完全に両立**します。
3. **ヘッダー構造化メタデータの包括的キャッシュ（CachedHeaderDto & FromHeaderDto）**:
   * 未登録のUIDに対しては `org.eclipse.angus.mail.imap.IMAPFolder.FetchProfileItem.HEADERS`（`BODY.PEEK[HEADER]`）、`ENVELOPE`、`CONTENT_INFO` を指定して1回のIMAPコマンドでヘッダーメタデータを一括取得。
   * **Fromヘッダー全体を構造化（`FromHeaderDto`: 表示名 `name`, アドレス `address`, ドメイン `domain`, 生文字列 `raw`）**してキャッシュに保持。
   * さらに件名、宛先（To）、Cc、返信先（Reply-To）、作成日時（sentDate: Dateヘッダー）、受信日時（receivedDate / internalDate: IMAP INTERNALDATE）、添付有無、BIMIロゴ、完全なSPF/DKIM/DMARC/BIMI認証結果（`DomainAuthDto`）をキャッシュに保持します（※生ヘッダー全文 `rawAllHeaders` はキャッシュから除外）。
4. **既読/未読状態のリアルタイム追従**:
   * UID と同時に IMAP 標準の `FLAGS` を取得し、キャッシュされたヘッダー情報と合成するため、他端末やWebメールで既読にした状態もリアルタイムに一覧へ反映されます。
5. **厳格な利用者別隔離**:
   * キャッシュは第1階層のキーを `username`（ログインアカウント名）として完全に分離管理されており、他ユーザーのヘッダー情報と混同・漏洩することは構造上あり得ません。
6. **スライディング有効期限（参照によるTTL自動延長）**:
   * `HeaderCacheService` および `DomainInfoCacheService` は、データ保存時のみならず取得（参照）時にも有効期限を受け取れるシグネチャ（`get(..., slidingTtl)` / `getAndExpire(...)`、`getBatch(..., slidingTtl)` / `getBatchAndExpire(...)`）を備えています。
   * メール一覧の表示や詳細メールの閲覧など、アクティブに参照されている間は自動的にキャッシュ有効期限が延長され、インメモリおよび Redis（`GETEX` / パイプライン）の双方でシームレスにスライディングTTL運用が行われます。
7. **SSE ストリーミング（`/api/messages/stream`）の単一接続ライフサイクル**:
   * 10件（1チャンク）ごとの再接続を繰り返すのではなく、「1回の SSE リクエストの間だけ同一の 1 つの IMAP 接続（`Store` / `Folder`）を開いて維持し、全チャンクのストリーミング完了（またはクライアント側での切断）を検知した時点で `try-finally` により即座に IMAP 接続をクローズする」完全ステートレスなライフサイクルを採用します。これにより、ストリーミング中の不要な接続オーバーヘッドを排除しつつ、接続リークを防止します。

---

## 1.7 プロトコル非依存クライアント抽象化（細粒度 MailClient）と機能別コントローラー設計

本システムでは、**依存性逆転の原則（DIP）** と **インターフェース分離の原則（ISP）** に基づき、コントローラー層を機能単位に分割（`AuthController`, `FolderController`, `MailMessageController`, `MailSendController`, `DomainInfoController`, `DebugController`, `SortRuleController`, `AiAnalysisController`, `LoginHistoryController`, `OAuthController`）し、メールクライアント層も責務ごとの細粒度インターフェース（`MailConnectionClient`, `MailFolderClient`, `MailMessageQueryClient`, `MailMessageDetailClient`, `MailMessageCommandClient`）とそれらを束ねる `MailClient` で抽象化しています。

### クラス構成と依存関係図

```mermaid
classDiagram
    direction TB

    class AuthController {
        -MailConnectionClient connectionClient
        +getStatus()
        +login(LoginRequest)
        +logout()
        +switchAccount(...)
        +removeAccount(...)
    }

    class FolderController {
        -MailFolderClient folderClient
        +getFolders()
        +getFolderCounts()
        +createFolder(...)
        +renameFolder(...)
        +deleteFolder(...)
        +appendEml(...)
        +getQuota()
    }

    class MailMessageController {
        -MailMessageQueryClient queryClient
        -MailMessageDetailClient detailClient
        -MailMessageCommandClient commandClient
        +getEmails(...)
        +streamEmails(...)
        +getMessageDetail(uid, folder)
        +batchFlagMessages(...)
        +batchSeenMessages(...)
        +batchMoveMessages(...)
        +batchDeleteMessages(...)
        +batchDispatchMessages(...)
    }

    class MailClient {
        <<interface>>
        extends MailConnectionClient
        extends MailFolderClient
        extends MailMessageQueryClient
        extends MailMessageDetailClient
        extends MailMessageCommandClient
    }

    class MailFolder {
        <<interface>>
        +fullName() String
        +name() String
        +holdsMessages() boolean
        +messageCount() Integer
        +unreadCount() Integer
        +uidNext() Long
        +role() FolderRole
    }

    class FolderDto {
        <<record>>
        -String fullName
        -String name
        -boolean holdsMessages
        -Integer messageCount
        -Integer unreadCount
        -Long uidNext
        -FolderRole role
    }

    class ImapMailService {
        -ImapProperties imapProperties
        -connectStore(username, password) Store
        -wrapException(Exception) MailClientException
    }

    class MailClientException {
        <<RuntimeException>>
        +MailClientException(message, cause)
    }

    class MailAuthenticationException {
        <<MailClientException>>
        +MailAuthenticationException(message, cause)
    }

    AuthController --> MailClient : MailConnectionClient 経由で依存
    FolderController --> MailClient : MailFolderClient 経由で依存
    MailMessageController --> MailClient : Query/Detail/Command Client 経由で依存
    MailClient <|.. ImapMailService : 実装 (implements)
    MailFolder <|.. FolderDto : 実装 (implements)
    MailClient ..> MailFolder : モデル受渡
    MailClient ..> MailClientException : throws
    MailClientException <|-- MailAuthenticationException : 継承 (extends)
    ImapMailService ..> MailClientException : 内部例外(MessagingException)を変換してスロー
```

### 設計上のメリットと将来の拡張性

1. **プロトコル完全隠蔽と責務分離**:
   * コントローラー層には `jakarta.mail.*` の import が一切存在せず、戻り値・引数も型付き DTO（`FolderDto` / `MailDetailDto` / `SessionStatusResponseDto` 等）に完全に正規化されています。認証済みアカウントの注入も `@CurrentMailAccount` 引数リゾルバーで統一されています。
   * 下位層で発生したプロトコル固有の例外（`MessagingException` や `AuthenticationFailedException`）は、`ImapMailService` の境界で `MailClientException` / `MailAuthenticationException` へ自動変換され、`GlobalExceptionHandler` が統一形式の `ApiErrorResponse` へ変換します。
2. **将来のプロバイダー拡張（Gmail API / Microsoft Graph API）**:
   * 将来 Gmail REST API や Microsoft Graph API、JMAP（RFC 8620）等に対応する場合でも、`MailClient`（または必要な細粒度インターフェース群）を実装したクライアントを追加し、Spring DI で差し替えるだけで対応が可能です。
3. **単体テスト・モック化の容易性**:
   * 各機能別コントローラーテスト（`AuthControllerTest`, `FolderControllerTest`, `MailMessageControllerTest` 等）では、必要な細粒度インターフェースのみを `@MockitoBean` でモックして高速に検証できます。

---

## 1.8 複数サーバー & 複数アカウント対応（右上アカウントメニュー切り替えアーキテクチャ）

本システムは、複数の異なるメールサーバー（会社用、個人用、テスト用など）および複数アカウントのメールボックスを同時に開き、**トップバー右上のアカウントメニュー内からワンクリックで切り替えて閲覧・操作できるマルチサーバー・マルチアカウント機能**を備えています。

```mermaid
flowchart TD
    subgraph Browser["ブラウザ UI (SPA)"]
        MenuBtn["右上アカウントメニューボタン (👤)"]
        subgraph MenuDropdown["メニュー内アカウント一覧"]
            Acc1["[ ✓ user1@company.com (corporate) ] - Active"]
            Acc2["[ ✉ user2@personal.net (personal) ]"]
            AccAdd["[ + 追加 ]"]
        end
        MenuBtn --> MenuDropdown
        Acc2 -.->|クリック切替| Switch["POST /api/accounts/switch<br>または X-Account-Id ヘッダー"]
    end

    subgraph LoadBalancer["ロードバランサー / リバースプロキシ"]
        RR["ステートレス負荷分散<br>(スティッキーセッション非依存)"]
    end

    subgraph Cluster["Spring Boot コンテナ群"]
        ContainerA["App コンテナ A"]
        ContainerB["App コンテナ B"]
    end

    subgraph RedisStore["Redis クラスタ"]
        SessionStore["Spring Session<br>AUTH_ACCOUNTS: Map&lt;accountId, UserAccountSession&gt;<br>AUTH_ACTIVE_ACCOUNT_ID: 'personal:user2@personal.net'"]
        HeaderStore["ヘッダーキャッシュ<br>mail:header:personal:user2@personal.net:...<br>mail:header:corporate:user1@company.com:..."]
        SortStore["ソートインデックスキャッシュ<br>mail:sort:personal:user2@personal.net:..."]
    end

    Browser -->|HTTP リクエスト| RR
    RR --> ContainerA
    RR --> ContainerB
    ContainerA <--> RedisStore
    ContainerB <--> RedisStore
```

### 1. 要件と設計原則

1. **サーバー定義のプロパティ管理**:
   * ホスト名、ポート番号、SSL/TLS、STARTTLS などの接続設定セットは、`application.properties` または環境変数により複数定義可能（`imap.servers[i]`）。
   * ユーザーはログインまたはアカウント追加時に、定義済みサーバープロファイルの中から選択します。
2. **アカウント単位の個別認証とメニュー内切り替え**:
   * ヘッダーのアカウントメニュー（`👤`）内の「アカウント設定」サブメニューにログイン済みアカウント一覧を一覧表示。
   * 余計なタブバーで画面領域を圧迫せず、**アカウント名（`username`）で明確に区別**。
   * サブメニュー内の「`＋ アカウントを追加`」ボタンからモーダルを開き、別アカウント・サーバーを追加可能。
   * 各アカウントの `×` ボタンにより個別ログアウト（接続解除）も可能。
3. **スティッキーセッション非依存の完全維持（完全ステートレス設計）**:
   * 複数アカウント・複数サーバーを同時保持しても、アプリケーションはロードバランサーのスティッキーセッションに依存しません。
   * 各アカウントの接続情報（`UserAccountSession`: 暗号化パスワード、サーバーID、ログイン時刻）は Spring Session（Redis）に集約共有されます。
   * クライアントは `X-Account-Id` リクエストヘッダー（またはアクティブアカウントセッション属性）により対象アカウントを指定し、リクエスト単位でオンデマンドに該当サーバーへ接続・即時切断します。
4. **アカウント・サーバー間でのキャッシュ完全分離**:
   * Redis 上のキャッシュキー設計を拡張し、ユーザーキー部分を `{serverId}:{username}` でプレフィックス化:
     * ヘッダーキャッシュ: `mail:header:{serverId}:{username}:{folder}:{uidValidity}:{uid}`
     * ソートインデックスキャッシュ: `mail:sort:{serverId}:{username}:{folder}:{sort}`
   * これにより、同一ユーザー名が異なるサーバーに存在する場合でも、キャッシュデータの混同やリークが構造上発生しません。

### 2. データ構造と API 仕様

* **アカウントセッション保持 (`UserAccountSession`)**:
  ```kotlin
  data class UserAccountSession(
      var id: String? = null,                // "serverId:username"
      var serverId: String? = null,          // "corporate", "personal", etc.
      var username: String? = null,          // ログインアカウント名
      var encryptedPassword: String? = null, // AES-256 GCM 暗号化済みパスワード
      var loginTime: Long = 0L               // ログイン時刻（最長24時間有効期限判定用）
  ) : Serializable
  ```
* **セッション管理エンドポイント**:
  * `GET /api/status`: 利用可能なサーバー定義一覧（`servers`）、現在ログイン中のアカウント一覧（`accounts`）、アクティブなアカウントID（`activeAccountId`）を返却。
  * `POST /api/login`: 指定の `serverId`・`username`・`password` で IMAP 疎通確認を行い、成功時にセッションへアカウントを追加してアクティブ化。
  * `POST /api/accounts/switch`: 指定の `accountId` へアクティブアカウントを切り替え。
  * `DELETE /api/accounts/{accountId}`: 指定のアカウントをセッションから削除。なお、最後の1件を削除しようとした場合は `400 Bad Request` を返し、ログアウト（`POST /api/logout`）の利用を案内します。

---

## 1.9 メッセージ操作の共通 MOVE パイプラインアーキテクチャ（移動・振り分け・削除・フォルダー全件操作の統合設計）

本システムにおけるメッセージの「手動フォルダー移動」「ルール振り分け」「削除（ごみ箱移動）」は、プロトコル上および概念上、すべて同一の **RFC 6851 IMAP `MOVE` コマンドを核とした統一パイプライン** として設計されています。

さらに、「選択メール（単数・複数）」に対する操作と「フォルダー全件操作（全件振り分け・フォルダーを空にする）」も、同一のバッチパイプラインに完全統合されています。

```mermaid
flowchart TD
    subgraph ClientUI["クライアント（UI層）"]
        SingleSelect["単一メール選択<br>(即時実行 + Toast通知)"]
        MultiSelect["複数メール選択 (N件)<br>(確認ダイアログ)"]
        FolderAll["フォルダー全件操作<br>(全件振り分け / フォルダーを空にする)"]
        
        BatchModal["BatchOperationModal<br>(確認 → 50件チャンク進捗 → 結果表示)"]
    end

    subgraph API["REST API（共通バッチインターフェース）"]
        direction TB
        MoveAPI["POST /api/messages/batch-move<br>{ folder, targetFolder, uids }"]
        DispatchAPI["POST /api/messages/batch-dispatch<br>{ folder, uids }"]
        DeleteAPI["POST /api/messages/batch-delete<br>{ folder, uids }"]
    end

    subgraph Backend["バックエンド業務層 (ImapMailService)"]
        RuleEngine["MailSortRuleService<br>(ヘッダー照合 & 宛先解決)"]
        TrashResolver["findTrashFolder<br>(ごみ箱フォルダー解決)"]
        DirectTarget["指定先フォルダー"]
        
        MovePipeline["統一 MOVE パイプライン<br>(IMAPFolder.moveMessages)"]
        Expunge["完全消去<br>(\\Deleted + EXPUNGE)"]
        EvictCache["キャッシュ即時破棄<br>(evictSortCache & headerCache)"]
    end

    subgraph IMAPServer["IMAP サーバー"]
        NativeMove["RFC 6851 UID MOVE"]
    end

    SingleSelect -->|"uids: [uid]"| API
    MultiSelect --> BatchModal
    FolderAll -->|確認後| BatchModal
    BatchModal -->|50件単位チャンク逐次呼出| API

    MoveAPI --> DirectTarget
    DispatchAPI --> RuleEngine
    RuleEngine -->|合致先 or Archive| MovePipeline
    DeleteAPI -->|通常時| TrashResolver
    TrashResolver -->|Trash先| MovePipeline
    DeleteAPI -->|移動元がTrashの場合のみ| Expunge
    DirectTarget --> MovePipeline

    MovePipeline --> EvictCache
    MovePipeline -->|アトミック移動| NativeMove
```

### 1. 概念・プロトコルレベルの統合（RFC 6851 IMAP MOVE）

従来の IMAP クライアントで行われていた `COPY` → `STORE \Deleted` → `EXPUNGE` の 3 段階処理は、ネットワーク往復の多さと途中で失敗した際のメール重複・欠損リスクを孕んでいました。本システムでは、メッセージの移動を伴うすべてのユースケースを **RFC 6851 IMAP `MOVE` コマンド** に一本化しています。

| 操作種別 | API エンドポイント | 宛先フォルダーの決定ルール | 実行プロトコル | 備考 |
| :--- | :--- | :--- | :--- | :--- |
| **① 手動移動** | `POST /api/messages/batch-move` | クライアントが明示指定したフォルダー（`targetFolder`） | RFC 6851 `MOVE` | 移動元・先ともに Sent / Drafts は禁止 |
| **② 振り分け** | `POST /api/messages/batch-dispatch` | `MailSortRuleService` のルール照合結果（未合致時は `Archive`） | RFC 6851 `MOVE` | 送信元・件名等のヘッダーメタデータから判定。移動先が現在と同一なら No-op スキップ |
| **③ 削除** | `POST /api/messages/batch-delete` | ごみ箱フォルダー（RFC 6154 `\Trash` 属性のみで厳格特定） | RFC 6851 `MOVE` | 移動元がすでにごみ箱の場合は完全消去（`\Deleted` + `EXPUNGE`） |

これにより、バックエンドでは宛先フォルダーの解決ロジック（直接指定、ルール判定、ごみ箱解決）の違いのみが存在し、メールメッセージの実移動とキャッシュ整合性破棄（`evictSortCache`）は完全に同一のパイプラインとして振る舞います。

### 2. 対象スコープの統合（選択メール vs フォルダー全件）

全件処理を行うために専用の巨大な一括処理 API を新設すると、長時間接続によるタイムアウトやメモリ枯渇、中断処理（Abort）の困難さが生じます。  
本システムでは、**「全件操作も選択メールと同一のバッチ操作パイプラインへ合流させる」** アーキテクチャを採用しています。

1. **対象 UID 配列の 50件チャンク分割**:
   * クライアントは対象メッセージの UID 配列を 50件単位のチャンク（`BATCH_CHUNK_SIZE = 50`）に分割して逐次送信します（なお、既読/未読の一括変更 `batch-seen` ではサーバー側の `all: true` 一括処理にも対応）。
   * ループ内で既存のバッチ API（`/api/messages/batch-dispatch` または `/api/messages/batch-delete`）を逐次呼び出します。
3. **利点**:
   * **安全な中断（Abort）**: ユーザーが進行中に `[ 中止 ]` ボタンを押した場合、現在のチャンク完了をもって安全に停止できます。
   * **正確な進捗フィードバック**: サーバー側の処理完了に合わせて、UI のプログレスバーと処理件数がリアルタイムに進行します。
   * **バックエンドのシンプル化**: バックエンドは単一のバッチ API シグネチャ（`{ folder, uids }`）を提供するだけで、選択メール操作とフォルダー全件操作の両方を完全に満たします。

### 3. フロントエンドの統一フィードバック体験（BatchOperationModal）

UI 層では、移動・振り分け・削除およびフォルダー全件操作のすべてに対して、一貫したユーザー体験を提供します。

* **1件操作時**: 確認ダイアログを挟まず即時実行（楽観的UI更新）し、完了時に自動消去トースト（`Toast.tsx`）を表示。
* **複数件・全件操作時**:
  * [`BatchOperationModal.tsx`](../frontend/src/components/modals/BatchOperationModal.tsx) を導入し、**「確認 (confirm) → 進行中 (processing) → 完了結果 (completed)」の 3 段階を単一モーダル内でシームレスに切り替え**。
  * 画面暗転（オーバーレイ）の解除と再表示が起きないため、画面のチラつき（flicker）が一切発生しません。
  * 処理中はブラウザ離脱防止（`beforeunload`）を自動有効化し、誤ったタブ閉じによる処理中断を防止。

### 4. キャッシュの完全整合性保証（移動元キャッシュ即時破棄と `COPYUID` による移動先キャッシュ直接引き継ぎ）

メッセージのフォルダー間移動（手動移動・振り分け・ごみ箱移動）に伴うキャッシュのライフサイクルを厳密に制御しています。

1. **移動元ヘッダーキャッシュの即時一括破棄 (`evictBatch`)**:
   * メールの移動完了時、移動元フォルダーのソートインデックスキャッシュ（`evictSortCache`）だけでなく、移動した UID 群のヘッダーメタデータキャッシュも `headerCacheService.evictBatch(userKey, sourceFolder, uidValidity, uids)` により即座に破棄。
   * これにより、移動元フォルダーに消滅したはずの古いメールのキャッシュが TTL まで残り続ける「孤立キャッシュ（キャッシュリーク）」を完全に防止します。
2. **振り分け時の移動元フォルダーへの不要キャッシュ保存防止**:
   * 振り分け（`batch-dispatch`）では、ルール判定のために未キャッシュのメールのヘッダーを IMAP から取得します。
   * これから別フォルダーへ移動することが確定しているメールであるため、取得したヘッダーは移動元フォルダーのキャッシュには保存せず、次の `COPYUID` 引き継ぎによって移動先フォルダーのキャッシュへ直接保存します。
3. **`COPYUID`（RFC 4315 `UIDPLUS` + RFC 6851 `MOVE`）による移動先キャッシュへの直接引き継ぎ**:
   * `IMAPFolder.moveUIDMessages` が返す `AppendUID[]`（移動先フォルダーの `uidvalidity` と新しく採番された `uid`）を利用し、移動元の `CachedHeaderDto` を `withUid(destUid)` で新 UID に付け替えて、**追加の IMAP 通信ゼロで移動先フォルダーのキャッシュ（`headerCacheService.putBatch`）へ即座に登録**します。
   * これにより、移動や振り分けの直後に移動先フォルダー（Archive 等）を開いた際にも、再 FETCH なしで 100% キャッシュヒットします。
   * また、採番された移動先 UID リストをサーバー側の [`NewMailStateService`](../src/main/kotlin/com/example/mailapp/service/NewMailStateService.kt)（Redis `mail:newstate:*`、未構成時はインメモリ）へ記録することで、`/api/folders/counts` 取得時に前回の `UIDNEXT` からの増加分が「自身の移動によるものか」「外部からの本物の新着メールか」を UID 単位で厳密に区別し、外部新着件数のみを `recentCount` として返却します（初回アクセス時はベースライン保存のみ行い通知しません）。

### 5. 振り分けルール管理・永続化とフォルダー単位排他制御

1. **アカウント別ルール永続化 (`SortRuleRepository`)**:
   * `cache.type` に応じて、[`RedisSortRuleRepository`](../src/main/kotlin/com/example/mailapp/service/cache/RedisSortRuleRepository.kt)（`mail:sort-rules:{userKey}`、TTL なし永続保存）または [`InMemorySortRuleRepository`](../src/main/kotlin/com/example/mailapp/service/cache/InMemorySortRuleRepository.kt)（テスト用メモリ保持）へ自動切り替え。
   * [`DefaultMailSortRuleService`](../src/main/kotlin/com/example/mailapp/service/DefaultMailSortRuleService.kt) が登録ルール（最大 50 件）を先頭から順に評価し、AND 条件（`FROM`: 表示名含む全体、`TO_OR_CC`: 宛先または Cc、`SUBJECT`: 題名、各条件に大文字・小文字区別設定）にすべて合致した最初のルールの移動先フォルダーを返却します（非合致時は `Archive` 等へ退避、未作成フォルダーは実行時に自動作成）。
2. **`<wmsieve>` XML インポート／エクスポート**:
   * [`SortRuleXmlParser`](../src/main/kotlin/com/example/mailapp/service/SortRuleXmlParser.kt) はバイナリストリームを直接解析することで `UTF-8` / `EUC-JP` / `Shift_JIS` 等の XML 宣言エンコーディングを自動判別し、XXE（外部エンティティ参照）を無効化しています。非対応条件や上限超過時は全体をエラー拒否し、既存ルールを保護します。
   * [`SortRuleXmlExporter`](../src/main/kotlin/com/example/mailapp/service/SortRuleXmlExporter.kt) は `standalone="yes"`（UTF-8）の `<wmsieve>` XML として再インポート可能な形式で出力します。
3. **フォルダー単位の `ReentrantReadWriteLock` と一時エラーリトライ**:
   * 連続振り分け時などに、メール詳細取得（`fetchMailDetailByUid`）と移動元フォルダーの `IMAP MOVE` / `EXPUNGE`（`dispatchMessages` / `moveMessagesWithResult` / `deleteMessages`）が同一フォルダー上で並行実行されると、IMAP シーケンス番号の繰り上がりにより `Failed to fetch headers` や別メール本文の混入が起きるリスクがあります。
   * [`ImapConnectionFactory`](../src/main/kotlin/com/example/mailapp/service/ImapConnectionFactory.kt) にアカウント×フォルダー単位の `ReentrantReadWriteLock`（詳細取得は ReadLock、移動・振り分け・削除は WriteLock）を導入し、さらに `fetchMailDetailByUid` には一時的 IMAP フェッチエラーの自動リトライ（最大 3 回）を備えることで整合性を保証しています。

### 6. フォルダー役割（FolderRole）の安全性設計（誤削除防止）

ユーザー作成のカスタムフォルダーに対する誤判定事故を防止するため、役割判定の厳格化を行っています。

1. **従来の潜在リスクと課題**:
   * 従来のフォルダー名キーワード部分一致（`contains` / パターン一致）では、ユーザーが作成した「ごみ処理プロジェクト」「契約書下書きレビュー」「メルマガ送信ログ」などの通常フォルダーが、「ごみ箱」「下書き」「送信済み」として誤判定されるリスクがありました。
   * 中でも最も致命的なのは「ごみ箱」の誤判定であり、**ユーザーの自作フォルダー内でメールを削除した際に、ごみ箱移動ではなくサーバー上から即時完全消去（永久削除）されてしまう危険**が存在しました。
2. **安全性のための厳格化方針（案Aの適用）**:
   * **アーカイブ（`ARCHIVE`）および標準予約名（`INBOX`）を除き、フォルダー名による特殊ロール判定を全廃**。
   * ごみ箱（`TRASH`）、下書き（`DRAFTS`）、送信済み（`SENT`）、迷惑メール（`JUNK`）の判定は、**RFC 6154 SPECIAL-USE 属性（`\Trash`, `\Drafts`, `\Sent`, `\Junk` 等）のみで厳格に識別**します。
   * これにより、ユーザーが日常業務でどのような名称のフォルダーを作成しても通常フォルダー（`OTHER`）として安全に扱われ、誤った完全削除や移動制限の巻き添えを 100% 防止します。
3. **ドメインモデルへの判定責務集約（Single Source of Truth）**:
   * サービス層（`ImapMailService`）に散在していた「完全削除か」「移動制限か」「振り分け除外か」「キャッシュ対象外か」「システムフォルダーか」の個別条件式を、すべて [`FolderRole`](../src/main/kotlin/com/example/mailapp/dto/FolderRole.kt) enum のドメインメソッド（`isPermanentDelete()`, `isMoveRestricted()`, `isDispatchRestricted()`, `isCacheExcluded()`, `isSystem()` 等）に集約。
   * これにより、特殊フォルダー判定のルール変更や追加時にビジネスロジックのあちこちを修正する必要をなくし、カプセル化と安全性を担保しています。

### 6. 未読・既読の一括更新アーキテクチャ（選択メール & フォルダー全件）

メールの既読（`\Seen`）フラグの更新は、メッセージ移動（MOVE）とは異なりメッセージ本文やヘッダーの不変メタデータに影響を与えないため、独自の最適化パイプラインを採用しています。

1. **ヘッダーキャッシュ非破棄（動的フラグ合成）**:
   * Redis / インメモリ上の `CachedHeaderDto` は件名・差出人・日付などの不変メタデータのみを保持します。
   * 一覧表示時、IMAP から取得したリアルタイムなフラグ配列（`seenFlags`）とヘッダーキャッシュをメモリ上で動的合成（`header.toSummary(isSeen, isFlagged)`）するため、**既読/未読を一括更新してもヘッダーキャッシュの再取得や破棄が一切発生せず、キャッシュヒット率 100% を維持**します。
2. **フォルダー全件の超高速一括更新 (`all: true`)**:
   * 単一または複数選択時の既読化は `POST /api/messages/batch-seen`（`uids: [1, 2, ...]`）で実行されます。
   * フォルダー全件既読化時は、Jakarta Mail の標準 `folder.setFlags()` が内部で全件分の `Message[]` 配列を確保・生成してしまう問題（100万件時の OOM リスク）を回避するため、`IMAPFolder.doCommand()` 経由で低レベルプロトコルコマンド **`STORE 1:* +FLAGS.SILENT (\Seen)`**（または `-FLAGS.SILENT`）を直接発行します。
   * `.SILENT` 接尾辞により、サーバーからの 100 万件の FETCH レスポンスを抑止し応答はわずか 1 行（`OK`）のみとなるため、百万通規模のフォルダーであっても **Message オブジェクト生成ゼロ・通信量最小・ゼロミリ秒台** で安全に完了します。
3. **フロントエンドの楽観的未読数連動**:
   * 実行と同時に、画面上の一覧の未読表示およびフォルダー一覧の未読バッジ（`unreadCount`）を即座に `0`（または未読化時は `messageCount`）に書き換え、軽快な操作感を提供します。

### 7. 百万通スケールに耐えるハイブリッドウィンドウ・ソートアーキテクチャ

標準の IMAP プロトコル（RFC 3501）には SQL のような「`LIMIT` / `OFFSET` を指定したサーバー側ページネーションソート」が存在せず、`SORT` コマンドを発行すると全件分の配列が返却される仕様です。このため、百万通（1,000,000通）規模のフォルダーではヒープ枯渇（OOM）やタイムアウトが不可避となります。
本システムでは、日常のユーザー体験を 100% 維持しながら百万通フォルダーでも 0.01 秒で開く**「ハイブリッド・ウィンドウ方式」**を採用しています。

1. **ブロック単位ソート（チャンク・ウィンドウ・ソート）**:
   * 通常一覧は `imap.sort-window-size`（デフォルト 5,000 件）、検索結果は `imap.search-sort-window-size`（デフォルト 5,000 件）のウィンドウ単位でシーケンス範囲を分割します。
   * 閲覧中のページが属するウィンドウ（`windowIndex = offset / windowSize`）のメッセージのみを対象に `INTERNALDATE`（受信日時）を取得し、ブロック内でソートインデックスを構築（キャッシュキーは `$sort` または `$sort:w$windowIndex`）。
   * 1 ウィンドウあたりのソートインデックスは数 KB であり、ソート所要時間も数十 ms で完了。11 ページ目以降の過去メールや大量ヒットの検索結果でも、各ブロック内で正しい日時順表示を維持しつつ $O(1)$ のメモリ・処理時間でページ送りできます。
   * `totalMessages > windowSize` の場合は IMAP サーバー側全件 `SORT` を抑止し、ウィンドウ単位のアプリケーション側ソートに限定することでサーバー側の OOM を完全防止します。
2. **設定による柔軟なチューニング**:
   * ウィンドウサイズは `imap.sort-window-size`（デフォルト 5000）および `imap.search-sort-window-size`（デフォルト 5000）として設定ファイルおよび環境変数で自由に変更可能です。

---

## 1.10 SMTPS 465 SSL メール送信・下書き保存アーキテクチャ

受信専用のビューアから双方向メールクライアントへ拡張するため、[`MailSendController.kt`](../src/main/kotlin/com/example/mailapp/controller/MailSendController.kt) および [`SmtpMailService.kt`](../src/main/kotlin/com/example/mailapp/service/SmtpMailService.kt) によるメール送信・下書き保存機能を実装しています。

1. **SMTPS (465 SSL) 専用接続と IMAP 資格情報共有**:
   * `mail.smtp.ssl.enable=true` によるポート 465 の暗黙的 SSL/TLS 接続のみをサポート。
   * 認証にはログイン時にセッションへ保存されたアカウントのメールアドレス・復号済みパスワード（[`SessionAccountResolver`](../src/main/kotlin/com/example/mailapp/security/SessionAccountResolver.kt)）をそのまま利用します。
   * 接続先ホスト/ポートは `imap.smtp-host`（環境変数 `SMTP_HOST`）および `imap.smtp-port`（環境変数 `SMTP_PORT`、既定 `465`）、またはマルチサーバープロファイル `imap.servers[i].smtp-host` / `smtp-port` で指定します。
2. **送信後の `Sent` フォルダーへの自動保存（IMAP `APPEND`）**:
   * SMTP 送信が成功すると、同一資格情報で IMAP サーバーへ接続し、RFC 6154 `\Sent` 属性で特定された送信済みフォルダーへ送信済みメッセージ（`\Seen` フラグ付き）を `APPEND` します。
   * 送信済みフォルダーへの `APPEND` 時に `APPENDUID` が返却された場合は `sentUid` をレスポンスに含め、送信完了後の即時反映に利用します。
   * 下書きからの送信（`draftUid` / `draftFolder` 指定時）では、送信完了後に元の下書きを `Drafts` フォルダーから削除します。
3. **下書き保存・更新 (`POST /api/messages/drafts`)**:
   * 作成中のメッセージ（添付ファイル含む）を RFC 6154 `\Drafts` 属性で特定された下書きフォルダーへ `\Draft` / `\Seen` フラグ付きで `APPEND` します。
   * 既存の下書きを再保存した場合は、新しい下書きを `APPEND` した後に旧 UID のメッセージを削除します。
4. **スレッドヘッダー維持**:
   * 返信・全員に返信時は元メールの `messageId` と `references` を引き継ぎ、標準的な `In-Reply-To` および `References` ヘッダーを生成してスレッド構造を維持します。

---

## 1.11 MIME 解析の堅牢化（From フォールバック & DSN バウンス抽出）

[`ImapMessageParser.kt`](../src/main/kotlin/com/example/mailapp/service/ImapMessageParser.kt) では、実運用の多様なメール形式に対応するため以下の解析強化を行っています。

1. **不正形式 `From` ヘッダーの救済フォールバック (`parseAddressesFallback`)**:
   * 標準の `InternetAddress` パーサーが失敗・欠損するヘッダー（表示名にクォートなしの `@` が含まれる場合など）を検知（`isBrokenPrimaryFrom`）し、生の `From` ヘッダーから正規表現および寛容な `InternetAddress.parseHeader(..., false)` により表示名・メールアドレスを安全に復元します。
2. **DSN バウンスメール（配信エラー通知）の詳細抽出**:
   * `multipart/report` 等に含まれる `message/delivery-status`（`--- 配信ステータス ---`）、`text/rfc822-headers`（`--- 元のメール情報 ---`）、および `message/rfc822`（`--- 元のメール ---` の日時・差出人・宛先・件名サマリー）を自動的にプレーンテキスト本文へ展開し、バウンス理由と対象メールを画面上で直感的に確認できるようにしています。

---

## 1.12 バックエンドとフロントエンドの責務境界

本システムは配信・デプロイ構成上、Spring Boot が Vite MPA の静的ビルド成果物を配信する単一プロセス・単一ポート統合（[1.4](#14-単一ポート統合--マルチステージビルド-dockerfile-による単一コンテナ化)）を採用していますが、**アプリケーション設計上の責務は OpenAPI 3.1 スキーマ（[`frontend/openapi.json`](../frontend/openapi.json) → [`frontend/src/api/schema.d.ts`](../frontend/src/api/schema.d.ts)）および REST API / SSE を境界として明確に分離**しています。

### 1. 基本方針

* **バックエンド（Spring Boot / Kotlin）**: 外部プロトコル通信（IMAP / SMTPS / RDAP / WHOIS）、MIME・認証ヘッダーの解析とデータ正規化、HTML サニタイズ、Spring Security による認可・認証セッション・暗号化、OpenAPI スキーマ定義、およびサーバー側キャッシュ管理を担います。
* **フロントエンド（Vite + React 18 / TypeScript / TanStack Query）**: 画面状態・TanStack Query キャッシュの保持、OpenAPI 生成クライアント（`openapi-fetch`）による型安全な通信、PC/スマホそれぞれの UI レンダリングとレイアウト制御、ユーザー操作の体験最適化（楽観的更新・デバウンス・チャンク分割・先読み補充）、およびブラウザ側のサンドボックス隔離を担います。

### 2. 領域別の責務分担

| 領域 | バックエンドの責務 | フロントエンドの責務 |
| :--- | :--- | :--- |
| **状態・セッション管理** | 認証セッション（`HttpSession` / Redis）、パスワード暗号化（AES-256-GCM）、絶対有効期限判定。画面状態は持たない完全ステートレス | 選択中フォルダー、ページ番号、検索条件、詳細キャッシュ、スクロール位置、表示設定（テーマ・文字サイズ・レイアウト、`localStorage`）の保持 |
| **メール取得・検索・ソート** | IMAP オンデマンド接続、UID/FLAGS 取得、MIME 解析・ヘッダー構造化、ウィンドウソート計算、ヘッダー/ソートキャッシュ管理、SSE チャンク＆次ページ `prefetch` 配信 | SSE ストリーム受信と逐次描画、`prefetch` データのメモリ保持、削除/移動時の 0ms 末尾補充、日時・送信者等の表示フォーマット |
| **メール操作・送信** | RFC 6851 `MOVE` 実行、`COPYUID` によるキャッシュ引き継ぎと新 UID 返却、振り分けルール照合・永続化・XML 入出力、SMTPS 465 送信と `Sent` / `Drafts` への `APPEND` | 楽観的 UI 更新、単一連続操作のデバウンス集約（`useSingleActionQueue`）、複数件・全件操作の 50 件チャンク分割送信と進捗/中止制御（`useBatchPipeline`）、作成フォーム・添付組み立て |
| **セキュリティ・防御** | `Authentication-Results` 解析（`DomainAuthService`）、`jsoup` による HTML サニタイズと CID 画像の Data URI 展開（`HtmlSanitizerService`）、RDAP/WHOIS 照会とキャッシュ（`RdapService`）、レート制限・Origin 検証 | `iframe sandbox="allow-same-origin"` ＆ CSP 注入による描画隔離、外部リンククリックのインターセプト、確認モーダル（`LinkConfirmModal`）での警告・Punycode/IDN 注意表示 |

### 3. 境界に関する設計原則

1. **画面状態のサーバー非保持**: 選択中フォルダーや閲覧位置などの画面状態はバックエンドに持たせず、フロントエンドがリクエストごとに `folder` / `uid` 等を明示指定します。
2. **プロトコル・サニタイズの隠蔽**: フロントエンドは IMAP/SMTP プロトコル固有の仕様や生 MIME 解析、HTML 無害化の責任を負わず、バックエンドで正規化・サニタイズ済みの DTO を受け取って描画に専念します。
3. **機密情報の非保持**: パスワード等の認証資格情報はバックエンドのセッション内で暗号化保持し、フロントエンドへは返却しません。

---

## 1.13 ログイン履歴アーキテクチャ（Redis ZSET / TTL 90日）

アカウント単位の不正アクセス検知・監査を目的として、ログイン試行（成功・失敗）の履歴を永続化しています。

* **対象イベントとアカウントキー**:
  * IMAP パスワード認証（成功 / 認証失敗 / 接続失敗 / レート制限ブロック）および XOAUTH2 認証: `{serverId}:{username}`（小文字正規化）
  * OIDC アプリログイン（`role=APP_LOGIN`）: `app:{userId}`
  * ※ OIDC ログイン時の Vault からのメールアカウント自動復元は重複ノイズを防ぐため記録対象外としています。
* **保管構造 (`RedisLoginHistoryRepository` / `InMemoryLoginHistoryRepository`)**:
  * `cache.type=redis` 時は Redis Sorted Set（`ZSET`、キー: `mail:login-history:{accountKey}`、スコア: エポックミリ秒）で保存し、書き込み時に TTL（`CACHE_LOGIN_HISTORY_TTL`、既定 `90d`）超過エントリおよび上限件数（`CACHE_LOGIN_HISTORY_MAX_ENTRIES`、既定 `100`）超過分を削除したうえでキー TTL を 90 日に更新します。
  * `cache.type=in-memory` 時は `ConcurrentHashMap` 上のインメモリ実装へ切り替わります。


