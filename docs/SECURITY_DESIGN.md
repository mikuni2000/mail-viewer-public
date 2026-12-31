# 3. セキュリティ・認証設計 (SECURITY_DESIGN.md)

本ドキュメントでは、メールをセキュアに閲覧するための「送信ドメイン認証の検証機構」「悪意ある HTML・テキストメール（XSS / フィッシング）対策」および「セッション・通信セキュリティ」の方針と制約を定義します。

### 脅威と守り方

| 脅威 | 守り方 | 詳細 |
| :--- | :--- | :---: |
| 差出人のなりすまし | 受信サーバーの認証結果を確認し、合格していなければ警告する | 3.1 |
| メールに仕込まれたスクリプト | サーバーで無害化し、隔離した枠の中に表示する | 3.2 |
| 開封の追跡 | 迷惑メールや認証に合格していないメールでは、外部画像を読み込まない | 3.2 |
| 偽サイトへの誘導 | リンクを直接開かず、移動先を確認してから開く | 3.3 |
| ログイン情報の盗難・不正ログイン | パスワードを暗号化して保存し、ブラウザには渡さない。ログインの試行回数も制限する | 3.4 |

---

## 3.1 送信ドメイン認証（SPF / DKIM / DMARC / BIMI）の解析仕様

### 3.1.1 各プロトコルの役割

```mermaid
flowchart LR
    subgraph Senders["送信元サーバー"]
        Mail["メール作成<br>(From: service.com)"]
        DKIMSign["DKIM 秘密鍵で電子署名"]
    end

    subgraph Receiver["受信側 IMAP サーバー"]
        direction TB
        SPFCheck["SPF 検証<br>(送信元IPが許可されているか)"]
        DKIMCheck["DKIM 検証<br>(DNS公開鍵で改ざん検証)"]
        DMARCCheck["DMARC アライメント検証<br>(FromドメインとSPF/DKIMの一致)"]
        BIMICheck["BIMI ロゴ検証<br>(DMARC適合ブランドの確認)"]
    end

    Mail --> DKIMSign
    DKIMSign -->|SMTP 配送| Receiver
    Receiver --> SPFCheck
    Receiver --> DKIMCheck
    SPFCheck --> DMARCCheck
    DKIMCheck --> DMARCCheck
    DMARCCheck --> BIMICheck
```

* **SPF (RFC 7208)**: 送信元 IP アドレスが、DNS で許可された正規サーバーかを検証。
* **DKIM (RFC 6376)**: 電子署名により、配送途中で本文やヘッダーが改ざんされていないかを検証。
* **DMARC (RFC 7489)**: SPF または DKIM の認証ドメインが、`From:` ヘッダーのドメインと一致（アライメント）しているかを検証（なりすまし防止のため最重視）。
* **BIMI**: DMARC を適用した正当なブランドにのみ、認証ロゴの表示を許可するプロトコル。

---

### 3.1.2 解析処理アルゴリズム ([`DomainAuthService.kt`](../src/main/kotlin/com/example/mailapp/service/DomainAuthService.kt))

1. **ヘッダー抽出（検証サーバーの厳密チェック & 単一情報ソース化）**:
   偽造ヘッダーによる検証結果のなりすましを防ぐため、**そのメールを取得したアカウントの受信サーバー**が付与した `Authentication-Results` ヘッダーのみを信頼して解析します。照合には当該サーバーの `authserv-id`（既定サーバーは `imap.authserv-id`、複数サーバー定義は `imap.servers[].authserv-id`、Google は `oauth.providers.google.imap-authserv-id`）または IMAP ホストのドメインを使用します。別アカウントのサーバー名を名乗る偽装ヘッダーを信頼しないよう、**他の設定済みサーバーとは照合しません**。`Received-SPF` / `DKIM-Signature` / `BIMI-Location` 等の外部ヘッダーへのフォールバックも行いません。
