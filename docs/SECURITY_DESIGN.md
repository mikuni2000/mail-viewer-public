# 3. セキュリティ・認証設計 (SECURITY_DESIGN.md)

本ドキュメントでは、メールをセキュアに閲覧するための「送信ドメイン認証の検証機構」および「悪意ある HTML メール（XSS / フィッシング）対策」について定義します。

---

## 3.1 送信ドメイン認証（SPF / DKIM / DMARC / BIMI）の解析仕様

### 3.1.1 各プロトコルの役割

```mermaid
flowchart LR
    subgraph Senders["送信元サーバー"]
        Mail["メール作成<br>(From: service.com)"]
        DKIMSign["DKIM 秘密鍵で電子署名"]
    end

    subgraph Receiver["受信側 IMAP サーバー (例: mail.example.com等)"]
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

* **SPF (RFC 7208)**: 送信元メールサーバーの IP アドレスが、DNS で許可された正規サーバーかを検証。
* **DKIM (RFC 6376)**: 送信者が付与した電子署名により、配送途中で本文やヘッダーが改ざんされていないかを検証。
* **DMARC (RFC 7489) - 最重要**:
  * SPF または DKIM の認証ドメインが、**メールの表示送信元アドレス（`From:` ヘッダー）と一致（アライメント）しているか**を検証。
  * なりすましメール（From の表示名を有名企業に偽装する攻撃）を完全に遮断できるため、現代のメールセキュリティで最も重視されます。
* **BIMI**: DMARC を適用した正当なブランドにのみ、認証ロゴの表示を許可するプロトコル。

---

### 3.1.2 解析処理アルゴリズム ([`DomainAuthService.kt`](../src/main/kotlin/com/example/mailapp/service/DomainAuthService.kt))

1. **ヘッダー抽出（検証サーバーの厳密チェック & 単一情報ソース化）**:
   悪意ある攻撃者がヘッダーに偽造した `Authentication-Results` や `Received-SPF`, `DKIM-Signature`, `BIMI-Location` を注入して検証偽装を行うリスクを排除するため、受信側サーバー（`imap.authserv-id` で指定されたサーバー、または `imap.host` のドメイン）が検証・付与した `Authentication-Results` ヘッダーのみを信頼して抽出・解析します。SPF・DKIM・DMARC のすべてにおいて外部ヘッダーへのフォールバックは行いません。
2. **正規表現によるプロトコル別解析**:
   `\b(spf|dkim|dmarc|bimi)\s*=\s*([a-zA-Z0-9_-]+)([^;]*)` にて各結果（`pass`, `fail`, `softfail`, `none`, `temperror`, `permerror` 等）および `header.from`, `smtp.mailfrom`, `header.d` の検証ドメイン、SPF リモート IP を特定。
3. **From ドメインの補完**:
   DMARC の結果句にドメイン名が明記されていない場合でも、RFC 7489 の仕様に基づき `From:` ヘッダーのアドレスからドメイン（例: `github.com`）を自動抽出し補完します。
4. **BIMI ロゴ採用の厳格化（スプーフィング防止）**:
   攻撃者が勝手に付与した偽造 `BIMI-Location:` / `BIMI-Indicator:` ヘッダーによるブランドロゴ詐欺を防止するため、自サーバーの `Authentication-Results` で DMARC または BIMI が `pass` しているメールのみロゴ画像を採用し、認証失敗・未検証時はロゴを破棄（null）します。
5. **総合判定（Overall Status）の算出**:
   * **`FAIL` (高危険度)**: DMARC が `fail`、または SPF と DKIM が共に `fail`。
     → *「送信元がなりすまされている可能性が極めて高い危険な状態」*
   * **`PASS` (認証合格)**: 上記 `FAIL` に該当せず、DMARC、SPF、DKIM のいずれかが `pass` している状態（`dmarcPass || spfPass || dkimPass`）。
   * **`WARNING` (注意・未検証)**: 上記のいずれにも該当しない状態（`none`, `temperror`, `permerror`, `neutral` 等のみの場合）。
   * **`NONE` (認証ヘッダーなし)**: SPF / DKIM / DMARC / BIMI の結果トークンが1つも存在しない状態。
   * ※なお、メール一覧（`MailSummaryDto.authStatus`）および詳細画面（`DomainAuthSection` 等）のセキュリティ警告・背景色・アイコン判定では、なりすまし防止の観点から **`dmarc.status`（DMARC 単独の検証結果）** を最優先で評価し、DMARC 結果が存在しない場合のみ `overallStatus` を参照します。
6. **過去メールの判定境界ルール（DMARC検証開始日の境界判定）**:
   * **背景**: 受信サーバーにおいて DMARC / BIMI の検証ヘッダー付与が本格導入される前のメールでは、正規メールであっても DMARC 結果が存在しないか、設定未完了となっています（例: 受信側メールサーバーの導入時期に応じた日付設定等）。
   * **境界ルール**: `imap.dmarc-support-date`（デフォルト: `""`、空文字で全期間厳格検証。`YYYY/MM/DD` を指定した場合、その日付より前に受信した過去メールについては DMARC 未検出・`none` を通常表示として扱います）。
   * **境界日付以降のメール**: DMARC が未検出または `none` の場合も厳格に注意警告（WARNING）として扱います。
   * **明示的 FAIL の扱い**: 作成日時に関わらず、明示的に `fail` / `softfail` が検出されたメールは常に危険（FAIL）として扱います。
7. **送信済み・下書きフォルダーの適用除外**:
   * 自身が送信または作成途中のメール（`Sent` / `Draft` フォルダー等）は、外部から届いた受信メールではないため、受信側検証ヘッダー（`Authentication-Results`）の検証対象外となります。
   * 送信済み・下書きメールに対して不適切な警告や未検証表示が出ないよう、一覧および詳細ヘッダーにおいて送信ドメイン認証の表示を完全に抑止（非表示・通常表示化）します。
8. **UI への状態連携**:
   * 本アルゴリズムで算出したセキュリティ判定（FAIL / WARNING / PASS / 過去メールの未検証）は、フロントエンド側でメール一覧や詳細ヘッダーの配色・警告アイコン・チップ表示へとマッピングされます。

---

## 3.2 HTML メールのサニタイズ（XSS 対策）

悪意ある攻撃者が細工した HTML メールを表示する際、閲覧者のブラウザ上で不正な JavaScript が実行される（Cross-Site Scripting: XSS）リスクを多層防御で完全に排除しています。

### 3.2.1 サーバーサイド: jsoup によるホワイトリスト無害化 ([`HtmlSanitizerService.kt`](../src/main/kotlin/com/example/mailapp/service/HtmlSanitizerService.kt))
* **危険なタグの完全除去**:
  `<script>`, `<iframe>`, `<object>`, `<embed>`, `<form>`, `<input>`, `<button>`, `<link>`, `<base>` 等を実行前にサーバー側で完全にストリップ。
* **リンクの `target` 属性除去と元の `href` 維持**:
  `<a>` タグのホワイトリストから `target` 属性を除外して強制除去し、元の `href="https://..."` を維持（マウスホバー時のブラウザステータスバー等で本来の遷移先URLをそのまま確認可能）。
* **インラインイベントの剥奪**:
  `onload`, `onerror`, `onclick`, `onmouseover` などすべての JavaScript 実行属性を除去。
* **危険な URI スキームの遮断**:
  `href` や `src` に含まれる `javascript:` スキームを自動除去。
* **メール本来のデザイン・背景色の保全**:
  * テーブル要素（`table`, `td`, `th`, `tr`）の `bgcolor`, `background`, `align`, `valign` 属性を許可し、背景色欠落による白飛びを防止。
  * レガシーな `<font color="..." face="..." size="...">` および `<center>` タグを許可。
  * 元の `<body>` タグのスタイル（`style`, `bgcolor`, `text`）をラッパー `<div>` に復元継承。
  * `<head>` 内の `<style>` ブロックは、CSSコメント（`/*...*/`）やタグ閉じ脱出文字列（`</style>`, `<`, `>`）およびバックスラッシュエスケープを除去・正規化した上で、`javascript:`, `vbscript:`, `expression(`, `@import`, `behavior:`, `-moz-binding` を含まない安全なスタイルのみを保持。
* **インライン画像（CID / Content-ID）の安全な Data URI 自動展開**:
  * メールのマルチパート（`multipart/related` 等）に含まれる `Content-ID` を持つ画像パート（または `Content-Disposition: inline` の画像）を抽出し、安全な Base64 Data URI（`data:image/...;base64,...`）へ変換。
  * 本文中の `<img src="cid:...">`, `<td background="cid:...">`, `style="...url('cid:...')..."` などの CID 参照を対応する Data URI に置換。
  * `<image001.png@...>` のような山括弧付き CID や大文字小文字の差異も正規化して柔軟にマッチング。
  * ユーザーの利便性を損なわないよう、インライン展開された画像は添付ファイル一覧（📎）から除外し、本文デザインの一部として美しく表示。

---

### 3.2.2 クライアントサイド: 沙箱（サンドボックス）と CSP
サニタイズ後の HTML は、親画面の React DOM に直接流し込むのではなく、**隔離された `<iframe>`** の中に描画します。

```html
<iframe
  className="body-frame"
  srcDoc="..."
  sandbox="allow-same-origin"
/>
```

* **`sandbox="allow-same-origin"`（最小権限）の選定理由と安全性の根拠**:
  * **`allow-same-origin` のみ許可**: 親コンポーネントが `iframe.contentDocument` を参照して本文の高さを自動計測（一体型スクロール用オートスケール）し、ホイール/タッチスクロールの親コンテナ連動および外部リンククリックのインターセプト（確認モーダル起動）を行うために必要。
    > [!IMPORTANT]
    > **サンドボックス無力化（脱獄）の防止**: `allow-same-origin` と `allow-scripts` を両方有効にすると親フレームへの不正アクセスが可能になりますが、本システムでは **`allow-scripts` を絶対に付与しません**。そのため iframe 内部でスクリプトが動く余地はなく、安全性が保たれます。
  * **`allow-popups` / `allow-popups-to-escape-sandbox` / `allow-top-navigation` 系の完全排除**:
    * `srcDoc` テンプレートの `<head>` 先頭に `<base href="/" target="_blank">` を固定注入し、かつ Jsoup サニタイズで `<a>` タグの `target` 属性を除去しているため、iframe 内のすべてのリンクのデフォルト遷移先は `_blank`（新規タブ）となります。
    * 一方で `sandbox="allow-same-origin"` には `allow-popups` も `allow-top-navigation` も含まれないため、**左クリック・中クリック・`Ctrl+クリック`・`onLoad` 完了前のクリック等いかなる操作を行っても、ブラウザ標準動作によって iframe 内や別タブで外部サイトが直接開かれることは構造上100%不可能なフェイルセーフ設計**となっています。
* **Content Security Policy (CSP)**:
  `<iframe>` 内部に `<meta http-equiv="Content-Security-Policy" content="...">` を注入し、ブラウザの CSP レベルでもスクリプト実行や不正な外部通信を禁止。
  * **通常フォルダー**: `script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none';` によりスクリプト・プラグイン・不正通信を遮断。
  * **迷惑メールフォルダー（初期ブロック状態）**: `default-src 'none'; script-src 'none'; object-src 'none'; frame-src 'none'; connect-src 'none'; media-src 'none'; img-src data: cid:; style-src 'unsafe-inline'; font-src data:;` を注入し、Webビーコンやトラッキングピクセル、外部画像・外部CSS・Webフォントをブラウザレベルで完全に遮断。メール内部のインライン画像（`data:` / `cid:` スキーム）のみ初期状態から表示を許可。
  * **迷惑メール一時表示機能**: 「画像を一時表示」ボタンを押下した場合に限り、現在閲覧中のその1通のメールのみ外部リソースのブロックを解除して再描画。別のメール選択時やフォルダー移動時には必ず初期ブロック状態へ自動リセット（永続化やホワイトリスト保存は行わない）。
* **テーマ連動キャンバス（ライト / ダーク追従）**:
  現在の表示テーマに応じて `<meta name="color-scheme" content="light">` または `<meta name="color-scheme" content="dark">` を動的に注入し、ライトテーマ時は白背景（`#ffffff`）・濃色文字（`#111827`）、ダークテーマ時はダークスレート背景（`#1e293b`）・明色文字（`#f8fafc`）のベーススタイルを適用してテーマに自然追従します。

---

### 3.2.3 テキストメール（プレーンテキスト）の安全なレンダリングとリンク化
HTMLパートを持たないプレーンテキストメール（`text/plain`）については、重い iframe sandbox を使わず `<pre>` タグを用いて高速・安全に描画します。

* **XSS防御**: React の DOM ノードとしてテキストを描画することで、文字列中の特殊文字（`<`, `>`, `&` 等）は自動的にエスケープされ、スクリプト実行や HTML インジェクションのリスクを完全に遮断。
* **URLの自動リンク化と外部サイト確認モーダル連携**:
  本文中に含まれる `http://` または `https://` から始まる URL を正規表現で安全に抽出し、本来の `href="https://..."` を保持したままクリック/中クリックイベントをインターセプトして **外部サイト確認モーダル（[`LinkConfirmModal.tsx`](../frontend/src/components/modals/LinkConfirmModal.tsx)）** を起動。末尾の句読点（。、等）や閉じ括弧も自動判別して除外します。

---

## 3.3 外部リンク確認モーダル（フィッシング詐欺防止）

HTML メールやテキストメール内の外部リンクは、一見安全な URL を装いながら実際は詐欺サイトへ誘導するフィッシング攻撃の常套手段です。

1. **本来の `href` 維持とクリックインターセプト**:
   * メール本文内のリンクは本来の `href="https://..."` をそのまま保持するため、リンクにマウスカーソルを合わせた際や右クリック「リンクのアドレスをコピー」を実行した際に、不自然な内部URLではなく本来の外部URLをそのまま確認・コピーできます。
   * HTML メール（`iframe.contentDocument` のキャプチャフェーズ `click` / `auxclick` リスナー）およびテキストメールのリンククリック時にブラウザのデフォルト遷移を `preventDefault()` で抑止し、同一画面上に確認モーダルを表示します。
2. **ページ内モーダル確認ダイアログ ([`LinkConfirmModal.tsx`](../frontend/src/components/modals/LinkConfirmModal.tsx))**:
   * **直接 URL アクセスの完全排除（オープンリダイレクタ悪用防止）**: 独立した確認用 URL ルート（旧 `/link-confirm/?url=...`）を持たず、メール閲覧画面の React ステートから直接起動するモーダル方式を採用。URL クエリパラメータの改ざんや外部からの踏み台（オープンリダイレクタ）悪用が構造上不可能です。
   * **送信元アドレスは非表示・遷移先情報への集中**: 送信元の表示による誤認（正規送信元のメールだから遷移先も安全と錯覚するバイアス）を防ぐため、送信元アドレスは表示せず遷移先ドメインに情報を集中。
   * **DMARC未合格（PASS以外）の警告バナー**: 現在閲覧中のメールの送信元認証が `dmarc=pass` 以外（FAIL、NONE、未検証等）の場合、メール自体の信頼性に問題があるためモーダル上部に強い警告バナーを表示。
   * **確認後の安全な外部遷移**: ユーザーがモーダル内の `[外部サイトを開く ↗]`（`<a href={targetUrl} target="_blank" rel="noopener noreferrer">`）をクリックした時のみ、親ページから安全に別タブで外部サイトを開きモーダルを閉じます。
3. **遷移先ドメインの作成日照会と新規取得ドメイン（NRD）検知 ([`RdapService.kt`](../src/main/kotlin/com/example/mailapp/service/RdapService.kt))**:
   * フィッシング詐欺サイトの多くは、攻撃直前に新しく取得された偽ドメイン（Newly Registered Domains: NRD）に設置されます。
   * 画面表示をブロックしない非同期通信（要ログイン認証）で、**遷移先の移動先ドメイン**の登録情報を照会（国際ドメインは ICANN RDAP、日本ドメインは JPRS WHOIS）。
   * 入力ドメインに対して厳格な正規表現バリデーション（ASCII英数字・ハイフン・ドットのみ、最大253文字）を実施してソケット/URIインジェクションを遮断するとともに、`cache.type` に応じてインメモリまたは Redis の 6時間スライディングTTLキャッシュ（`DomainInfoCacheService`）により外部RDAP/WHOISサーバーへの重複クエリ・DoSを防止。
   * 通常ドメイン（30日超）ではモーダルの情報過多を防ぐため作成日行を非表示とし、作成日から **30 日以内** に取得された新規取得ドメイン（NRD: 警告対象）である場合のみ `🚨 新規取得ドメインの警告` を即座に表示してフィッシング詐欺のリスクを警告します。
4. **国際化ドメイン（多言語文字）の検知と注意喚起**:
   * キリル文字等の同形文字を用いたホモグラフ攻撃（例: 見た目は `apple.com` だが実際はキリル文字混在で `xn--pple-43d.com`）や偽装IDNドメインを検知（URLパス内の日本語等には誤反応しないようホスト名のみを判定）。
   * 遷移先ドメインが Punycode（`xn--`）または非ASCII文字を含む場合、過剰な危険警告（🚨）ではなく自然に注意を促す **黄色の注意バナー（⚠️）** を表示し、利用者に気づきを提供。
   * ドメイン名およびURL表示は、同形文字欺瞞（ホモグラフ攻撃）を完全に無力化するため、常に実体であるASCII（Punycode: `xn--...`）表記に統一。
5. **メール詳細ヘッダーでの送信元ドメイン作成日表示**:
   * 一方、メール詳細ヘッダーの「ドメイン認証:」の横には、**DMARC検証に合格（PASS）した正当な送信元ドメインのみ** で送信元ドメインの作成日（例: `1999/05/12作成（27年前）` または `🚨 新規ドメイン: YYYY/MM/DD（約N日前）`）を非同期取得して常時インライン表示。
   * 未認証ドメイン（FAIL, NONE, なし）の場合は、騙られた老舗ドメインの作成年数による誤認を防止するため非表示とする安全仕様。

---

## 3.4 セッション・通信セキュリティ（Spring Security / サーバーサイド）

認証セッションの乗っ取り・情報漏洩・不正リクエストを防止するため、Spring Security（[`SecurityConfig.kt`](../src/main/kotlin/com/example/mailapp/config/SecurityConfig.kt)）を中心に以下の多層防御を実施しています。

* **Deny-by-Default 認可（`SecurityFilterChain`）**:
  * `/api/**` は原則すべて認証必須とし、公開エンドポイント（`/api/status`, `/api/login`, `/api/logout`, `/api/oauth2/**`, `/actuator/health`, `/actuator/info` および静的アセット）のみを明示的に許可します。
  * [`SessionAuthenticationFilter`](../src/main/kotlin/com/example/mailapp/security/SessionAuthenticationFilter.kt) が `HttpSession` と `X-Account-Id` ヘッダーから認証済みアカウント（[`MailViewerPrincipal`](../src/main/kotlin/com/example/mailapp/security/MailViewerPrincipal.kt)）を解決して `SecurityContext` へ格納し、コントローラーは `@CurrentMailAccount` 引数リゾルバー（[`CurrentMailAccountArgumentResolver`](../src/main/kotlin/com/example/mailapp/security/CurrentMailAccountArgumentResolver.kt)）経由で受け取ります。
  * `SecurityContextRepository` には **`NullSecurityContextRepository`** を設定し、復号済み IMAP パスワードを含むプリンシパルが Redis セッションへシリアライズされることを防ぎます。
* **セキュリティヘッダー・キャッシュ制御・CORS・Origin 検証の統合**:
  * `SecurityFilterChain` の `headers {}`（`X-Frame-Options: SAMEORIGIN`, `X-Content-Type-Options: nosniff`, `Referrer-Policy`, `Permissions-Policy`, [`PathBasedCacheControlHeaderWriter`](../src/main/kotlin/com/example/mailapp/security/PathBasedCacheControlHeaderWriter.kt) による `/api/**` の `no-store`）、`cors {}`、および [`SameOriginRequestFilter`](../src/main/kotlin/com/example/mailapp/security/SameOriginRequestFilter.kt)（状態変更 API への Origin/Referer 検証）を単一のセキュリティチェーンで一元管理します。
* **OIDC JWT 署名検証**:
  * [`OAuthJwtVerifier`](../src/main/kotlin/com/example/mailapp/service/OAuthJwtVerifier.kt) は Spring Security 標準の `NimbusJwtDecoder` を利用して ID トークンおよび Back-Channel Logout トークンの署名・クレームを検証します。
* **Session Fixation 対策**: ログイン認証成功時に `HttpServletRequest.changeSessionId()` を呼び出してセッションIDを再生成。
* **セッション Cookie 属性 & 寿命**: `HttpOnly=true`、`SameSite=Lax`、`Secure`（環境変数 `SESSION_COOKIE_SECURE` で制御）、`Max-Age=24h`（`SESSION_COOKIE_MAX_AGE`）を設定し、さらに `app.session.max-lifetime=24h` により絶対有効期限を強制。
* **セッション内パスワード暗号化**: `SessionPasswordCrypto` によりセッションへ保存する IMAP/SMTP パスワードを AES-256-GCM で暗号化（`APP_SESSION_ENCRYPTION_KEY`）。
* **ログインレート制限**: `LoginRateLimiter` によるアカウント／IP 単位の試行回数制限（超過時は `429`）。