2. **プロトコル別解析と改ざん耐性**:
   `Authentication-Results` から各結果（`pass`, `fail`, `softfail`, `none`, `temperror`, `permerror` 等）、検証ドメイン、SPF リモート IP を抽出します。送信者が制御できる値（`smtp.mailfrom` 等）に `dmarc=pass` を紛れ込ませる攻撃を防ぐため、各区間の先頭のみを判定し、**構造が壊れたヘッダーでは `pass` を採用しません**（`fail` 等の不合格のみ採用）。
3. **From ドメインの補完**:
   DMARC の結果句にドメイン名が明記されていない場合でも、RFC 7489 に基づき `From:` ヘッダーのアドレスからドメインを抽出して補完します。
4. **BIMI ロゴ採用条件（スプーフィング・外部通信防止）**:
   偽造ロゴ詐欺と不要な外部通信を防ぐため、[`DomainAuthDto.isBimiEligible`](../src/main/kotlin/com/example/mailapp/dto/DomainAuthDto.kt) により以下をすべて満たす場合のみ採用します（送信済み・下書き・迷惑メールでは非採用）。
   * 自サーバーの `Authentication-Results` で **DKIM が `pass`** であること。
   * `bimi` 句がある場合は `bimi=pass`、ない場合は `dmarc=pass` であること。
   * 外部 URL（`BIMI-Location`）は取得せず、ヘッダー埋め込み（`BIMI-Indicator` / `X-BIMI-Indicator`）由来の `data:image/` のみ採用すること（[`ImapMessageDetailService.kt`](../src/main/kotlin/com/example/mailapp/service/ImapMessageDetailService.kt)）。
5. **総合判定（`overallStatus`）の算出**:
   * **`FAIL` (高危険度)**: DMARC が `fail`、または SPF と DKIM が共に `fail`。
   * **`PASS` (認証合格)**: `FAIL` に該当せず、DMARC / SPF / DKIM のいずれかが `pass`。
   * **`WARNING` (注意・未検証)**: 上記のいずれにも該当しない状態（`none`, `temperror`, `permerror`, `neutral` 等のみ）。
   * **`NONE` (認証ヘッダーなし)**: SPF / DKIM / DMARC / BIMI の結果トークンが存在しない状態。
   * ※メール一覧・詳細画面・リンク確認モーダルのセキュリティ警告では、なりすまし防止の観点から **`dmarc.status`（DMARC 単独の検証結果）** のみを評価し、DMARC 結果が存在しない場合は未検証（`NONE`）として扱います（SPF だけの合格は差出人ドメインの正当性を示さないため、`overallStatus` では代用しません）。
6. **過去メールの判定境界ルール（`imap.dmarc-support-date`）**:
   受信サーバーが DMARC 検証ヘッダーの付与を開始する前の正規メールで過剰な警告を出さないための境界設定です。既定の空文字では全期間を厳格に検証し、`YYYY/MM/DD` を指定した場合のみ境界日より前に受信したメールの DMARC 未検出・`none` を通常表示扱いとします。送信者が偽装できる `Date:` ヘッダーではなく受信日時（`receivedDate` / `internalDate`）で判定し、境界日以降の未検出・`none` は `WARNING`、明示的な `fail` / `softfail` は日時に関わらず常に `FAIL` とします。
7. **送信済み・下書きフォルダーの適用除外**:
   自身が送信または作成途中のメール（`Sent` / `Drafts` 等）は受信側検証ヘッダーの対象外であるため、一覧・詳細画面での送信ドメイン認証表示を抑止します。

---

## 3.2 HTML・テキストメールのサニタイズと隔離表示（XSS 対策）

悪意あるメールによって閲覧者のブラウザ上で不正なスクリプトが実行される（XSS）リスクを、サーバーサイドの無害化とクライアントサイドの隔離表示の多層防御で排除します。

### 3.2.1 サーバーサイド: jsoup によるホワイトリスト無害化 ([`HtmlSanitizerService.kt`](../src/main/kotlin/com/example/mailapp/service/HtmlSanitizerService.kt))
許可するタグ・属性・プロトコルの具体定義は [`HtmlSanitizerService.kt`](../src/main/kotlin/com/example/mailapp/service/HtmlSanitizerService.kt) を参照してください。主な方針は以下のとおりです。
* **危険要素・属性・スキームの除去**: ホワイトリストに基づき、スクリプト実行や埋め込み・フォーム送信に関わるタグ、インラインイベント属性、`javascript:` 等の危険な URI スキームをサーバー側で除去します。
* **リンクの `target` 属性除去と生 URL の自動リンク化**: `<a>` の `target` 属性を除去しつつ元の `href` を保持し、本文中の `<a>` 外にある生 URL・メールアドレスも自動でリンク化します。
* **メール本来のデザイン保全とライト表示固定**: レイアウト・背景色崩れを防ぐためテーブル・レガシー装飾属性と元の `<body>` スタイルをラッパー要素へ引き継ぎます。`<head>` 内の `<style>` はコメント・タグ閉じ脱出文字列・危険な CSS 表現（外部インポートやスクリプト実行等）を除去した安全なルールのみ保持し、HTML メールの配色崩れを防ぐため `@media (prefers-color-scheme: dark)` ブロックも除去します。
* **インライン画像（`cid:`）の Data URI 展開**: `multipart/related` 等の `Content-ID` 画像を Base64 Data URI へ変換して本文内の参照（`src`, `background`, `url(...)`）を置換し、重複を避けるため添付ファイル一覧からは除外します（山括弧や大文字小文字差も吸収）。

---

### 3.2.2 クライアントサイド: iframe サンドボックスと CSP ([`MailBodyArea.tsx`](../frontend/src/components/mail/MailBodyArea.tsx))
通常閲覧におけるサニタイズ後の HTML およびプレーンテキストは、親画面の React DOM に直接流し込まず、いずれも隔離された **`<iframe sandbox="allow-same-origin">`** の中に描画します（※印刷用タブ [`mailPrint.ts`](../frontend/src/utils/mailPrint.ts) は別タブへ直接書き込む例外経路）。

* **`sandbox="allow-same-origin"`（最小権限）の理由と安全性**:
  * 親コンポーネントが `iframe.contentDocument` を参照して高さの自動計測・スクロール連動・リンククリックのインターセプト（確認モーダル起動）を行うため `allow-same-origin` のみ許可します。
  * > [!IMPORTANT]
    > **サンドボックス脱獄の防止**: `allow-scripts` を絶対に付与しないことで、`allow-same-origin` 併用時でも iframe 内でスクリプトが実行されない安全性を維持します。
  * `<head>` 先頭に `<base href="/" target="_blank">` を固定注入し、かつ `allow-popups` / `allow-top-navigation` 系を付与しないため、左クリック・中クリック・修飾キー付きクリック等のいずれでも直接外部サイトが開かれないフェイルセーフ構造です。
* **Content Security Policy (CSP)**:
  iframe 内には `<meta http-equiv="Content-Security-Policy">`（および `iframe` の `csp` 属性）を適用します。具体的なディレクティブは [`MailBodyArea.tsx`](../frontend/src/components/mail/MailBodyArea.tsx) を参照してください。
  * **DMARC 合格メール・送信済み・下書き（迷惑メールを除く）**: スクリプト・プラグイン・外部フレーム・通信を遮断します。
  * **迷惑メール、または DMARC が `pass` でない HTML メール（初期ブロック状態）**: 上記に加えて外部画像・外部 CSS・Web フォント・メディア等の通信を遮断し、メール内部のインライン画像（`data:` / `cid:`）のみ表示を許可します。
  * **画像の一時表示**: 「画像を一時表示」ボタンを押したその 1 通（`folder`・`uid` 単位）のみブロックを解除し、別メール選択やフォルダー移動時は初回描画から初期ブロック状態へ戻します（永続化やホワイトリスト保存は行わない）。
* **テーマ適用方針**:
  * **HTML メール**: 送信者が指定した文字色・背景色とのコントラスト崩れを防ぐため、アプリのテーマに関わらず常にライト表示（`color-scheme: light`）に固定します。
  * **テキストメール**: アプリのライト / ダークテーマに追従します。

---

### 3.2.3 テキストメール（プレーンテキスト）の安全なレンダリングとリンク化
プレーンテキストメール（`text/plain`）も、HTML メールと同じ `<iframe sandbox="allow-same-origin">` 内に **外部画像・外部通信をすべて遮断する厳格な CSP（`img-src 'none'` 等）** 付きで描画します。

* [`renderTextAsHtml`](../frontend/src/utils/textLinks.ts) で HTML 特殊文字をエスケープした上で URL 等を自動リンク化して `<pre>` 内に描画し、元の `href` を保持したままクリック・中クリックをインターセプトして確認モーダル（[`LinkConfirmModal.tsx`](../frontend/src/components/modals/LinkConfirmModal.tsx)）へ渡します。

---

## 3.3 外部リンク確認モーダル（フィッシング詐欺防止）

通常閲覧における HTML メール・テキストメール内のリンクは、フィッシングサイトへの誘導を防ぐためページ内の確認モーダルを経由します（※印刷用タブ [`mailPrint.ts`](../frontend/src/utils/mailPrint.ts) では本文リンクの `href` / `xlink:href` を除去して無効化し、`window.opener` も切り離します）。

1. **本来の `href` 維持とクリックインターセプト**:
   ホバー時やアドレスコピー時に本来の URL を確認できるよう元の `href` を維持し、iframe 内の `click` / `auxclick` をキャプチャフェーズで `preventDefault()` して確認モーダルを表示します。
2. **ページ内モーダル確認ダイアログ ([`LinkConfirmModal.tsx`](../frontend/src/components/modals/LinkConfirmModal.tsx))**:
   * **オープンリダイレクタ悪用防止**: 独立した確認用 URL ルートを持たず React ステートから直接起動するため、クエリ改ざんや踏み台悪用が構造上不可能です。
   * **対象リンク**: `http(s)` 外部リンクに加え、`mailto:` リンクも確認対象とします。
   * **誤認防止**: 正規送信元のメールだから安全と錯覚するバイアスを防ぐため送信元アドレスは表示せず、遷移先ドメインに情報を集中します（認証条件を満たした BIMI ロゴがある場合はヘッダーに表示）。
   * **DMARC 未合格の警告**: 送信済み・下書き以外で `dmarc=pass` でない場合は警告バナーを表示します。
   * **確認後の遷移**: ユーザーが `[外部サイトを開く ↗]`（`target="_blank" rel="noopener noreferrer"`）を押したときのみ、親ページから別タブで開きます。
3. **遷移先ドメインの作成日照会と新規取得ドメイン（NRD）検知 ([`RdapService.kt`](../src/main/kotlin/com/example/mailapp/service/RdapService.kt))**:
   * 非同期・認証必須 API で遷移先ドメインを照会します（国際ドメインは ICANN RDAP、`.jp` は JPRS WHOIS）。
   * 厳格なホスト名バリデーションでソケット / URI インジェクションを遮断し、`cache.type` に応じたスライディング TTL キャッシュ（`DomainInfoCacheService`）で外部照会の重複・DoS を防ぎます。
   * 情報過多を防ぐため作成から **30 日以内** の新規取得ドメイン（NRD）の場合のみ警告を表示します。
4. **国際化ドメイン（IDN / Punycode）の検知**:
   ホスト名のみを対象に Punycode（`xn--`）または非 ASCII 文字を検知し、ホモグラフ攻撃への気づきとして注意バナーを表示します。見た目の偽装を無力化するため、`http(s)` リンクおよび `mailto:` 宛先（To / Cc / Bcc）のドメインは ASCII（Punycode）表記に統一します。
5. **メール詳細ヘッダーでの送信元ドメイン作成日表示**:
   騙られた老舗ドメインの年数による誤認を防ぐため、**DMARC が `pass` した正当な送信元ドメインのみ** 作成日を非同期取得して表示します。

---

## 3.4 セッション・通信セキュリティ（Spring Security / サーバーサイド）

認証セッションの乗っ取り・情報漏洩・不正リクエストを防ぐため、Spring Security（[`SecurityConfig.kt`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt)）を中心に多層防御を実施しています。

* **Deny-by-Default 認可（`SecurityFilterChain`）**:
  * `/api/**` は原則 `ROLE_MAIL_USER` を必須とします。`/api/login-history`・`/api/debug/info` は `ROLE_APP_USER`（OIDC アプリログイン済み・IMAP 未接続）でも許可します。
  * 公開エンドポイントは `/api/status`, `/api/login`, `/api/logout`, `/api/oauth2/**`, `/actuator/health`, `/actuator/info` および静的アセットのみを明示許可し、それ以外の `/actuator/**` は `denyAll()` とします。
  * [`SessionAuthenticationFilter`](../src/main/kotlin/com/example/mailapp/security/SessionAuthenticationFilter.kt) が `HttpSession` と `X-Account-Id` ヘッダーから認証済みアカウント（[`MailViewerPrincipal`](../src/main/kotlin/com/example/mailapp/security/MailViewerPrincipal.kt)）を解決し、コントローラーは `@CurrentMailAccount`（[`CurrentMailAccountArgumentResolver`](../src/main/kotlin/com/example/mailapp/security/CurrentMailAccountArgumentResolver.kt)）経由で受け取ります。
  * `SecurityContextRepository` には **`NullSecurityContextRepository`** を使用し、復号済み IMAP パスワードを含むプリンシパルが HttpSession / Redis へ保存されることを防ぎます。
* **セキュリティヘッダー・キャッシュ制御・CORS・Origin 検証の統合**:
  * `headers {}`（クリックジャッキング防止・MIME スニッフィング防止・Referrer-Policy・Permissions-Policy・HSTS、[`PathBasedCacheControlHeaderWriter`](../src/main/kotlin/com/example/mailapp/security/PathBasedCacheControlHeaderWriter.kt) による `/api/**` の `no-store` 等、具体値は [`SecurityConfig.kt`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt) を参照）、`cors {}`、および [`SameOriginRequestFilter`](../src/main/kotlin/com/example/mailapp/security/SameOriginRequestFilter.kt)（状態変更 API への `Origin` 検証。`Origin` のないリクエストは対象外とし、`SameSite` Cookie と併用）を単一チェーンで一元管理します。
* **OIDC JWT 署名検証**: [`OAuthJwtVerifier`](../src/main/kotlin/com/example/mailapp/service/OAuthJwtVerifier.kt) は Spring Security 標準の `NimbusJwtDecoder` で ID トークンと Back-Channel Logout トークンの署名・クレームを検証します。
* **Session Fixation 対策**: ログイン認証成功時に `HttpServletRequest.changeSessionId()` でセッション ID を再生成します。
* **セッション Cookie 属性 & 寿命**: `HttpOnly`、`SameSite=Lax`、`Secure`（`SESSION_COOKIE_SECURE` で制御）を設定し、`app.session.max-lifetime` で絶対有効期限を強制します（既定値は `application.properties` を参照）。
* **セッション内パスワード暗号化**: `SessionPasswordCrypto` によりセッション内の IMAP/SMTP パスワードを AES-256-GCM で暗号化します（`APP_SESSION_ENCRYPTION_KEY`）。
* **ログインレート制限**: `LoginRateLimiter` でアカウント / IP 単位の試行回数を制限します（超過時は `429`）。
